package com.uyatame.ucrt.convert

import com.uyatame.ucrt.player.FloatResampler
import com.uyatame.ucrt.player.Resamplers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** ファイルの変換で、外の変換(SoX など)の出力が不規則なまとまりで出てきても、順番どおり・過不足なく渡せるか */
class ResampleExternalTest {
    /** 2 倍にする(各フレームを 2 回)。出力はためておき、3 回に 1 回まとめて出す。終わりに残りを出す */
    private class Bursty(private val ch: Int) : FloatResampler {
        private val held = ArrayList<Float>()
        private var calls = 0
        override var out = FloatArray(0)
        override val label = "fake"
        var closed = false

        private fun emit(n: Int): Int {
            val k = minOf(n, held.size / ch)
            out = FloatArray(k * ch) { held[it] }
            repeat(k * ch) { held.removeAt(0) }
            return k
        }

        override fun process(input: FloatArray, frames: Int): Int {
            for (f in 0 until frames) repeat(2) { for (c in 0 until ch) held.add(input[f * ch + c]) }
            calls++
            return if (calls % 3 == 0) emit(Int.MAX_VALUE) else emit(1)
        }

        override fun drain(): Int = emit(Int.MAX_VALUE)
        override fun reset() { held.clear() }
        override fun close() { closed = true }
    }

    @After fun clear() { Resamplers.factory = null }

    @Test fun burstyOutputIsPassedInOrderWithoutLoss() {
        var fake: Bursty? = null
        Resamplers.factory = { _, _, ch -> Bursty(ch).also { fake = it } }
        val r = Resample(44100, 88200, 2)
        assertEquals("fake", r.label)
        val got = ArrayList<Float>()
        var next = 0f
        repeat(20) {
            val n = 100
            val input = FloatArray(n * 2) { i -> next + i / 2 }
            next += n
            val out = FloatArray(r.maxOut(n) * 2)
            val k = r.process(input, n, out)
            for (i in 0 until k * 2) got.add(out[i])
        }
        val out = FloatArray(r.maxOut(4096).coerceAtLeast(4096) * 2)
        while (true) {
            val k = r.finish(out)
            if (k <= 0) break
            for (i in 0 until k * 2) got.add(out[i])
        }
        assertEquals(2000 * 2 * 2, got.size)
        // 各フレームが 2 回ずつ、元の順番で並ぶ
        for (f in 0 until 2000) {
            for (rep in 0 until 2) for (c in 0 until 2) assertEquals(f.toFloat(), got[(f * 2 + rep) * 2 + c], 0f)
        }
        assertEquals(true, fake!!.closed)
    }

    @Test fun builtInIsUsedWithoutFactory() {
        assertNull(Resamplers.create(44100, 48000, 2))
        assertEquals("built-in", Resample(44100, 48000, 2).label)
    }
}
