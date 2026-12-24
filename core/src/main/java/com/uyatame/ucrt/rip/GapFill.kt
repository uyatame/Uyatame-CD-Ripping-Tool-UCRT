package com.uyatame.ucrt.rip

import java.io.File
import java.io.RandomAccessFile

/**
 * 取り込みで直せなかった短い欠けを、前後の波形から補う(補間)。
 *
 * 使う場面は限る: CTDB で直せず、AccurateRip とも一致しなかった曲の、C2 エラーで位置が分かっている
 * 数ミリ秒までの欠けだけ。補った曲は元の音と同じではない(AccurateRip とは一致しない)ので、ログと CUE に位置を残す。
 *
 * 補い方: 欠けの前の音から先を予測した波形と、後ろの音から手前へ予測した波形を、少しずつ重ねる(線形予測。係数は Burg 法)。
 * 前後に十分な音が無いとき(曲の端など)は、両端を直線でつなぐ。
 * 音は 44.1 kHz・16 bit・2 チャンネル(CD の生の音)。Android の部品に頼らない(PC 上の単体テストで確かめられるように。Android 4.0 でも動く)。
 */
object GapFill {
    const val RATE = 44100
    const val CHANNELS = 2
    private const val FRAME_BYTES = 4

    /** 補う欠けの長さの上限(ミリ秒)。これより長い欠けは補わない(補間では元の音に近づけられないため) */
    const val MAX_MS = 5

    /** 上限のフレーム数 */
    val maxFrames: Int get() = RATE * MAX_MS / 1000

    /** 予測に使う前後の音(フレーム) */
    private const val CONTEXT = 1024

    /** 予測の次数 */
    private const val ORDER = 32

    /** 欠け(曲の先頭からのフレーム。end は含まない) */
    class Span(val start: Long, val end: Long) {
        val length: Long get() = end - start
        override fun toString(): String = "[$start, $end)"
    }

    /** 補った結果(start から、補ったフレームの値。左右交互) */
    class Fill(val start: Long, val samples: ShortArray) {
        val frames: Int get() = samples.size / CHANNELS
    }

    /**
     * 読めなかったセクターから、曲の中で欠けているフレームを求める。
     * @param bad (LBA, C2 の印(294 バイト。null なら位置が分からないのでセクター全体))
     * @param startByte 曲の始まり(ディスクの先頭からのバイト。オフセット補正込み)
     * @param totalBytes 曲の長さ(バイト)
     */
    fun spansFromSectors(bad: List<Pair<Int, ByteArray?>>, startByte: Long, totalBytes: Long): List<Span> {
        val frames = ArrayList<Long>()
        for ((lba, mask) in bad) {
            val base = lba.toLong() * 2352 - startByte
            var lastFrame = Long.MIN_VALUE
            for (j in 0 until 2352) {
                val hit = mask == null || ((mask[j shr 3].toInt() shr (7 - (j and 7))) and 1) != 0
                if (!hit) continue
                val b = base + j
                if (b < 0 || b >= totalBytes) continue
                val f = b / FRAME_BYTES
                if (f != lastFrame) { frames.add(f); lastFrame = f }
            }
        }
        if (frames.isEmpty()) return emptyList()
        frames.sort()
        val out = ArrayList<Span>()
        var s = frames[0]
        var e = s + 1
        for (k in 1 until frames.size) {
            val f = frames[k]
            if (f < e) continue
            if (f == e) { e++; continue }
            out.add(Span(s, e)); s = f; e = f + 1
        }
        out.add(Span(s, e))
        return merge(out)
    }

    /** 近い欠け(あいだが join フレーム未満)は 1 つにまとめる(あいだの音は予測に使えるほど長くないため) */
    fun merge(spans: List<Span>, join: Int = 16): List<Span> {
        if (spans.isEmpty()) return spans
        val sorted = spans.sortedBy { it.start }
        val out = ArrayList<Span>()
        var cur = sorted[0]
        for (k in 1 until sorted.size) {
            val n = sorted[k]
            cur = if (n.start - cur.end < join) Span(cur.start, maxOf(cur.end, n.end)) else { out.add(cur); n }
        }
        out.add(cur)
        return out
    }

    /** 補える(上限より短い)欠けと、長すぎて補えない欠けに分ける */
    fun split(spans: List<Span>): Pair<List<Span>, List<Span>> = spans.partition { it.length in 1..maxFrames.toLong() }

    /**
     * 残した生の音(曲の全体)から、欠けを補った値を求める。
     * @param raw 曲の生の音(16 bit・2 チャンネル・リトルエンディアン)
     * @param avoid 補わない欠け(長すぎるもの)。壊れた音なので、前後の手本に入れない
     */
    fun compute(raw: File, spans: List<Span>, avoid: List<Span> = emptyList()): List<Fill> {
        val broken = spans + avoid
        val total = raw.length() / FRAME_BYTES
        val out = ArrayList<Fill>()
        RandomAccessFile(raw, "r").use { f ->
            for (s in spans) {
                if (s.start < 0 || s.end > total || s.length <= 0) continue
                // 前後の音は、ほかの欠けに入らないところまで
                val prevEnd = broken.filter { it !== s && it.end <= s.start }.maxOfOrNull { it.end } ?: 0L
                val nextStart = broken.filter { it !== s && it.start >= s.end }.minOfOrNull { it.start } ?: total
                val from = maxOf(prevEnd, s.start - CONTEXT)
                val to = minOf(nextStart, s.end + CONTEXT)
                val n = (to - from).toInt()
                val buf = ByteArray(n * FRAME_BYTES)
                f.seek(from * FRAME_BYTES)
                f.readFully(buf)
                val pcm = ShortArray(n * CHANNELS)
                for (i in pcm.indices) pcm[i] = ((buf[i * 2].toInt() and 0xFF) or (buf[i * 2 + 1].toInt() shl 8)).toShort()
                val gapAt = (s.start - from).toInt()
                val len = s.length.toInt()
                out.add(Fill(s.start, fill(pcm, gapAt, len)))
            }
        }
        return out
    }

    /**
     * 左右交互の音 pcm の、gapAt から len フレームを補った値を返す(pcm は書き換えない)。
     * 欠けの前後の音を使う
     */
    fun fill(pcm: ShortArray, gapAt: Int, len: Int): ShortArray {
        val frames = pcm.size / CHANNELS
        val out = ShortArray(len * CHANNELS)
        for (c in 0 until CHANNELS) {
            val left = DoubleArray(gapAt) { pcm[it * CHANNELS + c].toDouble() }
            val rightLen = frames - gapAt - len
            val right = DoubleArray(maxOf(rightLen, 0)) { pcm[(gapAt + len + it) * CHANNELS + c].toDouble() }
            val v = fillChannel(left, right, len)
            for (i in 0 until len) out[i * CHANNELS + c] = v[i].let { Math.round(it).coerceIn(-32768L, 32767L).toInt().toShort() }
        }
        return out
    }

    /** 1 チャンネルの欠けを補う(left: 欠けの前の音、right: 欠けの後ろの音) */
    internal fun fillChannel(left: DoubleArray, right: DoubleArray, len: Int): DoubleArray {
        val minCtx = 64
        val a = left.lastOrNull() ?: right.firstOrNull() ?: 0.0
        val b = right.firstOrNull() ?: a
        if (left.size < minCtx || right.size < minCtx) {
            // 前後の音が足りない: 両端を直線でつなぐ
            return DoubleArray(len) { i -> a + (b - a) * (i + 1) / (len + 1) }
        }
        val order = minOf(ORDER, left.size / 4, right.size / 4)
        val fwd = extrapolate(left, order, len)
        // 後ろの音を逆向きにして、同じように「先」を予測し、もう一度逆にする
        val rev = DoubleArray(right.size) { right[right.size - 1 - it] }
        val bwdRev = extrapolate(rev, order, len)
        val out = DoubleArray(len)
        for (i in 0 until len) {
            val w = (i + 1).toDouble() / (len + 1)
            // 前からの予測から、後ろからの予測へ、なめらかに移る
            val ww = 0.5 - 0.5 * Math.cos(Math.PI * w)
            out[i] = fwd[i] * (1 - ww) + bwdRev[len - 1 - i] * ww
        }
        return out
    }

    /** x の続きを n 個予測する(係数は Burg 法で x から求める) */
    private fun extrapolate(x: DoubleArray, order: Int, n: Int): DoubleArray {
        val a = burg(x, order)
        val hist = DoubleArray(order + n)
        for (i in 0 until order) hist[i] = x[x.size - order + i]
        for (i in 0 until n) {
            var s = 0.0
            for (k in 1..order) s -= a[k] * hist[order + i - k]
            hist[order + i] = s
        }
        // 予測が発散したとき(係数が不安定なとき)は、直前の値を少しずつ 0 へ近づける
        val limit = 32768.0 * 1.5
        val out = DoubleArray(n)
        for (i in 0 until n) {
            val v = hist[order + i]
            out[i] = if (v.isNaN() || v > limit || v < -limit) x.last() * (1 - (i + 1).toDouble() / (n + 1)) else v
        }
        return out
    }

    /** Burg 法で予測の係数を求める(a[0] = 1。x[n] + Σ a[k]·x[n-k] ≈ 0) */
    internal fun burg(x: DoubleArray, order: Int): DoubleArray {
        val n = x.size
        val a = DoubleArray(order + 1)
        a[0] = 1.0
        val f = x.copyOf()
        val b = x.copyOf()
        var dk = 0.0
        for (j in 0 until n) dk += 2 * x[j] * x[j]
        dk -= x[0] * x[0] + x[n - 1] * x[n - 1]
        if (dk <= 0.0) return a
        for (k in 0 until order) {
            var mu = 0.0
            for (i in 0 until n - k - 1) mu += f[i + k + 1] * b[i]
            mu *= -2.0 / dk
            // 係数を更新する
            val half = (k + 1) / 2
            for (i in 0..half) {
                val t1 = a[i] + mu * a[k + 1 - i]
                val t2 = a[k + 1 - i] + mu * a[i]
                a[i] = t1
                a[k + 1 - i] = t2
            }
            // 前向き・後ろ向きの誤差を更新する
            for (i in 0 until n - k - 1) {
                val t1 = f[i + k + 1] + mu * b[i]
                val t2 = b[i] + mu * f[i + k + 1]
                f[i + k + 1] = t1
                b[i] = t2
            }
            dk = (1.0 - mu * mu) * dk - f[k + 1] * f[k + 1] - b[n - k - 2] * b[n - k - 2]
            if (dk <= 1e-9) break
        }
        a[0] = 1.0
        return a
    }

    /**
     * 残した生の音を、補った値で上書きしながら sink に書く(補った曲を書き直すとき)。
     * onProgress は 0〜1、check は中止の確認(中止なら例外を投げる)
     */
    fun replay(raw: File, fills: List<Fill>, sink: AudioSink, onProgress: (Float) -> Unit, check: () -> Unit) {
        val total = raw.length()
        val buf = ByteArray(1 shl 16)
        var pos = 0L
        val sorted = fills.sortedBy { it.start }
        raw.inputStream().use { inp ->
            while (true) {
                check()
                var n = 0
                while (n < buf.size) {
                    val r = inp.read(buf, n, buf.size - n)
                    if (r <= 0) break
                    n += r
                }
                if (n <= 0) break
                // この塊に掛かる補った値を書き込む
                for (fl in sorted) {
                    val fs = fl.start * FRAME_BYTES
                    val fe = fs + fl.samples.size * 2L
                    if (fe <= pos || fs >= pos + n) continue
                    for (k in fl.samples.indices) {
                        val bpos = fs + k * 2L - pos
                        if (bpos < 0 || bpos + 1 >= n) continue
                        val v = fl.samples[k].toInt()
                        buf[bpos.toInt()] = v.toByte()
                        buf[bpos.toInt() + 1] = (v shr 8).toByte()
                    }
                }
                sink.write(buf, 0, n)
                pos += n
                if (total > 0) onProgress(pos.toFloat() / total)
                if (n < buf.size) break
            }
        }
    }

    /** "1:23.456 (0.20 ms)" の形(ログ・CUE 用) */
    fun describe(s: Span): String {
        val ms = s.start * 1000 / RATE
        return String.format(
            java.util.Locale.ROOT, "%d:%02d.%03d (%.2f ms)",
            ms / 60000, ms / 1000 % 60, ms % 1000, s.length * 1000.0 / RATE,
        )
    }
}

/**
 * 補うために、曲の生の音を一時的に残す(取り込みのあいだ、アプリのキャッシュに)。
 * 欠けが無かった曲・補えない曲の音は、その曲を取り込み終えたらすぐ消す
 */
class GapKeeper(private val dir: File) {
    private var out: java.io.OutputStream? = null
    private var cur = -1
    @Volatile private var broken = false

    init {
        runCatching { dir.deleteRecursively(); dir.mkdirs() }
    }

    fun file(number: Int): File = File(dir, "gap_track_$number.pcm")

    /**
     * 曲を取り込み始めるときに呼ぶ。空きが足りなければ null(この曲は補わない)。
     * 返したものに、書き出す前の音を渡す
     */
    fun tap(number: Int, bytes: Long): ((ByteArray, Int, Int) -> Unit)? {
        close()
        // 残す音と、取り込む曲(同じ場所に書くこともある)の両方が入る空きがあるときだけ
        if (dir.usableSpace < bytes * 2 + 64L * 1024 * 1024) return null
        val f = file(number)
        out = runCatching { java.io.BufferedOutputStream(java.io.FileOutputStream(f), 1 shl 16) }.getOrNull() ?: return null
        cur = number
        broken = false
        return { b, off, len ->
            if (!broken) {
                try {
                    out?.write(b, off, len)
                } catch (e: Exception) {
                    // 書けなくなったら(空きが無いなど)、この曲は補わない
                    broken = true
                    runCatching { out?.close() }
                    out = null
                    f.delete()
                }
            }
        }
    }

    /** 曲を取り込み終えたら呼ぶ。補える欠けが無ければ、残した音を消す */
    fun end(number: Int, gaps: List<GapFill.Span>) {
        if (cur == number) close()
        if (broken || GapFill.split(gaps).first.isEmpty()) file(number).delete()
    }

    private fun close() {
        runCatching { out?.close() }
        out = null
        cur = -1
    }

    /** 残した音をすべて消す(取り込みを終えたとき・中止したとき) */
    fun cleanup() {
        close()
        runCatching { dir.deleteRecursively() }
    }
}
