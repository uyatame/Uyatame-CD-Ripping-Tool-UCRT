package com.uyatame.ucrt.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackStateGateTest {
    private var now = 0L
    private val gate = PlaybackStateGate { now }

    @Test
    fun skipsTheSameStateWhilePlayingOn() {
        assertTrue(gate.changed(1L, true, 0))
        now = 5000
        // 5 秒たって 5 秒の位置: 前回の続きなので送らない
        assertFalse(gate.changed(1L, true, 5000))
        // シーク(位置が飛んだ)・一時停止・曲が変わった: 送る
        assertTrue(gate.changed(1L, true, 60_000))
        assertTrue(gate.changed(1L, false, 60_000))
        now = 9000
        assertFalse(gate.changed(1L, false, 60_000))
        assertTrue(gate.changed(2L, false, 0))
    }

    @Test
    fun sendsAgainAfterReset() {
        assertTrue(gate.changed("a", false, 0))
        gate.reset()
        assertTrue(gate.changed("a", false, 0))
    }
}
