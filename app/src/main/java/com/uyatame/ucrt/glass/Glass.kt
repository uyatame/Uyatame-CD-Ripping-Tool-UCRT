package com.uyatame.ucrt.glass

import android.graphics.BlurMaskFilter
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.LocalContentColor
import kotlinx.coroutines.launch

/** ガラスの上にいる(部品は、自分の地を塗らずにガラスを透かす) */
val LocalOnGlass = compositionLocalOf { false }

/** ガラスの上の副文字の色(主文字は LocalContentColor) */
val LocalGlassSub = compositionLocalOf { Color.Unspecified }

/** 今いるガラスが暗いか(選んだ項目の泡などの色を決めるため) */
val LocalGlassDark = compositionLocalOf { false }

/** ガラスの面の色。L #FAF9F7・D #1F2023(コントラストを上げるときは白・黒) */
fun glassTint(dark: Boolean, contrast: Boolean = false): Color =
    if (contrast) (if (dark) Color.Black else Color.White) else if (dark) Color(0xFF1F2023) else Color(0xFFFAF9F7)

/** ガラスの上にいるときはガラスの主文字の色、いなければ c(金・赤・青の細い文字をガラスに直接置かないため) */
@Composable
fun onGlassText(c: Color): Color = if (LocalOnGlass.current) LocalContentColor.current else c

/** ガラスの上にいるときはガラスの副文字の色、いなければ c */
@Composable
fun onGlassSub(c: Color): Color = if (LocalOnGlass.current) LocalGlassSub.current else c

/** ガラスの上の主文字の色 */
fun glassText(dark: Boolean): Color = if (dark) Color(0xFFF3F2EF) else Color(0xFF1E1F22)

/** ガラスの上の副文字の色(L #44464B・D #C9C7C3) */
fun glassSubText(dark: Boolean): Color = if (dark) Color(0xFFC9C7C3) else Color(0xFF44464B)

/** ガラスの種類 */
enum class GlassKind {
    /** アイコンだけの部品(下部バー・丸ボタン)。面の色 25〜45%、ぼかし 3dp */
    Icon,
    /** 文字の多い部品(ミニプレーヤー・シート・メニュー・サイドメニュー)。面の色 40〜88%、ぼかし 8dp */
    Text,
    /** 再生画面・ロック画面・リスニングルーム。面の色なし、後ろが明るいときだけ暗い幕 */
    Clear,
}

/** 青いガラス(「取り込む」と「再生」だけ)。白い文字が 4.5:1 以上になる青 */
@Composable
fun glassBlue(): Color {
    val c = FluentTheme.colors.brandBackground1
    return remember(c) {
        // 暗いテーマの淡い青は、そのまま暗くすると灰色にくすむので、先に鮮やかさを上げる(無彩色の差し色はそのまま)
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(c.toArgb(), hsv)
        if (hsv[1] in 0.15f..0.65f) hsv[1] = 0.65f
        Color(GlassMath.blueForWhite(android.graphics.Color.HSVToColor(hsv)))
    }
}

// ---------------- 描く道具 ----------------

/** 角丸の半径(px)。短い辺の半分まで */
private fun radiusPx(r: Float, s: Size) = r.coerceAtMost(minOf(s.width, s.height) / 2f)

private fun rrect(s: Size, r: Float, grow: Float = 0f) = RoundRect(
    -grow, -grow, s.width + grow, s.height + grow, CornerRadius((radiusPx(r, s) + grow).coerceAtLeast(0f)),
)

/** 浮かぶ部品の影: 下 6dp、ぼかし 20dp。ガラスの下には描かない(透けて見えてしまうため) */
private fun DrawScope.glassShadow(path: Path, r: Float, a: Float, paint: android.graphics.Paint) {
    val dy = 6.dp.toPx()
    clipPath(path, ClipOp.Difference) {
        if (Build.VERSION.SDK_INT >= 28) {
            paint.color = Color.Black.copy(alpha = a).toArgb()
            if (paint.maskFilter == null) paint.maskFilter = BlurMaskFilter(17.dp.toPx(), BlurMaskFilter.Blur.NORMAL)
            val rr = radiusPx(r, size)
            drawIntoCanvas { it.nativeCanvas.drawRoundRect(0f, dy, size.width, size.height + dy, rr, rr, paint) }
        } else {
            // Android 8 以下は、ぼかした影をすばやく描けないので、薄い角丸を重ねる
            val n = 8
            val step = 20.dp.toPx() / n
            for (i in 0 until n) {
                val g = step * (i + 0.5f) - 4.dp.toPx()
                val k = 1f - i / n.toFloat()
                val rr = rrect(size, r, g)
                drawRoundRect(
                    Color.Black.copy(alpha = a * 0.24f * k), Offset(rr.left, rr.top + dy), Size(rr.width, rr.height), CornerRadius(rr.topLeftCornerRadius.x),
                )
            }
        }
    }
}

/**
 * 縁の光: 光の来る側(標準は左上)に白 70%、反対側に白 25% の 1dp と、内側ににじむ光。
 * 光の向き(GlassLight.angle)は描くときに読む
 */
private fun DrawScope.glassRimLight(path: Path, r: Float, dark: Boolean, contrast: Boolean, moving: Boolean, strength: Float) {
    if (contrast) {
        val w = 1.5.dp.toPx()
        val rr = rrect(size, r, -w / 2)
        drawRoundRect(if (dark) Color.White.copy(alpha = 0.9f) else Color.Black.copy(alpha = 0.8f), Offset(rr.left, rr.top), Size(rr.width, rr.height), CornerRadius(rr.topLeftCornerRadius.x), style = Stroke(w))
        return
    }
    val a = if (moving) GlassLight.angle else REST_ANGLE
    val c = Offset(size.width / 2, size.height / 2)
    // 光の向きに沿って、部品の端から端まで
    val dx = kotlin.math.cos(a); val dy = kotlin.math.sin(a)
    val half = (kotlin.math.abs(dx) * size.width + kotlin.math.abs(dy) * size.height) / 2
    val from = c + Offset(dx * half, dy * half)
    val to = c - Offset(dx * half, dy * half)
    fun light(top: Float, mid: Float, low: Float) = Brush.linearGradient(
        0f to Color.White.copy(alpha = top * strength), 0.45f to Color.White.copy(alpha = mid * strength), 1f to Color.White.copy(alpha = low * strength), start = from, end = to,
    )
    clipPath(path) {
        // 内側ににじむ光(幅を変えた線を重ねて、縁ほど明るく)
        val soft = light(0.16f, 0.02f, 0.07f)
        for (w in intArrayOf(4, 8, 14)) drawPath(path, soft, style = Stroke(w.dp.toPx()))
    }
    val w = 1.dp.toPx()
    val rr = rrect(size, r, -w / 2)
    drawRoundRect(light(0.70f, 0.32f, 0.25f), Offset(rr.left, rr.top), Size(rr.width, rr.height), CornerRadius(rr.topLeftCornerRadius.x), style = Stroke(w))
}

private val REST_ANGLE = GlassMath.rimAngle(0f, 0.6f)

// ---------------- 押したときの光 ----------------

/** 押している場所と強さ(0..1) */
private class Press(val amount: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>) {
    var at by mutableStateOf(Offset.Zero)
}

/** 押すと内側から光って、少し(1.04 倍)ふくらむ。中のボタンの働きは変えない(触っているのを見るだけ) */
@Composable
private fun rememberPress(on: Boolean): Pair<Press, Modifier> {
    val p = remember { Press(Animatable(0f)) }
    val scope = rememberCoroutineScope()
    if (!on) {
        // (押している間に使えなくなったとき、光ったまま残らないように)
        androidx.compose.runtime.LaunchedEffect(p) { p.amount.snapTo(0f) }
        return p to Modifier
    }
    val still = LocalGlass.current.still
    val m = Modifier
        .graphicsLayer { if (!still) { val s = 1f + 0.04f * p.amount.value; scaleX = s; scaleY = s } }
        .pointerInput(Unit) {
            awaitEachGesture {
                val d = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                p.at = d.position
                scope.launch { p.amount.animateTo(1f, tween(120)) }
                do {
                    val e = awaitPointerEvent(PointerEventPass.Final)
                    e.changes.firstOrNull()?.let { p.at = it.position }
                } while (e.changes.any { it.pressed })
                scope.launch { p.amount.animateTo(0f, tween(280)) }
            }
        }
    return p to m
}

// ---------------- ガラスの面 ----------------

/**
 * ガラスの面。後ろから: 背景の写し(彩度 1.5 倍・ぼかし) → レンズ → 面の色 → 縁の光 → 中身。影は外側だけ。
 * - radius: 角丸(短い辺の半分まで。カプセルは大きな値でよい)
 * - dark: ガラスの明暗(null ならテーマ)。adaptive: 後ろの明るさに合わせて明暗を切り替える(小さい部品だけ)
 * - floating: 影を付ける(浮かぶ部品だけ)
 * - press: 触ると光ってふくらむ
 * - blue: 青いガラスの色(「取り込む」「再生」だけ)
 * - solid: 不透明に寄せる割合(全部に広げたシート)
 */
@Composable
fun GlassSurface(
    modifier: Modifier,
    radius: Dp,
    kind: GlassKind = GlassKind.Text,
    dark: Boolean? = null,
    adaptive: Boolean = false,
    floating: Boolean = true,
    press: Boolean = false,
    blue: Color? = null,
    solid: () -> Float = { 0f },
    content: @Composable BoxScope.() -> Unit,
) {
    val g = LocalGlass.current
    val themeDark = FluentTheme.colors.background1.luminance() < 0.5f
    val art = LocalArtBackdrop.current
    val shot = LocalGlassShot.current
    val b = if (art == null && shot == null) LocalBackdrop.current else null
    // 後ろを写すか(静止のジャケットの地は、どの段でも同じ画像を切り取るだけなので写せる)
    val see = g.on && !g.contrast && (art != null || (g.blur && (shot != null || b != null)))
    // 窓の中の位置と、画面の中の位置。シート・メニューの後ろの絵(shot)は開いたあとに撮れるので、撮れる前から両方を覚えておく
    // (あとから片方に切り替えると、位置が窓の中のまま残り、映る場所がずれていた)
    var inRoot by remember { mutableStateOf(Offset.Zero) }
    var onScreen by remember { mutableStateOf(Offset.Zero) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    // 後ろの明るさ・ばらつき。測れるまでは中くらいを見込む
    val guess = if (kind == GlassKind.Clear) 0.3f else if (dark ?: themeDark) 0.35f else 0.75f
    var gray by remember { mutableFloatStateOf(guess) }
    var detail by remember { mutableFloatStateOf(0.09f) }
    var auto by remember { mutableStateOf(themeDark) }
    if (see) {
        LaunchedEffect(b, shot, art, adaptive) {
            var first = true
            snapshotFlow {
                val at = if (shot != null) onScreen else inRoot
                val sz = box
                when {
                    sz.width <= 0 -> null
                    art != null -> artGray(art, at, sz) to 0.05f
                    shot != null -> shot.probe?.stats(at.x - shot.screen.x, at.y - shot.screen.y, sz)
                    else -> b?.probe?.stats(at.x - b.origin.x, at.y - b.origin.y, sz)
                }
            }.collect { v ->
                if (v == null) return@collect
                val (n, d) = v
                if (first || kotlin.math.abs(n - gray) >= 0.02f) gray = if (first) n else GlassMath.follow(gray, n)
                if (first || kotlin.math.abs(d - detail) >= 0.03f) detail = d
                auto = if (first) n < 0.5f else GlassMath.adaptDark(auto, gray)
                first = false
            }
        }
    }
    val isDark = when {
        blue != null -> true
        kind == GlassKind.Clear -> dark ?: true
        dark != null -> dark
        adaptive && see -> auto
        else -> themeDark
    }
    val part = when (kind) { GlassKind.Icon -> GlassMath.Part.ICON; GlassKind.Text -> GlassMath.Part.TEXT; GlassKind.Clear -> GlassMath.Part.CLEAR }
    // 写すものが無いときは、静止の段と同じ濃さにする
    val look = if (see || kind == GlassKind.Clear) g.look else g.look.copy(tier = GlassMath.STATIC)
    val aim = if (blue != null) 0.92f else GlassMath.surface(part, isDark, gray, look)
    val alpha by animateFloatAsState(aim, tween(200), label = "glass-a")
    val tint by animateColorAsState(blue ?: glassTint(isDark, g.contrast), tween(200), label = "glass-c")
    val shadowA by animateFloatAsState(GlassMath.shadowAlpha(if (see) detail else 0.09f), tween(200), label = "glass-s")
    // clear: 後ろが明るいときだけ、下に暗い幕。白のうすい膜で面だと分かるようにする
    val veil = if (kind == GlassKind.Clear && blue == null && aim == 0f && isDark) GlassMath.clearVeil(gray) else 0f
    val film = if (kind == GlassKind.Clear && blue == null && aim == 0f) 0.08f else 0f
    val fg = if (blue != null) Color.White else glassText(isDark)
    val sub = if (blue != null) Color.White.copy(alpha = 0.92f) else glassSubText(isDark)
    val own: GraphicsLayer? = if (see && (g.lens || (kind == GlassKind.Text && art == null)) && Build.VERSION.SDK_INT >= 31 && blue == null) rememberGraphicsLayer() else null
    // (層を作り直したら、効果も掛け直す)
    val fx = remember(own) { FxCache() }
    val path = remember { Path() }
    val shadow = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val (pressed, pressMod) = rememberPress(press && g.on)
    val shape = remember(radius) { RoundedCornerShape(radius) }
    val moving = g.lens && g.tilt && !g.still
    Box(
        modifier
            .then(pressMod)
            .onGloballyPositioned {
                inRoot = it.positionInRoot()
                onScreen = it.positionOnScreen()
                if (it.size != box) box = it.size
            }
            .drawBehind {
                if (size.minDimension < 1f) return@drawBehind
                val pos = if (shot != null) onScreen else inRoot
                val r = radius.toPx()
                path.reset(); path.addRoundRect(rrect(size, r))
                if (floating) glassShadow(path, r, shadowA, shadow)
                clipPath(path) {
                    if (see && blue == null) {
                        val back: DrawScope.() -> Unit = {
                            when {
                                art != null -> drawArt(art, art.origin.x - pos.x, art.origin.y - pos.y)
                                shot != null -> shot.draw(this, pos)
                                b != null && b.ready -> b.draw(this, pos)
                            }
                        }
                        val has = art != null || shot != null || b?.ready == true
                        if (!has) drawRect(tint)
                        else if (own != null) {
                            // 文字の多い部品は、写しの 3dp に足して 8dp のぼかしにする(静止のジャケットは、もうぼけている)
                            val extra = if (kind == GlassKind.Text && art == null) 7.4.dp.toPx() else 0f
                            if (g.lens) {
                                fx.lens(own, size, radiusPx(r, size), extra, density)
                                own.record { back() }
                                drawLayer(own)
                            } else {
                                // レンズなし: 半分の解像度でぼかして 2 倍に伸ばす
                                fx.blur(own, extra / 2f)
                                own.record(IntSize(kotlin.math.ceil(size.width / 2).toInt().coerceAtLeast(1), kotlin.math.ceil(size.height / 2).toInt().coerceAtLeast(1))) {
                                    scale(0.5f, 0.5f, Offset.Zero) { back() }
                                }
                                drawRect(tint)
                                scale(2f, 2f, Offset.Zero) { drawLayer(own) }
                            }
                        } else back()
                    }
                    if (veil > 0f) drawRect(Color.Black.copy(alpha = veil))
                    if (film > 0f) drawRect(Color.White.copy(alpha = film))
                    val a = alpha + (0.96f - alpha).coerceAtLeast(0f) * solid()
                    if (a > 0f) drawRect(tint.copy(alpha = a.coerceIn(0f, 1f)))
                    val pa = pressed.amount.value
                    if (pa > 0f) {
                        val rad = maxOf(size.height, 56.dp.toPx()) * 1.2f
                        drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.34f * pa), Color.White.copy(alpha = 0.06f * pa)), pressed.at, rad))
                    }
                }
            },
        propagateMinConstraints = true,
    ) {
        Box(Modifier.clip(shape), propagateMinConstraints = true) {
            CompositionLocalProvider(
                LocalContentColor provides fg, LocalGlassSub provides sub, LocalOnGlass provides true, LocalGlassDark provides isDark,
            ) { content() }
        }
        // 縁の光は別の層に描く(傾きで動いても、中身は描き直さない)
        val rim = remember { Path() }
        Box(
            Modifier.matchParentSize().graphicsLayer {}.drawBehind {
                if (size.minDimension < 4f) return@drawBehind
                val r = radius.toPx()
                rim.reset(); rim.addRoundRect(rrect(size, r))
                glassRimLight(rim, r, isDark, g.contrast, moving, (1f - solid()).coerceIn(0f, 1f))
            },
        )
    }
}

/** 効果は大きさが変わったときだけ作り直す */
private class FxCache {
    private var key = ""
    fun lens(layer: GraphicsLayer, s: Size, r: Float, blur: Float, density: Float) {
        val k = "l${s.width.toInt()}x${s.height.toInt()}/$r/$blur"
        if (k == key || Build.VERSION.SDK_INT < 33) return
        key = k
        // 曲げる幅は角丸の半径以下(大きな面では 24dp まで)
        val band = (r * 0.72f).coerceAtMost(24f * density)
        val amount = (band * 1.15f).coerceAtMost(minOf(s.width, s.height) * 0.45f)
        layer.renderEffect = LensShader.effect(s.width, s.height, r, band, amount, inner = blurEffect(blur))?.asComposeRenderEffect()
    }
    fun blur(layer: GraphicsLayer, blur: Float) {
        val k = "b$blur"
        if (k == key || Build.VERSION.SDK_INT < 31) return
        key = k
        layer.renderEffect = blurEffect(blur)?.asComposeRenderEffect()
    }
}

/** Liquid Glass のときだけガラスの面に入れる(Calm ならそのまま) */
@Composable
fun GlassIf(
    modifier: Modifier, radius: Dp, kind: GlassKind = GlassKind.Text, dark: Boolean? = null, floating: Boolean = true, press: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    if (LocalGlass.current.on) GlassSurface(modifier, radius, kind, dark, floating = floating, press = press, content = content)
    else Box(modifier, content = content)
}

/**
 * ガラスの上に金(HR・ビットパーフェクト・ネイティブDSD/DoP)などの色の文字を置くときの、小さな下地(面の色)。金はガラスに直接置かない
 */
fun Modifier.onGlassChip(on: Boolean, dark: Boolean): Modifier = if (!on) this else this
    .clip(RoundedCornerShape(4.dp))
    .drawBehind { drawRect(if (dark) Color(0xFF1F2023) else Color(0xFFFAF9F7)) }

/**
 * つまみ(シークバー・音量・つまみの棒): 触っている間だけ、28dp のレンズになる。
 * track: 溝を、もとの場所に描く(レンズの中では 1.5 倍に見せる)。amount: 0 = ふだん、1 = 触っている
 */
fun DrawScope.lensThumb(at: Offset, small: Float, amount: Float, ink: Color, dark: Boolean, track: DrawScope.() -> Unit) {
    val r = small + (14.dp.toPx() - small) * amount
    if (amount < 1f) drawCircle(ink.copy(alpha = ink.alpha * (1f - amount)), r, at)
    if (amount <= 0f) return
    val path = Path().apply { addOval(androidx.compose.ui.geometry.Rect(at, r)) }
    // 影
    drawCircle(Brush.radialGradient(0.70f to Color.Black.copy(alpha = 0.22f * amount), 1f to Color.Transparent, center = at + Offset(0f, 2.dp.toPx()), radius = r * 1.45f), r * 1.45f, at + Offset(0f, 2.dp.toPx()))
    clipPath(path) {
        drawCircle(if (dark) Color(0xFF3A3B3F).copy(alpha = 0.92f * amount) else Color.White.copy(alpha = 0.92f * amount), r, at)
        scale(1.5f, 1.5f, at) { track() }
        drawCircle(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.30f * amount), Color.Transparent), at - Offset(r, r), at + Offset(r * 0.3f, r * 0.3f)), r, at)
    }
    val w = 1.dp.toPx()
    drawCircle(
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.85f * amount), Color.White.copy(alpha = 0.25f * amount)), at - Offset(r, r), at + Offset(r, r)),
        r - w / 2, at, style = Stroke(w),
    )
}
