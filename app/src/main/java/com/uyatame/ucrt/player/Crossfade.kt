package com.uyatame.ucrt.player

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * クロスフェード(前の曲の終わりを小さくしながら、次の曲の始まりを大きくして重ねる)の計算。
 * 音の大きさの合計が変わらないよう、等パワーの曲線(cos / sin)で重ねる。
 * 値はチャンネル交互の float(-1〜1)
 */
internal class Crossfade(private val channels: Int, val fadeFrames: Int) {
    /** 重ね始めてから進んだフレーム数 */
    var pos = 0
        private set

    val done: Boolean get() = pos >= fadeFrames

    /** t(0〜1)での前の曲の倍率 */
    fun outGain(t: Float): Float = cos(t.coerceIn(0f, 1f) * (PI / 2).toFloat())

    /** t(0〜1)での次の曲の倍率 */
    fun inGain(t: Float): Float = sin(t.coerceIn(0f, 1f) * (PI / 2).toFloat())

    /**
     * frames フレーム分を重ねて out に書く。a は前の曲(aFrames フレームまで。足りない分は無音)、b は次の曲。
     * aScale は前の曲に掛ける倍率(2 つの曲の ReplayGain の差をそろえる)。重ねたフレーム数(= frames)を返す
     */
    fun mix(a: FloatArray, aFrames: Int, aScale: Float, b: FloatArray, out: FloatArray, frames: Int): Int {
        val n = frames.coerceAtMost(fadeFrames - pos).coerceAtLeast(0)
        val total = fadeFrames.coerceAtLeast(1).toFloat()
        for (f in 0 until n) {
            val t = (pos + f + 0.5f) / total
            val ga = outGain(t) * aScale
            val gb = inGain(t)
            val o = f * channels
            for (c in 0 until channels) {
                val av = if (f < aFrames) a[o + c] else 0f
                out[o + c] = av * ga + b[o + c] * gb
            }
        }
        pos += n
        return n
    }
}

/** float の音をためておく入れ物(チャンネル交互)。前から取り出す */
internal class FloatQueue(private val channels: Int) {
    private var buf = FloatArray(0)
    private var start = 0
    private var end = 0

    val frames: Int get() = (end - start) / channels

    fun push(src: FloatArray, samples: Int) {
        if (end + samples > buf.size) {
            // 前の取り出した分を詰め、足りなければ広げる
            val live = end - start
            val need = live + samples
            val nb = if (need > buf.size) FloatArray(maxOf(need, buf.size * 2)) else buf
            System.arraycopy(buf, start, nb, 0, live)
            buf = nb
            start = 0
            end = live
        }
        System.arraycopy(src, 0, buf, end, samples)
        end += samples
    }

    /** 前から frames フレームを dst に写して取り除く。写したフレーム数を返す */
    fun take(dst: FloatArray, frames: Int): Int {
        val n = minOf(frames, this.frames)
        System.arraycopy(buf, start, dst, 0, n * channels)
        start += n * channels
        if (start == end) { start = 0; end = 0 }
        return n
    }
}
