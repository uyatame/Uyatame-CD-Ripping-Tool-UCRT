package com.uyatame.ucrt.glass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassMathTest {
    private fun tier(api: Int = 34, f: GlassMath.Env.() -> GlassMath.Env = { this }) = GlassMath.tier(GlassMath.Env(api = api).f())

    @Test
    fun ceilingByApi() {
        for (api in listOf(23, 28, 30)) assertEquals(GlassMath.STATIC, tier(api))
        for (api in listOf(31, 32)) assertEquals(GlassMath.LIGHT, tier(api))
        for (api in listOf(33, 35)) assertEquals(GlassMath.FULL, tier(api))
        assertEquals(GlassMath.STATIC, tier(35) { copy(legacy = true) })
        assertEquals(GlassMath.STATIC, tier(35) { copy(lowRam = true) })
    }

    @Test
    fun downgrades() {
        assertEquals(GlassMath.LIGHT, tier { copy(powerSave = true) })
        assertEquals(GlassMath.LIGHT, tier { copy(busy = true) })
        assertEquals(GlassMath.FULL, tier { copy(powerSave = true, busy = true, saveOpt = false) })
        assertEquals(GlassMath.LIGHT, tier { copy(blurDisabled = true) })
        assertEquals(GlassMath.LIGHT, tier { copy(hot = true, saveOpt = false) })
        assertEquals(GlassMath.LIGHT, tier { copy(janky = true) })
        assertEquals(GlassMath.STATIC, tier { copy(janky = true, busy = true) })
        assertEquals(GlassMath.STATIC, tier(30) { copy(janky = true, busy = true) })
    }

    @Test
    fun oldLevels() {
        assertEquals(false to false, GlassMath.fromOldLevel(0))
        assertEquals(true to true, GlassMath.fromOldLevel(1))
        assertEquals(true to false, GlassMath.fromOldLevel(2))
        assertEquals(true to false, GlassMath.fromOldLevel(3))
    }

    @Test
    fun surfaceRanges() {
        for (i in 0..20) for (d in listOf(true, false)) {
            val g = i / 20f
            val icon = GlassMath.surface(GlassMath.Part.ICON, d, g, GlassMath.Look())
            assertTrue(icon in 0.25f..0.45f)
            val text = GlassMath.surface(GlassMath.Part.TEXT, d, g, GlassMath.Look())
            assertTrue(text in 0.40f..0.88f)
            // 文字の多い部品は、後ろが何色でも主文字が 7:1 以上
            assertTrue("$d $g ${GlassMath.inkContrast(d, g, text)}", GlassMath.inkContrast(d, g, text) >= 6.9f)
            for (p in listOf(GlassMath.Part.ICON, GlassMath.Part.TEXT)) {
                assertTrue(GlassMath.surface(p, d, g, GlassMath.Look(tier = GlassMath.STATIC)) in 0.849f..0.921f)
                assertTrue(GlassMath.surface(p, d, g, GlassMath.Look(reduce = true)) >= 0.85f)
                assertEquals(1f, GlassMath.surface(p, d, g, GlassMath.Look(contrast = true)), 0f)
                assertTrue(GlassMath.surface(p, d, g, GlassMath.Look(tinted = true)) >= GlassMath.surface(p, d, g, GlassMath.Look()))
            }
            assertEquals(0f, GlassMath.surface(GlassMath.Part.CLEAR, d, g, GlassMath.Look()), 0f)
        }
    }

    @Test
    fun adaptiveIconsStayReadable() {
        // 明暗を切り替える部品: どの明るさから、どちら向きに来ても、アイコンが 3:1 以上
        for (start in listOf(true, false)) for (i in 0..50) {
            val g = i / 50f
            val d = GlassMath.adaptDark(start, g)
            val a = GlassMath.surface(GlassMath.Part.ICON, d, g, GlassMath.Look())
            assertTrue("$start $g ${GlassMath.inkContrast(d, g, a)}", GlassMath.inkContrast(d, g, a) >= 3f)
        }
        // 境目では今のまま
        assertTrue(GlassMath.adaptDark(true, 0.5f))
        assertFalse(GlassMath.adaptDark(false, 0.5f))
    }

    @Test
    fun veilAndShadow() {
        assertEquals(0f, GlassMath.clearVeil(0.2f), 0f)
        assertEquals(0.35f, GlassMath.clearVeil(0.8f), 0.001f)
        assertEquals(0.12f, GlassMath.shadowAlpha(0f), 0.001f)
        assertEquals(0.24f, GlassMath.shadowAlpha(0.3f), 0.001f)
        assertEquals(26f, GlassMath.innerRadius(36f, 10f), 0f)
        assertEquals(0f, GlassMath.innerRadius(6f, 10f), 0f)
    }

    @Test
    fun blueKeepsWhiteReadable() {
        for (c in listOf(0xFF3E6A9A, 0xFF9EC5F0, 0xFFFFFF00, 0xFF0F6CBD, 0xFFFFFFFF)) {
            val b = GlassMath.blueForWhite(c.toInt())
            fun ch(sh: Int) = ((b shr sh) and 0xFF) / 255f * 0.92f + 0.08f
            val l = 0.2126f * GlassMath.linear(ch(16)) + 0.7152f * GlassMath.linear(ch(8)) + 0.0722f * GlassMath.linear(ch(0))
            assertTrue(GlassMath.contrast(1f, l) >= 4.5f)
        }
    }

    @Test
    fun rimMovesWithinLimit() {
        val base = Math.toRadians(-135.0).toFloat()
        val lim = Math.toRadians(35.0).toFloat() + 0.001f
        assertEquals(base, GlassMath.rimAngle(0f, 0.6f), 0.001f)
        for (x in listOf(-1f, -0.3f, 0.5f, 1f)) for (y in listOf(-1f, 0f, 1f)) assertTrue(kotlin.math.abs(GlassMath.rimAngle(x, y) - base) <= lim)
        assertTrue(GlassMath.rimAngle(0.3f, 0.6f) > base)
    }

    @Test
    fun regionStatsMeasuresSpread() {
        val white = 0xFFFFFFFF.toInt(); val black = 0xFF000000.toInt()
        val px = IntArray(16 * 16) { i -> if (i % 16 < 8) black else white }
        val flat = GlassMath.regionStats(px, 16, 16, 0f, 0f, 6f, 15f)
        assertEquals(0f, flat.first, 0.001f); assertEquals(0f, flat.second, 0.001f)
        val mixed = GlassMath.regionStats(px, 16, 16, 0f, 0f, 16f, 16f)
        assertEquals(0.5f, mixed.second, 0.01f)
        // はみ出し・空でも落ちない
        GlassMath.regionStats(px, 16, 16, -50f, 90f, 10f, 10f)
        GlassMath.regionStats(IntArray(0), 0, 0, 0f, 0f, 1f, 1f)
    }

    @Test
    fun luminanceAndGray() {
        assertEquals(1f, GlassMath.luminance(0xFFFFFFFF.toInt()), 0.001f)
        assertEquals(0f, GlassMath.luminance(0xFF000000.toInt()), 0.001f)
        val l = GlassMath.luminance(0xFF999999.toInt())
        assertEquals(0x99 / 255f, GlassMath.grayOfLuminance(l), 0.002f)
    }

    @Test
    fun dimKeepsWhiteReadable() {
        assertEquals(0f, GlassMath.dimFor(0.05f), 0f)
        val a = GlassMath.dimFor(1f)
        val after = Math.pow((1 - a).toDouble(), 2.2)
        assertTrue(after <= 0.091)
    }

    @Test
    fun jankMeter() {
        val m = GlassMath.JankMeter()
        var t = 0L
        var hit = false
        // 60Hz で 20% が遅れる
        for (i in 0 until 800) {
            t += if (i % 5 == 0) 40 else 16
            if (m.frame(t, 16.6f)) hit = true
        }
        assertTrue(hit)
        val ok = GlassMath.JankMeter()
        t = 0; hit = false
        for (i in 0 until 800) { t += 16; if (ok.frame(t, 16.6f)) hit = true }
        assertFalse(hit)
        // 止まっている間(間があく)は数えない
        val idle = GlassMath.JankMeter()
        t = 0; hit = false
        for (i in 0 until 800) { t += 500; if (idle.frame(t, 16.6f)) hit = true }
        assertFalse(hit)
    }

    @Test
    fun blurKeepsFlatAndSmooths() {
        val flat = IntArray(64 * 64) { 0xFF808080.toInt() }
        val b = GlassMath.blur(flat, 64, 64, 4)
        assertTrue(b.all { it == 0xFF808080.toInt() })
        val edge = IntArray(64 * 64) { i -> if (i % 64 < 32) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        val e = GlassMath.blur(edge, 64, 64, 3)
        val mid = e[10 * 64 + 32] and 0xFF
        assertTrue(mid in 60..200)
        assertEquals(0, e[10 * 64] and 0xFF)
        val avg = GlassMath.regionLuminance(edge, 64, 64, 0f, 0f, 64f, 64f)
        assertEquals(0.5f, avg, 0.02f)
        val d = GlassMath.darken(intArrayOf(0xFFFFFFFF.toInt()), 0.5f)[0] and 0xFF
        assertEquals(127, d)
    }

    @Test fun luminanceOverGround() {
        val white = 0xFFFFFFFF.toInt(); val black = 0xFF000000.toInt()
        // 透明なら地の明るさ、不透明なら画素の明るさ
        assertEquals(1f, GlassMath.luminanceOver(IntArray(4) { 0 }, white), 0.001f)
        assertEquals(0f, GlassMath.luminanceOver(IntArray(4) { black }, white), 0.001f)
        val half = GlassMath.grayOfLuminance(GlassMath.luminanceOver(IntArray(4) { 0x80000000.toInt() }, white))
        assertEquals(0.5f, half, 0.01f)
    }

    @Test fun followSettles() {
        var g = 0.1f
        repeat(6) { g = GlassMath.follow(g, 0.9f) }
        assertEquals(0.9f, g, 0.02f)
        assertEquals(0.55f, GlassMath.follow(0.5f, 0.55f), 0.0001f)
    }
}
