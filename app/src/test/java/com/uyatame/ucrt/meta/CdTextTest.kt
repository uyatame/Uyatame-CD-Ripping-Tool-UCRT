package com.uyatame.ucrt.meta

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/** CD-TEXT の読み方(1 バイト・2 バイトの文字、TAB、CRC)と、ISRC・MCN の形 */
class CdTextTest {
    private var seq = 0

    /** 1 種類の文字列の並び(トラック 0 から)を、18 バイトのパックにする */
    private fun packs(out: ByteArrayOutputStream, type: Int, strings: List<ByteArray>, dbcc: Boolean, block: Int = 0, corruptFirst: Boolean = false) {
        val term = if (dbcc) byteArrayOf(0, 0) else byteArrayOf(0)
        val body = ByteArrayOutputStream()
        strings.forEach { body.write(it); body.write(term) }
        val all = body.toByteArray()
        val n = (all.size + 11) / 12
        for (k in 0 until n) {
            val p = ByteArray(18)
            p[0] = type.toByte()
            p[1] = if (k == 0) 0 else 0 // 最初のパックのトラック番号だけを使う
            p[2] = (seq++).toByte()
            p[3] = ((if (dbcc) 0x80 else 0) or (block shl 4)).toByte()
            System.arraycopy(all, k * 12, p, 4, minOf(12, all.size - k * 12))
            val c = CdText.crc(p, 0, 16) xor 0xFFFF
            p[16] = (c shr 8).toByte(); p[17] = c.toByte()
            if (corruptFirst && k == 0) p[5] = (p[5] + 1).toByte()
            out.write(p)
        }
    }

    private fun sizeInfo(out: ByteArrayOutputStream, charset: Int, block: Int = 0) {
        val p = ByteArray(18)
        p[0] = 0x8F.toByte(); p[1] = 0; p[2] = (seq++).toByte(); p[3] = (block shl 4).toByte()
        p[4] = charset.toByte(); p[5] = 1; p[6] = 3
        val c = CdText.crc(p, 0, 16) xor 0xFFFF
        p[16] = (c shr 8).toByte(); p[17] = c.toByte()
        out.write(p)
    }

    private fun response(body: ByteArrayOutputStream): ByteArray {
        val b = body.toByteArray()
        val len = b.size + 2
        return byteArrayOf((len shr 8).toByte(), len.toByte(), 0, 0) + b
    }

    private fun a(s: String) = s.toByteArray(Charsets.ISO_8859_1)
    private fun sj(s: String) = s.toByteArray(charset("Shift_JIS"))

    @Test fun readsAsciiTitlesAndRepeatsWithTab() {
        val o = ByteArrayOutputStream()
        packs(o, 0x80, listOf(a("Album"), a("First Song"), a("Second"), a("Third one")), dbcc = false)
        packs(o, 0x81, listOf(a("The Band"), a("The Band"), a("\t"), a("Guest")), dbcc = false)
        sizeInfo(o, 0x00)
        val t = CdText.parse(response(o))!!
        assertEquals("Album", t.albumTitle)
        assertEquals("The Band", t.albumPerformer)
        assertEquals(mapOf(1 to "First Song", 2 to "Second", 3 to "Third one"), t.titles)
        // TAB は前と同じ
        assertEquals("The Band", t.performers[2])
        assertEquals("Guest", t.performers[3])
    }

    @Test fun readsShiftJisDoubleByte() {
        val o = ByteArrayOutputStream()
        packs(o, 0x80, listOf(sj("アルバム"), sj("一曲目"), sj("Ｂ面の曲"), sj("3曲目 Live")), dbcc = true)
        packs(o, 0x81, listOf(sj("歌手"), sj("歌手"), byteArrayOf(9, 9), sj("ゲスト")), dbcc = true)
        sizeInfo(o, 0x80)
        val t = CdText.parse(response(o))!!
        assertEquals("アルバム", t.albumTitle)
        assertEquals("一曲目", t.titles[1])
        assertEquals("Ｂ面の曲", t.titles[2])
        // 2 バイトの中に 1 バイトの文字(数字・英字)が混ざっていても区切りを間違えない
        assertEquals("3曲目 Live", t.titles[3])
        assertEquals("歌手", t.performers[2])
        assertEquals("ゲスト", t.performers[3])
    }

    @Test fun skipsPacksWithBadCrcAndUsesFirstBlock() {
        val o = ByteArrayOutputStream()
        packs(o, 0x80, listOf(a("English"), a("Song")), dbcc = false, block = 0)
        packs(o, 0x80, listOf(sj("日本語"), sj("曲")), dbcc = true, block = 1)
        sizeInfo(o, 0x00, block = 0)
        val t = CdText.parse(response(o))!!
        assertEquals("English", t.albumTitle)
        // 壊れたパックは捨てる(1 パックしかないので、曲名ごと無くなる)
        val o2 = ByteArrayOutputStream()
        packs(o2, 0x80, listOf(a("Short"), a("A")), dbcc = false, corruptFirst = true)
        assertNull(CdText.parse(response(o2)))
    }

    @Test fun emptyOrTooShortIsNull() {
        assertNull(CdText.parse(ByteArray(0)))
        assertNull(CdText.parse(byteArrayOf(0, 2, 0, 0)))
    }

    @Test fun validatesIsrcAndMcn() {
        assertEquals("JPA123456789", DiscCodes.isrc("jpa123456789"))
        assertEquals("USRC17607839", DiscCodes.isrc("US-RC1-76-07839"))
        assertNull(DiscCodes.isrc("JPA120000000"))
        assertNull(DiscCodes.isrc("12345"))
        assertNull(DiscCodes.isrc(null))
        assertEquals("4988001234567", DiscCodes.mcn("4988001234567"))
        assertNull(DiscCodes.mcn("0000000000000"))
        assertNull(DiscCodes.mcn("498800123456"))
        assertFalse(DiscCodes.mcn("49880012345AB") != null)
        assertTrue(DiscCodes.isrc("GBAYE0601498") != null)
    }
}
