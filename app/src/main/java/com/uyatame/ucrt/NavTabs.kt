package com.uyatame.ucrt

/**
 * 下のメニュー(タブ)に出す画面の設定の書き方。Android の部品には頼らない(PC 上の単体テストで確かめられるように)。
 * 出す画面の名前を「,」でつなぐ(例: "library,disc,upsample,aging")。空 = 標準(まだ自分で選んでいない)。
 * 標準はライブラリとディスクに、使っている機能の画面を足したもの(AirPlay か Spotify を使っているときはストリーミング、
 * アップサンプル・エージングを使う機能にしていればそれも)。自分で選ぶまでは、機能を使う・使わないに合わせて変わる。
 * ライブラリはいつも出す(外せない)。設定はタブにせず、各画面の右上から開く。
 * ホーム(リスニングルーム)は、UCRT をホームアプリにしているときだけ、この設定とは別に先頭に出す
 * (前の版で選んだ設定の「home」は読み飛ばす)
 */
object NavTabs {
    /** ホームアプリのときのリスニングルーム(この設定では選ばない) */
    const val HOME = "home"
    const val LIBRARY = "library"
    const val DISC = "disc"
    const val STREAMING = "streaming"
    const val UPSAMPLE = "upsample"
    const val AGING = "aging"

    /** 選べる画面(この並びで出す) */
    val ALL = listOf(LIBRARY, DISC, STREAMING, UPSAMPLE, AGING)

    /** いつも出す画面 */
    val FIXED = setOf(LIBRARY)

    /** 下のメニューに出せる数の上限(ホームアプリのときのホームと「アプリ」は別) */
    const val MAX = 5

    /** 標準で出す画面 */
    val DEFAULT = listOf(LIBRARY, DISC)

    /**
     * 標準で出す画面。streamingOn = AirPlay か Spotify を使っている、upsampleOn・agingOn = その機能を使う機能にしている
     * (前の版から使っている人にも、使っている機能のタブが出るように)
     */
    fun defaults(streamingOn: Boolean, upsampleOn: Boolean = false, agingOn: Boolean = false): List<String> =
        DEFAULT + listOfNotNull(STREAMING.takeIf { streamingOn }, UPSAMPLE.takeIf { upsampleOn }, AGING.takeIf { agingOn })

    /** まだ自分で選んでいない(標準のまま) */
    fun isDefault(s: String): Boolean = s.isBlank()

    fun parse(s: String, streamingOn: Boolean = false, upsampleOn: Boolean = false, agingOn: Boolean = false): Set<String> {
        val chosen = if (isDefault(s)) defaults(streamingOn, upsampleOn, agingOn) else s.split(',').map { it.trim() }.filter { it in ALL }
        // ライブラリはいつも出す。並びは ALL の順
        val all = (FIXED + chosen).toSet()
        return ALL.filter { it in all }.take(MAX).toSet()
    }

    fun encode(shown: Set<String>): String = ALL.filter { it in shown || it in FIXED }.joinToString(",")

    /** これ以上足せないか */
    fun isFull(s: String, streamingOn: Boolean = false): Boolean = parse(s, streamingOn).size >= MAX

    /** 1 つの画面を出す・出さないにした設定(標準のままなら、今見えている標準から始める)。ライブラリは外せない */
    fun toggle(s: String, id: String, show: Boolean, streamingOn: Boolean = false, upsampleOn: Boolean = false, agingOn: Boolean = false): String {
        val cur = parse(s, streamingOn, upsampleOn, agingOn)
        if (id in FIXED || id !in ALL) return encode(cur)
        if (show && id !in cur && cur.size >= MAX) return encode(cur)
        return encode(if (show) cur + id else cur - id)
    }
}
