package com.uyatame.ucrt

import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import com.uyatame.ucrt.fluent.FluentIcons
import com.uyatame.ucrt.glass.glassBubble
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.IconButton
import com.uyatame.ucrt.fluent.Surface
import com.uyatame.ucrt.fluent.Text
import kotlinx.coroutines.delay

/** ホーム(最近再生・最近追加・よく聴くの棚) */
const val TAB_HOME = 7

/** 設定(下部バーには出さず、各画面の右上の歯車から開く) */
const val TAB_SETTINGS = 2

/**
 * 画面の見出しに出すナビゲーションのボタン。
 * openMenu: 左上の ☰(サイドメニューを使うとき)、openSettings: 右上の歯車(設定の中では null)、
 * back: 左上の戻る(設定など、タブでない画面。☰ より優先)
 */
class NavActions(
    val openMenu: (() -> Unit)? = null,
    val openSettings: (() -> Unit)? = null,
    val back: (() -> Unit)? = null,
)

val LocalNav = compositionLocalOf { NavActions() }

/** サイドメニューを使っているか(ライブラリのトップは、カテゴリーの一覧の代わりに最近の曲の格子を出す) */
val LocalSideNav = compositionLocalOf { false }

/** 見出しの左: 戻る か ☰(どちらも無ければ何も出さない) */
@Composable
fun NavLeading() {
    val n = LocalNav.current
    val back = n.back
    val menu = n.openMenu
    when {
        back != null -> IconButton(back) { Icon(FluentIcons.ArrowLeft, S(R.string.back)) }
        menu != null -> IconButton(menu) { Icon(FluentIcons.Menu, S(R.string.menu)) }
    }
}

/** 見出しの右端: 設定の歯車 */
@Composable
fun NavTrailing() {
    LocalNav.current.openSettings?.let { open ->
        IconButton(open) { Icon(FluentIcons.Settings, S(R.string.settings)) }
    }
}

/**
 * Calm の下部バー。アイコンだけを並べ(名前は長押しで出す。設定で常に出すこともできる)、
 * 選んでいるタブは差し色の薄い面(56×32、角 16)に差し色のアイコン。影は付けず、上に 1 本の線。
 * ripProgress: 取り込み中なら 0..1(ディスクのアイコンのまわりに進み具合の輪を描く)
 */
@Composable
fun CalmNavBar(
    tabs: List<Triple<ImageVector, String, Int>>,
    selected: Int,
    onTab: (Int) -> Unit,
    labels: Boolean,
    /** 取り込みの進み具合(描くときに読む。進むたびに下部バー全体を作り直さない) */
    ripProgress: (() -> Float)?,
) {
    val sch = FluentTheme.colors
    val line = sch.stroke1
    Row(
        Modifier.fillMaxWidth().background(sch.background1)
            .drawBehind { drawLine(line, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
            .windowInsetsPadding(WindowInsets.navigationBars).height(if (labels) 72.dp else 64.dp)
            .selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEach { (icon, label, i) ->
            val sel = i == selected
            var hint by remember { mutableStateOf(false) }
            LaunchedEffect(hint) { if (hint) { delay(1500); hint = false } }
            Column(
                Modifier.weight(1f).fillMaxHeight()
                    .semantics { role = Role.Tab; this.selected = sel }
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() }, indication = null,
                        onLongClick = { if (!labels) hint = true },
                        onClickLabel = label,
                    ) { onTab(i) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    Modifier.size(width = 56.dp, height = 32.dp).clip(RoundedCornerShape(16.dp))
                        .background(if (sel) sch.brandBackgroundTint else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    val ring = if (i == 1) ripProgress else null
                    val accent = sch.brandForeground1
                    val track = sch.stroke1
                    Icon(
                        icon, label,
                        Modifier.size(24.dp).then(
                            if (ring != null) Modifier.drawBehind {
                                val w = 2.dp.toPx()
                                val r = size.minDimension / 2 + 3.dp.toPx()
                                val tl = Offset(center.x - r, center.y - r)
                                val sz = androidx.compose.ui.geometry.Size(r * 2, r * 2)
                                drawArc(track, 0f, 360f, false, tl, sz, style = Stroke(w))
                                drawArc(accent, -90f, 360f * ring().coerceIn(0f, 1f), false, tl, sz, style = Stroke(w))
                            } else Modifier,
                        ),
                        tint = if (sel) sch.brandForeground1 else sch.foreground2,
                    )
                    if (hint) {
                        val dy = with(LocalDensity.current) { (-44).dp.roundToPx() }
                        Popup(alignment = Alignment.TopCenter, offset = IntOffset(0, dy)) {
                            Surface(shape = RoundedCornerShape(8.dp), color = sch.backgroundDarkStatic, contentColor = sch.foregroundLightStatic) {
                                Text(label, style = FluentTheme.typography.caption1, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                            }
                        }
                    }
                }
                if (labels) {
                    Text(
                        label, style = FluentTheme.typography.caption2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (sel) sch.foreground1 else sch.foreground2,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

/**
 * サイドメニュー(左から出る)。幅は画面の 77%(最大 320dp)、後ろは 32% の暗い幕。
 * 幕を押すか、戻るで閉じる
 */
@Composable
fun SideMenu(open: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(enabled = open, onBack = onDismiss)
    AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
    val w = (LocalConfiguration.current.screenWidthDp * 0.77f).coerceAtMost(320f).dp
    val glass = com.uyatame.ucrt.glass.LocalGlass.current
    // (閉じて隠れきるまでは、下に浮かぶカプセルを出さない。ガラスが重ならないように)
    val moving = remember { androidx.compose.animation.core.MutableTransitionState(false) }
    moving.targetState = open
    if (glass.on && (moving.currentState || moving.targetState)) com.uyatame.ucrt.glass.RegisterOverlay(menu = true)
    val edges = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)
    // Liquid Glass: 画面の端から 8dp 離した、角丸 36dp のガラス(明暗は切り替えず、テーマに合わせる)
    if (glass.on) {
        val host = com.uyatame.ucrt.glass.LocalGlassHost.current
        AnimatedVisibility(
            moving, enter = slideInHorizontally(glass.motion(300)) { -it }, exit = slideOutHorizontally(glass.motion(220)) { -it },
        ) {
            androidx.compose.runtime.CompositionLocalProvider(com.uyatame.ucrt.glass.LocalBackdrop provides host?.behindBar) {
                com.uyatame.ucrt.glass.GlassSurface(
                    Modifier.windowInsetsPadding(edges).padding(8.dp).width(w).fillMaxHeight(), 36.dp,
                ) {
                    Column(Modifier.fillMaxSize().padding(top = 18.dp, bottom = 12.dp)) {
                        Text(
                            "UCRT", style = FluentTheme.typography.title2, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                            modifier = Modifier.padding(start = 24.dp, bottom = 10.dp),
                        )
                        content()
                    }
                }
            }
        }
        return
    }
    AnimatedVisibility(open, enter = slideInHorizontally { -it }, exit = slideOutHorizontally { -it }) {
        val shape = RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp)
        val body: @Composable () -> Unit = {
            Column(
                Modifier.fillMaxSize().windowInsetsPadding(edges).padding(vertical = 12.dp),
            ) { content() }
        }
        Surface(Modifier.width(w + edges.asPaddingValues().calculateStartPadding(androidx.compose.ui.platform.LocalLayoutDirection.current)).fillMaxHeight(), shape = shape, color = FluentTheme.colors.background2) { body() }
    }
}

/** サイドメニューの 1 行 */
@Composable
fun SideMenuItem(icon: ImageVector, label: String, selected: Boolean = false, sub: String? = null, onClick: () -> Unit) {
    val sch = FluentTheme.colors
    val onGlass = com.uyatame.ucrt.glass.LocalOnGlass.current
    val main = if (onGlass) com.uyatame.ucrt.fluent.LocalContentColor.current else sch.foreground1
    val dark = com.uyatame.ucrt.glass.LocalGlassDark.current
    val accent = if (onGlass) com.uyatame.ucrt.glass.glassAccent(dark) else sch.brandForeground1
    val subC = if (onGlass) com.uyatame.ucrt.glass.LocalGlassSub.current else sch.foreground2
    Row(
        Modifier.fillMaxWidth().padding(horizontal = if (onGlass) 10.dp else 12.dp).heightIn(min = if (onGlass) 50.dp else 48.dp)
            .clip(RoundedCornerShape(if (onGlass) 25.dp else 12.dp))
            .then(
                if (onGlass) Modifier.drawBehind {
                    // 選んだ項目はガラスの泡(外側 36 − 余白 10 = 26 で同心)
                    if (selected) glassBubble(Offset.Zero, size, size.height / 2, dark)
                } else Modifier.background(if (selected) sch.brandBackgroundTint else Color.Transparent),
            )
            .semantics { this.selected = selected }
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (selected) accent else subC)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                label, style = FluentTheme.typography.body1, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (selected && !onGlass) accent else main,
                fontWeight = if (selected && onGlass) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
            )
            if (!sub.isNullOrEmpty()) {
                Text(sub, style = FluentTheme.typography.caption1, color = subC, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** サイドメニューのまとまりの区切り(細い線) */
@Composable
fun ColumnScope.SideMenuDivider() {
    val line = FluentTheme.colors.stroke1
    Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp).height(1.dp).background(line))
}

/** サイドメニューの中身を縦に流す(項目が多いときにスクロール) */
@Composable
fun ColumnScope.SideMenuScroll(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { content() }
}
