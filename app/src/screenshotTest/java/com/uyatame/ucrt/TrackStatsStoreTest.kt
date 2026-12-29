package com.uyatame.ucrt

import com.uyatame.ucrt.player.TrackStats
import com.uyatame.ucrt.player.TrackStatsStore
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class TrackStatsStoreTest {
    /** 控えのファイルの値が null や数でないときは、0 ではなく「測れなかった」にする */
    @Test fun oddValuesAreNotZero() {
        val c = RuntimeEnvironment.getApplication()
        File(c.filesDir, "trackstats.json").writeText("""{"a":{"m":1,"l":-9.5,"p":-0.2,"d":8},"b":{"m":1,"l":null,"p":"x","d":null}}""")
        TrackStatsStore.load(c)
        assertEquals(TrackStats(-9.5f, -0.2f, 8), TrackStatsStore.get("a", 1))
        assertEquals(TrackStats(null, null, null), TrackStatsStore.get("b", 1))
    }
}
