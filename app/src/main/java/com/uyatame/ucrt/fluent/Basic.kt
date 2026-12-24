package com.uyatame.ucrt.fluent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.paint
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp

/*
 * 基本の部品(文字・アイコン・面・区切り線)。呼び方は、前の部品(Material 3)と同じにしてある
 */

/** 文字。色を指定しなければ、まわりの文字の色(LocalContentColor)になる */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
) {
    BasicText(
        text, modifier,
        mergeStyle(style, color, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, textDecoration, textAlign, lineHeight),
        onTextLayout, overflow, softWrap, maxLines, minLines,
    )
}

@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = LocalTextStyle.current,
) {
    BasicText(
        text, modifier,
        mergeStyle(style, color, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, textDecoration, textAlign, lineHeight),
        onTextLayout, overflow, softWrap, maxLines, minLines, inlineContent,
    )
}

@Composable
private fun mergeStyle(
    style: TextStyle, color: Color, fontSize: TextUnit, fontStyle: FontStyle?, fontWeight: FontWeight?, fontFamily: FontFamily?,
    letterSpacing: TextUnit, textDecoration: TextDecoration?, textAlign: TextAlign?, lineHeight: TextUnit,
): TextStyle {
    val c = when {
        color.isSpecified -> color
        style.color.isSpecified -> style.color
        else -> LocalContentColor.current
    }
    return style.merge(
        color = c, fontSize = fontSize, fontWeight = fontWeight, textAlign = textAlign ?: androidx.compose.ui.text.style.TextAlign.Unspecified,
        lineHeight = lineHeight, fontFamily = fontFamily, textDecoration = textDecoration, fontStyle = fontStyle, letterSpacing = letterSpacing,
    )
}

/** 中の文字の形をまとめて変える */
@Composable
fun ProvideTextStyle(value: TextStyle, content: @Composable () -> Unit) {
    val merged = LocalTextStyle.current.merge(value)
    CompositionLocalProvider(LocalTextStyle provides merged, content = content)
}

/** アイコン(標準の大きさは 24dp)。色を指定しなければ、まわりの文字の色になる */
@Composable
fun Icon(imageVector: ImageVector, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    Icon(rememberVectorPainter(imageVector), contentDescription, modifier, tint)
}

@Composable
fun Icon(bitmap: ImageBitmap, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    val painter = remember(bitmap) { BitmapPainter(bitmap) }
    Icon(painter, contentDescription, modifier, tint)
}

@Composable
fun Icon(painter: Painter, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    val filter = remember(tint) { if (tint == Color.Unspecified) null else ColorFilter.tint(tint) }
    val sem = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription; role = Role.Image }
    } else Modifier
    // 絵に大きさがあればその大きさ(ImageVector なら 24dp)、無ければ 24dp
    val size = painter.intrinsicSize
    val sized = if (size == Size.Unspecified || size.width.isInfinite() || size.height.isInfinite()) Modifier.size(24.dp) else Modifier
    Box(modifier.then(sized).paint(painter, colorFilter = filter, contentScale = ContentScale.Fit).then(sem))
}

/**
 * 面(背景の色・形・線・影)。中の文字の色は contentColor になる。
 * 面の下にあるものには、触った操作が抜けない
 */
@Composable
fun Surface(
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    color: Color = FluentTheme.colors.background1,
    contentColor: Color = contentColorFor(color),
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 0.dp,
    border: BorderStroke? = null,
    content: @Composable () -> Unit,
) {
    @Suppress("UNUSED_VARIABLE") val unused = tonalElevation
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Box(
            modifier.surface(shape, color, border, shadowElevation)
                .semantics(mergeDescendants = false) { isTraversalGroup = true }
                .pointerInput(Unit) {},
            propagateMinConstraints = true,
        ) { content() }
    }
}

/** 押せる面 */
@Composable
fun Surface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RectangleShape,
    color: Color = FluentTheme.colors.background1,
    contentColor: Color = contentColorFor(color),
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 0.dp,
    border: BorderStroke? = null,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    @Suppress("UNUSED_VARIABLE") val unused = tonalElevation
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Box(
            modifier.surface(shape, color, border, shadowElevation)
                .clickable(interactionSource = interactionSource, indication = FluentIndication, enabled = enabled, role = Role.Button, onClick = onClick),
            propagateMinConstraints = true,
        ) { content() }
    }
}

internal fun Modifier.surface(shape: Shape, color: Color, border: BorderStroke?, shadow: Dp): Modifier =
    // 透ける面には影を付けない(Android の影は不透明な面の下に描く前提なので、透けると影の形が見えてしまう)
    this.then(if (shadow > 0.dp && color.alpha >= 0.999f && !FluentFlat.on) Modifier.shadow(shadow, shape, clip = false) else Modifier)
        .then(if (border != null) Modifier.border(border, shape) else Modifier)
        .background(color, shape)
        .clip(shape)

/** 影(面が透けるときは付けない) */
internal fun Modifier.opaqueShadow(elevation: Dp, shape: Shape, color: Color): Modifier =
    if (elevation > 0.dp && color.alpha >= 0.999f && !FluentFlat.on) this.shadow(elevation, shape) else this

/** 面の色に合う文字の色 */
@Composable
fun contentColorFor(background: Color): Color {
    val c = FluentTheme.colors
    return when (background) {
        c.brandBackground1, c.brandBackground1Pressed, c.brandBackground1Selected, c.dangerBackground2 -> c.foregroundOnColor
        c.brandBackgroundTint -> c.brandForegroundTint
        c.backgroundDarkStatic -> c.foregroundLightStatic
        c.dangerBackground1 -> c.dangerForeground1
        else -> LocalContentColor.current
    }
}

/** 横の区切り線(Fluent の Divider: Stroke2・細い線) */
@Composable
fun HorizontalDivider(modifier: Modifier = Modifier, thickness: Dp = 1.dp, color: Color = FluentTheme.colors.stroke2) {
    Box(modifier.fillMaxWidth().height(thickness).background(color))
}

/** 縦の区切り線 */
@Composable
fun VerticalDivider(modifier: Modifier = Modifier, thickness: Dp = 1.dp, color: Color = FluentTheme.colors.stroke2) {
    Box(modifier.fillMaxHeight().width(thickness).background(color))
}
