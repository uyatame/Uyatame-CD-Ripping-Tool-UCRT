package com.uyatame.ucrt.player

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.BlockingQueue
import java.util.concurrent.TimeUnit

/**
 * ステレオのアップサンプリングを、複数のコアで流れ作業にする。
 *
 * アップサンプリングの段 × 左右ごとに専用のスレッドを持ち(×8 なら 3 段 × 2 = 6 スレッド)、
 * 各スレッドは前のスレッドから受け取ったかたまりを計算して次のスレッドへ渡すだけなので、
 * 段ごとに全員を待ち合わせる必要がない。最後のスレッドが左右を合わせて out を呼ぶ。
 * 各段・各チャンネルの FIR は 1 スレッドのときと同じものを同じ順に通すので、結果もまったく同じ。
 *
 * スレッドの数(左右の段のスレッド + 出力の 1 本)は maxThreads までにする。段が多くて超えるときは、
 * 続いた段を 1 本のスレッドにまとめる(軽い前の段からまとめ、いちばん重いスレッドがなるべく軽くなるように)。
 * 以前は ×16(4 段)で 9 本になり、8 コアの端末でコアの数を超えていた。
 *
 * out(チャンネル交互の float, フレーム数, 音量の倍率) は、出力用のスレッドから順に呼ばれる。
 */
internal class UpsamplePipeline(
    factor: Int,
    /** 使ってよいスレッドの数の上限(3 未満でも、左右と出力の 3 本は使う) */
    maxThreads: Int = Runtime.getRuntime().availableProcessors(),
    private val out: (FloatArray, Int, Float) -> Unit,
) {
    /** スレッドのあいだで受け渡すかたまり。使い終わったら home(持ち主の空きの列)に返す */
    private class Buf(val home: BlockingQueue<Buf>) {
        var data = FloatArray(0)
        var frames = 0
        var gain = 1f
    }

    @Volatile private var closed = false
    private val threads = ArrayList<Thread>()

    /** 各つなぎ目に置けるかたまりの数 */
    private val depth = 4

    private val inFree = Array(2) { newFree() }
    private val inQ = Array<BlockingQueue<Buf>>(2) { ArrayBlockingQueue(depth) }

    /** 使っているスレッドの数(ログ用) */
    val threadCount: Int get() = threads.size

    /** 左右それぞれの、段のスレッドの数(段をまとめたときは段の数より少ない。ログ・テスト用) */
    var stageGroups = 0
        private set

    private fun newFree(): BlockingQueue<Buf> {
        val q = ArrayBlockingQueue<Buf>(depth)
        repeat(depth) { q.put(Buf(q)) }
        return q
    }

    init {
        // 左右それぞれに、同じ並びの段を作る(状態は別々)
        val chains = Array(2) { Upsampler.plan(factor, 1) }
        // 段をスレッドに割り当てる(スレッドの数を maxThreads までにするため、必要なら続いた段をまとめる)
        val groups = split(stageCosts(chains[0]), groupCount(chains[0].size, maxThreads))
        stageGroups = groups.size
        var q: Array<BlockingQueue<Buf>> = arrayOf(inQ[0], inQ[1])
        for (range in groups) {
            val next = Array<BlockingQueue<Buf>>(2) { ArrayBlockingQueue(depth) }
            for (c in 0..1) {
                val sts = range.map { chains[c][it] }
                var mult = 1
                for (st in sts) mult *= st.factor
                val src = q[c]
                val dst = next[c]
                val free = newFree()
                val label = if (range.first == range.last) "${range.first + 1}" else "${range.first + 1}-${range.last + 1}"
                start("upsample-$label${if (c == 0) "L" else "R"}") {
                    // まとめた段の途中の結果を置く場所(このスレッド専用)
                    val tmp = Array(sts.size - 1) { FloatArray(0) }
                    while (!closed) {
                        // 止めるまで待つ(前のスレッドから届けばすぐ起きる。届かない間は起きない)
                        val b = src.take()
                        val o = free.take()
                        val n = b.frames * mult
                        if (o.data.size < n) o.data = FloatArray(n)
                        var from = b.data
                        var frames = b.frames
                        for (k in sts.indices) {
                            val st = sts[k]
                            val nf = frames * st.factor
                            val to = if (k == sts.lastIndex) o.data else {
                                if (tmp[k].size < nf) tmp[k] = FloatArray(nf)
                                tmp[k]
                            }
                            st.process(from, frames, to)
                            from = to
                            frames = nf
                        }
                        o.frames = n
                        o.gain = b.gain
                        b.home.offer(b)
                        dst.put(o)
                    }
                }
            }
            q = next
        }
        val last = q
        start("upsample-out") {
            var buf = FloatArray(0)
            while (!closed) {
                val l = last[0].take()
                val r = last[1].take()
                val n = l.frames
                if (buf.size < n * 2) buf = FloatArray(n * 2)
                val ld = l.data
                val rd = r.data
                var k = 0
                for (i in 0 until n) {
                    buf[k] = ld[i]
                    buf[k + 1] = rd[i]
                    k += 2
                }
                val g = l.gain
                l.home.offer(l)
                r.home.offer(r)
                out(buf, n, g)
            }
        }
    }

    private fun start(name: String, body: () -> Unit) {
        val t = Thread({
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO) }
            try {
                body()
            } catch (e: InterruptedException) {
                // 終了
            } catch (e: Exception) {
                AudioEngine.log("upsample pipeline error: ${e.javaClass.simpleName}: ${e.message}")
            }
        }, name)
        t.isDaemon = true
        threads.add(t)
        t.start()
    }

    /** 列から取り出す(止めるまで待つ。止めたら null) */
    private fun take(q: BlockingQueue<Buf>, stop: () -> Boolean = { false }): Buf? {
        while (!closed && !stop()) {
            q.poll(50, TimeUnit.MILLISECONDS)?.let { return it }
        }
        return null
    }

    /** 列に入れる(空くまで待つ。止めたら false) */
    private fun put(q: BlockingQueue<Buf>, b: Buf, stop: () -> Boolean = { false }): Boolean {
        while (!closed && !stop()) {
            if (q.offer(b, 50, TimeUnit.MILLISECONDS)) return true
        }
        return false
    }

    /**
     * チャンネル交互(2ch)の float を frames フレーム入れる。流れ作業が詰まっていれば空くまで待つ。
     * stop() が true になったら途中でやめて false を返す
     */
    fun submit(input: FloatArray, frames: Int, gain: Float, stop: () -> Boolean): Boolean {
        val l = take(inFree[0], stop) ?: return false
        val r = take(inFree[1], stop) ?: run { l.home.offer(l); return false }
        if (l.data.size < frames) l.data = FloatArray(frames)
        if (r.data.size < frames) r.data = FloatArray(frames)
        val ld = l.data
        val rd = r.data
        var k = 0
        for (i in 0 until frames) {
            ld[i] = input[k]
            rd[i] = input[k + 1]
            k += 2
        }
        l.frames = frames; r.frames = frames
        l.gain = gain; r.gain = gain
        if (!put(inQ[0], l, stop)) { l.home.offer(l); r.home.offer(r); return false }
        // 左を入れたら、右も必ず入れる(左右のかたまりの順番がずれないように)
        // (stop を渡さないと、止めるときに右だけ待ち続けて再生のスレッドが固まる)
        if (!put(inQ[1], r, stop)) { r.home.offer(r); return false }
        return true
    }

    /** 止める(待っているスレッドは起こして終わらせる) */
    fun close() {
        closed = true
        for (t in threads) t.interrupt()
    }

    /**
     * 止めて、スレッドが終わるのを(合わせて ms ミリ秒まで)待つ。出力を手放す前に呼ぶ。
     * 待たないと、手放したあとの出力に書き込んで、アプリごと落ちることがある
     */
    fun closeAndWait(ms: Long = 500) {
        close()
        val end = System.nanoTime() + ms * 1_000_000
        for (t in threads) {
            if (t === Thread.currentThread()) continue
            val left = (end - System.nanoTime()) / 1_000_000
            if (left <= 0) break
            try { t.join(left) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); break }
        }
    }

    val isClosed: Boolean get() = closed

    companion object {
        /**
         * コアが cores 個の端末で、流れ作業に使ってよいスレッドの数。
         * 曲を読んで流れ作業に入れるスレッド(再生のスレッド)の分を 1 つ残し、全部でコアの数を超えないようにする
         */
        fun threadsFor(cores: Int): Int = (cores - 1).coerceAtLeast(3)

        /**
         * 各段の重さ。入力 1 サンプルあたりに計算する掛け算の数
         * (その段の出力のサンプル数 × 1 位相あたりのタップ数。後ろの段ほど出力が多い)
         */
        internal fun stageCosts(stages: List<FirStage>): LongArray {
            var mult = 1L
            return LongArray(stages.size) { i ->
                mult *= stages[i].factor
                mult * stages[i].taps
            }
        }

        /** 左右それぞれに使える、段のスレッドの数(左右 × この数 + 出力の 1 本が maxThreads を超えないように。最低 1) */
        internal fun groupCount(stages: Int, maxThreads: Int): Int =
            ((maxThreads - 1) / 2).coerceAtMost(stages).coerceAtLeast(1)

        /**
         * 段(重さ costs)を、順番を変えずに groups 個のまとまりに分ける。
         * いちばん重いまとまりがなるべく軽くなる分け方を選ぶ(段は 5 つ程度なので、全部の分け方を比べる)
         */
        internal fun split(costs: LongArray, groups: Int): List<IntRange> {
            val n = costs.size
            if (n == 0) return emptyList()
            val g = groups.coerceIn(1, n)
            val prefix = LongArray(n + 1)
            for (i in 0 until n) prefix[i + 1] = prefix[i] + costs[i]
            // best[k][i]: 最初の i 段を k 個に分けたときの、いちばん重いまとまりの重さ。cut[k][i]: そのときの最後の切れ目
            val inf = Long.MAX_VALUE
            val best = Array(g + 1) { LongArray(n + 1) { inf } }
            val cut = Array(g + 1) { IntArray(n + 1) }
            best[0][0] = 0
            for (k in 1..g) {
                for (i in k..n) {
                    for (j in (k - 1) until i) {
                        if (best[k - 1][j] == inf) continue
                        val w = maxOf(best[k - 1][j], prefix[i] - prefix[j])
                        // 同じ重さなら、前のまとまりを大きくする(前の段は軽いので、まとめても負担が少ない)
                        if (w < best[k][i] || (w == best[k][i] && j > cut[k][i])) {
                            best[k][i] = w
                            cut[k][i] = j
                        }
                    }
                }
            }
            val out = ArrayList<IntRange>(g)
            var i = n
            for (k in g downTo 1) {
                val j = cut[k][i]
                out.add(j until i)
                i = j
            }
            out.reverse()
            return out
        }
    }
}
