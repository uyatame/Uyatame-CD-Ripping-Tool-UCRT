package com.uyatame.ucrt

import com.uyatame.ucrt.fluent.FluentIcons
import com.uyatame.ucrt.data.rgEffective
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.uyatame.ucrt.fluent.Card
import com.uyatame.ucrt.fluent.CardDefaults
import com.uyatame.ucrt.fluent.HorizontalDivider
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.Switch
import com.uyatame.ucrt.fluent.Text
import com.uyatame.ucrt.fluent.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.data.Keys
import com.uyatame.ucrt.data.eqBandList
import com.uyatame.ucrt.data.outputMode
import com.uyatame.ucrt.player.AudioEngine
import com.uyatame.ucrt.player.EqBands

/** 音質設定の詳細ページ */
object SoundPage {
    const val MAIN = 0
    const val EQ = 1
    const val DAR = 2
    const val OUTPUT = 3
    const val DSD = 4
    const val RG = 5

    fun title(p: Int): String = when (p) {
        EQ -> S(R.string.equalizer)
        DAR -> "DAR"
        OUTPUT -> S(R.string.usb_dac_direct_output)
        DSD -> S(R.string.dsd_playback)
        RG -> "ReplayGain"
        else -> S(R.string.sound_settings)
    }
}

/** 詳細ページの中身 */
@Composable
fun SoundSubPage(vm: MainViewModel, s: AppSettings, page: Int) {
    when (page) {
        SoundPage.EQ -> EqualizerPanel(vm, s)
        SoundPage.DAR -> DarPanel(vm, s)
        SoundPage.OUTPUT -> {
            BitPerfectPanel(vm, s)
            BuiltinDacPanel(vm, s)
            DacKeepAliveSection(vm, s)
        }
        SoundPage.DSD -> DsdPanel(vm, s)
        SoundPage.RG -> ReplayGainPanel(vm, s)
    }
}

private fun eqSummary(s: AppSettings): String = when {
    !s.eqEnabled -> S(R.string.off)
    else -> (if (s.eqMode == 1) "PRO · " else "") + (eqPresetName(s) ?: S(R.string.custom))
}

private fun darSummary(s: AppSettings): String = when (s.darMode) {
    1 -> S(R.string.pcm_upsampling) + " · " +
        listOf(S(R.string.dac_max), "×2", "×4", "×8", "×16").getOrElse(s.darPcm) { "" }
    2 -> S(R.string.convert_to_dsd) + " · " + listOf("DSD64", "DSD128", "DSD256").getOrElse(s.darDsd) { "" }
    else -> S(R.string.off)
}

private fun rgSummary(s: AppSettings): String = when {
    !s.rgEnabled -> S(R.string.off)
    else -> (if (s.rgMode == 1) S(R.string.rg_album) else S(R.string.rg_track)) +
        (if (s.rgPreamp != 0) " · " + (if (s.rgPreamp > 0) "+" else "") + "${s.rgPreamp} dB" else "")
}

private fun dsdSummary(s: AppSettings): String = when (s.dsdMode) {
    1 -> "DoP"
    2 -> S(R.string.convert_to_pcm)
    else -> S(R.string.auto_native_dsd_dop_pcm_2)
}

/**
 * 音質設定のトップ(WALKMAN の音質設定にならった並び)。
 * いちばん上の「ソースダイレクト」をオンにすると、その下の音の加工(イコライザー・DAR)を通さずに音源のまま出す。
 * 各行はスイッチで入り切りでき、右の矢印(行のタップ)で詳しい設定を開く。
 */
@Composable
fun SoundMain(vm: MainViewModel, s: AppSettings, onOpen: (Int) -> Unit) {
    val direct = s.sourceDirect
    NowOutputCard(vm, s)
    SoundGroup(S(R.string.sound_quality)) {
        SoundRow(
            S(R.string.source_direct),
            S(R.string.plays_source_as_is_bypassing),
            checked = direct, enabled = true,
            onToggle = { vm.set(Keys.sourceDirect, it) },
            highlight = true,
        )
        HorizontalDivider()
        SoundRow(
            S(R.string.equalizer), eqSummary(s),
            checked = s.eqEnabled, enabled = !direct,
            onToggle = { vm.set(Keys.eqEnabled, it) },
            onOpen = { onOpen(SoundPage.EQ) },
        )
        HorizontalDivider()
        SoundRow(
            "DAR", S(R.string.upsampling_dsd_conversion) + " · " + darSummary(s),
            checked = s.darMode != 0, enabled = !direct,
            onToggle = { vm.set(Keys.darMode, if (it) 1 else 0) },
            onOpen = { onOpen(SoundPage.DAR) },
        )
        HorizontalDivider()
        SoundRow(
            "ReplayGain", S(R.string.evens_out_loudness) + " · " + rgSummary(s),
            checked = s.rgEnabled, enabled = !direct,
            onToggle = { vm.set(Keys.rgEnabled, it) },
            onOpen = { onOpen(SoundPage.RG) },
        )
        if (direct) {
            Text(
                S(R.string.equalizer_and_dar_are_bypassed),
                style = FluentTheme.typography.caption1, color = FluentTheme.colors.brandForeground1,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
    SoundGroup(S(R.string.output_2)) {
        SoundRow(
            S(R.string.usb_dac_direct_output),
            S(R.string.drives_usb_dac_with_apps),
            checked = s.outputMode == 2, enabled = true,
            onToggle = { vm.setOutputMode(if (it) 2 else 0) },
            onOpen = { onOpen(SoundPage.OUTPUT) },
        )
        HorizontalDivider()
        SoundRow(
            S(R.string.dsd_playback), dsdSummary(s),
            checked = null, enabled = true,
            onOpen = { onOpen(SoundPage.DSD) },
        )
        HorizontalDivider()
        SoundRow(
            S(R.string.gapless_playback),
            S(R.string.plays_tracks_of_same_format),
            checked = s.gapless, enabled = true,
            onToggle = { vm.set(Keys.gapless, it) },
        )
        HorizontalDivider()
        // クロスフェード(0 = しない)。同じアルバムの続きは重ねない設定も
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            IntSlider(
                S(R.string.crossfade), s.crossfadeSec, 0..12,
                { if (it == 0) S(R.string.off) else S(R.string.crossfade_sec, it) },
                S(R.string.crossfade_desc),
            ) { vm.set(Keys.crossfadeSec, it) }
            if (s.crossfadeSec > 0) {
                SwitchRow(S(R.string.crossfade_keep_album), S(R.string.crossfade_keep_album_desc), s.crossfadeKeepAlbum) {
                    vm.set(Keys.crossfadeKeepAlbum, it)
                }
            }
        }
    }
}

/** 今の出力の状態(出力先と、ビットパーフェクトかどうか) */
@Composable
private fun NowOutputCard(vm: MainViewModel, s: AppSettings) {
    val dev = AudioEngine.output
    val st = AudioEngine.outputStatus
    val perfect = AudioEngine.bitPerfectActive
    UCard(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (perfect) FluentTheme.colors.brandBackgroundTint else FluentTheme.colors.background5,
        ),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(FluentTheme.colors.background1),
                contentAlignment = Alignment.Center,
            ) {
                Icon(dev?.let { outputIcon(it.kind) } ?: AppIcons.Speaker, null, tint = FluentTheme.colors.brandForeground1)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    dev?.name ?: S(R.string.output),
                    style = FluentTheme.typography.body2Strong, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                val line = st.ifEmpty {
                    when {
                        s.sourceDirect -> S(R.string.source_direct)
                        s.eqEnabled -> S(R.string.equalizer_on)
                        // (曲があるときは、すぐ下に経路を出すので、案内は出さない)
                        vm.player.current != null -> ""
                        else -> S(R.string.output_status_appears_here_during)
                    }
                }
                if (line.isNotEmpty()) Text(
                    line, style = FluentTheme.typography.caption1,
                    color = if (perfect) FluentTheme.colors.brandForegroundTint else FluentTheme.colors.foreground2,
                )
            }
        }
        OutputRoute(vm, s)
    }
}

/**
 * 音の出力経路(再生中の曲 → アプリの中の処理 → 出力先)。再生画面の下から引き出す音質のシートなどに出す
 */
@Composable
private fun OutputRoute(vm: MainViewModel, s: AppSettings) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val cur = vm.player.current ?: return
    val detail = androidx.compose.runtime.produceState<com.uyatame.ucrt.player.AudioInfo.Detail?>(null, cur) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.uyatame.ucrt.player.AudioInfo.detail(ctx, cur) }.getOrNull()
        }
    }.value
    val cast = com.uyatame.ucrt.player.cast.CastManager.connected
    val steps = buildList {
        add(S(R.string.route_source) to (detail?.text ?: cur.title))
        val fx = buildList {
            if (s.sourceDirect) add(S(R.string.source_direct))
            else {
                if (s.rgEffective != 0) add("ReplayGain")
                if (s.eqEnabled) add(S(R.string.equalizer))
                if (s.darMode != 0) {
                    // 周波数の変換の方式(SoX のときは位相も)
                    val rs = if (s.resampler == 0 || !com.uyatame.ucrt.player.Soxr.available) S(R.string.resampler_builtin)
                    else (when { s.resampler >= 3 -> S(R.string.resampler_sox_32); s.resampler == 2 -> S(R.string.resampler_sox_vhq); else -> S(R.string.resampler_sox_hq) }) + "・" + when (s.resamplerPhase) {
                        1 -> S(R.string.resampler_phase_intermediate)
                        2 -> S(R.string.resampler_phase_minimum)
                        else -> S(R.string.resampler_phase_linear)
                    }
                    add("DAR ($rs)")
                }
                if (s.playSpeed != 100) add(S(R.string.route_speed, s.playSpeed))
            }
        }
        add(S(R.string.route_process) to (if (fx.isEmpty()) S(R.string.route_none) else fx.joinToString(" → ")) +
            AudioEngine.darInfo.takeIf { it.isNotEmpty() }?.let { "\n$it" }.orEmpty())
        val dev = AudioEngine.output
        add(
            S(R.string.route_output) to (
                if (cast != null) S(R.string.cast_title) + ": " + cast.name
                else listOfNotNull(dev?.name, dev?.spec?.takeIf { it.isNotEmpty() }, AudioEngine.outputStatus.takeIf { it.isNotEmpty() })
                    .joinToString("\n").ifEmpty { S(R.string.output) }
                ),
        )
    }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
        Text(S(R.string.route_title), style = FluentTheme.typography.body2Strong, color = FluentTheme.colors.brandForeground1)
        steps.forEachIndexed { i, (k, v) ->
            if (i > 0) Text("↓", style = FluentTheme.typography.caption1Strong, color = FluentTheme.colors.foreground2, modifier = Modifier.padding(start = 8.dp))
            Row(Modifier.padding(top = 2.dp)) {
                Text(k, style = FluentTheme.typography.caption1Strong, modifier = Modifier.width(80.dp), color = FluentTheme.colors.foreground2, maxLines = 1)
                Text(v, style = FluentTheme.typography.caption1)
            }
        }
        if (AudioEngine.bitPerfectActive) {
            Text(S(R.string.route_bitperfect), style = FluentTheme.typography.caption1Strong, color = FluentTheme.colors.gold, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun SoundGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(
            title, style = FluentTheme.typography.body2Strong, color = FluentTheme.colors.brandForeground1,
            modifier = Modifier.padding(start = 8.dp, bottom = 6.dp, top = 4.dp),
        )
        UCard(Modifier.fillMaxWidth()) { Column(content = content) }
    }
}

/**
 * 音質設定の 1 行。名前と今の設定を出し、右にスイッチ(checked が null なら無し)。
 * onOpen があれば、行をタップすると詳しい設定を開き、スイッチとのあいだに区切り線を入れる
 */
@Composable
private fun SoundRow(
    title: String,
    summary: String,
    checked: Boolean?,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit = {},
    onOpen: (() -> Unit)? = null,
    highlight: Boolean = false,
) {
    val click: (() -> Unit)? = onOpen ?: checked?.let { c -> { onToggle(!c) } }
    Row(
        Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.45f)
            .let { m -> if (click != null && enabled) m.clickable(onClick = click) else m }
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title, style = FluentTheme.typography.body1,
                fontWeight = if (highlight) FontWeight.SemiBold else null,
            )
            Text(summary, style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
        }
        if (onOpen != null) {
            Icon(
                FluentIcons.ChevronRight, null,
                tint = FluentTheme.colors.foreground2, modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        if (checked != null) {
            if (onOpen != null) {
                VerticalDivider(Modifier.height(32.dp).padding(horizontal = 8.dp))
            }
            Switch(checked, { onToggle(it) }, enabled = enabled)
        }
    }
}
