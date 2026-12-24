package com.uyatame.ucrt.library

import org.junit.Assert.assertEquals
import org.junit.Test

class DuplicatesTest {
    private fun t(uri: String, title: String, artist: String, dur: Long, bits: Int = 16, rate: Int = 44100) =
        LibTrack(uri, title, artist, "al", "", 1, 1, dur, "f", null, 0, rate = rate, bits = bits)

    @Test fun groupsSameSongIgnoringCaseAndSymbols() {
        val g = Duplicates.find(
            listOf(
                t("a.mp3", "Hello, World!", "The Band", 200_000),
                t("b.flac", "hello world", "the band", 201_500, bits = 24, rate = 96000),
                t("c.flac", "Hello World", "The Band", 240_000),
                t("d.flac", "Other", "The Band", 200_000),
            ),
        )
        assertEquals(1, g.size)
        assertEquals(listOf("b.flac", "a.mp3"), g[0].map { it.uri })
    }

    @Test fun noDurationOrSingleIsNotDuplicate() {
        assertEquals(0, Duplicates.find(listOf(t("a", "X", "Y", 0), t("b", "X", "Y", 0))).size)
        assertEquals(0, Duplicates.find(listOf(t("a", "X", "Y", 1000), t("a", "X", "Y", 1000))).size)
    }
}
