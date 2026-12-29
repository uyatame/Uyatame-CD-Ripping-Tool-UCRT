package com.uyatame.ucrt

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.uyatame.ucrt.fluent.Text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/** 再生画面の曲名と、アーティスト・アルバムが、1 行に収まらないときだけ横に流れること */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ja-w360dp-h800dp-xhdpi")
class TitleMarqueeTest {
    init { System.setProperty("robolectric.pixelCopyRenderMode", "hardware") }

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val tick = mutableIntStateOf(0)

    /** ms だけ進めて(再生位置のように 0.25 秒ごとに画面も変える)、曲名の行と、その下の行の画素を読む */
    private fun after(ms: Int, name: String): Pair<List<Int>, List<Int>> {
        repeat(ms / 16) { k ->
            if (k % 16 == 0) rule.runOnUiThread { tick.intValue++ }
            rule.mainClock.advanceTimeByFrame(); ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS)
        }
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(rule.activity.window, bmp, {}, Handler(Looper.getMainLooper()))
        ShadowLooper.idleMainLooper()
        File("build/screenshots").apply { mkdirs() }.let { d -> File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        fun rows(y: Int, h: Int) = IntArray(720 * h).also { bmp.getPixels(it, 0, 720, 0, y, 720, h) }.toList()
        // (曲名は 28dp、その下は 20dp。1dp = 2 画素)
        return rows(0, 56) to rows(56, 40)
    }

    private fun show(title: String, artist: String, album: String) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            AppTheme(mode = 2, dynamic = false, seed = 0) {
                CompositionLocalProvider(LocalCalmPal provides CalmPal.Dark) {
                    val n = tick.intValue
                    Column(Modifier.fillMaxSize().background(Color(0xFF1B1C1E)).padding(horizontal = 66.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        TitleLines(title, artist, album)
                        Text("$n")
                    }
                }
            }
        }
    }

    @Test fun longLinesFlow() {
        show("とても長い曲名がここに入ります (Live at Somewhere Special Edition)", "長い名前のアーティスト feat. だれか", "長いアルバム名 デラックス・エディション")
        val a = after(500, "marquee-1")
        val b = after(4000, "marquee-2")
        val c = after(1500, "marquee-3")
        assertTrue("曲名が描かれていない", a.first.toSet().size > 5)
        assertTrue("アーティストが描かれていない", a.second.toSet().size > 5)
        assertTrue("曲名が流れていない", a.first != b.first && b.first != c.first)
        assertTrue("アーティスト・アルバムが流れていない", a.second != b.second && b.second != c.second)
    }

    @Test fun shortLinesStay() {
        show("短い曲名", "歌手", "アルバム")
        val a = after(500, "marquee-short")
        assertTrue("描かれていない", a.first.toSet().size > 5 && a.second.toSet().size > 5)
        assertEquals("収まる行が動いている", a, after(4000, "marquee-short-2"))
    }
}
