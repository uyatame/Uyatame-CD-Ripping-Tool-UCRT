package com.uyatame.ucrt.library

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * 曲の特徴(おすすめのプレイリストで、似た曲を選ぶため)。AI のモデルは使わず、音から直接求める。
 * @param bpm テンポ(1 分あたりの拍の数。はっきりしない曲は 0)
 * @param brightness 音の明るさ(高い音の多さ。音の平均的な高さを Hz で表したもの)
 * @param loudness 音の大きさ(全体の RMS。dBFS)
 */
class Features(val bpm: Float, val brightness: Float, val loudness: Float)

/**
 * 曲の音から特徴を求める。音は左右交互の float(-1〜1)で、少しずつ渡す。
 * Android の部品に頼らない(PC 上の単体テストで確かめられるように。Android 4.0 でも動く)
 */
class FeatureMeter(private val rate: Int, private val channels: Int) {
    /** 拍を探すための、音の立ち上がりの強さを 10 ms ごとに求める */
    private val hop = maxOf(1, rate / 100)
    private var hopPos = 0
    private var hopEnergy = 0.0
    private var prevLogE = Double.NaN
    private val onset = FloatArray(MAX_HOPS)
    private var onsetCount = 0
    private var prev = 0.0
    private var sumSq = 0.0
    private var diffSq = 0.0
    private var frames = 0L

    fun feed(buf: FloatArray, n: Int) {
        val ch = channels.coerceAtLeast(1)
        for (i in 0 until n) {
            var m = 0.0
            for (c in 0 until ch) m += buf[i * ch + c]
            m /= ch
            val d = m - prev
            prev = m
            sumSq += m * m
            diffSq += d * d
            frames++
            // 高い音ほど強く効く差分のエネルギーで、音の立ち上がりを見る(打楽器・アタックを拾う)
            hopEnergy += d * d
            if (++hopPos >= hop) {
                val le = Math.log(hopEnergy / hop + 1e-10)
                if (onsetCount < MAX_HOPS) {
                    onset[onsetCount++] = if (prevLogE.isNaN()) 0f else maxOf(0.0, le - prevLogE).toFloat()
                }
                prevLogE = le
                hopPos = 0
                hopEnergy = 0.0
            }
        }
    }

    /** 16 bit の整数(左右交互・リトルエンディアンのバイト列)から渡す(取り込みのとき) */
    fun feedPcm16(b: ByteArray, off: Int, len: Int) {
        val ch = channels.coerceAtLeast(1)
        val n = len / (2 * ch)
        if (n <= 0) return
        if (tmp.size < n * ch) tmp = FloatArray(n * ch)
        for (i in 0 until n * ch) {
            val o = off + i * 2
            tmp[i] = ((b[o].toInt() and 0xFF) or (b[o + 1].toInt() shl 8)).toShort() / 32768f
        }
        feed(tmp, n)
    }
    private var tmp = FloatArray(0)

    /** 求めた特徴(音がほとんど無いときは null) */
    fun result(): Features? {
        if (frames < rate * 5L || sumSq <= 0.0) return null
        val rms = Math.sqrt(sumSq / frames)
        if (!rms.isFinite() || rms < 1e-4) return null
        val loud = (20 * Math.log10(rms)).toFloat()
        // 差分と元の音のエネルギーの比から、音の平均的な高さを求める(正弦波なら、その周波数になる)
        val r = Math.sqrt(diffSq / sumSq) / 2
        val bright = (rate / Math.PI * Math.asin(minOf(1.0, r))).toFloat()
        val bpm = tempo()
        if (!bpm.isFinite() || !bright.isFinite() || !loud.isFinite()) return null
        return Features(bpm, bright, loud)
    }

    /** 立ち上がりの強さの自己相関から、テンポを求める(60〜200 BPM。はっきりしなければ 0) */
    internal fun tempo(): Float {
        val n = onsetCount
        if (n < 400) return 0f
        var mean = 0.0
        for (i in 0 until n) mean += onset[i]
        mean /= n
        val x = DoubleArray(n) { onset[it] - mean }
        var e0 = 0.0
        for (v in x) e0 += v * v
        if (e0 <= 0.0) return 0f
        val hopsPerSec = rate.toDouble() / hop
        val minLag = (hopsPerSec * 60 / 200).toInt().coerceAtLeast(1)
        val maxLag = ((hopsPerSec * 60 / 60).toInt() + 1).coerceAtLeast(minLag)
        val ac = DoubleArray(maxLag * 2 + 2)
        for (lag in minLag until ac.size) {
            if (lag >= n) break
            var s = 0.0
            for (i in 0 until n - lag) s += x[i] * x[i + lag]
            ac[lag] = s / e0
        }
        var best = -1
        var bestScore = 0.0
        for (lag in minLag..maxLag) {
            if (lag >= n) break
            // その拍の 2 倍の間隔でも揃っているほど確か(拍子の周期)。120 BPM 前後を少し優先する(倍・半分の取り違えを減らす)
            val comb = ac[lag] + 0.5 * ac.getOrElse(lag * 2) { 0.0 }
            val bpm = hopsPerSec * 60 / lag
            val l = Math.log(bpm / 120.0) / Math.log(2.0)
            val prior = Math.exp(-0.5 * (l / 0.9) * (l / 0.9))
            val score = comb * prior
            if (score > bestScore) { bestScore = score; best = lag }
        }
        if (best < 0 || ac[best] < 0.05) return 0f
        // 前後の値で山の頂点を細かく求める
        val a = ac.getOrElse(best - 1) { ac[best] }
        val b = ac[best]
        val c = ac.getOrElse(best + 1) { ac[best] }
        val den = a - 2 * b + c
        val shift = if (den != 0.0) (0.5 * (a - c) / den).coerceIn(-0.5, 0.5) else 0.0
        return (hopsPerSec * 60 / (best + shift)).toFloat()
    }

    companion object {
        /** 拍を探すのに使う長さ(10 ms ごと。5 分まで) */
        private const val MAX_HOPS = 30000
    }
}

/** 求めた特徴をアプリの中に保存する(曲の URI → 特徴)。ReplayGain の値と同じく、曲のファイルは書き換えない */
object FeatureStore {
    private var file: File? = null
    private val map = HashMap<String, Features>()
    @Volatile private var loaded = false

    /** 解析済みの曲の数 */
    @Volatile var count = 0
        private set

    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val f = File(ctx.filesDir, "features.json").also { file = it }
        runCatching {
            if (!f.exists()) return@runCatching
            val o = JSONObject(f.readText())
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = o.optJSONObject(k) ?: continue
                val bpm = v.optDouble("b", 0.0).toFloat()
                val bright = v.optDouble("h", 0.0).toFloat()
                val loud = v.optDouble("l", 0.0).toFloat()
                if (!bpm.isFinite() || !bright.isFinite() || !loud.isFinite()) continue
                map[k] = Features(bpm, bright, loud)
            }
        }
        count = map.size
    }

    @Synchronized
    fun get(uri: String): Features? = map[uri]

    @Synchronized
    fun has(uri: String): Boolean = map.containsKey(uri)

    @Synchronized
    fun put(uri: String, f: Features) {
        if (!f.bpm.isFinite() || !f.brightness.isFinite() || !f.loudness.isFinite()) return
        map[uri] = f
        count = map.size
        dirty = true
        // 解析のたびに書くと多いので、少したまったら書く(終わりには flush)
        if (++pending >= 20) flush()
    }
    private var pending = 0
    private var dirty = false

    /** たまっている値をファイルに書く */
    @Synchronized
    fun flush() {
        pending = 0
        if (!dirty) return
        dirty = false
        val f = file ?: return
        runCatching {
            val o = JSONObject()
            for ((k, v) in map) {
                if (!v.bpm.isFinite() || !v.brightness.isFinite() || !v.loudness.isFinite()) continue
                o.put(k, JSONObject().apply { put("b", v.bpm.toDouble()); put("h", v.brightness.toDouble()); put("l", v.loudness.toDouble()) })
            }
            val tmp = File(f.path + ".tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) throw java.io.IOException("rename") }
        }.onFailure { dirty = true } // 書けなかったら、次の機会にもう一度書く
    }

    @Synchronized
    fun clear() {
        map.clear()
        count = 0
        dirty = true
        flush()
    }

    /** 今の中身を写す(おすすめを選ぶあいだ、ほかのスレッドが書き足しても困らないように) */
    @Synchronized
    fun snapshot(): Map<String, Features> = HashMap(map)
}

/**
 * 似た曲を選ぶ。曲の特徴(テンポ・明るさ・大きさ)と、曲の情報(ジャンル・年・アーティスト)を合わせた「近さ」で並べる。
 * 特徴をまだ求めていない曲は、曲の情報だけで比べる
 */
object Recommend {
    /** 2 曲の離れ具合(0 に近いほど似ている) */
    fun distance(a: LibTrack, fa: Features?, b: LibTrack, fb: Features?): Double {
        var d = 0.0
        if (fa != null && fb != null) {
            // テンポ: 倍・半分は近いものとして扱う(数え方の違いのため)
            if (fa.bpm > 0 && fb.bpm > 0) {
                val l = Math.abs(Math.log(fa.bpm.toDouble() / fb.bpm) / Math.log(2.0))
                val t = minOf(l, Math.abs(l - 1) + 0.25)
                d += sq(t / 0.25) * 1.0
            } else if (fa.bpm > 0 || fb.bpm > 0) {
                d += 1.0
            }
            if (fa.brightness > 0 && fb.brightness > 0) {
                d += sq(Math.log(fa.brightness.toDouble() / fb.brightness) / Math.log(2.0) / 0.5) * 1.0
            }
            d += sq((fa.loudness - fb.loudness) / 6.0) * 0.5
        } else {
            // 特徴が分からないときは、ほどほどに離れているものとする
            d += 2.0
        }
        // ジャンル
        if (a.genre.isNotBlank() && b.genre.isNotBlank()) {
            d += if (a.genre.equals(b.genre, ignoreCase = true)) -0.8 else 0.6
        }
        // 年
        val ya = SmartRule.yearOf(a.year)
        val yb = SmartRule.yearOf(b.year)
        if (ya > 0 && yb > 0) d += minOf(Math.abs(ya - yb) / 10.0, 1.5) * 0.6
        // 同じアーティストは少し近い
        val aa = a.albumArtist.ifBlank { a.artist }
        val ab = b.albumArtist.ifBlank { b.artist }
        if (aa.isNotBlank() && aa.equals(ab, ignoreCase = true)) d -= 0.3
        return maxOf(d, 0.0)
    }

    private fun sq(v: Double) = v * v

    /**
     * もとの曲 seeds に似た順に並べる(もとの曲は先頭に置く)。
     * 同じアルバムからは maxPerAlbum 曲まで、同じアーティストからは maxPerArtist 曲まで(偏らないように)。
     * plays: よく聞く曲を少しだけ前にする
     */
    fun similar(
        seeds: List<LibTrack>,
        candidates: List<LibTrack>,
        features: Map<String, Features>,
        plays: Map<String, Int> = emptyMap(),
        limit: Int = 50,
        maxPerAlbum: Int = 3,
        maxPerArtist: Int = 5,
    ): List<LibTrack> {
        if (seeds.isEmpty()) return emptyList()
        val seedUris = seeds.map { it.uri }.toHashSet()
        val scored = ArrayList<Pair<LibTrack, Double>>()
        for (c in candidates) {
            if (c.uri in seedUris) continue
            val fc = features[c.uri]
            var best = Double.MAX_VALUE
            for (s in seeds) best = minOf(best, distance(s, features[s.uri], c, fc))
            val p = plays[c.uri] ?: 0
            scored.add(c to best - 0.05 * Math.log1p(p.toDouble()))
        }
        scored.sortBy { it.second }
        val out = ArrayList<LibTrack>(seeds)
        val perAlbum = HashMap<String, Int>()
        val perArtist = HashMap<String, Int>()
        for (s in seeds) {
            perAlbum[s.album] = (perAlbum[s.album] ?: 0) + 1
            val ar = s.albumArtist.ifBlank { s.artist }
            perArtist[ar] = (perArtist[ar] ?: 0) + 1
        }
        for ((t, _) in scored) {
            if (limit > 0 && out.size >= limit) break
            val al = t.album
            val ar = t.albumArtist.ifBlank { t.artist }
            if ((perAlbum[al] ?: 0) >= maxPerAlbum || (perArtist[ar] ?: 0) >= maxPerArtist) continue
            perAlbum[al] = (perAlbum[al] ?: 0) + 1
            perArtist[ar] = (perArtist[ar] ?: 0) + 1
            out.add(t)
        }
        return out
    }
}
