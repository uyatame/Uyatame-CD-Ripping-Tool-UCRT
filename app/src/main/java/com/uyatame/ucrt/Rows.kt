package com.uyatame.ucrt

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.uyatame.ucrt.glass.topInset

/** ボタンの並び。狭い画面や大きな文字で入りきらないときは、次の段へ折り返す */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ButtonFlow(modifier: Modifier = Modifier, gap: Dp = 8.dp, content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(
        modifier, horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically, content = content,
    )
}

/** 文字の大きさの設定も考えた画面の幅(dp。文字が大きいほど狭いとみなす) */
@Composable
fun roomWidth(): Float = LocalConfiguration.current.let { it.screenWidthDp / it.fontScale.coerceAtLeast(1f) }

/** 2 つの入力欄を横に並べる。狭い画面や大きな文字では、縦に並べる */
@Composable
fun PairFields(first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit) {
    if (roomWidth() < 330f) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        first(Modifier.fillMaxWidth()); second(Modifier.fillMaxWidth())
    } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        first(Modifier.weight(1f)); second(Modifier.weight(1f))
    }
}

/** 中身が無いとき・読み込み中の画面の入れ物(上下の帯に隠れず、低い画面では流せる) */
@Composable
fun EmptyArea(center: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = topInset(), bottom = barInset()),
        verticalArrangement = if (center) Arrangement.Center else Arrangement.Top,
        horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start, content = content,
    )
}
