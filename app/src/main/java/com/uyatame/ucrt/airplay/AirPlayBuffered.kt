package com.uyatame.ucrt.airplay

import com.uyatame.ucrt.player.AlacDecoder
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.net.ServerSocket
import java.net.Socket

/** 1 パケットの音声(圧縮)を PCM(16 bit LE・インターリーブ)にする */
internal interface PacketDecoder {
    /** デコードした PCM(コーデックの遅れで、まだ出ないときは null) */
    fun decode(payload: ByteArray): ByteArray?
    fun close() {}
}

/** ALAC(44.1 kHz・16 bit・2 ch。AirPlay の決まった形) */
internal class AlacPacketDecoder(spf: Int) : PacketDecoder {
    private val dec = AlacDecoder(AirPlayStream.EmptyRandomInput).apply {
        openRaw(frameLength = spf, bitDepth = 16, pb = 40, mb = 10, kb = 14, channels = 2, sampleRate = 44100)
    }

    override fun decode(payload: ByteArray): ByteArray? {
        val n = dec.decodePacket(payload, 0, payload.size)
        if (n <= 0) return null
        val ch = dec.channels
        val out = ByteArray(n * ch * 2)
        var o = 0
        for (i in 0 until n) {
            for (c in 0 until ch) {
                val v = dec.samples[c][i]
                out[o++] = (v and 0xFF).toByte()
                out[o++] = ((v ushr 8) and 0xFF).toByte()
            }
        }
        return out
    }
}

/**
 * AirPlay 2 のバッファ再生の音声(type 103)。
 * 送信元は、暗号化した音声を TCP で、鳴らすよりずっと先まで送ってくる(最大 audioBufferSize)。
 * 受け取るスレッドは、届いたものを圧縮されたまま、知らせた量(bufferSize)までためる。Wi-Fi が数十秒途切れても、
 * ためた分で鳴らし続けられる(以前は、デコードした約 10 秒分だけだった)。
 * デコードするスレッドは、そこから順に取り出して復号・デコードし、352 サンプルずつに分けて再生のキューへ入れる。
 * ためる場所がいっぱいなら TCP を読むのを待つ(送信元はそれを見て送るのを待つ。捨てない)。
 *
 * 何をいつ鳴らすかは SETRATEANCHORTIME(rtpTime を、送信元の PTP の時計の networkTime に鳴らす)で決まる。
 * Android のアプリは PTP のポート(319・320)を使えないので、ks-airplay-receiver と同じく、
 * 指示の rtpTime から、たまっている音を順に鳴らす(1 台で鳴らす。複数の部屋で合わせることはしない)。
 *
 * パケット: 2 バイトの長さ(ビッグエンディアン、自分を含む)・12 バイトの RTP ヘッダー・暗号文と 16 バイトのタグ・
 * nonce の後ろ 8 バイト。鍵は SETUP の shk、追加データは RTP ヘッダーの 4〜12 バイト目。
 * ks-airplay-receiver(GPL-3.0)の BufferedSession を参考にした
 */
internal class AirPlayBuffered(
    key: ByteArray,
    private val ct: Int,
    spf: Int,
    private val frames: AirPlayStream.FrameQueue,
    bindAddress: java.net.InetAddress?,
    private val newDecoder: (ct: Int, spf: Int) -> PacketDecoder?,
    private val log: (String) -> Unit,
    /** 圧縮されたままためる量の上限(バイト。SETUP の答えで送信元へ知らせる量と同じにする) */
    private val bufferSize: Long = 8L * 1024 * 1024,
) {
    private val key = key.copyOf()
    private val spf = if (spf > 0) spf else if (ct == 2) 352 else 1024
    init {
        // (待ち受けを開く前に確かめる。あとで断ると、開いた待ち受けが残る)
        require(this.key.size == 32) { "shk must be 32 bytes" }
        require(this.spf in 1..MAX_SPF) { "spf ${this.spf} out of range" }
    }

    private val server = ServerSocket(0, 2, bindAddress)
    @Volatile private var running = true
    @Volatile private var connection: Socket? = null

    /** この番号より前(FLUSHBUFFERED の flushUntilSeq。その番号は含まない)の、まだ届いていないパケットは捨てる。-1 なら捨てない */
    private var dropUntilSeq = -1
    /** この範囲(終わりの番号は含まない)のパケットは捨てる(先に送られていた次の曲を差し替えるとき) */
    private val dropRanges = ArrayList<IntArray>()
    /** デコーダーを作り直す(FLUSH のあと。AAC の続きを引きずらないように) */
    private var resetDecoder = false
    /** 圧縮されたままためているパケット(届いた順)と、その合計バイト数 */
    private val waiting = ArrayDeque<ByteArray>()
    private var waitingBytes = 0L
    /** dropUntilSeq・dropRanges・resetDecoder・waiting を守る */
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private val lock = Object()

    @Volatile var packets = 0L
        private set
    @Volatile var badPackets = 0L
        private set

    val dataPort: Int get() = server.localPort

    /** 鳴らす指示(SETRATEANCHORTIME)が来たか */
    @Volatile private var started = false
    private var checks = 0

    /** 送信元の生存確認(2 秒ごと)のたびに呼ぶ。つながったのに鳴らす指示が来ないときに、様子を記録する */
    fun noteFeedback() {
        if (started) return
        checks++
        if (checks == 3 || checks % 15 == 0) log("[ap2] still no play command from the sender (packets=$packets, stored=${storedBytes / 1024}KB, data ${if (connection != null) "connected" else "not connected"})")
    }

    /** 圧縮されたままためているバイト数 */
    val storedBytes: Long get() = synchronized(lock) { waitingBytes }

    init {
        frames.buffered = true
        frames.paused = true
        safeThread("airplay-buffered", log, audio = true) { acceptLoop() }
        safeThread("airplay-buffered-dec", log, audio = true) { decodeLoop() }
        log("[ap2] buffered audio on :${server.localPort} (ct=$ct spf=${this.spf}, up to ${bufferSize / 1024} KB)")
    }

    /**
     * SETRATEANCHORTIME。rtpTime を鳴らす時刻(PTP の時計)は使えないので、rtpTime からすぐに続けて鳴らす。
     * rate 0 は一時停止(ためた音は残す)、1 は再生
     */
    fun setAnchor(rtpTime: Long?, rate: Int?) {
        started = true
        // (指示の時刻(PTP)は使えないので、1 台で鳴らすスピーカーとして、この rtpTime から続けて鳴らす)
        if (rtpTime != null) frames.startAt(rtpTime)
        if (rate != null) frames.paused = rate == 0
        log("[ap2] anchor rtp=${rtpTime ?: "-"} rate=${rate ?: "-"} queued=${frames.size()} stored=${storedBytes / 1024}KB")
    }

    /**
     * FLUSHBUFFERED。fromSeq があれば、その範囲(untilSeq は含まない)だけ捨てる。無ければ untilSeq より前をすべて捨て、
     * 次の指示(SETRATEANCHORTIME)まで止める。untilSeq のパケットは次に鳴らす音の頭なので、捨てない(shairport-sync と同じ。
     * 以前はこれも捨てていて、曲送り・早送りのたびに頭の約 23 ms が欠けていた)
     */
    fun flush(fromSeq: Int, untilSeq: Int) {
        val until = untilSeq and SEQ_MASK
        var stored = 0
        val queued: Int
        synchronized(lock) {
            if (fromSeq < 0) {
                // (0 は番号の指定が無いのと同じ。いまためている分だけを捨てる)
                val before: (Int) -> Boolean = { until == 0 || seqDiff(it, until) < 0 }
                dropUntilSeq = if (until == 0) -1 else until
                dropRanges.clear()
                resetDecoder = true
                frames.paused = true
                stored = dropWaiting(before)
                queued = frames.flushTagged(before)
            } else {
                val range = intArrayOf(fromSeq and SEQ_MASK, until)
                dropRanges.add(range)
                if (dropRanges.size > 16) dropRanges.removeAt(0)
                stored = dropWaiting { inRange(it, range) }
                queued = frames.dropTagged { it >= 0 && inRange(it, range) }
            }
        }
        log("[ap2] flush ${if (fromSeq < 0) "" else "from seq ${fromSeq and SEQ_MASK} "}until seq $until: dropped $stored stored packets, $queued queued frames")
    }

    /** ためているパケットから、番号が条件に合うものを捨てる(lock の中で呼ぶ) */
    private fun dropWaiting(pred: (Int) -> Boolean): Int {
        var n = 0
        val it = waiting.iterator()
        while (it.hasNext()) {
            val p = it.next()
            if (pred(seqOf(p))) { it.remove(); waitingBytes -= p.size; n++ }
        }
        if (n > 0) lock.notifyAll()
        return n
    }

    fun close() {
        if (!running) return
        running = false
        runCatching { server.close() }
        runCatching { connection?.close() }
        synchronized(lock) {
            waiting.clear()
            waitingBytes = 0
            lock.notifyAll()
        }
        frames.wakeAll()
    }

    private fun acceptLoop() {
        while (running) {
            val s = try {
                server.accept()
            } catch (e: Exception) {
                return
            }
            connection = s
            readLoop(s)
        }
    }

    /** 届いたパケットを、圧縮されたままためる */
    private fun readLoop(s: Socket) {
        try {
            s.tcpNoDelay = true
            s.receiveBufferSize = 256 * 1024
            val input = DataInputStream(BufferedInputStream(s.getInputStream(), 65536))
            log("[ap2] sender connected for buffered audio")
            while (running) {
                val length = input.readUnsignedShort()
                if (length < 2 + 12 + 16 + 8) {
                    // (短すぎるもの。skipBytes は途中までしか飛ばさないことがあり、区切りがずれるので、読み切る)
                    if (length > 2) input.readFully(ByteArray(length - 2))
                    continue
                }
                val packet = ByteArray(length - 2)
                input.readFully(packet)
                packets++
                synchronized(lock) {
                    while (running && waitingBytes >= bufferSize) lock.wait(500)
                    if (!running) return
                    // (捨てると決まっているものは、ためない)
                    if (!dropped(seqOf(packet))) {
                        waiting.addLast(packet)
                        waitingBytes += packet.size
                        lock.notifyAll()
                    }
                }
                if (packets % 2000 == 0L) {
                    log("[ap2] $packets packets, bad=$badPackets, stored=${storedBytes / 1024}KB, queued=${frames.size()} frames (~${frames.size() * CHUNK / 44100}s)")
                }
            }
        } catch (e: EOFException) {
            // 送信元が閉じた(ためた分は、このあとも鳴らす)
        } catch (e: Exception) {
            if (running) log("[ap2] buffered audio connection ended: ${e.message}")
        } finally {
            runCatching { s.close() }
        }
    }

    /** ためたパケットを順に取り出し、復号・デコードして再生のキューへ入れる */
    private fun decodeLoop() {
        var decoder: PacketDecoder? = null
        // デコーダーの出力を待っているパケットの RTP の時刻(AAC はデコードが遅れて出る)
        val pending = ArrayDeque<Long>()
        val pendingSeq = ArrayDeque<Int>()
        try {
            decoder = newDecoder(ct, spf)
            if (decoder == null) {
                log("[ap2] no decoder for ct=$ct")
                return
            }
            while (running) {
                val packet: ByteArray
                val reset: Boolean
                var epoch: Int
                synchronized(lock) {
                    while (running && waiting.isEmpty()) lock.wait(1000)
                    if (!running) return
                    packet = waiting.removeFirst()
                    waitingBytes -= packet.size
                    lock.notifyAll()
                    reset = resetDecoder
                    resetDecoder = false
                    epoch = frames.dropEpoch
                }
                if (reset) {
                    pending.clear()
                    pendingSeq.clear()
                    decoder?.close()
                    decoder = newDecoder(ct, spf)
                }
                if (decoder == null) {
                    // (作り直せなかった: 終わりにせず、少し待って、次のパケットでまた作る)
                    log("[ap2] decoder could not be created again; retrying")
                    Thread.sleep(200)
                    decoder = newDecoder(ct, spf)
                }
                val dec = decoder ?: continue
                val seq = seqOf(packet)
                val payload = try {
                    decrypt(packet)
                } catch (e: Exception) {
                    badPackets++
                    if (badPackets <= 3) log("[ap2] packet $seq failed to decrypt")
                    continue
                }
                pending.addLast(u32(packet, 4))
                pendingSeq.addLast(seq)
                val pcm = try {
                    dec.decode(payload)
                } catch (e: Exception) {
                    if (badPackets++ < 3) log("[ap2] decode failed: ${e.message}")
                    // (このパケットの音は出てこない。残しておくと、あとの音の時刻がずれていく)
                    pending.removeLast(); pendingSeq.removeLast()
                    null
                }
                if (pcm == null || pcm.isEmpty()) {
                    // (コーデックが飲み込んだパケット。待ちが長くなりすぎないように)
                    while (pending.size > 8) { pending.removeFirst(); pendingSeq.removeFirst() }
                    continue
                }
                val n = pcm.size / 4
                // コーデックの遅れ: 出てきた音は、待っている一番古いパケットのもの。何パケット分か数えて外す
                val startRtp = pending.removeFirst()
                val startSeq = pendingSeq.removeFirst()
                var covered = Math.round(n / spf.toFloat())
                while (covered > 1 && pending.isNotEmpty()) { pending.removeFirst(); pendingSeq.removeFirst(); covered-- }
                // 352 サンプルずつに分けて入れる(再生側は 1 フレーム 352 サンプルで数えるため)
                var off = 0
                while (off < n && running) {
                    val m = minOf(CHUNK, n - off)
                    val chunk = pcm.copyOfRange(off * 4, (off + m) * 4)
                    if (!frames.offerBlocking(chunk, (startRtp + off) and 0xFFFFFFFFL, startSeq, MAX_QUEUED_FRAMES, epoch) { running }) {
                        if (!running) return
                        // デコードしている間に捨て直しがあった: このパケットも捨てる対象なら、残りは入れない
                        val gone = synchronized(lock) {
                            epoch = frames.dropEpoch
                            resetDecoder || dropped(startSeq)
                        }
                        if (gone) break
                        continue
                    }
                    off += m
                }
            }
        } finally {
            runCatching { decoder?.close() }
        }
    }

    /** 12 バイトの RTP ヘッダー、暗号文とタグ、nonce の後ろ 8 バイト */
    private fun decrypt(p: ByteArray): ByteArray {
        val nonce = ByteArray(12)
        System.arraycopy(p, p.size - 8, nonce, 4, 8)
        val aad = p.copyOfRange(4, 12)
        return HapCrypto.open(key, nonce, p, 12, p.size - 12 - 8, aad)
    }

    /** 捨てることになっている番号か(lock の中で呼ぶ) */
    private fun dropped(seq: Int): Boolean {
        if (dropUntilSeq >= 0) {
            if (seqDiff(seq, dropUntilSeq) < 0) return true
            dropUntilSeq = -1
        }
        return dropRanges.any { inRange(seq, it) }
    }

    companion object {
        const val SEQ_MASK = 0x7FFFFF
        const val MAX_SPF = 8192
        /** 1 フレーム(再生のキューの単位)のサンプル数 */
        const val CHUNK = 352
        /** デコードした音をためる上限(約 5 秒。これより先は、圧縮されたままためておく) */
        const val MAX_QUEUED_FRAMES = 625

        /** パケット(長さの 2 バイトを除いたもの)の番号 */
        private fun seqOf(p: ByteArray): Int = (u32(p, 0) and SEQ_MASK.toLong()).toInt()

        fun seqDiff(a: Int, b: Int): Int {
            val d = (a - b) and SEQ_MASK
            return if (d >= 0x400000) d - 0x800000 else d
        }

        /** range の始まりから、終わりの手前まで(終わりの番号は含まない) */
        fun inRange(seq: Int, range: IntArray): Boolean = seqDiff(seq, range[0]) >= 0 && seqDiff(range[1], seq) > 0

        private fun u32(b: ByteArray, o: Int): Long =
            ((b[o].toLong() and 0xFF) shl 24) or ((b[o + 1].toLong() and 0xFF) shl 16) or
                ((b[o + 2].toLong() and 0xFF) shl 8) or (b[o + 3].toLong() and 0xFF)

        /** 送信元と同じ形のパケットを作る(テスト用) */
        fun sealPacket(key: ByteArray, seq: Int, rtp: Long, payload: ByteArray, nonceTail: Long): ByteArray {
            val header = ByteArray(12)
            header[0] = 0x80.toByte()
            header[1] = ((seq ushr 16) and 0x7F).toByte()
            header[2] = (seq ushr 8).toByte(); header[3] = seq.toByte()
            for (i in 0 until 4) header[4 + i] = (rtp ushr (24 - 8 * i)).toByte()
            val nonce = ByteArray(12)
            for (i in 0 until 8) nonce[4 + i] = (nonceTail ushr (8 * i)).toByte()
            val sealed = HapCrypto.seal(key, nonce, payload, aad = header.copyOfRange(4, 12))
            val body = header + sealed + nonce.copyOfRange(4, 12)
            val len = body.size + 2
            return byteArrayOf((len ushr 8).toByte(), len.toByte()) + body
        }
    }
}
