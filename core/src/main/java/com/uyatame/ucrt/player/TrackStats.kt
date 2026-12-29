package com.uyatame.ucrt.player

import android.content.Context
import org.json.JSONObject
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 曲を測った値。lufs = 積分ラウドネス、peakDb = トゥルーピーク(dBTP)、dr = ダイナミックレンジ(DR 値)。
 * 測れなかった項目(ほとんど無音・短すぎる曲)は null
 */
data class TrackStats(val lufs: Float?, val peakDb: Float?, val dr: Int?) {
    /** 数にならない値(NaN・無限大)を、測れなかったことにする(JSON に書けず、控えの保存ごと失敗するため) */
    fun clean(): TrackStats = copy(lufs = lufs?.takeIf { finite(it) }, peakDb = peakDb?.takeIf { finite(it) })

    private fun finite(v: Float) = abs(v) <= Float.MAX_VALUE
}

/**
 * DR(ダイナミックレンジ)を測る。TT Dynamic Range Meter と同じ考え方で、曲を 3 秒ずつに分け、
 * 音の大きい上位 20% の区切りの実効値と、2 番目に大きいピークとの差をチャンネルごとに求めて平均する
 */
class DrMeter(rate: Int, private val channels: Int) {
    private val blockLen = (rate * 3).coerceAtLeast(1)
    private var pos = 0
    private val sum = DoubleArray(channels)
    private val peak = FloatArray(channels)
    /** 区切りごとの実効値とピーク(チャンネルごと) */
    private val rms = Array(channels) { ArrayList<Double>() }
    private val peaks = Array(channels) { ArrayList<Float>() }

    fun feed(buf: FloatArray, frames: Int) {
        var p = 0
        for (f in 0 until frames) {
            for (c in 0 until channels) {
                val s = buf[p + c].let { if (abs(it) <= Float.MAX_VALUE) it else 0f }
                sum[c] += s.toDouble() * s
                val a = abs(s)
                if (a > peak[c]) peak[c] = a
            }
            p += channels
            if (++pos == blockLen) flush()
        }
    }

    private fun flush() {
        if (pos == 0) return
        for (c in 0 until channels) {
            // 正弦波の実効値とピークがそろうように 2 倍する(TT Dynamic Range Meter と同じ)
            rms[c].add(sqrt(2.0 * sum[c] / pos))
            peaks[c].add(peak[c])
            sum[c] = 0.0
            peak[c] = 0f
        }
        pos = 0
    }

    /** DR 値。区切りが 2 つに満たない(6 秒より短い)曲・無音の曲は null */
    fun result(): Int? {
        // (終わりの半端な区切りは、1 秒以上あれば数える。短すぎる無音だけの端数で値が変わらないように)
        if (pos * 3 >= blockLen) flush() else pos = 0
        var total = 0.0
        var n = 0
        for (c in 0 until channels) {
            val r = rms[c]
            if (r.size < 2) return null
            val top = r.sortedDescending().take(max(1, r.size / 5))
            val loud = sqrt(top.sumOf { it * it } / top.size)
            val second = peaks[c].sortedDescending()[1].toDouble()
            // 音の無いチャンネル(片側だけの録音など)は数えない
            if (loud <= 1e-6 || second <= 1e-6) continue
            total += 20.0 * log10(second / loud)
            n++
        }
        if (n == 0) return null
        return (total / n).roundToInt().coerceAtLeast(0)
    }
}

/**
 * トゥルーピーク(標本と標本の間も含めた、いちばん大きい音)を測る。ITU-R BS.1770 と同じく、
 * 4 倍(96 kHz 以上は 2 倍)に補間した値で見る。192 kHz 以上は標本の値のまま
 */
class TruePeakMeter(rate: Int, private val channels: Int) {
    private val over = when { rate >= 192000 -> 1; rate >= 96000 -> 2; else -> 4 }
    private val coef: Array<FloatArray> = Array(over) { ph ->
        // 窓を掛けた sinc(1 段 12 点)。ph = 0 は元の標本なので計算しない
        val h = DoubleArray(TAPS) { k ->
            val x = k - TAPS / 2 + 1 - ph.toDouble() / over
            val sinc = if (abs(x) < 1e-9) 1.0 else sin(PI * x) / (PI * x)
            val w = 0.5 + 0.5 * cos(PI * x / (TAPS / 2 + 0.5))
            sinc * w
        }
        val g = h.sum()
        FloatArray(TAPS) { (h[it] / g).toFloat() }
    }
    private val hist = Array(channels) { FloatArray(TAPS * 2) }
    private var at = 0
    var peak = 0f
        private set

    fun feed(buf: FloatArray, frames: Int) {
        var p = 0
        for (f in 0 until frames) {
            for (c in 0 until channels) {
                val s = buf[p + c].let { if (abs(it) <= Float.MAX_VALUE) it else 0f }
                val a = abs(s)
                if (a > peak) peak = a
                if (over == 1) continue
                val h = hist[c]
                h[at] = s
                h[at + TAPS] = s
                // 補間するのは真ん中の 2 点の間。どちらも小さければ、今の最大を超えないので計算しない
                if (max(abs(h[at + TAPS / 2]), abs(h[at + 1 + TAPS / 2])) * 2.5f < peak) continue
                for (ph in 1 until over) {
                    val k = coef[ph]
                    var y = 0f
                    for (i in 0 until TAPS) y += k[i] * h[at + 1 + i]
                    val b = abs(y)
                    if (b > peak) peak = b
                }
            }
            at = if (at + 1 == TAPS) 0 else at + 1
            p += channels
        }
    }

    private companion object { const val TAPS = 12 }
}

/** 1 曲分をまとめて測る(ラウドネス・トゥルーピーク・DR) */
class TrackStatsMeter(rate: Int, channels: Int) {
    private val loud = LoudnessMeter(rate, channels)
    private val tp = TruePeakMeter(rate, channels)
    private val dr = DrMeter(rate, channels)

    fun feed(buf: FloatArray, frames: Int) {
        loud.feed(buf, frames)
        tp.feed(buf, frames)
        dr.feed(buf, frames)
    }

    fun result(): TrackStats = TrackStats(
        LoudnessMeter.integrated(loud.blocks)?.toFloat(),
        if (tp.peak > 0f) (20.0 * log10(tp.peak.toDouble())).toFloat() else null,
        dr.result(),
    ).clean()
}

/** 測った値の控え(曲の URI ごと)。曲のファイルは書き換えない。ファイルが変わったら(modified が違えば)測り直す */
object TrackStatsStore {
    private class Entry(val modified: Long, val stats: TrackStats)

    private var file: File? = null
    /** 古いものから捨てる(曲のとても多いライブラリでも、控えが膨らみすぎないように) */
    private const val MAX = 20000
    private val map = LinkedHashMap<String, Entry>()
    private val writeLock = Any()
    private var loaded = false

    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val f = File(ctx.filesDir, "trackstats.json").also { file = it }
        runCatching {
            if (!f.exists()) return@runCatching
            val o = JSONObject(f.readText())
            o.keys().forEach { k ->
                val v = o.optJSONObject(k) ?: return@forEach
                fun num(n: String) = (v.opt(n) as? Number)?.toFloat()
                map[k] = Entry(v.optLong("m"), TrackStats(num("l"), num("p"), (v.opt("d") as? Number)?.toInt()).clean())
            }
        }
    }

    @Synchronized
    fun get(uri: String, modified: Long): TrackStats? = map[uri]?.takeIf { it.modified == modified }?.stats

    /** 覚えて、ファイルに書く(測るスレッドから呼ぶ。書いている間も、画面からの get は待たせない) */
    fun put(uri: String, modified: Long, s: TrackStats) = synchronized(writeLock) {
        val (f, all) = synchronized(this) {
            map.remove(uri)
            map[uri] = Entry(modified, s.clean())
            val it = map.keys.iterator()
            while (map.size > MAX && it.hasNext()) { it.next(); it.remove() }
            file to ArrayList(map.entries.map { e -> e.key to e.value })
        }
        if (f == null) return@synchronized
        runCatching {
            val o = JSONObject()
            for ((k, e) in all) o.put(
                k,
                JSONObject().apply {
                    put("m", e.modified)
                    e.stats.lufs?.let { put("l", it.toDouble()) }
                    e.stats.peakDb?.let { put("p", it.toDouble()) }
                    e.stats.dr?.let { put("d", it) }
                },
            )
            val tmp = File(f.path + ".tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(f)) { f.writeText(o.toString()); tmp.delete() }
        }
        Unit
    }
}
