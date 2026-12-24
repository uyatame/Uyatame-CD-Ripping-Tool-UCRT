package com.uyatame.ucrt.airplay

import com.uyatame.ucrt.player.AlacDecoder
import java.net.DatagramPacket
import java.net.DatagramSocket
import javax.crypto.Cipher
import kotlin.concurrent.thread

/**
 * AirPlay の UDP 受信 (GoAirPlay の setup.go の移植)。
 * SETUP 1 でタイミングサーバー (6002)、SETUP 2 でデータ (6000) と
 * 制御 (6001) を起動する。データは RAOP 復号 → ALAC デコード →
 * インターリーブ 16bit PCM のフレームキューへ。制御パケットは受けて捨てる
 * (GoAirPlay と同じ)。統計は 500 パケットごとにログへ出す。
 */
internal class AirPlayStream(
    private val log: (String) -> Unit,
    /** 待ち受けるアドレス(LAN の IPv4。null ならすべて) */
    private val bindAddress: java.net.InetAddress? = null,
) {
    /** 待ち受けるソケット(決まったアドレスとポートで) */
    private fun udp(port: Int): DatagramSocket =
        if (bindAddress != null) DatagramSocket(java.net.InetSocketAddress(bindAddress, port)) else DatagramSocket(port)

    /**
     * デコード済み PCM フレームのキュー。1 フレーム = spf サンプル × 全 ch。
     * フレームごとに RTP の時刻(送信側の 44.1 kHz の時刻。分からなければ -1)も持ち、
     * 送信側の sync パケットから「今鳴っているべき時刻」を求められる(再開・曲送りのあとに位置を合わせるため)
     */
    internal class FrameQueue(private val capacityFrames: Int) {
        private val frames = ArrayDeque<ByteArray>()
        private val stamps = ArrayDeque<Long>()
        /** パケットの番号(AirPlay 2 のバッファ再生で、範囲を捨てるときに使う。-1 なら無し) */
        private val tags = ArrayDeque<Int>()

        /**
         * AirPlay 2 のバッファ再生か(送信元がずっと先まで送ってくる。ためすぎても捨てず、
         * 届いた指示(anchor)の時刻で鳴らす)
         */
        @Volatile var buffered = false
        /** AirPlay 2 のバッファ再生で、送信元が一時停止している(ためた音は残す) */
        @Volatile var paused = false
        /** anchor を受け直した回数(変わったら、取り出す側が時刻を合わせ直す) */
        @Volatile var syncEpoch = 0
            private set
        /** AirPlay 2 のバッファ再生: 送信元が「ここから鳴らす」と指示した RTP の時刻(-1 なら無し) */
        @Volatile var startRtp = -1L
            private set

        /** AirPlay 2 のバッファ再生: rtp から鳴らす(それより前にたまっている音は捨てる) */
        @Synchronized
        fun startAt(rtp: Long) {
            startRtp = rtp and 0xFFFFFFFFL
            syncRtp = startRtp
            syncEpoch++
            wakeAll()
        }

        /** 先頭から、rtp より前のフレームを捨てる(捨てた数。10 秒より前は別の流れとみなして捨てない) */
        @Synchronized
        fun dropBefore(rtp: Long): Int {
            var n = 0
            while (stamps.isNotEmpty()) {
                val r = stamps.first()
                if (r < 0) break
                val d = rtpDiff32(rtp, r)
                if (d <= 0 || d > 441000) break
                frames.removeFirst(); stamps.removeFirst(); tags.removeFirst(); n++
            }
            if (n > 0) wakeAll()
            return n
        }

        /** 捨て直した回数(FLUSH・TEARDOWN のたびに増える。取り出す側が、溜めた状態を始めからにするため) */
        @Volatile var generation = 0
            private set

        /** 最後の sync パケット: その時に鳴っているべき RTP の時刻と、受けた時刻(nanoTime)。無ければ -1 */
        @Volatile private var syncRtp = -1L
        @Volatile private var syncAt = 0L

        /** 最後に取り出したフレームの RTP の時刻(-1 なら分からない) */
        @Volatile var lastRtp = -1L
            private set

        @Synchronized
        fun offer(frame: ByteArray, rtp: Long = -1L) {
            while (frames.size >= capacityFrames) { frames.removeFirst(); stamps.removeFirst(); tags.removeFirst() } // 古いものから捨てる
            frames.addLast(frame)
            stamps.addLast(rtp)
            tags.addLast(-1)
            wakeAll()
        }

        /**
         * 入れる。limit を超えていたら、空くまで待つ(捨てない。AirPlay 2 のバッファ再生で、送信元を待たせるため)。
         * running が false になったら false。epoch を渡すと、そのあとで捨て直しがあったときも入れずに false
         * (デコードしている間に曲送りされた、前の音が混ざらないように)
         */
        @Synchronized
        fun offerBlocking(frame: ByteArray, rtp: Long, tag: Int, limit: Int, epoch: Int = -1, running: () -> Boolean): Boolean {
            while (frames.size >= limit) {
                if (!running() || (epoch >= 0 && epoch != dropEpoch)) return false
                try {
                    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
                    (this as Object).wait(100)
                } catch (e: InterruptedException) {
                    return false
                }
            }
            if (!running() || (epoch >= 0 && epoch != dropEpoch)) return false
            frames.addLast(frame)
            stamps.addLast(rtp)
            tags.addLast(tag)
            wakeAll()
            return true
        }

        /** 待っている側を起こす */
        @Synchronized
        fun wakeAll() {
            @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
            (this as Object).notifyAll()
        }

        /** 捨て直した回数(一部だけ捨てたときも増える。offerBlocking の epoch に使う) */
        @Volatile var dropEpoch = 0
            private set

        /** AirPlay 2 の FLUSHBUFFERED(すぐに捨てる): 番号が条件に合うものと番号の無いものを捨て、次の指示を待つ */
        @Synchronized
        fun flushTagged(pred: (Int) -> Boolean): Int {
            val n = dropTagged { it < 0 || pred(it) }
            generation++
            syncRtp = -1L
            startRtp = -1L
            wakeAll()
            return n
        }

        /** 番号が条件に合うフレームを捨てる(捨てた数) */
        @Synchronized
        fun dropTagged(pred: (Int) -> Boolean): Int {
            dropEpoch++
            var n = 0
            val f = frames.iterator()
            val s = stamps.iterator()
            val t = tags.iterator()
            while (f.hasNext()) {
                f.next(); s.next()
                if (pred(t.next())) { f.remove(); s.remove(); t.remove(); n++ }
            }
            if (n > 0) wakeAll()
            return n
        }

        /**
         * 基準の時刻を、これだけにする(AirPlay 2 の anchor: atNanos のときに rtpNow が鳴っているべき)。
         * 前の基準は忘れ、取り出す側に合わせ直させる
         */
        @Synchronized
        fun anchor(rtpNow: Long, atNanos: Long = System.nanoTime()) {
            baseRtp = rtpNow
            baseNs = atNanos
            anchors.clear()
            anchors.addLast(0.0)
            syncRtp = rtpNow
            syncAt = atNanos
            syncEpoch++
            wakeAll()
        }

        /** 先頭のフレームの RTP の時刻(無い・分からなければ -1) */
        @Synchronized
        fun peekRtp(): Long = stamps.firstOrNull() ?: -1L

        /** 一番新しいフレームの RTP の時刻(無い・分からなければ -1) */
        @Synchronized
        fun newestRtp(): Long = stamps.lastOrNull() ?: -1L

        /** 送信側が、鳴らすよりどれだけ先に送ってくるか(サンプル。sync から分かる。-1 なら分からない) */
        @Volatile var senderLatency = -1L
        /** 出力に書きためている量(ミリ秒。取り出す側が教える。抜けたところをあきらめる時刻を決めるのに使う) */
        @Volatile var outputLeadMs = 200L
        /**
         * 送信側の時刻より、さらに遅らせて鳴らす量(サンプル)。
         * base は、送信側の先送りが、ためる量の設定より短いときの不足分。extra は、途切れるたびに足した分
         */
        @Volatile var baseDelay = 0L
        @Volatile var extraDelay = 0L
        val playDelay: Long get() = baseDelay + extraDelay
        /** 取り出す側が、この送信元の sync を当てにしないと決めたか(次に捨て直すまで) */
        @Volatile var syncIgnored = false

        /** rtp の音を鳴らす時刻が、marginMs 以内に迫っているか(sync が無ければ false) */
        fun isDue(rtp: Long, marginMs: Long): Boolean {
            if (rtp < 0 || syncIgnored) return false
            val t = targetRtp(outputLeadMs + marginMs)
            return t >= 0 && rtpDiff32(t, rtp) >= 0
        }

        /** sync パケットを受けた(rtpNow: 送信側で今鳴っているべき時刻) */
        @Synchronized
        fun setSync(rtpNow: Long, atNanos: Long = System.nanoTime()) {
            // sync は届くまでの時間がゆれる(遅れて届いた sync ほど、古い位置を指す)。
            // 直近の 8 つのうち、いちばん早く届いた(いちばん新しい位置を指す)ものを基準にして、ゆれで位置を動かさない
            if (syncRtp < 0 || baseRtp < 0) {
                baseRtp = rtpNow
                baseNs = atNanos
                anchors.clear()
            }
            val d = rtpDiff32(rtpNow, baseRtp).toDouble()
            val implied = d - (atNanos - baseNs) / 1e9 * 44100.0 // この sync から見た、baseNs のときの位置
            // 1 秒より大きく食い違う(送り元が時刻を飛ばした): 基準を取り直す
            val cur = anchors.maxOrNull()
            if (cur != null && Math.abs(implied - cur) > 44100.0) {
                baseRtp = rtpNow
                baseNs = atNanos
                anchors.clear()
                anchors.addLast(0.0)
            } else {
                anchors.addLast(implied)
                while (anchors.size > 8) anchors.removeFirst()
            }
            syncAt = atNanos
            syncRtp = rtpNow
        }

        /** sync の基準(RTP の時刻と、そのときの nanoTime)と、直近の sync が指す基準の位置 */
        private var baseRtp = -1L
        private var baseNs = 0L
        private val anchors = ArrayDeque<Double>()

        private fun rtpDiff32(a: Long, b: Long): Long {
            val d = (a - b) and 0xFFFFFFFFL
            return if (d >= 0x80000000L) d - 0x100000000L else d
        }

        /** sync を受けているか */
        val hasSync: Boolean @Synchronized get() = syncRtp >= 0

        /**
         * aheadMs ミリ秒後に鳴っているべき RTP の時刻(sync が無ければ -1)。
         * 送信側と同じ 44.1 kHz で時間が進むものとして、最後の sync から数える
         */
        @Synchronized
        fun targetRtp(aheadMs: Long, nowNanos: Long = System.nanoTime()): Long {
            if (syncRtp < 0) return -1L
            val best = anchors.maxOrNull() ?: return -1L
            val rel = best + ((nowNanos - baseNs) / 1e9 + aheadMs / 1000.0) * 44100.0
            return (baseRtp + Math.round(rel) - playDelay) and 0xFFFFFFFFL
        }

        /** 最大 timeoutMs 待って 1 フレーム取る。時間切れは null。 */
        @Synchronized
        fun poll(timeoutMs: Long): ByteArray? {
            if (frames.isEmpty() && timeoutMs > 0) {
                try {
                    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
                    (this as Object).wait(timeoutMs)
                } catch (e: InterruptedException) {
                    return null
                }
            }
            if (frames.isEmpty()) return null
            lastRtp = stamps.removeFirst()
            tags.removeFirst()
            // (バッファ再生で、空くのを待っている側を起こす)
            if (buffered) wakeAll()
            return frames.removeFirst()
        }

        /** 溜まった音を捨てる。keepSync が false なら sync も忘れる(FLUSH のあとは新しい sync を待つ) */
        @Synchronized
        fun clear(keepSync: Boolean = true) {
            frames.clear()
            stamps.clear()
            tags.clear()
            generation++
            dropEpoch++
            if (!keepSync) { syncRtp = -1L; startRtp = -1L; syncIgnored = false }
            wakeAll()
        }

        /** たまっているフレーム数 */
        @Synchronized
        fun size(): Int = frames.size
    }

    /**
     * 約 3 秒分 (352 サンプル/フレーム ≒ 8ms なので 375 フレーム)。いつもは取り出す側(AirPlayPcmDecoder)が
     * 0.2 秒前後に保つので、ここまでたまるのは取り出しが止まっているときだけ(あふれたら古いものから捨てる)
     */
    val pcmFrames = FrameQueue(500)

    /** FLUSH で指定された RTP の時刻より前の音は捨てる(FLUSH の前に送られて、あとから届いたもの)。-1 なら捨てない */
    @Volatile private var flushRtp = -1L
    /** 最後に出したフレームの RTP の時刻(届かなかったパケットの無音に、続きの時刻を付けるため) */
    private var lastEmitRtp = -1L

    // ---- 並べ直し(RTP の番号順に出す。届かなかったものは送り直しを頼み、それでも来なければ無音で埋める) ----
    /** 送信側の制御ポート(送り直しを頼む先。制御パケットが来たところから知る) */
    @Volatile private var senderControl: java.net.InetSocketAddress? = null
    private var resendSeq = 0

    /**
     * SETUP で送信側が知らせた制御ポートを、送り直しを頼む先にしておく(最初の同期が来る前に抜けても頼めるように)。
     * 制御パケットが来たら、その出どころで上書きする
     */
    fun presetSenderControl(addr: java.net.InetAddress, port: Int) {
        if (port in 1..65535) senderControl = java.net.InetSocketAddress(addr, port)
    }
    private var resent = 0L
    private val seqLock = Any()
    /** 音声の復号(Cipher を使い回す) */
    private val raopCipher = RaopCipher(Cipher.DECRYPT_MODE)
    private val reorder = RtpReorder(
        REORDER_WINDOW, { emit(it) }, { emitSilence() }, { f, c -> requestResend(f, c) },
        urgent = { pcmFrames.isDue(nextRtp(), GIVE_UP_MARGIN_MS) },
    )

    /**
     * iPhone などは約 2 秒先の音を送ってくる。sync で鳴らす時刻が分かっていれば、鳴らす直前まで送り直しを待てる
     * (以前はいつも 0.2 秒であきらめていたので、Wi-Fi が一瞬詰まっただけで音が欠けていた)
     */
    private fun updateWindow() {
        val lat = pcmFrames.senderLatency
        val spf = if (streamSpf > 0) streamSpf else 352
        val lead = if (lat > 0 && pcmFrames.hasSync && !pcmFrames.syncIgnored) ((lat + pcmFrames.playDelay) / spf).toInt() else 0
        reorder.window = maxOf(REORDER_WINDOW, minOf(lead, MAX_WINDOW))
    }

    /** 次に出すパケットの RTP の時刻(分からなければ -1) */
    private fun nextRtp(): Long =
        if (lastEmitRtp < 0) -1L else (lastEmitRtp + (if (streamSpf > 0) streamSpf else 352)) and 0xFFFFFFFFL

    /** 音声を受け付ける送信元(ほかの機器から届いたものは混ぜない)。null なら確かめない */
    @Volatile var audioPeer: java.net.InetAddress? = null

    private fun fromPeer(p: DatagramPacket): Boolean = samePeer(audioPeer, p.address)

    /**
     * 音声が(また)届き始めたときに呼ぶ。AirPlay 1 の送信元は、一時停止から戻るときに命令を送らず、
     * 音声だけを送り始めることがあるため
     */
    @Volatile var onAudioStart: (() -> Unit)? = null
    private var lastAudioNs = 0L

    @Volatile
    private var aesKey: ByteArray? = null

    @Volatile
    private var aesIV: ByteArray? = null

    @Volatile
    private var streamCt: Int = 0

    @Volatile
    private var streamSpf: Int = 0

    @Volatile private var timingSocket: DatagramSocket? = null
    @Volatile private var dataSocket: DatagramSocket? = null
    @Volatile private var controlSocket: DatagramSocket? = null

    // 統計 (データスレッドだけが触る)
    private var dataPkts = 0L
    private var decodeErrs = 0L
    private var peak = 0

    fun setKey(key: ByteArray, iv: ByteArray) {
        aesKey = key.copyOf()
        aesIV = iv.copyOf()
        chachaKey = null
        unencrypted = false
    }

    /** 暗号化していない音声(AirPlay 1 で鍵を送ってこなかったとき) */
    fun clearKey() {
        aesKey = null
        aesIV = null
        chachaKey = null
        unencrypted = true
    }

    @Volatile private var unencrypted = false

    /** AirPlay 2 の、すぐ鳴らす音声(type 96): ChaCha20-Poly1305 の鍵(SETUP の shk)。null なら以前の AES */
    @Volatile
    private var chachaKey: ByteArray? = null

    fun setChaChaKey(key: ByteArray) {
        chachaKey = key.copyOf()
        unencrypted = false
    }

    /** SETUP 2 の音声ストリーム設定。ct=2 (ALAC) ならデコーダーを用意する。 */
    fun configure(ct: Int, spf: Int) {
        pcmFrames.buffered = false
        pcmFrames.paused = false
        pcmFrames.senderLatency = -1L
        pcmFrames.baseDelay = 0L
        pcmFrames.extraDelay = 0L
        streamCt = ct
        streamSpf = spf
        if (ct == 2) {
            // GoAirPlay と同じ: fmtp は "spf 0 16 40 10 14 2 255 0 0 44100" 固定。
            val dec = AlacDecoder(EmptyRandomInput)
            dec.openRaw(
                frameLength = if (spf > 0) spf else 352,
                bitDepth = 16, pb = 40, mb = 10, kb = 14,
                channels = 2, sampleRate = 44100,
            )
            decoder = dec
            log("[setup] ALAC decoder ready (spf=$spf)")
        } else {
            decoder = null
            log("[setup] stream ct=$ct is not ALAC - decode skipped for now")
        }
    }

    @Volatile private var decoder: AlacDecoder? = null

    /**
     * TEARDOWN・FLUSH 時: 溜まった音を捨てる (ソケットは生かしたまま)。並べ直しも始めから。
     * untilRtp: FLUSH の RTP-Info の時刻(これより前の音は、あとから届いても捨てる)。
     * sync も忘れ、次の sync パケットで位置を合わせ直す
     */
    fun reset(untilRtp: Long = -1L) {
        synchronized(seqLock) {
            reorder.reset()
            lastEmitRtp = -1L
            lastAudioNs = 0L
        }
        flushRtp = untilRtp
        pcmFrames.clear(keepSync = false)
        updateWindow()
        log("[sync] reset: queue cleared" + if (untilRtp >= 0) ", dropping audio before rtp=$untilRtp" else "")
    }

    @Synchronized
    fun stopAll() {
        for (s in listOf(timingSocket, dataSocket, controlSocket)) {
            try {
                s?.close()
            } catch (e: Exception) {
                // 終了時の例外は無視する。
            }
        }
        timingSocket = null
        dataSocket = null
        controlSocket = null
        stopTimingQueries()
    }

    /** 時刻の問い合わせの世代(始める・やめるたびに増える。前の相手への問い合わせはそこで終わる) */
    private val timingGen = java.util.concurrent.atomic.AtomicInteger()

    /**
     * 送信元へ時刻を問い合わせる(0x80 0xD2)。AirPlay の受信機は自分から送信元の timingPort に問い合わせる決まりで、
     * iPhone などは、問い合わせが来ないと音声の準備(SETUP)に進まない(shairport-sync・UxPlay も問い合わせる)。
     * 最初は 0.2 秒ごとに数回、そのあとは 3 秒ごと
     */
    fun startTimingQueries(peer: java.net.InetAddress, port: Int) {
        if (port !in 1..65535) return
        val to = java.net.InetSocketAddress(peer, port)
        log("[ntp] querying sender time at ${peer.hostAddress}:$port")
        // つなぎ直しのたびに、新しい相手へすぐに問い合わせる。以前は、前のつなぎの問い合わせが 3 秒の間隔に
        // 入っていると、新しい相手への最初の問い合わせも最大 3 秒遅れ、送信元が待ち切れずに切ることがあった
        val gen = timingGen.incrementAndGet()
        safeThread("airplay-timing-query") {
            var n = 0
            while (timingGen.get() == gen) {
                val sock = timingSocket ?: break
                val req = buildTimingRequest()
                try {
                    sock.send(DatagramPacket(req, req.size, to))
                } catch (e: Exception) {
                    if (n < 3) log("[ntp] query send error: ${e.message}")
                }
                n++
                Thread.sleep(if (n < 5) 200L else 3000L)
            }
        }
    }

    /** 時刻の問い合わせをやめる(送信元が終わったとき) */
    fun stopTimingQueries() {
        timingGen.incrementAndGet()
    }

    /** 受け取りに失敗したとき: 閉じたのなら true(終わる)。Wi-Fi の切り替わりなどの一時的な失敗なら、少し待って続ける */
    private fun receiveEnded(sock: DatagramSocket): Boolean {
        if (sock.isClosed) return true
        Thread.sleep(100)
        return false
    }

    // ---------- タイミング (NTP) ----------

    @Synchronized
    fun startTiming() {
        if (timingSocket != null) return
        val sock = udp(UDP_TIMING_PORT)
        timingSocket = sock
        log("[ntp] timing server on :$UDP_TIMING_PORT")
        safeThread("airplay-timing") {
            val buf = ByteArray(64)
            var count = 0L
            var replies = 0L
            while (true) {
                val packet = DatagramPacket(buf, buf.size)
                try {
                    sock.receive(packet)
                } catch (e: Exception) {
                    if (receiveEnded(sock)) return@safeThread
                    continue
                }
                // 送信元からの答え(こちらの問い合わせへの返事)には答えない(答え合って止まらなくなるため)
                if (packet.length >= 2 && (buf[1].toInt() and 0x7F) == 0x53) {
                    replies++
                    if (replies <= 2) log("[ntp] reply #$replies from sender ${packet.address}")
                    continue
                }
                count++
                if (count <= 5) log("[ntp] request #$count len=${packet.length} from ${packet.address}")
                val resp = buildTimingResponse(buf, packet.length) ?: continue
                try {
                    sock.send(DatagramPacket(resp, resp.size, packet.address, packet.port))
                } catch (e: Exception) {
                    log("[ntp] reply write error: ${e.message}")
                }
            }
        }
    }

    // ---------- 制御 (受けて捨てる) ----------

    @Synchronized
    fun startDataControl() {
        if (dataSocket == null) {
            val sock = udp(UDP_DATA_PORT)
            // (Wi-Fi がまとめて届けたときに、あふれて捨てられないよう大きめに)
            runCatching { sock.receiveBufferSize = 512 * 1024 }
            dataSocket = sock
            log("[rtp] data server on :$UDP_DATA_PORT")
            safeThread("airplay-data", log, audio = true) { dataLoop(sock) }
        }
        if (controlSocket == null) {
            val sock = udp(UDP_CONTROL_PORT)
            controlSocket = sock
            log("[ctrl] control server on :$UDP_CONTROL_PORT")
            safeThread("airplay-control", log, audio = true) {
                // (送り直しの音声も、ここに届く。圧縮されていない 1 パケットは 1,400 バイトを超えるので、小さいと後ろが切れて雑音や途切れになる)
                val buf = ByteArray(4096)
                var count = 0L
                while (true) {
                    val packet = DatagramPacket(buf, buf.size)
                    try {
                        sock.receive(packet)
                    } catch (e: Exception) {
                        if (receiveEnded(sock)) return@safeThread
                        continue
                    }
                    if (!fromPeer(packet)) continue
                    count++
                    if (count <= 3) {
                        val head = buf.copyOf(minOf(20, packet.length))
                        log("[ctrl] pkt #$count len=${packet.length} first bytes: ${head.joinToString("") { "%02x".format(it) }}")
                    }
                    // 送り直しを頼む先(送信側の制御ポート)を覚える
                    senderControl = java.net.InetSocketAddress(packet.address, packet.port)
                    // sync パケット(0x54。AirPlay 2 は 0x57): 送信側で今鳴っているべき RTP の時刻。再生の位置合わせに使う
                    // (AirPlay 2 の時刻は PTP の時計なので使えない。届いた時刻で合わせる)
                    val ptype = buf[1].toInt() and 0x7F
                    if (packet.length >= 20 && (ptype == 0x54 || ptype == 0x57)) {
                        // AirPlay 2 の位置は、決まった遅れ(11035 サンプル)を引いて読む(shairport-sync と同じ)
                        val rtpNow = (u32(buf, 4) - (if (ptype == 0x57) AP2_LATENCY_OFFSET else 0L)) and 0xFFFFFFFFL
                        val rtpNext = u32(buf, 16)
                        val first = !pcmFrames.hasSync || (buf[0].toInt() and 0x10) != 0
                        val latency = (rtpNext - rtpNow) and 0xFFFFFFFFL
                        // (5 秒より大きい値は、書き方の違う送信元と見なして使わない)
                        pcmFrames.senderLatency = if (latency in 1..220500L) latency else -1L
                        pcmFrames.setSync(rtpNow)
                        updateWindow()
                        if (first) {
                            val latencyMs = latency * 1000 / 44100
                            log("[sync] sync from sender: rtp=$rtpNow, sender latency=$latencyMs ms")
                        }
                    }
                    // 送り直された音声: 先頭 4 バイトの後に、元の RTP パケットがそのまま入っている
                    if (packet.length > 16 && (buf[1].toInt() and 0x7F) == 0x56) {
                        resent++
                        onRtp(buf.copyOfRange(4, packet.length))
                    }
                }
            }
        }
    }

    private fun dataLoop(sock: DatagramSocket) {
        val buf = ByteArray(4096)
        while (true) {
            val packet = DatagramPacket(buf, buf.size)
            try {
                sock.receive(packet)
            } catch (e: Exception) {
                if (receiveEnded(sock)) return
                continue
            }
            if (!fromPeer(packet)) continue
            val n = packet.length
            if ((aesKey == null || aesIV == null) && chachaKey == null && !unencrypted) continue
            dataPkts++
            if (dataPkts <= 3) log("[rtp] pkt #$dataPkts len=$n")
            if (n <= 12) continue
            onRtp(buf.copyOf(n))
            if (dataPkts % 500 == 0L) {
                val st = synchronized(seqLock) {
                    "lost=${reorder.lost}, late=${reorder.late}, resend requests=${reorder.requests}, retries=${reorder.retries}, " +
                        "resyncs=${reorder.resyncs}, waiting=${reorder.waiting}, window=${reorder.window}"
                }
                log("[rtp] $dataPkts packets, peak=$peak, decode errors=$decodeErrs, $st, resent=$resent, queued=${pcmFrames.size()}")
                peak = 0
            }
        }
    }

    /** RTP パケット 1 つ(データポートか、送り直し)を、番号順に並べて出す */
    private fun onRtp(pkt: ByteArray) {
        if (pkt.size <= 12) return
        val seq = ((pkt[2].toInt() and 0xFF) shl 8) or (pkt[3].toInt() and 0xFF)
        synchronized(seqLock) { reorder.onPacket(seq, pkt) }
    }

    private fun u32(b: ByteArray, o: Int): Long =
        ((b[o].toLong() and 0xFF) shl 24) or ((b[o + 1].toLong() and 0xFF) shl 16) or
            ((b[o + 2].toLong() and 0xFF) shl 8) or (b[o + 3].toLong() and 0xFF)

    private fun emit(pkt: ByteArray) {
        val ck = chachaKey
        val key = aesKey
        val iv = aesIV
        if (ck == null && (key == null || iv == null) && !unencrypted) return
        val rtp = u32(pkt, 4)
        // FLUSH より前の音が遅れて届いたものは捨てる
        val f = flushRtp
        if (f >= 0) {
            if (((rtp - f) and 0xFFFFFFFFL) >= 0x80000000L) return
            flushRtp = -1L
        }
        lastEmitRtp = rtp
        val now = System.nanoTime()
        if (lastAudioNs == 0L || now - lastAudioNs > AUDIO_GAP_NS) onAudioStart?.invoke()
        lastAudioNs = now
        // 復号の部品は使い回す(パケットごとに作り直さない)。ヘッダー(12 バイト)の後ろをそのまま復号する
        val plain = if (ck != null) {
            // AirPlay 2: 暗号文とタグのあとに、nonce の後ろ 8 バイト。追加データは RTP ヘッダーの 4〜12 バイト目
            if (pkt.size < 12 + 16 + 8) return
            val nonce = ByteArray(12)
            System.arraycopy(pkt, pkt.size - 8, nonce, 4, 8)
            try {
                HapCrypto.open(ck, nonce, pkt, 12, pkt.size - 12 - 8, pkt.copyOfRange(4, 12))
            } catch (e: Exception) {
                decodeErrs++
                return
            }
        } else if (key != null && iv != null) {
            raopCipher.process(key, iv, pkt, 12, pkt.size - 12)
        } else {
            pkt.copyOfRange(12, pkt.size)
        }
        val dec = decoder
        if (dec != null && streamCt == 2) {
            val pcm = decodeFrame(dec, plain, dataPkts)
            if (pcm != null && pcm.isNotEmpty()) offer(pcm, rtp)
        }
    }

    /** 届かなかった 1 パケット分の無音(時間がずれないように) */
    private fun emitSilence() {
        val spf = if (streamSpf > 0) streamSpf else 352
        val rtp = if (lastEmitRtp >= 0) (lastEmitRtp + spf) and 0xFFFFFFFFL else -1L
        if (rtp >= 0) lastEmitRtp = rtp
        offer(ByteArray(spf * 2 * 2), rtp)
    }

    /** 再生側は 1 フレーム 352 サンプルまでなので、長いパケットは分けて入れる */
    private fun offer(pcm: ByteArray, rtp: Long) {
        val step = CHUNK * 4
        if (pcm.size <= step) { pcmFrames.offer(pcm, rtp); return }
        var o = 0
        while (o < pcm.size) {
            val e = minOf(o + step, pcm.size)
            pcmFrames.offer(pcm.copyOfRange(o, e), if (rtp < 0) rtp else (rtp + o / 4) and 0xFFFFFFFFL)
            o = e
        }
    }

    /** 送信側に、抜けた番号の送り直しを頼む(RAOP の 0x55)。送り先が分からなければ頼まない */
    private fun requestResend(first: Int, count: Int) {
        val to = senderControl ?: return
        val sock = controlSocket ?: return
        val c = count.coerceIn(1, 128)
        val req = ByteArray(8)
        req[0] = 0x80.toByte()
        req[1] = (0x55 or 0x80).toByte()
        resendSeq = (resendSeq + 1) and 0xFFFF
        req[2] = (resendSeq shr 8).toByte(); req[3] = resendSeq.toByte()
        req[4] = (first shr 8).toByte(); req[5] = first.toByte()
        req[6] = (c shr 8).toByte(); req[7] = c.toByte()
        runCatching { sock.send(DatagramPacket(req, req.size, to)) }
    }

    /** ALAC フレームを 1 つデコードし、インターリーブ 16bit LE の PCM にする。 */
    private fun decodeFrame(dec: AlacDecoder, frame: ByteArray, pktNo: Long): ByteArray? {
        val samples: Int
        try {
            samples = dec.decodePacket(frame, 0, frame.size)
        } catch (e: Exception) {
            decodeErrs++
            if (decodeErrs <= 3) log("[alac] decode error: ${e.message}")
            return null
        }
        if (samples <= 0) return null
        val ch = dec.channels
        val out = ByteArray(samples * ch * 2)
        var o = 0
        for (i in 0 until samples) {
            for (c in 0 until ch) {
                val v = dec.samples[c][i]
                val a = if (v < 0) -v else v
                if (a > peak) peak = a
                out[o++] = (v and 0xFF).toByte()
                out[o++] = ((v ushr 8) and 0xFF).toByte()
            }
        }
        if (pktNo <= 3) log("[rtp] pkt #$pktNo decoded pcm=${out.size} bytes, decode errors=$decodeErrs")
        return out
    }

    companion object {
        /**
         * RTSP の相手(peer)と同じ機器から届いたとみなせるか。
         * IPv6 では 1 台がアドレスをいくつも持ち、RTSP と音声で違うことがあるので、上位 64 bit が同じか、
         * IPv4 と IPv6 で種類が違うときは受け付ける(断って無音になるのを避けるため)
         */
        fun samePeer(peer: java.net.InetAddress?, from: java.net.InetAddress?): Boolean {
            if (peer == null || from == null || peer == from) return true
            val a = peer.address
            val b = from.address
            if (a.size != b.size) return true
            return a.size == 16 && (0 until 8).all { a[it] == b[it] }
        }

        /** 1 パケットのサンプル数の上限(ふつうは 352) */
        const val MAX_SPF = 4096L
        private const val CHUNK = 352
        const val UDP_TIMING_PORT = 6002
        const val UDP_CONTROL_PORT = 6001
        const val UDP_DATA_PORT = 6000
        /** 並べ直しで待つパケットの数の標準(約 0.2 秒分) */
        const val REORDER_WINDOW = 24
        /** 送信側が先に送ってくるときに、並べ直しで待つパケットの数の上限(約 1.9 秒分) */
        const val MAX_WINDOW = 240
        /** 抜けたところを、鳴らす(出力に渡す)どれだけ前にあきらめるか(ミリ秒) */
        const val GIVE_UP_MARGIN_MS = 80L
        /** AirPlay 2 の sync の位置に含まれる、決まった遅れ(サンプル) */
        const val AP2_LATENCY_OFFSET = 11035L
        /** これより長く音声が途切れたあとに届いたら、また送り始めたと見なす */
        const val AUDIO_GAP_NS = 700_000_000L

        private const val NTP_EPOCH_OFFSET = 2208988800L // 1900 年から 1970 年までの秒数

        /** NTP の現在時刻 (秒, 小数部)。ミリ秒精度で十分間に合う。 */
        private fun ntpNow(): Pair<Long, Long> {
            val nowMs = System.currentTimeMillis()
            val sec = nowMs / 1000 + NTP_EPOCH_OFFSET
            val frac = (nowMs % 1000) * (1L shl 32) / 1000
            return sec to frac
        }

        /**
         * タイミング要求への応答を作る (GoAirPlay の runTimingServer の移植)。
         * 32 バイト未満なら null。
         */
        /** 時刻の問い合わせ(32 バイト。送った時刻を 24..31 に入れる) */
        fun buildTimingRequest(): ByteArray {
            val b = ByteArray(32)
            b[0] = 0x80.toByte()
            b[1] = 0xD2.toByte()
            b[3] = 0x07
            val (sec, frac) = ntpNow()
            putU32(b, 24, sec)
            putU32(b, 28, frac)
            return b
        }

        fun buildTimingResponse(req: ByteArray, n: Int): ByteArray? {
            // 問い合わせ(0xD2)にだけ答える
            if (n < 32 || (req[1].toInt() and 0x7F) != 0x52) return null
            val res = ByteArray(32)
            System.arraycopy(req, 0, res, 0, minOf(n, 32))
            val (recvSec, recvFrac) = ntpNow()
            res[0] = 0x80.toByte()
            res[1] = 0xD3.toByte() // タイミング応答
            // origin = クライアントの送信時刻 (要求の 24..31 バイト)
            System.arraycopy(req, 24, res, 8, 8)
            putU32(res, 16, recvSec)
            putU32(res, 20, recvFrac)
            val (sendSec, sendFrac) = ntpNow()
            putU32(res, 24, sendSec)
            putU32(res, 28, sendFrac)
            return res
        }

        private fun putU32(b: ByteArray, off: Int, v: Long) {
            b[off] = (v ushr 24).toByte()
            b[off + 1] = (v ushr 16).toByte()
            b[off + 2] = (v ushr 8).toByte()
            b[off + 3] = v.toByte()
        }

        /**
         * RAOP の音声ペイロードを復号する: 16 バイトブロック分は AES-CBC、
         * 端数のブロックはそのまま (GoAirPlay の decryptRAOP の移植)。
         */
        fun decryptRaop(key: ByteArray, iv: ByteArray, payload: ByteArray): ByteArray =
            RaopCipher(Cipher.DECRYPT_MODE).process(key, iv, payload)
    }

    /** openRaw 専用に使う、読み取りをしない RandomInput。 */
    internal object EmptyRandomInput : com.uyatame.ucrt.player.RandomInput {
        override val size: Long = 0
        override fun read(pos: Long, b: ByteArray, off: Int, len: Int): Int = -1
    }
}
