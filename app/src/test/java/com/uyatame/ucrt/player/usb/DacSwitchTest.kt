package com.uyatame.ucrt.player.usb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** PCM と DSD の切り替えの待ち時間と、DoP の無音 */
class DacSwitchTest {
    @Test
    fun waitsOnlyWhenTheFamilyChanges() {
        val ms = 1200L
        // PCM → DSD(ネイティブ・DoP)、DSD → PCM は待つ
        assertEquals(ms, DacSwitch.settleMs(false, true, ms))
        assertEquals(ms, DacSwitch.settleMs(true, false, ms))
        // 同じ仲間どうしは待たない
        assertEquals(0L, DacSwitch.settleMs(false, false, ms))
        assertEquals(0L, DacSwitch.settleMs(true, true, ms))
        // 開いたばかり(前が分からない): DSD の仲間を送るときだけ待つ(それまで Android が PCM で使っていたため)
        assertEquals(ms, DacSwitch.settleMs(null, true, ms))
        assertEquals(0L, DacSwitch.settleMs(null, false, ms))
    }

    @Test
    fun dopCountsAsDsdFamily() {
        // 報告された順: DSD512 を PCM に変換 → DSD256 を DoP で送る。以前は DoP を PCM と見ていて待たなかった
        val pcm = DacFormat(176400, 2, 4, 32)
        val dop = DacFormat(705600, 2, 4, 24, dop = true)
        val native = DacFormat(352800, 2, 4, 32, dsd = true)
        assertTrue(dop.dsdFamily)
        assertTrue(native.dsdFamily)
        assertEquals(1200L, DacSwitch.settleMs(pcm.dsdFamily, dop.dsdFamily, 1200L))
        assertEquals(1200L, DacSwitch.settleMs(pcm.dsdFamily, native.dsdFamily, 1200L))
        // 同じ周波数・ビット数でも、PCM と DoP は別の形式として送り直す(DAC が切り替えるのを待つため)
        val pcmSame = DacFormat(705600, 2, 4, 24)
        assertTrue(!pcmSame.same(dop))
    }

    @Test
    fun parsesPerDacSettings() {
        val m = DacSwitch.parse("20b1:000a=2500, 262A:9302=0,bad,1234=5,abcd:ef01=99999")
        assertEquals(2500L, m["20b1:000a"])
        assertEquals(0L, m["262a:9302"])
        // 上限で止める・壊れたところは飛ばす
        assertEquals(DacSwitch.MAX_SETTLE_MS, m["abcd:ef01"])
        assertEquals(3, m.size)
        assertEquals(m, DacSwitch.parse(DacSwitch.format(m)))
        assertTrue(DacSwitch.parse("").isEmpty())
        assertTrue(DacSwitch.parse(null).isEmpty())
    }

    @Test
    fun dopSilenceAlternatesMarkersAcrossCalls() {
        // 32bit の器(下位 1 バイトは 0)、2 チャンネル
        val slot = 4
        val buf = ByteArray(3 * 2 * slot)
        var last = DacSwitch.writeDopSilence(buf, 0, 3, 2, slot, DacSwitch.DOP_MARK_B)
        val marks = (0 until 3).map { f -> buf[f * 2 * slot + slot - 1].toInt() and 0xFF }
        assertEquals(listOf(0x05, 0xFA, 0x05), marks)
        // 左右は同じ目印
        for (f in 0 until 3) assertEquals(buf[f * 2 * slot + slot - 1], buf[f * 2 * slot + 2 * slot - 1])
        // 中身は DSD の無音(0x69)、下位は 0
        assertEquals(0, buf[0].toInt())
        assertEquals(0x69, buf[1].toInt())
        assertEquals(0x69, buf[2].toInt())
        // 続けて書くと、目印の並びがとぎれない
        val more = ByteArray(2 * slot)
        last = DacSwitch.writeDopSilence(more, 0, 1, 2, slot, last)
        assertEquals(0xFA, more[slot - 1].toInt() and 0xFF)
        assertEquals(0xFA, last)
        // 24bit の器
        val b3 = ByteArray(3)
        DacSwitch.writeDopSilence(b3, 0, 1, 1, 3, DacSwitch.DOP_MARK_A)
        assertEquals(listOf(0x69, 0x69, 0xFA), b3.map { it.toInt() and 0xFF })
    }
}
