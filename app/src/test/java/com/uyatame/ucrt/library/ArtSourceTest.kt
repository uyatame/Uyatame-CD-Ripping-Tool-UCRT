package com.uyatame.ucrt.library

import org.junit.Assert.assertEquals
import org.junit.Test

/** file:// の画像の、試す場所の並び */
class ArtSourceTest {
    @Test fun ordinaryPathIsTriedOnce() =
        assertEquals(listOf("/storage/a/cover.jpg"), ArtSource.fileCandidates("/storage/a/cover.jpg", "/storage/a/cover.jpg"))

    @Test fun windowsStylePathsAreFixedInBoth() {
        assertEquals(listOf("/C:/a/b.jpg", "C:/a/b.jpg"), ArtSource.fileCandidates("/C:/a/b.jpg", "/C:/a/b.jpg"))
        assertEquals(listOf("/C:\\a\\b.jpg", "/C:/a/b.jpg", "C:/a/b.jpg"), ArtSource.fileCandidates("", "/C:\\a\\b.jpg"))
    }

    @Test fun nothingToTry() = assertEquals(emptyList<String>(), ArtSource.fileCandidates("", ""))
}
