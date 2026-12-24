package com.uyatame.ucrt.glass

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.uyatame.ucrt.fluent.FluentTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/*
 * ガラスの後ろに映す「背景の写し」。
 * 画面ごとに 1 枚だけ、半分の解像度で作り(彩度 1.5 倍 → 3dp のぼかし)、その画面の全部のガラスで使い回す。
 * GPU の中では 1 枚の絵として持たれるので、部品が増えても、ぼかしは 1 回だけ
 */

/** 写しの縮める割合 */
private const val HALF = 2f

/** 明るさを測る縮小画像(画面の 1/16)の画素 */
class Probe(val px: IntArray, val w: Int, val h: Int, val scale: Float) {
    /** 部品の後ろ(写しの左上からの px)の明るさとばらつき */
    fun stats(x: Float, y: Float, sz: IntSize): Pair<Float, Float> =
        GlassMath.regionStats(px, w, h, x / scale, y / scale, sz.width / scale, sz.height / scale)
}

@Stable
class Backdrop(
    /** 中身の記録(等倍) */
    val layer: GraphicsLayer,
    /** 半分の解像度の写し(彩度とぼかしを済ませたもの) */
    val half: GraphicsLayer,
    internal val probeLayer: GraphicsLayer,
) {
    /** 写しの左上(窓の中) */
    var origin by mutableStateOf(Offset.Zero)
    /** 写しの左上(画面の中。別の窓に出るシートやメニューから合わせるため) */
    var screen = Offset.Zero
    var size = IntSize.Zero
    /** 描けるようになったか */
    var ready by mutableStateOf(false)
    /** 中身の下に敷く地の色と、和紙の背景 */
    var ground = Color.White
    var under: Backdrop? = null
    /** 明るさの測定(250ms ごと。中身が描かれたときだけ) */
    var probe by mutableStateOf<Probe?>(null)

    /** 写しを、窓の中の pos にいる部品の後ろとして描く */
    internal fun draw(d: DrawScope, pos: Offset) = with(d) {
        translate(origin.x - pos.x, origin.y - pos.y) { scale(HALF, HALF, Offset.Zero) { drawLayer(half) } }
    }
}

/** シートやメニューを開いたときの写し(別の窓なので、開いた時点の絵を使う) */
@Stable
class GlassShot(val image: ImageBitmap, val screen: Offset, val probe: Probe?) {
    internal fun draw(d: DrawScope, pos: Offset) = with(d) {
        translate(screen.x - pos.x, screen.y - pos.y) {
            scale(HALF, HALF, Offset.Zero) { drawImage(image, filterQuality = androidx.compose.ui.graphics.FilterQuality.Low) }
        }
    }
}

/** 今の画面のガラスの後ろ(null なら写さない) */
val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }
val LocalGlassShot = staticCompositionLocalOf<GlassShot?> { null }

/** 縮小した画素を読む(端末の描画用のビットマップは直接読めないので、読める形に写す) */
private suspend fun GraphicsLayer.pixels(scale: Float): Probe? {
    if (size.width <= 0 || size.height <= 0) return null
    val img = toImageBitmap().asAndroidBitmap()
    return withContext(Dispatchers.Default) {
        val soft = if (img.config == Bitmap.Config.ARGB_8888) img else img.copy(Bitmap.Config.ARGB_8888, false) ?: return@withContext null
        val px = IntArray(soft.width * soft.height)
        soft.getPixels(px, 0, soft.width, 0, 0, soft.width, soft.height)
        Probe(px, soft.width, soft.height, scale)
    }
}

private const val PROBE = 16f

private fun Backdrop.recordProbe(density: androidx.compose.ui.unit.Density, dir: androidx.compose.ui.unit.LayoutDirection) {
    val w = (size.width / PROBE).toInt().coerceAtLeast(1)
    val h = (size.height / PROBE).toInt().coerceAtLeast(1)
    probeLayer.record(density, dir, IntSize(w, h)) { scale(HALF / PROBE, HALF / PROBE, Offset.Zero) { drawLayer(half) } }
}

/** この画面の写しを用意する。measure: 明るさを測る(ガラスの部品がこの写しを直接使うとき) */
@Composable
fun rememberBackdrop(measure: Boolean = true): Backdrop {
    val layer = rememberGraphicsLayer()
    val half = rememberGraphicsLayer()
    val probe = rememberGraphicsLayer()
    val b = remember(layer, half, probe) { Backdrop(layer, half, probe) }
    b.ground = FluentTheme.colors.background1
    val g = LocalGlass.current
    if (g.blur && measure) ProbeLoop(b)
    return b
}

/** 250ms ごとに、写しを 1/16 に縮めて読む。画面が描かれていない間・裏にいる間は読まない */
@Composable
private fun ProbeLoop(b: Backdrop) {
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val view = LocalView.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
    val drawn = remember(b) { java.util.concurrent.atomic.AtomicBoolean(true) }
    DisposableEffect(view, drawn) {
        val l = android.view.ViewTreeObserver.OnDrawListener { if (!GlassLight.onlyLight()) drawn.set(true) }
        view.viewTreeObserver.addOnDrawListener(l)
        onDispose { runCatching { view.viewTreeObserver.removeOnDrawListener(l) } }
    }
    LaunchedEffect(b, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var fails = 0
            while (fails < 3) {
                if (b.ready && drawn.getAndSet(false)) {
                    try {
                        b.recordProbe(density, dir)
                        b.probeLayer.pixels(PROBE)?.let { b.probe = it }
                        fails = 0
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        fails++
                    }
                }
                delay(250)
            }
        }
    }
}

/** この中身を記録して、写しを作る(背景を写す段のときだけ)。中身そのものは、いつもどおり描く */
fun Modifier.backdropSource(b: Backdrop?, on: Boolean): Modifier = if (b == null || !on || Build.VERSION.SDK_INT < 31) this else this
    .onGloballyPositioned { b.origin = it.positionInRoot(); b.screen = it.positionOnScreen(); b.size = it.size }
    .drawWithContent {
        b.layer.record { this@drawWithContent.drawContent() }
        val w = (size.width / HALF).toInt().coerceAtLeast(1)
        val h = (size.height / HALF).toInt().coerceAtLeast(1)
        if (b.half.renderEffect == null) {
            b.half.renderEffect = blurEffect(3.dp.toPx() / HALF, saturationEffect(1.5f))?.asComposeRenderEffect()
            b.half.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen
        }
        b.half.record(IntSize(w, h)) {
            drawRect(b.ground)
            scale(1f / HALF, 1f / HALF, Offset.Zero) {
                b.under?.takeIf { it.ready }?.let { u -> translate(u.origin.x - b.origin.x, u.origin.y - b.origin.y) { drawLayer(u.layer) } }
                drawLayer(b.layer)
            }
        }
        if (!b.ready) b.ready = true
        drawLayer(b.layer)
    }

/** 和紙の背景など、写しの下に敷くだけのもの(ぼかしは上の写しで掛かる) */
fun Modifier.backdropUnder(b: Backdrop, on: Boolean): Modifier = if (!on || Build.VERSION.SDK_INT < 31) this else this
    .onGloballyPositioned { b.origin = it.positionInRoot() }
    .drawWithContent {
        b.layer.record { this@drawWithContent.drawContent() }
        if (!b.ready) b.ready = true
        drawLayer(b.layer)
    }

/**
 * 1 つの窓のガラスのまとめ役。
 * 写しはどこから取るか(開いている画面の枠があればその中身、無ければ画面全体)と、シート・メニューが開いているかを持つ
 */
@Stable
class GlassHost {
    /** 画面全体の写し(見出しの枠の無い画面で使う) */
    var root: Backdrop? = null
    /** 和紙の背景(写しの下に敷く。使っていなければ null) */
    var under: Backdrop? by mutableStateOf(null)
    /** 下へ流したので、下部バーを丸に縮めている */
    var shrunk by mutableStateOf(false)
    /** 今出ている画面の枠(GlassTopFrame)の写し。いちばん新しいもの */
    val frames = mutableStateListOf<Backdrop>()
    /** 全画面の再生画面などの写し(シートとメニューの後ろにだけ使う) */
    val covers = mutableStateListOf<Backdrop>()
    /** 開いているシート・メニューの数(開いている間は、下に浮かぶカプセルを隠す) */
    var sheets by mutableIntStateOf(0)
    var menus by mutableIntStateOf(0)

    /** 下に浮かぶカプセルの後ろ */
    val behindBar: Backdrop? get() = frames.lastOrNull() ?: root
    /** シート・メニューの後ろ */
    val behindPopup: Backdrop? get() = covers.lastOrNull() ?: behindBar
}

val LocalGlassHost = staticCompositionLocalOf<GlassHost?> { null }

/** この画面の写しを、まとめ役に登録する(出ている間だけ) */
@Composable
fun RegisterFrame(b: Backdrop, cover: Boolean = false) {
    val host = LocalGlassHost.current ?: return
    DisposableEffect(host, b, cover) {
        val list = if (cover) host.covers else host.frames
        list.add(b)
        onDispose { list.remove(b) }
    }
}

/** シート・メニューを開いている印 */
@Composable
fun RegisterOverlay(menu: Boolean) {
    val host = LocalGlassHost.current ?: return
    DisposableEffect(host, menu) {
        if (menu) host.menus++ else host.sheets++
        onDispose { if (menu) host.menus-- else host.sheets-- }
    }
}

/** シート・メニューの後ろの絵(開いたときに 1 回だけ撮る。背景を写す段でなければ null) */
@Composable
fun rememberGlassShot(): GlassShot? {
    val g = LocalGlass.current
    val host = LocalGlassHost.current
    var shot by remember { mutableStateOf<GlassShot?>(null) }
    LaunchedEffect(host, g.blur) {
        val b = host?.behindPopup
        // (開いたときに写しがまだできていなければ、少しだけ待つ)
        if (g.blur && b != null && !b.ready) kotlinx.coroutines.withTimeoutOrNull(600) { while (!b.ready) androidx.compose.runtime.withFrameNanos { } }
        shot = if (!g.blur || b == null || !b.ready) null else try {
            val img = b.half.toImageBitmap()
            val at = b.screen
            GlassShot(img, at, null).also { shot = it }
            val p = withContext(Dispatchers.Default) {
                val hard = img.asAndroidBitmap()
                val soft = if (hard.config == Bitmap.Config.ARGB_8888) hard else hard.copy(Bitmap.Config.ARGB_8888, false)
                val w = (soft.width / 8).coerceAtLeast(1)
                val h = (soft.height / 8).coerceAtLeast(1)
                val small = Bitmap.createScaledBitmap(soft, w, h, true)
                val px = IntArray(w * h)
                small.getPixels(px, 0, w, 0, 0, w, h)
                Probe(px, w, h, HALF * soft.width / w)
            }
            GlassShot(img, at, p)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // (明るさを測れなかっただけなら、撮れた絵はそのまま使う)
            shot
        }
    }
    return shot
}
