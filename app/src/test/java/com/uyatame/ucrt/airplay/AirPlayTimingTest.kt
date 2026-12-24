package com.uyatame.ucrt.airplay

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** 送信側が受信機の時刻の問い合わせ(0x52)へ返す答え(0xD3)の形 */
class AirPlayTimingTest {

    @Test
    fun responseEchoesOriginAndStampsNow() {
        // UxPlay の問い合わせと同じ形: 80 d2 00 07、[24] に受信機の送り時刻
        val req = ByteArray(32)
        req[0] = 0x80.toByte(); req[1] = 0xD2.toByte(); req[3] = 7
        val origin = ByteArray(8) { (0x11 * (it + 1)).toByte() }
        origin.copyInto(req, 24)
        val now = 0x0123_4567_89AB_CDEFL
        val res = AirPlaySender.timingResponse(req, now)
        assertEquals(32, res.size)
        assertEquals(0x80.toByte(), res[0])
        assertEquals(0xD3.toByte(), res[1])
        assertEquals(7.toByte(), res[3])
        // [8] = 問い合わせの送り時刻(受信機はこれで自分の問い合わせと照らし合わせる)
        assertArrayEquals(origin, res.copyOfRange(8, 16))
        val nowBytes = ByteArray(8) { (now ushr (56 - 8 * it)).toByte() }
        assertArrayEquals(nowBytes, res.copyOfRange(16, 24))
        assertArrayEquals(nowBytes, res.copyOfRange(24, 32))
    }

    @Test
    fun ntpNowIsCurrentWallClock() {
        val ntp = AirPlaySender.ntpNow()
        val sec = ntp ushr 32
        val expect = System.currentTimeMillis() / 1000 + 2208988800L
        assert(kotlin.math.abs(sec - expect) <= 1) { "ntp sec $sec vs $expect" }
    }
}
