package com.uyatame.ucrt

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.data.Keys
import com.uyatame.ucrt.data.dropMismatched
import com.uyatame.ucrt.data.parseSettings
import com.uyatame.ucrt.library.LibTrack
import com.uyatame.ucrt.library.PlaylistFiles
import com.uyatame.ucrt.player.Mp4Probe
import com.uyatame.ucrt.player.RandomInput
import com.uyatame.ucrt.rip.CdBurner
import com.uyatame.ucrt.rip.GapFill
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AuditFixTest {
    @Test fun wrongTypesInSettingsFallBackToDefaults() {
        val p = mutablePreferencesOf(
            stringPreferencesKey(Keys.look.name) to "glass", // 本当は数
            booleanPreferencesKey(Keys.gapless.name) to !AppSettings().gapless,
        )
        val s = parseSettings(p)
        assertEquals(AppSettings().look, s.look)
        assertEquals(!AppSettings().gapless, s.gapless)
        assertEquals(setOf(Keys.gapless.name), dropMismatched(p).asMap().keys.map { it.name }.toSet())
    }

    private fun t(uri: String, title: String, artist: String = "A") = LibTrack(uri, title, artist, "Al", "", 1, 1, 1000, "", null, 0)

    @Test fun playlistsSurviveLineBreaksSymbolsAndNumericReferences() {
        val out = PlaylistFiles.toM3u8("My\nMix", listOf(t("file:///a.flac", "One\r\nTwo", "X\nY"))) { "/a.flac" }
        assertEquals(4, out.trimEnd().lines().size)
        assertEquals("My Mix", PlaylistFiles.parse(out, "m3u8").name)
        // 記号だけの曲名が、ほかの記号の曲と結び付かない
        val lib = listOf(t("file:///m/1.flac", "!!!"), t("file:///m/2.flac", "Don't"))
        fun find(title: String) = PlaylistFiles.match(listOf(PlaylistFiles.Entry("gone.mp3", title)), lib).first
        assertEquals(emptyList<String>(), find("???"))
        assertEquals(listOf(lib[0].uri), find("!!!"))
        val x = PlaylistFiles.parse("<playlist><title>P</title><trackList><track><location>gone.mp3</location><title>Don&#39;t &#x41;&amp;#66;</title></track><track><location>b.mp3</location><title></title></track></trackList></playlist>", "xspf")
        assertEquals("Don't A&#66;", x.entries[0].title)
        assertNull(x.entries[1].title)
    }

    private fun box(type: String, vararg body: ByteArray): ByteArray {
        val b = body.fold(ByteArray(0)) { a, x -> a + x }
        val n = b.size + 8
        return byteArrayOf((n shr 24).toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte()) + type.toByteArray() + b
    }

    private fun entry(b: ByteArray) = Mp4Probe.audioEntry(object : RandomInput {
        override val size = b.size.toLong()
        override fun read(pos: Long, b2: ByteArray, off: Int, len: Int): Int {
            if (pos >= b.size) return -1
            val n = minOf(len.toLong(), b.size - pos).toInt()
            System.arraycopy(b, pos.toInt(), b2, off, n)
            return n
        }
    })

    @Test fun mp4AudioIsFoundWhateverTheBoxOrder() {
        fun hdlr(k: String) = box("hdlr", ByteArray(8), k.toByteArray(), ByteArray(12))
        fun minf(k: String, count: Int = 1) = box("minf", box("stbl", box("stsd", ByteArray(4), byteArrayOf(0, 0, 0, count.toByte()), box(k, ByteArray(28)))))
        fun file(vararg mdia: ByteArray) = box("moov", *mdia.map { box("trak", it) }.toTypedArray())
        assertEquals("alac", entry(file(box("mdia", hdlr("soun"), minf("alac")))))
        assertEquals("alac", entry(file(box("mdia", minf("avc1"), hdlr("vide")), box("mdia", minf("alac"), hdlr("soun")))))
        assertNull(entry(file(box("mdia", hdlr("soun"), minf("alac", count = 0)))))
    }

    @Test fun burnFailuresAreNotReportedAsDone() {
        assertTrue(CdBurner.writeFault(3, 0x0C, false))
        assertTrue(CdBurner.writeFault(4, 0x44, true))
        assertTrue(CdBurner.writeFault(3, 0x72, false))
        assertFalse("テスト書き込みではセッションを閉じられなくてよい", CdBurner.writeFault(3, 0x72, true))
        assertFalse(CdBurner.writeFault(5, 0x24, false))
    }

    @Test fun gapFillDoesNotLearnFromALongBrokenPart() {
        val pcm = ShortArray(8000 * 2) { (Math.sin((it / 2) * 0.05) * 8000).toInt().toShort() }
        val gap = GapFill.Span(4000, 4080)
        val long = GapFill.Span(4400, 6000)
        fun file(broken: Short): File = File.createTempFile("gap", ".pcm").also { f ->
            val b = pcm.copyOf()
            for (i in 4000 * 2 until 4080 * 2) b[i] = 0
            for (i in 4400 * 2 until 6000 * 2) b[i] = broken
            f.writeBytes(ByteArray(b.size * 2) { i -> val v = b[i / 2].toInt(); (if (i % 2 == 0) v else v shr 8).toByte() })
        }
        val a = file(0); val b = file(30000)
        try {
            // 長い欠けの中身が何であっても、補った値は同じ
            assertArrayEquals(GapFill.compute(a, listOf(gap), listOf(long))[0].samples, GapFill.compute(b, listOf(gap), listOf(long))[0].samples)
        } finally { a.delete(); b.delete() }
    }
}
