package com.uyatame.ucrt

import androidx.compose.ui.graphics.Color
import com.uyatame.ucrt.fluent.DefaultBrandRamp
import com.uyatame.ucrt.fluent.FluentColors
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/**
 * 選んだ 1 色(テーマの色)から、画面全体の色を作る。
 * Fluent 2 の作り方にならい、テーマの色からブランドの色の 16 段(暗い Color10 〜 明るい Color160)を作り、
 * 段ごとの明るさは Fluent の標準の青と同じにする(どの色を選んでも、文字が読める明るさの差を保つ)
 */
object ThemeColors {
    /** 選べる色の見本(0 は標準の青 = Fluent の Communication Blue) */
    val presets = listOf(
        0, 0xFF3F51B5.toInt(), 0xFF1E88E5.toInt(), 0xFF00897B.toInt(), 0xFF43A047.toInt(),
        0xFFC0CA33.toInt(), 0xFFFFB300.toInt(), 0xFFF4511E.toInt(), 0xFFE53935.toInt(), 0xFFD81B60.toInt(), 0xFF8E24AA.toInt(),
        0xFF6D4C41.toInt(), 0xFF546E7A.toInt(),
    )

    /** 標準のテーマの色(Fluent の Brand Color80) */
    const val DEFAULT_SEED = 0xFF0F6CBD.toInt()

    /** 色相(0〜360)と鮮やかさ(0〜1)から見本の色を作る(明るさは中くらい) */
    fun fromHue(hue: Float, sat: Float): Int = toArgb(55.0, 90.0 * sat, Math.toRadians(hue.toDouble()))

    /** 色の色相(0〜360)と鮮やかさ(0〜1) */
    fun hueSat(argb: Int): Pair<Float, Float> {
        val (_, c, h) = lch(argb)
        val deg = Math.toDegrees(h).let { if (it < 0) it + 360 else it }
        return deg.toFloat() to (c / 90.0).coerceIn(0.0, 1.0).toFloat()
    }

    /** Fluent の標準の青の、段ごとの明るさ(L*)と鮮やかさ */
    private val baseLch by lazy { DefaultBrandRamp.map { lch(argbOf(it)) } }

    /**
     * テーマの色からブランドの色の 16 段を作る(0 なら Fluent の標準の青そのもの)。
     * 色相はテーマの色、明るさは標準の青と同じ段、鮮やかさはテーマの色の鮮やかさに合わせて増減する
     */
    fun brandRamp(seed: Int): List<Color> {
        if (seed == 0) return DefaultBrandRamp
        val (_, c0, h) = lch(seed)
        val key = baseLch[7].second
        val scale = (c0 / key).coerceIn(0.0, 2.0)
        return baseLch.map { (l, c, _) -> Color(toArgb(l, c * scale, h)) }
    }

    /**
     * 2 つめの差し色の 16 段(グラフの線・印・リキッドグラスの壁紙など)。
     * ブランドの色の色相を 60° ずらした色(Fluent の Shared colors のように、ブランドの色と並べて使う)
     */
    fun paletteRamp(seed: Int): List<Color> {
        val base = if (seed == 0) DEFAULT_SEED else seed
        val (_, c0, h) = lch(base)
        val key = baseLch[7].second
        val scale = (c0 / key).coerceIn(0.35, 1.6)
        val h2 = h + Math.toRadians(60.0)
        return baseLch.map { (l, c, _) -> Color(toArgb(l, c * scale, h2)) }
    }

    /** 画面全体の色 */
    fun colors(seed: Int, dark: Boolean): FluentColors = FluentColors.of(brandRamp(seed), paletteRamp(seed), dark)

    private fun argbOf(c: Color): Int =
        (0xFF shl 24) or (Math.round(c.red * 255) shl 16) or (Math.round(c.green * 255) shl 8) or Math.round(c.blue * 255)

    // ---- 色の変換(sRGB ⇔ CIE L*a*b* の極座標 LCh) ----

    private fun lin(c: Int): Double {
        val v = c / 255.0
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    private fun gam(v: Double): Double = if (v <= 0.0031308) v * 12.92 else 1.055 * v.pow(1 / 2.4) - 0.055

    private fun f(t: Double) = if (t > 216.0 / 24389) cbrt(t) else (24389.0 / 27 * t + 16) / 116
    private fun fi(t: Double) = if (t * t * t > 216.0 / 24389) t * t * t else (116 * t - 16) / (24389.0 / 27)

    private const val XN = 0.95047
    private const val ZN = 1.08883

    /** L*・彩度・色相(ラジアン) */
    private fun lch(argb: Int): Triple<Double, Double, Double> {
        val r = lin((argb shr 16) and 0xFF); val g = lin((argb shr 8) and 0xFF); val b = lin(argb and 0xFF)
        val x = 0.4124 * r + 0.3576 * g + 0.1805 * b
        val y = 0.2126 * r + 0.7152 * g + 0.0722 * b
        val z = 0.0193 * r + 0.1192 * g + 0.9505 * b
        val fx = f(x / XN); val fy = f(y); val fz = f(z / ZN)
        val l = 116 * fy - 16
        val a = 500 * (fx - fy); val bb = 200 * (fy - fz)
        return Triple(l, hypot(a, bb), atan2(bb, a))
    }

    /** 明るさ l の色を作る。表せない鮮やかさのときは、表せるところまで下げる */
    private fun toArgb(l: Double, chroma: Double, hue: Double): Int {
        var lo = 0.0
        var hi = chroma
        var best = rgbOf(l, 0.0, hue)!!
        // 表せるいちばん鮮やかな色を二分探索で探す
        rgbOf(l, chroma, hue)?.let { return it }
        repeat(16) {
            val mid = (lo + hi) / 2
            val c = rgbOf(l, mid, hue)
            if (c != null) { best = c; lo = mid } else hi = mid
        }
        return best
    }

    private fun rgbOf(l: Double, c: Double, h: Double): Int? {
        val fy = (l + 16) / 116
        val fx = fy + c * cos(h) / 500
        val fz = fy - c * sin(h) / 200
        val x = XN * fi(fx); val y = fi(fy); val z = ZN * fi(fz)
        val r = 3.2406 * x - 1.5372 * y - 0.4986 * z
        val g = -0.9689 * x + 1.8758 * y + 0.0415 * z
        val b = 0.0557 * x - 0.2040 * y + 1.0570 * z
        val e = 1e-4
        if (r < -e || g < -e || b < -e || r > 1 + e || g > 1 + e || b > 1 + e) return null
        fun ch(v: Double) = (gam(v.coerceIn(0.0, 1.0)) * 255 + 0.5).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }
}
