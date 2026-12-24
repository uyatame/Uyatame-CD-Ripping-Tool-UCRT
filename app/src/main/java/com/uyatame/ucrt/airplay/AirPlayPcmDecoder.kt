package com.uyatame.ucrt.airplay

import com.uyatame.ucrt.player.PcmDecoder

/**
 * AirPlay 受信を UCRT の再生パイプラインへ渡すための PcmDecoder (Phase 3)。
 * ネットワーク側がデコードした PCM フレームをキューから 1 つずつ取り、
 * チャンネル別の IntArray に直して返す。データが来ていない間は無音の
 * ブロックを返して再生を止めない (ライブ受信なので「終わり」は無い)。
 *
 * ためる量は約 0.2 秒。途切れが続くときは、少しずつ自動で増やす(2 倍まで)。
 * 途切れた回数・捨てた回数・たまっている量は、約 10 秒ごとにログへ出す(実機で調べるため)。
 */
internal class AirPlayPcmDecoder(
    private val frames: AirPlayStream.FrameQueue,
    private val frameSamples: Int = 352,
    /** 鳴らし始める(鳴らし直す)までにためるフレーム数(テスト用に固定するとき。null なら自動) */
    private val prebufferFrames: Int? = null,
    private val log: (String) -> Unit = {},
) : PcmDecoder {

    /**
     * AirPlay 2 のバッファ再生で鳴らしている最中か(先まで届いているので、出力にためすぎないよう抑える必要がない)。
     * 一時停止・曲の切り替わりで待っている間は false(無音を出力にため込むと、次の音が遅れるため)
     */
    val bufferedMode: Boolean get() = frames.buffered && !frames.paused && !bufferedWaiting

    override val sampleRate: Int = 44100
    override val channels: Int = 2
    override val bitsPerSample: Int = 16

    /** ライブ受信なので全体の長さは不明 (0 = 不明)。 */
    override val totalSamples: Long = 0

    override var samples: Array<IntArray> = Array(channels) { IntArray(frameSamples + 1) }
        private set

    override var blockSize: Int = 0
        private set

    override var frameSample: Long = 0
        private set

    @Volatile
    private var closed = false

    /** 送信側の音量 (SET_PARAMETER volume:) を反映する倍率。1.0 が等倍。 */
    @Volatile
    var gain: Double = 1.0
    /** 今かけている倍率(音量が変わったら、1 フレームかけてなめらかに移る。急に変えるとプチッと鳴るため)。負 = まだ無い */
    private var gainNow = -1.0
    /** ディザの乱数 */
    private var rng = 0x2545F491

    private var delivered = 0L
    /** ためている途中か(始めたとき・音が途切れたあと)。少したまるまで無音を出す */
    private var buffering = true
    var underruns = 0L
        private set
    private var trimming = false
    var trimmed = 0L
        private set
    /** 途切れが続いたために足した、ためる量(フレーム) */
    var extraPrebuffer = 0
        private set
    /** 最後にためるのを終えて鳴らし始めてから出したフレーム数(すぐにまた途切れたかを見る) */
    private var sinceResume = 0L
    private var statFrames = 0L
    /** 間引いたフレーム(次のフレームの頭と重ねて、つなぎ目のプチッという音を消す) */
    private var dropped: ByteArray? = null

    /**
     * 出力(AudioTrack など)が鳴り始めたか。再生側が書くたびに教える。
     * 鳴り始める前の出力は、ある程度たまるまで一気に吸い込むので、そこへ受け取った音を渡すと
     * ためた分がすぐ尽きて、鳴らし始めにブツッと途切れる。鳴り始めるまでは無音を渡し、受け取った音はためておく
     */
    @Volatile
    var outputRunning: Boolean = true
    /** 鳴り始める前に渡した無音(フレーム数。出力がいつまでも鳴り始めないときに打ち切るため) */
    private var primed = 0

    /** 出力に書きためていて、まだ鳴っていない量(ミリ秒。再生側が書くたびに教える。sync に合わせるときに使う) */
    @Volatile
    var outputAheadMs: Long = OUTPUT_LEAD_MS
        set(v) { field = v; frames.outputLeadMs = v.coerceIn(0L, 2000L) }

    /** outputAheadMs のうち、周波数の変換の中にあって、すぐには鳴らせない量(ミリ秒) */
    @Volatile
    var outputHeldMs: Long = 0L

    // ---- 送信側の sync に合わせて鳴らす ----
    /** 受信側の捨て直しの回数(変わったら、ためた状態を始めからにする) */
    private var myGen = frames.generation
    /** 送信側の時刻に合わせ終えたか */
    private var aligned = false
    /** 合わせる理由(ログ用) */
    private var alignReason = "start"
    private var alignSkipped = 0
    private var alignWaited = 0
    private var corrections = 0
    /** ずれをならした値(出力の進み方は数十 ms ずつ飛ぶので、1 回ごとの値では動かさない) */
    private var lateAvg = 0.0
    /** ずれを直している最中か */
    private var correcting = false
    /** 届くのが遅れて途切れた時刻(0 なら途切れていない) */
    private var underrunAtNs = 0L
    /** sync を受けたことがあるか(あれば、捨て直しのあとの新しい sync を少し待つ) */
    private var sawSync = false
    private var waitSyncFrames = 0
    /** 始めてから(捨て直してから)鳴らしたフレーム数 */
    private var sinceStart = 0L
    /**
     * この送り元の sync を使わない(合わせようとして捨てる・待つ量が大きすぎた、合わせ直しが続いた)。
     * sync の書き方が決まりと違う送り元でも、途切れ続けないように。捨て直す(FLUSH)までそのまま
     */
    private var syncDistrusted = false
    /** AirPlay 2 のバッファ再生: 受けた anchor の回数(変わったら合わせ直す) */
    private var myEpoch = frames.syncEpoch
    /** AirPlay 2 のバッファ再生: 鳴らし始める前に少したまるのを待っているか */
    @Volatile
    private var bufferedWaiting = true
    /** 待ち始めてから(最初の音が届いてから)の時刻 */
    private var bufferedWaitNs = 0L
    /** 途切れたので、次は多めにためる回数(3 まで) */
    private var bufferedExtra = 0

    // ---- 遅延の戻し方 ----
    // 一時的にたまった分(Wi-Fi はまとめて届くことがある)は捨てずに、次の届くのが遅れたときに使う。
    // 約 5 秒の間に一番少なかったときの量を見て、それでも余っている分だけを、少しずつ捨てる
    // (時計のずれで遅延が増えていくのを戻すため)
    private var winMin = Int.MAX_VALUE
    private var winCount = 0
    private var toDrop = 0
    private var sinceDrop = 0

    /** 鳴らし始めるまでにためるフレーム数 */
    fun prebufferTarget(): Int = prebufferFrames ?: (PREBUFFER_FRAMES + extraPrebuffer)

    override fun open() {
        // キューはネットワーク側が既に流しているので、ここでは何もしない。
    }

    /** 受信の終了 (TEARDOWN や画面を閉じたとき) に呼ぶ。次から false を返す。 */
    fun close() {
        closed = true
    }

    /** 1 フレームの長さ(ミリ秒。352 サンプルなら約 8ms) */
    private val frameMs = (frameSamples * 1000L / sampleRate).coerceAtLeast(1)

    /** 無音を 1 フレーム出す */
    private fun silence(): Boolean {
        for (chArr in samples) chArr.fill(0)
        // (無音の間に音量が変わっていたら、次の音は初めからその音量で)
        gainNow = -1.0
        blockSize = frameSamples
        frameSample = delivered
        delivered += frameSamples
        return true
    }

    override fun decodeNext(): Boolean {
        if (closed) return false
        // FLUSH・TEARDOWN で受信側が音を捨て直したら、ためた状態も始めからにする(ためる量を増やした分も戻す)
        val gen = frames.generation
        if (gen != myGen) {
            myGen = gen
            restart("flush")
        }
        val pre = prebufferTarget()
        // 出力が鳴り始めるまでは無音で満たす(受け取った音はためておく。3 秒分を超えたらやめる)
        if (!outputRunning && primed < PRIME_MAX_FRAMES) {
            primed++
            return silence()
        }
        if (frames.buffered) return decodeBuffered()
        // 送信側の sync があれば、時刻で位置を合わせて鳴らす(早送り・大きな間引きはしない)
        if (prebufferFrames == null && !syncDistrusted) {
            // いま渡すフレームが鳴るのは、出力に書きためた分のあと
            val target = frames.targetRtp(outputAheadMs.coerceIn(0L, 2000L))
            if (target >= 0) return decodeTimed(target)
            // 捨て直した直後は、新しい sync を少し待つ(sync より先に鳴らし始めると、あとで合わせ直しになるため)
            if (waitSyncFrames < SYNC_WAIT_FRAMES && frames.size() > 0 && sawSync) {
                waitSyncFrames++
                try { Thread.sleep(frameMs) } catch (e: InterruptedException) { return false }
                return silence()
            }
        }
        // ---- sync が無いとき: たまった量で鳴らす(以前と同じ) ----
        // ためている途中: 少したまるまで、1 フレームの時間ずつ待ちながら無音でつなぐ
        // (少しずつ届くたびに鳴らすと、すぐまた足りなくなって、ブツブツ途切れるため)
        if (buffering) {
            if (frames.size() < pre) {
                try { Thread.sleep(frameMs) } catch (e: InterruptedException) { return false }
                if (closed) return false
                if (frames.size() < pre) return silence()
            }
            buffering = false
            sinceResume = 0
        }
        // 遅延を小さく保つ。
        // ・大きくたまりすぎたとき(中断から戻ったときなど。trimAbove の 2 倍より多い)は、目安(trimTo)まですぐ戻す
        // ・そうでなければ、約 5 秒の間で一番少なかったときにも余っていた分だけを、8 フレームに 1 回ずつ捨てる
        //   (一時的にたまった分は、次に届くのが遅れたときのために残す)
        val trimTo = maxOf(TRIM_TO, pre + 8)
        val trimAbove = maxOf(TRIM_ABOVE, trimTo + 16)
        if (frames.size() > trimAbove * 2) trimming = true
        if (trimming) {
            if (frames.size() > trimTo) {
                val d = frames.poll(0)
                if (d != null) { dropped = d; trimmed++ }
            } else {
                trimming = false
                toDrop = 0
            }
        } else if (toDrop > 0 && ++sinceDrop >= 8 && frames.size() > pre) {
            sinceDrop = 0
            val d = frames.poll(0)
            if (d != null) { dropped = d; trimmed++; toDrop-- }
        }
        winMin = minOf(winMin, frames.size())
        if (++winCount >= TRIM_WINDOW) {
            // 一番少なかったときでも keep より多く残っていた分は、要らない遅れ
            val keep = pre + 8
            toDrop = if (winMin > keep) minOf(winMin - keep, TRIM_WINDOW / 8) else 0
            winMin = Int.MAX_VALUE
            winCount = 0
        }
        val frame = frames.poll(frameMs * 4)
        if (frame == null) {
            if (closed) return false
            // 音が途切れた(届くのが遅れている): 無音でつなぎ、またためてから鳴らす。
            // 鳴らし直してすぐ(約 3 秒以内)にまた途切れたら、ためる量を少し増やす(2 倍まで)。
            // ただし、捨て直した・始めた直後(約 2 秒)の途切れは数えない(送信側がまだ送り始めたところのため)
            underruns++
            if (prebufferFrames == null && sinceStart > 250 && sinceResume < 375 && extraPrebuffer < PREBUFFER_FRAMES) {
                extraPrebuffer = minOf(PREBUFFER_FRAMES, extraPrebuffer + 6)
            }
            log("[buf] underrun #$underruns after ${sinceResume * frameSamples * 1000 / sampleRate}ms, prebuffer now ${prebufferTarget()} frames")
            buffering = true
            dropped = null
            toDrop = 0
            winMin = Int.MAX_VALUE
            winCount = 0
            return silence()
        }
        return output(frame)
    }

    /**
     * sync に合わせて鳴らす。target: いま渡すフレームが鳴るころに、送信側で鳴っているべき RTP の時刻。
     * ・合わせる前(始め・捨て直し・途切れのあと): 遅れているフレームは鳴らさずに捨て、早いフレームは時刻が来るまで無音で待つ
     * ・合わせたあと: 小さなずれは 1 サンプルずつ伸び縮みさせて直す。150 ms を超えて遅れたら、16 フレームに 1 回、1 フレーム捨てる。
     *   次の音が 150 ms より先なら無音で待ち、1 秒を超えて遅れたら合わせ直す
     */
    private fun decodeTimed(target: Long): Boolean {
        sawSync = true
        // 送信側の先送りが、ためる量より短いときは、足りない分だけ遅らせて鳴らす
        val lat = frames.senderLatency
        frames.baseDelay = if (lat < 0) 0L
        else (PREBUFFER_FRAMES.toLong() * frameSamples + (OUTPUT_LEAD_MS + outputHeldMs) * sampleRate / 1000 - lat).coerceAtLeast(0L)
        if (!aligned) {
            // 届くのが遅れて途切れたあと: 遅れたのと同じくらい余分に遅らせて鳴らし、次に同じだけ遅れても途切れないようにする。
            // (長く止まっていたのは、送信側が止めたか Wi-Fi が切れたときなので、足さない)
            if (underrunAtNs != 0L && frames.size() > 0) {
                val gapMs = (System.nanoTime() - underrunAtNs) / 1_000_000
                underrunAtNs = 0L
                if (gapMs < 1500 && frames.extraDelay < MAX_EXTRA_DELAY) {
                    val add = (gapMs + 40).coerceIn(60L, 300L) * sampleRate / 1000
                    frames.extraDelay = minOf(MAX_EXTRA_DELAY, frames.extraDelay + add)
                    log("[sync] audio arrived $gapMs ms late; now playing ${frames.playDelay * 1000 / sampleRate} ms later than the sender asks")
                    return silence()
                }
            }
            var skipped = 0
            // (届いている一番新しい音まで遅れているのに 2 秒分捨てたら、当てにならないので止める。残りは、ためた量で鳴らす方に回す。
            // 新しい音が間に合っているなら、Wi-Fi が切れていた間の分なので、いくら捨ててもよい)
            val newestLate = frames.newestRtp().let { it >= 0 && rtpDiff(target, it) > ALIGN_TOLERANCE }
            while (skipped < 4000 && (!newestLate || alignSkipped + skipped < DISTRUST_SKIP_FRAMES)) {
                val r = frames.peekRtp()
                if (r < 0 || rtpDiff(target, r) <= ALIGN_TOLERANCE) break
                frames.poll(0) ?: break
                skipped++
            }
            alignSkipped += skipped
            // 合わせようとして 2 秒より多く捨てた・届いているのに 4 秒より長く待った: この送り元の sync は当てにならない
            if ((newestLate && alignSkipped >= DISTRUST_SKIP_FRAMES) || alignWaited > DISTRUST_WAIT_FRAMES) {
                distrustSync("skipped $alignSkipped frames, waited ${alignWaited * frameMs} ms while aligning")
                return decodeNext()
            }
            val r = frames.peekRtp()
            if (frames.size() == 0) {
                // まだ届いていない: 待つ(届かないのは sync のせいではないので、待った長さには数えない)
                try { Thread.sleep(frameMs) } catch (e: InterruptedException) { return false }
                return silence()
            }
            if (r >= 0 && rtpDiff(r, target) > ALIGN_TOLERANCE) {
                // 先頭のフレームの時刻はまだ先: その時刻まで無音で待つ
                try { Thread.sleep(frameMs) } catch (e: InterruptedException) { return false }
                alignWaited++
                return silence()
            }
            aligned = true
            log(
                "[sync] aligned to sender ($alignReason): skipped $alignSkipped late frame(s) " +
                    "(~${alignSkipped * frameSamples * 1000L / sampleRate} ms), waited ${alignWaited * frameMs} ms, queued ${frames.size()} frames",
            )
            alignSkipped = 0
            alignWaited = 0
            corrections = 0
            correcting = false
            lateAvg = 0.0
            sinceResume = 0
        } else {
            val r = frames.peekRtp()
            if (r >= 0) {
                val late = rtpDiff(target, r)
                lateAvg += (late - lateAvg) / LATE_SMOOTH
                when {
                    late < -EARLY_REALIGN -> {
                        // 次の音の時刻がずっと先(間が届かなかった・遅らせる量を増やした): その時刻まで無音で待つ
                        aligned = false
                        alignReason = "gap"
                        dropped = null
                        return decodeTimed(target)
                    }
                    late > REALIGN_SAMPLES -> {
                        log("[sync] ${late * 1000 / sampleRate} ms behind the sender, aligning again")
                        aligned = false
                        alignReason = "behind"
                        return decodeTimed(target)
                    }
                    late > DRIFT_TOLERANCE -> if (++corrections >= 16) {
                        corrections = 0
                        val d = frames.poll(0)
                        if (d != null) { dropped = d; trimmed++ }
                    }
                    else -> corrections = 0
                }
                // 小さなずれ(送信側と受信側の時計の進み方の差)は、1 フレームを 1 サンプルだけ伸び縮みさせて直す。
                // 以前は 50 ms ずれてから、1 フレーム(8 ms)を捨てる・無音を挟むで直していたので、つなぎ目が聞こえることがあった
                val off = Math.abs(lateAvg)
                if (off > STUFF_START) correcting = true else if (off < STUFF_STOP) correcting = false
                if (correcting && ++stuffCount >= (if (off > STUFF_FAST) 1 else 4)) {
                    stuffCount = 0
                    stuff = if (lateAvg > 0) -1 else 1
                }
            }
        }
        val frame = pollWhileOutputPlays()
        if (frame == null) {
            if (closed) return false
            // (待っている間に捨て直しの指示が来た: 途切れではない)
            if (frames.generation != myGen) return silence()
            // 届くのが遅れた: 無音でつなぎ、届いたら時刻で合わせ直す(くり返すなら、少しずつ遅らせて余裕を作る)
            underruns++
            underrunAtNs = System.nanoTime()
            stuff = 0
            log("[buf] underrun #$underruns (synced) after ${sinceResume * frameSamples * 1000 / sampleRate}ms")
            aligned = false
            alignReason = "underrun"
            dropped = null
            return silence()
        }
        return output(frame)
    }

    /** 次のフレームで伸び縮みさせるサンプル数(+1・0・-1)と、前に伸び縮みさせてからのフレーム数 */
    private var stuff = 0
    private var stuffCount = 0

    /**
     * 1 フレーム取る。空なら、出力に書きためた音が鳴っている間は届くのを待つ
     * (以前は約 30 ms で無音を出していたので、出力にまだ余裕があるのに、曲の途中に無音が挟まっていた)。
     * 捨て直し・一時停止・新しい指示があったら、待つのをやめて null
     */
    private fun pollWhileOutputPlays(): ByteArray? {
        val waitMs = (outputAheadMs - outputHeldMs - OUTPUT_KEEP_MS).coerceIn(frameMs * 4, MAX_POLL_MS)
        val end = System.nanoTime() + waitMs * 1_000_000
        val gen = frames.generation
        val ep = frames.syncEpoch
        while (true) {
            frames.poll(frameMs)?.let { return it }
            if (closed || frames.paused || gen != frames.generation || ep != frames.syncEpoch || System.nanoTime() >= end) return null
        }
    }

    /**
     * AirPlay 2 のバッファ再生: 送信元はずっと先まで送ってくる(たまっていても捨てない)。
     * 届いた指示(anchor)の時刻に合わせて鳴らし、一時停止の間は、ためた音を残したまま無音を出す
     */
    private fun decodeBuffered(): Boolean {
        // 新しい指示(SETRATEANCHORTIME の rtpTime): そこから鳴らす(それより前にたまっている音は捨てる)
        val ep = frames.syncEpoch
        if (ep != myEpoch) {
            myEpoch = ep
            aligned = false
            alignReason = "anchor"
            bufferedWaitNs = 0L
        }
        if (frames.paused) {
            bufferedWaitNs = 0L
            // 一時停止中・まだ指示が無い: ためた音を残したまま、無音で待つ
            try { Thread.sleep(frameMs) } catch (e: InterruptedException) { return false }
            return if (closed) false else silence()
        }
        if (!aligned) {
            val start = frames.startRtp
            val skipped = if (start >= 0) frames.dropBefore(start) else 0
            bufferedSkipped += skipped
            // 少したまるまで待つ(1 フレーム届いただけで鳴らし始めると、曲の頭でぶつぶつ途切れるため)。
            // 途切れたあとは、くり返すほど多めに。音の終わりなどでそれ以上届かないときは、1 秒で打ち切って鳴らす
            val need = minOf(BUFFERED_TARGET * (1 + bufferedExtra), AirPlayBuffered.MAX_QUEUED_FRAMES / 2)
            val n = frames.size()
            if (n > 0 && bufferedWaitNs == 0L) bufferedWaitNs = System.nanoTime()
            if (n == 0 || (n < need && System.nanoTime() - bufferedWaitNs < BUFFERED_WAIT_NS)) {
                bufferedWaiting = true
                // まだ足りない: 待つ
                try { Thread.sleep(frameMs) } catch (e: InterruptedException) { return false }
                return if (closed) false else silence()
            }
            aligned = true
            bufferedWaiting = false
            sinceResume = 0
            dropped = null
            log("[sync] playing buffered audio from rtp ${frames.peekRtp()} ($alignReason): skipped $bufferedSkipped frame(s) before it, queued ${frames.size()} frames")
            bufferedSkipped = 0
        }
        // 1 台で鳴らすので、時刻には合わせない(捨てたり無音を挟んだりせず、順に鳴らす。送信元は TCP で待ってくれる)
        val frame = pollWhileOutputPlays()
        if (frame == null) {
            if (closed) return false
            // (待っている間に一時停止・曲送りの指示が来た: 途切れではない)
            if (frames.paused || frames.generation != myGen || frames.syncEpoch != myEpoch) return silence()
            underruns++
            // 1 フレームずつ鳴らしてはまた途切れるのをくり返さないよう、ためてから鳴らし直す
            aligned = false
            alignReason = "underrun"
            bufferedWaiting = true
            bufferedWaitNs = 0L
            bufferedExtra = if (sinceResume < BUFFERED_STABLE_FRAMES) minOf(3, bufferedExtra + 1) else 1
            if (underruns <= 20 || underruns % 100 == 0L) log("[buf] underrun #$underruns (buffered) after ${sinceResume * frameSamples * 1000 / sampleRate}ms")
            sinceResume = 0
            return silence()
        }
        return output(frame)
    }

    private var bufferedSkipped = 0

    /** sync を使わず、ためた量で鳴らす方式に切り替える */
    private fun distrustSync(why: String) {
        syncDistrusted = true
        frames.syncIgnored = true
        aligned = true
        alignSkipped = 0
        alignWaited = 0
        buffering = true
        log("[sync] sender timing does not match the audio ($why); playing by buffered amount instead")
    }

    /** 32 bit の RTP の時刻の差(a - b。一周しても正しく) */
    private fun rtpDiff(a: Long, b: Long): Long {
        val d = (a - b) and 0xFFFFFFFFL
        return if (d >= 0x80000000L) d - 0x100000000L else d
    }

    /** ためた状態を始めからにする(捨て直したとき) */
    private fun restart(reason: String) {
        buffering = true
        trimming = false
        toDrop = 0
        winMin = Int.MAX_VALUE
        winCount = 0
        extraPrebuffer = 0
        dropped = null
        aligned = false
        alignReason = reason
        alignSkipped = 0
        alignWaited = 0
        corrections = 0
        waitSyncFrames = 0
        sinceStart = 0
        syncDistrusted = false
        correcting = false
        lateAvg = 0.0
        stuff = 0
        underrunAtNs = 0L
        bufferedWaiting = true
        bufferedWaitNs = 0L
        bufferedExtra = 0
        bufferedSkipped = 0
        log("[sync] restart after $reason: buffer state reset, prebuffer back to ${prebufferTarget()} frames")
    }

    /** 1 フレームを鳴らす値にする(音量・間引いたあとのつなぎを入れて) */
    private fun output(frame: ByteArray): Boolean {
        val n = minOf(frameSamples, frame.size / (channels * 2))
        val g1 = gain
        val g0 = if (gainNow < 0) g1 else gainNow
        gainNow = g1
        val plain = g0 == 1.0 && g1 == 1.0
        val dr = dropped
        dropped = null
        // 間引いたすぐあとは、捨てたフレームの頭から今のフレームへ、短く重ねて移る(つなぎ目で波形が飛ばないように)
        val fade = if (dr != null) minOf(FADE_SAMPLES, n, dr.size / (channels * 2)) else 0
        for (i in 0 until n) {
            for (c in 0 until channels) {
                val o = (i * channels + c) * 2
                var v = pcm16(frame, o)
                if (i < fade && dr != null) {
                    val w = (i + 1).toDouble() / (fade + 1)
                    v = (pcm16(dr, o) * (1 - w) + v * w).toInt()
                }
                if (!plain) {
                    val g = g0 + (g1 - g0) * (i + 1) / n
                    // 16 bit に丸めるときは、小さな雑音(ディザ)を足す。切り捨てるだけだと、音量を下げたときに歪むため
                    v = if (g <= 0.0) 0 else Math.floor(v * g + 0.5 + dither()).toInt().coerceIn(-32768, 32767)
                }
                samples[c][i] = v
            }
        }
        var m = n
        val st = stuff
        stuff = 0
        if (st != 0 && n >= 64 && n == frameSamples) {
            m = n + st
            stretch(n, m)
        }
        blockSize = m
        frameSample = delivered
        delivered += m
        sinceResume++
        sinceStart++
        // 約 10 秒ごとに、たまっている量と回数をログに出す
        if (++statFrames % STAT_EVERY == 0L) {
            log(
                "[buf] queued=${frames.size()} frames (~${frames.size() * frameSamples * 1000 / sampleRate}ms), prebuffer=${prebufferTarget()}, " +
                    "underruns=$underruns, trimmed=$trimmed, synced=${frames.hasSync}",
            )
        }
        return true
    }

    /** -1〜+1 の三角形の分布の乱数(TPDF ディザ。16 bit の 1 段分) */
    private fun dither(): Double {
        fun next(): Int { rng = rng xor (rng shl 13); rng = rng xor (rng ushr 17); rng = rng xor (rng shl 5); return rng }
        return (next().toDouble() + next().toDouble()) / 4294967296.0
    }

    private var stretchTmp = IntArray(0)

    /** n サンプルを m サンプルに伸び縮みさせる(両端はそのままなので、前後のフレームとつながる。間は 3 次の補間) */
    private fun stretch(n: Int, m: Int) {
        if (stretchTmp.size < n) stretchTmp = IntArray(n)
        val t = stretchTmp
        val step = (n - 1).toDouble() / (m - 1)
        for (ch in samples) {
            System.arraycopy(ch, 0, t, 0, n)
            for (i in 0 until m) {
                val x = i * step
                val k = x.toInt().coerceAtMost(n - 2)
                val f = x - k
                val a = t[maxOf(k - 1, 0)].toDouble()
                val b = t[k].toDouble()
                val c = t[k + 1].toDouble()
                val d = t[minOf(k + 2, n - 1)].toDouble()
                val y = b + 0.5 * f * (c - a + f * (2 * a - 5 * b + 4 * c - d + f * (3 * (b - c) + d - a)))
                ch[i] = Math.round(y).toInt().coerceIn(-32768, 32767)
            }
        }
    }

    private fun pcm16(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xFF) or (b[o + 1].toInt() shl 8)

    companion object {
        // (1 フレーム(352 サンプル)は約 8ms)
        /** 鳴らし始める(鳴らし直す)までにためるフレーム数(約 0.2 秒。遅れは約 0.3〜0.6 秒) */
        const val PREBUFFER_FRAMES = 25
        /** これより多くたまったら、遅延を戻し始める */
        const val TRIM_ABOVE = 75
        /** 遅延を戻すときの目安 */
        const val TRIM_TO = 40
        /** AirPlay 2 のバッファ再生で、鳴らし始めるまでにためるフレーム数(約 0.3 秒) */
        const val BUFFERED_TARGET = 40
        /** 間引いたときに重ねるサンプル数(約 3ms) */
        const val FADE_SAMPLES = 128
        /** ログに出す間隔(フレーム。約 10 秒) */
        const val STAT_EVERY = 1250L
        /** 余りを見る区切り(フレーム。約 5 秒) */
        const val TRIM_WINDOW = 625
        /** 出力が鳴り始めるまでに渡す無音の上限(フレーム。約 3 秒) */
        const val PRIME_MAX_FRAMES = 375
        /** いま渡すフレームが実際に鳴るまでの時間の見込み(出力に書きためる量。ミリ秒) */
        const val OUTPUT_LEAD_MS = 200L
        /** 合わせるときに許すずれ(サンプル。約 12 ms) */
        const val ALIGN_TOLERANCE = 529L
        /** 合わせたあと、フレームごと捨てて直すずれ(サンプル。約 150 ms。ふつうは下の 1 サンプルずつの直しで足りる) */
        const val DRIFT_TOLERANCE = 6615L
        /** 1 サンプルずつ直し始める・やめるずれ(サンプル。約 20 ms・5 ms)と、速く直すずれ(約 50 ms) */
        const val STUFF_START = 882.0
        const val STUFF_STOP = 220.0
        const val STUFF_FAST = 2205.0
        /** ずれをならす長さ(フレーム。約 1 秒) */
        const val LATE_SMOOTH = 125.0
        /** 次の音がこれより先なら、その時刻まで無音で待つ(サンプル。約 150 ms) */
        const val EARLY_REALIGN = 6615L
        /** 途切れるたびに余分に遅らせる量の上限(サンプル。1 秒) */
        const val MAX_EXTRA_DELAY = 44100L
        /** 届くのを待つとき、出力に残しておく量(ミリ秒)と、1 回に待つ上限(ミリ秒) */
        const val OUTPUT_KEEP_MS = 80L
        const val MAX_POLL_MS = 500L
        /** バッファ再生で、少したまるのを待つ上限(ナノ秒) */
        const val BUFFERED_WAIT_NS = 1_000_000_000L
        /** バッファ再生で、これより長く続けて鳴らせていたら、前の途切れは忘れる(フレーム。約 60 秒) */
        const val BUFFERED_STABLE_FRAMES = 7500L
        /** これより遅れたら合わせ直す(サンプル。1 秒) */
        const val REALIGN_SAMPLES = 44100L
        /** 合わせるときにこれより多く捨てたら、sync を当てにしない(フレーム。約 2 秒) */
        const val DISTRUST_SKIP_FRAMES = 250
        /** 合わせるときにこれより長く待ったら、sync を当てにしない(フレーム。約 4 秒) */
        const val DISTRUST_WAIT_FRAMES = 500
        /** 捨て直したあと、新しい sync を待つ長さ(フレーム。約 1 秒) */
        const val SYNC_WAIT_FRAMES = 125
    }

    override fun seekSample(target: Long) {
        // ライブ受信ではシークできないので何もしない。
    }
}
