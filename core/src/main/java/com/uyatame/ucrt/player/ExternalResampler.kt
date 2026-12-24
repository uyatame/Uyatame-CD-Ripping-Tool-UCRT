package com.uyatame.ucrt.player

/**
 * アプリの外の部品(SoX Resampler など)による周波数の変換。入力・出力はチャンネル交互の float。
 * 出力は入力と時間がそろっていて(フィルターの遅れは部品の中で除く)、drain() で残りを出し切る。
 * 1 つのスレッドから使う
 */
interface FloatResampler {
    /** n フレームを変換する。結果は out の先頭に入り、戻り値はそのフレーム数(out は必要なら大きく作り直される) */
    fun process(input: FloatArray, frames: Int): Int

    /** 入力の終わり: 中に残っている分を出す */
    fun drain(): Int

    /** 結果の入れ物(process・drain のあとに読む) */
    val out: FloatArray

    /** 中の状態を空にする(シークなど) */
    fun reset()

    fun close()

    /** 記録・表示に使う名前(例: "SoX VHQ") */
    val label: String
}

/**
 * 外の変換の作り方。アプリ(app)が起動時に入れる。Legacy・PC 上の単体テストでは null のまま(内蔵の変換を使う)
 */
object Resamplers {
    @Volatile var factory: ((inRate: Int, outRate: Int, channels: Int) -> FloatResampler?)? = null

    /** 作れなければ(部品が無い・設定でオフ・失敗した)null */
    fun create(inRate: Int, outRate: Int, channels: Int): FloatResampler? =
        if (inRate == outRate) null else runCatching { factory?.invoke(inRate, outRate, channels) }.getOrNull()
}
