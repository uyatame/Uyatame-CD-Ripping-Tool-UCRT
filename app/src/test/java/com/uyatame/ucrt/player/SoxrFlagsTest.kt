package com.uyatame.ucrt.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SoxrFlagsTest {
    @Test
    fun phaseFlagsMatchSoxrHeader() {
        assertEquals(0x00, Soxr.recipeFlags(0, false))
        assertEquals(0x10, Soxr.recipeFlags(1, false))
        assertEquals(0x30, Soxr.recipeFlags(2, false))
        assertEquals(0x70, Soxr.recipeFlags(2, true))
        assertEquals(0x40, Soxr.recipeFlags(9, true))
    }
}
