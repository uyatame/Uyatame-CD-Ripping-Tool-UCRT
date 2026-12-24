package com.uyatame.ucrt.ui

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.uyatame.ucrt.AppIcons
import com.uyatame.ucrt.AppTheme
import com.uyatame.ucrt.fluent.FluentIcons
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.IconButton
import com.uyatame.ucrt.fluent.Text
import com.uyatame.ucrt.glass.Capsule
import com.uyatame.ucrt.glass.GlassBottom
import com.uyatame.ucrt.glass.GlassButton
import com.uyatame.ucrt.glass.GlassHost
import com.uyatame.ucrt.glass.GlassKind
import com.uyatame.ucrt.glass.GlassMath
import com.uyatame.ucrt.glass.GlassPill
import com.uyatame.ucrt.glass.GlassState
import com.uyatame.ucrt.glass.GlassSurface
import com.uyatame.ucrt.glass.GlassTabs
import com.uyatame.ucrt.glass.LocalBackdrop
import com.uyatame.ucrt.glass.LocalGlass
import com.uyatame.ucrt.glass.LocalGlassHost
import com.uyatame.ucrt.glass.LocalGlassSub
import com.uyatame.ucrt.glass.backdropSource
import com.uyatame.ucrt.glass.rememberBackdrop
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Liquid Glass の部品を、背景を写す段(完全・軽量)も含めて PC 上で描く。GPU と同じ描き方(HardwareRenderer)で画面の写しを取る。
 * 動かし方: ./gradlew :app:testDebugUnitTest -Pscreenshots --tests 'com.uyatame.ucrt.ui.GlassShotTest'
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w390dp-h700dp-xhdpi")
class GlassShotTest {
    // (Robolectric は RuntimeShader を描けないので、完全の段でもレンズは画像に出ない。レンズは実機で見る)
    init { System.setProperty("robolectric.pixelCopyRenderMode", "hardware") }

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun shot(name: String, dark: Boolean, state: GlassState, shrunk: Boolean = false) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            AppTheme(mode = if (dark) 2 else 1, dynamic = false, seed = 0) {
                CompositionLocalProvider(LocalGlass provides state) { Scene(shrunk) }
            }
        }
        repeat(20) { rule.mainClock.advanceTimeBy(100); ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS) }
        val w = rule.activity.window
        val v = w.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(w, bmp, {}, Handler(Looper.getMainLooper()))
        ShadowLooper.idleMainLooper()
        File("build/screenshots").apply { mkdirs() }.let { d -> File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    @Composable
    private fun Scene(shrunk: Boolean) {
        val host = remember { GlassHost().also { it.shrunk = shrunk } }
        val b = rememberBackdrop()
        host.root = b
        CompositionLocalProvider(LocalGlassHost provides host) {
            Box(Modifier.fillMaxSize()) {
                val sch = FluentTheme.colors
                Column(Modifier.fillMaxSize().backdropSource(b, LocalGlass.current.blur).background(sch.background1).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val cols = listOf(0xFFB98B4A to 0xFFE3C88C, 0xFF3F6B4F to 0xFFA6C79B, 0xFFB2483E to 0xFFF0B394, 0xFF24395F to 0xFF82ADD8, 0xFF7C5590 to 0xFFD5BBE2, 0xFF151515 to 0xFF555555)
                    for (r in 0 until 5) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            for (c in 0..1) { val (x, y) = cols[(r * 2 + c) % cols.size]; Box(Modifier.weight(1f).height(110.dp).clip(RoundedCornerShape(10.dp)).background(Brush.linearGradient(listOf(Color(x), Color(y))))) }
                        }
                        Text("アルバム名の文字 Album title $r", style = FluentTheme.typography.body1Strong)
                    }
                }
                CompositionLocalProvider(LocalBackdrop provides b) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        GlassPill { IconButton({}) { Icon(FluentIcons.Menu, null) } }
                        GlassPill { IconButton({}) { Icon(FluentIcons.Heart, null) }; IconButton({}) { Icon(FluentIcons.Settings, null) } }
                    }
                    GlassSurface(Modifier.align(Alignment.Center).padding(bottom = 120.dp).padding(horizontal = 40.dp).fillMaxWidth(), 24.dp, GlassKind.Text) {
                        Column(Modifier.padding(20.dp)) { Text("メニューの文字"); Text("ガラスの上の副文字", color = LocalGlassSub.current) }
                    }
                    GlassSurface(Modifier.align(Alignment.Center).padding(top = 70.dp).padding(horizontal = 16.dp).fillMaxWidth().height(84.dp), 42.dp, GlassKind.Clear) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(AppIcons.Pause, null, Modifier.size(40.dp)) }
                    }
                }
                GlassButton({}, FluentIcons.Play, "再生", Modifier.align(Alignment.Center).padding(top = 220.dp), blue = true)
                Box(Modifier.align(Alignment.BottomCenter)) {
                    val tabs = listOf(Triple(FluentIcons.Home, "ホーム", 7), Triple(AppIcons.Library, "ライブラリ", 0), Triple(AppIcons.Album, "ディスク", 1), Triple(AppIcons.Cloud, "ストリーミング", 3))
                    GlassBottom(
                        host, listOf(Capsule("mini", {}) { Row(Modifier.padding(horizontal = 14.dp)) { Text("曲名の文字") } }), 14.dp, true, {},
                        dot = { Icon(AppIcons.Library, null) },
                    ) { GlassTabs(tabs, 0, {}, false, null) }
                }
            }
        }
    }

    private val full = GlassState(on = true, tier = GlassMath.FULL)
    @Test fun fullLight() = shot("g_full_light", false, full)
    @Test fun fullDark() = shot("g_full_dark", true, full)
    @Test fun fullShrunk() = shot("g_full_shrunk", false, full, true)
    @Test fun light() = shot("g_light", false, full.copy(tier = GlassMath.LIGHT))
    @Test fun static() = shot("g_static", false, full.copy(tier = GlassMath.STATIC))
    @Test fun tinted() = shot("g_tinted", false, full.copy(tinted = true))
    @Test fun contrast() = shot("g_contrast", true, full.copy(contrast = true))
}
