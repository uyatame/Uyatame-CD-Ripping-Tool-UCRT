package com.uyatame.ucrt

import androidx.compose.runtime.CompositionLocalProvider
import com.uyatame.ucrt.fluent.LocalContentColor
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * リキッドグラス(設定の「表示」で選ぶ見た目)。Fluent 2 の Acrylic(アクリル)の素材で描く。
 *
 * 下のタブとミニプレーヤーなどを、中身の上に浮かぶアクリルの面にする。面の後ろには、その下にある中身を強くぼかして
 * (Android 12 から)映し、ガラスの色を重ね、細かいノイズ(アクリルの手ざわり)と、上が明るく下が暗い細い縁を描く。
 * 中身はガラスの下までスクロールでき、いちばん下はガラスに隠れない分だけ余白を足す(LocalBarInset)。
 * Android 11 までは、ぼかさずに半透明のガラスにする
 */

/** 見た目: 0 = 標準(今まで通り)、1 = リキッドグラス */
val LocalGlass = compositionLocalOf { false }

/** 中身の下に浮かんでいるガラスの高さ(スクロールするものの下の余白に足す。標準の見た目では 0) */
val LocalBarInset = compositionLocalOf { 0.dp }

/** 下に浮かんでいるガラスに隠れない余白 */
@Composable
fun barInset(): Dp = LocalBarInset.current

/** ガラスの後ろに映す中身(記録したもの)と、その画面の中での位置 */
class Backdrop(val layer: GraphicsLayer) {
    var origin = Offset.Zero
}

val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }

@Composable
fun rememberBackdrop(): Backdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { Backdrop(layer) }
}

/** この中身を記録して、ガラスの後ろに映せるようにする */
fun Modifier.backdropSource(b: Backdrop): Modifier = this
    .onGloballyPositioned { b.origin = it.positionInRoot() }
    .drawWithContent {
        b.layer.record { this@drawWithContent.drawContent() }
        drawLayer(b.layer)
    }

/**
 * ガラスの調整(設定の「表示」)。opacity: ガラスの濃さ(0.1〜0.95。小さいほど透ける)、tint: ガラスの色(null = テーマに合わせる)
 */
data class GlassStyle(val opacity: Float = 0.55f, val tint: Color? = null)

val LocalGlassStyle = compositionLocalOf { GlassStyle() }

/** ガラスの色(テーマの明暗に合わせるか、選んだ色) */
@Composable
fun glassTint(): Color {
    val st = LocalGlassStyle.current
    val dark = FluentTheme.colors.background1.luminance() < 0.5f
    return st.tint ?: if (dark) Color(0xFF1F1F23) else Color(0xFFFAFAFC)
}

/** WCAG のコントラスト比 */
private fun contrast(a: Color, b: Color): Float {
    val la = a.luminance() + 0.05f
    val lb = b.luminance() + 0.05f
    return if (la > lb) la / lb else lb / la
}

/**
 * ガラスの上の文字の色。設定の文字の色(テーマの文字の色)が、ガラスの上で読みやすければそのまま、
 * 読みにくければ(ガラスの色や濃さを変えて背景が明るく・暗くなったときなど)白か黒に切り替える
 */
@Composable
fun glassContent(alpha: Float = LocalGlassStyle.current.opacity): Color {
    val scheme = FluentTheme.colors
    val tint = glassTint()
    // ガラスの見た目の色 ≒ 後ろ(背景)の上に、ガラスの色を濃さの分だけ重ねた色
    val bg = androidx.compose.ui.graphics.lerp(scheme.background1, tint.copy(alpha = 1f), alpha.coerceIn(0f, 1f))
    val want = scheme.foreground1
    return if (contrast(want, bg) >= 3.5f) want else if (bg.luminance() > 0.4f) Color(0xFF141418) else Color.White
}

/** アクリルのノイズ(Fluent のアクリルの細かいざらつき)。96×96 の灰色の点を敷き詰めて使う */
private val acrylicNoise: androidx.compose.ui.graphics.ImageBitmap by lazy {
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

/** アクリルのノイズを敷く筆 */
internal val noiseBrush: Brush by lazy {
    androidx.compose.ui.graphics.ShaderBrush(
        androidx.compose.ui.graphics.ImageShader(acrylicNoise, TileMode.Repeated, TileMode.Repeated),
    )
}

/** アクリルの縁(Fluent の浮かぶ面の縁: 上は明るく、下は暗い 1dp の線) */
fun acrylicStroke(dark: Boolean): Brush = Brush.verticalGradient(
    0f to Color.White.copy(alpha = if (dark) 0.14f else 0.75f),
    1f to Color.Black.copy(alpha = if (dark) 0.32f else 0.10f),
)

/**
 * アクリルの面(Fluent 2 の Acrylic)。後ろの中身を強くぼかして映し、ガラスの色を重ね、ノイズと縁を描く。
 * (透ける面なので影は付けない。Android の影は不透明な面の下に描く前提で、透けると影の形が見えてしまう)
 */
@Composable
fun GlassSurface(modifier: Modifier, shape: Shape, content: @Composable BoxScope.() -> Unit) {
    val b = LocalBackdrop.current
    val blur = rememberGraphicsLayer()
    val pos = remember { floatArrayOf(0f, 0f) }
    val scheme = FluentTheme.colors
    val dark = scheme.background1.luminance() < 0.5f
    val canBlur = Build.VERSION.SDK_INT >= 31 && b != null
    // ガラスの色(後ろが透ける)。ぼかせない端末では、透け方を控えめにして読みやすくする
    // (後ろに映す中身が無いところ(再生画面など)は、なめらかな壁紙の上なので、ぼかさずに同じだけ透かす)
    val clear = Build.VERSION.SDK_INT >= 31
    val alpha = LocalGlassStyle.current.opacity.let { if (clear) it else maxOf(it, 0.88f) }
    val tint = glassTint().copy(alpha = alpha)
    val fg = glassContent(alpha)
    val rim = acrylicStroke(dark)
    Box(
        modifier
            .clip(shape)
            .onGloballyPositioned { val p = it.positionInRoot(); pos[0] = p.x; pos[1] = p.y }
            .drawBehind {
                if (canBlur && b != null) {
                    // (Fluent のアクリルのぼかしの強さ。Fluent UI Android の AcrylicPane と同じくらい)
                    val r = 30.dp.toPx()
                    blur.renderEffect = BlurEffect(r, r, TileMode.Clamp)
                    blur.record(IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1))) {
                        translate(b.origin.x - pos[0], b.origin.y - pos[1]) { drawLayer(b.layer) }
                    }
                    drawLayer(blur)
                }
                drawRect(tint)
                drawRect(noiseBrush, alpha = if (dark) 0.035f else 0.025f)
            }
            .border(1.dp, rim, shape),
    ) {
        // 文字とアイコンの色(黒に決め打ちにせず、ガラスの色と濃さに合わせて読みやすい色にする)
        CompositionLocalProvider(LocalContentColor provides fg) { content() }
    }
}

/**
 * 下のタブ(浮かぶアクリルの面)。選んでいるタブはブランドの色になり、その下の短い線(Fluent の選択の印)が
 * 選んだタブへすべって動く
 */
@Composable
fun GlassTabBar(tabs: List<Triple<ImageVector, String, Int>>, selected: Int, onTab: (Int) -> Unit, modifier: Modifier = Modifier) {
    val idx = tabs.indexOfFirst { it.third == selected }.coerceAtLeast(0)
    val at by animateFloatAsState(idx.toFloat(), spring(dampingRatio = 0.8f, stiffness = 500f), label = "indicator")
    val accent = FluentTheme.colors.brandForeground1
    GlassSurface(modifier.fillMaxWidth().height(60.dp), RoundedCornerShape(FluentTheme.corners.surface)) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 4.dp)) {
            val w = maxWidth / tabs.size
            Row(Modifier.fillMaxSize().selectableGroup()) {
                tabs.forEach { (icon, label, i) ->
                    val sel = i == selected
                    val col = if (sel) accent else LocalContentColor.current.copy(alpha = 0.78f)
                    Column(
                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(FluentTheme.corners.control))
                            .selectable(sel, role = androidx.compose.ui.semantics.Role.Tab) { onTab(i) }
                            .padding(horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                    ) {
                        Icon(icon, label, Modifier.size(24.dp), tint = col)
                        // 長い名前(アップサンプルなど)は、選んでいるときは流して全部見せ、それ以外は省略する
                        Text(
                            label, color = col, maxLines = 1, softWrap = false,
                            overflow = if (sel) TextOverflow.Clip else TextOverflow.Ellipsis, style = FluentTheme.typography.caption2,
                            modifier = if (sel) Modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1200) else Modifier,
                        )
                    }
                }
            }
            // 選択の印(ブランドの色の短い線。選んだタブへすべって動く)
            Box(
                Modifier.align(Alignment.BottomStart).offset(x = w * at + (w - 20.dp) / 2).size(width = 20.dp, height = 3.dp)
                    .clip(RoundedCornerShape(2.dp)).background(accent),
            )
        }
    }
}

/** 横向きの左のレール(縦長のアクリルの面)。選んでいるタブには、左に Fluent の選択の印(縦の短い線) */
@Composable
fun GlassRail(tabs: List<Triple<ImageVector, String, Int>>, selected: Int, onTab: (Int) -> Unit, modifier: Modifier = Modifier) {
    val accent = FluentTheme.colors.brandForeground1
    val dark = FluentTheme.colors.background1.luminance() < 0.5f
    GlassSurface(modifier.width(76.dp), RoundedCornerShape(FluentTheme.corners.surface)) {
        Column(Modifier.padding(vertical = 8.dp, horizontal = 4.dp).selectableGroup(), horizontalAlignment = Alignment.CenterHorizontally) {
            tabs.forEach { (icon, label, i) ->
                val sel = i == selected
                val col = if (sel) accent else LocalContentColor.current.copy(alpha = 0.78f)
                Box(Modifier.fillMaxWidth().height(60.dp)) {
                    Column(
                        Modifier.fillMaxSize().clip(RoundedCornerShape(FluentTheme.corners.control))
                            .background(if (sel) (if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)) else Color.Transparent)
                            .selectable(sel, role = androidx.compose.ui.semantics.Role.Tab) { onTab(i) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                    ) {
                        Icon(icon, label, Modifier.size(24.dp), tint = col)
                        Text(label, color = col, maxLines = 1, overflow = TextOverflow.Ellipsis, style = FluentTheme.typography.caption2)
                    }
                    if (sel) {
                        Box(
                            Modifier.align(Alignment.CenterStart).size(width = 3.dp, height = 16.dp)
                                .clip(RoundedCornerShape(2.dp)).background(accent),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 下に出る帯(ミニプレーヤー・取り込みの進み具合など)の入れ物。
 * 標準の見た目では今まで通りの帯、リキッドグラスでは角の丸い浮かぶガラス
 */
@Composable
fun BarSurface(onClick: () -> Unit, color: Color? = null, content: @Composable () -> Unit) {
    if (LocalGlass.current) {
        GlassSurface(
            Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().clickable(onClick = onClick),
            RoundedCornerShape(FluentTheme.corners.surface),
        ) {
            // 色付きの帯(取り込み中など)は、ガラスにその色を薄く重ねる
            if (color != null) Box(Modifier.matchParentSize().drawBehind { drawRect(color.copy(alpha = 0.35f)) })
            Box(Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) { content() }
        }
    } else {
        // テーマの帯の形(標準・浮いた丸いカード・平らな面と線)
        ThemedBar(onClick, color, content)
    }
}

/**
 * カード。標準の見た目では Fluent のカード、リキッドグラスではアクリルのカード
 * (後ろの壁紙の色が透け、細かいノイズと、上が明るく下が暗い細い縁)
 */
@Composable
fun UCard(
    modifier: Modifier = Modifier,
    colors: com.uyatame.ucrt.fluent.CardColors? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    if (!LocalGlass.current) {
        // テーマのカードの形(塗り・枠線・面なし・表示窓)
        themedCard(modifier, colors, content)
        return
    }
    val scheme = FluentTheme.colors
    val dark = scheme.background1.luminance() < 0.5f
    val shape = RoundedCornerShape(FluentTheme.corners.surface)
    val st = LocalGlassStyle.current
    val base = colors?.containerColor ?: glassTint()
    val alpha = if (Build.VERSION.SDK_INT >= 31) (st.opacity * 0.95f).coerceIn(0.08f, 0.95f) else maxOf(st.opacity, 0.85f)
    com.uyatame.ucrt.fluent.Card(
        modifier.clip(shape).border(1.dp, acrylicStroke(dark), shape).drawBehind { drawRect(noiseBrush, alpha = if (dark) 0.035f else 0.025f) },
        shape = shape,
        elevation = 0.dp,
        border = null,
        colors = com.uyatame.ucrt.fluent.CardDefaults.cardColors(
            containerColor = base.copy(alpha = alpha),
            contentColor = colors?.contentColor ?: glassContent(alpha),
        ),
        content = content,
    )
}

/**
 * リキッドグラスの壁紙(ガラスの後ろに透ける色)。テーマの色から作った、ぼんやりした光のにじみ
 */
fun Modifier.glassWallpaper(primary: Color, tertiary: Color, secondary: Color, base: Color, dark: Boolean): Modifier = drawBehind {
    drawRect(base)
    val a = if (dark) 0.30f else 0.22f
    fun blob(c: Color, cx: Float, cy: Float, r: Float) = drawCircle(
        Brush.radialGradient(listOf(c.copy(alpha = a), Color.Transparent), Offset(cx, cy), r), r, Offset(cx, cy),
    )
    val w = size.width; val h = size.height; val m = maxOf(w, h)
    blob(primary, w * 0.1f, h * 0.08f, m * 0.65f)
    blob(tertiary, w * 0.95f, h * 0.55f, m * 0.6f)
    blob(secondary, w * 0.2f, h * 0.95f, m * 0.55f)
}

/** リキッドグラスのときだけ、中身をガラスのカプセルに入れる(標準の見た目では、そのまま) */
@Composable
fun GlassIf(shape: Shape, content: @Composable () -> Unit) {
    if (LocalGlass.current) GlassSurface(Modifier, shape) { Box(Modifier.padding(horizontal = 10.dp, vertical = 2.dp)) { content() } }
    else content()
}
