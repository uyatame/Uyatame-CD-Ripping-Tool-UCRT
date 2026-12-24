package com.uyatame.ucrt.library

import org.junit.Assert.assertEquals
import org.junit.Test

class SmartRuleTest {
    private fun t(uri: String, rate: Int = 44100, bits: Int = 16, genre: String = "", year: String = "", modified: Long = 0) =
        LibTrack(uri, uri, "a", "al", "a", 1, 1, 1000, "f", null, modified, year, genre, rate, bits)

    private val day = 24L * 60 * 60 * 1000
    private val now = 1000 * day
    private val lib = listOf(
        t("cd", genre = "Rock", year = "1999"),
        t("hr", rate = 96000, bits = 24, genre = "Jazz", year = "2015-03-01", modified = now - 2 * day),
        t("dsd", rate = 2822400, bits = 1, genre = "Jazz"),
        t("hr2", rate = 44100, bits = 24, genre = "ASMR", year = "2020"),
    )

    private fun pick(r: SmartRule, counts: Map<String, Int> = emptyMap(), last: Map<String, Long> = emptyMap()) =
        r.select(lib, counts, last, now).map { it.uri }

    @Test fun quality() {
        assertEquals(listOf("hr", "dsd", "hr2"), pick(SmartRule(quality = 1)))
        assertEquals(listOf("cd"), pick(SmartRule(quality = 2)))
        // MP3 などはビット数が分からない(0)。CD 相当までに入れる
        assertEquals(listOf("mp3"), SmartRule(quality = 2).select(listOf(t("mp3", bits = 0)), emptyMap(), emptyMap(), now).map { it.uri })
        assertEquals(listOf("dsd"), pick(SmartRule(quality = 3)))
    }

    @Test fun playsAndHistory() {
        val c = mapOf("cd" to 7, "hr" to 1)
        assertEquals(listOf("dsd", "hr2"), pick(SmartRule(plays = 1), c))
        assertEquals(listOf("cd"), pick(SmartRule(plays = 3), c))
        assertEquals(listOf("cd", "hr"), pick(SmartRule(order = 2, plays = 2), c))
        val last = mapOf("cd" to now - 3 * day, "hr" to now - 40 * day)
        assertEquals(listOf("hr", "dsd", "hr2"), pick(SmartRule(notPlayedDays = 30), last = last))
    }

    @Test fun genreYearAddedLimit() {
        assertEquals(listOf("hr", "dsd"), pick(SmartRule(genres = setOf("Jazz"))))
        assertEquals(listOf("hr", "hr2"), pick(SmartRule(yearFrom = 2000)))
        assertEquals(listOf("cd"), pick(SmartRule(yearTo = 2000)))
        assertEquals(listOf("hr"), pick(SmartRule(addedDays = 7)))
        assertEquals(2, pick(SmartRule(limit = 2)).size)
    }

    @Test fun jsonRoundTrip() {
        val r = SmartRule(1, 2, 30, 7, setOf("Jazz", ""), 1990, 2000, 1, 50)
        assertEquals(r, SmartRule.fromJson(r.toJson()))
        assertEquals(null, SmartRule.fromJson("not json"))
    }
}
