package com.uyatame.ucrt.rip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 取り込みログの読み戻し(書く側の RipLog と形が合っていること) */
class RipLogReaderTest {
    private fun log(arState: Int = 0, ctdb: String = ""): String = RipLog.log(
        RipLog.Disc(
            appVersion = "0.11.0", date = "2026-12-29 12:00:00 +0900", drive = "X", offsetSamples = 6, offsetSource = "list", speed = "max",
            secure = true, c2 = false, retries = 5, format = "FLAC", album = "Al", artist = "Ar",
            tracks = listOf(
                RipLog.Track(1, "01 - A.flac", "A", "Ar", 0, 15000, 1L, 0.5, 2L, 3L, AccurateRip.Match(true, 2, 12, 19), 0, emptyList(), 3),
                RipLog.Track(2, "02 - B.flac", "B", "Ar", 15000, 30000, 1L, 0.5, 2L, 3L, null, 2, listOf(15075), 3),
            ),
            discId = null, arState = arState, leadOut = 30000, mcn = "", cdText = false,
        ),
    ) + (if (ctdb.isEmpty()) "" else "CTDB: $ctdb\r\n")

    @Test fun readsEachTrack() {
        val t = log()
        val a = RipLogReader.find(t, "01 - A.flac")!!
        assertEquals(RipLogReader.Ar.MATCH, a.ar)
        assertEquals(RipLogReader.Verdict.GOOD, a.verdict)
        val b = RipLogReader.find(t, "02 - B.flac")!!
        assertEquals(RipLogReader.Verdict.BAD, b.verdict)
        assertNull(RipLogReader.find(t, "03 - C.flac"))
    }

    @Test fun discNotInDatabaseIsNotAMismatch() {
        val r = RipLogReader.find(log(arState = 1), "01 - A.flac")!!
        assertEquals(RipLogReader.Ar.NOT_FOUND, r.ar)
        assertEquals(RipLogReader.Verdict.UNKNOWN, r.verdict)
    }

    @Test fun ctdbStates() {
        fun c(s: String) = RipLogReader.find(log(1, s), "01 - A.flac")!!.ctdb
        assertEquals(RipLogReader.Ctdb.VERIFIED, c("verified, confidence 5 of 6"))
        assertEquals(RipLogReader.Ctdb.REPAIRED, c("differs in 12 samples, repaired 1 track(s)"))
        assertEquals(RipLogReader.Ctdb.MISMATCH, c("differs in 12 samples, repairable but the audio was not kept"))
        assertEquals(RipLogReader.Ctdb.MISMATCH, c("differs, could not be repaired (x)"))
        assertEquals(RipLogReader.Ctdb.NOT_FOUND, c("disc not present in database"))
        assertEquals(RipLogReader.Ctdb.NOT_CHECKED, c("could not connect to database"))
    }

    @Test fun laterEntryOfTheSameNameWins() {
        val one = "Track 1\r\n  File : a.flac\r\n  Errors : 2 sector(s)\r\n  Interpolated : 1\r\n  AccurateRip : NOT matched (x)\r\n"
        val two = "Track 1\r\n  File : a.flac\r\n  Errors : none\r\n  AccurateRip : Accurately ripped (v2, confidence 3/3)\r\n"
        assertEquals(RipLogReader.Verdict.GOOD, RipLogReader.find("UCRT 0.11.0 rip log\r\n" + one + two, "a.flac")!!.verdict)
    }

    /** つなげたログでは、CTDB などのディスク全体の結果を、ほかのログと混ぜない */
    @Test fun joinedLogsDoNotMix() {
        val a = "01 - A.flac"
        val ok = "verified, confidence 5 of 6"
        // 前のログだけ CTDB で照合できていても、後のログの曲は照合済みにしない
        val r = RipLogReader.find(log(1, ok) + log(1), a)!!
        assertEquals(RipLogReader.Ctdb.NOT_CHECKED, r.ctdb)
        assertEquals(RipLogReader.Verdict.UNKNOWN, r.verdict)
        assertEquals(RipLogReader.Ctdb.VERIFIED, RipLogReader.find(log(1) + log(1, ok), a)!!.ctdb)
        // 後のログに無い曲は、前のログの結果のまま
        val other = "UCRT 0.11.0 rip log\r\nTrack 1\r\n  File : z.flac\r\nCTDB: differs in 12 samples\r\n"
        assertEquals(RipLogReader.Ctdb.VERIFIED, RipLogReader.find(log(1, ok) + other, a)!!.ctdb)
    }

    @Test fun otherLogsAreIgnored() {
        assertNull(RipLogReader.find("Exact Audio Copy V1.6\r\n  File : 01 - A.flac\r\n", "01 - A.flac"))
        assertNull(RipLogReader.find("", "x"))
    }
}
