package com.uyatame.ucrt.player

import com.uyatame.ucrt.player.dsd.FiioDsd
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** FIIO の内蔵 DAC で、PCM の曲の出力を作り直す条件 */
class FiioReloadTest {
    private val m21 = FiioDsd.Info(true, "", "true", "", "", "FiiO M21")
    private val noDsd = FiioDsd.Info(true, "", "false", "", "", "FiiO M21")
    private val other = FiioDsd.Info(false, "", "", "", "", "Pixel 8")
    private fun speed(i: FiioDsd.Info, dar: Int, rate: Int) = FiioDsd.reloadPcm(true, false, dar, rate, i)
    private fun mode(i: FiioDsd.Info, dar: Int) = FiioDsd.reloadPcm(false, true, dar, 44100, i)

    /** 速さを変えたとき・元に戻したときのどちらも(一時停止中でも、すぐに開き直せるように) */
    @Test fun speedChanged() {
        assertTrue(speed(m21, 1, 44100))
        assertTrue(speed(noDsd, 1, 44100))
        assertTrue(speed(m21, 0, 384000))
        assertFalse(speed(m21, 0, 44100))
        assertFalse(speed(m21, 0, 192000))
    }

    @Test fun dsdModeDuringConversion() {
        assertTrue(mode(m21, 2))
        assertFalse(mode(m21, 1))
        assertFalse(mode(noDsd, 2))
    }

    @Test fun otherPhonesAreUntouched() {
        assertFalse(speed(other, 1, 384000))
        assertFalse(mode(other, 2))
        assertFalse(FiioDsd.reloadPcm(false, false, 2, 384000, m21))
    }
}
