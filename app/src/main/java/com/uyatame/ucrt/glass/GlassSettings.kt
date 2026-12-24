package com.uyatame.ucrt.glass

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.uyatame.ucrt.AppIcons
import com.uyatame.ucrt.MainViewModel
import com.uyatame.ucrt.R
import com.uyatame.ucrt.S
import com.uyatame.ucrt.Section
import com.uyatame.ucrt.Segmented
import com.uyatame.ucrt.SwitchRow
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.data.Keys
import com.uyatame.ucrt.fluent.FluentIcons
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.RadioButton
import com.uyatame.ucrt.fluent.Text
import kotlinx.coroutines.delay

/** 段の名前(完全・軽量・静止) */
@Composable
fun tierName(t: Int): String = when (t) {
    GlassMath.FULL -> S(R.string.glass_tier_full)
    GlassMath.LIGHT -> S(R.string.glass_tier_light)
    else -> S(R.string.glass_tier_static)
}

/** この端末で出せるいちばん上の段 */
@Composable
private fun deviceTier(): Int {
    val ctx = LocalContext.current
    return remember { GlassMath.ceiling(Build.VERSION.SDK_INT, false, lowMemory(ctx)) }
}

private val TILES = listOf(
    Color(0xFFB98B4A) to Color(0xFFE3C88C), Color(0xFF3F6B4F) to Color(0xFFA6C79B),
    Color(0xFFB2483E) to Color(0xFFF0B394), Color(0xFF24395F) to Color(0xFF82ADD8),
    Color(0xFF5D5A86) to Color(0xFF6FA0A8), Color(0xFF7C5590) to Color(0xFFD5BBE2),
    Color(0xFF454545) to Color(0xFFC4C4C4), Color(0xFFC46A32) to Color(0xFFF2B877),
)

/**
 * 見本: ジャケットに見立てた色の四角の上に、選んだ見た目の下部バー。Liquid Glass では泡が流れる。
 * state: null なら Calm
 */
@Composable
fun LookSample(state: GlassState?, columns: Int, tile: Dp, modifier: Modifier = Modifier) {
    val sch = FluentTheme.colors
    val g = state ?: GlassState()
    CompositionLocalProvider(LocalGlass provides g, LocalArtBackdrop provides null, LocalGlassShot provides null, LocalOnGlass provides false) {
        val b = rememberBackdrop()
        CompositionLocalProvider(LocalBackdrop provides b) {
            Box(modifier.clip(RoundedCornerShape(16.dp))) {
                Column(
                    Modifier.fillMaxWidth().backdropSource(b, g.blur).background(sch.background1),
                    verticalArrangement = Arrangement.spacedBy(if (columns > 2) 8.dp else 0.dp),
                ) {
                    for (r in 0..1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (columns > 2) 8.dp else 0.dp)) {
                        for (i in 0 until columns) {
                            val (c1, c2) = TILES[(r * columns + i) % TILES.size]
                            Box(Modifier.weight(1f).height(tile).clip(RoundedCornerShape(8.dp)).background(Brush.linearGradient(listOf(c1, c2))))
                        }
                    }
                }
                val small = columns <= 2
                if (state == null) {
                    Row(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(if (small) 30.dp else 44.dp).background(sch.background1)
                            .drawBehind { drawLine(sch.stroke1, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) },
                    ) { SampleTabs(small, sch.brandForeground1, sch.foreground2) }
                } else {
                    val m = if (small) 8.dp else 14.dp
                    val at = remember { Animatable(0f) }
                    LaunchedEffect(g.still) {
                        if (g.still) { at.snapTo(0f); return@LaunchedEffect }
                        while (true) { delay(1400); at.animateTo(((at.targetValue + 1) % 3), g.bouncy()) }
                    }
                    GlassSurface(
                        Modifier.align(Alignment.BottomCenter).padding(horizontal = m).padding(bottom = m).fillMaxWidth().height(if (small) 34.dp else 48.dp),
                        24.dp, GlassKind.Icon, adaptive = true,
                    ) {
                        val dark = LocalGlassDark.current
                        Row(
                            Modifier.fillMaxSize().drawBehind {
                                val cell = size.width / 3
                                val h = size.height - 6.dp.toPx()
                                val w = (h * 1.3f).coerceAtMost(cell)
                                glassBubble(Offset((at.value + 0.5f) * cell - w / 2, 3.dp.toPx()), Size(w, h), h / 2, dark)
                            },
                        ) { SampleTabs(small, com.uyatame.ucrt.fluent.LocalContentColor.current, com.uyatame.ucrt.fluent.LocalContentColor.current) }
                    }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.SampleTabs(small: Boolean, on: Color, off: Color) {
    listOf(FluentIcons.Home, AppIcons.Library, AppIcons.Album).forEachIndexed { i, icon ->
        Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(if (small) 14.dp else 20.dp), tint = if (i == 0) on else off)
        }
    }
}

/** 設定 › 見た目 の先頭: Calm と Liquid Glass の切り替えと、ガラスの細かな設定 */
@Composable
fun GlassSection(vm: MainViewModel, s: AppSettings) {
    val g = LocalGlass.current
    val top = deviceTier()
    val glass = s.look == 1
    Section(S(R.string.glass_look), S(R.string.glass_help)) {
        LookSample(if (glass) g.copy(on = true) else null, 4, 78.dp, Modifier.fillMaxWidth())
        Column {
            LookRow(S(R.string.look_calm), S(R.string.look_calm_desc), !glass) { vm.set(Keys.look, 0) }
            LookRow(S(R.string.look_glass), S(R.string.look_glass_desc), glass) { vm.set(Keys.look, 1) }
        }
        if (glass) {
            Segmented(S(R.string.glass_density), listOf(S(R.string.glass_clear), S(R.string.glass_tinted)), if (s.glassTinted) 1 else 0) { vm.set(Keys.glassTinted, it == 1) }
        }
    }
    if (!glass) return
    Section(S(R.string.glass_access)) {
        SwitchRow(S(R.string.glass_reduce), S(R.string.glass_reduce_desc), s.glassReduce) { vm.set(Keys.glassReduce, it) }
        SwitchRow(S(R.string.glass_contrast), S(R.string.glass_contrast_desc), s.glassContrast) { vm.set(Keys.glassContrast, it) }
        SwitchRow(S(R.string.glass_still), S(R.string.glass_still_desc), s.glassStill) { vm.set(Keys.glassStill, it) }
        SwitchRow(S(R.string.glass_tilt), S(R.string.glass_tilt_desc), s.glassTilt) { vm.set(Keys.glassTilt, it) }
        SwitchRow(S(R.string.glass_save), S(R.string.glass_save_desc), s.glassSave) { vm.set(Keys.glassSave, it) }
    }
    // この端末の段と、下げているときはその理由
    val low = if (g.tier < top) "\n" + S(
        R.string.glass_lowered, tierName(g.tier),
        when (g.why) {
            1 -> S(R.string.glass_why_power)
            2 -> S(R.string.glass_why_busy)
            4 -> S(R.string.glass_why_motion)
            else -> S(R.string.glass_why_device)
        },
    ) else ""
    Text(
        S(R.string.glass_runs, Build.VERSION.RELEASE, tierName(top)) + low,
        style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
private fun LookRow(title: String, desc: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick)
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(title, style = if (selected) FluentTheme.typography.body1Strong else FluentTheme.typography.body1)
            Text(desc, style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
        }
    }
}

/** 最初の設定の「見た目を選ぶ」のカード 2 枚(左に、その場で動く見本) */
@Composable
fun LookCards(look: Int, onChoose: (Int) -> Unit) {
    val top = deviceTier()
    val sch = FluentTheme.colors
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        for (l in 0..1) {
            val sel = look == l
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(groupColor())
                    .border(if (sel) 2.dp else 0.dp, if (sel) sch.brandForeground1 else Color.Transparent, RoundedCornerShape(28.dp))
                    .clickable(role = Role.RadioButton) { onChoose(l) }.semantics { selected = sel }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LookSample(if (l == 1) GlassState(on = true, tier = top) else null, 2, 50.dp, Modifier.size(100.dp))
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Text(S(if (l == 0) R.string.look_calm else R.string.look_glass), style = FluentTheme.typography.body1Strong)
                    Text(
                        if (l == 0) S(R.string.setup_look_calm) else S(R.string.setup_look_glass, tierName(top)),
                        style = FluentTheme.typography.caption1, color = sch.foreground2, modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}
