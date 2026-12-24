package com.uyatame.ucrt.fluent

import androidx.compose.foundation.layout.systemBars
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.math.max

/** 浮かぶ面(ダイアログ・メニュー・シート)の色。リキッドグラスのときは、テーマの側で少し透かしてある */
@Composable
internal fun overlayColor(): Color = FluentTheme.colors.background2

// ---------------- ダイアログ ----------------

/**
 * ダイアログ(Fluent 2 の Dialog: 角 12dp・細い枠・影)。
 * 下のボタンは右寄せで、取り消しは標準、決定は強調の見た目(TextButton を渡しても、この並びの見た目になる)
 */
@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
    /** 本文が長いとき・画面が低いときに、本文だけを流せるようにする(本文の中に縦に流れるものがあるときは false) */
    scroll: Boolean = false,
) {
    val c = FluentTheme.colors
    val t = FluentTheme.typography
    val shape = RoundedCornerShape(FluentTheme.corners.surface)
    Dialog(onDismissRequest, properties) {
        Column(
            modifier.sizeIn(minWidth = 280.dp, maxWidth = 560.dp)
                .opaqueShadow(16.dp, shape, overlayColor()).edgeBorder(shape)
                .clip(shape).background(overlayColor())
                .padding(24.dp),
        ) {
            if (icon != null) {
                CompositionLocalProvider(LocalContentColor provides c.brandForeground1) {
                    Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp)) { icon() }
                }
            }
            if (title != null) {
                CompositionLocalProvider(LocalContentColor provides c.foreground1) {
                    ProvideTextStyle(t.title2.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), title)
                }
                Spacer(Modifier.size(12.dp))
            }
            if (text != null) {
                Box(Modifier.weight(1f, fill = false).then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)) {
                    CompositionLocalProvider(LocalContentColor provides c.foreground2) { ProvideTextStyle(t.body2, text) }
                }
                Spacer(Modifier.size(24.dp))
            }
            // (入りきらないときは折り返す。3 つのボタンや長い文字でも、決定が画面の外へ出ない)
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            androidx.compose.foundation.layout.FlowRow(
                Modifier.align(Alignment.End),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                if (dismissButton != null) {
                    CompositionLocalProvider(LocalDialogButtonRole provides DialogButtonRole.Dismiss, content = dismissButton)
                }
                CompositionLocalProvider(LocalDialogButtonRole provides DialogButtonRole.Confirm, content = confirmButton)
            }
        }
    }
}

// ---------------- メニュー ----------------

/**
 * ポップアップのメニュー(Fluent 2 の Menu: 角 8dp・影)。
 * 呼んだ場所(親の部品)の下に出し、下に入らなければ上に出す
 */
@Composable
fun DropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    scrollState: ScrollState = rememberScrollState(),
    properties: PopupProperties = PopupProperties(focusable = true),
    content: @Composable ColumnScope.() -> Unit,
) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = expanded
    // Liquid Glass: ピルから開いたメニューは、ピルがそのままふくらんだように見せる(開いている間、ピルは消える)
    val glass = com.uyatame.ucrt.glass.LocalGlass.current
    val pill = com.uyatame.ucrt.glass.LocalPillMenus.current
    if (glass.on && expanded && pill != null) {
        androidx.compose.runtime.DisposableEffect(pill) { pill.intValue++; onDispose { pill.intValue-- } }
    }
    if (!state.currentState && !state.targetState) return
    val density = LocalDensity.current
    if (glass.on) {
        GlassMenu(state, onDismissRequest, modifier, offset, scrollState, properties, pill != null, content)
        return
    }
    val edges = menuEdges()
    val provider = remember(offset, density, edges) { MenuPosition(offset, density, edges) }
    Popup(popupPositionProvider = provider, onDismissRequest = onDismissRequest, properties = properties) {
        val tr = rememberTransition(state, label = "menu")
        val a by tr.animateFloat({ tween(if (state.targetState) 120 else 80) }, label = "menu-alpha") { if (it) 1f else 0f }
        val sc by tr.animateFloat({ tween(120) }, label = "menu-scale") { if (it) 1f else 0.92f }
        val shape = RoundedCornerShape(FluentTheme.corners.popover)
        val c = FluentTheme.colors
        Column(
            modifier
                .graphicsLayer { alpha = a; scaleX = sc; scaleY = sc; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f) }
                .padding(4.dp)
                .opaqueShadow(8.dp, shape, overlayColor()).edgeBorder(shape)
                .clip(shape).background(overlayColor())
                .widthIn(min = 160.dp, max = 320.dp)
                .padding(vertical = 4.dp)
                .verticalScroll(scrollState),
        ) {
            CompositionLocalProvider(LocalContentColor provides c.foreground1, com.uyatame.ucrt.glass.LocalOnGlass provides false) { content() }
        }
    }
}

/** Liquid Glass のメニュー: 角丸 24dp のガラス。押したボタンの角からふくらむ(約 250ms) */
@Composable
private fun GlassMenu(
    state: MutableTransitionState<Boolean>, onDismissRequest: () -> Unit, modifier: Modifier, offset: DpOffset, scrollState: ScrollState,
    properties: PopupProperties, fromPill: Boolean, content: @Composable ColumnScope.() -> Unit,
) {
    val glass = com.uyatame.ucrt.glass.LocalGlass.current
    val density = LocalDensity.current
    var origin by remember { mutableStateOf(androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)) }
    val edges = menuEdges()
    val provider = remember(offset, density, fromPill, edges) { GlassMenuPosition(offset, density, fromPill, edges) { origin = it } }
    com.uyatame.ucrt.glass.RegisterOverlay(menu = true)
    val shot = com.uyatame.ucrt.glass.rememberGlassShot()
    Popup(popupPositionProvider = provider, onDismissRequest = onDismissRequest, properties = properties) {
        val tr = rememberTransition(state, label = "glass-menu")
        val a by tr.animateFloat({ if (glass.still) androidx.compose.animation.core.snap() else tween(if (state.targetState) 160 else 140) }, label = "menu-alpha") { if (it) 1f else 0f }
        val sc by tr.animateFloat({ glass.motion(if (state.targetState) 250 else 160) }, label = "menu-scale") { if (it) 1f else 0.30f }
        CompositionLocalProvider(
            com.uyatame.ucrt.glass.LocalGlassShot provides shot, com.uyatame.ucrt.glass.LocalArtBackdrop provides null,
            com.uyatame.ucrt.glass.LocalBackdrop provides null, com.uyatame.ucrt.glass.LocalPillMenus provides null, com.uyatame.ucrt.glass.LocalInPill provides false,
        ) {
            // (影とふくらみのための余白)
            Box(Modifier.graphicsLayer { alpha = a; scaleX = sc; scaleY = sc; transformOrigin = origin }.padding(GLASS_MENU_PAD)) {
                com.uyatame.ucrt.glass.GlassSurface(modifier.widthIn(min = 180.dp, max = 320.dp), 24.dp) {
                    Column(Modifier.padding(vertical = 8.dp).verticalScroll(scrollState)) { content() }
                }
            }
        }
    }
}

private val GLASS_MENU_PAD = 20.dp

/** メニューを出してよい上下の端(状態バー・ナビゲーションバーに重ねない) */
private class MenuEdges(val view: android.view.View, val bars: WindowInsets) {
    fun top(d: Density): Int = bars.getTop(d)
    /** window: ポップアップが教える窓の高さ(古い Android では、もうバーの分が引かれている) */
    fun bottom(d: Density, window: Int): Int {
        val root = view.rootView
        val h = root.height
        // ダイアログの中: 画面より低い窓なので、画面の下の端までをこの窓の位置から数える(ダイアログの高さで打ち切ると、上にずれて出る)
        if (h in 1 until window) {
            val at = IntArray(2)
            root.getLocationOnScreen(at)
            if (at[1] > 0) return maxOf(h, window - at[1])
        }
        return if (h <= 0) window else minOf(window, h - bars.getBottom(d))
    }
}

@Composable
private fun menuEdges(): MenuEdges {
    val view = androidx.compose.ui.platform.LocalView.current
    val bars = WindowInsets.systemBars
    return remember(view, bars) { MenuEdges(view, bars) }
}

/** ガラスのメニューの場所: 押したボタンに重ねて出す(ピルからなら、ピルの上の端にそろえる)。右寄りのボタンなら右の端にそろえる */
private class GlassMenuPosition(
    val offset: DpOffset, val density: Density, val over: Boolean, val edges: MenuEdges, val onOrigin: (androidx.compose.ui.graphics.TransformOrigin) -> Unit,
) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val pad = with(density) { GLASS_MENU_PAD.roundToPx() }
        val margin = with(density) { 12.dp.roundToPx() }
        val gap = with(density) { 6.dp.roundToPx() }
        val dx = with(density) { offset.x.roundToPx() }
        val dy = with(density) { offset.y.roundToPx() }
        val w = popupContentSize.width - pad * 2
        val h = popupContentSize.height - pad * 2
        val right = anchorBounds.center.x > windowSize.width / 2
        var x = (if (right) anchorBounds.right - w else anchorBounds.left) + dx
        x = x.coerceIn(margin, max(margin, windowSize.width - w - margin))
        var y = (if (over) anchorBounds.top else anchorBounds.bottom + gap) + dy
        var up = false
        val top = max(margin, edges.top(density)); val bottom = edges.bottom(density, windowSize.height) - margin
        if (y + h > bottom) {
            val above = (if (over) anchorBounds.bottom else anchorBounds.top - gap) - h
            up = above >= top
            y = if (up) above else bottom - h
        }
        y = y.coerceAtLeast(top)
        val fx = ((anchorBounds.center.x - x + pad).toFloat() / popupContentSize.width.coerceAtLeast(1)).coerceIn(0f, 1f)
        onOrigin(androidx.compose.ui.graphics.TransformOrigin(fx, if (up) 1f else ((anchorBounds.center.y - y + pad).toFloat() / popupContentSize.height.coerceAtLeast(1)).coerceIn(0f, 1f)))
        return IntOffset(x - pad, y - pad)
    }
}

private class MenuPosition(val offset: DpOffset, val density: Density, val edges: MenuEdges) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val dx = with(density) { offset.x.roundToPx() }
        val dy = with(density) { offset.y.roundToPx() }
        val margin = with(density) { 8.dp.roundToPx() }
        // 横: 左揃え(右から左の言語では右揃え)。はみ出すなら反対側に揃える
        var x = if (layoutDirection == LayoutDirection.Ltr) anchorBounds.left + dx else anchorBounds.right - popupContentSize.width - dx
        if (x + popupContentSize.width > windowSize.width - margin) x = anchorBounds.right - popupContentSize.width
        x = x.coerceIn(margin, max(margin, windowSize.width - popupContentSize.width - margin))
        // 縦: 下。入らなければ上、それも入らなければ画面に収める
        var y = anchorBounds.bottom + dy
        val top = max(margin, edges.top(density)); val bottom = edges.bottom(density, windowSize.height) - margin
        if (y + popupContentSize.height > bottom) {
            val above = anchorBounds.top - popupContentSize.height - dy
            y = if (above >= top) above else bottom - popupContentSize.height
        }
        y = y.coerceAtLeast(top)
        return IntOffset(x, y)
    }
}

@Stable
data class MenuItemColors(val textColor: Color, val leadingIconColor: Color, val trailingIconColor: Color, val disabledTextColor: Color)

object MenuDefaults {
    @Composable
    fun itemColors(
        textColor: Color = com.uyatame.ucrt.glass.onGlassText(FluentTheme.colors.foreground1),
        leadingIconColor: Color = com.uyatame.ucrt.glass.onGlassSub(FluentTheme.colors.foreground2),
        trailingIconColor: Color = com.uyatame.ucrt.glass.onGlassSub(FluentTheme.colors.foreground2),
        disabledTextColor: Color = FluentTheme.colors.foregroundDisable1,
    ) = MenuItemColors(textColor, leadingIconColor, trailingIconColor, disabledTextColor)

    val DropdownMenuItemContentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp)
}

/** メニューの 1 行(高さ 48dp。左にアイコン、文字は Body1) */
@Composable
fun DropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    colors: MenuItemColors = MenuDefaults.itemColors(),
    contentPadding: PaddingValues = MenuDefaults.DropdownMenuItemContentPadding,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp)
            .padding(horizontal = 4.dp)
            .clip(RoundedCornerShape(FluentTheme.corners.control))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val dis = colors.disabledTextColor
        if (leadingIcon != null) {
            CompositionLocalProvider(LocalContentColor provides if (enabled) colors.leadingIconColor else dis) {
                Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { leadingIcon() }
            }
        }
        Box(Modifier.weight(1f)) {
            CompositionLocalProvider(LocalContentColor provides if (enabled) colors.textColor else dis) {
                ProvideTextStyle(FluentTheme.typography.body1, text)
            }
        }
        if (trailingIcon != null) {
            CompositionLocalProvider(LocalContentColor provides if (enabled) colors.trailingIconColor else dis, content = trailingIcon)
        }
    }
}

// ---------------- 下から出るシート ----------------

/** シートの状態(このアプリでは、いつも中身の高さまで開く) */
@Stable
class SheetState(val skipPartiallyExpanded: Boolean)

@Composable
fun rememberModalBottomSheetState(skipPartiallyExpanded: Boolean = false): SheetState = remember { SheetState(skipPartiallyExpanded) }

/**
 * 下から出るシート(Fluent 2 の Bottom sheet: 上の角 12dp・つまみ・後ろを 32% 暗くする)。
 * 下にドラッグするか、外をタップするか、戻る操作で閉じる
 */
@Composable
fun ModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    @Suppress("UNUSED_VARIABLE") val unused = sheetState
    if (com.uyatame.ucrt.glass.LocalGlass.current.on) { GlassSheet(onDismissRequest, modifier, content); return }
    val dismiss by rememberUpdatedState(onDismissRequest)
    val scope = rememberCoroutineScope()
    // シートの下がり具合(px。0 で開いた状態)と、見えている割合(後ろの暗さ)
    val offset = remember { Animatable(0f) }
    var height by remember { mutableStateOf(0f) }
    var shown by remember { mutableStateOf(false) }
    var placed by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    fun close() {
        if (closing) return
        closing = true
        scope.launch {
            offset.animateTo(if (height > 0f) height else 2000f, tween(180))
            dismiss()
        }
    }
    fun settle(velocity: Float) {
        scope.launch {
            if (offset.value > height * 0.35f || velocity > 1500f) close()
            else offset.animateTo(0f, tween(160))
        }
    }
    Dialog(onDismissRequest = { close() }, properties = sheetDialogProperties()) {
        SheetWindowSetup()
        val c = FluentTheme.colors
        val frac = if (height > 0f) (1f - offset.value / height).coerceIn(0f, 1f) else 0f
        Box(Modifier.fillMaxSize()) {
            // 後ろを暗くする(タップで閉じる)
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = frac }.background(Color.Black.copy(alpha = 0.32f))
                    .clickable(remember { MutableInteractionSource() }, null) { close() },
            )
            val shape = RoundedCornerShape(topStart = FluentTheme.corners.surface, topEnd = FluentTheme.corners.surface)
            val drag = rememberDraggableState { d -> scope.launch { offset.snapTo((offset.value + d).coerceAtLeast(0f)) } }
            val nested = remember {
                object : NestedScrollConnection {
                    // 中身を上へ戻す途中でシートが下がっていれば、先にシートを戻す
                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                        if (available.y < 0f && offset.value > 0f) {
                            val use = max(available.y, -offset.value)
                            scope.launch { offset.snapTo(offset.value + use) }
                            return Offset(0f, use)
                        }
                        return Offset.Zero
                    }
                    // 中身がいちばん上まで戻って余った下向きの動きで、シートを下げる
                    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                        if (available.y > 0f && source == NestedScrollSource.UserInput) {
                            scope.launch { offset.snapTo(offset.value + available.y) }
                            return Offset(0f, available.y)
                        }
                        return Offset.Zero
                    }
                    override suspend fun onPreFling(available: Velocity): Velocity {
                        if (offset.value > 0f) { settle(available.y); return available }
                        return Velocity.Zero
                    }
                }
            }
            Column(
                modifier.align(Alignment.BottomCenter)
                    .statusBarsPadding().padding(top = 24.dp)
                    .widthIn(max = 640.dp).fillMaxWidth()
                    .onSizeChanged { s ->
                        height = s.height.toFloat()
                        if (!placed && s.height > 0) {
                            placed = true
                            scope.launch {
                                // (先に下へ置いてから見せる。逆だと、開ききった形が一瞬見える)
                                offset.snapTo(height)
                                shown = true
                                offset.animateTo(0f, tween(220))
                            }
                        }
                    }
                    .graphicsLayer { translationY = if (shown) offset.value else 100000f }
                    .opaqueShadow(8.dp, shape, overlayColor()).flatBorder(shape).clip(shape).background(overlayColor())
                    .nestedScroll(nested)
                    .draggable(drag, Orientation.Vertical, onDragStopped = { v -> settle(v) })
                    .semantics { paneTitle = "sheet"; dismiss { close(); true } }
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .imePadding(),
            ) {
                // つまみ
                Box(
                    Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp, bottom = 8.dp)
                        .size(width = 32.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(c.stroke1),
                )
                CompositionLocalProvider(LocalContentColor provides c.foreground1) { content() }
            }
        }
    }
}

/**
 * Liquid Glass のシート: 左右と下を 8dp 離した、角丸 32dp のガラス。
 * 中身が長いときは上へ引くと全部に広がり、余白と角丸が消えて不透明に寄る。下へ引くか、外をタップするか、戻る操作で閉じる
 */
@Composable
private fun GlassSheet(onDismissRequest: () -> Unit, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val glass = com.uyatame.ucrt.glass.LocalGlass.current
    val dismiss by rememberUpdatedState(onDismissRequest)
    val scope = rememberCoroutineScope()
    // 下がり具合(px)と、全部に広げた割合(0..1)
    val offset = remember { Animatable(0f) }
    val full = remember { Animatable(0f) }
    var height by remember { mutableStateOf(0f) }
    var room by remember { mutableStateOf(1f) }
    var shown by remember { mutableStateOf(false) }
    val started = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    var closing by remember { mutableStateOf(false) }
    val ms = if (glass.still) 0 else 300
    com.uyatame.ucrt.glass.RegisterOverlay(menu = false)
    val shot = com.uyatame.ucrt.glass.rememberGlassShot()
    fun close() {
        if (closing) return
        closing = true
        scope.launch {
            offset.animateTo(if (height > 0f) height * 1.1f else 2000f, tween(ms * 2 / 3))
            dismiss()
        }
    }
    // 中身が画面いっぱい近くまであるときだけ、広げられる
    fun tall() = height >= room * 0.86f
    fun settle(velocity: Float) {
        scope.launch {
            when {
                offset.value > height * 0.35f || (velocity > 1500f && offset.value > 0f) -> close()
                offset.value > 0f -> offset.animateTo(0f, tween(ms * 2 / 3))
                full.value > 0f && full.value < 1f -> full.animateTo(if (velocity < -300f || (velocity < 300f && full.value > 0.5f)) 1f else 0f, tween(ms * 2 / 3))
            }
        }
    }
    // d: 指の動き(下が正)。広げている分 → 下げる分 の順に使い、使った量を返す
    fun pull(d: Float): Float {
        val span = room * 0.12f
        if (d < 0f) {
            if (offset.value > 0f) { val u = max(d, -offset.value); scope.launch { offset.snapTo(offset.value + u) }; return u }
            if (tall() && full.value < 1f) { val u = max(d, -(1f - full.value) * span); scope.launch { full.snapTo((full.value - u / span).coerceIn(0f, 1f)) }; return u }
            return 0f
        }
        if (full.value > 0f) { val u = minOf(d, full.value * span); scope.launch { full.snapTo((full.value - u / span).coerceIn(0f, 1f)) }; return u }
        scope.launch { offset.snapTo(offset.value + d) }
        return d
    }
    Dialog(onDismissRequest = { close() }, properties = sheetDialogProperties()) {
        SheetWindowSetup()
        val c = FluentTheme.colors
        // シートの明暗は切り替えない(テーマに合わせる)。副文字はガラスの上の濃さにする
        val colors = remember(c) { c.copy(foreground2 = com.uyatame.ucrt.glass.glassSubText(c.dark)) }
        Box(Modifier.fillMaxSize().onSizeChanged { room = it.height.toFloat().coerceAtLeast(1f) }) {
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = if (height > 0f && shown) (1f - offset.value / height).coerceIn(0f, 1f) else 0f }
                    .background(Color.Black.copy(alpha = 0.24f))
                    .clickable(remember { MutableInteractionSource() }, null) { close() },
            )
            val drag = rememberDraggableState { d -> pull(d) }
            val nested = remember {
                object : NestedScrollConnection {
                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                        if (available.y < 0f) Offset(0f, pull(available.y)) else Offset.Zero
                    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                        if (available.y > 0f && source == NestedScrollSource.UserInput) Offset(0f, pull(available.y)) else Offset.Zero
                    override suspend fun onPreFling(available: Velocity): Velocity {
                        val moving = offset.value > 0f || (full.value > 0f && full.value < 1f)
                        if (moving) settle(available.y)
                        return if (offset.value > 0f) available else Velocity.Zero
                    }
                }
            }
            val e = full.value
            val m = 8.dp * (1f - e)
            // 3 ボタンのナビバー(幅が広く不透明)の上に浮かせる。ジェスチャーの細い線のときは、画面の端から 8dp まで下げる
            val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val lift = if (nav >= 40.dp) nav * (1f - e) else 0.dp
            CompositionLocalProvider(
                com.uyatame.ucrt.glass.LocalGlassShot provides shot, com.uyatame.ucrt.glass.LocalArtBackdrop provides null,
                com.uyatame.ucrt.glass.LocalBackdrop provides null, com.uyatame.ucrt.glass.LocalPillMenus provides null, com.uyatame.ucrt.glass.LocalInPill provides false,
            ) {
                com.uyatame.ucrt.glass.GlassSurface(
                    modifier.align(Alignment.BottomCenter)
                        .offset { IntOffset(0, if (shown) offset.value.toInt() else 100000) }
                        .statusBarsPadding().padding(top = 24.dp * (1f - e)).padding(horizontal = m).padding(bottom = m + lift)
                        .widthIn(max = 640.dp).fillMaxWidth()
                        .onSizeChanged { s ->
                            height = s.height.toFloat()
                            // (高さが続けて決まっても、出てくる動きは 1 回だけ始める)
                            // (高さ 0 の最初の計測では始めない。始めると、動きが見えないまま終わる)
                            if (s.height > 0 && !started.getAndSet(true)) scope.launch {
                                offset.snapTo(if (glass.still) 0f else height * 1.1f)
                                shown = true
                                offset.animateTo(0f, tween(ms, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                            }
                        }
                        .nestedScroll(nested)
                        .draggable(drag, Orientation.Vertical, onDragStopped = { v -> settle(v) })
                        .semantics { paneTitle = "sheet"; dismiss { close(); true } },
                    32.dp * (1f - e), dark = c.dark, solid = { full.value },
                ) {
                    Column(Modifier.padding(bottom = nav - lift).consumeWindowInsets(WindowInsets.navigationBars).imePadding()) {
                        Box(
                            Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp, bottom = 8.dp)
                                .size(width = 36.dp, height = 5.dp).clip(RoundedCornerShape(3.dp)).background(colors.foreground2.copy(alpha = 0.45f)),
                        )
                        // (中身は、行やカードを今の面のまま使う。青や赤の文字も、面の上と同じ扱い)
                        CompositionLocalProvider(
                            LocalFluentColors provides colors, com.uyatame.ucrt.glass.LocalOnGlass provides false,
                            com.uyatame.ucrt.glass.LocalGlassShot provides null,
                        ) { content() }
                    }
                }
            }
        }
    }
}

// ---------------- お知らせ(画面の下に出る短いお知らせ) ----------------

enum class SnackbarDuration { Short, Long, Indefinite }
enum class SnackbarResult { Dismissed, ActionPerformed }

@Stable
interface SnackbarData {
    val message: String
    val actionLabel: String?
    val withDismissAction: Boolean
    val duration: SnackbarDuration
    fun performAction()
    fun dismiss()
}

/** お知らせを 1 つずつ順に出す */
@Stable
class SnackbarHostState {
    private val mutex = Mutex()
    var currentSnackbarData: SnackbarData? by mutableStateOf(null)
        private set

    suspend fun showSnackbar(
        message: String,
        actionLabel: String? = null,
        withDismissAction: Boolean = false,
        duration: SnackbarDuration = if (actionLabel == null) SnackbarDuration.Short else SnackbarDuration.Indefinite,
    ): SnackbarResult = mutex.withLock {
        try {
            suspendCancellableCoroutine { cont ->
                currentSnackbarData = Data(message, actionLabel, withDismissAction, duration, cont)
            }
        } finally {
            currentSnackbarData = null
        }
    }

    private class Data(
        override val message: String,
        override val actionLabel: String?,
        override val withDismissAction: Boolean,
        override val duration: SnackbarDuration,
        private val cont: CancellableContinuation<SnackbarResult>,
    ) : SnackbarData {
        override fun performAction() { if (cont.isActive) cont.resume(SnackbarResult.ActionPerformed) }
        override fun dismiss() { if (cont.isActive) cont.resume(SnackbarResult.Dismissed) }
    }
}

/** お知らせを出す場所。決まった時間がたつと消える */
@Composable
fun SnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier, snackbar: @Composable (SnackbarData) -> Unit = { Snackbar(it) }) {
    val data = hostState.currentSnackbarData
    LaunchedEffect(data) {
        if (data != null && data.duration != SnackbarDuration.Indefinite) {
            delay(if (data.duration == SnackbarDuration.Short) 4000L else 10000L)
            data.dismiss()
        }
    }
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(data) { if (data != null) { alpha.snapTo(0f); alpha.animateTo(1f, tween(150)) } }
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        if (data != null) Box(Modifier.graphicsLayer { this.alpha = alpha.value; translationY = (1f - alpha.value) * 24f }) { snackbar(data) }
    }
}

/** お知らせ(Fluent の Snackbar の濃い面) */
@Composable
fun Snackbar(data: SnackbarData) {
    val c = FluentTheme.colors
    val t = FluentTheme.typography
    val shape = RoundedCornerShape(FluentTheme.corners.popover)
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 12.dp).widthIn(max = 600.dp).fillMaxWidth()
            .shadow(4.dp, shape).clip(shape).background(c.backgroundDarkStatic)
            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)
            .heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(data.message, Modifier.weight(1f).padding(vertical = 6.dp), color = c.foregroundLightStatic, style = t.body2)
        val label = data.actionLabel
        if (label != null) {
            Box(
                Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(FluentTheme.corners.control))
                    .clickable(role = Role.Button) { data.performAction() }.padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, color = c.foregroundLightStatic, style = t.body2Strong) }
        }
        if (data.withDismissAction) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(FluentTheme.corners.control)).clickable(role = Role.Button) { data.dismiss() },
                contentAlignment = Alignment.Center,
            ) { Icon(FluentIcons.Dismiss, null, Modifier.size(20.dp), tint = c.foregroundLightStatic) }
        }
    }
}

/** ダイアログ・メニューの縁の線 1 本(影を使わないテーマでは少し濃く) */
@androidx.compose.runtime.Composable
private fun Modifier.edgeBorder(shape: androidx.compose.ui.graphics.Shape): Modifier =
    this.border(1.dp, if (FluentFlat.on) FluentTheme.colors.stroke1 else FluentTheme.colors.stroke2, shape)

/** 影を使わないテーマ(Calm)では、浮く面(メニュー・ダイアログ・シート)の縁に線を 1 本引く */
@androidx.compose.runtime.Composable
internal fun Modifier.flatBorder(shape: androidx.compose.ui.graphics.Shape): Modifier =
    if (FluentFlat.on) this.border(1.dp, FluentTheme.colors.stroke1, shape) else this
