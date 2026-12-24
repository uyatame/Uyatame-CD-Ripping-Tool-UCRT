package com.uyatame.ucrt.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.Text

/*
 * 上の見出し(Liquid Glass)。帯は置かず、44dp の丸ボタンと、2 つ以上をまとめた 1 本のピルだけを浮かべる。
 * 大きな見出しは中身といっしょに流れて、流れ切ると中央に小さく出る。上の端では中身を地の色へ薄める
 */

/** 上に重なっている見出しの高さ(スクロールするものの上の余白に足す。Calm のときは 0) */
val LocalTopInset = compositionLocalOf { 0.dp }

/** この画面の上にある、端末のステータスバーの高さ(中身を画面の上の端まで伸ばすため。Calm のときは 0) */
val LocalStatusInset = compositionLocalOf { 0.dp }

/** 上へ up だけはみ出して広げる(置き場所の大きさは変えない) */
fun Modifier.extendUp(up: Dp): Modifier = this.layout { m, c ->
    val u = up.roundToPx()
    val p = m.measure(Constraints.fixed(c.maxWidth, c.maxHeight + u))
    layout(c.maxWidth, c.maxHeight) { p.place(0, -u) }
}

/** 上の見出しに隠れない余白 */
@Composable
fun topInset(): Dp = LocalTopInset.current

/** 中身がどれだけ上へ流れたか(px)。スクロールの位置といっしょに覚えておく */
@Stable
class HeaderScroll(start: Float = 0f) : NestedScrollConnection {
    var offset by mutableFloatStateOf(start)
        private set
    /** 大きな見出しの高さ(0 = 見出しが無く、縮まない) */
    var titleH by mutableIntStateOf(0)
    /** 見出しが縮んだ分(px) */
    val collapse: Float get() = offset.coerceIn(0f, titleH.toFloat())
    /** 縮んだ割合 */
    val frac: Float get() = if (titleH <= 0) 0f else collapse / titleH

    /** 一覧を先頭へ戻したとき */
    fun reset() { offset = 0f }

    /** 高速スクロールなどで飛んだとき(先頭なら見出しを戻し、途中なら縮める) */
    fun jump(top: Boolean) { offset = if (top) 0f else maxOf(offset, titleH + 200f) }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f) offset = (offset - consumed.y).coerceAtLeast(0f)
        // 下へ引いて余ったら、いちばん上にいる
        if (available.y > 0.5f) offset = 0f
        return Offset.Zero
    }

    companion object {
        val Saver = Saver<HeaderScroll, Float>({ it.offset }, { HeaderScroll(it) })
    }
}

val LocalHeaderScroll = compositionLocalOf<HeaderScroll?> { null }

/** ピルの中にいる(アイコンのボタンを 44dp で並べる) */
val LocalInPill = compositionLocalOf { false }

/** このピルから開いているメニューの数(開いている間、ピルはメニューに変わったように見せる) */
val LocalPillMenus = compositionLocalOf<androidx.compose.runtime.MutableIntState?> { null }

/**
 * 見出し付きの画面の枠。
 * - Calm: 見出しの下に中身を並べる(inline なら見出しは中身の側がスクロールの中に置く)
 * - Liquid Glass: 中身を画面いっぱいに置き、見出しのボタンを上に浮かべる。中身は下をくぐる
 *   (スクロールするものは、上の余白に topInset() を足すこと)
 */
@Composable
fun GlassTopFrame(
    header: @Composable () -> Unit,
    inline: Boolean = false,
    /** 上の端で中身を薄めるか(アルバムの詳細では、スクロールするまで薄めない) */
    plate: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val g = LocalGlass.current
    if (!g.on) {
        // (キーボードが出ている間は、その上までに収める。入力欄や検索の結果が裏に隠れない)
        Column(Modifier.fillMaxSize().imePadding()) {
            if (!inline) header()
            content()
        }
        return
    }
    // この画面だけの写し(見出しのボタンは入れない。入れると、ガラスが自分を映すことになる)
    val b = rememberBackdrop()
    b.under = LocalGlassHost.current?.under
    RegisterFrame(b)
    val scroll = rememberSaveable(saver = HeaderScroll.Saver) { HeaderScroll() }
    val up = LocalStatusInset.current
    val ground = FluentTheme.colors.background1
    val plateA = animateFloatAsState(if (plate) 1f else 0f, tween(180), label = "edge")
    // 中身と見出しを、ステータスバーの下まで伸ばす(行は画面の上の端までくぐる)
    SubcomposeLayout(Modifier.fillMaxSize().imePadding()) { c ->
        val upPx = up.roundToPx()
        val bar = subcompose("bar") {
            CompositionLocalProvider(LocalBackdrop provides b, LocalArtBackdrop provides null, LocalHeaderScroll provides scroll) {
                Box(
                    Modifier.fillMaxWidth()
                        // 見出しの全体を、縮んだ分だけ上げる(ボタンの段は GlassHeader が同じだけ下げて、その場に留める)
                        .graphicsLayer { translationY = -scroll.collapse }
                        .padding(top = up),
                ) { header() }
            }
        }.map { it.measure(c.copy(minWidth = 0, minHeight = 0)) }
        val h = bar.maxOfOrNull { it.height } ?: 0
        val body = subcompose("body") {
            CompositionLocalProvider(LocalTopInset provides h.toDp(), LocalStatusInset provides 0.dp, LocalBackdrop provides null, LocalHeaderScroll provides scroll) {
                Column(Modifier.fillMaxSize().nestedScroll(scroll).backdropSource(b, g.blur), content = content)
            }
        }.map { it.measure(Constraints.fixed(c.maxWidth, c.maxHeight + upPx)) }
        val edge = subcompose("edge") {
            // スクロール端の効果: 上の 80dp(見出しが高いときは、その下まで)で中身を地の色へ薄める
            Box(
                Modifier.fillMaxSize().drawBehind {
                    val a = (scroll.offset / 24.dp.toPx()).coerceIn(0f, 1f) * plateA.value
                    if (a <= 0f) return@drawBehind
                    val e = maxOf(80.dp.toPx(), h - scroll.collapse + 20.dp.toPx())
                    drawRect(
                        Brush.verticalGradient(
                            0f to ground.copy(alpha = 0.95f * a), 0.5f to ground.copy(alpha = 0.84f * a), 0.8f to ground.copy(alpha = 0.42f * a), 1f to ground.copy(alpha = 0f),
                            startY = 0f, endY = e,
                        ),
                        size = Size(size.width, e),
                    )
                },
            )
        }.map { it.measure(Constraints.fixed(c.maxWidth, c.maxHeight + upPx)) }
        layout(c.maxWidth, c.maxHeight) {
            body.forEach { it.place(0, -upPx) }
            edge.forEach { it.place(0, -upPx) }
            bar.forEach { it.place(0, -upPx) }
        }
    }
}

/**
 * ガラスの丸ボタン(44dp)。中に 2 つ以上あれば 1 本のピルになる。何も無ければ何も出さない。
 * 中のボタンからメニューを開いている間は消える(メニューが、この場所からふくらむ)
 */
@Composable
fun GlassPill(
    modifier: Modifier = Modifier,
    kind: GlassKind = GlassKind.Icon,
    dark: Boolean? = null,
    adaptive: Boolean = true,
    height: Dp = 44.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val menus = remember { mutableIntStateOf(0) }
    val a = animateFloatAsState(if (menus.intValue > 0) 0f else 1f, tween(if (LocalGlass.current.still) 0 else 120), label = "pill")
    Box(
        modifier
            .layout { m, c ->
                val p = m.measure(c)
                if (p.width < 8.dp.roundToPx()) layout(0, 0) {} else layout(p.width, p.height) { p.place(0, 0) }
            }
            .graphicsLayer { alpha = a.value },
    ) {
        GlassSurface(Modifier.height(height), height / 2, kind, dark, adaptive = adaptive, press = true) {
            CompositionLocalProvider(LocalInPill provides true, LocalPillMenus provides menus) {
                Row(Modifier.height(height), verticalAlignment = Alignment.CenterVertically, content = content)
            }
        }
    }
}

/**
 * 見出し(Liquid Glass): 左に丸ボタン、右にピル、その下に大きな見出し。
 * 流すと大きな見出しが上へ抜け、ボタンの間に小さな見出しが出る
 */
@Composable
fun GlassHeader(
    title: String,
    sub: String? = null,
    /** 左右の余白(外側が付けているときは 0) */
    side: Dp = 16.dp,
    lead: @Composable RowScope.() -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    val scroll = LocalHeaderScroll.current
    Column(Modifier.fillMaxWidth().padding(horizontal = side)) {
        Row(
            // (大きな見出しは、ボタンの後ろをくぐる)
            Modifier.zIndex(1f).fillMaxWidth().graphicsLayer { translationY = scroll?.collapse ?: 0f }.padding(top = 6.dp, bottom = 6.dp).height(44.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GlassPill(content = lead)
            Text(
                title, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).graphicsLayer { alpha = (((scroll?.frac ?: 0f) - 0.6f) / 0.4f).coerceIn(0f, 1f) },
            )
            GlassPill(content = actions)
        }
        if (title.isNotEmpty()) {
        androidx.compose.runtime.DisposableEffect(scroll) { onDispose { scroll?.titleH = 0 } }
        Column(
            Modifier.fillMaxWidth()
                .onSizeChanged { scroll?.titleH = it.height }
                .graphicsLayer { alpha = 1f - ((scroll?.frac ?: 0f) / 0.55f).coerceIn(0f, 1f) }
                .padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 8.dp),
        ) {
            Text(
                title, style = FluentTheme.typography.title1, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            if (!sub.isNullOrEmpty()) {
                Text(sub, style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        }
    }
}

/** ボタンだけの段(大きな見出しの無い画面)。流すと、ボタンの間に小さな見出しが出る */
@Composable
fun GlassBarRow(title: String, lead: @Composable RowScope.() -> Unit, actions: @Composable RowScope.() -> Unit) {
    val scroll = LocalHeaderScroll.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).height(44.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GlassPill(content = lead)
        Text(
            title, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f).graphicsLayer { alpha = (((scroll?.offset ?: 0f) - 260.dp.toPx()) / 60.dp.toPx()).coerceIn(0f, 1f) },
        )
        GlassPill(content = actions)
    }
}

/** Liquid Glass のときだけ丸ボタン・ピルに入れる(Calm ならそのまま) */
@Composable
fun GlassLead(content: @Composable RowScope.() -> Unit) {
    if (LocalGlass.current.on) GlassPill(content = content) else Row(verticalAlignment = Alignment.CenterVertically, content = content)
}

/** 設定のまとまりの面の色(地よりひとつ明るい・暗い、不透明の面) */
@Composable
fun groupColor(): androidx.compose.ui.graphics.Color {
    val c = FluentTheme.colors
    // 明るいテーマでは地より明るい白い面、暗いテーマではひとつ明るい灰色の面
    return if (c.background1.luminance() < 0.5f) androidx.compose.ui.graphics.lerp(c.background1, c.foreground1, 0.07f)
    else androidx.compose.ui.graphics.lerp(c.background1, androidx.compose.ui.graphics.Color.White, 0.85f)
}
