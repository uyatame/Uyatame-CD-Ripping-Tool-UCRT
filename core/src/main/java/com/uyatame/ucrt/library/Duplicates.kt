package com.uyatame.ucrt.library

/**
 * 同じ曲が別のファイルとして何度も入っていないかを探す(例: 同じアルバムを FLAC と MP3 で、別のフォルダにも取り込んだ)。
 * 曲名とアーティスト(大文字・小文字、空白、記号の違いは見ない)が同じで、長さの差が 2 秒以内のものを 1 組にする。
 * Android 4.0 でも動くように、標準の部品だけを使う
 */
object Duplicates {
    private const val TOLERANCE_MS = 2000L

    /** 比べるための形(小文字にして、文字と数字だけを残す) */
    fun norm(s: String): String {
        val b = StringBuilder(s.length)
        for (ch in s.lowercase()) if (Character.isLetterOrDigit(ch)) b.append(ch)
        return b.toString()
    }

    /** 重なっている曲の組(2 曲以上)。組の中は音質のよい順、組は曲名の順 */
    fun find(tracks: List<LibTrack>): List<List<LibTrack>> {
        val byKey = HashMap<String, ArrayList<LibTrack>>()
        val seen = HashSet<String>()
        for (t in tracks) {
            if (t.hidden || !seen.add(t.uri)) continue
            val title = norm(t.title)
            if (title.isEmpty()) continue
            val key = title + "\u0000" + norm(t.artist.ifEmpty { t.albumArtist })
            byKey.getOrPut(key) { ArrayList() }.add(t)
        }
        val out = ArrayList<List<LibTrack>>()
        for (list in byKey.values) {
            if (list.size < 2) continue
            // 長さで並べ、前の曲との差が 2 秒以内なら同じ組に(長さが分からない曲は、ほかの曲と組にしない)
            val sorted = list.filter { it.durationMs > 0 }.sortedBy { it.durationMs }
            var group = ArrayList<LibTrack>()
            for (t in sorted) {
                if (group.isNotEmpty() && t.durationMs - group.last().durationMs > TOLERANCE_MS) {
                    if (group.size >= 2) out.add(ranked(group))
                    group = ArrayList()
                }
                group.add(t)
            }
            if (group.size >= 2) out.add(ranked(group))
        }
        return out.sortedBy { it.first().title.lowercase() }
    }

    /** 音質のよい順(ビット数 → 周波数。DSD は先頭) */
    private fun ranked(g: List<LibTrack>): List<LibTrack> =
        g.sortedWith(compareByDescending<LibTrack> { it.bits == 1 }.thenByDescending { it.bits }.thenByDescending { it.rate })
}
