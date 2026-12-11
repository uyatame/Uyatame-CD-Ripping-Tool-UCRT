package com.uyatame.ucrt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** ヘルプ(用語の説明)の言葉の並びと、探し方 */
class HelpTermsTest {
    @Test fun idsAreUnique() {
        val ids = HelpTerms.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test fun everyTermHasTextInBothLanguages() {
        for (dir in listOf("values", "values-ja")) {
            val xml = File("../core/src/main/res/$dir/strings.xml").readText()
            for (t in HelpTerms.all) {
                assertTrue("$dir: help_${t.id}_t", "name=\"help_${t.id}_t\"" in xml)
                assertTrue("$dir: help_${t.id}_b", "name=\"help_${t.id}_b\"" in xml)
            }
        }
    }

    @Test fun searchMatchesTitleOrBodyIgnoringCaseAndWidth() {
        assertTrue(HelpTerms.matches("", "DAR", "x"))
        assertTrue(HelpTerms.matches("dar", "DAR", "アップサンプリング"))
        assertTrue(HelpTerms.matches("ＤＳＤ", "DoP", "DSD のデータを PCM に包む"))
        assertTrue(HelpTerms.matches("DSD　PCM", "DoP", "DSD のデータを PCM に包む"))
        assertFalse(HelpTerms.matches("dsd usb", "DoP", "DSD のデータを PCM に包む"))
        assertTrue(HelpTerms.matches("ビット", "ビットパーフェクト", ""))
    }
}
