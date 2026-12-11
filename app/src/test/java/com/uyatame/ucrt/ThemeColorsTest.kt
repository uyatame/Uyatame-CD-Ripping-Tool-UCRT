package com.uyatame.ucrt

import androidx.compose.ui.graphics.Color
import com.uyatame.ucrt.fluent.DefaultBrandRamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** テーマの色から作る色(Fluent 2 のブランドの色の段)を確かめる */
class ThemeColorsTest {
    private fun rgb(c: Color): Int =
        (Math.round(c.red * 255) shl 16) or (Math.round(c.green * 255) shl 8) or Math.round(c.blue * 255)

    /** 文字と背景の明るさの差(WCAG のコントラスト比) */
    private fun contrast(a: Color, b: Color): Double {
        fun lum(c: Color): Double {
            fun ch(v: Float): Double = if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
            return 0.2126 * ch(c.red) + 0.7152 * ch(c.green) + 0.0722 * ch(c.blue)
        }
        val (hi, lo) = listOf(lum(a), lum(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test
    fun standardColorIsFluentCommunicationBlue() {
        // 標準(0)は Fluent の青の段そのもの。同じ青をテーマの色に選ぶと、Color80 がその色になる
        assertEquals(DefaultBrandRamp, ThemeColors.brandRamp(0))
        val p = rgb(ThemeColors.brandRamp(ThemeColors.DEFAULT_SEED)[7])
        val want = 0x0F6CBD
        for (shift in intArrayOf(16, 8, 0)) {
            assertTrue("Color80 = %06X".format(p), abs(((p shr shift) and 0xFF) - ((want shr shift) and 0xFF)) <= 3)
        }
    }

    @Test
    fun rampGoesFromDarkToLight() {
        for (seed in ThemeColors.presets) {
            val ramp = ThemeColors.brandRamp(seed)
            assertEquals(16, ramp.size)
            for (i in 1 until ramp.size) {
                assertTrue("%08X 段 %d".format(seed, i), contrast(ramp[i], Color.Black) >= contrast(ramp[i - 1], Color.Black))
            }
        }
    }

    @Test
    fun textIsReadableForEveryPreset() {
        for (seed in ThemeColors.presets) for (dark in listOf(false, true)) {
            val c = ThemeColors.colors(seed, dark)
            val name = "%08X %s".format(seed, if (dark) "dark" else "light")
            assertTrue("$name: 背景の上の文字", contrast(c.foreground1, c.background1) >= 4.5)
            assertTrue("$name: 背景の上の控えめな文字", contrast(c.foreground2, c.background1) >= 4.5)
            assertTrue("$name: ブランドの色の上の文字", contrast(c.foregroundOnColor, c.brandBackground1) >= 4.5)
            assertTrue("$name: ブランドの色の文字", contrast(c.brandForeground1, c.background1) >= 3.0)
        }
    }

    @Test
    fun hueAndSaturationRoundTrip() {
        val c = ThemeColors.fromHue(120f, 1f)
        val (h, _) = ThemeColors.hueSat(c)
        assertEquals(120f, h, 1f)
    }
}
