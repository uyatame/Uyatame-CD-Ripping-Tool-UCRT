package com.uyatame.ucrt

/**
 * 再生画面に出すもの(出さないものの名前を「,」でつないで保存する。空 = すべて出す)。
 * 操作(再生ボタン・再生位置・再生リストなど)は隠さない。Android の部品には頼らない
 */
object PlayerShow {
    /** 形式・周波数・ビット数と Hi-Res の印 */
    const val FORMAT = "format"
    /** 出力先・ビットパーフェクト・イコライザーのチップ */
    const val CHIPS = "chips"
    /** DAR の詳しい表示(変換の方法・送っている周波数)。注意(赤字)は隠さない */
    const val DAR = "dar"
    /** 曲番号(何曲目か) */
    const val COUNT = "count"

    val ALL = listOf(FORMAT, CHIPS, DAR, COUNT)

    /** 「すっきり」: 形式だけ残して、ほかの表示を隠す */
    val SIMPLE_HIDDEN = setOf(CHIPS, DAR, COUNT)

    fun parseHidden(s: String): Set<String> = s.split(',').map { it.trim() }.filter { it in ALL }.toSet()

    fun encode(hidden: Set<String>): String = ALL.filter { it in hidden }.joinToString(",")

    fun toggle(s: String, id: String, show: Boolean): String {
        val cur = parseHidden(s)
        return encode(if (show) cur - id else cur + id)
    }
}
