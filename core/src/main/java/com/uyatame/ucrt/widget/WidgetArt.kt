package com.uyatame.ucrt.widget

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader

/**
 * ウィジェットのジャケット(案 A「ジャケットの色」)。ウィジェットの中の画像は角で切り抜けないので、
 * ウィジェットの外側に当たる角だけを丸めた、枠と同じ縦横比の画像を作る(Android 4.0 でも動く描き方だけを使う)
 */
object WidgetArt {
    /** どの角を丸めるか */
    enum class Side { LEFT, TOP }

    /** ウィジェットの形(横長 4×2・細長 4×1・縦長 2×3) */
    enum class Shape { WIDE, SLIM, TALL }

    /** 置いた大きさに合わせた出し方。artW・artH はジャケットの枠(dp) */
    class Fit(
        val artW: Float, val artH: Float,
        val art: Boolean, val artist: Boolean, val quality: Boolean, val status: Boolean, val prev: Boolean,
    )

    /**
     * 置いた大きさ(dp。分からなければ 0)から、ジャケットの枠の縦横と、収まる項目を決める。
     * 枠の縦横に合わせて画像を作るので、角の丸みが切り落とされない
     */
    fun fit(shape: Shape, w: Int, h: Int): Fit {
        val known = w > 0 && h > 0
        return when (shape) {
            Shape.WIDE -> {
                val hh = if (known) h.toFloat() else 164f
                val aw = hh.coerceIn(64f, 200f)
                val art = !known || w - aw >= 118f
                val rest = if (art) w - aw else w.toFloat()
                Fit(aw, hh, art, !known || h >= 104, !known || h >= 124, !known || h >= 140, !known || rest >= 150f)
            }
            Shape.SLIM -> {
                val hh = if (known) h.toFloat() else 76f
                // 幅が狭いときは、再生・次へのボタンと曲名の分(約 160dp)を先に取り、残りにジャケットを置く(40dp も残らなければ出さない)
                val room = if (known) w - 160f else 96f
                Fit(hh.coerceAtMost(room).coerceIn(40f, 96f), hh, room >= 40f, !known || h >= 48, false, false, !known || w >= 240)
            }
            // (下の文字と操作の分は約 88dp)
            Shape.TALL -> Fit(if (known) w.toFloat() else 110f, if (known) (h - 88f).coerceAtLeast(24f) else 92f, true, true, false, false, !known || w >= 140)
        }
    }

    /** [w]×[h](dp)の枠の縦横比で真ん中を切り出し、[side] の側の 2 つの角を [radius](dp)で丸める */
    fun rounded(raw: Bitmap, side: Side, w: Float, h: Float, radius: Float): Bitmap {
        // (GPU の上にだけある画像は、この描き方では使えないので写しを取る。Android 8 から。古い版でも動くよう名前で比べる)
        val soft = if (raw.config?.name == "HARDWARE") raw.copy(Bitmap.Config.ARGB_8888, false) else raw
        return roundedSoft(soft, side, w, h, radius)
    }

    private fun roundedSoft(src: Bitmap, side: Side, w: Float, h: Float, radius: Float): Bitmap {
        val k = minOf(src.width / w, src.height / h)
        val nw = (w * k).toInt().coerceIn(1, src.width)
        val nh = (h * k).toInt().coerceIn(1, src.height)
        val out = Bitmap.createBitmap(nw, nh, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val m = android.graphics.Matrix()
        m.setTranslate(-(src.width - nw) / 2f, -(src.height - nh) / 2f)
        shader.setLocalMatrix(m)
        p.shader = shader
        val r = (radius * k).coerceAtMost(if (side == Side.LEFT) minOf(nw.toFloat(), nh / 2f) else minOf(nw / 2f, nh.toFloat()))
        // 角の丸み: 左上・右上・右下・左下(それぞれ x, y)
        val radii = when (side) {
            Side.LEFT -> floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
            Side.TOP -> floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
        val path = Path()
        path.addRoundRect(RectF(0f, 0f, nw.toFloat(), nh.toFloat()), radii, Path.Direction.CW)
        c.drawPath(path, p)
        return out
    }
}
