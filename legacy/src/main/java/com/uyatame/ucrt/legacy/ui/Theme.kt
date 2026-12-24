package com.uyatame.ucrt.legacy.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/**
 * 画面の色(本家の UCRT の「Calm」と同じ)。地は真っ白にしない暖かい灰色、面は少し明るく、アクセントは落ち着いた青 1 色。
 * 金はハイレゾとビットパーフェクトだけ、赤はエラーだけ。テーマの色を選んでいれば、アクセントだけその色から作る
 */
object Pal {
    var dark = false; private set
    var primary = 0; private set
    var onPrimary = 0; private set
    var primaryContainer = 0; private set
    var onPrimaryContainer = 0; private set
    var secondary = 0; private set
    var secondaryContainer = 0; private set
    var onSecondaryContainer = 0; private set
    var tertiary = 0; private set
    var tertiaryContainer = 0; private set
    var onTertiaryContainer = 0; private set
    var surface = 0; private set
    var onSurface = 0; private set
    var surfaceVariant = 0; private set
    var onSurfaceVariant = 0; private set
    var outline = 0; private set
    var outlineVariant = 0; private set
    var containerLow = 0; private set
    var container = 0; private set
    var containerHigh = 0; private set
    var containerHighest = 0; private set
    var inverseSurface = 0; private set
    var inverseOnSurface = 0; private set
    var error = 0; private set

    /** 金(ハイレゾとビットパーフェクトだけ。本家の Calm と同じ) */
    var gold = 0; private set
    /** ジャケットの色・暗い地の上の金 */
    const val ON_MEDIA_GOLD = 0xFFD8B460.toInt()

    /** themeMode: 0 = 端末に合わせる、1 = 明るい、2 = 暗い。seed: テーマの色(0 = 標準の紫)。text: 文字の色(0 = 標準) */
    fun apply(ctx: Context, themeMode: Int, seed: Int, text: Int) {
        val sys = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        dark = when (themeMode) { 1 -> false; 2 -> true; else -> sys }
        if (seed == 0) baseline() else fromSeed(seed)
        // 地の色に近すぎて読めない文字の色は使わない(画面が読めなくなって、設定を元に戻せなくなるのを防ぐ)
        if (text != 0 && contrast(text, surface) >= 3.0) {
            onSurface = text
            onSurfaceVariant = mix(text, surface, 0.3f)
        }
    }

    /** 2 つの色のコントラスト比(WCAG) */
    fun contrast(a: Int, b: Int): Double {
        fun l(c: Int): Double = 0.2126 * lin((c shr 16) and 0xFF) + 0.7152 * lin((c shr 8) and 0xFF) + 0.0722 * lin(c and 0xFF)
        val x = l(a) + 0.05
        val y = l(b) + 0.05
        return maxOf(x, y) / minOf(x, y)
    }

    /** a と b を t の割合で混ぜる(t = 0 で a) */
    fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = (((a shr s) and 0xFF) * (1 - t) + ((b shr s) and 0xFF) * t).toInt().coerceIn(0, 255)
        return Color.argb(255, ch(16), ch(8), ch(0))
    }

    /** 色に透明度を付ける(0〜1) */
    fun alpha(c: Int, a: Float): Int = (c and 0xFFFFFF) or ((a * 255).toInt().coerceIn(0, 255) shl 24)

    private fun baseline() {
        if (!dark) {
            primary = 0xFF3D6A99.toInt(); onPrimary = Color.WHITE
            primaryContainer = 0xFFE1E8F0.toInt(); onPrimaryContainer = 0xFF24496F.toInt()
            secondary = 0xFF5D5F64.toInt(); secondaryContainer = 0xFFE9E7E3.toInt(); onSecondaryContainer = 0xFF1E1F22.toInt()
            tertiary = 0xFF7E5F16.toInt(); tertiaryContainer = 0xFFF1E8D4.toInt(); onTertiaryContainer = 0xFF3A2C08.toInt()
            surface = 0xFFF3F2EF.toInt(); onSurface = 0xFF1E1F22.toInt()
            surfaceVariant = 0xFFE9E7E3.toInt(); onSurfaceVariant = 0xFF5D5F64.toInt()
            outline = 0xFF6E7075.toInt(); outlineVariant = 0xFFDEDBD6.toInt()
            containerLow = 0xFFFAF9F7.toInt(); container = 0xFFF6F5F2.toInt()
            containerHigh = 0xFFE9E7E3.toInt(); containerHighest = 0xFFE3E1DC.toInt()
            inverseSurface = 0xFF2A2B2F.toInt(); inverseOnSurface = 0xFFECEBE8.toInt()
            error = 0xFFB3453A.toInt()
            gold = 0xFF7E5F16.toInt()
        } else {
            primary = 0xFF8DB1D9.toInt(); onPrimary = 0xFF10243A.toInt()
            primaryContainer = 0xFF243142.toInt(); onPrimaryContainer = 0xFFD6E4F3.toInt()
            secondary = 0xFFA7A9AE.toInt(); secondaryContainer = 0xFF2A2B2F.toInt(); onSecondaryContainer = 0xFFECEBE8.toInt()
            tertiary = 0xFFD8B460.toInt(); tertiaryContainer = 0xFF3A3020.toInt(); onTertiaryContainer = 0xFFF1E2BB.toInt()
            surface = 0xFF17181A.toInt(); onSurface = 0xFFECEBE8.toInt()
            surfaceVariant = 0xFF2A2B2F.toInt(); onSurfaceVariant = 0xFFA7A9AE.toInt()
            outline = 0xFF909298.toInt(); outlineVariant = 0xFF313338.toInt()
            containerLow = 0xFF1F2023.toInt(); container = 0xFF232427.toInt()
            containerHigh = 0xFF2A2B2F.toInt(); containerHighest = 0xFF313338.toInt()
            inverseSurface = 0xFFECEBE8.toInt(); inverseOnSurface = 0xFF1E1F22.toInt()
            error = 0xFFE07B70.toInt()
            gold = 0xFFD8B460.toInt()
        }
    }

    /** テーマの色を選んでいるとき: 地・面・文字は Calm のまま、アクセント(primary)だけその色から作る */
    private fun fromSeed(seed: Int) {
        baseline()
        val (_, c0, h) = lch(seed)
        val pc = c0.coerceAtLeast(30.0)
        fun p(t: Int) = toArgb(t.toDouble(), pc, h)
        if (!dark) {
            primary = p(40); onPrimary = p(100); primaryContainer = p(90); onPrimaryContainer = p(10)
        } else {
            primary = p(80); onPrimary = p(20); primaryContainer = p(30); onPrimaryContainer = p(90)
        }
    }

    /** 選べるテーマの色の見本(0 は標準の Calm の青。本家と同じ) */
    val presets = listOf(
        0, 0xFF3F51B5.toInt(), 0xFF1E88E5.toInt(), 0xFF00897B.toInt(), 0xFF43A047.toInt(),
        0xFFC0CA33.toInt(), 0xFFFFB300.toInt(), 0xFFF4511E.toInt(), 0xFFE53935.toInt(), 0xFFD81B60.toInt(), 0xFF8E24AA.toInt(),
        0xFF6D4C41.toInt(), 0xFF546E7A.toInt(),
    )

    // ---- 色の変換(sRGB ⇔ CIE L*a*b* の極座標 LCh。本家の ThemeColors と同じ) ----

    private fun lin(c: Int): Double {
        val v = c / 255.0
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    private fun gam(v: Double): Double = if (v <= 0.0031308) v * 12.92 else 1.055 * v.pow(1 / 2.4) - 0.055
    private fun f(t: Double) = if (t > 216.0 / 24389) cbrt(t) else (24389.0 / 27 * t + 16) / 116
    private fun fi(t: Double) = if (t * t * t > 216.0 / 24389) t * t * t else (116 * t - 16) / (24389.0 / 27)
    private const val XN = 0.95047
    private const val ZN = 1.08883

    private fun lch(argb: Int): Triple<Double, Double, Double> {
        val r = lin((argb shr 16) and 0xFF); val g = lin((argb shr 8) and 0xFF); val b = lin(argb and 0xFF)
        val x = 0.4124 * r + 0.3576 * g + 0.1805 * b
        val y = 0.2126 * r + 0.7152 * g + 0.0722 * b
        val z = 0.0193 * r + 0.1192 * g + 0.9505 * b
        val fx = f(x / XN); val fy = f(y); val fz = f(z / ZN)
        return Triple(116 * fy - 16, hypot(500 * (fx - fy), 200 * (fy - fz)), atan2(200 * (fy - fz), 500 * (fx - fy)))
    }

    private fun toArgb(l: Double, chroma: Double, hue: Double): Int {
        rgbOf(l, chroma, hue)?.let { return it }
        var lo = 0.0
        var hi = chroma
        var best = rgbOf(l, 0.0, hue)!!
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

/** 文字の大きさと太さ(本家の Material 3 の文字の種類と同じ大きさ) */
enum class Type(val sp: Float, val medium: Boolean) {
    HeadlineMedium(28f, false), HeadlineSmall(24f, false),
    TitleLarge(22f, false), TitleMedium(16f, true), TitleSmall(14f, true),
    BodyLarge(16f, false), BodyMedium(14f, false), BodySmall(12f, false),
    LabelLarge(14f, true), LabelMedium(12f, true), LabelSmall(11f, true);

    companion object {
        /** 中くらいの太さの書体(Android 5.0 から。それより前は太字) */
        val mediumFace: Typeface by lazy {
            if (Build.VERSION.SDK_INT >= 21) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT_BOLD
        }
    }
}
