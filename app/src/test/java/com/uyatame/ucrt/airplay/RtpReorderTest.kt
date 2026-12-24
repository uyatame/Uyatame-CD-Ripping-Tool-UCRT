package com.uyatame.ucrt.airplay

import org.junit.Assert.assertEquals
import org.junit.Test

/** AirPlay 受信の並べ直しと、送り直しの頼み方 */
class RtpReorderTest {
    private class Rec(window: Int) {
        val out = ArrayList<Int>() // 出した番号(無音は -1)
        val asks = ArrayList<Pair<Int, Int>>()
        val r = RtpReorder(window, { out += seqOf(it) }, { out += -1 }, { f, c -> asks += f to c })
        fun put(seq: Int) = r.onPacket(seq, pkt(seq))
    }

    @Test
    fun inOrderPassesThrough() {
        val t = Rec(24)
        for (s in 100 until 110) t.put(s)
        assertEquals((100 until 110).toList(), t.out)
        assertEquals(0, t.asks.size)
    }

    @Test
    fun reordersAndAsksForEveryGap() {
        val t = Rec(24)
        t.put(10)
        t.put(12) // 11 が抜けた
        t.put(13)
        t.put(15) // 14 も抜けた(待っている分があっても頼む)
        assertEquals(listOf(11 to 1, 14 to 1), t.asks)
        t.put(11)
        t.put(14)
        assertEquals(listOf(10, 11, 12, 13, 14, 15), t.out)
        // 遅れて届いた・2 回届いたものは捨てる
        t.put(12)
        assertEquals(1L, t.r.late)
    }

    @Test
    fun retriesOnceThenFillsSilence() {
        val t = Rec(8)
        t.put(0)
        for (s in 2..5) t.put(s) // 1 が抜けたまま、半分(4)先まで届いた
        assertEquals(listOf(1 to 1, 1 to 1), t.asks)
        assertEquals(1L, t.r.retries)
        for (s in 6..10) t.put(s) // 窓(8)を超えたので、1 は無音で埋める
        assertEquals(listOf(0, -1, 2, 3, 4, 5, 6, 7, 8, 9, 10), t.out)
        assertEquals(1L, t.r.lost)
        assertEquals(2, t.asks.size)
    }

    @Test
    fun handlesSequenceWrap() {
        val t = Rec(24)
        t.put(65534)
        t.put(0) // 65535 が抜けた(一周をまたぐ)
        assertEquals(listOf(65535 to 1), t.asks)
        t.put(1)
        t.put(65535)
        assertEquals(listOf(65534, 65535, 0, 1), t.out)
        assertEquals(0L, t.r.lost)
    }

    @Test
    fun bigJumpRestartsInsteadOfFillingMinutesOfSilence() {
        val t = Rec(24)
        t.put(100)
        t.put(20000)
        t.put(20001)
        assertEquals(listOf(100, 20000, 20001), t.out)
        assertEquals(1L, t.r.resyncs)
        assertEquals(0L, t.r.lost)
    }

    companion object {
        fun pkt(seq: Int) = ByteArray(16).also { it[2] = (seq shr 8).toByte(); it[3] = seq.toByte() }
        fun seqOf(p: ByteArray) = ((p[2].toInt() and 0xFF) shl 8) or (p[3].toInt() and 0xFF)
    }
}
