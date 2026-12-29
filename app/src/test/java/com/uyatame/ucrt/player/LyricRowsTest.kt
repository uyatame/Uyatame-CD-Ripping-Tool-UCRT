package com.uyatame.ucrt.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** 訳・読みの付いた歌詞のまとめ方と、今の行の求め方 */
class LyricRowsTest {
    private fun l(vararg x: Pair<Long, String>) = Lyrics(x.map { LyricLine(it.first, it.second) }, true)

    @Test fun sameTimeLinesBecomeSubLines() {
        val r = LyricRows.of(l(1000L to "Hello", 1000L to "こんにちは", 1000L to "Hello", 2000L to "", 3000L to "Bye"))
        assertEquals(listOf("Hello", "", "Bye"), r.map { it.text })
        assertEquals(listOf("こんにちは"), r[0].subs)
        assertEquals(emptyList<String>(), r[2].subs)
    }

    @Test fun untimedLinesAreKept() {
        val r = LyricRows.of(Lyrics(listOf(LyricLine(0, "a"), LyricLine(0, "b")), false))
        assertEquals(listOf("a", "b"), r.map { it.text })
    }

    @Test fun indexFollowsPosition() {
        val r = LyricRows.of(l(1000L to "a", 2000L to "b", 3000L to "c"))
        assertEquals(-1, LyricRows.indexAt(r, 0, 0))
        assertEquals(0, LyricRows.indexAt(r, 1000, 0))
        assertEquals(1, LyricRows.indexAt(r, 1800))
        assertEquals(2, LyricRows.indexAt(r, 99999))
        assertEquals(-1, LyricRows.indexAt(emptyList(), 5))
    }
}
