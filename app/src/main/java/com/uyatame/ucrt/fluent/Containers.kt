package com.uyatame.ucrt.fluent

import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// ---------------- カード ----------------

@Immutable
data class CardColors(val containerColor: Color, val contentColor: Color)

object CardDefaults {
    /** Fluent のカード(Background2 の面) */
    @Composable
    fun cardColors(
        containerColor: Color = FluentTheme.colors.background2,
        contentColor: Color = FluentTheme.colors.foreground1,
    ) = CardColors(containerColor, contentColor)
}

/** カード(Fluent 2 の Card: 角 12dp・細い枠・薄い影) */
@Composable
fun Card(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(FluentTheme.corners.surface),
    colors: CardColors = CardDefaults.cardColors(),
    elevation: Dp = 2.dp,
    border: BorderStroke? = BorderStroke(1.dp, FluentTheme.colors.stroke2),
    content: @Composable ColumnScope.() -> Unit,
) {
    CompositionLocalProvider(LocalContentColor provides colors.contentColor) {
        Column(modifier.surface(shape, colors.containerColor, border, elevation), content = content)
    }
}

// ---------------- 一覧の行 ----------------

@Immutable
data class ListItemColors(val containerColor: Color)

object ListItemDefaults {
    @Composable
    fun colors(containerColor: Color = FluentTheme.colors.background1) = ListItemColors(containerColor)
}

/**
 * 一覧の行(Fluent 2 の List item: 1 行は高さ 48dp、2 行は 68dp。
 * 見出しは Body1・説明は Body2 の控えめな色・左のアイコンは控えめな色)
 */
@Composable
fun ListItem(
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    overlineContent: (@Composable () -> Unit)? = null,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    colors: ListItemColors = ListItemDefaults.colors(),
) {
    val c = FluentTheme.colors
    val t = FluentTheme.typography
    val lines = 1 + (if (supportingContent != null) 1 else 0) + (if (overlineContent != null) 1 else 0)
    Row(
        modifier.fillMaxWidth().background(colors.containerColor)
            .heightIn(min = when (lines) { 1 -> 48.dp; 2 -> 68.dp; else -> 88.dp })
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (leadingContent != null) {
            CompositionLocalProvider(LocalContentColor provides c.foreground2, content = leadingContent)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            if (overlineContent != null) {
                CompositionLocalProvider(LocalContentColor provides c.foreground3) { ProvideTextStyle(t.caption1, overlineContent) }
            }
            CompositionLocalProvider(LocalContentColor provides c.foreground1) { ProvideTextStyle(t.body1, headlineContent) }
            if (supportingContent != null) {
                CompositionLocalProvider(LocalContentColor provides c.foreground2) { ProvideTextStyle(t.body2, supportingContent) }
            }
        }
        if (trailingContent != null) {
            CompositionLocalProvider(LocalContentColor provides c.foreground2) { ProvideTextStyle(t.caption1, trailingContent) }
        }
    }
}

// ---------------- 横向きの左のタブ(Fluent の Side rail) ----------------

@Immutable
data class NavigationRailItemColors(
    val selectedIconColor: Color,
    val selectedTextColor: Color,
    val indicatorColor: Color,
    val unselectedIconColor: Color,
    val unselectedTextColor: Color,
)

object NavigationRailItemDefaults {
    /** 選んだタブはブランドの色の文字とアイコン、薄いブランドの色の面 */
    @Composable
    fun colors(
        selectedIconColor: Color = FluentTheme.colors.brandForeground1,
        selectedTextColor: Color = FluentTheme.colors.brandForeground1,
        indicatorColor: Color = FluentTheme.colors.brandBackgroundTint,
        unselectedIconColor: Color = FluentTheme.colors.foreground3,
        unselectedTextColor: Color = FluentTheme.colors.foreground2,
    ) = NavigationRailItemColors(selectedIconColor, selectedTextColor, indicatorColor, unselectedIconColor, unselectedTextColor)
}

@Composable
fun NavigationRail(
    modifier: Modifier = Modifier,
    containerColor: Color = FluentTheme.colors.background1,
    contentColor: Color = FluentTheme.colors.foreground1,
    windowInsets: WindowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start),
    content: @Composable ColumnScope.() -> Unit,
) {
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Column(
            modifier.background(containerColor).windowInsetsPadding(windowInsets).width(80.dp).padding(vertical = 4.dp).selectableGroup(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            content = content,
        )
    }
}

@Composable
fun NavigationRailItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: (@Composable () -> Unit)? = null,
    colors: NavigationRailItemColors = NavigationRailItemDefaults.colors(),
) {
    Column(
        modifier.width(72.dp).heightIn(min = 56.dp).clip(RoundedCornerShape(FluentTheme.corners.popover))
            .selectable(selected, enabled = enabled, role = Role.Tab, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(width = 48.dp, height = 28.dp).clip(CircleShape)
                .background(if (selected) colors.indicatorColor else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalContentColor provides if (selected) colors.selectedIconColor else colors.unselectedIconColor, content = icon)
        }
        if (label != null) {
            CompositionLocalProvider(LocalContentColor provides if (selected) colors.selectedTextColor else colors.unselectedTextColor) {
                ProvideTextStyle(FluentTheme.typography.caption2, label)
            }
        }
    }
}

// ---------------- 画面の枠(中身・下のバー・お知らせ) ----------------

object ScaffoldDefaults {
    val contentWindowInsets: WindowInsets
        @Composable get() = WindowInsets.systemBars
}

/**
 * 画面の枠。下のバーの高さと、システムバーの分を、中身の余白(padding)として渡す。
 * お知らせは下のバーのすぐ上に出す
 */
@Composable
fun Scaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    containerColor: Color = FluentTheme.colors.background1,
    contentColor: Color = FluentTheme.colors.foreground1,
    contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
    content: @Composable (PaddingValues) -> Unit,
) {
    val dir = LocalLayoutDirection.current
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        SubcomposeLayout(modifier.background(containerColor)) { cs ->
            val w = cs.maxWidth
            val h = cs.maxHeight
            val loose = cs.copy(minWidth = 0, minHeight = 0)
            val top = subcompose("top", topBar).map { it.measure(loose) }
            val topH = top.maxOfOrNull { it.height }?.takeIf { it != 0 }
            val bottom = subcompose("bottom", bottomBar).map { it.measure(loose) }
            val bottomH = bottom.maxOfOrNull { it.height }?.takeIf { it != 0 }
            val snack = subcompose("snack", snackbarHost).map { it.measure(loose) }
            val snackH = snack.maxOfOrNull { it.height } ?: 0
            val insets = contentWindowInsets.asPaddingValues(this)
            val pad = PaddingValues(
                start = insets.calculateStartPadding(dir),
                end = insets.calculateEndPadding(dir),
                top = topH?.toDp() ?: insets.calculateTopPadding(),
                bottom = bottomH?.toDp() ?: insets.calculateBottomPadding(),
            )
            val body = subcompose("body") { content(pad) }.map { it.measure(loose.copy(maxWidth = w, maxHeight = h)) }
            layout(w, h) {
                body.forEach { it.place(0, 0) }
                top.forEach { it.place(0, 0) }
                bottom.forEach { it.place(0, h - (bottomH ?: 0)) }
                val above = bottomH ?: insets.calculateBottomPadding().roundToPx()
                snack.forEach { it.place((w - it.width) / 2, h - above - snackH) }
            }
        }
    }
}

// ---------------- 進み具合 ----------------

/** 進み具合のバー(Fluent 2 の Progress bar: 太さ 2dp。溝は Stroke1、進んだ分はブランドの色) */
@Composable
fun LinearProgressIndicator(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = FluentTheme.colors.brandBackground1,
    trackColor: Color = FluentTheme.colors.stroke1,
) {
    val p = progress().coerceIn(0f, 1f)
    Canvas(
        modifier.width(240.dp).height(2.dp)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(p, 0f..1f) },
    ) {
        val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
        drawRoundRect(trackColor, cornerRadius = r)
        if (p > 0f) drawRoundRect(color, size = Size(size.width * p, size.height), cornerRadius = r)
    }
}

/** 終わりが分からない進み具合(短い帯が左から右へ流れる) */
@Composable
fun LinearProgressIndicator(
    modifier: Modifier = Modifier,
    color: Color = FluentTheme.colors.brandBackground1,
    trackColor: Color = FluentTheme.colors.stroke1,
) {
    val tr = rememberInfiniteTransition(label = "progress")
    val x by tr.animateFloat(-0.35f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart), label = "progress-x")
    Canvas(modifier.width(240.dp).height(2.dp).semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }) {
        val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
        drawRoundRect(trackColor, cornerRadius = r)
        val start = (x * size.width).coerceAtLeast(0f)
        val end = ((x + 0.35f) * size.width).coerceAtMost(size.width)
        if (end > start) drawRoundRect(color, Offset(start, 0f), Size(end - start, size.height), r)
    }
}

/** 回る輪(Fluent 2 の Spinner) */
@Composable
fun CircularProgressIndicator(
    modifier: Modifier = Modifier,
    color: Color = FluentTheme.colors.brandBackground1,
    strokeWidth: Dp = 3.dp,
    trackColor: Color = FluentTheme.colors.stroke2,
) {
    val tr = rememberInfiniteTransition(label = "spinner")
    val rot by tr.animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing)), label = "spinner-rot")
    val sweep by tr.animateFloat(40f, 240f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "spinner-sweep")
    Canvas(modifier.size(32.dp).semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }) {
        val sw = strokeWidth.toPx()
        val d = (size.minDimension - sw).coerceAtLeast(0f)
        val tl = Offset((size.width - d) / 2, (size.height - d) / 2)
        drawArc(trackColor, 0f, 360f, false, tl, Size(d, d), style = Stroke(sw))
        drawArc(color, rot, sweep, false, tl, Size(d, d), style = Stroke(sw, cap = StrokeCap.Round))
    }
}
