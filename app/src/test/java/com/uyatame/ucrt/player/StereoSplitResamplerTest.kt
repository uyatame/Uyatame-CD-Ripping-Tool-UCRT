package com.uyatame.ucrt.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class StereoSplitResamplerTest {
    /** 1 チャンネルの変換の代わり: 各サンプルを 2 回並べ、直前の入力の最後の値を drain で 1 つ出す */
    private class Twice : FloatResampler {
        override var out = FloatArray(0)
        override val label = "twice"
        private var last = 0f
        var closed = false
        override fun process(input: FloatArray, frames: Int): Int {
            out = FloatArray(frames * 2)
            for (i in 0 until frames) { out[2 * i] = input[i]; out[2 * i + 1] = input[i] }
            if (frames > 0) last = input[frames - 1]
            return frames * 2
        }
        override fun drain(): Int { out = floatArrayOf(last); return 1 }
        override fun reset() { last = 0f }
        override fun close() { closed = true }
    }

    @Test
    fun splitsAndInterleavesLikeAStereoResampler() {
        val l = Twice()
        val r = Twice()
        val s = StereoSplitResampler(l, r)
        val n = s.process(floatArrayOf(1f, -1f, 2f, -2f), 2)
        assertEquals(4, n)
        assertArrayEquals(floatArrayOf(1f, -1f, 1f, -1f, 2f, -2f, 2f, -2f), s.out.copyOf(8), 0f)
        // 何度呼んでも左右がずれない
        repeat(200) { k ->
            val v = k.toFloat()
            assertEquals(2, s.process(floatArrayOf(v, -v), 1))
            assertArrayEquals(floatArrayOf(v, -v, v, -v), s.out.copyOf(4), 0f)
        }
        assertEquals(1, s.drain())
        assertArrayEquals(floatArrayOf(199f, -199f), s.out.copyOf(2), 0f)
        assertEquals("twice ×2", s.label)
        s.close()
        assert(l.closed && r.closed)
        // 閉じたあとは何もしない(固まらない)
        assertEquals(0, s.process(floatArrayOf(1f, 1f), 1))
    }
}
