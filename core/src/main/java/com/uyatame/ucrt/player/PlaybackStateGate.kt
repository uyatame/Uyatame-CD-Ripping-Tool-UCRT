package com.uyatame.ucrt.player

/**
 * メディアセッションへ再生の状態を送るかを決める(本家・Legacy で共通)。
 * 曲・再生中か・位置が、前回送った状態の続きのまま(位置のずれが 1 秒未満)なら送らない。
 * 状態を送るたびに、Bluetooth の機器・車・ロック画面へ知らせが飛ぶので、同じ知らせを何度も送らないため
 */
class PlaybackStateGate(private val clock: () -> Long = { System.nanoTime() / 1_000_000L }) {
    private var key: Any? = null
    private var playing = false
    private var pos = 0L
    private var at = 0L
    private var has = false

    /** 送るべきなら true(そのときは今の状態を覚える) */
    @Synchronized
    fun changed(trackKey: Any?, isPlaying: Boolean, positionMs: Long): Boolean {
        val now = clock()
        if (has && trackKey == key && isPlaying == playing) {
            val expected = if (playing) pos + (now - at) else pos
            if (Math.abs(positionMs - expected) < TOLERANCE_MS) return false
        }
        key = trackKey
        playing = isPlaying
        pos = positionMs
        at = now
        has = true
        return true
    }

    @Synchronized
    fun reset() {
        has = false
        key = null
    }

    companion object {
        const val TOLERANCE_MS = 1000L
    }
}
