package com.uyatame.ucrt.meta

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

/** 更新の確認: リポジトリの名前を変える前でも後でも、リリースが見つかる */
class UpdateRepoTest {
    private val new = "uyatame/USB-CD-Ripping-Tool-UCRT"
    private val old = "uyatame/Uyatame-CD-Ripping-Tool-UCRT"

    @Test
    fun beforeRenameUsesOldName() {
        val asked = ArrayList<String>()
        assertEquals("old", UpdateCheck.firstFound { asked += it; if (it == old) "old" else null })
        assertEquals(listOf(new, old), asked)
    }

    @Test
    fun afterRenameUsesNewNameOnly() {
        val asked = ArrayList<String>()
        assertEquals("new", UpdateCheck.firstFound { asked += it; if (it == new) "new" else null })
        assertEquals(listOf(new), asked)
    }

    @Test
    fun onlyNotFoundTriesTheOtherName() {
        assertEquals(true, UpdateCheck.found(200))
        assertEquals(false, UpdateCheck.found(404))
        for (c in listOf(403, 429, 500, 503)) assertThrows(IOException::class.java) { UpdateCheck.found(c) }
    }

    @Test
    fun nothingFoundOrOffline() {
        assertNull(UpdateCheck.firstFound { null })
        assertThrows(IOException::class.java) { UpdateCheck.firstFound { throw IOException("offline") } }
    }
}
