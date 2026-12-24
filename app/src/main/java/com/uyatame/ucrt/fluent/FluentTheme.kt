package com.uyatame.ucrt.fluent

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Fluent 2 のデザイントークン(Microsoft の Fluent UI Android(MIT)の値)。
 * 色は「役割」で使う: 背景は Background1〜6、文字は Foreground1〜3、線は Stroke1・2、
 * ブランド(テーマの色)は BrandBackground・BrandForeground など
 */

/** 灰色の段(Fluent の NeutralColorTokens) */
private object Grey {
    val Black = Color(0xFF000000)
    val G8 = Color(0xFF141414)
    val G12 = Color(0xFF1F1F1F)
    val G14 = Color(0xFF242424)
    val G16 = Color(0xFF292929)
    val G18 = Color(0xFF2E2E2E)
    val G20 = Color(0xFF333333)
    val G24 = Color(0xFF3D3D3D)
    val G26 = Color(0xFF424242)
    val G30 = Color(0xFF4D4D4D)
    val G32 = Color(0xFF525252)
    val G34 = Color(0xFF575757)
    val G36 = Color(0xFF5C5C5C)
    val G38 = Color(0xFF616161)
    val G46 = Color(0xFF757575)
    val G50 = Color(0xFF808080)
    val G62 = Color(0xFF9E9E9E)
    val G68 = Color(0xFFADADAD)
    val G72 = Color(0xFFB8B8B8)
    val G74 = Color(0xFFBDBDBD)
    val G82 = Color(0xFFD1D1D1)
    val G84 = Color(0xFFD6D6D6)
    val G86 = Color(0xFFDBDBDB)
    val G88 = Color(0xFFE0E0E0)
    val G92 = Color(0xFFEBEBEB)
    val G94 = Color(0xFFF0F0F0)
    val G96 = Color(0xFFF5F5F5)
    val G98 = Color(0xFFFAFAFA)
    val White = Color(0xFFFFFFFF)
}

/** Fluent の標準のブランドの色(Communication Blue)の 16 段。[0] が Color10(いちばん暗い)、[15] が Color160 */
internal val DefaultBrandRamp = listOf(
    0xFF061724, 0xFF082338, 0xFF0A2E4A, 0xFF0C3B5E, 0xFF0E4775, 0xFF0F548C, 0xFF115EA3, 0xFF0F6CBD,
    0xFF2886DE, 0xFF479EF5, 0xFF62ABF5, 0xFF77B7F7, 0xFF96C6FA, 0xFFB4D6FA, 0xFFCFE4FA, 0xFFEBF3FC,
).map { Color(it) }

/** 画面全体の色(Fluent 2 の役割ごとの色) */
@Immutable
data class FluentColors(
    val dark: Boolean,
    val background1: Color,
    val background1Pressed: Color,
    val background1Selected: Color,
    val background2: Color,
    val background3: Color,
    val background4: Color,
    val background5: Color,
    val background5Pressed: Color,
    val background6: Color,
    val canvasBackground: Color,
    val backgroundInverted: Color,
    val backgroundDarkStatic: Color,
    val backgroundLightStatic: Color,
    val backgroundDisabled: Color,
    val foreground1: Color,
    val foreground2: Color,
    val foreground3: Color,
    val foregroundDisable1: Color,
    val foregroundOnColor: Color,
    val foregroundLightStatic: Color,
    val stroke1: Color,
    val stroke2: Color,
    val strokeAccessible: Color,
    val strokeDisabled: Color,
    val strokeFocus2: Color,
    val brandBackground1: Color,
    val brandBackground1Pressed: Color,
    val brandBackground1Selected: Color,
    val brandBackgroundTint: Color,
    val brandBackgroundDisabled: Color,
    val brandForeground1: Color,
    val brandForeground1Pressed: Color,
    val brandForegroundTint: Color,
    val brandForegroundDisabled2: Color,
    val brandStroke1: Color,
    val dangerBackground1: Color,
    val dangerBackground2: Color,
    val dangerForeground1: Color,
    val successForeground1: Color,
    val warningForeground1: Color,
    /** 2 つめの差し色(線・印など。Fluent の Shared colors の Foreground) */
    val paletteForeground: Color,
    /** 2 つめの差し色の薄い面 */
    val paletteBackground: Color,
    /** 2 つめの差し色の薄い面の上の文字 */
    val paletteForegroundTint: Color,
    /** 金(ハイレゾの「HR」とビットパーフェクトだけに使う。Calm の決まり) */
    val gold: Color = if (dark) Color(0xFFD8B460) else Color(0xFF7E5F16),
) {
    companion object {
        /**
         * ブランドの 16 段(暗い順)から、明るい画面・暗い画面の色を作る(Fluent UI Android の AliasTokens と同じ割り当て)。
         * palette は 2 つめの差し色の 16 段
         */
        fun of(brand: List<Color>, palette: List<Color>, dark: Boolean): FluentColors {
            fun b(step: Int) = brand[step / 10 - 1]
            fun p(step: Int) = palette[step / 10 - 1]
            return if (!dark) FluentColors(
                dark = false,
                background1 = Grey.White, background1Pressed = Grey.G88, background1Selected = Grey.G92,
                background2 = Grey.White, background3 = Grey.White, background4 = Grey.G98,
                background5 = Grey.G94, background5Pressed = Grey.G82, background6 = Grey.G82,
                canvasBackground = Grey.G96, backgroundInverted = Grey.G46, backgroundDarkStatic = Grey.G14,
                backgroundLightStatic = Grey.White, backgroundDisabled = Grey.G88,
                foreground1 = Grey.G14, foreground2 = Grey.G38, foreground3 = Grey.G50, foregroundDisable1 = Grey.G74,
                foregroundOnColor = Grey.White, foregroundLightStatic = Grey.White,
                stroke1 = Grey.G82, stroke2 = Grey.G88, strokeAccessible = Grey.G38, strokeDisabled = Grey.G88, strokeFocus2 = Grey.Black,
                brandBackground1 = b(80), brandBackground1Pressed = b(50), brandBackground1Selected = b(60),
                brandBackgroundTint = b(150), brandBackgroundDisabled = b(140),
                brandForeground1 = b(80), brandForeground1Pressed = b(50), brandForegroundTint = b(60), brandForegroundDisabled2 = b(140),
                brandStroke1 = b(80),
                dangerBackground1 = Color(0xFFFDF6F6), dangerBackground2 = Color(0xFFD13438), dangerForeground1 = Color(0xFFBC2F32),
                successForeground1 = Color(0xFF0E700E), warningForeground1 = Color(0xFF817400),
                paletteForeground = p(80), paletteBackground = p(150), paletteForegroundTint = p(60),
            ) else FluentColors(
                dark = true,
                background1 = Grey.Black, background1Pressed = Grey.G18, background1Selected = Grey.G14,
                background2 = Grey.G12, background3 = Grey.G16, background4 = Grey.G20,
                background5 = Grey.G24, background5Pressed = Grey.G38, background6 = Grey.G36,
                canvasBackground = Grey.G8, backgroundInverted = Grey.G72, backgroundDarkStatic = Grey.G24,
                backgroundLightStatic = Grey.White, backgroundDisabled = Grey.G32,
                foreground1 = Grey.White, foreground2 = Grey.G84, foreground3 = Grey.G68, foregroundDisable1 = Grey.G36,
                foregroundOnColor = Grey.Black, foregroundLightStatic = Grey.White,
                stroke1 = Grey.G30, stroke2 = Grey.G24, strokeAccessible = Grey.G62, strokeDisabled = Grey.G26, strokeFocus2 = Grey.White,
                brandBackground1 = b(100), brandBackground1Pressed = b(130), brandBackground1Selected = b(120),
                brandBackgroundTint = b(30), brandBackgroundDisabled = b(40),
                brandForeground1 = b(100), brandForeground1Pressed = b(130), brandForegroundTint = b(130), brandForegroundDisabled2 = b(40),
                brandStroke1 = b(100),
                dangerBackground1 = Color(0xFF3F1011), dangerBackground2 = Color(0xFFBC2F32), dangerForeground1 = Color(0xFFE37D80),
                successForeground1 = Color(0xFF54B054), warningForeground1 = Color(0xFFFEEE66),
                paletteForeground = p(100), paletteBackground = p(30), paletteForegroundTint = p(130),
            )
        }
    }
}

/** 文字の大きさの段(Fluent 2 の Type ramp。Android の値) */
@Immutable
data class FluentTypography(
    val display: TextStyle = TextStyle(fontSize = 60.sp, lineHeight = 72.sp, fontWeight = FontWeight.Normal, letterSpacing = (-0.5).sp),
    val largeTitle: TextStyle = TextStyle(fontSize = 34.sp, lineHeight = 44.sp, fontWeight = FontWeight.Normal, letterSpacing = (-0.25).sp),
    val title1: TextStyle = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    val title2: TextStyle = TextStyle(fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
    val title3: TextStyle = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
    val body1Strong: TextStyle = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    val body1: TextStyle = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
    val body2Strong: TextStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
    val body2: TextStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
    val caption1Strong: TextStyle = TextStyle(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
    val caption1: TextStyle = TextStyle(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
    val caption2: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
) {
    /** 見出しの太さだけ変えたもの(テーマの見出しの太さ) */
    fun withHeadlineWeight(w: Int): FluentTypography {
        if (w == 400) return this
        val fw = FontWeight(w)
        val fw2 = FontWeight((w - 100).coerceAtLeast(500))
        return copy(
            largeTitle = largeTitle.copy(fontWeight = fw), title1 = title1.copy(fontWeight = fw),
            title2 = title2.copy(fontWeight = fw2), title3 = title3.copy(fontWeight = fw2),
        )
    }
}

/**
 * Calm の文字の段(見出し 26・題 22・曲名 20・本文 15・補足 13・小 12)。数字は等幅(時間や周波数が揺れないように)。
 * 太さは太字(600〜700)と普通(400)、中くらい(500)だけ
 */
fun calmTypography(): FluentTypography {
    val tnum = "tnum"
    fun t(size: Int, line: Int, w: FontWeight) =
        TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = w, letterSpacing = 0.sp, fontFeatureSettings = tnum)
    return FluentTypography(
        display = t(40, 48, FontWeight.Bold),
        largeTitle = t(26, 34, FontWeight.Bold),
        title1 = t(22, 28, FontWeight.SemiBold),
        title2 = t(20, 28, FontWeight.SemiBold),
        title3 = t(17, 24, FontWeight.SemiBold),
        body1Strong = t(15, 22, FontWeight.SemiBold),
        body1 = t(15, 22, FontWeight.Normal),
        body2Strong = t(14, 20, FontWeight.Medium),
        body2 = t(14, 20, FontWeight.Normal),
        caption1Strong = t(13, 18, FontWeight.Medium),
        caption1 = t(13, 18, FontWeight.Normal),
        caption2 = t(12, 16, FontWeight.Normal),
    )
}

/**
 * 角の丸み(Fluent の CornerRadius: 部品 4dp・メニュー 8dp・カードやダイアログ 12dp・シート 16dp)。
 * テーマで角の丸みを決めていれば、その値を元に同じ割合で変える
 */
@Immutable
data class FluentCorners(val control: Dp = 4.dp, val popover: Dp = 8.dp, val surface: Dp = 12.dp, val sheet: Dp = 16.dp) {
    companion object {
        /** Calm: 部品 8・メニュー 12・カード 12・シート 20 */
        val CALM = FluentCorners(control = 8.dp, popover = 12.dp, surface = 12.dp, sheet = 20.dp)

        fun scaled(c: Int): FluentCorners = if (c < 0) FluentCorners() else FluentCorners(
            control = (c * 0.35f).dp, popover = (c * 0.6f).dp, surface = c.dp, sheet = (c * 1.3f).dp,
        )
    }
}

internal val LocalFluentColors = staticCompositionLocalOf { FluentColors.of(DefaultBrandRamp, DefaultBrandRamp, false) }
internal val LocalFluentTypography = staticCompositionLocalOf { FluentTypography() }
internal val LocalFluentCorners = staticCompositionLocalOf { FluentCorners() }

/** 文字とアイコンの色(この中の Text・Icon が使う) */
val LocalContentColor = compositionLocalOf { Color.Black }

/** 文字の形(この中の Text が使う) */
val LocalTextStyle = compositionLocalOf { TextStyle.Default }

/** 今のテーマの色・文字・角の丸み */
object FluentTheme {
    val colors: FluentColors
        @Composable @ReadOnlyComposable get() = LocalFluentColors.current
    val typography: FluentTypography
        @Composable @ReadOnlyComposable get() = LocalFluentTypography.current
    val corners: FluentCorners
        @Composable @ReadOnlyComposable get() = LocalFluentCorners.current
}

@Composable
fun FluentTheme(
    colors: FluentColors,
    typography: FluentTypography = FluentTypography(),
    corners: FluentCorners = FluentCorners(),
    content: @Composable () -> Unit,
) {
    val selection = TextSelectionColors(handleColor = colors.brandForeground1, backgroundColor = colors.brandForeground1.copy(alpha = 0.3f))
    CompositionLocalProvider(
        LocalFluentColors provides colors,
        LocalFluentTypography provides typography,
        LocalFluentCorners provides corners,
        LocalContentColor provides colors.foreground1,
        LocalTextStyle provides typography.body1,
        LocalIndication provides FluentIndication,
        LocalTextSelectionColors provides selection,
        content = content,
    )
}

/**
 * 押したときの表示(Fluent の Pressed の状態: 面を一段濃くする)。
 * 薄い色を重ねるので、どの面の上でも(ジャケットの色の上でも)同じように見える。明るい画面では黒、暗い画面では白を重ねる
 */
object FluentIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressNode(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 7

    private class PressNode(private val source: InteractionSource) :
        Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
        private var alpha = 0f
        private var job: Job? = null

        override fun onAttach() {
            coroutineScope.launch {
                val presses = mutableListOf<PressInteraction.Press>()
                val hovers = mutableListOf<HoverInteraction.Enter>()
                source.interactions.collect { i ->
                    when (i) {
                        is PressInteraction.Press -> presses.add(i)
                        is PressInteraction.Release -> presses.remove(i.press)
                        is PressInteraction.Cancel -> presses.remove(i.press)
                        is HoverInteraction.Enter -> hovers.add(i)
                        is HoverInteraction.Exit -> hovers.remove(i.enter)
                    }
                    val target = if (presses.isNotEmpty()) 0.12f else if (hovers.isNotEmpty()) 0.06f else 0f
                    job?.cancel()
                    if (target >= alpha) {
                        // 押したときはすぐ濃くする
                        alpha = target
                        invalidateDraw()
                    } else {
                        // 離したときは少しかけて戻す
                        job = coroutineScope.launch {
                            val from = alpha
                            for (k in 1..8) {
                                alpha = from + (target - from) * k / 8
                                invalidateDraw()
                                delay(16)
                            }
                        }
                    }
                }
            }
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            if (alpha > 0f) {
                val dark = currentValueOf(LocalFluentColors).dark
                drawRect((if (dark) Color.White else Color.Black).copy(alpha = alpha))
            }
        }
    }
}

/**
 * 影を使わない(Calm: 面の明るさの差と線 1 本で区切る)。テーマを決めるとき(AppTheme)に入れる。
 * 影を描く所は、代わりに線を引く
 */
object FluentFlat {
    @Volatile var on: Boolean = false
}

/** 無効のときの色(どの色の上でも使えるよう、薄くする) */
internal fun Color.disabled(): Color = copy(alpha = alpha * 0.38f)
