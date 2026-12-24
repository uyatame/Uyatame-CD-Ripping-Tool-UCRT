package com.uyatame.ucrt.player.usb

/**
 * PCM と DSD(ネイティブ DSD・DoP)を切り替えるときの待ち時間と、DoP の無音の作り方。
 * Android の部品を使わない計算だけをまとめる(単体テストで確かめられるように)
 */
internal object DacSwitch {
    /** 切り替えの待ち時間の標準(ミリ秒) */
    const val DEFAULT_SETTLE_MS = 1200L
    /** 設定できる待ち時間の上限(ミリ秒) */
    const val MAX_SETTLE_MS = 5000L

    /** DoP の目印(1 フレームごとに交互に入れる) */
    const val DOP_MARK_A = 0x05
    const val DOP_MARK_B = 0xFA

    /**
     * 切り替えのときに無音を送る長さ(ミリ秒。0 = 待たない)。
     * prevDsd: 前の転送が DSD の仲間(ネイティブ DSD・DoP)だったか(null = DAC を開いたばかりで分からない)。
     * 開いたばかりのときは、それまで Android が PCM で使っていたはずなので、DSD の仲間を送るときだけ待つ
     */
    fun settleMs(prevDsd: Boolean?, nextDsd: Boolean, settle: Long): Long = when {
        prevDsd == null -> if (nextDsd) settle else 0L
        prevDsd != nextDsd -> settle
        else -> 0L
    }

    /** ログ用の名前 */
    fun familyName(dsd: Boolean?, dop: Boolean = false): String = when (dsd) {
        null -> "unknown"
        false -> "PCM"
        true -> if (dop) "DSD (DoP)" else "DSD"
    }

    /** DAC ごとの待ち時間の設定("vid:pid=ミリ秒" を「,」でつないだもの)を読む。壊れたところは飛ばす */
    fun parse(s: String?): Map<String, Long> {
        if (s.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, Long>()
        for (part in s.split(',')) {
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            val key = part.substring(0, eq).trim().lowercase()
            val ms = part.substring(eq + 1).trim().toLongOrNull() ?: continue
            if (!key.matches(Regex("[0-9a-f]{4}:[0-9a-f]{4}"))) continue
            out[key] = ms.coerceIn(0L, MAX_SETTLE_MS)
        }
        return out
    }

    /** DAC ごとの待ち時間の設定を文字列にする */
    fun format(m: Map<String, Long>): String =
        m.entries.joinToString(",") { "${it.key}=${it.value.coerceIn(0L, MAX_SETTLE_MS)}" }

    /** 次に送る目印(前に送った目印の反対) */
    fun nextMark(last: Int): Int = if (last == DOP_MARK_A) DOP_MARK_B else DOP_MARK_A

    fun isMark(b: Int): Boolean = b == DOP_MARK_A || b == DOP_MARK_B

    /**
     * DoP の無音(DSD の無音パターン 0x69 に、交互の目印を付けたもの)を frames フレーム書く。
     * 1 サンプルは slot バイト(リトルエンディアン。上位 3 バイトが DoP の 24bit で、いちばん上が目印)。
     * 目印は last の次から交互に続け、最後に書いた目印を返す(続きの無音や音と、目印の並びがとぎれないように)
     */
    fun writeDopSilence(dst: ByteArray, off: Int, frames: Int, channels: Int, slot: Int, last: Int): Int {
        var m = last
        var o = off
        for (f in 0 until frames) {
            m = nextMark(m)
            for (c in 0 until channels) {
                for (k in 0 until slot - 3) dst[o++] = 0
                dst[o++] = 0x69
                dst[o++] = 0x69
                dst[o++] = m.toByte()
            }
        }
        return m
    }
}
