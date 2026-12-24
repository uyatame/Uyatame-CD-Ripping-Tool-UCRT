package com.uyatame.ucrt.player

import com.uyatame.ucrt.rip.Id3Tags
import com.uyatame.ucrt.player.dsd.DsdTags
import com.uyatame.ucrt.tags.TagExtra
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 見直しで直した、数値と形式の細かいところ */
class ReviewFixTest {
    private class Bits {
        val out = ByteArrayOutputStream()
        private var cur = 0
        private var n = 0
        fun put(v: Long, bits: Int) {
            for (i in bits - 1 downTo 0) {
                cur = (cur shl 1) or ((v shr i) and 1L).toInt()
                if (++n == 8) { out.write(cur); cur = 0; n = 0 }
            }
        }
        fun align() { while (n != 0) put(0, 1) }
    }

    private fun crc8(b: ByteArray): Int {
        var c = 0
        for (x in b) { c = c xor (x.toInt() and 0xFF); repeat(8) { c = if (c and 0x80 != 0) ((c shl 1) xor 7) and 0xFF else (c shl 1) and 0xFF } }
        return c
    }

    /** 32 bit・圧縮なし(verbatim)のステレオの FLAC を作る。assign: 8 = 左/差、9 = 差/右、10 = 中/差 */
    private fun flac32(l: IntArray, r: IntArray, assign: Int): ByteArray {
        val b = Bits()
        b.put(0x664C6143, 32); b.put(1, 1); b.put(0, 7); b.put(34, 24)
        b.put(l.size.toLong(), 16); b.put(l.size.toLong(), 16); b.put(0, 24); b.put(0, 24)
        b.put(44100, 20); b.put(1, 3); b.put(31, 5); b.put(l.size.toLong(), 36); b.put(0, 64); b.put(0, 64)
        val h = Bits()
        h.put(0xFFF8, 16); h.put(6, 4); h.put(9, 4); h.put(assign.toLong(), 4); h.put(7, 3); h.put(0, 1); h.put(0, 8); h.put(l.size - 1L, 8)
        val hb = h.out.toByteArray()
        for (x in hb) b.put(x.toLong() and 0xFF, 8)
        b.put(crc8(hb).toLong(), 8)
        fun sub(bps: Int, v: (Int) -> Long) { b.put(0, 1); b.put(1, 6); b.put(0, 1); for (i in l.indices) b.put(v(i), bps) }
        val side = { i: Int -> l[i].toLong() - r[i] }
        when (assign) {
            8 -> { sub(32) { l[it].toLong() }; sub(33, side) }
            9 -> { sub(33, side); sub(32) { r[it].toLong() } }
            else -> { sub(32) { (l[it].toLong() + r[it]) shr 1 }; sub(33, side) }
        }
        b.align(); b.put(0, 16)
        return b.out.toByteArray()
    }

    @Test fun flac32BitSideNeeds33Bits() {
        val l = intArrayOf(Int.MAX_VALUE, Int.MIN_VALUE, 0, 1, -1, 2_000_000_001, -2_000_000_001, 12345)
        val r = intArrayOf(Int.MIN_VALUE, Int.MAX_VALUE, 0, -1, 1, -2_000_000_000, 2_000_000_000, 12346)
        for (a in 8..10) {
            val f = flac32(l, r, a)
            val d = FlacDecoder(object : RandomInput {
                override val size = f.size.toLong()
                override fun read(pos: Long, b: ByteArray, off: Int, len: Int): Int {
                    val n = minOf(len.toLong(), size - pos).toInt()
                    if (n <= 0) return -1
                    System.arraycopy(f, pos.toInt(), b, off, n)
                    return n
                }
            })
            d.open()
            assertTrue("assign $a", d.decodeNext())
            assertArrayEquals("left, assign $a", l, d.samples[0].copyOf(d.blockSize))
            assertArrayEquals("right, assign $a", r, d.samples[1].copyOf(d.blockSize))
        }
    }

    @Test fun unsignedCompare() {
        assertTrue(ultCompat(1, 2)); assertFalse(ultCompat(2, 1)); assertFalse(ultCompat(5, 5))
        assertTrue(ultCompat(1, -1)); assertFalse(ultCompat(-1, 1)); assertTrue(ultCompat(Int.MAX_VALUE, Int.MIN_VALUE))
    }

    @Test fun channelSides() {
        fun row(ch: Int) = (0 until ch).map { ChannelLayout.side(it, ch) }
        assertEquals(listOf(1, 2, 1, 2), row(4))
        assertEquals(listOf(1, 2, 3, 1, 2), row(5))
        assertEquals(listOf(1, 2, 3, 0, 1, 2), row(6))
        assertEquals(listOf(1, 2, 3, 0, 3, 1, 2), row(7))
        assertEquals(listOf(1, 2, 3, 0, 1, 2, 1, 2), row(8))
    }

    /** DSF のタグを書き換えても、音とほかのタグ(ジャンル・歌詞・自作の項目)が残る */
    @Test fun dsfKeepsAudioAndOtherFrames() {
        fun frame(id: String, body: ByteArray) = id.toByteArray() + ByteBuffer.allocate(4).putInt(body.size).array() + byteArrayOf(0, 0) + body
        fun text(s: String) = byteArrayOf(0) + s.toByteArray(Charsets.ISO_8859_1)
        val frames = frame("TIT2", text("old title")) + frame("TCON", text("Jazz")) + frame("TXXX", text("MOOD\u0000Calm"))
        val n = frames.size
        val id3 = "ID3".toByteArray() + byteArrayOf(3, 0, 0, (n shr 21 and 127).toByte(), (n shr 14 and 127).toByte(), (n shr 7 and 127).toByte(), (n and 127).toByte()) + frames
        val audio = ByteArray(8192) { (it * 7).toByte() }
        val dataEnd = 28 + 52 + 12 + audio.size
        val b = ByteBuffer.allocate(dataEnd + id3.size).order(ByteOrder.LITTLE_ENDIAN)
        b.put("DSD ".toByteArray()).putLong(28).putLong(b.capacity().toLong()).putLong(dataEnd.toLong())
        b.put("fmt ".toByteArray()).putLong(52).position(80)
        b.put("data".toByteArray()).putLong(12L + audio.size).put(audio).put(id3)
        val f = File.createTempFile("ucrt", ".dsf")
        try {
            f.writeBytes(b.array())
            RandomAccessFile(f, "rw").use { a -> RandomAccessFile(f, "r").use { r -> DsdTags.writeTo(r.channel, a.channel, Id3Tags("new title", "a", "b", "a", "", 1, 0, 1, 1), null, TagExtra()) } }
            val o = f.readBytes()
            assertArrayEquals(audio, o.copyOfRange(dataEnd - audio.size, dataEnd))
            val tag = String(o, dataEnd, o.size - dataEnd, Charsets.ISO_8859_1)
            for (s in listOf("TCON", "Jazz", "TXXX", "MOOD\u0000Calm")) assertTrue(s, tag.contains(s))
            assertFalse(tag.contains("old title"))
            assertEquals(o.size.toLong(), ByteBuffer.wrap(o).order(ByteOrder.LITTLE_ENDIAN).getLong(12))
        } finally { f.delete() }
    }
}
