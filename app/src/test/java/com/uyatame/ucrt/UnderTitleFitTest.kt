package com.uyatame.ucrt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 高さの足りない画面で、曲名の下に出すものの選び方 */
class UnderTitleFitTest {
    private fun fit(room: Float, fs: Float = 1f) = underTitleFit(room, fs, lyric = true, subs = true, ab = true, comparing = true, stats = true)

    @Test fun everythingFitsOnTallScreens() = fit(300f).let { assertTrue(it.lyric && it.ab && it.abNote && it.stats) }

    @Test fun nothingWhenThereIsNoRoom() = fit(-50f).let { assertFalse(it.lyric || it.ab || it.abNote || it.stats) }

    @Test fun lyricComesFirst() = fit(50f).let { assertTrue(it.lyric); assertFalse(it.ab) }

    @Test fun metersUnderTheArtworkTakeRoom() {
        assertEquals(90f, meterUnderArt(0, spec = false, vu = true, bars = false))
        assertEquals(112f, meterUnderArt(0, spec = true, vu = true, bars = false))
        assertEquals(58f, meterUnderArt(2, spec = true, vu = false, bars = false))
        // (ジャケットに重ねるときは、高さを取らない)
        assertEquals(0f, meterUnderArt(1, spec = true, vu = true, bars = true))
    }

    @Test fun usedHeightNeverExceedsTheRoom() {
        for (r in 0..300) for (fs in listOf(0.85f, 1f, 1.3f, 2f)) {
            val f = fit(r.toFloat(), fs)
            val used = (if (f.lyric) 4 + 38 * fs else 0f) + (if (f.ab) maxOf(46f, 24 + 18 * fs) else 0f) + (if (f.stats) 18 * fs else 0f) + (if (f.abNote) 3 + 30 * fs else 0f)
            assertTrue(used <= r + 0.01f)
        }
        assertEquals(false, fit(100f, 2f).stats)
    }
}
