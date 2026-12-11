package com.uyatame.ucrt.airplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** レビューで直したところ(名前の長さ・ステレオへのまとめ方) */
class AirPlayReviewFixTest {
    @Test
    fun namesFitInMdnsLabels() {
        val long = "とても長い受信機の名前".repeat(10)
        val t = truncateUtf8(long, NAME_MAX_BYTES)
        assertTrue(t.toByteArray(Charsets.UTF_8).size <= NAME_MAX_BYTES)
        // 文字の途中で切らない(元の名前の頭と同じ)
        assertTrue(long.startsWith(t))
        // RAOP の "MAC12 桁@名前" も 63 バイトに収まる
        assertTrue(("0123456789ab@" + t).toByteArray(Charsets.UTF_8).size <= 63)
        assertEquals("UCRT", truncateUtf8("UCRT", NAME_MAX_BYTES))
        // ホスト名は英数字とハイフンで 63 文字まで
        val host = MdnsResponder.sanitizeHostName("a".repeat(100))
        assertEquals(63, host.length)
        assertEquals("UCRT", MdnsResponder.sanitizeHostName("ユーシーアールティー"))
    }

    @Test
    fun stereoPassesThroughAndSurroundDoesNotClip() {
        val out = FloatArray(2)
        AirPlayDownmix.toStereo(arrayOf(intArrayOf(100), intArrayOf(-50)), 0, 1, 2, 1f, out)
        assertEquals(100f, out[0], 1e-4f)
        assertEquals(-50f, out[1], 1e-4f)
        // 5.1 で全部のチャンネルが最大でも、まとめた値は 1 を超えない(重低音は入れない)
        val full = Array(6) { intArrayOf(1) }
        AirPlayDownmix.toStereo(full, 0, 1, 6, 1f, out)
        assertTrue(out[0] <= 1.0001f && out[1] <= 1.0001f)
        // 中央の音は左右に同じだけ
        val center = Array(6) { c -> intArrayOf(if (c == 2) 1 else 0) }
        AirPlayDownmix.toStereo(center, 0, 1, 6, 1f, out)
        assertEquals(out[0], out[1], 1e-6f)
        assertTrue(out[0] > 0f)
        // 重低音だけなら無音
        val lfe = Array(6) { c -> intArrayOf(if (c == 3) 1 else 0) }
        AirPlayDownmix.toStereo(lfe, 0, 1, 6, 1f, out)
        assertEquals(0f, out[0], 1e-6f)
    }
}
