package com.uyatame.ucrt.fluent

import com.uyatame.ucrt.glass.lensThumb
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

// ---------------- 文字の入力欄 ----------------

/**
 * 文字の入力欄(Fluent 2 の Field と Input)。見出しは欄の上、説明は欄の下。
 * 欄は角 4dp の細い枠で、下の線だけ少し濃い。入力中は下の線がブランドの色の太い線になる
 */
@Composable
fun OutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape? = null,
    suffix: (@Composable () -> Unit)? = null,
) {
    val src = interactionSource ?: remember { MutableInteractionSource() }
    val style = fieldTextStyle(textStyle, enabled)
    // 呼び出し側の Modifier(weight・幅・focusRequester など)は入力欄そのものに付ける。
    // (以前は内側の飾りに付けていたので、Row の中の weight が効かず、2 つ並べると片方がつぶれ、focusRequester も入力欄に届かなかった)
    BasicTextField(
        value, onValueChange, modifier.defaultMinSize(minWidth = 280.dp), enabled, readOnly, style, keyboardOptions, keyboardActions, singleLine, maxLines, minLines,
        visualTransformation, interactionSource = src, cursorBrush = SolidColor(FluentTheme.colors.brandForeground1),
        decorationBox = { inner ->
            FieldDecoration(Modifier.fillMaxWidth(), value.isEmpty(), enabled, isError, src, shape, label, placeholder, leadingIcon, trailingIcon, supportingText, suffix, inner)
        },
    )
}

@Composable
fun OutlinedTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape? = null,
    suffix: (@Composable () -> Unit)? = null,
) {
    val src = interactionSource ?: remember { MutableInteractionSource() }
    val style = fieldTextStyle(textStyle, enabled)
    // 呼び出し側の Modifier(weight・幅・focusRequester など)は入力欄そのものに付ける。
    // (以前は内側の飾りに付けていたので、Row の中の weight が効かず、2 つ並べると片方がつぶれ、focusRequester も入力欄に届かなかった)
    BasicTextField(
        value, onValueChange, modifier.defaultMinSize(minWidth = 280.dp), enabled, readOnly, style, keyboardOptions, keyboardActions, singleLine, maxLines, minLines,
        visualTransformation, interactionSource = src, cursorBrush = SolidColor(FluentTheme.colors.brandForeground1),
        decorationBox = { inner ->
            FieldDecoration(Modifier.fillMaxWidth(), value.text.isEmpty(), enabled, isError, src, shape, label, placeholder, leadingIcon, trailingIcon, supportingText, suffix, inner)
        },
    )
}

@Composable
private fun fieldTextStyle(textStyle: TextStyle, enabled: Boolean): TextStyle {
    val c = FluentTheme.colors
    val base = FluentTheme.typography.body1.merge(textStyle)
    val color = if (base.color != Color.Unspecified) base.color else c.foreground1
    return base.copy(color = if (enabled) color else c.foregroundDisable1)
}

@Composable
private fun FieldDecoration(
    modifier: Modifier,
    empty: Boolean,
    enabled: Boolean,
    isError: Boolean,
    src: MutableInteractionSource,
    shape: Shape?,
    label: (@Composable () -> Unit)?,
    placeholder: (@Composable () -> Unit)?,
    leadingIcon: (@Composable () -> Unit)?,
    trailingIcon: (@Composable () -> Unit)?,
    supportingText: (@Composable () -> Unit)?,
    suffix: (@Composable () -> Unit)?,
    inner: @Composable () -> Unit,
) {
    val c = FluentTheme.colors
    val t = FluentTheme.typography
    val focused by src.collectIsFocusedAsState()
    val accent = when {
        isError -> c.dangerForeground1
        focused -> c.brandStroke1
        else -> c.strokeAccessible
    }
    val bottom by animateDpAsState(if (focused || isError) 2.dp else 1.dp, label = "field-line")
    val sh = shape ?: RoundedCornerShape(FluentTheme.corners.control)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (label != null) {
            CompositionLocalProvider(
                LocalContentColor provides when { isError -> c.dangerForeground1; focused -> c.brandForeground1; else -> c.foreground2 },
            ) { ProvideTextStyle(t.caption1Strong, label) }
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp)
                .clip(sh)
                .background(if (enabled) c.background1 else c.backgroundDisabled)
                .border(1.dp, if (enabled) c.stroke1 else c.strokeDisabled, sh)
                .drawBehind {
                    val w = bottom.toPx()
                    drawRect(accent, Offset(0f, size.height - w), androidx.compose.ui.geometry.Size(size.width, w))
                }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (leadingIcon != null) {
                CompositionLocalProvider(LocalContentColor provides if (focused) c.brandForeground1 else c.foreground3) {
                    Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) { leadingIcon() }
                }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (empty && placeholder != null) {
                    CompositionLocalProvider(LocalContentColor provides c.foreground3) { ProvideTextStyle(t.body1, placeholder) }
                }
                inner()
            }
            if (suffix != null) {
                CompositionLocalProvider(LocalContentColor provides c.foreground2) { ProvideTextStyle(t.body1, suffix) }
            }
            if (trailingIcon != null) {
                CompositionLocalProvider(LocalContentColor provides c.foreground2) { trailingIcon() }
            }
        }
        if (supportingText != null) {
            CompositionLocalProvider(LocalContentColor provides if (isError) c.dangerForeground1 else c.foreground2) {
                ProvideTextStyle(t.caption1, supportingText)
            }
        }
    }
}

// ---------------- 入・切 ----------------

/** スイッチ(Fluent の ToggleSwitch: 52×32dp の丸い溝と、白いつまみ) */
@Composable
fun Switch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    thumbContent: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val c = FluentTheme.colors
    val src = interactionSource ?: remember { MutableInteractionSource() }
    val track by animateColorAsState(
        when {
            checked && enabled -> c.brandBackground1
            checked -> c.brandBackgroundDisabled
            else -> c.background5
        }, label = "switch-track",
    )
    // つまみの位置は、描く位置を決めるときに読む(動いている間、スイッチ全体を作り直さない)
    val x = animateDpAsState(if (checked) (52 - 3 - 26).dp else 3.dp, label = "switch-knob")
    val toggle = if (onCheckedChange != null) {
        Modifier.toggleable(checked, src, null, enabled, Role.Switch, onCheckedChange)
    } else Modifier
    Box(modifier.defaultMinSize(minHeight = 48.dp).then(toggle), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(52.dp, 32.dp).clip(CircleShape).background(track)
                .then(if (!checked) Modifier.border(1.dp, c.stroke1, CircleShape) else Modifier),
        ) {
            Box(
                Modifier.offset { androidx.compose.ui.unit.IntOffset(x.value.roundToPx(), 3.dp.roundToPx()) }.size(26.dp)
                    .shadow(if (enabled) 2.dp else 0.dp, CircleShape)
                    .background(if (enabled) c.backgroundLightStatic else c.background5, CircleShape),
                contentAlignment = Alignment.Center,
            ) { thumbContent?.invoke() }
        }
    }
}

/** チェックボックス(20dp・角 4dp。入のときはブランドの色で塗って、白いチェック) */
@Composable
fun Checkbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val c = FluentTheme.colors
    val src = interactionSource ?: remember { MutableInteractionSource() }
    val toggle = if (onCheckedChange != null) {
        Modifier.toggleable(checked, src, null, enabled, Role.Checkbox, onCheckedChange)
    } else Modifier
    Box(modifier.defaultMinSize(48.dp, 48.dp).then(toggle), contentAlignment = Alignment.Center) {
        val shape = RoundedCornerShape(4.dp)
        val fill = if (!checked) Color.Transparent else if (enabled) c.brandBackground1 else c.brandBackgroundDisabled
        Box(
            Modifier.size(20.dp).clip(shape).background(fill)
                .then(if (!checked) Modifier.border(1.5.dp, if (enabled) c.strokeAccessible else c.strokeDisabled, shape) else Modifier)
                .indicationOnly(src),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) Icon(FluentIcons.Checkmark, null, Modifier.size(14.dp), tint = c.foregroundOnColor)
        }
    }
}

/** 1 つだけ選ぶボタン(20dp の丸。選ぶとブランドの色の輪と点) */
@Composable
fun RadioButton(
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val c = FluentTheme.colors
    val src = interactionSource ?: remember { MutableInteractionSource() }
    val sel = if (onClick != null) Modifier.selectable(selected, src, null, enabled, Role.RadioButton, onClick) else Modifier
    val ring = when {
        !enabled && selected -> c.brandBackgroundDisabled
        !enabled -> c.strokeDisabled
        selected -> c.brandStroke1
        else -> c.strokeAccessible
    }
    Box(modifier.defaultMinSize(48.dp, 48.dp).then(sel), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(20.dp).clip(CircleShape).border(1.5.dp, ring, CircleShape).indicationOnly(src),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Box(Modifier.size(10.dp).background(ring, CircleShape))
        }
    }
}

// ---------------- 値を選ぶバー ----------------

@Immutable
data class SliderColors(
    val thumbColor: Color,
    val activeTrackColor: Color,
    val inactiveTrackColor: Color,
    val disabledThumbColor: Color,
    val disabledActiveTrackColor: Color,
    val disabledInactiveTrackColor: Color,
)

object SliderDefaults {
    @Composable
    fun colors(
        thumbColor: Color = FluentTheme.colors.brandBackground1,
        activeTrackColor: Color = FluentTheme.colors.brandBackground1,
        inactiveTrackColor: Color = FluentTheme.colors.strokeAccessible,
        disabledThumbColor: Color = FluentTheme.colors.foregroundDisable1,
        disabledActiveTrackColor: Color = FluentTheme.colors.foregroundDisable1,
        disabledInactiveTrackColor: Color = FluentTheme.colors.strokeDisabled,
    ) = SliderColors(thumbColor, activeTrackColor, inactiveTrackColor, disabledThumbColor, disabledActiveTrackColor, disabledInactiveTrackColor)
}

/**
 * 値を選ぶバー(Fluent 2 の Slider: 太さ 4dp の溝と、白い縁取りの丸いつまみ)。
 * 押した場所に動かせ、左右にドラッグして変えられる(縦にスクロールしたときは動かない)
 */
@Composable
fun Slider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    colors: SliderColors = SliderDefaults.colors(),
    interactionSource: MutableInteractionSource? = null,
    thumb: (@Composable () -> Unit)? = null,
) {
    val c = FluentTheme.colors
    val src = interactionSource ?: remember { MutableInteractionSource() }
    val onChange by rememberUpdatedState(onValueChange)
    val onDone by rememberUpdatedState(onValueChangeFinished)
    val scope = rememberCoroutineScope()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
    fun snap(v: Float): Float {
        val x = v.coerceIn(valueRange.start, valueRange.endInclusive)
        if (steps <= 0) return x
        val n = steps + 1
        val k = (((x - valueRange.start) / span) * n).roundToInt()
        return valueRange.start + span * k / n
    }
    val frac = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    // Liquid Glass: 触っている間だけ、つまみが 28dp のレンズになる
    val glass = com.uyatame.ucrt.glass.LocalGlass.current
    var held by remember { mutableStateOf(false) }
    val lens by androidx.compose.animation.core.animateFloatAsState(if (held && glass.on) 1f else 0f, glass.motion(140), label = "slider-lens")
    BoxWithConstraints(
        modifier.fillMaxWidth().height(44.dp)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange, steps)
                if (!enabled) disabled()
                setProgress { t ->
                    val v = snap(t)
                    if (v != value) { onChange(v); onDone?.invoke() }
                    true
                }
            }
            .then(
                if (!enabled) Modifier else Modifier.pointerInput(valueRange, steps, rtl) {
                    val pad = 10.dp.toPx()
                    fun at(x: Float): Float {
                        // (幅は触るたびに読む。画面を回したあとも、つまみと指の位置が合うように)
                        val w = (size.width - pad * 2).coerceAtLeast(1f)
                        var f = ((x - pad) / w).coerceIn(0f, 1f)
                        if (rtl) f = 1f - f
                        return snap(valueRange.start + span * f)
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        held = true
                        try {
                        var dragged = false
                        var drag: DragInteraction.Start? = null
                        val slop = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                            change.consume()
                        }
                        if (slop != null) {
                            dragged = true
                            drag = DragInteraction.Start().also { d -> scope.launch { src.emit(d) } }
                            onChange(at(slop.position.x))
                            horizontalDrag(slop.id) { change ->
                                if (abs(change.positionChange().x) > 0f) onChange(at(change.position.x))
                                change.consume()
                            }
                        } else {
                            // 動かさずに離したら、その場所へ(縦のスクロールで抜けたときは何もしない)
                            val up = currentEvent.changes.firstOrNull { it.id == down.id }
                            if (up != null && !up.pressed && !up.isConsumed) {
                                onChange(at(down.position.x))
                                dragged = true
                            }
                        }
                        drag?.let { d -> scope.launch { src.emit(DragInteraction.Stop(d)) } }
                        if (dragged) onDone?.invoke()
                        } finally { held = false }
                    }
                },
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        val full = (maxWidth - 20.dp).coerceAtLeast(0.dp)
        // (CenterStart・offset は、右から左の言語では自動で左右が逆になる。ここで逆にすると元に戻ってしまう)
        val active = if (enabled) colors.activeTrackColor else colors.disabledActiveTrackColor
        val inactive = if (enabled) colors.inactiveTrackColor else colors.disabledInactiveTrackColor
        val thumbC = if (enabled) colors.thumbColor else colors.disabledThumbColor
        // 溝(太さ 4dp・両端は丸い)
        Box(Modifier.padding(horizontal = 10.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(inactive)) {
            Box(Modifier.align(Alignment.CenterStart).width(full * frac).height(4.dp).background(active))
        }
        if (glass.on && thumb == null) {
            // Liquid Glass のつまみ: 白い丸(20dp)。触るとレンズ
            val at = if (rtl) 1f - frac else frac
            Box(
                Modifier.fillMaxWidth().height(28.dp).drawBehind {
                    val pad = 10.dp.toPx()
                    val y = size.height / 2
                    val x = pad + (size.width - pad * 2) * at
                    val w = 4.dp.toPx()
                    if (lens < 1f) drawCircle(Color.Black.copy(alpha = 0.18f * (1f - lens)), 10.5.dp.toPx(), Offset(x, y + 1.dp.toPx()))
                    lensThumb(Offset(x, y), 10.dp.toPx(), lens, if (enabled) Color.White else c.background5, c.dark) {
                        val l = Offset(pad, y); val r = Offset(size.width - pad, y); val m = Offset(x, y)
                        drawLine(inactive, l, r, w, StrokeCap.Round)
                        drawLine(active, if (rtl) r else l, m, w, StrokeCap.Round)
                    }
                    if (lens < 1f) drawCircle(thumbC.copy(alpha = thumbC.alpha * (1f - lens)), 5.dp.toPx(), Offset(x, y))
                },
            )
            return@BoxWithConstraints
        }
        // つまみ(中心が値の位置)
        Box(
            Modifier.offset(x = full * frac).size(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (thumb != null) {
                // (指定のつまみは、20dp の枠からはみ出してもよい)
                Box(Modifier.size(1.dp).wrapUnbounded(), contentAlignment = Alignment.Center) { thumb() }
            } else {
                Box(
                    Modifier.size(20.dp).shadow(1.dp, CircleShape).background(c.backgroundLightStatic, CircleShape)
                        .border(1.dp, c.stroke1, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(12.dp).background(thumbC, CircleShape))
                }
            }
        }
    }
}

/** 中身を、枠の大きさに縛らずに中央に置く */
private fun Modifier.wrapUnbounded(): Modifier = this.then(
    Modifier.layout { m, cs ->
        val p = m.measure(androidx.compose.ui.unit.Constraints())
        layout(cs.minWidth, cs.minHeight) { p.place((cs.minWidth - p.width) / 2, (cs.minHeight - p.height) / 2) }
    },
)

// ---------------- チップ(Fluent の Pill button) ----------------

@Immutable
data class ChipColors(
    val containerColor: Color,
    val labelColor: Color,
    val leadingIconColor: Color,
    val selectedContainerColor: Color,
    val selectedLabelColor: Color,
    val selectedLeadingIconColor: Color,
    val disabledContainerColor: Color,
    val disabledLabelColor: Color,
)

object FilterChipDefaults {
    val shape: Shape = CircleShape

    @Composable
    fun filterChipColors(
        containerColor: Color = FluentTheme.colors.background5,
        labelColor: Color = FluentTheme.colors.foreground2,
        iconColor: Color = FluentTheme.colors.foreground3,
        selectedContainerColor: Color = FluentTheme.colors.brandBackground1,
        selectedLabelColor: Color = FluentTheme.colors.foregroundOnColor,
        selectedLeadingIconColor: Color = FluentTheme.colors.foregroundOnColor,
    ) = ChipColors(
        containerColor, labelColor, iconColor, selectedContainerColor, selectedLabelColor, selectedLeadingIconColor,
        FluentTheme.colors.backgroundDisabled, FluentTheme.colors.foregroundDisable1,
    )

    /** 枠線(選んでいないときだけ細い線。Fluent のチップは普通は線を持たない) */
    @Composable
    fun filterChipBorder(enabled: Boolean, selected: Boolean): BorderStroke? =
        if (selected) null else BorderStroke(1.dp, if (enabled) FluentTheme.colors.stroke1 else FluentTheme.colors.strokeDisabled)
}

object AssistChipDefaults {
    val shape: Shape = CircleShape

    @Composable
    fun assistChipColors(
        containerColor: Color = FluentTheme.colors.background5,
        labelColor: Color = FluentTheme.colors.foreground2,
        leadingIconContentColor: Color = FluentTheme.colors.foreground3,
    ) = ChipColors(
        containerColor, labelColor, leadingIconContentColor, containerColor, labelColor, leadingIconContentColor,
        FluentTheme.colors.backgroundDisabled, FluentTheme.colors.foregroundDisable1,
    )

    @Composable
    fun assistChipBorder(enabled: Boolean = true): BorderStroke? = null
}

@Composable
private fun Pill(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    leadingIcon: (@Composable () -> Unit)?,
    trailingIcon: (@Composable () -> Unit)?,
    shape: Shape,
    colors: ChipColors,
    border: BorderStroke?,
    role: Role,
) {
    val src = remember { MutableInteractionSource() }
    val bg = when { !enabled -> colors.disabledContainerColor; selected -> colors.selectedContainerColor; else -> colors.containerColor }
    val fg = when { !enabled -> colors.disabledLabelColor; selected -> colors.selectedLabelColor; else -> colors.labelColor }
    val ic = when { !enabled -> colors.disabledLabelColor; selected -> colors.selectedLeadingIconColor; else -> colors.leadingIconColor }
    Box(
        modifier.defaultMinSize(minHeight = 40.dp)
            .selectable(selected, src, null, enabled, role, onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.heightIn(min = 32.dp)
                .then(if (border != null) Modifier.border(border, shape) else Modifier)
                .clip(shape).background(bg).indicationOnly(src)
                .padding(horizontal = if (leadingIcon != null) 12.dp else 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (leadingIcon != null) {
                CompositionLocalProvider(LocalContentColor provides ic) { Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) { leadingIcon() } }
            }
            CompositionLocalProvider(LocalContentColor provides fg) { ProvideTextStyle(FluentTheme.typography.body2, label) }
            if (trailingIcon != null) {
                CompositionLocalProvider(LocalContentColor provides ic) { Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) { trailingIcon() } }
            }
        }
    }
}

/** 選べるチップ(選ぶとブランドの色で塗る) */
@Composable
fun FilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    shape: Shape = FilterChipDefaults.shape,
    colors: ChipColors = FilterChipDefaults.filterChipColors(),
    border: BorderStroke? = null,
) = Pill(selected, onClick, label, modifier, enabled, leadingIcon, trailingIcon, shape, colors, border, Role.Checkbox)

/** 操作のチップ(灰色の丸い面) */
@Composable
fun AssistChip(
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    shape: Shape = AssistChipDefaults.shape,
    colors: ChipColors = AssistChipDefaults.assistChipColors(),
    border: BorderStroke? = AssistChipDefaults.assistChipBorder(enabled),
) = Pill(false, onClick, label, modifier, enabled, leadingIcon, trailingIcon, shape, colors, border, Role.Button)

// ---------------- いくつかから 1 つ選ぶ切り替え(Fluent の Pill switch) ----------------

object SegmentedButtonDefaults {
    /** (Fluent の切り替えは全部が丸い面なので、位置によらず同じ形) */
    @Suppress("UNUSED_PARAMETER")
    fun itemShape(index: Int, count: Int): Shape = CircleShape
}

/** 切り替えの並び(灰色の丸い溝の中に、選んだものだけブランドの色の面) */
@Composable
fun SingleChoiceSegmentedButtonRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.clip(CircleShape).background(FluentTheme.colors.background5).padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
fun RowScope.SegmentedButton(
    selected: Boolean,
    onClick: () -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: (@Composable () -> Unit)? = null,
    label: @Composable () -> Unit,
) {
    val c = FluentTheme.colors
    val src = remember { MutableInteractionSource() }
    val bg by animateColorAsState(if (selected) c.brandBackground1 else Color.Transparent, label = "seg")
    val fg = when { !enabled -> c.foregroundDisable1; selected -> c.foregroundOnColor; else -> c.foreground2 }
    Row(
        modifier.weight(1f).heightIn(min = 36.dp).clip(shape).background(bg)
            .selectable(selected, src, FluentIndication, enabled, Role.RadioButton, onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides fg) {
            if (icon != null) { icon(); Spacer(Modifier.width(4.dp)) }
            ProvideTextStyle(FluentTheme.typography.body2Strong, label)
        }
    }
}
