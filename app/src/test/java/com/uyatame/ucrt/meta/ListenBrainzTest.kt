package com.uyatame.ucrt.meta

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** ListenBrainz に送る中身と、記録する長さの決まり */
class ListenBrainzTest {
    private val l = ListenBrainz.Listen("Song", "Artist", "Album", 200_000, 1_700_000_000)

    @Test
    fun singleListenHasTimeAndMetadata() {
        val o = JSONObject(ListenBrainz.body("single", listOf(l)))
        assertEquals("single", o.getString("listen_type"))
        val p = o.getJSONArray("payload").getJSONObject(0)
        assertEquals(1_700_000_000, p.getLong("listened_at"))
        val m = p.getJSONObject("track_metadata")
        assertEquals("Song", m.getString("track_name"))
        assertEquals("Artist", m.getString("artist_name"))
        assertEquals("Album", m.getString("release_name"))
        assertEquals(200_000, m.getJSONObject("additional_info").getLong("duration_ms"))
    }

    @Test
    fun playingNowHasNoTime() {
        val p = JSONObject(ListenBrainz.body("playing_now", listOf(l))).getJSONArray("payload").getJSONObject(0)
        assertFalse(p.has("listened_at"))
    }

    @Test
    fun roundTripsThroughQueue() {
        val back = ListenBrainz.Listen.fromJson(l.toJson(withTime = true))!!
        assertEquals(l.track, back.track)
        assertEquals(l.artist, back.artist)
        assertEquals(l.album, back.album)
        assertEquals(l.listenedAt, back.listenedAt)
    }

    @Test
    fun countsAfterHalfOrFourMinutes() {
        val t = ListenTracker()
        t.onTrack(1, 0)
        // 3 分の曲は 1 分 30 秒で 1 回
        assertFalse(t.add(89_000, 180_000))
        assertTrue(t.add(1_000, 180_000))
        // 2 回は数えない
        assertFalse(t.add(60_000, 180_000))
        // 10 分の曲は 4 分で
        t.onTrack(2, 0)
        assertFalse(t.add(239_000, 600_000))
        assertTrue(t.add(1_000, 600_000))
        // 30 秒より短い曲は数えない
        t.onTrack(3, 0)
        assertFalse(t.add(29_000, 29_000))
        // 同じ曲のまま onTrack しても数え直さない
        t.onTrack(4, 0)
        t.add(50_000, 180_000)
        assertFalse(t.onTrack(4, 0))
        assertTrue(t.add(40_000, 180_000))
    }

    @Test
    fun repeatOneCountsAgain() {
        val t = ListenTracker()
        t.onTrack(1, 0)
        assertTrue(t.add(90_000, 180_000))
        assertFalse(t.onPosition(170_000))
        // 頭に戻ったら、もう一度数える
        assertTrue(t.onPosition(200))
        assertTrue(t.onTrack(1, 180_000))
        assertTrue(t.add(90_000, 180_000))
        // 記録する前に戻っただけなら、数え直さない
        t.onTrack(2, 0)
        t.onPosition(60_000)
        assertFalse(t.onPosition(0))
    }
}
