package com.uyatame.ucrt.library

import org.junit.Assert.assertEquals
import org.junit.Test

class ListSortsTest {
    @Test fun emptyIsDefault() {
        assertEquals(0 to false, ListSorts.get("", "albums"))
    }

    @Test fun tapSelectsThenReverses() {
        var s = ""
        s = ListSorts.tap(s, "albums", 2)
        assertEquals(2 to false, ListSorts.get(s, "albums"))
        s = ListSorts.tap(s, "albums", 2)
        assertEquals(2 to true, ListSorts.get(s, "albums"))
        s = ListSorts.tap(s, "albums", 2)
        assertEquals(2 to false, ListSorts.get(s, "albums"))
        s = ListSorts.tap(s, "albums", 1)
        assertEquals(1 to false, ListSorts.get(s, "albums"))
    }

    @Test fun keysAreIndependent() {
        var s = ListSorts.put("", "albums", 1, true)
        s = ListSorts.put(s, "songs", 3, false)
        assertEquals(1 to true, ListSorts.get(s, "albums"))
        assertEquals(3 to false, ListSorts.get(s, "songs"))
        s = ListSorts.put(s, "albums", 0, false)
        assertEquals("songs=3", s)
    }

    @Test fun reverseOfFirstSortIsKept() {
        val s = ListSorts.tap("", "artists", 0)
        assertEquals(0 to true, ListSorts.get(s, "artists"))
    }

    @Test fun garbageFallsBack() {
        assertEquals(0 to false, ListSorts.get("albums=zz,=3,,songs", "albums"))
        assertEquals(0 to true, ListSorts.get("albums=99r", "albums"))
        assertEquals(0 to false, ListSorts.get("songs=2", "son"))
    }
}

class GenreRowsTest {
    private fun t(uri: String, album: String, genre: String) =
        LibTrack(uri, "t", "a", album, "a", 1, 1, 0L, "", null, 0L, genre = genre)

    @Test fun countsAlbumsByKeyAndKeepsUnknownLast() {
        val a1 = LibAlbum("k1", "Best", "A", listOf(t("1", "Best", "Rock"), t("2", "Best", "Rock")))
        val a2 = LibAlbum("k2", "Best", "B", listOf(t("3", "Best", "Rock")))
        val a3 = LibAlbum("k3", "X", "C", listOf(t("4", "X", "jazz"), t("5", "X", "")))
        val rows = genreRows(listOf(a1, a2, a3))
        assertEquals(listOf("jazz", "Rock", ""), rows.map { it.first })
        assertEquals(Triple("Rock", 3, 2), rows[1])
        assertEquals(listOf("Rock", "jazz", ""), sortGenres(rows, 1, false).map { it.first })
        assertEquals(listOf("Rock", "jazz", ""), sortGenres(rows, 0, true).map { it.first })
    }
}
