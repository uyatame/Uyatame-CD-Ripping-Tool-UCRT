package com.uyatame.ucrt.airplay

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom

/**
 * AirPlay 送信クライアント (RAOP)。GoAirPlay の sender.go (S2〜S4 で実機検証
 * 済み) の Kotlin 移植。
 *
 * ハンドシェイク: OPTIONS → GET /info → pair-setup → pair-verify (両段、
 * 署名検証あり) → fp-setup (PlayfairSend) → SETUP 1/2 → SET_PARAMETER →
 * RECORD。音声の実ストリーミングは AirPlayStreamer が担う。
 *
 * すべてのメソッドはブロッキング IO なので、呼び出し側はワーカースレッドで
 * 使うこと。ログは log コールバックへ 1 行ずつ出す (アプリ側の表示用)。
 */
internal class AirPlaySender(
    private val host: String,
    private val port: Int,
    private val mode: Int = 0,
    private val log: (String) -> Unit = {},
) {
    private val random = SecureRandom()
    @Volatile private var socket: Socket? = null
    @Volatile private var input: BufferedInputStream? = null
    @Volatile private var output: BufferedOutputStream? = null
    private var cseq = 0
    /** 答えの本文の大きさの上限(ふつうは数 KB) */
    private val MAX_BODY = 4 * 1024 * 1024

    val rtspUrl: String = "rtsp://$host:$port/stream"

    /** すべての要求に付ける見出し(DACP-ID・Active-Remote: 受信機のボタンで UCRT を操作してもらうため) */
    @Volatile var commonHeaders: List<String> = emptyList()

    var serverName: String = ""
        private set
    private var serverEdPub: ByteArray? = null
    var serverTimingPort: Int = 0
        private set
    var dataPort: Int = 0
        private set
    var controlPort: Int = 0
        private set

    private lateinit var identity: AirPlayIdentity
    private lateinit var ecdhSecret: ByteArray
    private lateinit var keymsg: ByteArray

    /** ストリーム暗号鍵 (SETUP 完了後に有効)。 */
    lateinit var aesKey: ByteArray
        private set
    lateinit var aesIV: ByteArray
        private set

    /** 自分のタイミング用 UDP ソケット (SETUP 1 で束縛し、相手へ通知する)。 */
    @Volatile var timingSocket: DatagramSocket? = null
        private set

    /**
     * 自分の制御用 UDP ソケット(SETUP 2 で相手へ知らせる。同期を送り、送り直しの頼みを受ける)。
     * 知らせておかないと、送り直しを頼んでくれない受信機がある(UxPlay は controlPort が無いと送り直しを頼まない)
     */
    @Volatile var controlSocket: DatagramSocket? = null
        private set

    /** 最後に時刻合わせの返事が来た時刻(nanoTime。0 なら一度も来ていない) */
    @Volatile var lastTimingReplyNs: Long = 0L
        private set
    private var timingReplies = 0
    /** 受信機からの時刻の問い合わせに答えた回数(ログ用) */
    @Volatile private var timingAnswered = 0L

    private class Response(val statusLine: String, val headers: Map<String, String>, val body: ByteArray) {
        val isOk: Boolean get() = statusLine.contains("200")
    }

    private fun step(msg: String) {
        log("[airplay-send] $msg")
    }

    // ---------- RTSP トランスポート ----------

    private fun readLine(): String {
        val inp = input ?: throw IOException("not connected")
        val sb = StringBuilder()
        while (true) {
            val b = inp.read()
            if (b < 0) throw IOException("connection closed by receiver")
            if (b == '\n'.code) break
            if (sb.length > 16384) throw IOException("response line too long")
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }

    private val requestLock = Any()

    private fun request(
        method: String, uri: String, contentType: String?, body: ByteArray?,
        extraHeaders: List<String> = emptyList(),
    ): Response = synchronized(requestLock) { requestLocked(method, uri, contentType, body, extraHeaders) }

    private fun requestLocked(
        method: String, uri: String, contentType: String?, body: ByteArray?,
        extraHeaders: List<String> = emptyList(),
    ): Response {
        val sock = socket ?: throw IOException("not connected")
        val out = output ?: throw IOException("not connected")
        sock.soTimeout = 5000
        cseq++
        val head = StringBuilder()
        head.append(method).append(' ').append(uri).append(" RTSP/1.0\r\n")
        head.append("CSeq: ").append(cseq).append("\r\n")
        head.append("User-Agent: GoAirPlay-Sender/0.1\r\n")
        for (h in commonHeaders) head.append(h).append("\r\n")
        for (h in extraHeaders) head.append(h).append("\r\n")
        if (contentType != null) head.append("Content-Type: ").append(contentType).append("\r\n")
        if (body != null) head.append("Content-Length: ").append(body.size).append("\r\n")
        head.append("\r\n")
        out.write(head.toString().toByteArray(Charsets.US_ASCII))
        if (body != null) out.write(body)
        out.flush()

        return readResponse()
    }

    private fun readResponse(): Response {
        // 前に待ち切れなかった要求への、遅れて届いた答えは捨てて、今の要求への答えを読む
        // (そのまま使うと、そのあとの答えがすべて 1 つずつずれる)
        repeat(64) {
            val r = readOne()
            val got = r.headers["cseq"]?.toIntOrNull()
            if (got == null || got >= cseq) return r
        }
        throw IOException("no response to the request")
    }

    private fun readOne(): Response {
        val statusLine = readLine()
        val headers = HashMap<String, String>()
        var count = 0
        while (true) {
            val line = readLine()
            if (++count > 200) throw IOException("too many response headers")
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            // (見出しの大文字・小文字は受信機によって違う)
            if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
        }
        var respBody = ByteArray(0)
        val cl = headers["content-length"]?.toIntOrNull() ?: 0
        if (cl !in 0..MAX_BODY) throw IOException("response too large")
        if (cl > 0) {
            respBody = ByteArray(cl)
            var off = 0
            val inp = input!!
            while (off < cl) {
                val n = inp.read(respBody, off, cl - off)
                if (n < 0) throw IOException("connection closed reading body")
                off += n
            }
        }
        return Response(statusLine, headers, respBody)
    }

    private fun requireOk(step: String, resp: Response) {
        if (!resp.isOk) throw IOException("$step rejected: ${resp.statusLine}")
    }

    // ---------- ハンドシェイク ----------

    /** 接続して RECORD まで完了する。失敗時は IOException (手順名つき)。 */
    fun connect() {
        identity = AirPlayIdentity.ephemeral()
        val sock = Socket()
        sock.connect(InetSocketAddress(host, port), 10_000)
        socket = sock
        input = BufferedInputStream(sock.getInputStream())
        output = BufferedOutputStream(sock.getOutputStream())
        step("connected to $host:$port")

        // OPTIONS
        val opt = request("OPTIONS", "*", null, null)
        step("OPTIONS -> ${opt.statusLine}")

        // GET /info
        val infoResp = request("GET", "/info", null, null)
        val info = Bplist.read(infoResp.body) as? Map<*, *>
            ?: throw IOException("/info: not a bplist dict")
        serverName = info["name"] as? String ?: ""
        serverEdPub = info["pk"] as? ByteArray
        step("GET /info -> ${infoResp.statusLine}: name=\"$serverName\" pk=${serverEdPub?.size ?: 0} bytes")
        if (serverEdPub?.size != 32) throw IOException("/info pk missing")

        // pair-setup
        val ps = request("POST", "/pair-setup", "application/octet-stream", identity.edPublicBytes)
        if (ps.body.size != 32) throw IOException("pair-setup: response ${ps.body.size} bytes, want 32")
        serverEdPub = ps.body
        step("pair-setup -> ${ps.statusLine}: server Ed25519 pk received")

        // pair-verify step 1
        val x = PairCrypto.generateX25519()
        val myEcdhPub = x.pubBytes
        val step1 = ByteArray(4 + 32 + 32)
        step1[0] = 1
        myEcdhPub.copyInto(step1, 4)
        identity.edPublicBytes.copyInto(step1, 36)
        val pv1 = request("POST", "/pair-verify", "application/octet-stream", step1)
        if (pv1.body.size != 96) throw IOException("pair-verify step1: response ${pv1.body.size} bytes, want 96")
        val serverEcdhPub = pv1.body.copyOfRange(0, 32)
        val encSig = pv1.body.copyOfRange(32, 96)
        ecdhSecret = PairCrypto.x25519Secret(x.priv, serverEcdhPub)
        val sig = PairCrypto.aesCtrWithSecret(ecdhSecret, encSig)
        if (!AirPlayIdentity.verify(serverEdPub!!, serverEcdhPub + myEcdhPub, sig)) {
            throw IOException("pair-verify step1: server signature INVALID")
        }
        step("pair-verify step1 -> ${pv1.statusLine}: server signature verified")

        // pair-verify step 2 (受信側は CTR を 1 ブロック進めてから復号する)
        val mySig = identity.sign(myEcdhPub + serverEcdhPub)
        val (ctrKey, ctrIv) = PairCrypto.deriveKeyIV(ecdhSecret)
        val burned = PairCrypto.aesCtr(ctrKey, ctrIv, ByteArray(64) + mySig)
        val encMySig = burned.copyOfRange(64, 128)
        val step2 = ByteArray(4 + 64)
        encMySig.copyInto(step2, 4)
        val pv2 = request("POST", "/pair-verify", "application/octet-stream", step2)
        requireOk("pair-verify step2", pv2)
        step("pair-verify step2 -> ${pv2.statusLine}: receiver accepted our signature")

        // fp-setup phase 1
        val fp1 = ByteArray(16)
        fp1[4] = 0x03
        fp1[14] = mode.toByte()
        val f1 = request("POST", "/fp-setup", "application/octet-stream", fp1)
        requireOk("fp-setup phase1", f1)
        step("fp-setup phase1 -> ${f1.statusLine}: canned reply ${f1.body.size} bytes (mode $mode)")

        // fp-setup phase 2
        val plain = ByteArray(128).also { random.nextBytes(it) }
        keymsg = PlayfairSend.buildKeymsg(plain, mode, random)
        val f2 = request("POST", "/fp-setup", "application/octet-stream", keymsg)
        requireOk("fp-setup phase2", f2)
        val echoOk = f2.body.size == 32 &&
            f2.body.copyOfRange(12, 32).contentEquals(keymsg.copyOfRange(144, 164))
        step("fp-setup phase2 -> ${f2.statusLine}: reply ${f2.body.size} bytes, keymsg trailer echo ok: $echoOk")
        if (!echoOk) throw IOException("fp-setup phase2: keymsg trailer echo mismatch")

        // SETUP 1
        val pfKey = ByteArray(16).also { random.nextBytes(it) }
        aesKey = PairCrypto.sha512(pfKey + ecdhSecret).copyOfRange(0, 16)
        aesIV = ByteArray(16).also { random.nextBytes(it) }
        val ekey = PlayfairSend.playfairEncrypt(keymsg, pfKey, random)
        val ts = DatagramSocket(null)
        ts.bind(InetSocketAddress(0))
        timingSocket = ts
        // 受信機(UxPlay・shairport-sync・Apple の機器)は、ここで知らせた timingPort へ時刻を問い合わせてくる。
        // 答えないと受信機が送り手の時計を測れず、同期がずれたり音が途切れたりする(pyatv・libraop も答えている)
        startTimingResponder(ts)
        val setup1 = mapOf<String, Any?>(
            "ekey" to ekey,
            "eiv" to aesIV,
            "timingPort" to ts.localPort.toLong(),
        )
        val s1 = request("SETUP", rtspUrl, "application/x-apple-binary-plist", Bplist.write(setup1))
        requireOk("SETUP 1", s1)
        val resp1 = Bplist.read(s1.body) as? Map<*, *>
        serverTimingPort = (resp1?.get("timingPort") as? Long)?.toInt() ?: 0
        step("SETUP 1 -> ${s1.statusLine}: server timingPort=$serverTimingPort")

        // SETUP 2
        val cs = DatagramSocket(null)
        cs.bind(InetSocketAddress(0))
        controlSocket = cs
        val setup2 = mapOf<String, Any?>(
            "streams" to listOf(
                mapOf<String, Any?>(
                    "type" to 96L,
                    "ct" to 2L,
                    "spf" to 352L,
                    // iPhone が送るのと同じ項目(ALAC 44.1 kHz/16 bit/2 ch)。無いと形式を決められない受信機がある
                    "audioFormat" to AUDIO_FORMAT_ALAC_44100_16_2,
                    "sr" to 44100L,
                    "isMedia" to true,
                    "latencyMin" to 11025L,
                    "latencyMax" to 88200L,
                    "controlPort" to cs.localPort.toLong(),
                )
            )
        )
        val s2 = request("SETUP", rtspUrl, "application/x-apple-binary-plist", Bplist.write(setup2))
        requireOk("SETUP 2", s2)
        val resp2 = Bplist.read(s2.body) as? Map<*, *>
        val streams = resp2?.get("streams") as? List<*>
        val stream0 = streams?.firstOrNull() as? Map<*, *>
        dataPort = (stream0?.get("dataPort") as? Long)?.toInt() ?: 0
        controlPort = (stream0?.get("controlPort") as? Long)?.toInt() ?: 0
        step("SETUP 2 -> ${s2.statusLine}: dataPort=$dataPort controlPort=$controlPort")
        if (dataPort == 0) throw IOException("SETUP 2: no dataPort in response")

        // 音量 + RECORD
        setVolume(-9.0)
        val rec = request("RECORD", rtspUrl, null, null)
        requireOk("RECORD", rec)
        step("RECORD -> ${rec.statusLine}: session established with \"$serverName\"")
    }

    // ---------- セッションパラメータ ----------

    fun setVolume(db: Double) {
        val resp = request("SET_PARAMETER", rtspUrl, "text/parameters", "volume: $db\r\n".toByteArray(Charsets.US_ASCII))
        step("SET_PARAMETER volume $db dB -> ${resp.statusLine}")
    }

    fun sendProgress(start: Long, current: Long, end: Long) {
        val resp = request(
            "SET_PARAMETER", rtspUrl, "text/parameters",
            "progress: $start/$current/$end\r\n".toByteArray(Charsets.US_ASCII)
        )
        step("SET_PARAMETER progress -> ${resp.statusLine}")
    }

    fun sendMetadata(title: String, artist: String, album: String, genre: String) {
        val resp = request("SET_PARAMETER", rtspUrl, "application/x-dmap-tagged", dmapBody(title, artist, album, genre))
        step("SET_PARAMETER metadata (title=\"$title\") -> ${resp.statusLine}")
    }

    fun sendArtwork(bytes: ByteArray, mime: String) {
        val resp = request("SET_PARAMETER", rtspUrl, mime, bytes)
        step("SET_PARAMETER artwork ($mime, ${bytes.size} bytes) -> ${resp.statusLine}")
    }

    /** キープアライブ (Go 版 S4 の教訓: 制御接続を眠らせると受信側が切る)。 */
    /** 一時停止 (受信側の再生を止める)。 */
    fun pause() {
        request("PAUSE", rtspUrl, null, null)
    }

    /** 再開。 */
    fun resume() {
        request("RECORD", rtspUrl, null, null)
    }

    /**
     * 曲の切り替え前に、受信側のバッファを捨てさせる。
     * nextSeq / nextRtpTime(次に送るパケットの番号と時刻)を渡すと RTP-Info に付ける。受信機はこれより前の音
     * (まだ届いていない前の曲の分)を捨てられる(iPhone・libraop と同じ。無いと前の曲の終わりが混ざることがある)
     */
    fun flush(nextSeq: Int = -1, nextRtpTime: Long = -1L) {
        val headers = if (nextSeq >= 0 && nextRtpTime >= 0) listOf("RTP-Info: seq=$nextSeq;rtptime=$nextRtpTime") else emptyList()
        request("FLUSH", rtspUrl, null, null, headers)
    }

    /** 接続が生きているか確かめる(OPTIONS)。答えが無ければ false */
    fun keepalive(): Boolean {
        return try {
            request("OPTIONS", "*", null, null)
            true
        } catch (e: Exception) {
            step("keepalive failed: ${e.message}")
            false
        }
    }

    fun teardown() {
        try {
            request("TEARDOWN", rtspUrl, null, null)
            step("TEARDOWN: done")
        } catch (e: Exception) {
            step("TEARDOWN failed: ${e.message}")
        }
        close()
    }

    fun close() {
        try {
            socket?.close()
        } catch (e: Exception) {
            // 閉鎖時の例外は無視する。
        }
        socket = null
        timingSocket?.close()
        timingSocket = null
        controlSocket?.close()
        controlSocket = null
    }

    // ---------- 時刻合わせ ----------

    /**
     * タイミングのソケットで受けたものを振り分ける(セッションの間ずっと回す)。
     * 問い合わせ(0x52)には答え(0xD3)を返し、自分の問い合わせへの答え(0x53)は時刻のずれを記録する
     */
    private fun startTimingResponder(sock: DatagramSocket) {
        Thread {
            val buf = ByteArray(128)
            while (!sock.isClosed) {
                val pkt = DatagramPacket(buf, buf.size)
                try {
                    sock.receive(pkt)
                } catch (e: Exception) {
                    if (sock.isClosed) return@Thread
                    continue
                }
                if (pkt.length < 32) continue
                when (buf[1].toInt() and 0x7F) {
                    0x52 -> {
                        val resp = timingResponse(buf, ntpNow())
                        try {
                            sock.send(DatagramPacket(resp, resp.size, pkt.address, pkt.port))
                            timingAnswered++
                            if (timingAnswered == 1L) step("answering timing requests from ${pkt.address.hostAddress}:${pkt.port}")
                        } catch (e: Exception) {
                            // 送れなければ次の問い合わせで
                        }
                    }
                    0x53 -> {
                        val t4 = ntpToNs(ntpNow())
                        val t1 = ntpToNs(be32(buf, 8), be32(buf, 12))
                        val t2 = ntpToNs(be32(buf, 16), be32(buf, 20))
                        val t3 = ntpToNs(be32(buf, 24), be32(buf, 28))
                        lastTimingReplyNs = System.nanoTime()
                        timingReplies++
                        if (timingReplies <= 3 || timingReplies % 20 == 0) {
                            val offset = ((t2 - t1) + (t3 - t4)) / 2
                            val rtt = (t4 - t1) - (t3 - t2)
                            step("timing #$timingReplies: clock offset ${offset / 1_000_000.0}ms, rtt ${rtt / 1_000_000.0}ms")
                        }
                    }
                }
            }
        }.apply { isDaemon = true; name = "airplay-send-timing" }.start()
    }

    /** 受信機へ時刻を問い合わせる(答えは startTimingResponder が受ける)。送れなければ false */
    fun sendTimingRequest(): Boolean {
        val sock = timingSocket ?: return false
        if (serverTimingPort == 0) return false
        return try {
            val req = ByteArray(32)
            req[0] = 0x80.toByte()
            req[1] = 0xD2.toByte()
            req[3] = 7
            putNtp(req, 24, ntpNow())
            sock.send(DatagramPacket(req, req.size, InetSocketAddress(host, serverTimingPort)))
            true
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        /** SETUP の audioFormat: ALAC 44100 Hz / 16 bit / ステレオ(AirPlay 2 の形式表で 1 << 18) */
        const val AUDIO_FORMAT_ALAC_44100_16_2 = 0x40000L

        /** 今の時刻(NTP の 64 ビット: 上 32 が 1900 年からの秒、下 32 が秒の端数) */
        internal fun ntpNow(): Long {
            val nowMs = System.currentTimeMillis()
            val sec = nowMs / 1000 + 2208988800L
            val frac = (nowMs % 1000) * 4294967296L / 1000
            return (sec shl 32) or frac
        }

        /**
         * 時刻の問い合わせ(0x52)への答え(0xD3)。[8] に問い合わせの送り時刻、[16] に受けた時刻、[24] に返す時刻。
         * 受けてすぐ返すので、受けた時刻と返す時刻は同じにする(pyatv・libraop と同じ)
         */
        internal fun timingResponse(req: ByteArray, now: Long): ByteArray {
            val res = ByteArray(32)
            res[0] = 0x80.toByte()
            res[1] = 0xD3.toByte()
            res[2] = req[2]
            res[3] = req[3]
            System.arraycopy(req, 24, res, 8, 8)
            putNtp(res, 16, now)
            putNtp(res, 24, now)
            return res
        }

        private fun putNtp(b: ByteArray, off: Int, v: Long) {
            for (i in 0 until 8) b[off + i] = (v ushr (56 - 8 * i)).toByte()
        }

        private fun ntpToNs(sec: Int, frac: Int): Long {
            val s = sec.toLong() and 0xFFFF_FFFFL
            val f = frac.toLong() and 0xFFFF_FFFFL
            return s * 1_000_000_000L + f * 1_000_000_000L / 4294967296L
        }

        private fun ntpToNs(v: Long): Long = ntpToNs((v ushr 32).toInt(), v.toInt())

        private fun be32(b: ByteArray, off: Int): Int =
            ((b[off].toInt() and 0xFF) shl 24) or ((b[off + 1].toInt() and 0xFF) shl 16) or
                ((b[off + 2].toInt() and 0xFF) shl 8) or (b[off + 3].toInt() and 0xFF)

        /** DMAP タグ付きメタデータ本体 (sender_media.go の dmapBody の移植)。 */
        fun dmapBody(title: String, artist: String, album: String, genre: String): ByteArray {
            val out = ArrayList<Byte>()
            fun field(tag: String, value: String) {
                if (value.isEmpty()) return
                val v = value.toByteArray(Charsets.UTF_8)
                for (c in tag) out.add(c.code.toByte())
                out.add((v.size ushr 24).toByte())
                out.add((v.size ushr 16).toByte())
                out.add((v.size ushr 8).toByte())
                out.add(v.size.toByte())
                for (b in v) out.add(b)
            }
            field("minm", title)
            field("asar", artist)
            field("asal", album)
            field("asgn", genre)
            return ByteArray(out.size) { out[it] }
        }
    }
}
