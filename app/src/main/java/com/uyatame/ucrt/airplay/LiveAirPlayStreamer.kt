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

    /**
     * 送り先が見つからなくなった(接続の確認に答えない・時刻合わせの返事が 15 秒来ない)ときに呼ぶ。引数は理由(ログ用)。
     * 送信をやめて端末で鳴らすのは呼び出し側
     */
    @Volatile var onLost: ((String) -> Unit)? = null
    /** 今回送り始めた時刻(nanoTime)。これより前の時刻合わせの返事は数えない */
    @Volatile private var streamStartNs = 0L
    @Volatile private var lostReported = false

    private fun reportLost(why: String) {
        if (lostReported) return
        lostReported = true
        step("receiver lost: $why")
        onLost?.invoke(why)
    }
    /** 音声の暗号(Cipher を使い回す) */
    private val raopCipher = RaopCipher(javax.crypto.Cipher.ENCRYPT_MODE)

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
    /** 次に送るパケットの時刻(-1 なら最初から)。曲をまたいでも、前の曲の最後のパケットと同じ時刻にならないように */
    @Volatile private var tsNext: Long = -1L

    /** 次に送るパケットの番号と時刻(FLUSH の RTP-Info に使う) */
    fun nextSeq(): Int = if (seqNext >= 0) seqNext else seq0
    fun nextTimestamp(): Long = if (tsNext >= 0) tsNext else (ts0.toLong() and 0xFFFF_FFFFL)

    /** 受信機から送り直しを頼まれた回数(ログ用。Wi-Fi の調子を見るため) */
    @Volatile private var retransmitRequests = 0L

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
            // (同じ鍵の中で進める。外だと、空にした直後に前の曲の音が入り込む)
            return ++feedGen
        }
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
        synchronized(ringLock) {
            if (gen != feedGen) return
            inputFinished = true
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
        // 前の実行の同期の基準を消す(新しい基準が決まる前に、古い基準で同期を送らないように)
        syncBaseNs = 0
        // 送り始めた時刻を覚える(これより前の時刻合わせの返事で「消えた」と見なさないように)
        streamStartNs = System.nanoTime()
        val addr = InetAddress.getByName(host)
        val dataSocket = DatagramSocket()
        try { dataSocket.connect(InetSocketAddress(addr, sender.dataPort)) } catch (e: Exception) { dataSocket.close(); throw e }
        // 制御のソケットは SETUP で受信機へ知らせたものを使う(送り直しの頼みがそこへ来る)。無いときだけ自分で作る
        val sharedControl = sender.controlSocket
        val controlSocket = sharedControl ?: try {
            DatagramSocket(null).apply { bind(InetSocketAddress(0)) }
        } catch (e: Exception) { dataSocket.close(); throw e }
        val threads = listOf(
            Thread(guarded { timingLoop(gen) }).apply { isDaemon = true; name = "airplay-live-timing" },
            Thread(guarded { syncLoop(gen, controlSocket, addr) }).apply { isDaemon = true; name = "airplay-live-sync" },
            Thread(guarded { retransmitLoop(gen, controlSocket, addr) }).apply { isDaemon = true; name = "airplay-live-retransmit" },
            Thread(guarded { keepaliveLoop(gen) }).apply { isDaemon = true; name = "airplay-live-keepalive" },
        )
        threads.forEach { it.start() }
        try {
            // プリバッファ: SEND_PREBUFFER_PACKETS パケット分 (約 0.13 秒) 溜まるまで待つ (最大 2 秒)。
            // 以前は 4 パケット (約 32ms) で、デコードが一瞬遅れるだけで無音で埋めることになっていた。
            // 供給が先に終わった場合 (ごく短い音源) は待たずに進む。
            val waitStart = System.nanoTime()
            while (alive(gen) && !inputFinished && bufferedFrames() < 352 * AirPlayStreamer.SEND_PREBUFFER_PACKETS &&
                System.nanoTime() - waitStart < 2_000_000_000L
            ) {
                Thread.sleep(10)
            }
            step("live stream started (prebuffered ${bufferedFrames()} frames)")
            val intervalNs = 352L * 1_000_000_000L / 44100L
            var startNs = System.nanoTime()
            var seq = if (seqNext >= 0) seqNext else seq0
            var ts = if (tsNext >= 0) tsNext.toInt() else curTS.get()
            // 位置を先に入れてから時刻を入れる(同期のスレッドが、新しい時刻と古い位置を組み合わせて読まないように)
            syncBaseTs = ts
            syncBaseNs = startNs
            var sent = 0
            sentFrames = 0
            sendFailedAtNs = 0L
            underruns = 0
            finishedNaturally = false
            val chunk = ShortArray(352 * 2)
            // ALAC のフレームも使い回す(パケットごとに作らない)
            // ALAC で圧縮して送る(音は変わらず、量はおよそ半分〜6 割。圧縮しても小さくならないフレームは無圧縮)
            val encoder = AlacEncoder()
            val alac = ByteArray(encoder.uncompressedSize(352))
            while (alive(gen)) {
                // 一時停止ゲート: 待っている間は時計も進めない。
                while (paused && alive(gen)) {
                    val t0 = System.nanoTime()
                    Thread.sleep(50)
                    startNs += System.nanoTime() - t0
                    syncBaseNs = startNs
                }
                if (!alive(gen)) break
                var avail = 0
                var done = false
                synchronized(ringLock) {
                    avail = ringCount / 2
                    done = inputFinished
                }
                if (done && avail == 0) {
                    finishedNaturally = true
                    break
                }
                val lastPartial = done && avail <= 352
                if (!takeFrame(chunk)) {
                    if (!done) {
                        underruns++
                        if (underruns == 1 || underruns % 500 == 0) {
                            step("supply underrun x$underruns (silence padded)")
                        }
                    }
                }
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
                tsNext = ts.toLong() and 0xFFFF_FFFFL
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
            step("live stream stopped: $sent packets (ALAC compressed ${encoder.compressedFrames}, uncompressed ${encoder.rawFrames}), $underruns underruns, $retransmitRequests retransmit requests")
        } finally {
            if (runGen == gen) runGen++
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

    // ---------- 付随ループ (AirPlayStreamer と同一) ----------

    private fun keepaliveLoop(gen: Int) {
        var waited = 0L
        var failures = 0
        while (alive(gen)) {
            Thread.sleep(200)
            waited += 200
            // 時刻合わせの返事が 15 秒来ない(一度は来ていたのに): 送り先が消えた
            val last = sender.lastTimingReplyNs
            if (last > streamStartNs && System.nanoTime() - last > 15_000_000_000L) {
                reportLost("no timing reply for 15 s")
                return
            }
            // 10 秒ごとに接続を確かめる。2 回続けて答えが無ければ、送り先が消えた
            if (waited >= 10_000) {
                waited = 0
                if (!alive(gen)) break
                if (sender.keepalive()) failures = 0
                else if (++failures >= 2) {
                    reportLost("no answer to keepalive")
                    return
                }
            }
        }
    }

    private fun ntpNow(): Pair<Int, Int> {
        val nowMs = System.currentTimeMillis()
        val sec = (nowMs / 1000 + 2208988800L).toInt()
        val frac = ((nowMs % 1000) * 4294967296L / 1000).toInt()
        return sec to frac
    }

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
            } else if (now - sendFailedAtNs > AirPlayStreamer.SEND_GIVE_UP_NS) {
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
                Thread.sleep(AirPlayStreamer.SYNC_INTERVAL_MS)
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
                putBe32(pkt, 4, pos - 44100 * AirPlayStreamer.SYNC_LATENCY_SEC)
                putBe32(pkt, 8, sec)
                putBe32(pkt, 12, frac)
                putBe32(pkt, 16, pos)
                controlSocket.send(DatagramPacket(pkt, pkt.size, dst))
                if (first) step("first sync sent (pos=${pos.toLong() and 0xFFFF_FFFFL}, latency ${AirPlayStreamer.SYNC_LATENCY_SEC}s)")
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
                retransmitRequests++
                if (retransmitRequests <= 3 || retransmitRequests % 50 == 0L) {
                    step("retransmit request #$retransmitRequests: seq=$lostSeq count=$lostCount")
                }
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
