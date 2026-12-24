package com.uyatame.ucrt.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFeaturesTest {
    /** bpm の拍で鳴る打楽器のような音(減衰する雑音)と、うしろに小さな和音 */
    private fun beat(bpm: Double, seconds: Int, rate: Int = 44100): FloatArray {
        val n = rate * seconds
        val out = FloatArray(n * 2)
        val period = rate * 60.0 / bpm
        val rnd = java.util.Random(1)
        var next = 0.0
        var env = 0.0
        for (i in 0 until n) {
            if (i >= next) { env = 1.0; next += period }
            env *= 0.9995
            val v = (rnd.nextGaussian() * 0.3 * env + 0.05 * Math.sin(2 * Math.PI * 220 * i / rate)).toFloat()
            out[i * 2] = v
            out[i * 2 + 1] = v
        }
        return out
    }

    private fun measure(buf: FloatArray, rate: Int = 44100): Features? {
        val m = FeatureMeter(rate, 2)
        // 少しずつ渡す(実際の読み込みと同じ)
        val chunk = 4096
        var off = 0
        val frames = buf.size / 2
        while (off < frames) {
            val n = minOf(chunk, frames - off)
            m.feed(buf.copyOfRange(off * 2, (off + n) * 2), n)
            off += n
        }
        return m.result()
    }

    @Test
    fun findsTempo() {
        for (bpm in listOf(90.0, 120.0, 140.0)) {
            val f = measure(beat(bpm, 30))!!
            assertEquals("bpm $bpm", bpm, f.bpm.toDouble(), bpm * 0.04)
        }
    }

    @Test
    fun brightnessFollowsPitch() {
        fun sine(freq: Double): FloatArray {
            val n = 44100 * 8
            return FloatArray(n * 2) { (0.5 * Math.sin(2 * Math.PI * freq * (it / 2) / 44100)).toFloat() }
        }
        val low = measure(sine(200.0))!!
        val high = measure(sine(3000.0))!!
        assertEquals(200.0, low.brightness.toDouble(), 20.0)
        assertEquals(3000.0, high.brightness.toDouble(), 150.0)
        assertTrue(low.loudness < 0f)
    }

    @Test
    fun silenceHasNoFeatures() {
        assertNull(measure(FloatArray(44100 * 2 * 10)))
    }

    private fun track(uri: String, album: String, artist: String, genre: String = "", year: String = "") =
        LibTrack(uri, uri, artist, album, artist, 1, 1, 200000, "f", null, 0, year, genre)

    @Test
    fun similarOrderPrefersCloseFeaturesAndLimitsAlbums() {
        val seed = track("s", "A0", "X", "Rock", "2000")
        val near = (1..5).map { track("n$it", "A1", "Y", "Rock", "2001") }
        val far = track("f", "A2", "Z", "Classical", "1970")
        val mid = track("m", "A3", "W", "Rock", "2005")
        val feats = HashMap<String, Features>()
        feats["s"] = Features(120f, 2000f, -14f)
        near.forEach { feats[it.uri] = Features(121f, 2100f, -14f) }
        feats["f"] = Features(70f, 600f, -25f)
        feats["m"] = Features(128f, 2300f, -13f)
        val r = Recommend.similar(listOf(seed), near + far + mid, feats, limit = 10)
        assertEquals("s", r[0].uri)
        // 同じアルバムからは 3 曲まで
        assertEquals(3, r.count { it.album == "A1" })
        // 遠い曲はいちばん後ろ
        assertEquals("f", r.last().uri)
    }

    @Test
    fun ruleFiltersByTempoAndTone() {
        val ts = (0 until 10).map { track("t$it", "A$it", "X$it") }
        val feats = HashMap<String, Features>()
        ts.forEachIndexed { i, t -> feats[t.uri] = Features(70f + i * 10, 500f + i * 300, -15f) }
        val slow = SmartRule(tempo = 1).select(ts, emptyMap(), emptyMap(), 0L, features = feats)
        assertTrue(slow.all { feats[it.uri]!!.bpm < 95f })
        val fast = SmartRule(tempo = 3).select(ts, emptyMap(), emptyMap(), 0L, features = feats)
        assertTrue(fast.all { feats[it.uri]!!.bpm >= 125f })
        val bright = SmartRule(tone = 2).select(ts, emptyMap(), emptyMap(), 0L, features = feats)
        assertTrue(bright.isNotEmpty() && bright.all { feats[it.uri]!!.brightness >= 2000f })
        // 解析していない曲は、テンポで選ぶときは入らない
        val none = SmartRule(tempo = 2).select(ts, emptyMap(), emptyMap(), 0L)
        assertTrue(none.isEmpty())
    }

    @Test
    fun ruleJsonRoundTrip() {
        val r = SmartRule(order = 4, limit = 50, tempo = 3, tone = 2, seed = "content://x/1")
        assertEquals(r, SmartRule.fromJson(r.toJson()))
        // 前の版で保存した条件(新しい項目が無い)も読める
        assertEquals(SmartRule(order = 1), SmartRule.fromJson("{\"o\":1}"))
    }
}
