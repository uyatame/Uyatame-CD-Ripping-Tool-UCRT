package com.uyatame.ucrt

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 中身の下に重なっている帯の高さ(スクロールするものの下の余白に足す。今は重ねる帯が無いので 0) */
val LocalBarInset = compositionLocalOf { 0.dp }

/** 下に重なっている帯に隠れない余白 */
@Composable
fun barInset(): Dp = LocalBarInset.current

/** 細かいノイズ(96×96 の灰色の点)。背景の手ざわりに使う */
private val noiseBitmap: androidx.compose.ui.graphics.ImageBitmap by lazy {
    val n = 96
    val bmp = androidx.compose.ui.graphics.ImageBitmap(n, n)
    val canvas = androidx.compose.ui.graphics.Canvas(bmp)
    val rnd = java.util.Random(7)
    val paint = androidx.compose.ui.graphics.Paint()
    for (y in 0 until n) for (x in 0 until n) {
        val v = rnd.nextFloat()
        paint.color = if (v < 0.5f) Color.Black.copy(alpha = (0.5f - v) * 2f) else Color.White.copy(alpha = (v - 0.5f) * 2f)
        canvas.drawRect(x.toFloat(), y.toFloat(), x + 1f, y + 1f, paint)
    }
    bmp
}

/** ノイズを敷く筆 */
internal val noiseBrush: Brush by lazy {
    androidx.compose.ui.graphics.ShaderBrush(
        androidx.compose.ui.graphics.ImageShader(noiseBitmap, TileMode.Repeated, TileMode.Repeated),
    )
}

/** 下に出る帯(ミニプレーヤー・取り込みの進み具合など)の入れ物 */
@Composable
fun BarSurface(onClick: () -> Unit, color: Color? = null, content: @Composable () -> Unit) = ThemedBar(onClick, color, content)

/** カード(Fluent のカード) */
@Composable
fun UCard(
    modifier: Modifier = Modifier,
    colors: com.uyatame.ucrt.fluent.CardColors? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) = themedCard(modifier, colors, content)

// ---------------- 和紙の背景 ----------------

/** 和紙の繊維(core の Washi と同じ模様) */
private fun fiberBitmap(dark: Boolean): androidx.compose.ui.graphics.ImageBitmap = com.uyatame.ucrt.ui.Washi.fiber(dark).asImageBitmap()

private val fiberLight by lazy { fiberBitmap(false) }
private val fiberDark by lazy { fiberBitmap(true) }

/** 和紙の繊維を敷く筆 */
internal fun fiberBrush(dark: Boolean): Brush = androidx.compose.ui.graphics.ShaderBrush(
    androidx.compose.ui.graphics.ImageShader(if (dark) fiberDark else fiberLight, TileMode.Repeated, TileMode.Repeated),
)

/** ジャケットをとても小さく縮めたもの(拡大して描くと、強くぼかしたように見える) */
@Composable
internal fun rememberSmallArt(art: androidx.compose.ui.graphics.ImageBitmap?): androidx.compose.ui.graphics.ImageBitmap? =
    androidx.compose.runtime.remember(art) {
        art?.let { a: androidx.compose.ui.graphics.ImageBitmap ->
            runCatching {
                com.uyatame.ucrt.ui.Washi.small(a.asAndroidBitmap()).asImageBitmap()
            }.getOrNull()
        }
    }

/**
 * 和紙の背景: 地の色の上に、とても小さく縮めたジャケットを 12% だけ透かし(拡大すると自然にぼける)、繊維を重ねる。
 * (地の色の幕 88% を重ねるのと同じ見え方で、全画面に重ねる層を 1 枚減らしている。Android 12 からは、さらにぼかす)
 * 曲が変わると約 300ms でにじむように切り替える
 */
@Composable
fun WashiBackground(art: androidx.compose.ui.graphics.ImageBitmap?, ground: Color, dark: Boolean, modifier: Modifier = Modifier) {
    val small = rememberSmallArt(art)
    androidx.compose.foundation.layout.Box(modifier.then(Modifier.background(ground))) {
        androidx.compose.animation.Crossfade(small, animationSpec = androidx.compose.animation.core.tween(300), label = "washi") { s ->
            if (s != null) {
                androidx.compose.foundation.Image(
                    s, null,
                    // Android 12 からは、縮めたジャケットをさらにぼかしてなめらかにする(それより前は、縮めた画像の拡大だけ)
                    Modifier.fillMaxSize().then(if (android.os.Build.VERSION.SDK_INT >= 31) Modifier.blur(24.dp) else Modifier),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop, alpha = 0.12f,
                )
            }
        }
        val fibers = androidx.compose.runtime.remember(dark) { fiberBrush(dark) }
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().drawBehind { drawRect(fibers) })
    }
}
