package com.uyatame.ucrt

import com.uyatame.ucrt.convert.Dsre
import com.uyatame.ucrt.convert.DsreParams
import com.uyatame.ucrt.library.PlaylistFiles
import com.uyatame.ucrt.meta.Lrclib
import com.uyatame.ucrt.player.EqBand
import com.uyatame.ucrt.player.EqType
import com.uyatame.ucrt.player.ParamEq
import com.uyatame.ucrt.player.ParamEqualizer
import com.uyatame.ucrt.player.RandomInput
import com.uyatame.ucrt.player.ReplayGain
import com.uyatame.ucrt.player.RgInfo
import com.uyatame.ucrt.player.VuMeter
import com.uyatame.ucrt.player.aac.AacPcmDecoder
import com.uyatame.ucrt.player.dsd.DsdToPcm
import com.uyatame.ucrt.rip.BurnImage
import com.uyatame.ucrt.rip.CdBurner
import com.uyatame.ucrt.rip.Id3Tags
import com.uyatame.ucrt.rip.Id3v2
import com.uyatame.ucrt.rip.Mp4Tagger
import com.uyatame.ucrt.rip.Mp4Tags
import com.uyatame.ucrt.tags.Id3Keep
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

/** 壊れたファイル・極端な値・規格の細かい決まりで起きていた不具合が、戻っていないかを確かめる */
class RobustnessFixTest {
    private fun be32(v: Int): ByteArray = ByteBuffer.allocate(4).putInt(v).array()
    private fun box(t: String, vararg p: ByteArray): ByteArray {
        val b = p.fold(ByteArray(0)) { a, x -> a + x }
        return be32(8 + b.size) + t.toByteArray() + b
    }

    /** CUE シートの曲番号は 2 進(10 曲目が 0x10 = 16 にならない)。CdBurner はドライブが要るので、作らずに呼ぶ */
    @Test fun cueSheetTrackNumbersAreBinary() {
        val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val b = unsafe.javaClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, CdBurner::class.java) as CdBurner
        val n = 12
        val sheet = b.cueSheet(BurnImage(File("x"), (0 until n).map { it * 1000 }, List(n) { 0 }, n * 1000))
        val rows = sheet.toList().chunked(8)
        assertEquals(listOf(0, 1) + (1..n) + listOf(0xAA), rows.map { it[1].toInt() and 0xFF })
        assertTrue(rows.all { it.size == 8 })
    }

    /** moov の前と後ろに音声があっても、後ろを指す位置だけをずらす。途中で切れた終わりの部分も残す */
    @Test fun mp4OffsetsAroundMoov() {
        val a = ByteArray(40) { (it + 1).toByte() }
        val c = ByteArray(40) { (it + 101).toByte() }
        fun moov(o1: Int, o2: Int) = box("moov", box("trak", box("mdia", box("minf", box("stbl", box("stco", be32(0), be32(2), be32(o1), be32(o2)))))))
        val head = box("ftyp", "M4A ".toByteArray())
        val m1 = box("mdat", a)
        val at1 = head.size + 8
        val at2 = head.size + m1.size + moov(0, 0).size + 8
        val f = File.createTempFile("ucrt", ".m4a")
        // 2 つ目の mdat は、見出しの大きさより短い(途中で切れたファイル)
        f.writeBytes(head + m1 + moov(at1, at2) + be32(8 + 1000) + "mdat".toByteArray() + c)
        Mp4Tagger.tag(f, Mp4Tags("曲", "歌手", "アルバム", "歌手", "2024", 1, 1, 1, 1), null)
        val b = f.readBytes()
        val p = String(b, Charsets.ISO_8859_1).indexOf("stco") + 12
        val bb = ByteBuffer.wrap(b)
        val n1 = bb.getInt(p); val n2 = bb.getInt(p + 4)
        assertEquals(at1, n1)
        assertArrayEquals(a, b.copyOfRange(n1, n1 + 40))
        assertArrayEquals(c, b.copyOfRange(n2, n2 + 40))
        // もう一度書いても同じ
        Mp4Tagger.tag(f, Mp4Tags("長い曲名に変える", "歌手", "アルバム", "歌手", "2024", 1, 1, 1, 1), null)
        val d = f.readBytes()
        val q = ByteBuffer.wrap(d).getInt(String(d, Charsets.ISO_8859_1).indexOf("stco") + 16)
        assertArrayEquals(c, d.copyOfRange(q, q + 40))
        f.delete()
    }

    /** 8 kHz の音でも、倍音の処理を作れる(範囲が逆になって落ちていた) */
    @Test fun dsreAtLowRate() {
        val d = Dsre(8000, 1, DsreParams(), 3800.0)
        val x = FloatArray(8000) { (0.3 * Math.sin(it * 0.5)).toFloat() }
        d.process(x, 8000)
        assertTrue(x.all { !it.isNaN() && Math.abs(it) < 4f })
    }

    @Test fun xspfWithoutTitleHasNoName() {
        val p = PlaylistFiles.parse("<playlist version=\"1\"><trackList><track><location>a.mp3</location><title>Song</title></track></trackList></playlist>", "xspf")
        assertNull(p.name)
        assertEquals(1, p.entries.size)
        val q = PlaylistFiles.parse("<playlist version=\"1\"><title>Mix</title><trackList><track><location>a.mp3</location><title>Song</title></track></trackList></playlist>", "xspf")
        assertEquals("Mix", q.name)
    }

    @Test fun lrclibBadTargetReturnsAtOnce() {
        val t0 = System.nanoTime()
        assertNull(Lrclib.solve("abc", "00FF"))
        assertTrue(System.nanoTime() - t0 < 2_000_000_000L)
    }

    @Test fun eqRecoversFromNaN() {
        val eq = ParamEqualizer(48000, 1)
        eq.update(listOf(EqBand(EqType.Peak, 1000f, 6f, 1f)))
        eq.process(FloatArray(64) { if (it == 3) Float.NaN else 0.1f }, 64)
        val x = FloatArray(4096) { 0.1f }
        eq.process(x, 4096)
        assertTrue(x.all { !it.isNaN() })
        assertTrue(ParamEq.decode("P,NaN,1,1").isEmpty())
    }

    @Test fun replayGainIgnoresBrokenValues() {
        val m = ReplayGain.mode
        try {
            ReplayGain.mode = 1
            assertEquals(1f, ReplayGain.linear(RgInfo(trackGain = Float.NaN)))
            assertEquals(1f, ReplayGain.linear(RgInfo(trackGain = Float.POSITIVE_INFINITY)))
            assertTrue(ReplayGain.linear(RgInfo(trackGain = 200f)) <= 16f)
            assertEquals(0.5f, ReplayGain.linear(RgInfo(trackGain = -6.0206f)), 0.001f)
        } finally { ReplayGain.mode = m }
    }

    @Test fun vuMeterSurvivesNaN() {
        val v = VuMeter()
        val bad = FloatArray(100) { if (it % 7 == 0) Float.NaN else 0.5f }
        for (i in 1..20) v.step(bad, bad, 100, true, i * 16_000_000L)
        assertFalse(v.needle.any { it.isNaN() } || v.peak.any { it.isNaN() })
    }

    @Test fun id3NumbersOnlyWhenKnown() {
        fun has(t: Id3Tags, s: String) = String(Id3v2.build(t, null), Charsets.ISO_8859_1).contains(s)
        assertFalse(has(Id3Tags("t", "a", "b", "a", "", 0, 0, 0, 0), "TRCK"))
        assertTrue(has(Id3Tags("t", "a", "b", "a", "", 3, 0, 1, 1), "TRCK"))
    }

    /** 2.4 の UTF-16BE の説明が付いた画像は、BOM 付きの UTF-16 に直し、画像の中身は変えない */
    @Test fun utf16PictureDescription() {
        val img = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 4)
        val body = byteArrayOf(2) + "image/jpeg".toByteArray() + byteArrayOf(0, 3) + "表紙".toByteArray(Charsets.UTF_16BE) + byteArrayOf(0, 0) + img
        val tag = "ID3".toByteArray() + byteArrayOf(4, 0, 0, 0, 0, 0, (10 + body.size).toByte()) + "APIC".toByteArray() + byteArrayOf(0, 0, 0, body.size.toByte(), 0, 0) + body
        val r = Id3Keep.from(tag, true).rawApic.single()
        val want = byteArrayOf(1) + "image/jpeg".toByteArray() + byteArrayOf(0, 3, 0xFF.toByte(), 0xFE.toByte()) + "表紙".toByteArray(Charsets.UTF_16LE) + byteArrayOf(0, 0) + img
        assertArrayEquals(want, r)
    }

    /** DSD の無音から始めれば、変換の頭に雑音が出ない。位置を動かしたあとも同じ */
    @Test fun dsdSilenceStaysSilent() {
        val c = DsdToPcm(2822400, 1)
        val sil = arrayOf(ByteArray(4096) { 0x69 })
        val out = FloatArray(c.maxOut(4096))
        fun peak(n: Int): Float { var p = 0f; for (i in 0 until n) p = maxOf(p, Math.abs(out[i])); return p }
        assertTrue(peak(c.process(sil, 4096, out)) < 0.001f)
        c.process(arrayOf(ByteArray(4096) { 0xFF.toByte() }), 4096, out)
        c.reset()
        assertTrue(peak(c.process(sil, 4096, out)) < 0.001f)
    }

    /** AAC を 2 つ以上のスレッドで同時にデコードしても、1 つずつのときと同じ音になる(作業場所を共有していて混ざっていた) */
    @Test fun parallelAacDecodeIsTheSame() {
        val data = File(javaClass.getResource("/audio/sine44.m4a")!!.toURI()).readBytes()
        fun sum(): Long {
            val d = AacPcmDecoder(object : RandomInput {
                override val size: Long get() = data.size.toLong()
                override fun read(pos: Long, b: ByteArray, off: Int, len: Int): Int {
                    if (pos >= data.size) return -1
                    val n = minOf(len, data.size - pos.toInt())
                    System.arraycopy(data, pos.toInt(), b, off, n)
                    return n
                }
            })
            d.open()
            var h = 17L
            while (d.decodeNext()) for (c in 0 until d.channels) for (i in 0 until d.blockSize) h = h * 31 + d.samples[c][i]
            return h
        }
        val want = sum()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        val got = (0 until 24).map { pool.submit(java.util.concurrent.Callable { sum() }) }.map { it.get() }
        pool.shutdown()
        assertEquals(List(24) { want }, got)
    }
}
