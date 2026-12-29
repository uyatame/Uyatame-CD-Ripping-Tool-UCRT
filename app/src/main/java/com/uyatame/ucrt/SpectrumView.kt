package com.uyatame.ucrt

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.Dp
import com.uyatame.ucrt.player.SpectrumAnalyzer
import com.uyatame.ucrt.player.SpectrumTap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** スペクトラムアナライザーの見せ方(設定の順) */
object SpectrumStyle {
    const val BARS = 0
    const val MIRROR = 1
    const val LINE = 2
    const val WAVE = 3
    const val CIRCLE = 4
    const val COUNT = 5

    fun label(i: Int): String = when (i) {
        MIRROR -> S(R.string.spectrum_mirror)
        LINE -> S(R.string.spectrum_line)
        WAVE -> S(R.string.spectrum_wave)
        CIRCLE -> S(R.string.spectrum_circle)
        else -> S(R.string.spectrum_bars)
    }
}

/** 声の帯域(300 Hz〜6 kHz)を強めて見せるときの重み(周波数ごと) */
private val vocalPoints = arrayOf(
    30f to 0.25f, 80f to 0.40f, 150f to 0.65f, 300f to 1.05f, 500f to 1.20f, 1000f to 1.40f,
    2000f to 1.55f, 3500f to 1.35f, 6000f to 1.05f, 10000f to 0.80f, 16000f to 0.55f, 20000f to 0.40f,
)

private fun vocalWeight(hz: Float): Float {
    val f = hz.coerceIn(vocalPoints.first().first, vocalPoints.last().first)
    for (i in 0 until vocalPoints.lastIndex) {
        val (f0, w0) = vocalPoints[i]
        val (f1, w1) = vocalPoints[i + 1]
        if (f <= f1) return w0 + (w1 - w0) * ((ln(f) - ln(f0)) / (ln(f1) - ln(f0))).coerceIn(0f, 1f)
    }
    return vocalPoints.last().second
}

/** 動きをなめらかにする(上がるときは速く、下がるときはゆっくり。ピークは少し残す) */
private class SpectrumMotion {
    val bands = FloatArray(SpectrumTap.BANDS)
    val peaks = FloatArray(SpectrumTap.BANDS)
    val wave = FloatArray(128)
    private var last = 0L

    // 帯域の番号だけで決まる値は、1 度だけ計算する(毎フレーム、帯域の数だけ pow と ln を呼ばない)
    /** 声の帯域を強めるときの重み(帯域ごと) */
    private val vocalW = FloatArray(bands.size) { i ->
        val hz = 35.0 * Math.pow(20000.0 / 35.0, (i + 0.5) / bands.size)
        vocalWeight(hz.toFloat())
    }
    /** 円の見せ方で、帯域ごとの向き(cos・sin) */
    val cosT = FloatArray(bands.size) { i -> cos(i.toDouble() / bands.size * PI * 2 - PI / 2).toFloat() }
    val sinT = FloatArray(bands.size) { i -> sin(i.toDouble() / bands.size * PI * 2 - PI / 2).toFloat() }

    /** 1 フレーム分動かす。いちばん大きく動いた量を返す(止まっていれば描き直さなくてよい) */
    fun step(a: SpectrumAnalyzer, vocal: Boolean, now: Long): Float {
        var moved = 0f
        val dt = if (last == 0L) 1f / 60 else ((now - last).coerceIn(1_000_000L, 200_000_000L) / 1e9f)
        last = now
        val up = 1f - exp(-60f * dt)
        val down = 1f - exp(-9f * dt)
        val wr = 1f - exp(-50f * dt)
        val n = bands.size
        for (i in 0 until n) {
            var t = a.bands[i]
            if (vocal) t = (t * vocalW[i]).coerceIn(0f, 1f)
            // 床を少し切って、真ん中あたりの動きを見やすくする
            t = ((t - 0.06f) / 0.94f).coerceIn(0f, 1f)
            val d = (t - bands[i]) * (if (t > bands[i]) up else down)
            bands[i] += d
            val p = if (bands[i] >= peaks[i]) bands[i] else max(bands[i], peaks[i] - 0.9f * dt)
            moved = max(moved, max(kotlin.math.abs(d), kotlin.math.abs(p - peaks[i])))
            peaks[i] = p
        }
        for (i in wave.indices) {
            val d = ((a.wave[i] * 1.2f).coerceIn(-1f, 1f) - wave[i]) * wr
            wave[i] += d
            moved = max(moved, kotlin.math.abs(d))
        }
        return moved
    }
}

/**
 * 描くたびに作り直さなくてよいもの(線の Path・グラデーション)。色が変わったときだけ作り直す。
 * グラデーションは、作り直すたびに描画側でシェーダーも作り直しになるので、同じ物を使い回す(VU メーターと同じ考え方)
 */
private class SpectrumPaint(val color: Color, val hi: Color) {
    val path = Path()
    val fill = Path()
    val lineFill: Brush = Brush.verticalGradient(listOf(color.copy(alpha = 0.35f), color.copy(alpha = 0f)))
    val lineStroke: Brush = Brush.horizontalGradient(listOf(color, hi, color))
    val waveStroke: Brush = Brush.horizontalGradient(listOf(color.copy(alpha = 0.5f), hi, color))
    private var barsH = Float.NaN
    private var barsBrush: Brush = lineStroke

    /** 棒の見せ方のグラデーション(高さが変わったときだけ作り直す) */
    fun bars(h: Float): Brush {
        if (h != barsH) {
            barsH = h
            barsBrush = Brush.verticalGradient(listOf(hi, color.copy(alpha = 0.85f)), 0f, h)
        }
        return barsBrush
    }
}

/**
 * 再生の画面のスペクトラムアナライザー。タップで見せ方を切り替える(onStyle)。
 * 画面が動いている間だけ計算する(画面の描画のタイミングで回すので、裏に回ると止まる)
 */
@Composable
fun SpectrumView(
    style: Int,
    vocal: Boolean,
    refreshMs: Int,
    delayMs: Int,
    color: Color,
    height: Dp,
    /** タップで見せ方を切り替えたとき(null なら押しても何もせず、下にある物(ジャケットなど)が押される) */
    onStyle: ((Int) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    DisposableEffect(Unit) {
        SpectrumTap.acquire()
        onDispose { SpectrumTap.release() }
    }
    val analyzer = remember { SpectrumAnalyzer() }
    val motion = remember { SpectrumMotion() }
    var tick by remember { mutableIntStateOf(0) }
    val refresh by rememberUpdatedState(refreshMs.coerceIn(8, 200))
    val delay by rememberUpdatedState(delayMs)
    val vocalNow by rememberUpdatedState(vocal)
    LaunchedEffect(Unit) {
        var lastCalc = 0L
        var still = false
        while (true) {
            if (still) {
                // 止まっている間(一時停止・無音)は、画面の描き直しを頼まずに間隔をあけて音を確かめるだけにする
                kotlinx.coroutines.delay(refresh.toLong().coerceAtLeast(50L))
                // 画面が見えていない間(画面を消している・ほかのアプリ)は、ここで待つ(描画のコマが止まるので、戻るまで進まない)
                withFrameNanos { }
                val before = analyzer.bands.copyOf()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { analyzer.update(delay) }
                if (!analyzer.bands.contentEquals(before)) { still = false; lastCalc = 0L }
                continue
            }
            val now = withFrameNanos { it }
            // 設定の「更新の間隔」ごとに 1 回だけ計算して描く(間隔の途中は待つ。以前は毎コマ描いていて、間隔を変えても見た目も電池も変わらなかった)
            val wait = refresh * 1_000_000L - (now - lastCalc)
            if (lastCalc != 0L && wait > 2_000_000L) { kotlinx.coroutines.delay(wait / 1_000_000L); continue }
            lastCalc = now
            // 周波数の計算(FFT)は、画面のスレッドの外で行う
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { analyzer.update(delay) }
            val moved = motion.step(analyzer, vocalNow, now)
            tick++
            // 動きがほとんど無くなったら、止まったものとして描き直しをやめる
            if (moved < 0.0005f) still = true
        }
    }
    val hi = Color(
        red = color.red + (1f - color.red) * 0.55f, green = color.green + (1f - color.green) * 0.55f,
        blue = color.blue + (1f - color.blue) * 0.55f, alpha = 1f,
    )
    val paints = remember(color) { SpectrumPaint(color, hi) }
    Canvas(
        // (専用のレイヤーに描く。同じ画面のジャケットや文字まで、動くたびに描き直さないように)
        modifier.fillMaxWidth().height(height).graphicsLayer {}.then(
            if (onStyle == null) Modifier
            else Modifier.clickable(remember { MutableInteractionSource() }, null) { onStyle((style + 1) % SpectrumStyle.COUNT) },
        ),
    ) {
        // 描き直しの合図(値そのものは使わない)
        if (tick < 0) return@Canvas
        val b = motion.bands
        val n = b.size
        val w = size.width
        val h = size.height
        if (w < 1f || h < 4f) return@Canvas
        when (style) {
            SpectrumStyle.MIRROR -> {
                val slot = w / n; val bw = slot * 0.62f; val cy = h / 2
                for (i in 0 until n) {
                    val bh = max(1f, h * 0.5f * b[i])
                    drawRoundRect(color.copy(alpha = 0.9f), Offset(i * slot + (slot - bw) / 2, cy - bh), Size(bw, bh * 2), CornerRadius(bw * 0.4f))
                }
            }
            SpectrumStyle.LINE -> {
                val path = smoothPath(paints.path, b, { i -> w * i / (n - 1) }, { v -> val m = 1.25f * density; m + (h - m * 2) * (1 - v) })
                val fill = paints.fill.apply { rewind(); addPath(path); lineTo(w, h); lineTo(0f, h); close() }
                drawPath(fill, paints.lineFill)
                drawPath(path, paints.lineStroke, style = Stroke(2.5f * density, cap = StrokeCap.Round))
            }
            SpectrumStyle.WAVE -> {
                val wv = motion.wave
                val path = smoothPath(paints.path, wv, { i -> w * i / (wv.size - 1) }, { v -> h / 2 - v * h * 0.45f })
                drawPath(path, paints.waveStroke, style = Stroke(2f * density, cap = StrokeCap.Round))
            }
            SpectrumStyle.CIRCLE -> {
                val cx = w / 2; val cy = h / 2
                val r = min(w, h) * 0.26f
                for (i in 0 until n) {
                    val c = motion.cosT[i]; val s = motion.sinT[i]
                    val o = r + min(w, h) * 0.22f * b[i]
                    drawLine(color.copy(alpha = 0.9f), Offset(cx + c * r, cy + s * r), Offset(cx + c * o, cy + s * o), 2f * density, StrokeCap.Round)
                }
                drawCircle(hi.copy(alpha = 0.5f), r, Offset(cx, cy), style = Stroke(1f * density))
            }
            else -> {
                val slot = w / n; val bw = slot * 0.62f
                val brush = paints.bars(h)
                for (i in 0 until n) {
                    val x = i * slot + (slot - bw) / 2
                    val bh = max(2f, h * b[i])
                    drawRoundRect(brush, Offset(x, h - bh), Size(bw, bh), CornerRadius(bw * 0.35f))
                    val py = (h - h * motion.peaks[i]).coerceIn(0.75f * density, (h - 2f).coerceAtLeast(0.75f * density))
                    drawLine(hi.copy(alpha = 0.8f), Offset(x, py), Offset(x + bw, py), 1.5f * density)
                }
            }
        }
    }
}

/** 線をなめらかにつないだ Path。渡された Path を空にして使い回す(毎フレーム作り直さない) */
private fun smoothPath(p: Path, v: FloatArray, x: (Int) -> Float, y: (Float) -> Float): Path {
    p.rewind()
    if (v.isEmpty()) return p
    p.moveTo(x(0), y(v[0]))
    for (i in 1 until v.size) {
        val mx = (x(i - 1) + x(i)) / 2
        p.cubicTo(mx, y(v[i - 1]), mx, y(v[i]), x(i), y(v[i]))
    }
    return p
}

/** 再生の画面のスペクトラムの場所に出すもの(設定) */
object MeterShow {
    const val SPECTRUM = 0
    const val VU = 1
    const val BOTH = 2
}

/** 文字盤を描いたときの大きさ・見せ方・色(変わったら描き直す) */
private class DialKey {
    private var size = Size.Unspecified
    private var face = -1
    private var color = 0

    /** 前と違えば覚えて true */
    fun changed(s: Size, f: Int, c: Int): Boolean {
        if (s == size && f == face && c == color) return false
        size = s; face = f; color = c
        return true
    }
}

/**
 * 再生の画面の VU メーター。style: 0 = 針、1 = バー。タップで針とバーを切り替える(onStyle)。
 * スペクトラムと同じく、画面が動いている間だけ計算する
 */
@Composable
fun VuMeterView(
    style: Int,
    mode: Int,
    refDb: Int,
    redDb: Int,
    hold: Boolean,
    refreshMs: Int,
    delayMs: Int,
    color: Color,
    textColor: Color,
    height: Dp,
    /** タップで針とバーを切り替えたとき(null なら押しても何もせず、下にある物(ジャケットなど)が押される) */
    onStyle: ((Int) -> Unit)?,
    modifier: Modifier = Modifier,
    /** 針の文字盤(0 = 暖色、1 = 寒色、2 = 白盤、3 = なし) */
    face: Int = 0,
) {
    DisposableEffect(Unit) {
        SpectrumTap.acquire()
        onDispose { SpectrumTap.release() }
    }
    val meter = remember { com.uyatame.ucrt.player.VuMeter() }
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val painter = remember(density) { com.uyatame.ucrt.player.VuPainter(density) }
    var tick by remember { mutableIntStateOf(0) }
    val refresh by rememberUpdatedState(refreshMs.coerceIn(8, 200))
    val delay by rememberUpdatedState(delayMs)
    val modeNow by rememberUpdatedState(mode)
    val refNow by rememberUpdatedState(refDb)
    LaunchedEffect(Unit) {
        val l = FloatArray(4096)
        val r = FloatArray(4096)
        var n = 0
        var ok = false
        var lastCalc = 0L
        var still = false
        suspend fun calc() {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                // 直前の約 50 ms の音を見る
                val rate = SpectrumTap.windowStereo(l, r, 2048, delay)
                ok = rate > 0
                n = if (ok) (rate / 20).coerceIn(256, 2048) else 0
                if (ok && n < 2048) { System.arraycopy(l, 2048 - n, l, 0, n); System.arraycopy(r, 2048 - n, r, 0, n) }
            }
        }
        while (true) {
            meter.mode = modeNow
            meter.refDb = refNow.toFloat()
            if (still) {
                // 止まっている間は、描き直しを頼まずに間隔をあけて音を確かめるだけ
                kotlinx.coroutines.delay(refresh.toLong().coerceAtLeast(50L))
                // 画面が見えていない間(画面を消している・ほかのアプリ)は、ここで待つ(描画のコマが止まるので、戻るまで進まない)
                withFrameNanos { }
                calc()
                if (ok) { still = false; lastCalc = 0L }
                continue
            }
            val now = withFrameNanos { it }
            // 設定の「更新の間隔」ごとに 1 回だけ計算して描く(スペクトラムと同じ)
            val wait = refresh * 1_000_000L - (now - lastCalc)
            if (lastCalc != 0L && wait > 2_000_000L) { kotlinx.coroutines.delay(wait / 1_000_000L); continue }
            lastCalc = now
            calc()
            val moved = meter.step(l, r, n, ok, now)
            tick++
            if (!ok && moved < 0.01f) still = true
        }
    }
    val argb = android.graphics.Color.argb((color.alpha * 255).toInt(), (color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt())
    val targb = android.graphics.Color.argb((textColor.alpha * 255).toInt(), (textColor.red * 255).toInt(), (textColor.green * 255).toInt(), (textColor.blue * 255).toInt())
    // 針の文字盤(動かない部分)は、大きさ・見せ方・色が変わったときだけ描いて使い回す
    val dials = rememberGraphicsLayer()
    val dialKey = remember(painter, dials) { DialKey() }
    Canvas(
        // (スペクトラムと同じく、専用のレイヤーに描く)
        modifier.fillMaxWidth().height(height).graphicsLayer {}.then(
            if (onStyle == null) Modifier
            else Modifier.clickable(remember { MutableInteractionSource() }, null) { onStyle(if (style == 0) 1 else 0) },
        ),
    ) {
        if (tick < 0) return@Canvas
        @Suppress("USELESS_CAST", "CAST_NEVER_SUCCEEDS")
        val nc = drawContext.canvas.nativeCanvas as android.graphics.Canvas
        painter.face = face
        // 文字盤なしのときは、目盛り・針を設定の色で描く(文字盤のある見せ方は、文字盤に合う色のまま)
        painter.bareColor = argb
        if (style == 1) {
            painter.drawBars(nc, size.width, size.height, meter.peak[0], meter.peak[1], meter.hold[0], meter.hold[1], argb, targb, redDb.toFloat(), hold)
        } else {
            if (dialKey.changed(size, painter.face, argb)) dials.record {
                painter.drawDials(drawContext.canvas.nativeCanvas, size.width, size.height)
            }
            drawLayer(dials)
            painter.drawMoving(nc, size.width, size.height, meter.needle[0], meter.needle[1], meter.peak[0], meter.peak[1])
        }
    }
}
