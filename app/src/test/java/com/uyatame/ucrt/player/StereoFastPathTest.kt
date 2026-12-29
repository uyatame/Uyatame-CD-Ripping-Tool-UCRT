package com.uyatame.ucrt.player

import com.uyatame.ucrt.player.dsd.DsdToPcm
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * ステレオの速い計算が、1 チャンネルずつの計算(以前からの計算。モノラルは今もこちらを通る)と 1 ビットも違わないこと。
 * かたまりの大きさを変えながら続けて通し、途中の状態の引き継ぎも確かめる
 */
class StereoFastPathTest {
    private val sizes = intArrayOf(1, 7, 512, 3, 4096, 1000, 2, 4410)

    private fun noise(n: Int, seed: Long): FloatArray {
        val r = Random(seed)
        return FloatArray(n) { (0.4 * Math.sin(it * 0.03 * seed) + 0.5 * (r.nextDouble() - 0.5)).toFloat() }
    }

    private fun interleave(l: FloatArray, r: FloatArray, n: Int) = FloatArray(n * 2) { if (it % 2 == 0) l[it / 2] else r[it / 2] }

    /** 値の見た目ではなく、ビットの並びで比べる(-0 と 0 の違いも見つける) */
    private fun same(what: String, a: FloatArray, b: FloatArray) =
        assertArrayEquals(what, IntArray(a.size) { a[it].toRawBits() }, IntArray(b.size) { b[it].toRawBits() })

    private fun side(x: FloatArray, n: Int, c: Int) = FloatArray(n) { x[it * 2 + c] }

    @Test fun equalizer() {
        val bands = ParamEq.fromGains(floatArrayOf(3f, -2f, 1.5f, 4f, -3f, 2f, -1f, 2.5f, 3f, -4f)) +
            EqBand(EqType.LowShelf, 100f, 5f, 0.7f) + EqBand(EqType.HighCut, 15000f, 0f, 0.7f)
        val st = ParamEqualizer(44100, 2).apply { update(bands) }
        val one = Array(2) { ParamEqualizer(44100, 1).apply { update(bands) } }
        for (round in 0 until 3) for ((s, n) in sizes.withIndex()) {
            val l = noise(n, 1L + s)
            val r = noise(n, 50L + s)
            // 片側だけに壊れた値が来ても、もう片側には響かず、次のかたまりから戻る
            if (round == 1 && s == 2) l[100] = Float.NaN
            val x = interleave(l, r, n)
            st.process(x, n * 2)
            one[0].process(l, n)
            one[1].process(r, n)
            for (i in 0 until n) if (l[i].isNaN()) { assertTrue(x[i * 2].isNaN()); l[i] = 0f; x[i * 2] = 0f }
            same("L $round/$s", l, side(x, n, 0))
            same("R $round/$s", r, side(x, n, 1))
        }
    }

    @Test fun rationalResampler() {
        for ((from, to) in listOf(176400 to 192000, 44100 to 48000, 384000 to 48000, 192000 to 44100)) {
            val st = RationalResampler(from, to, 2)
            val one = Array(2) { RationalResampler(from, to, 1) }
            for ((s, n) in sizes.withIndex()) {
                val l = noise(n, 1L + s)
                val r = noise(n, 50L + s)
                val x = FloatArray(st.maxOut(n) * 2)
                val a = FloatArray(st.maxOut(n))
                val b = FloatArray(st.maxOut(n))
                val m = st.process(interleave(l, r, n), n, x)
                assertEquals(m, one[0].process(l, n, a))
                assertEquals(m, one[1].process(r, n, b))
                same("$from L", a.copyOf(m), side(x, m, 0))
                same("$from R", b.copyOf(m), side(x, m, 1))
            }
        }
    }

    @Test fun dsdToPcm() {
        for (rate in listOf(2822400, 5644800, 11289600, 12288000)) for (hq in listOf(false, true)) {
            val st = DsdToPcm(rate, 2, hq)
            val one = Array(2) { DsdToPcm(rate, 1, hq) }
            for ((s, n) in sizes.withIndex()) {
                if (s == 5) { st.reset(); one.forEach { it.reset() } }
                val l = ByteArray(n).also { Random(1L + s).nextBytes(it) }
                val r = ByteArray(n).also { Random(50L + s).nextBytes(it) }
                val x = FloatArray(st.maxOut(n) * 2)
                val a = FloatArray(st.maxOut(n))
                val b = FloatArray(st.maxOut(n))
                val m = st.process(arrayOf(l, r), n, x)
                assertEquals(m, one[0].process(arrayOf(l), n, a))
                assertEquals(m, one[1].process(arrayOf(r), n, b))
                same("$rate L", a.copyOf(m), side(x, m, 0))
                same("$rate R", b.copyOf(m), side(x, m, 1))
            }
        }
    }

    /** ラウドネスは左右を合わせた値しか出ないので、以前の計算(どのチャンネル数でも通る)に、音の無い 3 つ目を足して比べる */
    @Test fun loudness() {
        val st = LoudnessMeter(44100, 2)
        val gen = LoudnessMeter(44100, 3)
        repeat(6) { round ->
            for ((s, n) in sizes.withIndex()) {
                val x = interleave(noise(n, 1L + s), noise(n, 50L + s), n)
                if (round == 2 && n > 100) { x[10] = Float.NaN; x[21] = Float.POSITIVE_INFINITY; x[30] = -0.99f }
                st.feed(x, n)
                gen.feed(FloatArray(n * 3) { if (it % 3 == 2) 0f else x[it / 3 * 2 + it % 3] }, n)
            }
        }
        assertTrue(st.blocks.size > 8)
        assertEquals(gen.blocks, st.blocks)
        assertEquals(gen.peak, st.peak, 0f)
    }
}
