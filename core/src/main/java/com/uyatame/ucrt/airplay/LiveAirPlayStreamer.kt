package com.uyatame.ucrt.airplay

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicInteger

/**
 * ライブ供給型の AirPlay 音声ストリーミング。
 *
 * AirPlayStreamer (ファイル型: 曲全体の PCM を実時間ペーシングで送る) と
 * プロトコル部分 (タイミング交換・同期・再送応答・キープアライブ) は同一で、
 * 供給側だけが違う。こちらはデコーダースレッドがリングバッファへ PCM を
 * 流し込み、送出ループが実時間で取り出して送る。データが間に合わない時は
 * 無音フレームで時刻を埋める (受信側は連続した RTP を期待するので、欠落
 * させるより無音で繋ぐ方が安定する)。
 *
 * ファイル型と違い、曲の頭出しに全体のデコード完了を待たないので、
 * 再生開始・曲の切り替え・シークが即座に音へ反映される。
 *
 * 使い方: beginInput() で供給世代を取り、供給側は offer() を繰り返して
 * 最後に finishInput() を呼ぶ。streamLive() はブロッキングで、供給が
 * 終わってリングが空になるか、stop() されるまで回る。seq / タイム
 * スタンプは実行をまたいで連続させる (曲をまたいでも受信側の時計が
 * 飛ばないように)。
 */
internal class LiveAirPlayStreamer(
    private val sender: AirPlaySender,
    private val host: String,
    private val log: (String) -> Unit = {},
) {
    private val random = SecureRandom()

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

    // 実行世代。streamLive() のたびに進み、stop() でも進む。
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

    /** 供給が終わって最後まで送り切ったか (止められたのでなく)。 */
    @Volatile
    var finishedNaturally: Boolean = false
        private set

    /** 無音で埋めたパケット数 (供給が間に合わなかった回数)。 */
    @Volatile
    var underruns: Int = 0
        private set

    private var seqNext: Int = -1

    private val recentLock = Any()
    private val recent = HashMap<Int, ByteArray>()
    private val recentOrder = ArrayDeque<Int>()

    // ---- PCM リングバッファ (供給スレッド → 送出スレッド) ----
    // 2 秒分。offer は供給側、takeFrame は送出側から呼ぶ。
    private val ring = ShortArray(44100 * 2 * 2)
    private var ringHead = 0 // 次に読む位置
    private var ringCount = 0
    private val ringLock = Any()

    // 供給世代。beginInput() のたびに進み、stop() でも進む。
    // 古い供給側 (前の曲のデコーダー) は自分の世代が終わったのを見て止まる。
    @Volatile
    private var feedGen = 0

    @Volatile
    private var inputFinished = false

    /** 供給を開始する。リングを空にして新しい供給世代を返す。 */
    fun beginInput(): Int {
        synchronized(ringLock) {
            ringHead = 0
            ringCount = 0
            inputFinished = false
            (ringLock as java.lang.Object).notifyAll()
        }
        return ++feedGen
    }

    /**
     * PCM (インターリーブ済み) を投入する。リングが一杯の間は送出側が
     * 消費するまで待つ (一時停止中はここでデコーダーごと止まる)。
     * 世代が終わっていたら false を返すので、供給側は中断すること。
     */
    fun offer(data: ShortArray, length: Int, gen: Int): Boolean {
        var i = 0
        synchronized(ringLock) {
            while (i < length) {
                if (gen != feedGen) return false
                if (ringCount >= ring.size) {
                    try {
                        (ringLock as java.lang.Object).wait(100)
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return false
                    }
                    continue
                }
                val tail = (ringHead + ringCount) % ring.size
                ring[tail] = data[i]
                ringCount++
                i++
            }
        }
        return true
    }

    /** 供給の終了を宣言する (この世代のデータはここまで)。 */
    fun finishInput(gen: Int) {
        if (gen != feedGen) return
        inputFinished = true
        synchronized(ringLock) {
            (ringLock as java.lang.Object).notifyAll()
        }
    }

    /** 1 パケット分 (352 フレーム) を取り出す。足りない分は 0 で埋める。 */
    private fun takeFrame(out: ShortArray): Boolean {
        synchronized(ringLock) {
            val take = minOf(ringCount, out.size)
            for (i in 0 until take) {
                out[i] = ring[ringHead]
                ringHead = (ringHead + 1) % ring.size
            }
            ringCount -= take
            for (i in take until out.size) out[i] = 0
            (ringLock as java.lang.Object).notifyAll()
            return take == out.size
        }
    }

    private fun bufferedFrames(): Int = synchronized(ringLock) { ringCount / 2 }

    /** 現在の RTP タイムスタンプ (progress 表示などに使う)。 */
    fun currentTimestamp(): Long = curTS.get().toLong() and 0xFFFF_FFFFL

    fun baseTimestamp(): Long = ts0.toLong() and 0xFFFF_FFFFL

    fun stop() {
        runGen++
        feedGen++
        synchronized(ringLock) {
            (ringLock as java.lang.Object).notifyAll()
        }
    }

    /**
     * ライブ送出。ブロッキング。
     * 先に 4 パケット分ほど溜めてから時計を始める (ジッタ吸収)。
     * 供給が終わってリングが空になったら、最後の端数を送って正常終了する。
     */
    fun streamLive() {
        val gen = ++runGen
        val addr = InetAddress.getByName(host)
        val dataSocket = DatagramSocket()
        dataSocket.connect(InetSocketAddress(addr, sender.dataPort))
        val controlSocket = DatagramSocket(null)
        controlSocket.bind(InetSocketAddress(0))
        val threads = listOf(
            Thread { timingLoop(gen) }.apply { isDaemon = true; name = "airplay-live-timing" },
            Thread { syncLoop(gen, controlSocket, addr) }.apply { isDaemon = true; name = "airplay-live-sync" },
            Thread { retransmitLoop(gen, controlSocket) }.apply { isDaemon = true; name = "airplay-live-retransmit" },
            Thread { keepaliveLoop(gen) }.apply { isDaemon = true; name = "airplay-live-keepalive" },
        )
        threads.forEach { it.start() }
        try {
            // プリバッファ: 4 パケット分 (約 32ms) 溜まるまで待つ (最大 2 秒)。
            // 供給が先に終わった場合 (ごく短い音源) は待たずに進む。
            val waitStart = System.nanoTime()
            while (alive(gen) && !inputFinished && bufferedFrames() < 352 * 4 &&
                System.nanoTime() - waitStart < 2_000_000_000L
            ) {
                Thread.sleep(10)
            }
            step("live stream started (prebuffered ${bufferedFrames()} frames)")
            val intervalNs = 352L * 1_000_000_000L / 44100L
            var startNs = System.nanoTime()
            var seq = if (seqNext >= 0) seqNext else seq0
            var ts = curTS.get()
            syncBaseNs = startNs
            syncBaseTs = ts
            var sent = 0
            sentFrames = 0
            underruns = 0
            finishedNaturally = false
            val chunk = ShortArray(352 * 2)
            while (alive(gen)) {
                // 一時停止ゲート: 待っている間は時計も進めない。
                while (paused && alive(gen)) {
                    val t0 = System.nanoTime()
                    Thread.sleep(50)
                    startNs += System.nanoTime() - t0
                    syncBaseNs = startNs
                }
                if (!alive(gen)) break
                val avail = bufferedFrames()
                if (inputFinished && avail == 0) {
                    finishedNaturally = true
                    break
                }
                val lastPartial = inputFinished && avail <= 352
                if (!takeFrame(chunk)) {
                    if (!inputFinished) {
                        underruns++
                        if (underruns == 1 || underruns % 500 == 0) {
                            step("supply underrun x$underruns (silence padded)")
                        }
                    }
                }
                val payload = AirPlayStreamer.encryptRAOP(
                    sender.aesKey, sender.aesIV,
                    AirPlayStreamer.encodeALACUncompressed(chunk)
                )
                val pkt = ByteArray(12 + payload.size)
                pkt[0] = 0x80.toByte()
                pkt[1] = if (sent == 0) 0xE0.toByte() else 0x60
                putBe16(pkt, 2, seq)
                putBe32(pkt, 4, ts)
                putBe32(pkt, 8, ssrc)
                payload.copyInto(pkt, 12)
                sendData(dataSocket, pkt, sent, startNs)
                remember(seq, pkt)
                curTS.set(ts)
                seq = (seq + 1) and 0xFFFF
                seqNext = seq
                ts += 352
                sent++
                sentFrames += if (lastPartial) avail else 352
                if (lastPartial) {
                    finishedNaturally = true
                    break
                }
                val target = startNs + sent * intervalNs
                val sleepNs = target - System.nanoTime()
                if (sleepNs > 0) {
                    Thread.sleep(sleepNs / 1_000_000, (sleepNs % 1_000_000).toInt())
                } else if (sleepNs < -500_000_000L) {
                    // 大幅に遅れたら時計を引き直す (バースト送信を避ける)。
                    startNs = System.nanoTime() - sent * intervalNs
                    syncBaseNs = startNs
                }
            }
            step("live stream stopped: $sent packets, $underruns underruns")
        } finally {
            if (runGen == gen) runGen++
            dataSocket.close()
            controlSocket.close()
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

    // ---------- 付随ループ (AirPlayStreamer と同一) ----------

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

    private fun ntpToNs(sec: Int, frac: Int): Long {
        val s = sec.toLong() and 0xFFFF_FFFFL
        val f = frac.toLong() and 0xFFFF_FFFFL
        return s * 1_000_000_000L + f * 1_000_000_000L / 4294967296L
    }

    private fun sendData(sock: DatagramSocket, pkt: ByteArray, index: Int, startNs: Long) {
        var last: IOException? = null
        for (attempt in 0 until 3) {
            try {
                sock.send(DatagramPacket(pkt, pkt.size))
                return
            } catch (e: IOException) {
                last = e
                if (attempt < 2) {
                    try {
                        Thread.sleep(50)
                    } catch (ie: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw IOException("interrupted", ie)
                    }
                }
            }
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000
        throw IOException("UDP送信失敗: ${index}パケット/${elapsedMs}ms経過: ${last?.message}", last)
    }

    private fun timingLoop(gen: Int) {
        val timing = sender.timingSocket ?: return
        if (sender.serverTimingPort == 0) return
        val dst = InetSocketAddress(InetAddress.getByName(host), sender.serverTimingPort)
        val buf = ByteArray(64)
        var exchanges = 0
        var dumped = 0
        var answered = 0
        var lastReqSentMs = 0L
        var pendingT1 = 0L
        try {
            timing.soTimeout = 500
        } catch (e: Exception) {
            // ソケットが既に閉じている場合は何もしない。
        }
        while (alive(gen)) {
            // 自分のタイミング要求は 3 秒に 1 回だけ送り、残りの時間は
            // 受信機からの要求を待ち受けて即座に応答する (初代方式では
            // 受信機がタイミングの主で、こちらの応答から再生クロックを
            // 作る。応答が遅れると再生が始まらない受信機がある)。
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastReqSentMs >= 3000) {
                try {
                    val req = ByteArray(32)
                    req[0] = 0x80.toByte()
                    req[1] = 0xd2.toByte()
                    val (t1sec, t1frac) = ntpNow()
                    putBe32(req, 24, t1sec)
                    putBe32(req, 28, t1frac)
                    pendingT1 = ntpToNs(t1sec, t1frac)
                    timing.send(DatagramPacket(req, req.size, dst))
                    lastReqSentMs = nowMs
                } catch (e: Exception) {
                    // 送信失敗は無視して受信を続ける。
                }
            }
            try {
                val resp = DatagramPacket(buf, buf.size)
                timing.receive(resp)
                if (resp.length < 32) continue
                if (dumped < 3) {
                    dumped++
                    val n = if (resp.length < 32) resp.length else 32
                    val hex = (0 until n).joinToString("") { "%02x".format(buf[it]) }
                    step("timing raw #$dumped from ${resp.address.hostAddress}:${resp.port}: $hex")
                }
                if (buf[1] == 0xd2.toByte()) {
                    val r = ByteArray(32)
                    r[0] = 0x80.toByte()
                    r[1] = 0xd3.toByte()
                    r[2] = buf[2]
                    r[3] = buf[3]
                    System.arraycopy(buf, 24, r, 8, 8)
                    val (rs, rf) = ntpNow()
                    putBe32(r, 16, rs)
                    putBe32(r, 20, rf)
                    val (ts2, tf2) = ntpNow()
                    putBe32(r, 24, ts2)
                    putBe32(r, 28, tf2)
                    timing.send(DatagramPacket(r, r.size, resp.address, resp.port))
                    answered++
                    if (answered <= 3) step("timing: answered receiver's timing request (#$answered)")
                    continue
                }
                if (buf[1] == 0xd3.toByte() && pendingT1 != 0L) {
                    val (t4sec, t4frac) = ntpNow()
                    val t4 = ntpToNs(t4sec, t4frac)
                    val t2 = ntpToNs(be32(buf, 16), be32(buf, 20))
                    val t3 = ntpToNs(be32(buf, 24), be32(buf, 28))
                    val offset = ((t2 - pendingT1) + (t3 - t4)) / 2
                    val rtt = (t4 - pendingT1) - (t3 - t2)
                    exchanges++
                    if (exchanges <= 3 || exchanges % 20 == 0) {
                        step("timing #$exchanges: clock offset ${offset / 1_000_000.0}ms, rtt ${rtt / 1_000_000.0}ms")
                    }
                }
            } catch (e: Exception) {
                // 受信タイムアウト (500ms) は通常運転。
            }
        }
    }

    private fun syncLoop(gen: Int, controlSocket: DatagramSocket, addr: InetAddress) {
        val dst = InetSocketAddress(addr, sender.controlPort)
        while (alive(gen)) {
            Thread.sleep(1000)
            if (!alive(gen)) break
            try {
                val baseNs = syncBaseNs
                if (baseNs == 0L) continue
                // Position from the stream clock at full resolution,
                // not the packet-quantised curTS: strict receivers
                // difference consecutive sync anchors to measure the
                // sender clock, and a 352-step position makes that
                // measurement oscillate (audible warble). The NTP
                // field is the moment that position is to be PLAYED,
                // one latency (1 s, matching the +44100) ahead.
                val pos = syncBaseTs +
                    ((System.nanoTime() - baseNs) * 44100L / 1_000_000_000L).toInt()
                val pkt = ByteArray(20)
                pkt[0] = 0x80.toByte()
                pkt[1] = 0xD4.toByte()
                putBe32(pkt, 4, pos)
                val (sec, frac) = ntpNow()
                putBe32(pkt, 8, sec + 1)
                putBe32(pkt, 12, frac)
                putBe32(pkt, 16, pos + 44100)
                controlSocket.send(DatagramPacket(pkt, pkt.size, dst))
            } catch (e: Exception) {
                // 送信失敗は無視する。
            }
        }
    }

    private fun retransmitLoop(gen: Int, controlSocket: DatagramSocket) {
        val buf = ByteArray(2048)
        while (alive(gen)) {
            try {
                controlSocket.soTimeout = 1000
                val req = DatagramPacket(buf, buf.size)
                controlSocket.receive(req)
                if (req.length < 8) continue
                if ((buf[1].toInt() and 0x7F) != 0x55) continue
                val lostSeq = ((buf[4].toInt() and 0xFF) shl 8) or (buf[5].toInt() and 0xFF)
                val lostCount = ((buf[6].toInt() and 0xFF) shl 8) or (buf[7].toInt() and 0xFF)
                step("retransmit request: seq=$lostSeq count=$lostCount")
                for (i in 0 until lostCount) {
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

    // ---------- バイト操作 ----------

    private fun step(msg: String) {
        log("[airplay-live] $msg")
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
}
