package com.uyatame.ucrt.airplay

import com.uyatame.ucrt.player.AlacDecoder
import java.net.DatagramPacket
import java.net.DatagramSocket
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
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

    /** デコード済み PCM フレームのキュー。1 フレーム = spf サンプル × 全 ch。 */
    internal class FrameQueue(private val capacityFrames: Int) {
        private val frames = ArrayDeque<ByteArray>()

        @Synchronized
        fun offer(frame: ByteArray) {
            while (frames.size >= capacityFrames) frames.removeFirst() // 古いものから捨てる
            frames.addLast(frame)
            @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
            (this as Object).notifyAll()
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
            return if (frames.isEmpty()) null else frames.removeFirst()
        }

        @Synchronized
        fun clear() {
            frames.clear()
        }

        /** たまっているフレーム数 */
        @Synchronized
        fun size(): Int = frames.size
    }

    /**
     * 約 3 秒分 (352 サンプル/フレーム ≒ 8ms なので 375 フレーム)。いつもは取り出す側(AirPlayPcmDecoder)が
     * 0.2 秒前後に保つので、ここまでたまるのは取り出しが止まっているときだけ(あふれたら古いものから捨てる)
     */
    val pcmFrames = FrameQueue(375)

    // ---- 並べ直し(RTP の番号順に出す。届かなかったものは送り直しを頼み、それでも来なければ無音で埋める) ----
    /** 次に出す番号(-1 = まだ分からない) */
    private var nextSeq = -1
    /** 先に届いた分(番号 → 復号前のペイロード) */
    private val early = java.util.TreeMap<Int, ByteArray>()
    /** 送信側の制御ポート(送り直しを頼む先。制御パケットが来たところから知る) */
    @Volatile private var senderControl: java.net.InetSocketAddress? = null
    private var resendSeq = 0
    private var lostPkts = 0L
    private var lateDropped = 0L
    private var resent = 0L
    private val seqLock = Any()

    @Volatile
    private var aesKey: ByteArray? = null

    @Volatile
    private var aesIV: ByteArray? = null

    @Volatile
    private var streamCt: Int = 0

    @Volatile
    private var streamSpf: Int = 0

    private var timingSocket: DatagramSocket? = null
    private var dataSocket: DatagramSocket? = null
    private var controlSocket: DatagramSocket? = null

    // 統計 (データスレッドだけが触る)
    private var dataPkts = 0L
    private var decodeErrs = 0L
    private var peak = 0

    fun setKey(key: ByteArray, iv: ByteArray) {
        aesKey = key.copyOf()
        aesIV = iv.copyOf()
    }

    /** SETUP 2 の音声ストリーム設定。ct=2 (ALAC) ならデコーダーを用意する。 */
    fun configure(ct: Int, spf: Int) {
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

    private var decoder: AlacDecoder? = null

    /** TEARDOWN・FLUSH 時: 溜まった音を捨てる (ソケットは生かしたまま)。並べ直しも始めから */
    fun reset() {
        synchronized(seqLock) {
            nextSeq = -1
            early.clear()
        }
        pcmFrames.clear()
    }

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
            while (true) {
                val packet = DatagramPacket(buf, buf.size)
                try {
                    sock.receive(packet)
                } catch (e: Exception) {
                    return@safeThread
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
            dataSocket = sock
            log("[rtp] data server on :$UDP_DATA_PORT")
            safeThread("airplay-data") { dataLoop(sock) }
        }
        if (controlSocket == null) {
            val sock = udp(UDP_CONTROL_PORT)
            controlSocket = sock
            log("[ctrl] control server on :$UDP_CONTROL_PORT")
            safeThread("airplay-control") {
                val buf = ByteArray(1024)
                var count = 0L
                while (true) {
                    val packet = DatagramPacket(buf, buf.size)
                    try {
                        sock.receive(packet)
                    } catch (e: Exception) {
                        return@safeThread
                    }
                    count++
                    if (count <= 3) {
                        val head = buf.copyOf(minOf(20, packet.length))
                        log("[ctrl] pkt #$count len=${packet.length} first bytes: ${head.joinToString("") { "%02x".format(it) }}")
                    }
                    // 送り直しを頼む先(送信側の制御ポート)を覚える
                    senderControl = java.net.InetSocketAddress(packet.address, packet.port)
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
                return
            }
            val n = packet.length
            if (aesKey == null || aesIV == null) continue
            dataPkts++
            if (dataPkts <= 3) log("[rtp] pkt #$dataPkts len=$n")
            if (n <= 12) continue
            onRtp(buf.copyOf(n))
            if (dataPkts % 500 == 0L) {
                log("[rtp] $dataPkts packets, peak=$peak, decode errors=$decodeErrs, lost=$lostPkts, late=$lateDropped, resent=$resent, queued=${pcmFrames.size()}")
                peak = 0
            }
        }
    }

    /** RTP パケット 1 つ(データポートか、送り直し)を、番号順に並べて出す */
    private fun onRtp(pkt: ByteArray) {
        if (pkt.size <= 12) return
        val seq = ((pkt[2].toInt() and 0xFF) shl 8) or (pkt[3].toInt() and 0xFF)
        synchronized(seqLock) {
            if (nextSeq < 0) nextSeq = seq
            val d = seqDiff(seq, nextSeq)
            when {
                // 出し終えた番号(遅れて届いた・2 回届いた)は捨てる
                d < 0 -> { lateDropped++; return }
                d == 0 -> {
                    emit(pkt)
                    nextSeq = (nextSeq + 1) and 0xFFFF
                }
                else -> {
                    // 先に届いた: とっておき、抜けた番号の送り直しを頼む(初めて気づいたときだけ)
                    if (!early.containsKey(seq)) {
                        if (early.isEmpty()) requestResend(nextSeq, d)
                        early[seq] = pkt
                    }
                }
            }
            // 続きの番号がそろっていれば出す
            while (true) {
                val p = early.remove(nextSeq) ?: break
                emit(p)
                nextSeq = (nextSeq + 1) and 0xFFFF
            }
            // 待ちすぎ(約 0.2 秒分先まで届いた)なら、抜けた分は無音で埋めて進む
            while (early.isNotEmpty() && seqDiff(early.lastKey(), nextSeq) > REORDER_WINDOW) {
                emitSilence()
                lostPkts++
                nextSeq = (nextSeq + 1) and 0xFFFF
                while (true) {
                    val p = early.remove(nextSeq) ?: break
                    emit(p)
                    nextSeq = (nextSeq + 1) and 0xFFFF
                }
            }
        }
    }

    /** 番号の差(16bit で一周するのを考える) */
    private fun seqDiff(a: Int, b: Int): Int {
        var d = (a - b) and 0xFFFF
        if (d >= 0x8000) d -= 0x10000
        return d
    }

    private fun emit(pkt: ByteArray) {
        val key = aesKey ?: return
        val iv = aesIV ?: return
        val plain = decryptRaop(key, iv, pkt.copyOfRange(12, pkt.size))
        val dec = decoder
        if (dec != null && streamCt == 2) {
            val pcm = decodeFrame(dec, plain, dataPkts)
            if (pcm != null && pcm.isNotEmpty()) pcmFrames.offer(pcm)
        }
    }

    /** 届かなかった 1 パケット分の無音(時間がずれないように) */
    private fun emitSilence() {
        val spf = if (streamSpf > 0) streamSpf else 352
        pcmFrames.offer(ByteArray(spf * 2 * 2))
    }

    /** 送信側に、抜けた番号の送り直しを頼む(RAOP の 0x55)。送り先が分からなければ頼まない */
    private fun requestResend(first: Int, count: Int) {
        val to = senderControl ?: return
        val sock = controlSocket ?: return
        val c = count.coerceIn(1, REORDER_WINDOW)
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
        const val UDP_TIMING_PORT = 6002
        const val UDP_CONTROL_PORT = 6001
        const val UDP_DATA_PORT = 6000
        /** 並べ直しで待つパケットの数(約 0.2 秒分) */
        const val REORDER_WINDOW = 24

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
        fun buildTimingResponse(req: ByteArray, n: Int): ByteArray? {
            if (n < 32) return null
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
        fun decryptRaop(key: ByteArray, iv: ByteArray, payload: ByteArray): ByteArray {
            val out = payload.copyOf()
            val blocks = payload.size / 16
            if (blocks == 0) return out
            val cipher = Cipher.getInstance("AES/CBC/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            val dec = cipher.doFinal(payload, 0, blocks * 16)
            System.arraycopy(dec, 0, out, 0, dec.size)
            return out
        }
    }

    /** openRaw 専用に使う、読み取りをしない RandomInput。 */
    private object EmptyRandomInput : com.uyatame.ucrt.player.RandomInput {
        override val size: Long = 0
        override fun read(pos: Long, b: ByteArray, off: Int, len: Int): Int = -1
    }
}
