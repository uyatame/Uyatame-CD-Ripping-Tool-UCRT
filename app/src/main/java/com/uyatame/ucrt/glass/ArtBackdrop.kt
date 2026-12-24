package com.uyatame.ucrt.glass

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ---------------- 透ける元(ジャケットの静止のぼかし) ----------------

/**
 * ジャケットを 64×64 に縮めてぼかした静止画(曲ごとに 1 回だけ作る)。白い文字を直接乗せられる暗さにしてある。
 * この上のガラスは、同じ画像の同じ場所を切り取って幕を重ねるだけ(動くぼかしは要らない)
 */
class ArtBackdrop(
    val image: ImageBitmap, val px: IntArray, val avgLum: Float,
    /** 画像の大きさ(px) */
    val w: Int = N, val h: Int = N,
) {
    /** 描いている場所(画面の中)と大きさ(決まったら、上のガラスが描き直されるように状態で持つ) */
    var origin by androidx.compose.runtime.mutableStateOf(Offset.Zero)
    var size by androidx.compose.runtime.mutableStateOf(IntSize.Zero)
    /** 一時停止の黒寄せ(0..1) */
    var dim by mutableFloatStateOf(0f)

    companion object {
        const val N = 64

        /** 作る(重いので裏で呼ぶ) */
        fun make(src: Bitmap): ArtBackdrop? = runCatching {
            val soft = if (Build.VERSION.SDK_INT >= 26 && src.config == Bitmap.Config.HARDWARE) src.copy(Bitmap.Config.ARGB_8888, false) else src
            val small = Bitmap.createScaledBitmap(soft, N, N, true)
            val raw = IntArray(N * N)
            small.getPixels(raw, 0, N, 0, 0, N, N)
            val blurred = GlassMath.blur(raw, N, N, 4)
            val dim = GlassMath.dimFor(GlassMath.averageLuminance(blurred))
            val px = GlassMath.darken(blurred, dim)
            val out = Bitmap.createBitmap(px, N, N, Bitmap.Config.ARGB_8888)
            ArtBackdrop(out.asImageBitmap(), px, GlassMath.averageLuminance(px))
        }.getOrNull()

        /**
         * 再生画面の背景(1 = 和紙、2 = ジャケット、3 = なし)を、画面と同じ縦横比で小さく描いてぼかしたもの。
         * 見えている背景は CalmBackground が描き、これはその上のガラスに透けるぶんだけに使う
         */
        fun page(mode: Int, src: Bitmap?, size: IntSize, ground: Int, top: Int, bottom: Int): ArtBackdrop? = runCatching {
            val w = N
            // 上の端をそろえて置くので、下が足りなくならないよう切り上げる
            val h = ((size.height.toLong() * N + size.width - 1) / size.width).toInt().coerceIn(1, N * 4)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(bmp)
            val p = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
            val soft = if (src != null && Build.VERSION.SDK_INT >= 26 && src.config == Bitmap.Config.HARDWARE) src.copy(Bitmap.Config.ARGB_8888, false) else src
            fun shade(y1: Float, colors: IntArray, at: FloatArray?) {
                p.shader = android.graphics.LinearGradient(0f, 0f, 0f, y1, colors, at, android.graphics.Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w.toFloat(), y1, p)
                p.shader = null
            }
            when (mode) {
                2 -> {
                    shade(h.toFloat(), intArrayOf(top, bottom), null)
                    if (soft != null) {
                        // CalmBackground と同じ切り取り方: 幅いっぱい・高さは幅と同じ(横向きでは画面の高さまで)で、真ん中を残す
                        val hh = minOf(w, h)
                        val k = minOf(soft.width / w.toFloat(), soft.height / hh.toFloat())
                        val cw = (w * k).toInt().coerceIn(1, soft.width); val ch = (hh * k).toInt().coerceIn(1, soft.height)
                        val crop = Bitmap.createBitmap(soft, (soft.width - cw) / 2, (soft.height - ch) / 2, cw, ch)
                        c.drawBitmap(Bitmap.createScaledBitmap(crop, w, hh, true), 0f, 0f, p)
                        shade(hh.toFloat(), intArrayOf(0x73000000, 0x40000000, (top and 0xFFFFFF) or (0x99 shl 24), top), floatArrayOf(0f, 0.35f, 0.7f, 1f))
                    }
                }
                1 -> {
                    c.drawColor(ground)
                    if (soft != null) {
                        val side = maxOf(w, h).toFloat()
                        p.alpha = 31
                        c.drawBitmap(
                            com.uyatame.ucrt.ui.Washi.small(soft), null,
                            android.graphics.RectF((w - side) / 2, (h - side) / 2, (w + side) / 2, (h + side) / 2), p,
                        )
                    }
                }
                else -> c.drawColor(ground)
            }
            val raw = IntArray(w * h)
            bmp.getPixels(raw, 0, w, 0, 0, w, h)
            val px = GlassMath.blur(raw, w, h, 1)
            ArtBackdrop(Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).asImageBitmap(), px, GlassMath.averageLuminance(px), w, h)
        }.getOrNull()
    }
}

val LocalArtBackdrop = staticCompositionLocalOf<ArtBackdrop?> { null }

/** ジャケットを 64×64 に縮めてぼかしただけの画像(暗くしない。アルバムの詳細・ディスクの上の地に使う) */
fun artBlurOnly(src: Bitmap): ImageBitmap? = runCatching {
    val n = ArtBackdrop.N
    val soft = if (Build.VERSION.SDK_INT >= 26 && src.config == Bitmap.Config.HARDWARE) src.copy(Bitmap.Config.ARGB_8888, false) else src
    val small = Bitmap.createScaledBitmap(soft, n, n, true)
    val raw = IntArray(n * n)
    small.getPixels(raw, 0, n, 0, 0, n, n)
    Bitmap.createBitmap(GlassMath.blur(raw, n, n, 4), n, n, Bitmap.Config.ARGB_8888).asImageBitmap()
}.getOrNull()

/** ガラスのときの上の地(アルバムの詳細・ディスク): ジャケットのぼかしを敷き、地の色の幕(上 70%→下 100%)で文字を読みやすくする */
@Composable
fun rememberArtBlurHeader(art: ImageBitmap?): ImageBitmap? {
    val on = LocalGlass.current.on
    val v by produceState<ImageBitmap?>(null, art, on) {
        value = if (art == null || !on) null else withContext(Dispatchers.Default) { artBlurOnly(art.asAndroidBitmap()) }
    }
    return v
}

/**
 * 上の地を描く(img が null なら何もしない)。ぼかしと地の色の幕を小さな画像 1 枚に合わせておき、大きさが変わったときだけ作り直す。
 * 下の端は透かして、後ろの背景(和紙など)になじませる(切れ目が横の線に見えないように)
 */
fun Modifier.artBlurHeader(img: ImageBitmap?, ground: Color): Modifier = if (img == null) this else this.drawWithCache {
    val w = ArtBackdrop.N
    val h = (w * size.height / size.width.coerceAtLeast(1f)).toInt().coerceIn(1, w * 4)
    val out = ImageBitmap(w, h)
    val c = androidx.compose.ui.graphics.Canvas(out)
    val side = maxOf(w, h)
    val p = androidx.compose.ui.graphics.Paint().apply { filterQuality = androidx.compose.ui.graphics.FilterQuality.Low }
    c.drawImageRect(img, IntOffset.Zero, IntSize(img.width, img.height), IntOffset((w - side) / 2, (h - side) / 2), IntSize(side, side), p)
    val area = androidx.compose.ui.geometry.Rect(0f, 0f, w.toFloat(), h.toFloat())
    fun fill(brush: Brush, mode: androidx.compose.ui.graphics.BlendMode) = c.drawRect(
        area, androidx.compose.ui.graphics.Paint().apply { brush.applyTo(area.size, this, 1f); blendMode = mode },
    )
    fill(Brush.verticalGradient(listOf(ground.copy(alpha = 0.70f), ground.copy(alpha = 0.86f), ground)), androidx.compose.ui.graphics.BlendMode.SrcOver)
    fill(Brush.verticalGradient(0f to Color.Black, 0.72f to Color.Black, 1f to Color.Transparent), androidx.compose.ui.graphics.BlendMode.DstIn)
    onDrawBehind {
        drawImage(
            out, IntOffset.Zero, IntSize(w, h), dstSize = IntSize(size.width.toInt(), size.height.toInt()),
            filterQuality = androidx.compose.ui.graphics.FilterQuality.Low,
        )
    }
}

/** ジャケットの静止のぼかし(曲が変わったときに裏で 1 回だけ作る) */
@Composable
fun rememberArtBackdrop(art: ImageBitmap?): ArtBackdrop? {
    val v by produceState<ArtBackdrop?>(null, art) {
        value = if (art == null) null else withContext(Dispatchers.Default) { ArtBackdrop.make(art.asAndroidBitmap()) }
    }
    return v
}

/** 再生画面の背景(1 = 和紙、2 = ジャケット、3 = なし)に合う、ガラスに透ける画像。size は背景の大きさ(px) */
@Composable
fun rememberPageBackdrop(mode: Int, art: ImageBitmap?, size: IntSize, ground: Color, top: Color, bottom: Color): ArtBackdrop? {
    val v by produceState<ArtBackdrop?>(null, mode, art, size, ground, top, bottom) {
        value = if (size.width <= 0 || size.height <= 0) null
        else withContext(Dispatchers.Default) { ArtBackdrop.page(mode, art?.asAndroidBitmap(), size, ground.toArgb(), top.toArgb(), bottom.toArgb()) }
    }
    return v
}

/** 画像を ContentScale.Crop で size に描くときの倍率と、ずらし */
private fun cropFit(ab: ArtBackdrop): Triple<Float, Float, Float> {
    val w = ab.size.width.toFloat()
    val h = ab.size.height.toFloat()
    // 画面と同じ縦横比で作ったもの(page)は、上の端をそろえる
    if (ab.w != ab.h) return Triple(w / ab.w, 0f, 0f)
    val sc = maxOf(w, h) / ab.w
    return Triple(sc, (w - ab.w * sc) / 2f, (h - ab.h * sc) / 2f)
}

internal fun DrawScope.drawArt(ab: ArtBackdrop, dx: Float, dy: Float) {
    val (sc, ox, oy) = cropFit(ab)
    drawImage(
        ab.image, IntOffset.Zero, IntSize(ab.w, ab.h),
        dstOffset = IntOffset((ox + dx).toInt(), (oy + dy).toInt()), dstSize = IntSize((ab.w * sc).toInt().coerceAtLeast(1), (ab.h * sc).toInt().coerceAtLeast(1)),
        filterQuality = androidx.compose.ui.graphics.FilterQuality.Low,
    )
    if (ab.dim > 0f) drawRect(Color.Black.copy(alpha = ab.dim * 0.45f))
}

/** ジャケットの静止のぼかしを、この場所から見た位置で描く(dx, dy: 地の左上 − この部品の左上) */
fun drawArtAt(scope: DrawScope, ab: ArtBackdrop, dx: Float, dy: Float) = scope.drawArt(ab, dx, dy)

/** 背景の場所と大きさを ab に覚えさせる(ガラスが同じ場所を切り取れるように) */
fun Modifier.artPlace(ab: ArtBackdrop): Modifier = onGloballyPositioned { ab.origin = it.positionInRoot(); ab.size = it.size }

/** ジャケットの静止のぼかしの地(全面に描く)。この上のガラスは LocalArtBackdrop から同じ画像を切り取る */
@Composable
fun ArtBlurBackground(ab: ArtBackdrop, modifier: Modifier) {
    Box(
        modifier
            .artPlace(ab)
            .drawBehind { drawRect(Color.Black); drawArt(ab, 0f, 0f) },
    )
}

/** ab の上の、この場所(画面の中、px)の明るさ(sRGB の灰色) */
internal fun artGray(ab: ArtBackdrop, pos: Offset, sz: IntSize): Float {
    if (ab.size.width <= 0) return GlassMath.grayOfLuminance(ab.avgLum)
    val (sc, ox, oy) = cropFit(ab)
    val x = (pos.x - ab.origin.x - ox) / sc
    val y = (pos.y - ab.origin.y - oy) / sc
    val l = GlassMath.regionLuminance(ab.px, ab.w, ab.h, x, y, sz.width / sc, sz.height / sc)
    return GlassMath.grayOfLuminance(l * (1f - ab.dim * 0.45f).let { it * it })
}

