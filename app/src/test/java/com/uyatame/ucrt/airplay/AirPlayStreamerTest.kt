package com.uyatame.ucrt.airplay

import com.uyatame.ucrt.player.AlacDecoder
import com.uyatame.ucrt.player.RandomInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertArrayEquals
import org.junit.Test

/**
 * 送信側ストリーミング素材のテスト。
 * 無圧縮 ALAC エンコードを受信側の AlacDecoder で復号して PCM が一致する
 * こと、RAOP 暗号化が受信側の decryptRaop で元に戻ることを確認する。
 */
class AirPlayStreamerTest {

    private object NoInput : RandomInput {
        override val size: Long = 0
        override fun read(pos: Long, b: ByteArray, off: Int, len: Int): Int = -1
    }

    @Test
    fun alacEncodeMatchesDecoder() {
        val pcm = ShortArray(352 * 2) { i ->
            val frame = i / 2
            if (i % 2 == 0) (frame * 37 % 20000 - 10000).toShort()
            else (10000 - frame * 53 % 20000).toShort()
        }
        val frame = AirPlayStreamer.encodeALACUncompressed(pcm)
        assertEquals(1411, frame.size)
        assertEquals(0x20.toByte(), frame[0])

        val dec = AlacDecoder(NoInput)
        dec.openRaw(frameLength = 352, bitDepth = 16, pb = 40, mb = 10, kb = 14, channels = 2, sampleRate = 44100)
        val n = dec.decodePacket(frame, 0, frame.size)
        assertEquals(352, n)
        for (i in 0 until 352) {
            assertEquals("L[$i]", pcm[2 * i].toInt(), dec.samples[0][i])
            assertEquals("R[$i]", pcm[2 * i + 1].toInt(), dec.samples[1][i])
        }
    }

    @Test
    fun raopEncryptRoundTrip() {
        val key = ByteArray(16) { (it * 7 + 1).toByte() }
        val iv = ByteArray(16) { (it * 11 + 3).toByte() }
        val payload = ByteArray(1411) { (it * 31 % 251).toByte() }
        val enc = AirPlayStreamer.encryptRAOP(key, iv, payload)
        assertEquals(payload.size, enc.size)
        assertTrue(!enc.copyOfRange(0, 1408).contentEquals(payload.copyOfRange(0, 1408)))
        // 末尾の端数 (3 バイト) は平文のまま。
        assertArrayEquals(payload.copyOfRange(1408, 1411), enc.copyOfRange(1408, 1411))
        val back = AirPlayStream.decryptRaop(key, iv, enc)
        assertArrayEquals(payload, back)
    }

    /** 以前の BitWriter(1 ビットずつ書く)で作った無圧縮 ALAC フレーム。新しい書き方と比べる基準 */
    private fun referenceAlac(pcm: ShortArray): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var cur = 0
        var nbits = 0
        fun bits(v: Int, n: Int) {
            for (i in n - 1 downTo 0) {
                cur = (cur shl 1) or ((v ushr i) and 1)
                if (++nbits == 8) { out.write(cur); cur = 0; nbits = 0 }
            }
        }
        bits(1, 3); bits(0, 4); bits(0, 12); bits(0, 1); bits(0, 2); bits(1, 1)
        for (s in pcm) bits(s.toInt() and 0xFFFF, 16)
        if (nbits > 0) out.write(cur shl (8 - nbits))
        return out.toByteArray()
    }

    @Test
    fun alacEncodeMatchesBitByBitReference() {
        val rnd = java.util.Random(7)
        for (n in intArrayOf(0, 1, 2, 3, 351 * 2, 352 * 2)) {
            val pcm = ShortArray(n) { (rnd.nextInt(65536) - 32768).toShort() }
            val ref = referenceAlac(pcm)
            assertArrayEquals("n=$n", ref, AirPlayStreamer.encodeALACUncompressed(pcm))
            assertEquals("n=$n", ref.size, AirPlayStreamer.alacUncompressedSize(n))
            // 使い回す配列に書いても同じ(前の中身が残っていても上書きされる)
            val reused = ByteArray(ref.size) { 0x5A }
            AirPlayStreamer.encodeALACUncompressedInto(pcm, reused)
            assertArrayEquals("n=$n reused", ref, reused)
        }
        // 端の値
        val edge = ShortArray(352 * 2) { if (it % 2 == 0) Short.MIN_VALUE else Short.MAX_VALUE }
        assertArrayEquals(referenceAlac(edge), AirPlayStreamer.encodeALACUncompressed(edge))
    }
}
