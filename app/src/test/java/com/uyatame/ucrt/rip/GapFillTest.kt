package com.uyatame.ucrt.rip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

class GapFillTest {
    private fun music(frames: Int): ShortArray {
        // 和音(いくつかの正弦波の重なり)。左右で少し違う
        val out = ShortArray(frames * 2)
        for (i in 0 until frames) {
            val t = i / 44100.0
            val l = 6000 * Math.sin(2 * Math.PI * 440 * t) + 3000 * Math.sin(2 * Math.PI * 660 * t + 0.3) + 1500 * Math.sin(2 * Math.PI * 1320 * t)
            val r = 5000 * Math.sin(2 * Math.PI * 330 * t + 1.0) + 2500 * Math.sin(2 * Math.PI * 990 * t)
            out[i * 2] = l.toInt().toShort()
            out[i * 2 + 1] = r.toInt().toShort()
        }
        return out
    }

    private fun rms(a: ShortArray, b: ShortArray): Double {
        var s = 0.0
        for (i in a.indices) { val d = (a[i] - b[i]).toDouble(); s += d * d }
        return Math.sqrt(s / a.size)
    }

    @Test
    fun fillsShortGapCloseToOriginal() {
        val pcm = music(3000)
        val gapAt = 1400
        val len = 200 // 約 4.5 ms
        val truth = pcm.copyOfRange(gapAt * 2, (gapAt + len) * 2)
        val broken = pcm.copyOf()
        for (i in gapAt * 2 until (gapAt + len) * 2) broken[i] = 0
        val filled = GapFill.fill(broken, gapAt, len)
        val zeroErr = rms(ShortArray(truth.size), truth)
        val err = rms(filled, truth)
        // 補った音は、元の音にずっと近い(無音のままの 1/20 より小さい誤差)
        assertTrue("err=$err zero=$zeroErr", err < zeroErr / 20)
    }

    @Test
    fun fallsBackToLineNearEdges() {
        val pcm = ShortArray(40 * 2) { 1000 }
        val f = GapFill.fill(pcm, 5, 10)
        assertEquals(20, f.size)
        assertTrue(f.all { it.toInt() == 1000 })
    }

    @Test
    fun spansFromC2MaskAndWholeSector() {
        // セクター 100 の 8〜15 バイト目(フレーム 2〜3)だけ C2 の印、セクター 102 は印なし(全体)
        val mask = ByteArray(294)
        mask[1] = 0xFF.toByte() // バイト 8..15
        val start = 100L * 2352
        val spans = GapFill.spansFromSectors(listOf(100 to mask, 102 to null), start, 10L * 2352)
        assertEquals(2, spans.size)
        assertEquals(2L, spans[0].start)
        assertEquals(4L, spans[0].end)
        assertEquals(2L * 588, spans[1].start)
        assertEquals(3L * 588, spans[1].end)
        val (ok, long) = GapFill.split(spans)
        assertEquals(1, ok.size)
        assertEquals(1, long.size) // セクター全体(13 ms)は長すぎる
    }

    @Test
    fun mergesNearbyGaps() {
        val m = GapFill.merge(listOf(GapFill.Span(10, 12), GapFill.Span(20, 22), GapFill.Span(100, 101)))
        assertEquals(2, m.size)
        assertEquals(10L, m[0].start)
        assertEquals(22L, m[0].end)
    }

    @Test
    fun replayWritesFilledValuesInPlace() {
        val pcm = music(4000)
        val gap = GapFill.Span(1500, 1600)
        val broken = pcm.copyOf()
        for (i in (gap.start * 2).toInt() until (gap.end * 2).toInt()) broken[i] = 0
        val raw = File.createTempFile("gap", ".pcm")
        try {
            raw.writeBytes(ByteArray(broken.size * 2) { i -> val v = broken[i / 2].toInt(); (if (i % 2 == 0) v else v shr 8).toByte() })
            val fills = GapFill.compute(raw, listOf(gap))
            val out = ByteArrayOutputStream()
            val sink = object : AudioSink {
                override fun write(buf: ByteArray, off: Int, len: Int) = out.write(buf, off, len)
                override fun finish() {}
                override fun abort() {}
            }
            GapFill.replay(raw, fills, sink, {}, {})
            val b = out.toByteArray()
            assertEquals(raw.length(), b.size.toLong())
            val res = ShortArray(b.size / 2) { ((b[it * 2].toInt() and 0xFF) or (b[it * 2 + 1].toInt() shl 8)).toShort() }
            // 欠けの外は元のまま、欠けの中は補った値
            assertEquals(broken[100], res[100])
            val truth = pcm.copyOfRange((gap.start * 2).toInt(), (gap.end * 2).toInt())
            val got = res.copyOfRange((gap.start * 2).toInt(), (gap.end * 2).toInt())
            assertTrue(rms(got, truth) < rms(ShortArray(truth.size), truth) / 20)
        } finally {
            raw.delete()
        }
    }

    @Test
    fun logAndCueMentionInterpolation() {
        val base = RipLog.Track(1, "01.flac", "T", "A", 0, 1000, 0x1234, 0.5, 1, 2, null, 3, listOf(10), 0)
        val t = base.interpolatedFrom(base, listOf(GapFill.Span(44100, 44110)), 1)
        val d = RipLog.Disc(
            "1.0", "date", "drive", 0, "manual", "Max", true, true, 5, "FLAC", "Album", "Artist",
            listOf(t), null, 3, 1000,
        )
        val log = RipLog.log(d)
        assertTrue(log.contains("Interpolated    : 1 gap(s)"))
        assertTrue(log.contains("0:01.000"))
        assertTrue(log.contains("Not interpolated: 1 gap(s)"))
        assertTrue(log.contains("Errors          : 3 sector(s)"))
        val cue = RipLog.cue(d, null)
        assertTrue(cue.contains("REM UCRT_INTERPOLATED"))
    }
}
