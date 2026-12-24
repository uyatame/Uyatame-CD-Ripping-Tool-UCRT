package com.uyatame.ucrt.airplay

import com.uyatame.ucrt.player.AlacDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** ALAC の圧縮: UCRT の ALAC デコーダー(Apple の作りの移植)で戻すと、元の音と 1 サンプルも違わないこと */
class AlacEncoderTest {
    private object NoInput : com.uyatame.ucrt.player.RandomInput {
        override val size: Long = 0
        override fun read(pos: Long, b: ByteArray, off: Int, len: Int): Int = -1
    }

    private fun decoder(): AlacDecoder = AlacDecoder(NoInput).also {
        it.openRaw(frameLength = 352, bitDepth = 16, pb = 40, mb = 10, kb = 14, channels = 2, sampleRate = 44100)
    }

    private fun roundTrip(enc: AlacEncoder, dec: AlacDecoder, pcm: ShortArray, n: Int): Int {
        val out = ByteArray(enc.uncompressedSize(n))
        val len = enc.encode(pcm, n, out)
        val got = dec.decodePacket(out, 0, len)
        assertEquals(n, got)
        for (i in 0 until n) {
            assertEquals("L[$i]", pcm[i * 2].toInt(), dec.samples[0][i])
            assertEquals("R[$i]", pcm[i * 2 + 1].toInt(), dec.samples[1][i])
        }
        return len
    }

    private fun music(start: Int, n: Int, amp: Double): ShortArray = ShortArray(n * 2) { idx ->
        val i = start + idx / 2
        val t = i / 44100.0
        val v = if (idx % 2 == 0) {
            amp * (0.5 * Math.sin(2 * Math.PI * 220 * t) + 0.3 * Math.sin(2 * Math.PI * 660 * t + 1) + 0.1 * Math.sin(2 * Math.PI * 3300 * t))
        } else {
            amp * (0.45 * Math.sin(2 * Math.PI * 220 * t + 0.2) + 0.35 * Math.sin(2 * Math.PI * 990 * t))
        }
        Math.round(v).coerceIn(-32768L, 32767L).toInt().toShort()
    }

    @Test
    fun musicIsLosslessAndSmaller() {
        val enc = AlacEncoder()
        val dec = decoder()
        var total = 0
        var raw = 0
        for (f in 0 until 200) {
            val pcm = music(f * 352, 352, 20000.0)
            total += roundTrip(enc, dec, pcm, 352)
            raw += enc.uncompressedSize(352)
        }
        // 音楽(なめらかな波形)ならずっと小さくなる
        assertTrue("ratio ${total.toDouble() / raw}", total < raw * 0.7)
    }

    @Test
    fun silenceLoudAndNoiseAreLossless() {
        val enc = AlacEncoder()
        val dec = decoder()
        // 無音
        roundTrip(enc, dec, ShortArray(704), 352)
        // いちばん大きい値・小さい値が交互(左右の差も最大)
        roundTrip(enc, dec, ShortArray(704) { if ((it / 2) % 2 == 0) (if (it % 2 == 0) 32767 else -32768).toShort() else (if (it % 2 == 0) -32768 else 32767).toShort() }, 352)
        // 雑音(圧縮できないときは無圧縮のフレームになる)
        val rnd = java.util.Random(7)
        repeat(20) { roundTrip(enc, dec, ShortArray(704) { (rnd.nextInt(65536) - 32768).toShort() }, 352) }
        // 小さな雑音(0 の続く・小さい値の多いところ)
        repeat(20) { roundTrip(enc, dec, ShortArray(704) { (rnd.nextInt(5) - 2).toShort() }, 352) }
        // ほとんど無音で、ときどき音がある(0 が続く数を使う)
        repeat(20) { roundTrip(enc, dec, ShortArray(704) { if (rnd.nextInt(60) == 0) (rnd.nextInt(2000) - 1000).toShort() else 0 }, 352) }
        // 曲の終わりの短いフレーム
        roundTrip(enc, dec, music(0, 100, 15000.0), 100)
    }
}
