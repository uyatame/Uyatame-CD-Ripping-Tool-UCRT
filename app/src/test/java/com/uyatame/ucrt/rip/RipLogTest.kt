package com.uyatame.ucrt.rip

import org.junit.Assert.assertTrue
import org.junit.Test

/** 取り込みの記録と CUE シートの中身 */
class RipLogTest {
    private fun disc(arState: Int, match: AccurateRip.Match?) = RipLog.Disc(
        appVersion = "0.9.0.test0.8.0", date = "2026-12-13 12:00:00 +0900", drive = "ASUS DRW-24D5MT",
        offsetSamples = 6, offsetSource = "AccurateRip drive list", speed = "max", secure = true, c2 = false, retries = 5,
        format = "FLAC", album = "Album \"X\"", artist = "Artist",
        tracks = listOf(
            RipLog.Track(1, "01 - A.flac", "A", "Artist", 0, 15000, 0x1234ABCDL, 0.5, 0x11L, 0x22L, match, 0, emptyList(), 3, isrc = "JPA123456789"),
            RipLog.Track(2, "02 - B.flac", "B", "Artist", 15000, 30000, 0L, 1.0, 0x33L, 0x44L, null, 2, listOf(15075, 15076), 5),
        ),
        discId = null, arState = arState, leadOut = 30000, mcn = "4988001234567", cdText = true,
    )

    @Test fun logShowsSettingsResultsAndErrors() {
        val t = RipLog.log(disc(0, AccurateRip.Match(true, 2, 12, 19)))
        assertTrue(t.contains("Read offset        : +6 (AccurateRip drive list)"))
        assertTrue(t.contains("Read mode          : Secure"))
        assertTrue(t.contains("Copy CRC        : 1234ABCD"))
        assertTrue(t.contains("Accurately ripped (v2, confidence 12/19)"))
        assertTrue(t.contains("Errors          : 2 sector(s)"))
        // エラーの位置は曲の頭からの時間(1 秒 = 75 セクター)
        assertTrue(t.contains("Suspicious at   : 0:01.00, 0:01.01"))
        assertTrue(t.contains("AccurateRip summary: 1 of 1 track(s) accurately ripped"))
        assertTrue(t.contains("There were errors in 1 track(s)"))
        assertTrue(t.contains("MCN (barcode): 4988001234567"))
        assertTrue(t.contains("CD-TEXT: yes"))
        assertTrue(t.contains("ISRC            : JPA123456789"))
    }

    @Test fun logSaysWhenDiscIsNotInDatabase() {
        val t = RipLog.log(disc(1, null))
        assertTrue(t.contains("disc not present in database"))
    }

    @Test fun cueListsEachFile() {
        val c = RipLog.cue(disc(3, null), 0xc60af50dL)
        assertTrue(c.contains("REM DISCID C60AF50D"))
        assertTrue(c.contains("TITLE \"Album 'X'\""))
        assertTrue(c.contains("FILE \"02 - B.flac\" WAVE\r\n  TRACK 02 AUDIO"))
        assertTrue(c.contains("INDEX 01 00:00:00"))
        assertTrue(c.contains("CATALOG 4988001234567"))
        assertTrue(c.contains("    ISRC JPA123456789\r\n    INDEX 01"))
    }
}
