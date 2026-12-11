package com.uyatame.ucrt.fluent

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
) {
    val c = FluentTheme.colors
    val t = FluentTheme.typography
    val shape = RoundedCornerShape(FluentTheme.corners.surface)
    Dialog(onDismissRequest, properties) {
        Column(
            modifier.sizeIn(minWidth = 280.dp, maxWidth = 560.dp)
                .opaqueShadow(16.dp, shape, overlayColor())
                .border(1.dp, c.stroke2, shape)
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
                Box(Modifier.weight(1f, fill = false)) {
                    CompositionLocalProvider(LocalContentColor provides c.foreground2) { ProvideTextStyle(t.body2, text) }
                }
                Spacer(Modifier.size(24.dp))
            }
            Row(
                Modifier.align(Alignment.End),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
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
    if (!state.currentState && !state.targetState) return
    val density = LocalDensity.current
    val provider = remember(offset, density) { MenuPosition(offset, density) }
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
                .opaqueShadow(8.dp, shape, overlayColor())
                .border(1.dp, c.stroke2, shape)
                .clip(shape).background(overlayColor())
                .widthIn(min = 160.dp, max = 320.dp)
                .padding(vertical = 4.dp)
                .verticalScroll(scrollState),
        ) {
            CompositionLocalProvider(LocalContentColor provides c.foreground1) { content() }
        }
    }
}

private class MenuPosition(val offset: DpOffset, val density: Density) : PopupPositionProvider {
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
        if (y + popupContentSize.height > windowSize.height - margin) {
            val above = anchorBounds.top - popupContentSize.height - dy
            y = if (above >= margin) above else (windowSize.height - popupContentSize.height - margin)
        }
        y = y.coerceAtLeast(margin)
        return IntOffset(x, y)
    }
}

@Stable
data class MenuItemColors(val textColor: Color, val leadingIconColor: Color, val trailingIconColor: Color, val disabledTextColor: Color)

object MenuDefaults {
    @Composable
    fun itemColors(
        textColor: Color = FluentTheme.colors.foreground1,
        leadingIconColor: Color = FluentTheme.colors.foreground2,
        trailingIconColor: Color = FluentTheme.colors.foreground2,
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
    val dismiss by rememberUpdatedState(onDismissRequest)
    val scope = rememberCoroutineScope()
    // シートの下がり具合(px。0 で開いた状態)と、見えている割合(後ろの暗さ)
    val offset = remember { Animatable(0f) }
    var height by remember { mutableStateOf(0f) }
    var shown by remember { mutableStateOf(false) }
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
                        if (!shown && s.height > 0) {
                            shown = true
                            scope.launch {
                                offset.snapTo(height)
                                offset.animateTo(0f, tween(220))
                            }
                        }
                    }
                    .graphicsLayer { translationY = if (shown) offset.value else 100000f }
                    .opaqueShadow(8.dp, shape, overlayColor()).clip(shape).background(overlayColor())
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
