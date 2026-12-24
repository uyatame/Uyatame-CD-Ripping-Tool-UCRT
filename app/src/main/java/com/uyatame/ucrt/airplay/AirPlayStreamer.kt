package com.uyatame.ucrt.airplay

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher

/**
 * AirPlay 送信の音声ストリーミング。GoAirPlay の sender.go (streamPCM と
 * 付随ループ) と alac_encode.go の Kotlin 移植。
 *
 * 352 サンプル/パケットの無圧縮 ALAC フレームを RAOP 暗号化して RTP で
 * 実時間ペーシング送信する。並行してタイミング交換 (NTP)、同期パケット、
 * 再送応答、RTSP キープアライブを回す。
 *
 * stream() はブロッキング。stop() を別スレッドから呼ぶと次の境界で止まる。
 */
internal class AirPlayStreamer(
    private val sender: AirPlaySender,
    private val host: String,
    private val log: (String) -> Unit = {},
) {
    private val random = SecureRandom()
    /** 音声の暗号(Cipher を使い回す) */
    private val raopCipher = RaopCipher(Cipher.ENCRYPT_MODE)

    val seq0: Int
    val ts0: Int
    val ssrc: Int

    init {
        val seed = ByteArray(8).also { random.nextBytes(it) }
        seq0 = ((seed[0].toInt() and 0xFF) shl 8) or (seed[1].toInt() and 0xFF)
        ts0 = be32(seed, 2)
        ssrc = be32(seed, 4)
    }

    private val curTS = AtomicInteger(ts0)

    // Sync anchor: the stream-clock position (syncBaseTs) that was
    // current at syncBaseNs (System.nanoTime). Updated wherever the
    // pacing loop (re)bases its start time.
    @Volatile private var syncBaseNs: Long = 0
    @Volatile private var syncBaseTs: Int = 0

    // 実行世代。stream() のたびに進み、stop() でも進む。
    // ループ類は自分の世代が現役の間だけ回る (前回の残りが新しい実行を邪魔しない)。
    @Volatile
    private var runGen = 0

    private fun alive(gen: Int) = runGen == gen

    /** 一時停止ゲート。true の間は送らずに待つ (位置も進まない)。 */
    @Volatile
    var paused: Boolean = false

    /** この実行で送ったフレーム数 (開始フレームからの相対)。 */
    @Volatile
    var sentFrames: Int = 0
        private set

    /** 最後まで送り切って終わったか (止められたのでなく)。 */
    @Volatile
    var finishedNaturally: Boolean = false
        private set

    private var seqNext: Int = -1

    private val recentLock = Any()
    private val recent = HashMap<Int, ByteArray>()
    private val recentOrder = ArrayDeque<Int>()

    private fun step(msg: String) {
        log("[airplay-send] $msg")
    }

    private fun be32(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or (b[off + 3].toInt() and 0xFF)

    private fun putBe32(b: ByteArray, off: Int, v: Int) {
        b[off] = (v ushr 24).toByte()
        b[off + 1] = (v ushr 16).toByte()
        b[off + 2] = (v ushr 8).toByte()
        b[off + 3] = v.toByte()
    }

    private fun putBe16(b: ByteArray, off: Int, v: Int) {
        b[off] = (v ushr 8).toByte()
        b[off + 1] = v.toByte()
    }

    /** 現在の RTP タイムスタンプ (progress 表示などに使う)。 */
    fun currentTimestamp(): Long = curTS.get().toLong() and 0xFFFF_FFFFL

    fun baseTimestamp(): Long = ts0.toLong() and 0xFFFF_FFFFL

    fun stop() {
        runGen++
    }

    /**
     * インターリーブ済みステレオ PCM (16bit) を最後まで送る。
     * totalSamples はチャンネルあたりのサンプル数。
     */
    fun stream(pcm: ShortArray, startFrame: Int = 0) {
        val gen = ++runGen
        // 前の実行の同期の基準を消す(新しい基準が決まる前に、古い基準で同期を送らないように)
        syncBaseNs = 0
        val addr = InetAddress.getByName(host)
        val dataSocket = DatagramSocket()
        try { dataSocket.connect(InetSocketAddress(addr, sender.dataPort)) } catch (e: Exception) { dataSocket.close(); throw e }
        // 制御のソケットは SETUP で受信機へ知らせたものを使う(送り直しの頼みがそこへ来る)。無いときだけ自分で作る
        val sharedControl = sender.controlSocket
        val controlSocket = sharedControl ?: try {
            DatagramSocket(null).apply { bind(InetSocketAddress(0)) }
        } catch (e: Exception) { dataSocket.close(); throw e }
        val threads = listOf(
            Thread(guarded { timingLoop(gen) }).apply { isDaemon = true; name = "airplay-timing" },
            Thread(guarded { syncLoop(gen, controlSocket, addr) }).apply { isDaemon = true; name = "airplay-sync" },
            Thread(guarded { retransmitLoop(gen, controlSocket, addr) }).apply { isDaemon = true; name = "airplay-retransmit" },
            Thread(guarded { keepaliveLoop(gen) }).apply { isDaemon = true; name = "airplay-keepalive" },
        )
        threads.forEach { it.start() }
        try {
            val totalFrames = pcm.size / 2
            val intervalNs = 352L * 1_000_000_000L / 44100L
            var startNs = System.nanoTime()
            var seq = if (seqNext >= 0) seqNext else seq0
            var ts = curTS.get()
            // 位置を先に入れてから時刻を入れる(同期のスレッドが、新しい時刻と古い位置を組み合わせて読まないように)
            syncBaseTs = ts
            syncBaseNs = startNs
            var frame = startFrame.coerceIn(0, totalFrames)
            var sent = 0
            // 1 パケット分の PCM と ALAC は使い回す(パケットごとに作らない)
            val chunk = ShortArray(352 * 2)
            // ALAC で圧縮して送る(音は変わらず、量はおよそ半分〜6 割。圧縮しても小さくならないフレームは無圧縮)
            val encoder = AlacEncoder()
            val alac = ByteArray(encoder.uncompressedSize(352))
            sentFrames = 0
            sendFailedAtNs = 0L
            finishedNaturally = false
            while (frame < totalFrames && alive(gen)) {
                // 一時停止ゲート: 待っている間は時計も進めない。
                while (paused && alive(gen)) {
                    val t0 = System.nanoTime()
                    Thread.sleep(50)
                    startNs += System.nanoTime() - t0
                    syncBaseNs = startNs
                }
                if (!alive(gen)) break
                val framesThis = minOf(352, totalFrames - frame)
                pcm.copyInto(chunk, 0, frame * 2, frame * 2 + framesThis * 2)
                // 最後の短いかたまりは、残りを無音で埋める
                if (framesThis < 352) chunk.fill(0, framesThis * 2)
                val alacLen = encoder.encode(chunk, 352, alac)
                // 暗号はパケットの中(ヘッダーの後ろ)へ直接書く(Cipher は使い回す)
                val pkt = ByteArray(12 + alacLen)
                pkt[0] = 0x80.toByte()
                pkt[1] = if (sent == 0) 0xE0.toByte() else 0x60
                putBe16(pkt, 2, seq)
                putBe32(pkt, 4, ts)
                putBe32(pkt, 8, ssrc)
                raopCipher.processInto(sender.aesKey, sender.aesIV, alac, 0, alacLen, pkt, 12)
                remember(seq, pkt)
                sendData(dataSocket, pkt, sent, startNs)
                curTS.set(ts)
                seq = (seq + 1) and 0xFFFF
                seqNext = seq
                ts += 352
                frame += framesThis
                sent++
                sentFrames = frame - startFrame
                val target = startNs + sent * intervalNs
                val sleepNs = target - System.nanoTime()
                if (sleepNs > 0) {
                    Thread.sleep(sleepNs / 1_000_000, (sleepNs % 1_000_000).toInt())
                }
            }
            finishedNaturally = frame >= totalFrames
            step("streamed $sent RTP packets (from frame $startFrame of ${(pcm.size / 2) / 44100.0} s) to $host:${sender.dataPort}")
        } finally {
            if (runGen == gen) runGen++
            // ソケットを先に閉じると receive で待つループが即座に起きる。
            // 長い join で次の曲を待たせない (ループは全て daemon)。
            dataSocket.close()
            if (controlSocket !== sharedControl) controlSocket.close()
            threads.forEach { it.join(300) }
        }
    }

    private fun remember(seq: Int, pkt: ByteArray) {
        synchronized(recentLock) {
            if (!recent.containsKey(seq)) recentOrder.addLast(seq)
            recent[seq] = pkt
            while (recentOrder.size > 1024) {
                val old = recentOrder.removeFirst()
                recent.remove(old)
            }
        }
    }

    // ---------- 付随ループ ----------

    private fun keepaliveLoop(gen: Int) {
        var waited = 0L
        while (alive(gen)) {
            Thread.sleep(200)
            waited += 200
            if (waited >= 20_000) {
                waited = 0
                if (alive(gen)) sender.keepalive()
            }
        }
    }

    private fun ntpNow(): Pair<Int, Int> {
        val nowMs = System.currentTimeMillis()
        val sec = (nowMs / 1000 + 2208988800L).toInt()
        val frac = ((nowMs % 1000) * 4294967296L / 1000).toInt()
        return sec to frac
    }

    /** RTP 送信 */
    private fun sendData(sock: DatagramSocket, pkt: ByteArray, index: Int, startNs: Long) {
        try {
            sock.send(DatagramPacket(pkt, pkt.size))
            sendFailedAtNs = 0L
        } catch (e: IOException) {
            // Wi-Fi の切り替わりなどでは、数秒のあいだ送れないことがある。そのパケットは飛ばして続ける
            // (受信機が送り直しを頼んでくれば、覚えてあるものを送る)。長く続いたときだけあきらめる
            val now = System.nanoTime()
            if (sendFailedAtNs == 0L) {
                sendFailedAtNs = now
                step("UDP send failed at packet $index: ${e.message}; keeping on")
            } else if (now - sendFailedAtNs > SEND_GIVE_UP_NS) {
                sendFailedAtNs = 0L
                val elapsedMs = (now - startNs) / 1_000_000
                throw IOException("UDP send kept failing after $index packets / ${elapsedMs}ms: ${e.message}", e)
            }
        }
    }

    /** 送れなくなった時刻(0 なら送れている) */
    private var sendFailedAtNs = 0L

    /** 3 秒ごとに受信機へ時刻を問い合わせる(答えは AirPlaySender が受けて記録する。受信機が消えたかの目安にも使う) */
    private fun timingLoop(gen: Int) {
        while (alive(gen)) {
            sender.sendTimingRequest()
            var waited = 0L
            while (alive(gen) && waited < 3000) {
                Thread.sleep(100)
                waited += 100
            }
        }
    }

    private fun syncLoop(gen: Int, controlSocket: DatagramSocket, addr: InetAddress) {
        val dst = InetSocketAddress(addr, sender.controlPort)
        var first = true
        while (alive(gen)) {
            // 最初の同期は、送り始めたらすぐに送る(以前は 1 秒待ってからだったので、同期が来るまで鳴らさない受信機では、
            // 頭の約 1 秒が鳴らないことがあった)。そのあとは 1 秒ごと
            if (first) {
                Thread.sleep(20)
                if (syncBaseNs == 0L) continue
            } else {
                Thread.sleep(SYNC_INTERVAL_MS)
            }
            if (!alive(gen)) break
            try {
                val baseNs = syncBaseNs
                if (baseNs == 0L) continue
                // Position from the stream clock at full resolution,
                // not the packet-quantised curTS: strict receivers
                // difference consecutive sync anchors to measure the
                // sender clock, and a 352-step position makes that
                // measurement oscillate (audible warble).
                val pos = syncBaseTs +
                    ((System.nanoTime() - baseNs) * 44100L / 1_000_000_000L).toInt()
                val pkt = ByteArray(20)
                // 最初の同期には拡張の印(0x90)を付ける(RAOP の決まり。付いていないと最初の同期と見なさない受信機がある)
                pkt[0] = if (first) 0x90.toByte() else 0x80.toByte()
                pkt[1] = 0xD4.toByte()
                pkt[3] = 7 // 同期の番号は 7 に決まっている(libraop・pyatv と同じ)
                // RAOP の決まり: [16] は今送っている位置(NTP の時刻 = 今)、[4] はそこから待ち時間を引いた位置
                // (= 受信機で今鳴っているべき位置)。以前は [4] に今送っている位置を入れていたため、[4] を「今鳴っている位置」と
                // 読む受信機(UCRT の受信など)では、届いた音がすべて遅れていると見なされて捨てられていた。
                // 「この位置をこの時刻に」の対応([8] と [16])は以前と同じ(待ち時間を足して読む受信機の動きは変わらない)
                val (sec, frac) = ntpNow()
                putBe32(pkt, 4, pos - 44100 * SYNC_LATENCY_SEC)
                putBe32(pkt, 8, sec)
                putBe32(pkt, 12, frac)
                putBe32(pkt, 16, pos)
                controlSocket.send(DatagramPacket(pkt, pkt.size, dst))
                if (first) step("first sync sent (pos=${pos.toLong() and 0xFFFF_FFFFL}, latency ${SYNC_LATENCY_SEC}s)")
                first = false
            } catch (e: Exception) {
                // 送信失敗は無視する。
            }
        }
    }

    private fun retransmitLoop(gen: Int, controlSocket: DatagramSocket, addr: InetAddress) {
        val buf = ByteArray(2048)
        while (alive(gen)) {
            try {
                // 短く待つ(ソケットは曲をまたいで使い回すので、止めた回のループが早く抜けるように)
                controlSocket.soTimeout = 200
                val req = DatagramPacket(buf, buf.size)
                controlSocket.receive(req)
                // (送り先の受信機からの頼みだけに答える。1 つの頼みに大量に送り返すので、ほかの機器からの偽物に答えない)
                if (req.length < 8 || req.address != addr) continue
                if ((buf[1].toInt() and 0x7F) != 0x55) continue
                val lostSeq = ((buf[4].toInt() and 0xFF) shl 8) or (buf[5].toInt() and 0xFF)
                val lostCount = ((buf[6].toInt() and 0xFF) shl 8) or (buf[7].toInt() and 0xFF)
                step("retransmit request: seq=$lostSeq count=$lostCount")
                for (i in 0 until minOf(lostCount, 1024)) {
                    val s = (lostSeq + i) and 0xFFFF
                    val orig = synchronized(recentLock) { recent[s] } ?: continue
                    val resp = ByteArray(4 + orig.size)
                    resp[0] = 0x80.toByte()
                    resp[1] = 0xD6.toByte()
                    putBe16(resp, 2, s)
                    orig.copyInto(resp, 4)
                    controlSocket.send(DatagramPacket(resp, resp.size, req.address, req.port))
                }
            } catch (e: Exception) {
                // タイムアウトは通常動作。
            }
        }
    }

    companion object {
        /** 同期パケットを送る間隔(ミリ秒) */
        const val SYNC_INTERVAL_MS = 1000L
        /** 同期パケットで知らせる遅れ(秒)。受信機は、送った音をこれだけあとに鳴らす */
        const val SYNC_LATENCY_SEC = 1
        /** 送れないのがこれより長く続いたら、送信をあきらめる(10 秒) */
        const val SEND_GIVE_UP_NS = 10_000_000_000L
        /** ライブ送信で、送り始める前にためるパケット数(1 パケットは約 8ms) */
        const val SEND_PREBUFFER_PACKETS = 16

        // ---------- ALAC 無圧縮エンコーダ (alac_encode.go の移植) ----------

        /** 無圧縮 ALAC フレームのバイト数(ヘッダー 23 ビット + 16 ビット × サンプル数。バイト単位に切り上げ) */
        fun alacUncompressedSize(samples: Int): Int = (23 + samples * 16 + 7) / 8

        /** インターリーブ済みステレオ PCM を 1 つの無圧縮 ALAC フレームにする。 */
        fun encodeALACUncompressed(pcm: ShortArray): ByteArray =
            ByteArray(alacUncompressedSize(pcm.size)).also { encodeALACUncompressedInto(pcm, it) }

        /**
         * encodeALACUncompressed と同じものを out に書く(配列を作らない。out は alacUncompressedSize 以上)。
         * 以前の BitWriter(1 バイトずつリストに足していた)と同じ並びのビットを、配列へ直接書く
         */
        fun encodeALACUncompressedInto(pcm: ShortArray, out: ByteArray) {
            // ヘッダー 23 ビット: element ID = CPE(1, 3 ビット)、instance tag(4)、reserved(12)、
            // hassize = 0(1。352 サンプル)、uncompressed_bytes(2)、isnotcompressed = 1(1)
            var acc = (1 shl 20) or 1
            var nbits = 23
            var o = 0
            while (nbits >= 8) {
                out[o++] = (acc ushr (nbits - 8)).toByte()
                nbits -= 8
            }
            acc = acc and ((1 shl nbits) - 1)
            for (s in pcm) {
                // 残りは 7 ビット以下なので、16 ビット足しても 23 ビットに収まる
                acc = (acc shl 16) or (s.toInt() and 0xFFFF)
                nbits += 16
                while (nbits >= 8) {
                    out[o++] = (acc ushr (nbits - 8)).toByte()
                    nbits -= 8
                }
                acc = acc and ((1 shl nbits) - 1)
            }
            if (nbits > 0) out[o] = (acc shl (8 - nbits)).toByte()
        }

        /** RAOP 暗号化: AES-CBC (完全ブロックのみ、末尾の端数は平文)。 */
        fun encryptRAOP(key: ByteArray, iv: ByteArray, payload: ByteArray): ByteArray =
            RaopCipher(Cipher.ENCRYPT_MODE).process(key, iv, payload)
    }
}
