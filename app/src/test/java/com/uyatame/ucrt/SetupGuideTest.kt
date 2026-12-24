package com.uyatame.ucrt

import com.uyatame.ucrt.SetupGuide.Mode
import org.junit.Assert.assertEquals
import org.junit.Test

class SetupGuideTest {
    @Test fun newUserSeesWelcome() {
        assertEquals(Mode.First, SetupGuide.mode(0, done = false, anyPrefs = false))
        // 途中で閉じて開き直しても、更新した人とは間違えない
        assertEquals(Mode.First, SetupGuide.mode(SetupGuide.STARTED, done = false, anyPrefs = true))
    }

    @Test fun updatedUserSeesNewsOnce() {
        // v0.9.0 には案内が無かった(設定だけがある)
        assertEquals(Mode.Update, SetupGuide.mode(0, done = false, anyPrefs = true))
        // テスト版で案内を終えていた
        assertEquals(Mode.Update, SetupGuide.mode(0, done = true, anyPrefs = true))
        assertEquals(Mode.None, SetupGuide.mode(SetupGuide.VERSION, done = true, anyPrefs = true))
    }
}
