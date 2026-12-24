package com.uyatame.ucrt.meta

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 新しい版があるかの判定 */
class UpdateCheckVersionTest {
    @Test
    fun testBuildIsNotOlderThanTheReleaseItWasBuiltOn() {
        // テスト版は、リリースした 0.9.0 のあとに作ったもの: 0.9.0 は新しくない
        assertFalse(UpdateCheck.isNewer("0.9.0", "0.9.0.test0.10.75"))
        assertFalse(UpdateCheck.isNewer("0.8.0", "0.9.0.test0.10.75"))
        // 次のリリースは新しい
        assertTrue(UpdateCheck.isNewer("0.9.1", "0.9.0.test0.10.75"))
        assertTrue(UpdateCheck.isNewer("0.10.0", "0.9.0.test0.10.75"))
    }

    @Test
    fun releasesCompareByNumber() {
        assertTrue(UpdateCheck.isNewer("0.10.0", "0.9.0"))
        assertFalse(UpdateCheck.isNewer("0.9.0", "0.9.0"))
        assertFalse(UpdateCheck.isNewer("0.8.9", "0.9.0"))
        assertTrue(UpdateCheck.isNewer("1.0", "0.9.9"))
    }
}
