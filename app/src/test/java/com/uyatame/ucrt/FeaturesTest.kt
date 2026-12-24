package com.uyatame.ucrt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 使う機能の設定の読み書き */
class FeaturesTest {
    @Test fun emptyMeansEverythingOn() {
        val off = Features.parseOff("")
        for (id in Features.ALL) assertTrue(id, Features.on(off, id))
    }

    @Test fun toggleAndKeepOrder() {
        var s = ""
        s = Features.toggle(s, Features.CAST, use = false)
        s = Features.toggle(s, Features.STREAMING, use = false)
        assertEquals("streaming,cast", s)
        assertFalse(Features.on(Features.parseOff(s), Features.CAST))
        s = Features.toggle(s, Features.CAST, use = true)
        assertEquals("streaming", s)
    }

    @Test fun unknownNamesAreIgnored() {
        assertEquals(setOf(Features.NAS), Features.parseOff("nas, foo ,,"))
    }

    @Test fun navTabsAndHelpTermsMapToFeatures() {
        assertEquals(Features.UPSAMPLE, Features.ofNavTab(NavTabs.UPSAMPLE))
        assertEquals(null, Features.ofNavTab(NavTabs.LIBRARY))
        assertEquals(Features.UPSAMPLE, Features.ofHelpTerm("dsre_engine"))
        assertEquals(null, Features.ofHelpTerm("dar"))
    }
}
