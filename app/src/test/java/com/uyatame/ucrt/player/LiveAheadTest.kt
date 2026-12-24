package com.uyatame.ucrt.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 生の音(AirPlay 受信)を、まとめて計算する変換を通して USB DAC へ出すとき、DAC へ渡す音が途切れないか */
class LiveAheadTest {
    /**
     * 352 サンプルずつ、書きためが limit(held) を超えないように書く再生側と、4 ms ごとに同じ量を取り出す DAC を、
     * 時刻を進めながら模擬する。変換は block サンプルたまるごとにまとめて出す。鳴り始めてから 10 秒の途切れの回数を返す
     */
    private fun underruns(block: Int, limitMs: (Long) -> Long, meter: HoldMeter = HoldMeter()): Int {
        val rate = 44100
        val inflight = 48 * rate / 1000 // USB の転送に入っていて、まだ鳴り終えていない分
        var written = 0L; var held = 0; var ring = 0L; var taken = 0L
        var bad = 0
        for (tick in 0 until 5000) { // 2 ms ずつ
            val now = tick * 2L
            while (true) {
                val played = maxOf(0L, taken - inflight)
                if ((written - played) * 1000 / rate > limitMs(meter.maxMs)) break
                written += 352
                held += 352
                var out = 0
                while (held >= block) { held -= block; out += block }
                meter.add(352, rate, out, rate)
                ring += out
            }
            val need = now * rate / 1000 - taken
            if (need > 0) {
                val k = minOf(need, ring)
                if (k < need && now > 1000) bad++
                ring -= k; taken += need
                // (足りない分は無音なので、鳴った分には数えない)
                if (k < need) written += need - k
            }
        }
        return bad
    }

    @Test fun holdIsMeasured() {
        val m = HoldMeter()
        repeat(100) { i -> m.add(352, 44100, if (i % 20 == 19) 352 * 20 * 8 else 0, 352800) }
        assertEquals(151L, m.maxMs, 2L)
        m.drained()
        assertTrue(m.maxMs > 100)
    }

    private fun assertEquals(a: Long, b: Long, d: Long) = assertTrue("$a != $b", Math.abs(a - b) <= d)

    @Test fun steepResamplerDoesNotStarveTheDac() {
        val block = 170 * 44100 / 1000
        // 以前(0.2 秒で固定)は途切れる。抱え込む分を足すと途切れない
        assertTrue(underruns(block, { 200L }) > 0)
        assertEquals(0, underruns(block, { 200L + it }))
        // 抱え込まない変換では、上限は今までどおり
        val m = HoldMeter()
        assertEquals(0, underruns(352, { 200L + it }, m))
        assertTrue(m.maxMs <= 8)
    }
}
