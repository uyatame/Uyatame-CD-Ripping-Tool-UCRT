package com.uyatame.ucrt.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/** 和紙の背景の部品(本家と Legacy で同じものを使う。Android 4.0 でも動く描き方だけ) */
object Washi {
    /** 和紙の繊維(細い短い線をまばらに散らした 256×256 の模様)。明るい地には暗い線、暗い地には明るい線 */
    fun fiber(dark: Boolean): Bitmap {
        val n = 256
        val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        val rnd = java.util.Random(11)
        val path = Path()
        val base = if (dark) 0xFFFFFF else 0x5A4A32
        for (i in 0 until 150) {
            val x = rnd.nextFloat() * n
            val y = rnd.nextFloat() * n
            val len = 6f + rnd.nextFloat() * 22f
            val a = rnd.nextFloat() * Math.PI.toFloat() * 2f
            val bend = (rnd.nextFloat() - 0.5f) * len * 0.6f
            val ex = x + kotlin.math.cos(a) * len
            val ey = y + kotlin.math.sin(a) * len
            path.reset()
            path.moveTo(x, y)
            path.quadTo((x + ex) / 2 + bend, (y + ey) / 2 - bend, ex, ey)
            val alpha = ((if (dark) 0.05f else 0.07f) + rnd.nextFloat() * 0.05f) * 255
            p.color = (alpha.toInt() shl 24) or base
            p.strokeWidth = 0.5f + rnd.nextFloat() * 0.8f
            // 端で切れないよう、はみ出す分は反対側にも描く(敷き詰めたときに継ぎ目が見えないように)
            for (dx in intArrayOf(-n, 0, n)) for (dy in intArrayOf(-n, 0, n)) {
                c.save()
                c.translate(dx.toFloat(), dy.toFloat())
                c.drawPath(path, p)
                c.restore()
            }
        }
        return bmp
    }

    /** ジャケットをとても小さく縮めたもの(拡大して描くと、強くぼかしたように見える) */
    fun small(src: Bitmap): Bitmap {
        // GPU に置いた画像(Android 8 から)は、そのままでは縮めたり読んだりできないことがあるので、写してから縮める
        val soft = if (android.os.Build.VERSION.SDK_INT >= 26 && src.config == Bitmap.Config.HARDWARE) src.copy(Bitmap.Config.ARGB_8888, false) ?: src else src
        val out = Bitmap.createScaledBitmap(soft, 24, 24, true)
        if (soft !== src && soft !== out) soft.recycle()
        return out
    }
}
