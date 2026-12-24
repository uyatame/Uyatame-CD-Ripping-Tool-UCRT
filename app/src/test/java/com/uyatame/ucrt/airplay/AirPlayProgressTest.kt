package com.uyatame.ucrt.airplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AirPlayProgressTest {
    @Test
    fun parsesStartCurrentEnd() {
        val p = AirPlayBridge.Progress.parse("progress: 1000/45100/1000\r\n".replace("1000\r", "${1000 + 44100 * 180}\r"))!!
        assertEquals(1000L, p.positionMs)
        assertEquals(180_000L, p.durationMs)
    }

    @Test
    fun handlesRtpWrap() {
        val start = 0xFFFFFFFFL - 44100
        val p = AirPlayBridge.Progress.parse("progress: $start/${44100L * 2 - 44101}/${44100L * 10 - 44101}")!!
        assertEquals(2000L, p.positionMs)
        assertEquals(10_000L, p.durationMs)
    }

    @Test
    fun rejectsBrokenText() {
        assertNull(AirPlayBridge.Progress.parse("volume: -10"))
        assertNull(AirPlayBridge.Progress.parse("progress: 1/2"))
        assertNull(AirPlayBridge.Progress.parse("progress: 5/5/5"))
    }

    @Test
    fun currentBeforeStartMeansZero() {
        val p = AirPlayBridge.Progress.parse("progress: 100000/99000/541000")!!
        assertEquals(0L, p.positionMs)
        assertEquals(10_000L, p.durationMs)
    }
}
