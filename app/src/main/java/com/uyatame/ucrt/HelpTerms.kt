package com.uyatame.ucrt

/**
 * ヘルプ(用語の説明)に載せる言葉の並びと、探すときの当てはめ方。言葉と説明の文は文言のリソース(help_<id>_t / help_<id>_b)。
 * Android の部品には頼らない(PC 上の単体テストで確かめられるように)
 */
object HelpTerms {
    enum class Group { SOUND, CD, UPSAMPLE, OTHER }

    class Term(val id: String, val group: Group)

    val all: List<Term> = listOf(
        // ---- 音・再生 ----
        Term("hires", Group.SOUND),
        Term("rate_bits", Group.SOUND),
        Term("pcm", Group.SOUND),
        Term("usb_direct", Group.SOUND),
        Term("bitperfect", Group.SOUND),
        Term("source_direct", Group.SOUND),
        Term("dar", Group.SOUND),
        Term("upsampling", Group.SOUND),
        Term("dsd", Group.SOUND),
        Term("native_dsd", Group.SOUND),
        Term("dop", Group.SOUND),
        Term("dither", Group.SOUND),
        Term("replaygain", Group.SOUND),
        Term("gapless", Group.SOUND),
        Term("eq", Group.SOUND),
        Term("spectrum", Group.SOUND),
        Term("vu", Group.SOUND),
        Term("aging", Group.SOUND),
        // ---- CD ----
        Term("ripping", Group.CD),
        Term("formats", Group.CD),
        Term("c2", Group.CD),
        Term("offset", Group.CD),
        Term("accuraterip", Group.CD),
        Term("isrc", Group.CD),
        Term("secure_rip", Group.CD),
        Term("retries", Group.CD),
        Term("cue", Group.CD),
        Term("musicbrainz", Group.CD),
        // ---- アップサンプル ----
        Term("dsre", Group.UPSAMPLE),
        Term("resampler", Group.UPSAMPLE),
        Term("dsre_engine", Group.UPSAMPLE),
        Term("hybrid", Group.UPSAMPLE),
        // ---- そのほか ----
        Term("lrc", Group.OTHER),
        Term("tags", Group.OTHER),
        Term("nas", Group.OTHER),
        Term("cast", Group.OTHER),
        Term("airplay", Group.OTHER),
        Term("ambient", Group.OTHER),
    )

    fun find(id: String): Term? = all.firstOrNull { it.id == id }

    /**
     * 探す言葉に当てはまるか。空白で区切った語がすべて、言葉か説明のどこかに入っていれば当てはまる
     * (大文字・小文字、全角・半角の英数字は区別しない)
     */
    fun matches(query: String, title: String, body: String): Boolean {
        val words = normalize(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        val text = normalize("$title $body")
        return words.all { it in text }
    }

    private fun normalize(s: String): String {
        val b = StringBuilder(s.length)
        for (ch in s) {
            val c = when (ch) {
                in '！'..'～' -> ch - 0xFEE0 // 全角の英数字・記号を半角に
                '　' -> ' '
                else -> ch
            }
            b.append(c.lowercaseChar())
        }
        return b.toString().trim()
    }
}
