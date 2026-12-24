package com.uyatame.ucrt.fluent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/*
 * ボタン(Fluent 2 の Button)。
 * Button = 強調(ブランドの色で塗る) / FilledTonalButton = 標準(灰色の面) / OutlinedButton = 枠線 / TextButton = 文字だけ。
 * ダイアログの下のボタンは、決定を強調・取り消しを標準の見た目にする(Fluent のダイアログの並び)
 */

@Immutable
data class ButtonColors(
    val containerColor: Color,
    val contentColor: Color,
    val disabledContainerColor: Color,
    val disabledContentColor: Color,
    /** 押している間の面の色(Unspecified なら、薄く重ねる) */
    val pressedContainerColor: Color = Color.Unspecified,
)

/** ダイアログの中のボタンの役割(決定・取り消し)。TextButton の見た目を変える */
internal enum class DialogButtonRole { None, Confirm, Dismiss }
internal val LocalDialogButtonRole = staticCompositionLocalOf { DialogButtonRole.None }

object ButtonDefaults {
    /** Fluent の中くらいのボタンの余白(左右 12dp・上下 8dp) */
    val ContentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    val TextButtonContentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    val MinHeight = 36.dp

    @Composable
    fun buttonColors(
        containerColor: Color = FluentTheme.colors.brandBackground1,
        contentColor: Color = FluentTheme.colors.foregroundOnColor,
        disabledContainerColor: Color = FluentTheme.colors.background5,
        disabledContentColor: Color = FluentTheme.colors.foregroundDisable1,
    ) = ButtonColors(
        containerColor, contentColor, disabledContainerColor, disabledContentColor,
        if (containerColor == FluentTheme.colors.brandBackground1) FluentTheme.colors.brandBackground1Pressed else Color.Unspecified,
    )

    @Composable
    fun filledTonalButtonColors(
        containerColor: Color = FluentTheme.colors.background5,
        contentColor: Color = FluentTheme.colors.foreground1,
        disabledContainerColor: Color = FluentTheme.colors.background5,
        disabledContentColor: Color = FluentTheme.colors.foregroundDisable1,
    ) = ButtonColors(
        containerColor, contentColor, disabledContainerColor, disabledContentColor,
        if (containerColor == FluentTheme.colors.background5) FluentTheme.colors.background5Pressed else Color.Unspecified,
    )

    @Composable
    fun outlinedButtonColors(
        containerColor: Color = Color.Transparent,
        contentColor: Color = FluentTheme.colors.brandForeground1,
        disabledContainerColor: Color = Color.Transparent,
        disabledContentColor: Color = FluentTheme.colors.foregroundDisable1,
    ) = ButtonColors(containerColor, contentColor, disabledContainerColor, disabledContentColor)

    @Composable
    fun textButtonColors(
        containerColor: Color = Color.Transparent,
        contentColor: Color = FluentTheme.colors.brandForeground1,
        disabledContainerColor: Color = Color.Transparent,
        disabledContentColor: Color = FluentTheme.colors.foregroundDisable1,
    ) = ButtonColors(containerColor, contentColor, disabledContainerColor, disabledContentColor)

    @Composable
    fun outlinedButtonBorder(enabled: Boolean = true): BorderStroke =
        BorderStroke(1.5.dp, if (enabled) FluentTheme.colors.brandStroke1 else FluentTheme.colors.strokeDisabled)
}

/** ボタンの形(Fluent の中くらいのボタンは角 4dp) */
@Composable
internal fun defaultButtonShape(): Shape = RoundedCornerShape(FluentTheme.corners.control)

/** ボタンの共通の作り(見た目は高さ 36dp、触れる範囲は高さ 48dp) */
@Composable
private fun FluentButton(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    shape: Shape,
    colors: ButtonColors,
    border: BorderStroke?,
    contentPadding: PaddingValues,
    interactionSource: MutableInteractionSource?,
    content: @Composable RowScope.() -> Unit,
) {
    val src = interactionSource ?: remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val bg = when {
        !enabled -> colors.disabledContainerColor
        pressed && colors.pressedContainerColor != Color.Unspecified -> colors.pressedContainerColor
        else -> colors.containerColor
    }
    val fg = if (enabled) colors.contentColor else colors.disabledContentColor
    // 押したときの面の色が決まっていれば、それで表す(重ねる表示はしない)
    val indication = if (colors.pressedContainerColor != Color.Unspecified) null else FluentIndication
    Box(
        modifier.defaultMinSize(minHeight = 48.dp)
            .clickable(src, null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
        // (幅の指定(fillMaxWidth・weight)は見た目の面にも伝える。高さは面だけ低いまま、押せる範囲を 48dp にする)
        propagateMinConstraints = true,
    ) {
        CompositionLocalProvider(LocalContentColor provides fg) {
            ProvideTextStyle(FluentTheme.typography.body2Strong) {
                Row(
                    Modifier.wrapContentHeight().defaultMinSize(minWidth = 48.dp, minHeight = ButtonDefaults.MinHeight)
                        .then(if (border != null) Modifier.border(border, shape) else Modifier)
                        .clip(shape).background(bg)
                        .then(if (indication != null) Modifier.indicationOnly(src) else Modifier)
                        .padding(contentPadding),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                    content = content,
                )
            }
        }
    }
}

/** 押したときの表示だけを付ける(押せる範囲は外側。見た目の面の中だけを濃くする) */
internal fun Modifier.indicationOnly(src: MutableInteractionSource): Modifier = this.indication(src, FluentIndication)

/** 強調のボタン(ブランドの色の面) */
@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = defaultButtonShape(),
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) = FluentButton(onClick, modifier, enabled, shape, colors, border, contentPadding, interactionSource, content)

/** 標準のボタン(灰色の面) */
@Composable
fun FilledTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = defaultButtonShape(),
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) = FluentButton(onClick, modifier, enabled, shape, colors, border, contentPadding, interactionSource, content)

/** 枠線のボタン */
@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = defaultButtonShape(),
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    border: BorderStroke? = ButtonDefaults.outlinedButtonBorder(enabled),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) = FluentButton(onClick, modifier, enabled, shape, colors, border, contentPadding, interactionSource, content)

/** 文字だけのボタン。ダイアログの決定は強調、取り消しは標準の見た目になる */
@Composable
fun TextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = defaultButtonShape(),
    colors: ButtonColors? = null,
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val c = colors ?: when (LocalDialogButtonRole.current) {
        DialogButtonRole.Confirm -> ButtonDefaults.buttonColors()
        DialogButtonRole.Dismiss -> ButtonDefaults.filledTonalButtonColors()
        // ガラスの上では、差し色の細い文字を直接置かない(主文字の色にする)
        DialogButtonRole.None ->
            if (com.uyatame.ucrt.glass.LocalOnGlass.current) ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current)
            else ButtonDefaults.textButtonColors()
    }
    // ダイアログの中のボタンの並びでは、ほかのボタンに役割を引き継がない
    CompositionLocalProvider(LocalDialogButtonRole provides DialogButtonRole.None) {
        FluentButton(onClick, modifier, enabled, shape, c, border, contentPadding, interactionSource, content)
    }
}

// ---------------- アイコンだけのボタン ----------------

@Immutable
data class IconButtonColors(
    val containerColor: Color,
    val contentColor: Color,
    val disabledContainerColor: Color,
    val disabledContentColor: Color,
)

object IconButtonDefaults {
    @Composable
    fun iconButtonColors(
        containerColor: Color = Color.Transparent,
        contentColor: Color = LocalContentColor.current,
    ) = IconButtonColors(containerColor, contentColor, Color.Transparent, contentColor.disabled())

    @Composable
    fun filledIconButtonColors(
        containerColor: Color = FluentTheme.colors.brandBackground1,
        contentColor: Color = FluentTheme.colors.foregroundOnColor,
    ) = IconButtonColors(containerColor, contentColor, FluentTheme.colors.background5, FluentTheme.colors.foregroundDisable1)

    @Composable
    fun filledTonalIconButtonColors(
        containerColor: Color = FluentTheme.colors.background5,
        contentColor: Color = FluentTheme.colors.foreground1,
    ) = IconButtonColors(containerColor, contentColor, FluentTheme.colors.background5, FluentTheme.colors.foregroundDisable1)

    @Composable
    fun outlinedIconButtonColors(
        containerColor: Color = Color.Transparent,
        contentColor: Color = LocalContentColor.current,
    ) = IconButtonColors(containerColor, contentColor, Color.Transparent, contentColor.disabled())
}

/** アイコンだけのボタンの共通の作り(見た目は 40dp、触れる範囲は 48dp) */
@Composable
private fun FluentIconButton(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    shape: Shape,
    colors: IconButtonColors,
    border: BorderStroke?,
    interactionSource: MutableInteractionSource?,
    content: @Composable () -> Unit,
) {
    val src = interactionSource ?: remember { MutableInteractionSource() }
    // ガラスの丸ボタン・ピルの中では 44dp で並べる
    val side = if (com.uyatame.ucrt.glass.LocalInPill.current) 44.dp else 48.dp
    Box(
        modifier.defaultMinSize(side, side).clickable(src, null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.matchParentSize().padding(4.dp)
                .then(if (border != null) Modifier.border(border, shape) else Modifier)
                .clip(shape).background(if (enabled) colors.containerColor else colors.disabledContainerColor)
                .indicationOnly(src),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalContentColor provides if (enabled) colors.contentColor else colors.disabledContentColor, content = content)
        }
    }
}

/** 面のないアイコンのボタン(Fluent の Subtle。押すと角の丸い面が出る) */
@Composable
fun IconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) = FluentIconButton(onClick, modifier, enabled, RoundedCornerShape(FluentTheme.corners.control), colors, null, interactionSource, content)

/** ブランドの色で塗った丸いアイコンのボタン */
@Composable
fun FilledIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = CircleShape,
    colors: IconButtonColors = IconButtonDefaults.filledIconButtonColors(),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) = FluentIconButton(onClick, modifier, enabled, shape, colors, null, interactionSource, content)

/** 灰色の面の丸いアイコンのボタン */
@Composable
fun FilledTonalIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = CircleShape,
    colors: IconButtonColors = IconButtonDefaults.filledTonalIconButtonColors(),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) = FluentIconButton(onClick, modifier, enabled, shape, colors, null, interactionSource, content)

/** 枠線の丸いアイコンのボタン */
@Composable
fun OutlinedIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = CircleShape,
    colors: IconButtonColors = IconButtonDefaults.outlinedIconButtonColors(),
    border: BorderStroke? = BorderStroke(1.dp, if (enabled) FluentTheme.colors.stroke1 else FluentTheme.colors.strokeDisabled),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) = FluentIconButton(onClick, modifier, enabled, shape, colors, border, interactionSource, content)

/** 押すたびに入・切が変わるアイコンのボタン(入のときはブランドの色) */
@Composable
fun IconToggleButton(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val fg = if (checked) FluentTheme.colors.brandForeground1 else LocalContentColor.current
    Box(
        modifier.defaultMinSize(48.dp, 48.dp)
            .toggleable(checked, src, null, enabled, Role.Checkbox, onCheckedChange),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(FluentTheme.corners.control)).indicationOnly(src),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalContentColor provides if (enabled) fg else fg.disabled(), content = content)
        }
    }
}

/** 小さな浮かぶボタン(Fluent の FAB の小さいもの: 40dp の丸・影 8dp。押すと影が低くなる) */
@Composable
fun SmallFloatingActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = FluentTheme.colors.brandBackground1,
    contentColor: Color = contentColorFor(containerColor),
    content: @Composable () -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    Box(
        modifier.size(40.dp).then(if (FluentFlat.on) Modifier else Modifier.shadow(if (pressed) 2.dp else 8.dp, CircleShape)).clip(CircleShape).background(containerColor)
            .clickable(src, FluentIndication, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) { content() }
        }
    }
}
