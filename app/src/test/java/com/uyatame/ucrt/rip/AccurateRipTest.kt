package com.uyatame.ucrt.rip

import com.uyatame.ucrt.usb.TocTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** AccurateRip: ディスクの ID・データベースの返事の読み方・チェックサム・照合・ドライブ一覧 */
class AccurateRipTest {
    /** エンハンスド CD(音楽 12 曲 + データ 1)。値は EAC の問い合わせと freedb で確かめられているもの(whipper のテストと同じ) */
    private val ladyhawke: Pair<List<TocTrack>, Int> = run {
        val starts = listOf(0, 15537, 31691, 50866, 66466, 81202, 99409, 115920, 133093, 149847, 161560, 177682, 207106)
        val tracks = starts.mapIndexed { i, st ->
            val audio = i < 12
            val end = when {
                i == 11 -> starts[12] - 11400
                i < 12 -> starts[i + 1]
                else -> 210385
            }
            TocTrack(i + 1, st, end, audio)
        }
        tracks to 210385
    }

    @Test fun discIdAndPathMatchEac() {
        val (t, lo) = ladyhawke
        val id = AccurateRip.discId(t, lo)!!
        assertEquals("0013bd5a", AccurateRip.hex8(id.id1))
        assertEquals("00b8d489", AccurateRip.hex8(id.id2))
        assertEquals("c60af50d", AccurateRip.hex8(id.cddb))
        assertEquals(12, id.audioCount)
        assertEquals("a/5/d/dBAR-012-0013bd5a-00b8d489-c60af50d.bin", id.path)
    }

    private fun bytes(hex: String) = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    /** whipper のテストに入っている、本物の返事(2 曲・2 件) */
    private val dbar = bytes(
        "021cf20000f87e0200021002050c05c74f28a4f8973b142ef3c19cde0055dc" +
            "021cf20000f87e02000210020507abf977dc0000000007c3d297dd00000000",
    )

    @Test fun parsesDatabaseResponse() {
        val e = AccurateRip.parse(dbar)
        assertEquals(2, e.size)
        assertEquals(2, e[0].trackCount)
        assertEquals(12, e[0].confidences[0]); assertEquals(20, e[0].confidences[1])
        assertEquals("284fc705", AccurateRip.hex8(e[0].crcs[0])); assertEquals("9cc1f32e", AccurateRip.hex8(e[0].crcs[1]))
        assertEquals(7, e[1].confidences[0]); assertEquals(7, e[1].confidences[1])
        assertEquals("dc77f9ab", AccurateRip.hex8(e[1].crcs[0])); assertEquals("dd97d2c3", AccurateRip.hex8(e[1].crcs[1]))
    }

    @Test fun matchPicksBestConfidenceAndVersion() {
        val e = AccurateRip.parse(dbar)
        // 1 曲目: v1 が 1 件目(信頼度 12)と一致
        val m1 = AccurateRip.match(e, 0, 0x284fc705L, 0x11111111L)
        assertTrue(m1.matched); assertEquals(1, m1.version); assertEquals(12, m1.confidence); assertEquals(19, m1.totalConfidence)
        // 2 曲目: v2 が 2 件目(信頼度 7)と一致
        val m2 = AccurateRip.match(e, 1, 0x22222222L, 0xdd97d2c3L)
        assertTrue(m2.matched); assertEquals(2, m2.version); assertEquals(7, m2.confidence)
        // 一致しない: データベースの最大の信頼度を返す
        val m3 = AccurateRip.match(e, 1, 1L, 2L)
        assertFalse(m3.matched); assertEquals(20, m3.confidence); assertEquals(27, m3.totalConfidence)
        // 範囲外の曲
        assertFalse(AccurateRip.match(e, 5, 1L, 2L).matched)
    }

    @Test fun brokenResponseIsReadUpToTheBreak() {
        assertEquals(1, AccurateRip.parse(dbar.copyOf(31 + 10)).size)
        assertEquals(0, AccurateRip.parse(ByteArray(5)).size)
    }

    /** 試しの音(決まった並びの 32 bit の値)。期待値は accuraterip-checksum の計算をそのまま写したもので求めた */
    private fun testAudio(frames: Int): ByteArray {
        val out = ByteArray(frames * 4)
        var x = 12345L
        for (i in 0 until frames) {
            x = (x * 1103515245L + 12345L) and 0x7fffffffL
            val v = (x and 0xffffffffL) xor ((x shl 7) and 0xffffffffL)
            for (k in 0 until 4) out[i * 4 + k] = (v shr (8 * k)).toByte()
        }
        return out
    }

    private fun sums(a: ByteArray, first: Boolean, last: Boolean, chunk: Int): Pair<String, String> {
        val c = AccurateRip.Checksum((a.size / 4).toLong(), first, last)
        var p = 0
        while (p < a.size) {
            val n = minOf(chunk, a.size - p)
            c.update(a, p, n)
            p += n
        }
        return AccurateRip.hex8(c.v1Sum) to AccurateRip.hex8(c.v2Sum)
    }

    @Test fun checksumsMatchReference() {
        val a = testAudio(588 * 20)
        // 書き込みの切れ目が 4 バイトの区切りでなくても同じ
        for (chunk in listOf(2352 * 13, 7, 4, 1)) {
            assertEquals("ebcd2190" to "eddccb38", sums(a, false, false, chunk))
            assertEquals("794a1d00" to "7b392a7e", sums(a, true, false, chunk))
            assertEquals("fdde5ce4" to "ff06055a", sums(a, false, true, chunk))
            assertEquals("8b5b5854" to "8c6264a0", sums(a, true, true, chunk))
        }
    }

    @Test fun verifySinkPassesAudioThroughAndMeasures() {
        val a = testAudio(588 * 20)
        val got = java.io.ByteArrayOutputStream()
        val inner = object : AudioSink {
            override fun write(buf: ByteArray, off: Int, len: Int) = got.write(buf, off, len)
            override fun finish() {}
        }
        val v = VerifySink(inner, 588L * 20, first = false, last = false)
        var p = 0
        while (p < a.size) { val n = minOf(1001, a.size - p); v.write(a, p, n); p += n }
        assertTrue(a.contentEquals(got.toByteArray()))
        assertEquals("8e85842e", AccurateRip.hex8(v.crc32))
        assertEquals("ebcd2190", AccurateRip.hex8(v.ar.v1Sum))
        assertTrue(v.peak > 0.9)
    }

    private fun driveTable(vararg rows: Pair<Int, String>): ByteArray {
        val out = ByteArray(rows.size * 69)
        rows.forEachIndexed { i, (off, name) ->
            val p = i * 69
            out[p] = (off and 0xFF).toByte()
            out[p + 1] = ((off shr 8) and 0xFF).toByte()
            val n = name.toByteArray(Charsets.US_ASCII)
            System.arraycopy(n, 0, out, p + 2, minOf(n.size, 33))
        }
        return out
    }

    @Test fun findsDriveOffset() {
        val t = driveTable(6 to "PLEXTOR - DVDR   PX-716A", -472 to "LG Electronics - DVD RAM GH24NSD1", 667 to "ASUS - DRW-24D5MT", 6 to "HL-DT-ST - DVD RAM GH24NSD1")
        assertEquals(6, AccurateRip.findDriveOffset(t, "PLEXTOR", "DVDR   PX-716A"))
        assertEquals(667, AccurateRip.findDriveOffset(t, "asus", "DRW-24D5MT"))
        // メーカー名が違っても、型番が 1 件だけ一致すれば使う
        assertEquals(667, AccurateRip.findDriveOffset(t, "ASUSTeK", "DRW-24D5MT"))
        // 型番が 2 件に一致するときは決めない
        assertNull(AccurateRip.findDriveOffset(t, "Generic", "DVD RAM GH24NSD1"))
        assertEquals(-472, AccurateRip.findDriveOffset(t, "LG Electronics", "DVD RAM GH24NSD1"))
        assertNull(AccurateRip.findDriveOffset(t, "Unknown", "Drive"))
    }
}
