package com.uyatame.ucrt.airplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AirPlayDacpTest {
    @Test
    fun parsesControlServiceName() {
        assertEquals("14B1BCD2A2D3F2B1", dacpIdOf("iTunes_Ctrl_14b1bcd2a2d3f2b1"))
        assertEquals("ABC", dacpIdOf("itunes_ctrl_ABC"))
        assertNull(dacpIdOf("Living Room"))
        assertNull(dacpIdOf(null))
    }
}
