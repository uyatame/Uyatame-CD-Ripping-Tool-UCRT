package com.uyatame.ucrt.library

import org.json.JSONArray
import org.json.JSONObject

/**
 * スマートプレイリストの条件。ライブラリが変わったり、プレイリストを開いたりするたびに、条件に合う曲で中身を作り直す。
 * 文字列(JSON)にしてプレイリストと一緒に保存する。Android 4.0 でも動くように、標準の部品だけを使う
 */
data class SmartRule(
    /** 音質: 0 = 問わない、1 = ハイレゾ(48 kHz を超える・17 bit 以上・DSD)、2 = CD 相当まで、3 = DSD だけ */
    val quality: Int = 0,
    /** 再生回数: 0 = 問わない、1 = 一度も聞いていない、2 = 1 回以上、3 = 5 回以上 */
    val plays: Int = 0,
    /** この日数のあいだ聞いていない曲だけ(0 = 問わない) */
    val notPlayedDays: Int = 0,
    /** この日数のあいだに加わった(ファイルが新しい)曲だけ(0 = 問わない) */
    val addedDays: Int = 0,
    /** ジャンル(空なら問わない。"" は不明のジャンル) */
    val genres: Set<String> = emptySet(),
    /** 年の範囲(0 = 決めない) */
    val yearFrom: Int = 0,
    val yearTo: Int = 0,
    /** 並べ方: 0 = ライブラリの順、1 = ランダム、2 = よく聞く順、3 = 新しく加わった順、4 = 似ている順(おすすめ) */
    val order: Int = 0,
    /** 最大の曲数(0 = 決めない) */
    val limit: Int = 0,
    /** テンポ: 0 = 問わない、1 = ゆったり(95 BPM 未満)、2 = ふつう、3 = 速い(125 BPM 以上)。解析した曲だけが対象 */
    val tempo: Int = 0,
    /** 音の明るさ: 0 = 問わない、1 = 落ち着いた(ライブラリの中で暗め)、2 = 明るい(明るめ)。解析した曲だけが対象 */
    val tone: Int = 0,
    /** 似ている順のもとにする曲(URI。空なら、よく聞く曲をもとにする) */
    val seed: String = "",
) {
    fun toJson(): String = JSONObject().apply {
        put("q", quality); put("p", plays); put("np", notPlayedDays); put("ad", addedDays)
        put("g", JSONArray().apply { genres.forEach { put(it) } })
        put("yf", yearFrom); put("yt", yearTo); put("o", order); put("l", limit)
        if (tempo != 0) put("tp", tempo)
        if (tone != 0) put("tn", tone)
        if (seed.isNotEmpty()) put("sd", seed)
    }.toString()

    /**
     * 条件に合う曲を選ぶ。counts: 曲 → 再生回数、lastPlayed: 曲 → 最後に聞いた時刻(履歴に無ければ聞いていない扱い)
     * seed: ランダムの並べ方に使う(同じ値なら同じ並び)
     */
    fun select(
        tracks: List<LibTrack>, counts: Map<String, Int>, lastPlayed: Map<String, Long>,
        now: Long, seed: Long = now,
        /** 曲の特徴(テンポ・明るさ・似ている順に使う。解析していない曲は無い) */
        features: Map<String, Features> = emptyMap(),
    ): List<LibTrack> {
        // 明るさの境目は、ライブラリの中の位置で決める(曲の傾向は人によって違うため): 下から 40 % と 60 %
        val (darkBelow, brightAbove) = if (tone != 0) toneBounds(tracks, features) else 0f to 0f
        val day = 24L * 60 * 60 * 1000
        val out = ArrayList<LibTrack>()
        val seen = HashSet<String>()
        for (t in tracks) {
            if (t.hidden || !seen.add(t.uri)) continue
            if (!qualityOk(t)) continue
            val n = counts[t.uri] ?: 0
            when (plays) {
                1 -> if (n > 0) continue
                2 -> if (n < 1) continue
                3 -> if (n < 5) continue
            }
            if (notPlayedDays > 0) {
                val last = lastPlayed[t.uri]
                if (last != null && now - last < notPlayedDays * day) continue
            }
            if (addedDays > 0 && (t.modified <= 0 || now - t.modified > addedDays * day)) continue
            if (genres.isNotEmpty() && t.genre !in genres) continue
            if (yearFrom > 0 || yearTo > 0) {
                val y = yearOf(t.year)
                if (y == 0) continue
                if (yearFrom > 0 && y < yearFrom) continue
                if (yearTo > 0 && y > yearTo) continue
            }
            if (tempo != 0) {
                val b = features[t.uri]?.bpm ?: 0f
                if (b <= 0f) continue
                when (tempo) {
                    1 -> if (b >= 95f) continue
                    2 -> if (b < 95f || b >= 125f) continue
                    3 -> if (b < 125f) continue
                }
            }
            if (tone != 0) {
                val h = features[t.uri]?.brightness ?: 0f
                if (h <= 0f) continue
                if (tone == 1 && h > darkBelow) continue
                if (tone == 2 && h < brightAbove) continue
            }
            out.add(t)
        }
        val sorted: List<LibTrack> = when (order) {
            1 -> out.shuffled(java.util.Random(seed))
            2 -> out.sortedByDescending { counts[it.uri] ?: 0 }
            3 -> out.sortedByDescending { it.modified }
            4 -> {
                // もとの曲: 決めた曲(ライブラリにあれば)。無ければ、よく聞く曲 5 曲(聞いた曲が無ければ、新しく加わった曲)
                val chosen = if (this.seed.isNotEmpty()) tracks.firstOrNull { it.uri == this.seed } else null
                val seeds = when {
                    chosen != null -> listOf(chosen)
                    else -> {
                        val played = out.filter { (counts[it.uri] ?: 0) > 0 }.sortedByDescending { counts[it.uri] ?: 0 }
                        (if (played.isNotEmpty()) played else out.sortedByDescending { it.modified }).take(5)
                    }
                }
                val rest = if (chosen != null) out.filter { it.uri != chosen.uri } else out
                Recommend.similar(seeds, rest, features, counts, if (limit > 0) limit else 50)
            }
            else -> out
        }
        return if (limit > 0 && sorted.size > limit) sorted.subList(0, limit) else sorted
    }

    /** 明るさの境目(下から 40 % と 60 % の値) */
    private fun toneBounds(tracks: List<LibTrack>, features: Map<String, Features>): Pair<Float, Float> {
        val v = tracks.mapNotNull { features[it.uri]?.brightness?.takeIf { b -> b > 0f } }.sorted()
        if (v.isEmpty()) return 0f to Float.MAX_VALUE
        return v[(v.size * 0.4).toInt().coerceIn(0, v.lastIndex)] to v[(v.size * 0.6).toInt().coerceIn(0, v.lastIndex)]
    }

    private fun qualityOk(t: LibTrack): Boolean = when (quality) {
        1 -> t.bits == 1 || t.rate > 48000 || t.bits > 16
        2 -> t.bits != 1 && t.rate in 1..48000 && t.bits in 0..16
        3 -> t.bits == 1
        else -> true
    }

    companion object {
        fun fromJson(s: String?): SmartRule? {
            if (s.isNullOrBlank()) return null
            return runCatching {
                val o = JSONObject(s)
                val g = HashSet<String>()
                o.optJSONArray("g")?.let { a -> for (i in 0 until a.length()) g.add(a.optString(i)) }
                SmartRule(
                    o.optInt("q"), o.optInt("p"), o.optInt("np"), o.optInt("ad"), g,
                    o.optInt("yf"), o.optInt("yt"), o.optInt("o"), o.optInt("l"),
                    o.optInt("tp"), o.optInt("tn"), o.optString("sd", ""),
                )
            }.getOrNull()
        }

        /** "1998"・"1998-04-01" などの年の文字列から年を取り出す(分からなければ 0) */
        fun yearOf(s: String): Int {
            val m = Regex("(\\d{4})").find(s) ?: return 0
            return m.groupValues[1].toInt()
        }
    }
}
