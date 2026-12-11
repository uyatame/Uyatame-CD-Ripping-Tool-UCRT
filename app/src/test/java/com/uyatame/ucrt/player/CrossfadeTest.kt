package com.uyatame.ucrt.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** クロスフェードの重ね方 */
class CrossfadeTest {
    @Test
    fun equalPowerKeepsLoudness() {
        val x = Crossfade(2, 1000)
        for (i in 0..10) {
            val t = i / 10f
            val p = x.outGain(t) * x.outGain(t) + x.inGain(t) * x.inGain(t)
            assertEquals(1f, p, 1e-4f)
        }
        assertEquals(1f, x.outGain(0f), 1e-6f)
        assertEquals(0f, x.inGain(0f), 1e-6f)
        assertEquals(0f, x.outGain(1f), 1e-6f)
        assertEquals(1f, x.inGain(1f), 1e-6f)
    }

    @Test
    fun mixFadesFromOldToNew() {
        val frames = 100
        val x = Crossfade(1, frames)
        val a = FloatArray(frames) { 1f }
        val b = FloatArray(frames) { -1f }
        val out = FloatArray(frames)
        assertEquals(frames, x.mix(a, frames, 1f, b, out, frames))
        assertTrue(x.done)
        // 始めは前の曲、終わりは次の曲
        assertTrue(out[0] > 0.9f)
        assertTrue(out[frames - 1] < -0.9f)
        // 途中で値が跳ねない
        for (i in 1 until frames) assertTrue(abs(out[i] - out[i - 1]) < 0.05f)
    }

    @Test
    fun stopsAtFadeLengthAndTreatsMissingOldAsSilence() {
        val x = Crossfade(2, 10)
        val a = FloatArray(40) { 0.5f }
        val b = FloatArray(40) { 0.25f }
        val out = FloatArray(40)
        // 前の曲は 3 フレームしか無い(残りは無音)。10 フレームまでしか重ねない
        assertEquals(10, x.mix(a, 3, 1f, b, out, 20))
        assertEquals(0.25f * x.inGain(9.5f / 10), out[9 * 2], 1e-5f)
        assertEquals(0, x.mix(a, 3, 1f, b, out, 5))
    }

    @Test
    fun queueKeepsOrderAcrossGrowth() {
        val q = FloatQueue(2)
        q.push(floatArrayOf(1f, 2f, 3f, 4f), 4)
        val d = FloatArray(4)
        assertEquals(1, q.take(d, 1))
        assertEquals(1f, d[0]); assertEquals(2f, d[1])
        q.push(FloatArray(100) { (it + 10).toFloat() }, 100)
        assertEquals(51, q.frames)
        assertEquals(2, q.take(d, 2))
        assertEquals(3f, d[0]); assertEquals(4f, d[1]); assertEquals(10f, d[2]); assertEquals(11f, d[3])
    }
}
