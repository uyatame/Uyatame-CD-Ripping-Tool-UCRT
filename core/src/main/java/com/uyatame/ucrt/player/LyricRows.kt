package com.uyatame.ucrt.player

/** 歌詞の 1 まとまり: 歌う行と、同じ時刻に並べて書かれた訳・読みの行 */
class LyricRow(val timeMs: Long, val text: String, val subs: List<String>)

/**
 * 訳や読みの付いた歌詞(LRC で、同じ時刻の行を続けて書いたもの)を、歌う行ごとにまとめる。
 * 初めの行を歌う行、続く行を訳・読みとみなす。機械での翻訳はしない(歌詞に書かれているときだけ)
 */
object LyricRows {
    fun of(l: Lyrics): List<LyricRow> {
        if (!l.synced) return l.lines.map { LyricRow(it.timeMs, it.text, emptyList()) }
        val out = ArrayList<LyricRow>()
        var i = 0
        while (i < l.lines.size) {
            val t = l.lines[i].timeMs
            val texts = ArrayList<String>()
            while (i < l.lines.size && l.lines[i].timeMs == t) {
                val s = l.lines[i].text.trim()
                if (s.isNotEmpty() && s !in texts) texts.add(s)
                i++
            }
            out.add(LyricRow(t, texts.firstOrNull().orEmpty(), if (texts.size > 1) texts.subList(1, texts.size).toList() else emptyList()))
        }
        return out
    }

    /** その位置で歌っている行の番号(まだ始まっていなければ -1)。表示が遅れて見えないよう、少し早めに替える */
    fun indexAt(rows: List<LyricRow>, posMs: Long, leadMs: Long = 250): Int {
        var lo = 0
        var hi = rows.size - 1
        var r = -1
        while (lo <= hi) {
            val m = (lo + hi) ushr 1
            if (rows[m].timeMs <= posMs + leadMs) { r = m; lo = m + 1 } else hi = m - 1
        }
        return r
    }
}
