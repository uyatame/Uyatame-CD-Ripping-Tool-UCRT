package com.uyatame.ucrt.rip

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import java.util.Random

class CtdbTest {
    /** .NET の System.Random(種を指定したとき)と同じ乱数。CUETools のテストの正解の値を再現するため */
    private class NetRandom(seed: Int) {
        private val a = IntArray(56)
        private var inext = 0
        private var inextp = 21

        init {
            val big = Int.MAX_VALUE
            val sub = if (seed == Int.MIN_VALUE) Int.MAX_VALUE else Math.abs(seed)
            var mj = 161803398 - sub
            a[55] = mj
            var mk = 1
            for (i in 1 until 55) {
                val ii = (21 * i) % 55
                a[ii] = mk
                mk = mj - mk
                if (mk < 0) mk += big
                mj = a[ii]
            }
            for (k in 1 until 5) for (i in 1 until 56) {
                a[i] -= a[1 + (i + 30) % 55]
                if (a[i] < 0) a[i] += big
            }
        }

        fun sample(): Int {
            if (++inext >= 56) inext = 1
            if (++inextp >= 56) inextp = 1
            var r = a[inext] - a[inextp]
            if (r == Int.MAX_VALUE) r--
            if (r < 0) r += Int.MAX_VALUE
            a[inext] = r
            return r
        }

        fun nextByte(): Byte = (sample() % 256).toByte()
    }

    /** CUETools の TestImageGenerator("0 9801", 2423, 32 * 588, 0) と同じ音 */
    private fun cuetoolsImage(): ByteArray {
        val rnd = NetRandom(2423)
        repeat(32 * 588 * 4) { rnd.nextByte() }
        return ByteArray(9801 * 588 * 4) { rnd.nextByte() }
    }

    /** CUETools の Syndrome2Bytes と同じ並び(x ごとに、列 0..cols−1 の値) */
    private fun syndromeBytes(cols: List<IntArray>, n: Int): String {
        val out = ByteArray(n * cols.size * 2)
        for (x in 0 until n) for (j in cols.indices) {
            val v = cols[j][x]
            out[(j + x * cols.size) * 2] = v.toByte()
            out[(j + x * cols.size) * 2 + 1] = (v shr 8).toByte()
        }
        return Base64.getEncoder().encodeToString(out)
    }

    private fun prefix(b64: String, bytes: Int): String =
        Base64.getEncoder().encodeToString(Base64.getDecoder().decode(b64).copyOf(bytes))

    @Test fun matchesCuetoolsReferenceVectors() {
        val img = cuetoolsImage()
        val calc = CtdbCalc(img.size / 2L)
        // 書き込みの切れ目が奇数バイトでも同じになるように、ばらばらの長さで渡す
        val r = Random(1)
        var o = 0
        while (o < img.size) {
            val n = minOf(img.size - o, 1 + r.nextInt(40000))
            calc.feed(img, o, n)
            o += n
        }
        assertTrue(calc.complete)
        assertEquals(377539636L, calc.crc(0))
        val plain = "DP5e7sS+kHjtAEb/o599As2tA3puoW+wuWA5hT1cZxCBRs0bU7Ow3jyLb97/pW1Yjt6H3pph7zKa+hFsT6Wct1r7IciaQ8QUhvzxCof3sJEnJZERL/LnLGrfbjkmdw6wZ0PJjSD5cmwGKFvLpslT/OYwc5M3fbmmFmVDJWRvQdE="
        val pos = "x5gK5qlKM0HjrEEWOVHQX5VRqD0FtDWGqO/JP2ArcdR0yxE04pdR6B06J3iXbKv9CghrqvNiq+AlMAVWr/pm7bp5s3s+v5Bo3oYpQymmtd0FDKaZ4GQhi9yDu0Vm22j0Cllf5fLPFixhRMCBN/3S3t8IeHtVfmo5Vw0icN7OTHo="
        val neg = "wDLTEG5XPVhGlH8fuucGl8St2G/jGLyN3dByVGzOWeZ0CzI1M9jJq4DLj8A3XsMh8u80yvCq36SHXU+iO5cpVcfyiu08pqO1PjPUynqQa/aOcjbFhwjaEZePD42rQCBVdhViBeBEYzMhCTKroorw/Tt0AFC+NlRCMOsUmzSlsRU="
        for (n in listOf(4, 8, 16)) {
            // CUETools の offset 48 サンプル = 基準が 96 語ずれている
            assertEquals(prefix(plain, n * 8), syndromeBytes((0 until 4).map { calc.shiftedSyndrome(it, 0, n) }, n))
            assertEquals(prefix(pos, n * 8), syndromeBytes((0 until 4).map { calc.shiftedSyndrome(it, 96, n) }, n))
            assertEquals(prefix(neg, n * 8), syndromeBytes((0 until 4).map { calc.shiftedSyndrome(it, -96, n) }, n))
        }
    }

    /** 列のシンドロームを、そのまま定義どおりに求める */
    private fun naive(words: IntArray, stride: Int, sc: Int, q: Int, n: Int): IntArray {
        val out = IntArray(n)
        for (x in 0 until n) {
            var s = 0
            for (k in 0 until sc) s = Gf16.mulExp(s, x) xor words[stride * (k + 1) + q]
            out[x] = s
        }
        return out
    }

    private fun bytesOf(w: IntArray): ByteArray = ByteArray(w.size * 2) { if (it % 2 == 0) w[it / 2].toByte() else (w[it / 2] shr 8).toByte() }

    private fun calcOf(w: IntArray, stride: Int, npar: Int = 16): CtdbCalc =
        CtdbCalc(w.size.toLong(), npar, stride).also { val b = bytesOf(w); it.feed(b, 0, b.size) }

    @Test fun shiftedSyndromeMatchesDefinition() {
        val stride = 40
        val r = Random(7)
        val total = stride * 23 + 14
        val ours = IntArray(total) { r.nextInt(65536) }
        val calc = calcOf(ours, stride)
        for (shift in listOf(-38, -20, -2, 0, 2, 18, 38)) {
            // 基準の語 j = こちらの語 j + shift
            val ref = IntArray(total) { j -> ours.getOrElse(j + shift) { 0 } }
            for (q in 0 until stride) {
                assertArrayEquals("shift $shift col $q", naive(ref, stride, calc.stridecount, q, 16), calc.shiftedSyndrome(q, shift))
            }
            val refCrc = Crc32Util.of(bytesOf(ref), stride * 2, (total - calc.laststride - stride) * 2)
            assertEquals("crc shift $shift", refCrc, calc.crc(shift))
        }
    }

    @Test fun decodesErrors() {
        val r = Random(3)
        val n = 300
        repeat(200) {
            val npar = if (it % 2 == 0) 8 else 16
            val count = r.nextInt(npar / 2 + 1)
            val err = IntArray(n)
            repeat(count) { err[r.nextInt(n)] = 1 + r.nextInt(65535) }
            val syn = IntArray(npar) { x -> var s = 0; for (k in 0 until n) s = Gf16.mulExp(s, x) xor err[k]; s }
            val fixes = CtdbRs.decode(syn, n)
            assertNotNull(fixes)
            val got = IntArray(n)
            for (f in fixes!!) got[f.row] = got[f.row] xor f.value
            assertArrayEquals(err, got)
        }
    }

    @Test fun findsOffsetAndRepairs() {
        val stride = 40
        val r = Random(11)
        val total = stride * 30 + 22
        val clean = IntArray(total + 100) { r.nextInt(65536) }
        for (shift in listOf(0, 12, -26)) {
            // データベースの音(基準)と、こちらの音(shift だけずれ、いくつか壊れている)
            val ref = IntArray(total) { j -> clean[j + 50] }
            val ours = IntArray(total) { i -> clean[i + 50 - shift] }
            val db = calcOf(ref, stride)
            val dbSyn = IntArray(stride * 16).also { s -> for (q in 0 until stride) db.shiftedSyndrome(q, 0).copyInto(s, q * 16) }
            val broken = ours.copyOf()
            val bad = listOf(stride * 3 + 5, stride * 9 + 5, stride * 15 + 31, stride * 20 + 2)
            for (b in bad) broken[b] = broken[b] xor (1 + r.nextInt(65535))
            val calc = calcOf(broken, stride)
            val m = calc.findOffset(dbSyn.copyOf(16), db.crc(0))
            assertNotNull(m)
            assertEquals(shift, m!!.shift)
            assertTrue(m.hasErrors)
            val fix = calc.repair(dbSyn, 16, m.shift, db.crc(0))
            assertNotNull("repair at shift $shift", fix)
            val fixed = broken.copyOf()
            for (i in 0 until fix!!.count) fixed[fix.positions[i].toInt()] = fixed[fix.positions[i].toInt()] xor fix.values[i]
            assertArrayEquals(ours, fixed)
            // 誤りが無ければ、そのまま合う
            val ok = calcOf(ours, stride).findOffset(dbSyn.copyOf(16), db.crc(0))
            assertEquals(shift, ok!!.shift)
            assertTrue(!ok.hasErrors)
        }
    }

    @Test fun tooManyErrorsAreNotRepaired() {
        val stride = 40
        val r = Random(5)
        val total = stride * 30 + 10
        val ref = IntArray(total) { r.nextInt(65536) }
        val db = calcOf(ref, stride)
        val dbSyn = IntArray(stride * 8).also { s -> for (q in 0 until stride) db.shiftedSyndrome(q, 0, 8).copyInto(s, q * 8) }
        val broken = ref.copyOf()
        // 1 つの列に 5 個(npar 8 で直せるのは 4 個まで)
        for (k in 1..5) broken[stride * (k * 4) + 7] = broken[stride * (k * 4) + 7] xor 0x1234
        val calc = calcOf(broken, stride, 8)
        assertNull(calc.repair(dbSyn, 8, 0, db.crc(0)))
    }
}

class CtdbClientTest {
    @Test fun parsesLookupResponse() {
        // 応答の形(CUETools の CTDBResponse と同じ属性)
        val xml = """<?xml version="1.0" encoding="utf-8"?>
<ctdb xmlns="http://db.cuetools.net/ns/mmd-1.0#">
  <entry confidence="12" crc32="1680f3a7" hasparity="/parity/abc" id="123" npar="16" stride="5880" syndrome="AQACAA==" toc="0:15000:30000" trackcrcs="aaaa0001 bbbb0002" />
  <entry confidence="1" crc32="00000001" id="124" npar="8" stride="5880" parity="AQAAAAAAAAAAAAAAAAAAAA==" toc="0:15000:30000" />
</ctdb>"""
        val e = CtdbClient.parse(xml)
        assertEquals(2, e.size)
        assertEquals(0x1680f3a7L, e[0].crc)
        assertEquals(11760, e[0].stride)
        assertEquals(listOf(1, 2), e[0].syn0.toList())
        assertEquals(listOf(0xaaaa0001L, 0xbbbb0002L), e[0].trackCrcs)
        assertEquals("/parity/abc", e[0].parityUrl)
        // 古い形式: パリティ p0 = 1 だけ → S_x = α^(−x)
        assertEquals(8, e[1].syn0.size)
        for (x in 0 until 8) assertEquals(Gf16.divExp(1, x), e[1].syn0[x])
        assertEquals("", e[1].parityUrl)
    }

    @Test fun tocAndSpan() {
        val t = listOf(
            com.uyatame.ucrt.usb.TocTrack(1, 0, 15000, true),
            com.uyatame.ucrt.usb.TocTrack(2, 15000, 18600, true),
            com.uyatame.ucrt.usb.TocTrack(3, 30000, 40000, false),
        )
        assertEquals("0:15000:-30000:40000", CtdbClient.tocString(t, 40000))
        assertEquals(30000 - 11400, CtdbClient.audioSpan("0:15000:-30000:40000"))
        assertEquals(40000 - 150, CtdbClient.audioSpan("150:20000:40000"))
        assertEquals(java.util.Base64.getDecoder().decode("YJNmzBE8sVjyo1l59bs/6I+Kqb4=").toList(), CtdbClient.b64("YJNmzBE8sVjyo1l59bs/6I+Kqb4=").toList())
    }
}

class CtdbSessionTest {
    private val tracks = listOf(
        com.uyatame.ucrt.usb.TocTrack(1, 0, 30, true),
        com.uyatame.ucrt.usb.TocTrack(2, 30, 55, true),
        com.uyatame.ucrt.usb.TocTrack(3, 55, 90, true),
    )

    private class Collect : AudioSink {
        val out = java.io.ByteArrayOutputStream()
        override fun write(buf: ByteArray, off: Int, len: Int) = out.write(buf, off, len)
        override fun finish() {}
    }

    /** 曲ごとに、ばらばらの長さで渡す */
    private fun rip(s: CtdbSession, disc: ByteArray) {
        val r = Random(2)
        var p = 0
        for (i in tracks.indices) {
            val len = (tracks[i].endLba - tracks[i].startLba) * 2352
            val tap = s.startTrack(i)
            var o = 0
            while (o < len) {
                val n = minOf(len - o, 1 + r.nextInt(9000))
                tap(disc, p + o, n)
                o += n
            }
            s.endTrack(i)
            p += len
        }
    }

    private fun entryFor(ref: ByteArray): Pair<CtdbClient.Entry, IntArray> {
        val c = CtdbCalc(ref.size / 2L)
        c.feed(ref, 0, ref.size)
        val syn = IntArray(c.stride * 16).also { s -> for (q in 0 until c.stride) c.shiftedSyndrome(q, 0).copyInto(s, q * 16) }
        val e = CtdbClient.Entry(1, c.crc(0), 5, 16, c.stride, "/p", syn.copyOf(16), "0:30:55:90", emptyList())
        return e to syn
    }

    @Test fun verifiesAndRepairsAcrossTracks() {
        val r = Random(9)
        val ref = ByteArray(90 * 2352).also { r.nextBytes(it) }
        val (e, syn) = entryFor(ref)
        val dir = java.nio.file.Files.createTempDirectory("ctdb").toFile()
        // 誤りの無い取り込み
        CtdbSession(tracks, 90, dir).let { s ->
            rip(s, ref)
            assertTrue(s.complete && s.kept)
            val o = s.verify("toc", { listOf(e) }, { _, _ -> syn })
            assertEquals(CtdbSession.State.VERIFIED, o.state)
            assertEquals(5, o.confidence)
            s.cleanup()
        }
        // 3 か所壊れた取り込み(2 曲目と 3 曲目)
        val broken = ref.copyOf()
        for (b in listOf(30 * 2352 + 1000, 30 * 2352 + 9001, 70 * 2352 + 4)) broken[b] = (broken[b].toInt() xor 0x5A).toByte()
        CtdbSession(tracks, 90, dir).let { s ->
            rip(s, broken)
            val o = s.verify("toc", { listOf(e) }, { _, _ -> syn })
            assertEquals(CtdbSession.State.REPAIRABLE, o.state)
            assertEquals(3, o.repairs)
            assertEquals(setOf(2, 3), o.patches.keys)
            var p = 0
            for (i in tracks.indices) {
                val len = (tracks[i].endLba - tracks[i].startLba) * 2352
                val patch = o.patches[tracks[i].number]
                if (patch != null) {
                    val c = Collect()
                    s.replay(i, patch, c, {}, {})
                    assertArrayEquals(ref.copyOfRange(p, p + len), c.out.toByteArray())
                }
                p += len
            }
            s.cleanup()
            assertTrue(dir.listFiles()!!.isEmpty())
        }
        // データベースに無い・つながらない
        CtdbSession(tracks, 90, null).let { s ->
            rip(s, ref)
            assertEquals(CtdbSession.State.NOT_FOUND, s.verify("toc", { emptyList() }, { _, _ -> null }).state)
            assertEquals(CtdbSession.State.NO_CONNECTION, s.verify("toc", { throw java.io.IOException("x") }, { _, _ -> null }).state)
        }
        dir.delete()
    }
}
