package com.uyatame.ucrt

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.fluent.LocalContentColor
import com.uyatame.ucrt.glass.GlassMath
import com.uyatame.ucrt.glass.GlassState
import com.uyatame.ucrt.glass.LocalGlass
import com.uyatame.ucrt.player.AudioInfo
import com.uyatame.ucrt.player.LyricLine
import com.uyatame.ucrt.player.Lyrics
import com.uyatame.ucrt.player.OutChain
import com.uyatame.ucrt.player.OutConv
import com.uyatame.ucrt.player.OutRoute
import com.uyatame.ucrt.player.RipStatus
import com.uyatame.ucrt.player.SignalPath
import com.uyatame.ucrt.rip.RipLogReader
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/** シグナルパスの図・上の音質表示・1 行の歌詞を、Calm と Liquid Glass のダーク・ライトで PC 上に描く */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ja-w360dp-h800dp-xhdpi")
class PlayerExtrasShotTest {
    init { System.setProperty("robolectric.pixelCopyRenderMode", "hardware") }

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun shot(name: String, dark: Boolean, glass: Boolean, codec: String, rate: Int, bits: Int, chain: OutChain, eq: Boolean = false, cast: Boolean = false, pick: Int = 2) {
        rule.mainClock.autoAdvance = false
        val path = SignalPath.build(SignalPath.Input(codec, rate, bits, chain, cast, eq = eq))
        val names = path.nodes.map {
            when (it.stage) {
                SignalPath.Stage.DAR -> StageText("DAR (SRC)", "44.1 → 192kHz")
                SignalPath.Stage.DEVICE -> StageText("とても長い名前の USB DAC Pro Max Special Edition", "USB DAC ・ 24bit / 192kHz")
                else -> StageText(it.stage.name, "説明の文字")
            }
        }
        val l = Lyrics(listOf(LyricLine(0, "ここに今の行の歌詞が出ます"), LyricLine(0, "The current line")), true)
        rule.setContent {
            AppTheme(mode = if (dark) 2 else 1, dynamic = false, seed = 0) {
                val pal = if (dark) CalmPal.Dark else CalmPal.Light
                val st = if (glass) GlassState(on = true, tier = GlassMath.STATIC, still = true) else GlassState()
                CompositionLocalProvider(LocalGlass provides st, LocalCalmPal provides pal, LocalContentColor provides pal.text) {
                    Column(Modifier.fillMaxSize().background(if (dark) Color(0xFF1B1C1E) else Color(0xFFF3F2EF)).padding(vertical = 30.dp)) {
                        CalmTopBar(
                            AudioInfo.Detail("FLAC", 192000, 24, 5000, true, "FLAC 24bit / 192kHz / 5000 kbps / stereo", 0), AppSettings(playerTopButtons = !dark), false, false,
                            RipStatus(RipLogReader.Result(RipLogReader.Ar.MATCH, RipLogReader.Ctdb.VERIFIED, false, false), ""), {}, {}, {}, {}, {},
                        ) {}
                        LyricLine(l, true, false, true, { 100L }) {}
                        LyricLine(l, true, false, false, { 100L }) {}
                        LyricLine(null, true, false, false, { 0L }) {}
                        Spacer(Modifier.height(20.dp))
                        Column(Modifier.padding(horizontal = 18.dp)) {
                            Diagram(path, names, path.bypassed.map { it.name }, { AppIcons.Tune }, sigPal(), true, pick) { listOf("PCM 24bit / 192kHz", "SRC 44.1 → 192kHz (×4.35)", "フィルター SoX VHQ") }
                        }
                    }
                }
            }
        }
        repeat(8) { rule.mainClock.advanceTimeBy(100); Thread.sleep(10); ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS) }
        val w = rule.activity.window
        val v = w.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(w, bmp, {}, Handler(Looper.getMainLooper()))
        ShadowLooper.idleMainLooper()
        File("build/screenshots").apply { mkdirs() }.let { d -> File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    private val usb = OutChain(OutRoute.USB, 44100, 192000, 24, OutConv.PCM, filter = "SoX VHQ")

    @Test fun calmDark() = shot("sig-calm-dark", true, false, "FLAC", 44100, 16, usb)
    @Test fun calmLight() = shot("sig-calm-light", false, false, "FLAC", 44100, 16, usb)
    @Test @Config(sdk = [34], fontScale = 1.5f, qualifiers = "ja-w320dp-h800dp-xhdpi") fun largeText() = shot("sig-large", true, false, "FLAC", 44100, 16, usb, pick = 3)
    @Test fun threeNodes() = shot("sig-three", false, false, "FLAC", 44100, 16, usb, cast = true, pick = 1)
    @Test fun glassDark() = shot("sig-glass-dark", true, true, "DSD", 5644800, 1, OutChain(OutRoute.FIIO_DSD, 5644800, 5644800, 1, dsd = 128))
    @Test fun glassLight() = shot("sig-glass-light", false, true, "MP3", 44100, 0, OutChain(OutRoute.MIXER, 44100, 44100, OutChain.FLOAT, mixerRate = 48000), eq = true)
}
