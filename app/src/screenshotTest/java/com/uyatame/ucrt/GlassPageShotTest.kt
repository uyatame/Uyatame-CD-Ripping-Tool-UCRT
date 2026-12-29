package com.uyatame.ucrt

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.LocalContentColor
import com.uyatame.ucrt.fluent.Text
import com.uyatame.ucrt.glass.GlassKind
import com.uyatame.ucrt.glass.GlassMath
import com.uyatame.ucrt.glass.GlassState
import com.uyatame.ucrt.glass.GlassSurface
import com.uyatame.ucrt.glass.LocalArtBackdrop
import com.uyatame.ucrt.glass.LocalGlass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/** Liquid Glass の再生画面の背景(アンビエント・和紙・ジャケット・なし)を、上の操作のガラスと一緒に PC 上で描く */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w390dp-h800dp-xhdpi")
class GlassPageShotTest {
    // (Robolectric は RuntimeShader を描けないので、完全の段でもレンズは画像に出ない。レンズは実機で見る)
    init { System.setProperty("robolectric.pixelCopyRenderMode", "hardware") }

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    /** 上が明るく、細い線のあるジャケット */
    private fun cover() = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b)
        val p = Paint()
        c.drawColor(0xFF0E3A50.toInt())
        p.color = 0xFFE6F0E8.toInt(); c.drawRect(0f, 0f, 600f, 150f, p)
        p.color = 0xFF10202A.toInt(); for (i in 0..4) c.drawRect(i * 150f - 4, 0f, i * 150f + 4, 150f, p); c.drawRect(0f, 60f, 600f, 68f, p)
        p.color = 0xFFC05030.toInt(); c.drawCircle(300f, 380f, 110f, p)
    }

    private fun shot(name: String, mode: Int, dark: Boolean, state: GlassState = GlassState(on = true, tier = GlassMath.FULL), paused: Float = 0f) {
        rule.mainClock.autoAdvance = false
        val art = cover().asImageBitmap()
        rule.setContent {
            AppTheme(mode = if (dark) 2 else 1, dynamic = false, seed = 0) {
                val pal = calmPalFor(mode)
                CompositionLocalProvider(LocalGlass provides state, LocalCalmPal provides pal) {
                    var size by remember { mutableStateOf(IntSize.Zero) }
                    val tint = Color(0xFF1E5A78)
                    val bd = rememberGlassPage(mode, tint, art, size, paused)
                    Box(Modifier.fillMaxSize().onSizeChanged { size = it }) {
                        GlassPageBackground(mode, tint, art, paused == 0f, bd, paused)
                        CompositionLocalProvider(LocalContentColor provides pal.text, LocalArtBackdrop provides bd) {
                            Column(Modifier.fillMaxSize().padding(vertical = 32.dp)) {
                                CalmTopBar(null, AppSettings(), false, false, null, {}, {}, {}, {}, {}) {}
                                Spacer(Modifier.height(20.dp))
                                CalmPageDots(1) {}
                                Spacer(Modifier.height(130.dp))
                                GlassSurface(Modifier.padding(horizontal = 14.dp).fillMaxWidth().height(84.dp), 42.dp, GlassKind.Clear, dark = pal.dark) { Bar() }
                                Spacer(Modifier.weight(1f))
                                Text("曲名の文字", Modifier.align(Alignment.CenterHorizontally))
                                Spacer(Modifier.height(20.dp))
                                GlassSurface(Modifier.padding(horizontal = 14.dp).fillMaxWidth().height(84.dp), 42.dp, GlassKind.Clear, dark = pal.dark) { Bar() }
                            }
                        }
                    }
                }
            }
        }
        repeat(20) { rule.mainClock.advanceTimeBy(100); Thread.sleep(20); ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS) }
        val w = rule.activity.window
        val v = w.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(w, bmp, {}, Handler(Looper.getMainLooper()))
        ShadowLooper.idleMainLooper()
        File("build/screenshots").apply { mkdirs() }.let { d -> File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    @androidx.compose.runtime.Composable
    private fun Bar() = Row(Modifier.fillMaxSize(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
        for (i in listOf(AppIcons.SkipPrevious, AppIcons.Pause, AppIcons.SkipNext)) Icon(i, null, Modifier.size(36.dp))
    }

    @Test fun ambient() = shot("p_0_light", 0, false)
    @Test fun washiLight() = shot("p_1_light", 1, false)
    @Test fun washiDark() = shot("p_1_dark", 1, true)
    @Test fun jacket() = shot("p_2_light", 2, false)
    @Test fun jacketPaused() = shot("p_2_paused", 2, false, paused = 1f)
    @Test fun jacketStatic() = shot("p_2_static", 2, false, GlassState(on = true, tier = GlassMath.STATIC))
    @Test fun jacketLight() = shot("p_2_mid", 2, false, GlassState(on = true, tier = GlassMath.LIGHT))
    @Test fun noneLight() = shot("p_3_light", 3, false)
    @Test fun noneDark() = shot("p_3_dark", 3, true)
}
