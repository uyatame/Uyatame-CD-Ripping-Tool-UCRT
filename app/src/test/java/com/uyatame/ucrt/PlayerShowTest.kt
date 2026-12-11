package com.uyatame.ucrt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 再生画面に出すものの設定の読み書き */
class PlayerShowTest {
    @Test fun emptyShowsEverything() = assertTrue(PlayerShow.parseHidden("").isEmpty())

    @Test fun toggleKeepsOrderAndIgnoresUnknown() {
        var s = PlayerShow.toggle("", PlayerShow.COUNT, show = false)
        s = PlayerShow.toggle(s, PlayerShow.CHIPS, show = false)
        assertEquals("chips,count", s)
        assertEquals(setOf(PlayerShow.DAR), PlayerShow.parseHidden("dar,unknown"))
        assertEquals("chips", PlayerShow.toggle(s, PlayerShow.COUNT, show = true))
    }

    @Test fun simpleKeepsTheFormat() = assertTrue(PlayerShow.FORMAT !in PlayerShow.SIMPLE_HIDDEN)
}
