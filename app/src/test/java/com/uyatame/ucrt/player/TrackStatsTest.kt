package com.uyatame.ucrt.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin

/** DR・トゥルーピークの測定と、聴き比べの倍率 */
class TrackStatsTest {
    private fun sine(rate: Int, sec: Double, hz: Double, amp: (Int) -> Double, phase: Double = 0.0): FloatArray {
        val n = (rate * sec).toInt()
        return FloatArray(n * 2) { val i = it / 2; (amp(i) * sin(2 * PI * hz * i / rate + phase)).toFloat() }
    }

    @Test fun steadySineHasNoDynamicRange() {
        val b = sine(44100, 30.0, 1000.0, { 0.5 })
        val m = DrMeter(44100, 2)
        // 途中で区切って渡しても同じになる
        var p = 0
        while (p < b.size / 2) { val n = minOf(1777, b.size / 2 - p); m.feed(b.copyOfRange(p * 2, (p + n) * 2), n); p += n }
        assertEquals(0, m.result())
    }

    @Test fun peaksAboveQuietMusicGiveHighDr() {
        val rate = 44100
        // ふだんは -20dB、3 秒ごとに短い 0dB の音
        val b = sine(rate, 60.0, 1000.0, { if (it % (rate * 3) < 200) 1.0 else 0.1 })
        val m = DrMeter(rate, 2)
        m.feed(b, b.size / 2)
        val dr = m.result()!!
        assertTrue("DR $dr", dr in 17..20)
    }

    @Test fun silenceAndShortTracksAreUnknown() {
        val m = DrMeter(44100, 2)
        m.feed(FloatArray(44100 * 2 * 20), 44100 * 20)
        assertNull(m.result())
        val s = DrMeter(44100, 2)
        val b = sine(44100, 3.0, 1000.0, { 0.5 })
        s.feed(b, b.size / 2)
        assertNull(s.result())
    }

    @Test fun truePeakFindsTheTopBetweenSamples() {
        // 周波数が標本化の 1/4 で、位相が 45 度ずれた正弦波: 標本の値は本当の山より 3dB 低い
        val rate = 48000
        val b = sine(rate, 1.0, rate / 4.0, { 0.5 }, PI / 4)
        val m = TruePeakMeter(rate, 2)
        m.feed(b, b.size / 2)
        val db = 20 * log10(m.peak.toDouble())
        assertTrue("$db", db in -6.4..-5.6)
    }

    @Test fun truePeakAt192kUsesSamples() {
        val m = TruePeakMeter(192000, 1)
        m.feed(floatArrayOf(0.1f, -0.7f, Float.NaN, 0.2f), 4)
        assertEquals(0.7f, m.peak, 1e-6f)
    }

    @Test fun valuesThatCannotBeSavedBecomeUnknown() {
        assertEquals(TrackStats(null, null, 5), TrackStats(Float.NaN, Float.POSITIVE_INFINITY, 5).clean())
        assertEquals(TrackStats(-14f, -0.5f, null), TrackStats(-14f, -0.5f, null).clean())
        // (おかしな値が混ざっても、止まらない)
        TrackStatsStore.put("x", 1, TrackStats(Float.NaN, Float.NEGATIVE_INFINITY, 1))
        assertEquals(TrackStats(null, null, 1), TrackStatsStore.get("x", 1))
        assertNull(TrackStatsStore.get("x", 2))
    }

    @Test fun trimWorksEvenWithoutReplayGain() {
        val was = ReplayGain.mode
        try {
            ReplayGain.mode = 0
            assertEquals(0.5f, ReplayGain.linear(RgInfo(trackGain = -6f, trim = 0.5f)), 1e-6f)
            assertEquals(1f, ReplayGain.linear(RgInfo(trackGain = -6f)), 0f)
            assertEquals(1f, ReplayGain.linear(null), 0f)
        } finally { ReplayGain.mode = was }
    }
}
