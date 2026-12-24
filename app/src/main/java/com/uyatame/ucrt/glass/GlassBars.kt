package com.uyatame.ucrt.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.Surface
import com.uyatame.ucrt.fluent.Text
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/*
 * 画面の下に浮かぶガラスのカプセル(下部バー・ミニプレーヤー・取り込み中・Spotify・曲を選ぶ帯)
 */

/** カプセルの中にいる(中身を 56dp に収め、進み具合は下の縁に細く出す) */
val LocalInCapsule = androidx.compose.runtime.compositionLocalOf { false }

/** ガラスの上の差し色(ガラスの明暗がテーマと違うときは、読める明るさに寄せる) */
@Composable
fun glassAccent(dark: Boolean = LocalGlassDark.current): Color {
    val sch = FluentTheme.colors
    val themeDark = sch.background1.luminance() < 0.5f
    val c = sch.brandForeground1
    return if (dark == themeDark) c else if (dark) lerp(c, Color.White, 0.50f) else lerp(c, Color.Black, 0.40f)
}

/** 選んだ項目の泡(ガラスの上の、ひとまわり明るい面) */
fun DrawScope.glassBubble(topLeft: Offset, size: Size, radius: Float, dark: Boolean, a: Float = 1f) {
    val cr = CornerRadius(radius)
    drawRoundRect(Color.White.copy(alpha = (if (dark) 0.16f else 0.55f) * a), topLeft, size, cr)
    val w = 1.dp.toPx()
    drawRoundRect(
        Brush.linearGradient(
            listOf(Color.White.copy(alpha = (if (dark) 0.42f else 0.90f) * a), Color.White.copy(alpha = 0.10f * a), Color.White.copy(alpha = (if (dark) 0.20f else 0.45f) * a)),
            topLeft, topLeft + Offset(size.width, size.height),
        ),
        topLeft + Offset(w / 2, w / 2), Size((size.width - w).coerceAtLeast(0f), (size.height - w).coerceAtLeast(0f)), cr, style = Stroke(w),
    )
}

/** 下へ流すと下部バーを縮め、上へ流すと戻す(24dp 動いたら切り替える) */
class ShrinkOnScroll(private val host: GlassHost, private val step: Float) : NestedScrollConnection {
    private var sum = 0f
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        GlassLight.moved()
        val d = consumed.y
        if (d != 0f) {
            if ((d < 0) != (sum < 0)) sum = 0f
            sum += d
            if (sum < -step) host.shrunk = true else if (sum > step) host.shrunk = false
        }
        // いちばん上まで戻ったら、必ず広げる
        if (available.y > 0.5f) host.shrunk = false
        return Offset.Zero
    }
}

/** 1 つのカプセル */
class Capsule(val key: String, val onClick: () -> Unit, val content: @Composable () -> Unit)

private val MARGIN = 16.dp
private val GAP = 8.dp
private val MINI_H = 56.dp
private val BAR_H = 62.dp
private val DOT = 48.dp

/**
 * 下に浮かぶカプセルをまとめて置く。高さはいつも同じ(縮んでも、一覧の下の余白は動かさない)。
 * capsules: 下から順(いちばん下が、縮んだときに丸の横に並ぶ)。
 * bar: 下部バー(サイドメニューのときなどは null)、dot: 縮んだときの丸の中身
 */
@Composable
fun GlassBottom(
    host: GlassHost,
    capsules: List<Capsule>,
    bottomPad: Dp,
    canShrink: Boolean,
    onDot: () -> Unit,
    dot: (@Composable () -> Unit)?,
    /** 曲を選ぶ帯など、下部バーの代わりに出すとき true(縮めない) */
    replaced: Boolean = false,
    bar: (@Composable BoxScope.() -> Unit)?,
) {
    val g = LocalGlass.current
    val p by animateFloatAsState(if (canShrink && !replaced && host.shrunk && bar != null) 1f else 0f, g.motion(350), label = "shrink")
    // 広がっているときの幅と高さ(縮む間も、並びはこの大きさのまま。外側の計測で決めて、中の計測で使う)
    val open = remember { IntArray(2) }
    // シート・メニューを開いている間は隠す(ガラスの上にガラスを重ねない)
    val shown = animateFloatAsState(if (host.sheets > 0 || host.menus > 0) 0f else 1f, g.motion(200), label = "bottom")
    CompositionLocalProvider(LocalBackdrop provides host.behindBar, LocalArtBackdrop provides null) {
        Layout(
            modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = shown.value },
            content = {
                if (bar != null) GlassSurface(Modifier, BAR_H / 2, GlassKind.Icon, adaptive = true, press = true) {
                    // 広がっているとき: アイコンの並び(縮む間も、もとの幅のまま薄くする)
                    if (p < 1f) Box(
                        Modifier.layout { m, c ->
                            val r = m.measure(Constraints.fixed(maxOf(open[0], c.maxWidth), maxOf(open[1], c.maxHeight)))
                            layout(c.maxWidth, c.maxHeight) { r.place(0, (c.maxHeight - r.height) / 2) }
                        }.graphicsLayer { alpha = (1f - p * 2f).coerceIn(0f, 1f) },
                        content = bar,
                    )
                    if (p > 0f && dot != null) Box(
                        Modifier.fillMaxSize().graphicsLayer { alpha = (p * 2f - 1f).coerceIn(0f, 1f) }
                            .clickable(remember { MutableInteractionSource() }, null, enabled = p > 0.9f, role = Role.Button, onClick = onDot),
                        contentAlignment = Alignment.Center,
                    ) { dot() }
                }
                capsules.forEach { c ->
                    key(c.key) {
                        GlassSurface(Modifier, MINI_H / 2, GlassKind.Text, adaptive = true, press = true) {
                            Box(
                                Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = c.onClick),
                                contentAlignment = Alignment.CenterStart,
                            ) { CompositionLocalProvider(LocalInCapsule provides true) { c.content() } }
                        }
                    }
                }
            },
        ) { ms, cs ->
            val m = MARGIN.roundToPx(); val gap = GAP.roundToPx()
            val w = cs.maxWidth
            val full = (w - m * 2).coerceAtMost(560.dp.roundToPx()).coerceAtLeast(0)
            val left = (w - full) / 2
            val mini = MINI_H.roundToPx(); val barH = BAR_H.roundToPx(); val dotS = DOT.roundToPx()
            val hasBar = bar != null
            val pad = bottomPad.roundToPx()
            val total = pad + (if (hasBar) barH else 0) + capsules.size * mini + (capsules.size - (if (hasBar) 0 else 1)).coerceAtLeast(0) * gap + gap
            fun mix(a: Int, b: Int) = (a + (b - a) * p).roundToInt()
            open[0] = full; open[1] = barH
            var i = 0
            val barP = if (hasBar) ms[i++].measure(Constraints.fixed(mix(full, dotS), mix(barH, dotS))) else null
            // いちばん下のカプセルは、縮むと丸の横に並ぶ(幅も狭くなる)
            val caps = capsules.mapIndexed { k, _ ->
                val cw = if (k == 0 && hasBar) mix(full, (full - dotS - gap).coerceAtLeast(0)) else full
                ms[i++].measure(Constraints.fixed(cw, mini))
            }
            layout(w, total) {
                val base = total - pad
                if (barP != null) {
                    val y = mix(base - barH, base - mini + (mini - dotS) / 2)
                    barP.place(left, y)
                }
                caps.forEachIndexed { k, c ->
                    val wide = base - (if (hasBar) barH + gap else 0) - k * (mini + gap) - mini
                    val shut = base - k * (mini + gap) - mini
                    c.place(if (k == 0 && hasBar) mix(left, left + dotS + gap) else left, if (hasBar) mix(wide, shut) else wide)
                }
            }
        }
    }
}

/**
 * Liquid Glass の下部バーの中身。アイコンだけを並べ、選んだタブに 56×48dp の泡を置く。
 * 泡はタブを替えるとばねで流れ(約 300ms)、指で左右に滑らせても選べる。完全の段では、流れる間だけ下のアイコンをレンズで映す
 */
@Composable
fun GlassTabs(
    tabs: List<Triple<ImageVector, String, Int>>,
    selected: Int,
    onTab: (Int) -> Unit,
    labels: Boolean,
    ripProgress: (() -> Float)?,
) {
    val g = LocalGlass.current
    val dark = LocalGlassDark.current
    val sub = LocalGlassSub.current
    val accent = glassAccent(dark)
    val idx = tabs.indexOfFirst { it.third == selected }
    val at = remember { Animatable(idx.coerceAtLeast(0).toFloat()) }
    var drag by remember { mutableFloatStateOf(-1f) }
    LaunchedEffect(idx, g.still) { if (idx >= 0) at.animateTo(idx.toFloat(), g.bouncy()) }
    // (表に無い画面(設定など)を開いている間は、泡を出さない)
    val seen = animateFloatAsState(if (idx >= 0) 1f else 0f, g.motion(150), label = "bubble")
    val tap by rememberUpdatedState(onTab)
    val list by rememberUpdatedState(tabs)
    val now by rememberUpdatedState(selected)
    val icons = if (g.lens) rememberGraphicsLayer() else null
    val lens = if (g.lens) rememberGraphicsLayer() else null
    val n = tabs.size.coerceAtLeast(1)
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    // 右から左に並べる言語では、並びも指の動きも左右が逆になる
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    Row(
        Modifier.fillMaxSize()
            .pointerInput(n, rtl) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = ((if (rtl) size.width - it.x else it.x) / size.width.coerceAtLeast(1) * n - 0.5f).coerceIn(0f, n - 1f) },
                    onDragCancel = { drag = -1f },
                    onDragEnd = {
                        val to = drag.roundToInt().coerceIn(0, n - 1)
                        drag = -1f
                        list.getOrNull(to)?.third?.let { if (it != now) { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); tap(it) } }
                    },
                ) { c, d -> c.consume(); drag = (drag + (if (rtl) -d else d) / size.width.coerceAtLeast(1) * n).coerceIn(0f, n - 1f) }
            }
            .drawWithContent {
                val v = seen.value
                val cell = (size.width - 8.dp.toPx()) / n
                if (cell < 2f) { drawContent(); return@drawWithContent }
                val pos = (if (drag >= 0f) drag else at.value).let { if (rtl) n - 1 - it else it }
                val bw = 56.dp.toPx().coerceAtMost(cell); val bh = 48.dp.toPx()
                val x = 4.dp.toPx() + (pos + 0.5f) * cell - bw / 2
                val y = (size.height - bh) / 2
                if (v > 0f) glassBubble(Offset(x, y), Size(bw, bh), bh / 2, dark, v)
                if (icons == null || lens == null || v <= 0f) { drawContent(); return@drawWithContent }
                icons.record { this@drawWithContent.drawContent() }
                drawLayer(icons)
                val move = kotlin.math.abs(pos - pos.roundToInt())
                if (move > 0.02f && android.os.Build.VERSION.SDK_INT >= 33) {
                    val fx = LensShader.effect(bw, bh, bh / 2, 14.dp.toPx(), 12.dp.toPx() * (move * 4f).coerceAtMost(1f), 1.06f) ?: return@drawWithContent
                    lens.renderEffect = fx.asComposeRenderEffect()
                    lens.setRoundRectOutline(Offset.Zero, Size(bw, bh), bh / 2)
                    lens.clip = true
                    // (動き始めと止まる前は薄くして、急に白い面が出たり消えたりしないように)
                    lens.alpha = ((move - 0.02f) / 0.12f).coerceIn(0f, 1f)
                    lens.record(IntSize(bw.toInt(), bh.toInt())) {
                        drawRect(if (dark) Color(0xFF3A3B3F) else Color(0xFFFFFFFF))
                        translate(-x, -y) { drawLayer(icons) }
                    }
                    translate(x, y) { drawLayer(lens) }
                }
            }
            .padding(horizontal = 4.dp).selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEach { (icon, label, i) ->
            val sel = i == selected
            var hint by remember { mutableStateOf(false) }
            LaunchedEffect(hint) { if (hint) { delay(1500); hint = false } }
            Column(
                Modifier.weight(1f).fillMaxHeight()
                    .semantics { role = Role.Tab; this.selected = sel }
                    .combinedClickable(remember { MutableInteractionSource() }, null, onLongClick = { if (!labels) hint = true }, onClickLabel = label) { onTab(i) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                val ring = if (i == 1) ripProgress else null
                val track = sub.copy(alpha = 0.35f)
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        icon, label, Modifier.size(if (labels) 22.dp else 24.dp).then(if (ring != null) Modifier.ripRing(track, accent, ring) else Modifier),
                        // (暗い薄いガラスでは後ろの色と青がぶつかって見えにくいので、選んだ印は泡だけにする)
                        tint = if (sel && (!dark || !g.blur || g.tinted || g.contrast || g.reduce)) accent else com.uyatame.ucrt.fluent.LocalContentColor.current,
                    )
                    if (hint) {
                        val dy = with(LocalDensity.current) { (-52).dp.roundToPx() }
                        val sch = FluentTheme.colors
                        Popup(alignment = Alignment.TopCenter, offset = IntOffset(0, dy)) {
                            Surface(shape = RoundedCornerShape(8.dp), color = sch.backgroundDarkStatic, contentColor = sch.foregroundLightStatic) {
                                Text(label, style = FluentTheme.typography.caption1, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                            }
                        }
                    }
                }
                if (labels) Text(
                    label, style = FluentTheme.typography.caption2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (sel) com.uyatame.ucrt.fluent.LocalContentColor.current else sub, modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

/** 取り込みの進み具合の輪 */
fun Modifier.ripRing(track: Color, accent: Color, p: () -> Float): Modifier = drawBehind {
    val w = 2.dp.toPx()
    val r = size.minDimension / 2 + 3.dp.toPx()
    val tl = Offset(center.x - r, center.y - r)
    val sz = Size(r * 2, r * 2)
    drawArc(track, 0f, 360f, false, tl, sz, style = Stroke(w))
    drawArc(accent, -90f, 360f * p().coerceIn(0f, 1f), false, tl, sz, style = Stroke(w))
}

/** カプセルの下の縁の、細い進み具合 */
@Composable
fun BoxScope.CapsuleProgress(p: () -> Float) {
    val fg = glassAccent()
    val bg = LocalGlassSub.current.copy(alpha = 0.22f)
    Box(
        Modifier.align(Alignment.BottomCenter).padding(horizontal = 28.dp).fillMaxWidth().layout { m, c ->
            val h = 2.dp.roundToPx()
            val r = m.measure(Constraints.fixed(c.maxWidth, h))
            layout(c.maxWidth, h) { r.place(0, 0) }
        }.drawBehind {
            val cr = CornerRadius(size.height / 2)
            drawRoundRect(bg, cornerRadius = cr)
            drawRoundRect(fg, size = Size(size.width * p().coerceIn(0f, 1f), size.height), cornerRadius = cr)
        },
    )
}

/**
 * ガラスのカプセルのボタン(高さ 48dp)。blue: 青いガラス(「取り込む」と「再生」だけ。青 92%・白い文字)。
 * 中身といっしょに流れる場所に置くので、後ろは写さない
 */
@Composable
fun GlassButton(
    onClick: () -> Unit, icon: ImageVector, label: String, modifier: Modifier = Modifier, blue: Boolean = false, enabled: Boolean = true, height: Dp = 48.dp,
) {
    CompositionLocalProvider(LocalBackdrop provides null) {
        GlassSurface(
            modifier.graphicsLayer { alpha = if (enabled) 1f else 0.45f }, height / 2, GlassKind.Text, floating = false, press = enabled, blue = if (blue) glassBlue() else null,
        ) {
            Row(
                Modifier.semantics { role = Role.Button }.clickable(remember { MutableInteractionSource() }, null, enabled = enabled, onClick = onClick)
                    .heightIn(min = height).padding(horizontal = 22.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                Icon(icon, null, Modifier.size(20.dp))
                Text(label, style = FluentTheme.typography.body1Strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
