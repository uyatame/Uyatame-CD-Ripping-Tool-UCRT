package com.uyatame.ucrt.rip

import com.uyatame.ucrt.usb.TocTrack
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * 1 枚のディスクの取り込みでの CTDB の照合と修復。全部の音楽のトラックを順に取り込むときだけ使う
 * (CTDB はディスク全体で照合するため)。
 * 取り込みながら、曲の音を CtdbCalc に渡し、修復に備えて曲ごとの生の音(PCM)を keepDir に残す(keepDir が null なら残さない)。
 * 取り込みのあと verify で照合し、直せるときは曲ごとの直し方(何語目をどう直すか)を返す。残した音は cleanup で消す
 */
class CtdbSession(
    val tracks: List<TocTrack>,
    val leadOut: Int,
    private val keepDir: File?,
    /** 照合に使う値の数(多いほど多く直せるが、計算が重い。古い端末では 8) */
    npar: Int = 16,
) {
    /** 曲の頭の語の位置(ディスクの頭から) */
    private val startWord = LongArray(tracks.size + 1)

    init {
        for (i in tracks.indices) startWord[i + 1] = startWord[i] + (tracks[i].endLba - tracks[i].startLba).toLong() * 1176
    }

    val calc = CtdbCalc(startWord[tracks.size], npar)

    /** 照合できる形か(曲がつながっていて、長さが足りる) */
    val usable: Boolean = tracks.isNotEmpty() && calc.usable &&
        tracks.zipWithNext().all { (a, b) -> a.endLba == b.startLba }

    fun rawFile(i: Int): File? = keepDir?.let { File(it, "ctdb_track_${tracks[i].number}.pcm") }

    // ---- 受け取った音の計算と保存は、別のスレッドで行う(取り込みの速さを落とさないように) ----

    /** 音の塊(track が −1 なら曲の終わり、−2 なら全部の終わり) */
    private class Chunk(val track: Int, val b: ByteArray?)

    private val queue = java.util.concurrent.ArrayBlockingQueue<Chunk>(48)
    private var worker: Thread? = null
    @Volatile private var keptAll = keepDir != null
    @Volatile private var failed = false
    /** 順に取り込み始めた曲の数(取り込むスレッド) */
    private var started = 0
    /** 順に受け取り終えた曲の数(計算のスレッド) */
    @Volatile private var fed = 0
    private var out: OutputStream? = null
    private var outFile: File? = null
    private var current = -1

    private fun ensureWorker() {
        if (worker != null) return
        worker = Thread({
            try {
                while (true) {
                    val c = queue.take()
                    when (c.track) {
                        -2 -> break
                        -1 -> { closeOut(); fed++ }
                        else -> {
                            if (c.track != current) { closeOut(); openOut(c.track) }
                            val b = c.b!!
                            calc.feed(b, 0, b.size)
                            val o = out
                            if (o != null) {
                                try {
                                    o.write(b)
                                } catch (e: Exception) {
                                    // 書けなかった(空きが無いなど): 残した音は消して、修復はしない(取り込む曲のために空きを返す)
                                    dropKept()
                                }
                            }
                        }
                    }
                }
            } catch (e: InterruptedException) {
                failed = true
            } catch (e: Throwable) {
                failed = true
            } finally {
                if (failed) queue.clear()
                closeOut()
            }
        }, "ctdb").apply { isDaemon = true; start() }
    }

    private fun openOut(i: Int) {
        current = i
        if (!keptAll) return
        val f = rawFile(i) ?: return
        out = try {
            BufferedOutputStream(FileOutputStream(f), 1 shl 16).also { outFile = f }
        } catch (e: Exception) {
            dropKept()
            null
        }
    }

    private fun closeOut() {
        val o = out ?: return
        out = null
        try {
            o.close()
        } catch (e: Exception) {
            dropKept()
        }
    }

    private fun dropKept() {
        keptAll = false
        runCatching { out?.close() }
        out = null
        for (i in tracks.indices) rawFile(i)?.delete()
    }

    private fun put(c: Chunk) {
        if (failed && c.track != -2) return
        try {
            while (true) {
                val w = worker
                if (w == null || !w.isAlive) { failed = true; return }
                if (failed && c.track != -2) return
                if (queue.offer(c, 100, java.util.concurrent.TimeUnit.MILLISECONDS)) return
            }
        } catch (e: InterruptedException) {
            failed = true
            Thread.currentThread().interrupt()
        }
    }

    /** i 番目の曲の取り込みを始める。返す関数に、その曲の音を順に渡す */
    fun startTrack(i: Int): (ByteArray, Int, Int) -> Unit {
        // 飛ばした曲があれば(すでにあるファイルを取り込まなかったなど)、照合しない
        if (i != started) failed = true
        started = i + 1
        ensureWorker()
        return { b, off, len -> if (!failed && len > 0) put(Chunk(i, b.copyOfRange(off, off + len))) }
    }

    /** i 番目の曲を書き終えた */
    fun endTrack(i: Int) {
        if (!failed) put(Chunk(-1, null))
    }

    /** 計算を終える(受け取った分を全部計算し終えるまで待つ) */
    private fun finishWorker() {
        val w = worker ?: return
        if (w.isAlive) put(Chunk(-2, null))
        runCatching { w.join() }
        worker = null
    }

    /** 全部の曲の音を受け取ったか(計算を終えてから見る) */
    val complete: Boolean get() {
        finishWorker()
        return usable && !failed && fed == tracks.size && calc.complete
    }

    /** 修復のために、全部の曲の音を残せたか */
    val kept: Boolean get() = complete && keptAll

    /** 照合の結果 */
    class Outcome(
        val state: State,
        /** 一致したデータベースの件数の信頼度の合計 */
        val confidence: Int = 0,
        /** データベースにある件数の信頼度の合計 */
        val totalConfidence: Int = 0,
        /** 直せる語の数 */
        val repairs: Int = 0,
        /** 曲(番号)ごとの直し方: 曲の頭からの語の位置と、xor する値 */
        val patches: Map<Int, Patch> = emptyMap(),
        /** 基準とのずれ(サンプル) */
        val offsetSamples: Int = 0,
        val message: String = "",
    )

    enum class State { VERIFIED, REPAIRABLE, MISMATCH, NOT_FOUND, NO_CONNECTION, NOT_CHECKED }

    class Patch(val words: LongArray, val values: IntArray)

    /** CTDB に送る TOC(全部のトラック。データトラックも含む) */
    fun toc(allTracks: List<TocTrack>): String = CtdbClient.tocString(allTracks, leadOut)

    /**
     * 照合する。lookup はデータベースの一覧を取り、fetch は修復の値を取る(どちらも、つながらなければ例外)
     */
    fun verify(
        toc: String,
        lookup: (String) -> List<CtdbClient.Entry>,
        fetch: (CtdbClient.Entry, Int) -> IntArray?,
    ): Outcome {
        if (!complete) return Outcome(State.NOT_CHECKED)
        val all = try {
            lookup(toc)
        } catch (e: Exception) {
            return Outcome(State.NO_CONNECTION, message = e.message ?: e.javaClass.simpleName)
        }
        val span = (tracks.last().endLba - tracks.first().startLba)
        val entries = all.filter { it.stride == calc.stride && CtdbClient.audioSpan(it.toc) == span }
        if (entries.isEmpty()) return Outcome(State.NOT_FOUND)
        val total = entries.sumOf { it.confidence }
        val found = entries.map { it to calc.findOffset(it.syn0, it.crc) }
        val ok = found.filter { it.second?.hasErrors == false }
        if (ok.isNotEmpty()) {
            val best = ok.maxByOrNull { it.first.confidence }!!
            return Outcome(State.VERIFIED, ok.sumOf { it.first.confidence }, total, offsetSamples = best.second!!.shift / 2)
        }
        // 一致しない: 信頼度の高い順に、直せるものを探す
        var fetchError: String? = null
        for ((e, m) in found.filter { it.second != null && it.first.parityUrl.isNotEmpty() }.sortedByDescending { it.first.confidence }) {
            val npar = minOf(e.npar, calc.npar)
            val syn = try {
                fetch(e, npar)
            } catch (ex: Exception) {
                fetchError = ex.message ?: ex.javaClass.simpleName
                null
            } ?: continue
            val plan = calc.repair(syn, npar, m!!.shift, e.crc) ?: continue
            return Outcome(State.REPAIRABLE, 0, total, plan.count, split(plan), m.shift / 2)
        }
        return Outcome(State.MISMATCH, 0, total, message = fetchError.orEmpty())
    }

    /** ディスク全体の語の位置を、曲ごとに分ける */
    private fun split(plan: CtdbCalc.Repair): Map<Int, Patch> {
        val byTrack = LinkedHashMap<Int, Pair<ArrayList<Long>, ArrayList<Int>>>()
        for (k in 0 until plan.count) {
            val w = plan.positions[k]
            var i = 0
            while (i + 1 < tracks.size && startWord[i + 1] <= w) i++
            val (ws, vs) = byTrack.getOrPut(tracks[i].number) { ArrayList<Long>() to ArrayList() }
            ws.add(w - startWord[i])
            vs.add(plan.values[k])
        }
        return byTrack.mapValues { (_, p) -> Patch(p.first.toLongArray(), p.second.toIntArray()) }
    }

    /**
     * 残した曲の音を、直しながら sink に書く(修復した曲を書き直すとき)。
     * onProgress は 0〜1、check は中止の確認(中止なら例外を投げる)
     */
    fun replay(i: Int, patch: Patch, sink: AudioSink, onProgress: (Float) -> Unit, check: () -> Unit) {
        val f = rawFile(i) ?: throw IllegalStateException("no raw audio")
        val total = f.length()
        val buf = ByteArray(1 shl 16)
        var pos = 0L
        var k = 0
        f.inputStream().use { inp ->
            while (true) {
                check()
                // 塊をいっぱいまで読む(塊の長さを偶数にして、語が塊の切れ目で分かれないように)
                var n = 0
                while (n < buf.size) {
                    val r = inp.read(buf, n, buf.size - n)
                    if (r <= 0) break
                    n += r
                }
                if (n <= 0) break
                while (k < patch.words.size && patch.words[k] * 2 + 1 < pos + n) {
                    val b = (patch.words[k] * 2 - pos).toInt()
                    if (b >= 0) {
                        buf[b] = (buf[b].toInt() xor (patch.values[k] and 0xFF)).toByte()
                        buf[b + 1] = (buf[b + 1].toInt() xor (patch.values[k] shr 8)).toByte()
                    }
                    k++
                }
                sink.write(buf, 0, n)
                pos += n
                if (total > 0) onProgress(pos.toFloat() / total)
                if (n < buf.size) break
            }
        }
        if (k != patch.words.size) throw IllegalStateException("repair position beyond the track")
    }

    /** 残した音を消す(計算のスレッドも止める。中止したときも呼ぶ) */
    fun cleanup() {
        failed = true
        val w = worker
        if (w != null) {
            queue.clear()
            queue.offer(Chunk(-2, null))
            runCatching { w.join(5000) }
            if (w.isAlive) w.interrupt()
            worker = null
        }
        runCatching { out?.close() }
        out = null
        for (i in tracks.indices) rawFile(i)?.delete()
    }
}

/** 書き出しの手前で音を写して渡す(CTDB の計算・残す音のため) */
class TapSink(private val inner: AudioSink, private val tap: (ByteArray, Int, Int) -> Unit) : AudioSink {
    override fun write(buf: ByteArray, off: Int, len: Int) {
        tap(buf, off, len)
        inner.write(buf, off, len)
    }

    override fun finish() = inner.finish()
    override fun abort() = inner.abort()
}
