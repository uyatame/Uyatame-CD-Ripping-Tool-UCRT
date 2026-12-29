package com.uyatame.ucrt

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.uyatame.ucrt.glass.backdropSource
import com.uyatame.ucrt.player.SpectrumTap
import com.uyatame.ucrt.player.VuMeter
import com.uyatame.ucrt.player.VuPainter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** メーターが動いても、同じ画面のほかの部品を描き直さないこと。針の文字盤を使い回しても、絵が変わらないこと */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ja-w360dp-h800dp-xhdpi")
class MeterDrawTest {
    init { System.setProperty("robolectric.pixelCopyRenderMode", "hardware") }

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val owner = Any()

    @After fun stop() = SpectrumTap.forget(owner)

    private fun composeView(v: View): View? = if (v.javaClass.simpleName == "AndroidComposeView") v
    else (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { composeView(g.getChildAt(it)) } }

    /** 音を鳴らしたことにして 60 コマ進め、メーターと、並べて置いた部品を描いた回数を数える */
    private fun count(meter: @Composable (Modifier) -> Unit) {
        val n = 352800 * 4
        val b = ByteArray(n).also { java.util.Random(1).nextBytes(it) }
        var head = 100000L
        var other = 0
        var self = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
            AppTheme(mode = 2, dynamic = false, seed = 0) {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.size(50.dp).drawBehind { other++ })
                    meter(Modifier)
                    Box(Modifier.size(50.dp).drawBehind { other++ })
                }
            }
        }
        SpectrumTap.submitDsd(owner, { self++; head += 2000; head }, arrayOf(b, b), n, 2, 2822400, 0)
        val view = composeView(rule.activity.window.decorView)!!
        val node = android.graphics.RenderNode("t").apply { setPosition(0, 0, 720, 1600) }
        fun step(k: Int) = repeat(k) {
            rule.mainClock.advanceTimeByFrame()
            Thread.sleep(5)
            ShadowLooper.idleMainLooper(1, TimeUnit.MILLISECONDS)
            rule.runOnUiThread { val c = node.beginRecording(720, 1600); try { view.draw(c) } finally { node.endRecording() } }
        }
        step(30)
        other = 0
        self = 0
        step(60)
        assertTrue("メーターが動いていない: $self", self > 10)
        assertEquals("ほかの部品を描き直した回数", 0, other)
    }

    @Test fun spectrumDoesNotRedrawOthers() = count { m -> SpectrumView(0, false, 24, 0, Color.White, 100.dp, null, m) }
    @Test fun needlesDoNotRedrawOthers() = count { m -> VuMeterView(0, 0, 18, 1, true, 24, 0, Color.White, Color.White, 100.dp, null, m) }
    @Test fun barsDoNotRedrawOthers() = count { m -> VuMeterView(1, 0, 18, 1, true, 24, 0, Color.White, Color.White, 100.dp, null, m) }

    /** 画面を進めて、左上から 720×220 の画素を読む */
    private fun pixels(): IntArray {
        repeat(4) { rule.mainClock.advanceTimeByFrame(); ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS) }
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(rule.activity.window, bmp, {}, Handler(Looper.getMainLooper()))
        ShadowLooper.idleMainLooper()
        return IntArray(720 * 220).also { bmp.getPixels(it, 0, 720, 0, 0, 720, 220) }
    }

    /** 画面に出した VU メーター(文字盤を使い回す)と、全部を 1 度に描いたものが、1 画素も違わない(同じ場所に描いて比べる) */
    @Test fun cachedDialLooksTheSame() {
        val face = mutableIntStateOf(0)
        val whole = mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            AppTheme(mode = 2, dynamic = false, seed = 0) {
                Column(Modifier.fillMaxSize().background(Color(0xFF202428))) {
                    if (!whole.value) VuMeterView(0, 0, 18, 1, true, 24, 0, Color(0xFFE0F0FF), Color.White, 110.dp, null, Modifier, face.intValue)
                    else Canvas(Modifier.fillMaxWidth().height(110.dp)) {
                        val p = VuPainter(density).also { it.face = face.intValue; it.bareColor = 0xFFE0F0FF.toInt() }
                        val m = VuMeter()
                        p.drawNeedles(drawContext.canvas.nativeCanvas, size.width, size.height, m.needle[0], m.needle[1], m.peak[0], m.peak[1])
                    }
                }
            }
        }
        // (出したまま文字盤を順に変えて、使い回した絵が前のまま残らないことも見る)
        val cached = (0 until VuPainter.FACES).map { f -> rule.runOnUiThread { face.intValue = f }; pixels() }
        rule.runOnUiThread { whole.value = true }
        for (f in 0 until VuPainter.FACES) {
            rule.runOnUiThread { face.intValue = f }
            val b = pixels()
            assertTrue("何も描かれていない(文字盤 $f)", b.toSet().size > 20)
            assertEquals("違う画素の数(文字盤 $f)", 0, b.indices.count { cached[f][it] != b[it] })
        }
    }

    /** 低い横棒(目盛りの数字なし)を描いたあとに針へ切り替えても、左の文字盤の数字がずれない */
    @Test fun needlesAfterLowBars() {
        fun draw(barsFirst: Boolean): Bitmap {
            val b = Bitmap.createBitmap(700, 200, Bitmap.Config.ARGB_8888)
            val p = VuPainter(2f)
            if (barsFirst) p.drawBars(android.graphics.Canvas(Bitmap.createBitmap(700, 60, Bitmap.Config.ARGB_8888)), 700f, 60f, -5f, -5f, -4f, -4f, -1, -1, 1f, true)
            p.drawDials(android.graphics.Canvas(b), 700f, 200f)
            return b
        }
        assertTrue(draw(true).sameAs(draw(false)))
    }

    /** 文字盤なしで、色や大きさを変えたときも、使い回した絵が前のまま残らない */
    @Test fun cachedDialFollowsColorAndSize() {
        val color = mutableStateOf(Color.White)
        val h = mutableIntStateOf(110)
        val fresh = mutableIntStateOf(0)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            AppTheme(mode = 2, dynamic = false, seed = 0) {
                Column(Modifier.fillMaxSize().background(Color(0xFF202428))) {
                    androidx.compose.runtime.key(fresh.intValue) { VuMeterView(0, 0, 18, 1, true, 24, 0, color.value, Color.White, h.intValue.dp, null, Modifier, 3) }
                }
            }
        }
        var last = pixels()
        for (change in listOf({ color.value = Color.Cyan }, { h.intValue = 80 })) {
            rule.runOnUiThread { change() }
            val kept = pixels()
            // (作り直したものと比べる)
            rule.runOnUiThread { fresh.intValue++ }
            val made = pixels()
            assertTrue("変わっていない", !kept.contentEquals(last))
            assertTrue("前の絵が残っている", kept.contentEquals(made))
            last = made
        }
    }

    /** Android 9 以前でも、専用のレイヤーからはみ出して描いたもの(シークバーのつまみの影など)が切れない */
    @Test @Config(sdk = [28]) fun layerDoesNotClipOnOldAndroid() = layerDoesNotClip()
    @Test fun layerDoesNotClip() {
        rule.setContent {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                Box(Modifier.padding(20.dp).size(20.dp).graphicsLayer {}.drawBehind { drawCircle(Color.White, 18.dp.toPx()) })
            }
        }
        rule.waitForIdle()
        // (実機と同じ、ハードウェア描画の経路で写す)
        val v = rule.activity.window.decorView
        assertTrue(v.isHardwareAccelerated)
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(rule.activity.window, b, {}, Handler(Looper.getMainLooper()))
        ShadowLooper.idleMainLooper()
        // 円の中心は (30dp, 30dp)。レイヤーの右の端(40dp)より外の 45dp の所も白い
        assertEquals(android.graphics.Color.WHITE, b.getPixel(90, 60))
        assertEquals(android.graphics.Color.BLACK, b.getPixel(110, 60))
    }

    /** 専用のレイヤーの中だけが変わったときも、ガラスのシートの後ろに映す写しは新しい絵になる */
    @Test fun glassCopyFollowsLayerContent() {
        val color = mutableStateOf(Color.Red)
        var bd: com.uyatame.ucrt.glass.Backdrop? = null
        var outer = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
            AppTheme(mode = 2, dynamic = false, seed = 0) {
                val b = com.uyatame.ucrt.glass.rememberBackdrop(measure = false).also { bd = it }
                Box(Modifier.fillMaxSize().backdropSource(b, true).drawBehind { outer++ }) {
                    Canvas(Modifier.fillMaxSize().graphicsLayer {}) { drawRect(color.value) }
                }
            }
        }
        fun middle(): Int {
            val img = rule.runOnUiThread { kotlinx.coroutines.runBlocking { bd!!.half.toImageBitmap().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false) } }
            return img.getPixel(img.width / 2, img.height / 2)
        }
        pixels()
        val before = middle()
        // (絵を撮ると外側が 1 回描き直されるので、それが済んでから数える)
        pixels()
        val drawn = outer
        rule.runOnUiThread { color.value = Color.Blue }
        pixels()
        assertEquals("外側は描き直さない", drawn, outer)
        val after = middle()
        assertTrue("初めは赤: ${Integer.toHexString(before)}", android.graphics.Color.red(before) > 200 && android.graphics.Color.blue(before) < 60)
        assertTrue("青に変わる: ${Integer.toHexString(after)}", android.graphics.Color.blue(after) > 200 && android.graphics.Color.red(after) < 60)
    }
}
