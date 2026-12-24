package com.uyatame.ucrt

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.Surface
import com.uyatame.ucrt.fluent.Text

// 共通の部品の形(Calm)。前の版まではテーマごとに形を変えていたが、test0.10 からテーマは Calm だけなので 1 つの形にした

/** 一覧の行の面(曲・アルバム・アーティストなど)。highlight は再生中の行など */
@Composable
fun Modifier.themedRow(highlight: Boolean = false): Modifier =
    this.clip(RoundedCornerShape(12.dp)).background(if (highlight) FluentTheme.colors.brandBackgroundTint else Color.Transparent)

/** カードの見出し(設定の区切りなど) */
@Composable
fun SectionTitle(title: String) {
    Text(title, fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, color = FluentTheme.colors.foreground2)
}

/** ジャケットの角の丸み(画面ごとの値) */
@Suppress("UNUSED_PARAMETER")
@Composable
fun themedCorner(default: Dp): Dp = default

/** カード(UCard が使う) */
@Composable
fun themedCard(
    modifier: Modifier,
    colors: com.uyatame.ucrt.fluent.CardColors?,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) = com.uyatame.ucrt.fluent.Card(modifier, colors = colors ?: com.uyatame.ucrt.fluent.CardDefaults.cardColors(), content = content)

/** 帯(ミニプレーヤー・取り込み中など)の面。BarSurface が使う */
@Composable
fun ThemedBar(onClick: () -> Unit, color: Color?, content: @Composable () -> Unit) {
    // ガラスの上では地を塗らない(下部バーとまとめた 1 枚のガラスが透ける)
    val onGlass = com.uyatame.ucrt.glass.LocalOnGlass.current
    Surface(
        color = if (onGlass) Color.Transparent else color ?: FluentTheme.colors.background3,
        contentColor = if (onGlass) com.uyatame.ucrt.fluent.LocalContentColor.current else com.uyatame.ucrt.fluent.contentColorFor(color ?: FluentTheme.colors.background3),
        // (カプセルの中では、カプセルの側がタップを受ける。二重に付けると、読み上げで同じものが 2 回選ばれる)
        modifier = Modifier.fillMaxWidth().then(if (com.uyatame.ucrt.glass.LocalInCapsule.current) Modifier else Modifier.clickable(onClick = onClick)),
    ) { content() }
}

/** 画面の見出し(ライブラリ・ディスク・ストリーミング・アップサンプル・設定など、タブの一番上) */
@Composable
fun ScreenTitle(title: String, modifier: Modifier = Modifier) {
    Text(title, style = FluentTheme.typography.title1, modifier = modifier)
}

/** ボタンの形(Fluent 2 のボタンの角) */
@Composable
fun themedButtonShape(): androidx.compose.ui.graphics.Shape = RoundedCornerShape(FluentTheme.corners.control)

/** アイコンの台の形(ライブラリのカテゴリー・設定の項目・頭文字の丸など)。その場所の形のまま */
@Composable
fun themedTileShape(default: androidx.compose.ui.graphics.Shape): androidx.compose.ui.graphics.Shape = default

/** ボタン(Fluent 2 のボタン) */
@Composable
fun UButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: com.uyatame.ucrt.fluent.ButtonColors = com.uyatame.ucrt.fluent.ButtonDefaults.buttonColors(),
    contentPadding: androidx.compose.foundation.layout.PaddingValues = com.uyatame.ucrt.fluent.ButtonDefaults.ContentPadding,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) = com.uyatame.ucrt.fluent.Button(
    onClick, modifier, enabled, shape = themedButtonShape(), colors = colors, contentPadding = contentPadding, content = content,
)

@Composable
fun UTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: com.uyatame.ucrt.fluent.ButtonColors = com.uyatame.ucrt.fluent.ButtonDefaults.filledTonalButtonColors(),
    contentPadding: androidx.compose.foundation.layout.PaddingValues = com.uyatame.ucrt.fluent.ButtonDefaults.ContentPadding,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) = com.uyatame.ucrt.fluent.FilledTonalButton(
    onClick, modifier, enabled, shape = themedButtonShape(), colors = colors, contentPadding = contentPadding, content = content,
)

@Composable
fun UOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: com.uyatame.ucrt.fluent.ButtonColors = com.uyatame.ucrt.fluent.ButtonDefaults.outlinedButtonColors(),
    contentPadding: androidx.compose.foundation.layout.PaddingValues = com.uyatame.ucrt.fluent.ButtonDefaults.ContentPadding,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) = com.uyatame.ucrt.fluent.OutlinedButton(
    onClick, modifier, enabled, shape = themedButtonShape(), colors = colors, contentPadding = contentPadding, content = content,
)

/** 進み具合のバー(値が決まっているもの。Fluent 2 の細いバー) */
@Composable
fun UProgress(progress: () -> Float, modifier: Modifier = Modifier) = com.uyatame.ucrt.fluent.LinearProgressIndicator(progress, modifier)
