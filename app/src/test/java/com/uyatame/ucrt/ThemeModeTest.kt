package com.uyatame.ucrt

import com.uyatame.ucrt.data.effectiveThemeMode
import org.junit.Assert.assertEquals
import org.junit.Test

class ThemeModeTest {
    @Test fun oldDarkThemeBecomesDarkMode() { for (m in 0..2) assertEquals(2, effectiveThemeMode("sumi", m)) }

    @Test fun otherwiseTheChosenModeIsUsed() {
        for (t in listOf(null, "classic", "glass")) for (m in 0..2) assertEquals(m, effectiveThemeMode(t, m))
        assertEquals(2, effectiveThemeMode(null, 9))
    }
}
