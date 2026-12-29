package com.uyatame.ucrt.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 聴き比べの相手の選び方と、音量のそろえ方 */
class VersionsTest {
    private fun t(uri: String, title: String = "Song", ms: Long = 200_000, rate: Int = 44100, bits: Int = 16) =
        LibTrack(uri = uri, title = title, artist = "Artist", album = "Al", albumArtist = "", track = 1, disc = 1, folderId = "", coverUri = null, modified = 0L, durationMs = ms, rate = rate, bits = bits)

    @Test fun picksTheBestOtherVersion() {
        val a = t("a.flac")
        val hi = t("b.flac", rate = 96000, bits = 24, ms = 202_500)
        val all = listOf(a, t("c.flac"), hi, t("d.flac", title = "Other", bits = 24), t("e.flac", ms = 260_000, bits = 24))
        assertEquals(hi, Versions.other(a, all))
        assertEquals("FLAC 24bit / 96kHz", Versions.label(hi))
        assertNull(Versions.other(a, listOf(a)))
    }

    @Test fun onlyTheLouderSideIsLowered() {
        assertEquals(-2f to 0f, Versions.trims(-10f, -12f))
        assertEquals(0f to -2f, Versions.trims(-12f, -10f))
        assertNull(Versions.trims(null, -10f))
        assertNull(Versions.trims(Float.NaN, -10f))
        assertNull(Versions.trims(-10f, Float.NEGATIVE_INFINITY))
    }
}
