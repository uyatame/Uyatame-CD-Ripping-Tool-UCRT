package com.uyatame.ucrt

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * 壊れた・悪意のあるデータを読ませても、固まったり(終わらない)、メモリを使い切ったりしないかを確かめる。
 * 正しいファイル(テスト用の音声・作った CD-TEXT など)を少しずつ壊して読ませる。
 * 例外(IOException など)は「読めない」として正しい動き。固まる・Error(メモリ不足など)だけを失敗にする。
 *
 * 回数は少なめ(毎回のビルドで速く終わるように)。-Dfuzz.rounds=500 などで増やせる
 */
class FuzzTest {
    private val rounds = System.getProperty("fuzz.rounds")?.toIntOrNull() ?: 25
    private val pool = Executors.newCachedThreadPool { r -> Thread(r).apply { isDaemon = true } }

    private class Bytes(private val b: ByteArray) : com.uyatame.ucrt.player.RandomInput {
        override val size: Long = b.size.toLong()
        override fun read(pos: Long, b2: ByteArray, off: Int, len: Int): Int {
            if (pos < 0 || pos >= b.size) return -1
            val n = minOf(len.toLong(), b.size - pos).toInt()
            System.arraycopy(b, pos.toInt(), b2, off, n)
            return n
        }
    }

    private fun fixture(name: String): ByteArray =
        File(requireNotNull(javaClass.getResource("/audio/$name")).toURI()).readBytes()

    /** 壊し方: ビットを反転・バイトを置き換え・途中で切る・大きな数を書き込む・別の場所を写す */
    private fun mutate(src: ByteArray, r: Random): ByteArray {
        var b = src.copyOf()
        repeat(1 + r.nextInt(4)) {
            when (r.nextInt(6)) {
                0 -> if (b.isNotEmpty()) { val i = r.nextInt(b.size); b[i] = (b[i].toInt() xor (1 shl r.nextInt(8))).toByte() }
                1 -> if (b.isNotEmpty()) { val i = r.nextInt(b.size); b[i] = r.nextInt(256).toByte() }
                2 -> if (b.size > 1) b = b.copyOf(r.nextInt(b.size))
                3 -> if (b.size > 4) {
                    // 長さ・数の欄によくある 4 バイトに、大きな値や 0 を入れる
                    val i = r.nextInt(b.size - 3)
                    val v = listOf(0, -1, 0x7FFFFFFF, 0x80000000.toInt(), 0x00FFFFFF, r.nextInt())[r.nextInt(6)]
                    for (k in 0 until 4) b[i + k] = (v shr (8 * (3 - k))).toByte()
                }
                4 -> if (b.size > 16) {
                    val from = r.nextInt(b.size - 8); val to = r.nextInt(b.size - 8); val n = 1 + r.nextInt(minOf(64, b.size - maxOf(from, to)))
                    System.arraycopy(b, from, b, to, n)
                }
                else -> if (b.size > 8) { val i = r.nextInt(b.size); for (k in i until minOf(b.size, i + 1 + r.nextInt(32))) b[k] = 0 }
            }
        }
        return b
    }

    /** f を時間を区切って動かす。固まった・Error を出したら、その説明を返す */
    private fun guard(what: String, f: () -> Unit): String? {
        val fut = pool.submit(Callable { try { f(); null } catch (e: Exception) { null } catch (e: Throwable) { "$what: ${e.javaClass.simpleName}: ${e.message}" } })
        return try {
            fut.get(5, TimeUnit.SECONDS)
        } catch (e: TimeoutException) {
            fut.cancel(true)
            "$what: did not finish in 5 s"
        }
    }

    private fun decodeAll(bytes: ByteArray) {
        val input = Bytes(bytes)
        val kind = com.uyatame.ucrt.player.Decoders.sniff(input) ?: return
        val d = com.uyatame.ucrt.player.Decoders.create(kind, input)
        d.open()
        var blocks = 0
        // 正しいファイルは短い(0.3 秒ほど)ので、これより多いブロックは「終わらない」とみなす
        while (d.decodeNext()) {
            if (++blocks > 20000) throw IllegalStateException("too many blocks")
            if (Thread.interrupted()) return
        }
        // 途中へ移ってもう一度
        if (d.totalSamples > 0) {
            d.seekSample(d.totalSamples / 2)
            var n = 0
            while (d.decodeNext() && n++ < 50) {}
        }
    }

    private fun fuzz(seedName: String, seed: ByteArray, body: (ByteArray) -> Unit): List<String> {
        val r = Random(seedName.hashCode().toLong())
        val bad = ArrayList<String>()
        guard("$seedName (original)", { body(seed) })?.let { bad.add(it) }
        for (i in 0 until rounds) {
            val m = mutate(seed, r)
            guard("$seedName #$i", { body(m) })?.let {
                bad.add(it)
                // 再現できるように、壊したファイルを残す
                runCatching { File("build/fuzz-failures").mkdirs(); File("build/fuzz-failures/$seedName-$i.bin").writeBytes(m) }
            }
        }
        return bad
    }

    @Test fun decodersSurviveDamagedFiles() {
        val files = listOf(
            "stereo16.flac", "stereo24.flac", "stereo16.aiff", "stereo24.aiff", "stereo16.wv", "stereo16.ape",
            "stereo16.m4a", "stereo24.m4a", "sine44.m4a", "sine51.m4a", "he_aac.m4a", "he_aac_v2.aac", "sine22mono.aac",
            "sine44.mp3", "sine22mono.mp3", "sine48.mp2", "sine44.ogg", "sine51.ogg", "sine22mono.ogg",
        )
        val bad = files.flatMap { fuzz(it, fixture(it)) { b -> decodeAll(b) } }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun textAndDiscParsersSurviveDamagedInput() {
        val bad = ArrayList<String>()
        val cue = """
            REM GENRE Pop
            PERFORMER "Artist"
            TITLE "Album"
            FILE "a.flac" WAVE
              TRACK 01 AUDIO
                TITLE "One"
                INDEX 01 00:00:00
              TRACK 02 AUDIO
                TITLE "Two"
                INDEX 00 03:10:00
                INDEX 01 03:12:00
        """.trimIndent().toByteArray()
        bad += fuzz("cue", cue) { b -> com.uyatame.ucrt.library.Cue.parse(com.uyatame.ucrt.library.Cue.decode(b)) }
        val lrc = "[ti:T]\n[ar:A]\n[00:01.00]one\n[00:02.50][00:10.00]two\n[offset:+100]\n".toByteArray()
        bad += fuzz("lrc", lrc) { b -> com.uyatame.ucrt.lyrics.LrcDoc.parse(String(b, Charsets.UTF_8)) }
        val m3u = "#EXTM3U\n#EXTINF:123,Artist - Title\nmusic/a.flac\n#PLAYLIST:x\n../b.mp3\n".toByteArray()
        bad += fuzz("m3u", m3u) { b -> com.uyatame.ucrt.library.PlaylistFiles.parse(String(b, Charsets.UTF_8), "m3u8") }
        // CD-TEXT と AccurateRip の返事(作ったもの)
        val dbar = ByteArray(13 + 2 * 9).also { it[0] = 2; it[13] = 5; it[22] = 7 }
        bad += fuzz("dbar", dbar) { b -> com.uyatame.ucrt.rip.AccurateRip.parse(b) }
        val ct = ByteArray(4 + 18 * 4).also { b ->
            b[1] = (18 * 4 + 2).toByte()
            for (k in 0 until 4) { b[4 + k * 18] = (0x80 + (k % 2)).toByte(); b[4 + k * 18 + 2] = k.toByte(); for (j in 0 until 12) b[4 + k * 18 + 4 + j] = ('a' + j).code.toByte() }
        }
        bad += fuzz("cdtext", ct) { b -> com.uyatame.ucrt.meta.CdText.parse(b) }
        val table = ByteArray(69 * 3).also { for (k in 0 until 3) "ACME - DRIVE$k".toByteArray().copyInto(it, k * 69 + 2) }
        bad += fuzz("driveoffsets", table) { b -> com.uyatame.ucrt.rip.AccurateRip.findDriveOffset(b, "ACME", "DRIVE1") }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun airplayParsersSurviveDamagedInput() {
        val bad = ArrayList<String>()
        val plist = com.uyatame.ucrt.airplay.Bplist.write(
            mapOf("name" to "x", "list" to listOf(1L, 2L, "three", mapOf("k" to byteArrayOf(1, 2, 3))), "ok" to true, "d" to 1.5),
        )
        bad += fuzz("bplist", plist) { b -> com.uyatame.ucrt.airplay.Bplist.read(b) }
        val dmap = byteArrayOf(
            'm'.code.toByte(), 'l'.code.toByte(), 'i'.code.toByte(), 't'.code.toByte(), 0, 0, 0, 16,
            'm'.code.toByte(), 'i'.code.toByte(), 'n'.code.toByte(), 'm'.code.toByte(), 0, 0, 0, 8,
        ) + "Song Tit".toByteArray()
        bad += fuzz("dmap", dmap) { b -> com.uyatame.ucrt.airplay.DmapParser.parse(b) }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    /** 16 bit ステレオの短い WAV(WavSink で作る) */
    private fun wav(): ByteArray {
        val pcm = ByteArray(4 * 4410) { (it * 37).toByte() }
        val o = java.io.ByteArrayOutputStream()
        val w = com.uyatame.ucrt.rip.WavSink(o, pcm.size.toLong())
        w.write(pcm, 0, pcm.size)
        w.finish()
        return o.toByteArray()
    }

    @Test fun wavAndTagReadersSurviveDamagedFiles() {
        val bad = ArrayList<String>()
        bad += fuzz("wav", wav()) { b -> decodeAll(b) }
        for ((name, ext) in listOf("stereo16.flac" to "flac", "sine44.mp3" to "mp3", "stereo16.m4a" to "m4a", "he_aac.m4a" to "m4a")) {
            bad += fuzz("tags-$name", fixture(name)) { b -> com.uyatame.ucrt.tags.TagExtra.readFrom(Bytes(b), ext) }
            bad += fuzz("mp4probe-$name", fixture(name)) { b -> com.uyatame.ucrt.player.Mp4Probe.audioEntry(Bytes(b)) }
        }
        // ID3v2 の中身(見出しの 10 バイトのあと)
        val mp3 = fixture("sine44.mp3")
        val id3 = if (mp3.size > 10 && mp3[0] == 'I'.code.toByte()) mp3.copyOf(minOf(mp3.size, 4096)) else ByteArray(64)
        bad += fuzz("id3", id3) { b -> com.uyatame.ucrt.tags.Id3Reader.parse(b) }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }
}
