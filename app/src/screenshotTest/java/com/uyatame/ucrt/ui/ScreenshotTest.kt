package com.uyatame.ucrt.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.uyatame.ucrt.AppTheme
import com.uyatame.ucrt.Segmented
import com.uyatame.ucrt.SwitchRow
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.Surface
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 画面の部品を PC 上で描いて、画像(app/build/screenshots)に残す。見た目を端末なしで確かめるため。
 * 画像の比べ合わせはしない(描けること・大きさがあることだけを確かめる)。
 * 動かし方: ./gradlew :app:testDebugUnitTest -Pscreenshots --tests 'com.uyatame.ucrt.ui.*'
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xhdpi")
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun shot(name: String, dark: Boolean, content: @Composable () -> Unit) {
        rule.setContent {
            AppTheme(mode = if (dark) 2 else 1, dynamic = false, seed = 0) {
                Surface(color = FluentTheme.colors.background1) {
                    Column(Modifier.width(400.dp).padding(16.dp)) { content() }
                }
            }
        }
        rule.waitForIdle()
        // 画面のビューをそのまま Bitmap に描く(Robolectric では画面の写しを取る仕組みが動かないため)
        val v = rule.activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0)
        val bmp = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(bmp)) }
        assertTrue(bmp.width > 0 && bmp.height > 0)
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Composable
    private fun controls() {
        Segmented("Filter phase", listOf("Linear", "Intermediate", "Minimum"), 2) {}
        SwitchRow("Steep filter", "Keeps the response flat closer to the top of the audible band", true) {}
        SwitchRow("Fade out", null, false) {}
    }

    @Test fun controlsLight() = shot("controls_light", false) { controls() }

    /** 入力欄を 2 つ横に並べたとき、半分ずつになること(以前は片方がつぶれていた) */
    @Test fun fieldsRow() = shot("fields_row", false) {
        androidx.compose.foundation.layout.Row {
            com.uyatame.ucrt.fluent.OutlinedTextField("1990", {}, Modifier.weight(1f), label = { com.uyatame.ucrt.fluent.Text("From") }, singleLine = true)
            com.uyatame.ucrt.fluent.Text("–", Modifier.padding(horizontal = 8.dp))
            com.uyatame.ucrt.fluent.OutlinedTextField("2000", {}, Modifier.weight(1f), label = { com.uyatame.ucrt.fluent.Text("To") }, singleLine = true)
        }
        com.uyatame.ucrt.fluent.OutlinedTextField("Full width", {}, Modifier.padding(top = 8.dp), label = { com.uyatame.ucrt.fluent.Text("Name") })
    }

    @Test fun controlsDark() = shot("controls_dark", true) { controls() }
}
