package com.uyatame.ucrt

import org.junit.Assert.assertEquals
import org.junit.Test

class EnglishCountTest {
    @Test fun singularOnlyForOne() {
        assertEquals("1 song · 0:20", EnglishCount.fix("1 songs · 0:20"))
        assertEquals("1 folder added", EnglishCount.fix("1 folders added"))
        assertEquals("Added 1 song to favorites", EnglishCount.fix("Added 1 songs to favorites"))
        assertEquals("4 albums · 1 song", EnglishCount.fix("4 albums · 1 songs"))
        // 1 以外・数字の続き・小数はそのまま
        assertEquals("11 songs", EnglishCount.fix("11 songs"))
        assertEquals("21 songs", EnglishCount.fix("21 songs"))
        assertEquals("2.1 songs", EnglishCount.fix("2.1 songs"))
        assertEquals("7 songs · 2:11", EnglishCount.fix("7 songs · 2:11"))
        assertEquals("1 song", EnglishCount.fix("1 song"))
    }
}
