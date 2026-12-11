package com.uyatame.ucrt

/**
 * 使う機能(使わない機能は、タブ・設定の行・画面の中のボタンなどから隠す)。機能そのものは消さない。
 * 設定には、使わない機能の名前を「,」でつないで保存する(空 = すべて使う)。CD の取り込みと再生はいつも使う。
 * Android の部品には頼らない(PC 上の単体テストで確かめられるように)
 */
object Features {
    const val STREAMING = "streaming"
    const val NAS = "nas"
    const val UPSAMPLE = "upsample"
    const val AGING = "aging"
    const val BURN = "burn"
    const val CAST = "cast"
    const val LOCK_SCREEN = "lockscreen"
    const val HOME = "home"
    const val TAG_EDIT = "tagedit"

    /** 選べる機能(この並びで出す) */
    val ALL = listOf(STREAMING, NAS, UPSAMPLE, AGING, BURN, CAST, LOCK_SCREEN, HOME, TAG_EDIT)

    /** 使わない機能の集まり(知らない名前は読み飛ばす) */
    fun parseOff(s: String): Set<String> = s.split(',').map { it.trim() }.filter { it in ALL }.toSet()

    fun encodeOff(off: Set<String>): String = ALL.filter { it in off }.joinToString(",")

    fun on(off: Set<String>, id: String): Boolean = id !in off

    /** 1 つの機能を使う・使わないにした設定 */
    fun toggle(s: String, id: String, use: Boolean): String {
        val cur = parseOff(s)
        return encodeOff(if (use) cur - id else cur + id)
    }

    /** 下のメニューの画面のうち、その機能のもの(機能を使わないなら、下のメニューにも出さない) */
    fun ofNavTab(tab: String): String? = when (tab) {
        NavTabs.STREAMING -> STREAMING
        NavTabs.UPSAMPLE -> UPSAMPLE
        NavTabs.AGING -> AGING
        else -> null
    }

    /** ヘルプの言葉のうち、その機能のもの(機能を使わないなら、ヘルプにも出さない) */
    fun ofHelpTerm(id: String): String? = when (id) {
        "nas" -> NAS
        "cast" -> CAST
        "aging" -> AGING
        "dsre", "dsre_engine", "hybrid" -> UPSAMPLE
        else -> null
    }

    /** 「おすすめ」(取り込みと再生だけ)にするときに使わない機能 */
    val SIMPLE_OFF: Set<String> = ALL.toSet()
}
