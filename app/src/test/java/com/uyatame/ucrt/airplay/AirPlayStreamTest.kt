package com.uyatame.ucrt.airplay

import com.uyatame.ucrt.player.AlacDecoder
import java.io.ByteArrayOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 3 (UDP 受信 + 復号 + ALAC デコード + PcmDecoder) の単体テスト。 */
class AirPlayStreamTest {

    // ---------- RAOP 復号 ----------

    @Test
    fun decryptRaopRoundTrip() {
        val key = ByteArray(16) { it.toByte() }
        val iv = ByteArray(16) { (0xA0 + it).toByte() }
        val plain = ByteArray(53) { (it * 7 % 251).toByte() }
        // 先頭 48 バイトを CBC 暗号化し、端数 5 バイトは生のまま付ける (RAOP の形)。
        val cipher = Cipher.getInstance("AES/CBC/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val wire = cipher.doFinal(plain, 0, 48) + plain.copyOfRange(48, 53)
        val out = AirPlayStream.decryptRaop(key, iv, wire)
        assertArrayEquals(plain, out)
    }

    @Test
    fun decryptRaopShortPayloadUnchanged() {
        val key = ByteArray(16) { 1 }
        val iv = ByteArray(16) { 2 }
        val payload = byteArrayOf(9, 8, 7)
        assertArrayEquals(payload, AirPlayStream.decryptRaop(key, iv, payload))
    }

    // ---------- タイミング応答 ----------

    @Test
    fun timingResponseShape() {
        val req = ByteArray(32)
        req[0] = 0x80.toByte()
        req[1] = 0xD2.toByte()
        for (i in 0 until 8) req[24 + i] = (0x11 * (i + 1)).toByte()
        val res = AirPlayStream.buildTimingResponse(req, 32)!!
        assertEquals(0x80.toByte(), res[0])
        assertEquals(0xD3.toByte(), res[1])
        assertArrayEquals(req.copyOfRange(24, 32), res.copyOfRange(8, 16))
        assertNull(AirPlayStream.buildTimingResponse(req, 16))
        // 送信元からの答え(0xD3)には答えない(答え合いが止まらなくなるため)
        assertNull(AirPlayStream.buildTimingResponse(res, 32))
    }

    @Test
    fun timingRequestShape() {
        val q = AirPlayStream.buildTimingRequest()
        assertEquals(32, q.size)
        assertEquals(0x80.toByte(), q[0])
        assertEquals(0xD2.toByte(), q[1])
        assertEquals(0x07.toByte(), q[3])
        // 送った時刻(NTP の秒)が入っている
        val sec = ((q[24].toLong() and 0xFF) shl 24) or ((q[25].toLong() and 0xFF) shl 16) or ((q[26].toLong() and 0xFF) shl 8) or (q[27].toLong() and 0xFF)
        assert(sec > 3_800_000_000L)
        // こちらの問い合わせに、受信側の応答の作り方で答えると、送った時刻が origin に入る
        val res = AirPlayStream.buildTimingResponse(q, 32)!!
        assertArrayEquals(q.copyOfRange(24, 32), res.copyOfRange(8, 16))
    }

    // ---------- ALAC 生フレーム ----------

    private class BitWriter {
        private val out = ByteArrayOutputStream()
        private var cur = 0
        private var nbits = 0

        fun bits(value: Int, n: Int) {
            for (i in n - 1 downTo 0) {
                cur = (cur shl 1) or ((value ushr i) and 1)
                if (++nbits == 8) {
                    out.write(cur)
                    cur = 0
                    nbits = 0
                }
            }
        }

        fun finish(): ByteArray {
            if (nbits > 0) out.write(cur shl (8 - nbits))
            return out.toByteArray()
        }
    }

    /** 読み取りをしない RandomInput (openRaw 専用)。 */
    private object NoInput : com.uyatame.ucrt.player.RandomInput {
        override val size: Long = 0
        override fun read(pos: Long, b: ByteArray, off: Int, len: Int): Int = -1
    }

    @Test
    fun alacRawUncompressedFrame() {
        val left = intArrayOf(1000, -2000, 3000, -4000)
        val right = intArrayOf(500, -500, 250, -250)
        val w = BitWriter()
        w.bits(1, 3) // ID_CPE
        w.bits(0, 4) // elementInstanceTag
        w.bits(0, 12) // unused
        w.bits(1, 4) // header: partial=0, bytesShifted=0, escape=1 (無圧縮)
        for (i in 0 until 4) {
            w.bits(left[i] and 0xFFFF, 16)
            w.bits(right[i] and 0xFFFF, 16)
        }
        w.bits(7, 3) // ID_END
        val frame = w.finish()

        val dec = AlacDecoder(NoInput)
        dec.openRaw(frameLength = 4, bitDepth = 16, pb = 40, mb = 10, kb = 14, channels = 2, sampleRate = 44100)
        val n = dec.decodePacket(frame, 0, frame.size)
        assertEquals(4, n)
        assertEquals(4, dec.blockSize)
        for (i in 0 until 4) {
            assertEquals("L[$i]", left[i], dec.samples[0][i])
            assertEquals("R[$i]", right[i], dec.samples[1][i])
        }
    }

    // ---------- PcmDecoder アダプタ ----------

    @Test
    fun pcmDecoderDeinterleavesAndFillsSilence() {
        val queue = AirPlayStream.FrameQueue(4)
        val dec = AirPlayPcmDecoder(queue, frameSamples = 352, prebufferFrames = 0)
        dec.open()
        // 2 サンプル分のフレーム (L=7,-9 / R=100,-100, 16bit LE インターリーブ)
        queue.offer(byteArrayOf(7, 0, 100, 0, -9, -1, -100, -1))
        assertTrue(dec.decodeNext())
        assertEquals(2, dec.blockSize)
        assertEquals(7, dec.samples[0][0])
        assertEquals(-9, dec.samples[0][1])
        assertEquals(100, dec.samples[1][0])
        assertEquals(-100, dec.samples[1][1])
        // 空のときは無音ブロックでつなぐ
        assertTrue(dec.decodeNext())
        assertEquals(352, dec.blockSize)
        assertEquals(0, dec.samples[0][0])
        assertEquals(2L + 352, dec.frameSample + dec.blockSize)
        dec.close()
        assertTrue(!dec.decodeNext())
    }

    @Test
    fun pcmDecoderBuffersBeforePlayingAndAfterUnderrun() {
        val queue = AirPlayStream.FrameQueue(16)
        val dec = AirPlayPcmDecoder(queue, frameSamples = 2, prebufferFrames = 3)
        val one = byteArrayOf(1, 0, 2, 0, 3, 0, 4, 0)
        // 2 フレームでは足りないので、まだ無音
        queue.offer(one); queue.offer(one)
        assertTrue(dec.decodeNext())
        assertEquals(0, dec.samples[0][0])
        assertEquals(2, queue.size())
        // 3 フレームたまったら鳴らし始める
        queue.offer(one)
        assertTrue(dec.decodeNext())
        assertEquals(1, dec.samples[0][0])
        assertTrue(dec.decodeNext())
        assertTrue(dec.decodeNext())
        assertEquals(0, queue.size())
        // 途切れたら無音を出し、またたまるまで待つ
        assertTrue(dec.decodeNext())
        assertEquals(0, dec.samples[0][0])
        queue.offer(one)
        assertTrue(dec.decodeNext())
        assertEquals(0, dec.samples[0][0])
        assertEquals(1, queue.size())
        dec.close()
    }
    @Test
    fun pcmDecoderTrimsToTargetAndBuffersMoreAfterQuickUnderrun() {
        val queue = AirPlayStream.FrameQueue(256)
        // 25 フレームためる。150(75 の 2 倍)より多くたまったら、40 まで 1 回に 1 フレームずつすぐ捨てる
        val dec = AirPlayPcmDecoder(queue, frameSamples = 2)
        val one = byteArrayOf(1, 0, 2, 0, 3, 0, 4, 0)
        repeat(151) { queue.offer(one) }
        repeat(57) { assertTrue(dec.decodeNext()) }
        assertEquals(56L, dec.trimmed)
        assertEquals(38, queue.size())
        // 始めた直後(約 2 秒)の途切れでは、ためる量を増やさない(送信側が送り始めたところのため)
        while (queue.size() > 0) dec.decodeNext()
        assertTrue(dec.decodeNext())
        assertEquals(1L, dec.underruns)
        assertEquals(25, dec.prebufferTarget())
        // しばらく鳴らしたあと、鳴らし直してすぐ途切れたら、ためる量を少し増やす
        repeat(300) { queue.offer(one); dec.decodeNext() }
        while (queue.size() > 0) dec.decodeNext()
        repeat(25) { queue.offer(one) }
        repeat(26) { dec.decodeNext() }
        assertEquals(31, dec.prebufferTarget())
        dec.close()
    }

    @Test
    fun pcmDecoderKeepsShortBurstsAndTrimsOnlyLastingExcess() {
        val queue = AirPlayStream.FrameQueue(256)
        val dec = AirPlayPcmDecoder(queue, frameSamples = 2)
        val one = byteArrayOf(1, 0, 2, 0, 3, 0, 4, 0)
        // 一時的に 120 たまっても(75 は超えるが 150 以下)、すぐには捨てない
        repeat(120) { queue.offer(one) }
        repeat(30) { assertTrue(dec.decodeNext()) }
        assertEquals(0L, dec.trimmed)
        // 約 5 秒(625 フレーム)ずっと余っていたら、余りを少しずつ捨てる
        // (取り出す前の量は一番少なくて 91。ためる量 25 + 8 = 33 を残して、58 だけ捨てる)
        repeat(AirPlayPcmDecoder.TRIM_WINDOW + 480) { queue.offer(one); dec.decodeNext() }
        assertEquals(58L, dec.trimmed)
        assertEquals(32, queue.size())
        dec.close()
    }

    @Test
    fun pcmDecoderPrimesSilenceUntilOutputRuns() {
        val queue = AirPlayStream.FrameQueue(16)
        val dec = AirPlayPcmDecoder(queue, frameSamples = 2, prebufferFrames = 1)
        val one = byteArrayOf(1, 0, 2, 0, 3, 0, 4, 0)
        repeat(5) { queue.offer(one) }
        dec.outputRunning = false
        // 出力が鳴り始めるまでは無音で満たし、受け取った音は使わない
        repeat(10) { assertTrue(dec.decodeNext()); assertEquals(0, dec.samples[0][0]) }
        assertEquals(5, queue.size())
        dec.outputRunning = true
        assertTrue(dec.decodeNext())
        assertEquals(1, dec.samples[0][0])
        dec.close()
    }

    // ---------- 送信側の sync に合わせる ----------

    private fun frameOf(v: Int): ByteArray = byteArrayOf(v.toByte(), 0, v.toByte(), 0, v.toByte(), 0, v.toByte(), 0)

    @Test
    fun syncedStartSkipsLateFramesInsteadOfFastForward() {
        val queue = AirPlayStream.FrameQueue(64)
        val dec = AirPlayPcmDecoder(queue, frameSamples = 2)
        dec.outputAheadMs = 0
        // 1 フレーム = 352 サンプルの時刻。0〜19 番を入れ、送信側では 10 番を鳴らしているべきとする
        for (i in 0 until 20) queue.offer(frameOf(i + 1), i * 352L)
        queue.setSync(10 * 352L)
        assertTrue(dec.decodeNext())
        // 遅れていたフレームは鳴らさずに捨て、10 番(値 11)のあたりから鳴らす(約 12 ms のずれは許すので 9 番からのこともある)。
        // そのあとは 1 フレームずつ順に鳴らし、途中を間引いて速めたりしない
        val first = dec.samples[0][0]
        assertTrue("first=$first", first in 10..11)
        assertTrue(dec.decodeNext())
        assertEquals(first + 1, dec.samples[0][0])
        assertEquals(0L, dec.trimmed)
        dec.close()
    }

    @Test
    fun syncedStartWaitsForEarlyFrames() {
        val queue = AirPlayStream.FrameQueue(64)
        val dec = AirPlayPcmDecoder(queue, frameSamples = 2)
        dec.outputAheadMs = 0
        // 先頭のフレームは 30 ms 先の時刻: それまでは無音で待つ
        for (i in 0 until 10) queue.offer(frameOf(i + 1), 1323L + i * 352L)
        queue.setSync(0)
        assertTrue(dec.decodeNext())
        assertEquals(0, dec.samples[0][0])
        var played = -1
        for (k in 0 until 40) {
            dec.decodeNext()
            if (dec.samples[0][0] != 0) { played = dec.samples[0][0]; break }
        }
        assertEquals(1, played)
        assertEquals(10, queue.size() + 1)
        dec.close()
    }

    @Test
    fun flushResetsBufferState() {
        val queue = AirPlayStream.FrameQueue(64)
        val dec = AirPlayPcmDecoder(queue, frameSamples = 2)
        val one = byteArrayOf(1, 0, 2, 0, 3, 0, 4, 0)
        repeat(300) { queue.offer(one); dec.decodeNext() }
        while (queue.size() > 0) dec.decodeNext()
        repeat(25) { queue.offer(one) }
        repeat(26) { dec.decodeNext() }
        assertEquals(31, dec.prebufferTarget())
        // FLUSH(受信側で捨て直し)のあとは、ためる量を初めの値に戻す
        queue.clear(keepSync = false)
        queue.offer(one)
        dec.decodeNext()
        assertEquals(25, dec.prebufferTarget())
        dec.close()
    }

    @Test
    fun untrustworthySyncFallsBackToBufferInsteadOfSkippingForever() {
        val queue = AirPlayStream.FrameQueue(500)
        val dec = AirPlayPcmDecoder(queue, frameSamples = 2)
        dec.outputAheadMs = 0
        // 送り元の sync が、届く音よりずっと先を指している(どのフレームも「遅れている」ことになる)
        for (i in 0 until 300) queue.offer(frameOf((i % 100) + 1), i * 352L)
        queue.setSync(10_000_000L)
        // 2 秒分(250 フレーム)より多く捨てたら sync を当てにせず、残りをためた量で鳴らす
        var played = false
        for (k in 0 until 10) {
            dec.decodeNext()
            if (dec.samples[0][0] != 0) { played = true; break }
        }
        assertTrue(played)
        assertTrue(queue.size() > 0)
        dec.close()
    }

    @Test
    fun syncJitterDoesNotMoveTheTarget() {
        val q = AirPlayStream.FrameQueue(16)
        // 1 秒ごとの sync。届くまでの時間が 0〜200 ms でゆれる(遅れて届いた sync ほど古い位置を指す)
        val delays = longArrayOf(150, 20, 200, 90, 5, 180, 60, 130)
        val base = 1_000_000_000_000L
        for ((i, dms) in delays.withIndex()) {
            val sentAt = base + i * 1_000_000_000L
            q.setSync(1000L + i * 44100L, sentAt + dms * 1_000_000L)
        }
        // 8 秒の時点で鳴っているべき位置は 1000 + 8 * 44100。いちばん早く届いた(5 ms)sync を基準にするので、ずれは 5 ms ほど
        val t = q.targetRtp(0, base + 8 * 1_000_000_000L)
        val expected = 1000L + 8 * 44100L
        assertTrue("diff ${t - expected}", Math.abs(t - expected) <= 44100L * 6 / 1000)
        // 遅れて届いた sync がもう 1 つ来ても、基準は動かない
        q.setSync(1000L + 8 * 44100L, base + 8 * 1_000_000_000L + 190_000_000L)
        assertEquals(t, q.targetRtp(0, base + 8 * 1_000_000_000L))
    }
}
