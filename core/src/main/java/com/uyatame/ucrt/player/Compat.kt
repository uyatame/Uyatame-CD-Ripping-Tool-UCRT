package com.uyatame.ucrt.player

/** 符号なしの a < b(Integer.compareUnsigned は Android 8 からなので使わない) */
internal fun ultCompat(a: Int, b: Int): Boolean = (a xor Int.MIN_VALUE) < (b xor Int.MIN_VALUE)

/** 多チャンネルの並び(WAV・Android の決まった順)で、ステレオにまとめるときに左右のどちらへ足すか */
object ChannelLayout {
    /** 1 = 左、2 = 右、3 = 両方、0 = 使わない(LFE) */
    fun side(c: Int, ch: Int): Int = when {
        c == 0 -> 1
        c == 1 -> 2
        // 4ch は 左前・右前・左後・右後(中央も LFE も無い)
        ch == 4 -> if (c == 2) 1 else 2
        c == 2 -> 3
        // 5ch は 左前・右前・中央・左後・右後(LFE が無い)
        ch == 5 -> if (c == 3) 1 else 2
        c == 3 -> 0
        // 7ch(6.1)は 5 番目が後ろの中央、そのあとが左横・右横
        ch == 7 -> if (c == 4) 3 else if (c == 5) 1 else 2
        else -> if (c % 2 == 0) 1 else 2
    }
}
