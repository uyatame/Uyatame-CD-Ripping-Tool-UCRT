package com.uyatame.ucrt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 下のメニューの設定: 標準・ストリーミングの自動表示・外せないタブ・前の版の設定・知らない名前 */
class NavTabsTest {
    @Test fun defaultIsLibraryAndDisc() {
        assertEquals(setOf("library", "disc"), NavTabs.parse(""))
        assertTrue(NavTabs.isDefault(""))
    }

    @Test fun defaultAddsStreamingWhileAirPlayOrSpotifyIsOn() {
        assertEquals(setOf("library", "disc", "streaming"), NavTabs.parse("", streamingOn = true))
    }

    @Test fun defaultAddsTabsOfFeaturesInUse() {
        // 自分で選ぶまでは、使っている機能のタブも出す(前の版から使っている人にも、寂しくならないように)
        assertEquals(setOf("library", "disc", "upsample", "aging"), NavTabs.parse("", upsampleOn = true, agingOn = true))
        assertEquals(setOf("library", "disc", "streaming", "upsample", "aging"), NavTabs.parse("", true, true, true))
        // 自分で選んだ設定は変えない
        assertEquals(setOf("library", "disc"), NavTabs.parse("library,disc", true, true, true))
    }

    @Test fun savedChoiceKeepsWhatWasChosenAndDropsHome() {
        // 自分で選んだ設定は、AirPlay・Spotify をオンにしても変えない。前の版の「home」は読み飛ばす
        assertEquals(setOf("library", "disc", "streaming", "upsample"), NavTabs.parse("home,library,disc,streaming,upsample"))
        assertEquals(setOf("library", "disc"), NavTabs.parse("library,disc", streamingOn = true))
    }

    @Test fun libraryCannotBeRemoved() {
        assertEquals("library,disc", NavTabs.toggle("", NavTabs.LIBRARY, false))
        // ホームは選べない(ホームアプリのときだけ、別に出す)
        assertEquals("library,disc", NavTabs.toggle("", NavTabs.HOME, true))
        // 前の版の「すべて隠す」(none)でも、ライブラリは出る
        assertEquals(setOf("library"), NavTabs.parse("none"))
    }

    @Test fun togglesKeepTheFixedOrder() {
        var s = NavTabs.toggle("", NavTabs.AGING, true)
        assertEquals("library,disc,aging", s)
        s = NavTabs.toggle(s, NavTabs.UPSAMPLE, true)
        assertEquals("library,disc,upsample,aging", s)
        s = NavTabs.toggle(s, NavTabs.STREAMING, true)
        assertEquals("library,disc,streaming,upsample,aging", s)
        assertTrue(NavTabs.isFull(s))
        s = NavTabs.toggle(s, NavTabs.DISC, false)
        assertEquals("library,streaming,upsample,aging", s)
    }

    @Test fun toggleFromDefaultStartsFromWhatIsShown() {
        assertEquals("library,disc,streaming,aging", NavTabs.toggle("", NavTabs.AGING, true, streamingOn = true))
    }

    @Test fun ignoresUnknownNames() {
        assertEquals(setOf("library", "disc"), NavTabs.parse("disc, foo ,"))
    }
}
