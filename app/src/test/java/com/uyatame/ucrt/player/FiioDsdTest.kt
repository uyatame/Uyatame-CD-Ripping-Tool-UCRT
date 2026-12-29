package com.uyatame.ucrt.player

import com.uyatame.ucrt.player.dsd.FiioDsd
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FiioDsdTest {
    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private fun pack(l: ByteArray, r: ByteArray, n: Int): ByteArray {
        val out = ByteArray((n + 3) / 4 * 8)
        assertEquals(out.size, FiioDsd.pack(arrayOf(l, r), 2, n, out))
        return out
    }

    @Test fun matchesTheGuidesSampleCode() {
        // 資料: 入力は左 4 バイト・右 4 バイト、out = in[1],in[0],in[5],in[4],in[3],in[2],in[7],in[6]
        assertArrayEquals(b(1, 0, 5, 4, 3, 2, 7, 6), pack(b(0, 1, 2, 3), b(4, 5, 6, 7), 4))
    }

    @Test fun padsTheTailWithSilenceAndDoublesMono() {
        assertArrayEquals(b(0x69, 9, 0x69, 8, 0x69, 0x69, 0x69, 0x69), pack(b(9, 77), b(8, 77), 1))
        val out = ByteArray(8)
        FiioDsd.pack(arrayOf(b(1, 2, 3, 4)), 1, 4, out)
        assertArrayEquals(b(2, 1, 2, 1, 4, 3, 4, 3), out)
    }

    @Test fun ratesFollowTheGuide() {
        assertEquals(listOf(88200, 176400, 352800, 705600), listOf(64, 128, 256, 512).map { FiioDsd.trackRate(it * 44100, 512) })
        assertEquals(0, FiioDsd.trackRate(256 * 44100, 128))
        assertEquals(0, FiioDsd.trackRate(64 * 48000, 512))
        assertEquals(254, FiioDsd.encoding(31)); assertEquals(21, FiioDsd.encoding(30))
    }

    @Test fun usableOnlyOnFiio() {
        assertTrue(FiioDsd.Info(false, "FiiODPA", "true", "256", "").usable)
        // M17 の実機の値(DSD の申告は無いが、機種の表にある)
        val m17 = FiioDsd.Info(true, "sdm660q.fiio.dpa", "", "", "", "FiiO M17")
        assertTrue(m17.usable); assertEquals(256, m17.max)
        // 表にも無く、申告も無い機種へは送らない(自動で使うので、雑音を出さないように)
        assertTrue(FiioDsd.Info(true, "", "", "", "", "FiiO X9").fiio)
        assertFalse(FiioDsd.Info(true, "", "", "", "", "FiiO X9").usable)
        assertFalse(FiioDsd.Info(true, "FiiODPA", "false", "", "", "FiiO M21").usable)
        assertFalse(FiioDsd.Info(false, "", "", "", "").fiio)
        assertFalse(FiioDsd.Info(false, "", "true", "", "").usable)
        assertFalse(FiioDsd.Info(true, "FiiODPA", "false", "", "").usable)
        assertEquals(64, FiioDsd.Info(true, "FiiODPA", "true", "64", "").max)
    }

    @Test fun shownLimitFollowsTheModelTable() {
        fun of(model: String, dsd: String = "") = FiioDsd.Info(true, "FiiODPA", dsd, "", "768000", model)
        // M21: 種類 2 = 本体の出力(Android には 16bit / 48kHz と申告している)、4 = イヤホン
        assertEquals("32bit / 384kHz / DSD256", FiioDsd.maxSpec(2, of("FiiO M21", "true")))
        assertEquals("32bit / 384kHz / DSD256", FiioDsd.maxSpec(4, of("FiiO M17")))
        assertEquals("32bit / 768kHz / DSD512", FiioDsd.maxSpec(2, of("FiiO M27", "true")))
        assertEquals("192kHz / DSD128", FiioDsd.maxSpec(2, of("FiiO M7", "true")))
        assertEquals("32bit / 384kHz", FiioDsd.maxSpec(2, of("FiiO M21", "false")))
        // Bluetooth(8)・USB(11)・表に無い機種・ほかのメーカーは、今までどおり Android の申告
        assertEquals(null, FiioDsd.maxSpec(8, of("FiiO M21", "true")))
        assertEquals(null, FiioDsd.maxSpec(11, of("FiiO M21", "true")))
        assertEquals(null, FiioDsd.maxSpec(2, of("FiiO X9", "true")))
        assertEquals(null, FiioDsd.maxSpec(2, FiioDsd.Info(false, "", "", "", "", "M21")))
    }

    @Test fun higherPcmOnlyForTheBuiltInDac() {
        val listed = listOf(48000, 192000)
        val m17 = FiioDsd.Info(true, "sdm660q.fiio.dpa", "", "", "")
        val top = FiioDsd.Info(true, "FiiODPA", "true", "512", "768000")
        assertEquals(listOf(48000, 88200, 96000, 176400, 192000, 352800, 384000), FiioDsd.pcmRates(listed, 4, m17).sorted())
        // 192 kHz を超えるときだけ整数。Bluetooth・モノラルでは使わない
        assertEquals(22, FiioDsd.pcmEncoding(352800, 2, 4, m17))
        assertEquals(0, FiioDsd.pcmEncoding(192000, 2, 4, m17))
        assertEquals(0, FiioDsd.pcmEncoding(352800, 1, 4, m17))
        assertEquals(0, FiioDsd.pcmEncoding(352800, 2, 8, m17))
        // 申告が 768 kHz でも、内蔵 DAC へは 384 kHz まで
        assertEquals(384000, FiioDsd.pcmRates(listed, 4, top).max())
        assertEquals(0, FiioDsd.pcmEncoding(768000, 2, 4, top))
        assertEquals(listed, FiioDsd.pcmRates(listed, 8, top)) // Bluetooth
        assertEquals(listed, FiioDsd.pcmRates(listed, 4, FiioDsd.Info(false, "", "", "", "")))
    }

    @Test fun longerSilenceOnlyWhenTheDacWasIdle() {
        assertEquals(100, FiioDsd.leadMs(300))
        assertEquals(1000, FiioDsd.leadMs(60_000))
    }

    @Test fun limitsComeFromTheModel() {
        fun i(model: String, dsd: String = "512", pcm: String = "768000") = FiioDsd.Info(true, "FiiODPA", "true", dsd, pcm, model)
        assertEquals(384000 to 256, i("FiiO M21").let { it.pcmMax to it.max }) // 申告(USB 出力を含む)より表を優先
        assertEquals(768000 to 512, i("FIIO M27", "", "").let { it.pcmMax to it.max })
        assertEquals(192000 to 128, i("FiiO M7").let { it.pcmMax to it.max })
        assertEquals(384000 to 256, i("FiiO M11 Plus LTD").let { it.pcmMax to it.max })
        assertEquals(384000 to 256, i("JM21 MKII").let { it.pcmMax to it.max })
        assertEquals(384000 to 512, i("FiiO M99").let { it.pcmMax to it.max }) // 知らない機種は申告に従い、PCM は 384 kHz まで
        assertEquals(22, FiioDsd.pcmEncoding(768000, 2, 4, i("FiiO M27")))
        assertEquals(0, FiioDsd.pcmEncoding(352800, 2, 4, i("FiiO M7")))
    }

    @Test fun headScaleIsAPowerOfTwo() {
        assertEquals(1.0, FiioDsd.headScale(176400, 2000, 88200), 0.0)
        assertEquals(1.0, FiioDsd.headScale(150000, 2000, 88200), 0.0)
        assertEquals(0.5, FiioDsd.headScale(352800, 2000, 88200), 0.0)
        assertEquals(2.0, FiioDsd.headScale(88200, 2000, 88200), 0.0)
        assertEquals(1.0, FiioDsd.headScale(0, 2000, 88200), 0.0)
    }

    @Test fun neverSentToBluetoothOrUsb() {
        for (t in listOf(7, 8, 9, 11, 12, 22, 26, 27)) assertFalse(FiioDsd.routeOk(t))
        for (t in listOf(2, 3, 4)) assertTrue(FiioDsd.routeOk(t))
    }
}
