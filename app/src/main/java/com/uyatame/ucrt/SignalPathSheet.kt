package com.uyatame.ucrt

import android.content.Context
import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.data.rgEffective
import com.uyatame.ucrt.fluent.FluentIcons
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.HorizontalDivider
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.ModalBottomSheet
import com.uyatame.ucrt.fluent.Text
import com.uyatame.ucrt.fluent.TextButton
import com.uyatame.ucrt.fluent.rememberModalBottomSheetState
import com.uyatame.ucrt.player.AudioEngine
import com.uyatame.ucrt.player.AudioInfo
import com.uyatame.ucrt.player.OutConv
import com.uyatame.ucrt.player.OutRoute
import com.uyatame.ucrt.player.OutputKind
import com.uyatame.ucrt.player.SignalPath
import com.uyatame.ucrt.player.SignalPath.Stage
import com.uyatame.ucrt.player.SignalPath.Tone
import com.uyatame.ucrt.player.usb.UsbDac
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10

// =====================================================================
// シグナルパス: 今の音が、ソースから機器までどう通っているかの図(音質表示をタップ)。
// 線の色は音質、点線は途中で形式を変えたあと、青い縁はアプリが音を変える段。「詳細」で一覧に切り替える
// =====================================================================

/** 図の色(Calm・Liquid Glass のダーク・ライト) */
internal class SigPal(
    val dark: Boolean, val node: Color, val ring: Color, val pill: Color, val off: Color, val sub: Color, val blue: Color, val gold: Color,
) {
    fun tone(t: Tone): Color = when (t) {
        Tone.LOSSY -> if (dark) Color(0xFF9A968E) else Color(0xFF77746C)
        Tone.CD -> if (dark) Color(0xFFE9E7E3) else Color(0xFF45474B)
        Tone.HIRES -> gold
        Tone.DSD -> if (dark) Color(0xFFE8A25C) else Color(0xFFA2560F)
        Tone.UNKNOWN -> off
    }
}

@Composable
internal fun sigPal(): SigPal {
    val glass = com.uyatame.ucrt.glass.LocalGlass.current.on
    return if (FluentTheme.colors.dark) {
        if (glass) SigPal(true, Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.32f), Color.Black.copy(alpha = 0.35f), Color.White.copy(alpha = 0.35f), Color(0xFFC9C7C3), Color(0xFFA9C8EA), Color(0xFFE5C377))
        else SigPal(true, Color(0xFF26282B), Color(0xFF3A3C40), Color(0xFF121314), Color(0xFF5A5C60), Color(0xFFC4C2BE), Color(0xFF8DB1D9), Color(0xFFD8B460))
    } else {
        if (glass) SigPal(false, Color.White.copy(alpha = 0.75f), Color.White.copy(alpha = 0.95f), Color.White.copy(alpha = 0.85f), Color(0xFF9A9893), Color(0xFF4A4C50), Color(0xFF2F5A86), Color(0xFF7E5F16))
        else SigPal(false, Color.White, Color(0xFFDCDAD5), Color.White, Color(0xFFB8B6B1), Color(0xFF5D5F64), Color(0xFF3D6A99), Color(0xFF7E5F16))
    }
}

/** この端末の名前: 端末名 → メーカー + 機種名 → 「この端末」 */
internal fun phoneName(ctx: Context): String {
    val own = if (Build.VERSION.SDK_INT >= 25) {
        runCatching { android.provider.Settings.Global.getString(ctx.contentResolver, "device_name") }.getOrNull()?.trim().orEmpty()
    } else ""
    if (own.isNotEmpty()) return own
    val maker = Build.MANUFACTURER.orEmpty().trim()
    val model = Build.MODEL.orEmpty().trim()
    if (model.isEmpty() || model == Build.UNKNOWN) return S(R.string.sig_this_device)
    // (機種名にメーカー名が入っている機種や、メーカー名が SoC の会社になっている機種(FiiO M17)では重ねない)
    return if (maker.isEmpty() || model.contains(maker, ignoreCase = true) || maker.equals("QUALCOMM", ignoreCase = true)) model
    else maker.replaceFirstChar { it.uppercase() } + " " + model
}

private fun deviceName(ctx: Context, route: OutRoute?): String {
    val cast = com.uyatame.ucrt.player.cast.CastManager.connected
    if (route == OutRoute.CAST) return cast?.name ?: S(R.string.cast_title)
    val out = AudioEngine.output
    return when {
        route == OutRoute.USB || route == OutRoute.USB_DSD || route == OutRoute.USB_DOP ->
            UsbDac.deviceName()?.ifBlank { null } ?: out?.name?.ifBlank { null } ?: "USB DAC"
        out?.kind == OutputKind.Usb -> out.name.ifBlank { "USB DAC" }
        out?.kind == OutputKind.Bluetooth || out?.kind == OutputKind.Other -> out.name.ifBlank { S(R.string.output) }
        else -> phoneName(ctx)
    }
}

private fun signedDb(v: Float): String = String.format(Locale.US, "%.1f dB", v).replace('-', '−')

/** 図と一覧に出す、段の名前と小さな説明 */
internal class StageText(val name: String, val sub: String)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SignalPathSheet(
    vm: MainViewModel, s: AppSettings, detail: AudioInfo.Detail?,
    onOutput: () -> Unit, onVolume: () -> Unit, onSound: () -> Unit, onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val cur = vm.player.current ?: return
    val c = sigPal()
    // Compose の状態になっていない値(DAC の音量など)を、開いている間だけ読み直す(変わったときだけ描き直す)
    fun probe(): List<Any?> = listOf(UsbDac.hwVolume, UsbDac.volume(), UsbDac.softGain, UsbDac.deviceName(), AudioEngine.appVolume, AudioEngine.underruns)
    var tick by remember { mutableStateOf(probe()) }
    LaunchedEffect(Unit) { while (true) { delay(700); tick = probe() } }
    val rgDb by produceState(0f, cur.uri, s.rgEffective, s.rgPreamp, s.rgNoClip) {
        value = if (s.rgEffective == 0) 0f else withContext(Dispatchers.IO) { runCatching { vm.player.gainShiftDb(cur) }.getOrDefault(0f) }
    }
    val casting = com.uyatame.ucrt.player.cast.CastManager.connected != null || com.uyatame.ucrt.airplay.AirPlaySendBridge.connected != null
    val chain = AudioEngine.chain
    val usb = chain != null && (chain.route == OutRoute.USB || chain.route == OutRoute.USB_DSD || chain.route == OutRoute.USB_DOP)
    // アプリの中で掛けている音量(dB。0 = 掛けていない)
    val volDb = remember(tick, chain, s.appVolumeStep, s.fineVolume, cur.trimDb) {
        val base = when {
            usb -> if (!UsbDac.hwVolume && UsbDac.volume() < 100) 20f * log10(UsbDac.softGain.toFloat().coerceAtLeast(1e-6f)) else 0f
            else -> if (AudioEngine.appVolume != 1f) 20f * log10(AudioEngine.appVolume.coerceAtLeast(1e-6f)) else 0f
        }
        base + cur.trimDb
    }
    val speedOn = s.playSpeed != 100
    val path = remember(detail, chain, casting, rgDb, AudioEngine.eqEnabled, speedOn, volDb) {
        SignalPath.build(
            SignalPath.Input(
                detail?.codec.orEmpty(), detail?.rate ?: 0, detail?.bits ?: 0, chain, casting,
                replayGain = abs(rgDb) >= 0.05f, eq = AudioEngine.eqEnabled, speed = speedOn, volume = abs(volDb) >= 0.05f,
            ),
        )
    }
    val route = if (casting) OutRoute.CAST else chain?.route
    val device = remember(tick, route, AudioEngine.output) { deviceName(ctx, route) }
    val routeName = when (route) {
        OutRoute.USB -> S(R.string.sig_route_usb)
        OutRoute.USB_DSD -> S(R.string.sig_route_usb) + S(R.string.separator) + S(R.string.native_dsd)
        OutRoute.USB_DOP -> S(R.string.sig_route_usb) + S(R.string.separator) + "DoP"
        OutRoute.FIIO_DSD -> S(R.string.sig_route_fiio_dsd)
        OutRoute.FIIO_PCM -> S(R.string.sig_route_fiio_pcm)
        OutRoute.BUILTIN_DOP -> "DoP"
        OutRoute.MIXER -> S(R.string.sig_mixer)
        OutRoute.CAST -> S(R.string.cast_title)
        null -> S(R.string.sig_stopped)
    }
    val filter = when {
        chain == null || chain.conv == OutConv.NONE -> ""
        chain.filter.isEmpty() -> S(R.string.resampler_builtin)
        else -> chain.filter
    }
    // DAR を使わない設定でも、出力が受け付けない周波数は変換する(そのときは SRC とだけ書く)
    val darName = when {
        chain?.conv == OutConv.DSD -> S(R.string.sig_dar_dsd)
        AudioEngine.darInfo.isEmpty() -> "SRC"
        else -> "DAR (SRC)"
    }
    val kind = AudioEngine.output?.kind
    fun text(st: Stage): StageText = when (st) {
        Stage.SOURCE -> StageText(S(R.string.sig_source), detail?.codec.orEmpty())
        Stage.DECODE -> StageText(S(R.string.sig_decode), detail?.codec?.takeIf { it != "WAV" && it != "CD-DA" }?.let { "$it → PCM" } ?: "PCM")
        Stage.READ -> StageText(S(R.string.sig_read), S(R.string.sig_dsd_as_is))
        Stage.DSD_TO_PCM -> StageText(S(R.string.sig_dsd_to_pcm), listOfNotNull(path.source?.pill, chain?.let { "${SignalPath.k(it.inRate)}kHz" }).joinToString(" → "))
        Stage.REPLAY_GAIN -> StageText("ReplayGain", signedDb(rgDb))
        Stage.EQ -> StageText("EQ", eqPresetName(s) ?: S(R.string.custom))
        Stage.SPEED -> StageText(S(R.string.play_speed), speedLabel(s.playSpeed))
        Stage.VOLUME -> StageText(S(R.string.sig_volume), if (abs(volDb) < 0.05f) "" else if (volDb < -100f) S(R.string.sig_muted) else signedDb(volDb))
        Stage.DAR -> StageText(
            darName,
            chain?.let { if (it.conv == OutConv.DSD) "${SignalPath.k(it.inRate)}kHz → DSD${it.dsd}" else "${SignalPath.k(it.inRate)} → ${SignalPath.k(it.outRate)}kHz" }.orEmpty(),
        )
        Stage.OUTPUT -> StageText(S(R.string.sig_output), routeName)
        Stage.MIXER -> StageText(S(R.string.sig_mixer), (if (path.resampled) "SRC" + S(R.string.separator) else "") + S(R.string.sig_volume))
        Stage.CAST -> StageText(S(R.string.cast_title), "")
        Stage.DEVICE -> {
            val last = path.links.lastOrNull()?.fmt
            val f = last?.let { if (it.dsd > 0) it.pill else it.full.removePrefix("PCM ") } ?: S(R.string.sig_unknown)
            val parts = when {
                route == null || route == OutRoute.CAST -> emptyList()
                usb -> listOf("USB DAC", f)
                kind == OutputKind.Usb -> listOf("USB DAC", f)
                kind == OutputKind.Bluetooth -> listOf("Bluetooth", f)
                kind == OutputKind.Speaker -> listOf(S(R.string.sig_speaker), f)
                kind == OutputKind.Wired -> listOf(S(R.string.sig_builtin_dac), f, S(R.string.sig_wired))
                else -> listOf(f)
            }
            StageText(device, parts.joinToString(S(R.string.separator)))
        }
    }
    fun icon(st: Stage): ImageVector = when (st) {
        Stage.SOURCE -> AppIcons.MusicNote
        Stage.DECODE, Stage.READ -> FluentIcons.Album
        Stage.DSD_TO_PCM -> FluentIcons.ArrowClockwise
        Stage.REPLAY_GAIN, Stage.EQ -> AppIcons.Tune
        Stage.SPEED -> FluentIcons.Speed
        Stage.VOLUME -> AppIcons.Volume
        Stage.DAR -> AppIcons.Upsample
        Stage.OUTPUT -> AppIcons.Upload
        Stage.MIXER -> AppIcons.Bars
        Stage.CAST -> AppIcons.Cast
        Stage.DEVICE -> if (route == OutRoute.CAST) AppIcons.Speaker else if (usb) AppIcons.Usb else if (kind == OutputKind.Speaker || kind == null) AppIcons.Smartphone else outputIcon(kind)
    }
    val stages = path.nodes.map { text(it.stage) }
    val offNames = path.bypassed.map { if (it == Stage.DAR) "DAR" else text(it).name }

    var list by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(S(R.string.sig_title), fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(S(R.string.sig_counts, path.active, path.bypassed.size), fontSize = 11.sp, color = c.sub)
            }
            Spacer(Modifier.height(8.dp))
            // ---- 札 ----
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                path.source?.tone?.let { t ->
                    val name = when (t) {
                        Tone.LOSSY -> S(R.string.sig_lossy); Tone.CD -> S(R.string.cd_quality)
                        Tone.HIRES -> S(R.string.hi_res); Tone.DSD -> "DSD"; Tone.UNKNOWN -> null
                    }
                    if (name != null) Chip(name, c.tone(t), c)
                }
                if (AudioEngine.bitPerfectActive && !casting) Chip(S(R.string.player_bitperfect), c.gold, c)
                val dsp = path.dsp.map { if (it == Stage.DAR) (if (darName == "SRC") "SRC" else "DAR") else if (it == Stage.DSD_TO_PCM) S(R.string.sig_dsd_to_pcm) else text(it).name }
                if (dsp.size == 1) Chip(S(R.string.sig_dsp_only, dsp[0]), c.blue, c)
                else if (dsp.isNotEmpty()) Chip("DSP: " + dsp.joinToString(S(R.string.separator).trim().let { if (it.isEmpty()) " " else it }), c.blue, c)
                when (route) {
                    OutRoute.MIXER -> { Chip(S(R.string.sig_via_mixer), c.sub, c); if (path.resampled) Chip(S(R.string.sig_resampled), c.sub, c) }
                    OutRoute.USB, OutRoute.USB_DOP -> Chip(routeName, c.sub, c)
                    OutRoute.USB_DSD, OutRoute.FIIO_DSD -> Chip(S(R.string.native_dsd), c.sub, c)
                    OutRoute.FIIO_PCM, OutRoute.BUILTIN_DOP, OutRoute.CAST -> Chip(routeName, c.sub, c)
                    null -> {}
                }
            }
            AudioEngine.darWarn.takeIf { it.isNotEmpty() && !casting }?.let {
                Text("● $it", fontSize = 12.sp, color = CalmPalRed(), modifier = Modifier.padding(top = 8.dp))
            }
            Spacer(Modifier.height(10.dp))
            if (!list) {
                Diagram(path, stages, offNames, ::icon, c, vm.player.isPlaying) { i ->
                    val l = path.links[i]
                    buildList {
                        add(l.fmt?.full?.ifEmpty { null } ?: S(R.string.sig_unknown_long))
                        // この区間のすぐ前の段がしたこと
                        val st = path.nodes[i].stage
                        if (st == Stage.DAR && chain != null) {
                            if (chain.conv == OutConv.PCM) add("SRC ${SignalPath.k(chain.inRate)} → ${SignalPath.k(chain.outRate)}kHz (${SignalPath.ratio(chain.inRate, chain.outRate)})")
                            else add("PCM → DSD${chain.dsd}")
                            add(S(R.string.sig_filter) + " " + filter)
                        } else if (st == Stage.MIXER && path.resampled) add("SRC ${SignalPath.k(chain!!.outRate)} → ${SignalPath.k(chain.mixerRate)}kHz")
                        else stages[i].sub.takeIf { it.isNotEmpty() && st != Stage.SOURCE }?.let { add(stages[i].name + ": " + it) }
                        if (path.nodes[i + 1].stage == Stage.DEVICE && AudioEngine.bitPerfectActive && !casting) add(S(R.string.player_bitperfect))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        buildAnnotatedString {
                            append(S(R.string.sig_legend_line)); append("　"); append(S(R.string.sig_legend_dash)); append("　")
                            withStyle(SpanStyle(color = c.blue)) { append("● ") }
                            append(S(R.string.sig_legend_ring))
                        },
                        fontSize = 10.sp, lineHeight = 14.sp, color = c.sub, modifier = Modifier.weight(1f),
                    )
                    TextButton({ list = true }) { Text(S(R.string.sig_details) + " ›") }
                }
            } else {
                val onOff = { b: Boolean -> S(if (b) R.string.sig_on else R.string.sig_bypass) }
                Section(
                    S(R.string.sig_source), c,
                    listOfNotNull(
                        S(R.string.sig_codec) to (detail?.codec ?: "—"),
                        S(R.string.format) to (path.source?.full?.ifEmpty { null } ?: "—"),
                        detail?.kbps?.takeIf { it > 0 }?.let { S(R.string.sig_bitrate) to "$it kbps" },
                        "ReplayGain" to if (s.rgEffective == 0) S(R.string.sig_off) else if (abs(rgDb) < 0.05f) signedDb(0f) else signedDb(rgDb),
                    ),
                )
                Section(
                    "DSP", c,
                    if (casting) listOf("DSP" to S(R.string.sig_unknown_long)) else listOfNotNull(
                        "SRC (DAR)" to when (chain?.conv) {
                            OutConv.PCM -> "${SignalPath.k(chain.inRate)} → ${SignalPath.k(chain.outRate)}kHz (${SignalPath.ratio(chain.inRate, chain.outRate)})"
                            OutConv.DSD -> "${SignalPath.k(chain.inRate)}kHz → DSD${chain.dsd}"
                            else -> onOff(false)
                        },
                        if (filter.isNotEmpty()) S(R.string.sig_filter) to filter else null,
                        if (Stage.DSD_TO_PCM in path.dsp) S(R.string.sig_dsd_to_pcm) to text(Stage.DSD_TO_PCM).sub else null,
                        "EQ" to if (Stage.EQ in path.dsp) text(Stage.EQ).sub else onOff(false),
                        if (Stage.SPEED in path.dsp) S(R.string.play_speed) to speedLabel(s.playSpeed) else null,
                        S(R.string.sig_volume) to if (Stage.VOLUME in path.dsp) text(Stage.VOLUME).sub else onOff(false),
                    ),
                )
                Section(
                    S(R.string.sig_output), c,
                    listOfNotNull(
                        S(R.string.sig_device) to device,
                        S(R.string.sig_route) to routeName,
                        if (chain != null && !casting) {
                            val f = SignalPath.Fmt(chain.outRate, chain.outBits, chain.dsd)
                            S(if (route == OutRoute.MIXER) R.string.sig_to_android else R.string.sig_dac_input) to f.full
                        } else null,
                        if (chain != null && !casting && route == OutRoute.MIXER) {
                            S(R.string.sig_mixer) to (path.links.last().fmt?.let { "${SignalPath.k(it.rate)}kHz" } ?: S(R.string.sig_unknown))
                        } else null,
                        // (USB DAC 直接出力では数えていない)
                        if (chain != null && !casting && (route == OutRoute.MIXER || route == OutRoute.FIIO_PCM) && Build.VERSION.SDK_INT >= 24) {
                            S(R.string.sig_underrun) to S(R.string.sig_times, remember(tick) { AudioEngine.underruns })
                        } else null,
                    ),
                )
                Row { Spacer(Modifier.weight(1f)); TextButton({ list = false }) { Text("‹ " + S(R.string.sig_diagram)) } }
            }
            // 出力先・音量・音質設定。上の帯のボタンを消していても、ここから開ける
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Shortcut(AppIcons.Speaker, S(R.string.output), Modifier.weight(1f)) { onDismiss(); onOutput() }
                Shortcut(AppIcons.Volume, S(R.string.volume), Modifier.weight(1f)) { onDismiss(); onVolume() }
                Shortcut(AppIcons.Tune, S(R.string.sound_settings), Modifier.weight(1f)) { onDismiss(); onSound() }
            }
        }
    }
}

@Composable
@Suppress("ComposableNaming", "FunctionName")
private fun CalmPalRed(): Color = if (FluentTheme.colors.dark) CalmPal.Dark.red else CalmPal.Light.red

@Composable
private fun Shortcut(icon: ImageVector, name: String, modifier: Modifier, onClick: () -> Unit) {
    // (狭い画面や大きな文字でも入るように、アイコンの下に名前を置く)
    Column(
        modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(20.dp))
        Spacer(Modifier.height(3.dp))
        Text(name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun Chip(text: String, color: Color, c: SigPal) {
    Text(
        text, fontSize = 11.sp, color = color, maxLines = 1,
        modifier = Modifier.clip(CircleShape).background(c.pill).border(1.dp, color.copy(alpha = 0.45f), CircleShape).padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

@Composable
private fun Section(title: String, c: SigPal, rows: List<Pair<String, String>>) {
    Text(title, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = c.sub, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
    for ((k, v) in rows) {
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
            Text(k, fontSize = 13.sp, color = c.sub, modifier = Modifier.weight(0.42f))
            Text(v, fontSize = 13.sp, modifier = Modifier.weight(0.58f))
        }
    }
}

/** 縦につないだ機器の図。info(i) は、i 番目の区間をタップしたときに出す文(2 行目から)。start = 初めから開いておく区間(-1 = なし) */
@Composable
internal fun Diagram(
    path: SignalPath.Path, stages: List<StageText>, offNames: List<String>, icon: (Stage) -> ImageVector, c: SigPal, playing: Boolean, start: Int = -1, info: (Int) -> List<String>,
) {
    // 大きな文字の設定では、間も広げる(名前と説明が切れないように)
    val fs = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
    val step = 64.dp * fs
    val top = 24.dp * fs
    val nameH = 36.dp * fs
    val n = path.nodes.size
    val x = 22.dp
    var picked by remember(path.nodes.size) { mutableIntStateOf(start) }
    val ctx = LocalContext.current
    // 音の粒は、再生中だけ流す。端末や Liquid Glass で動きを減らしているときは出さない
    val still = com.uyatame.ucrt.glass.LocalGlass.current.still || remember {
        runCatching { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f) == 0f
    }
    val run = if (playing && !still) {
        rememberInfiniteTransition(label = "grain").animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "grain")
    } else null
    // 「バイパス」の箱は、音を変える段(無ければデコード)の横に出す
    val anchor = path.nodes.indexOfLast { it.stage == Stage.DAR }.takeIf { it >= 0 } ?: path.nodes.indexOfLast { it.dsp }.takeIf { it >= 0 } ?: 1.coerceAtMost(n - 1)
    val offW = 82.dp * fs.coerceAtMost(1.3f)
    val hasOff = path.bypassed.isNotEmpty()
    BoxWithConstraints(Modifier.fillMaxWidth().height(top * 2 + step * (n - 1))) {
        val w = maxWidth
        Canvas(Modifier.fillMaxSize()) {
            val cx = x.toPx()
            val r = 20.dp.toPx()
            for (i in 0 until n - 1) {
                val y0 = (top + step * i).toPx() + r + 1.dp.toPx()
                val y1 = (top + step * (i + 1)).toPx() - r - 1.dp.toPx()
                val l = path.links[i]
                val col = c.tone(l.fmt?.tone ?: Tone.UNKNOWN)
                drawLine(
                    col, Offset(cx, y0), Offset(cx, y1), 3.dp.toPx(), StrokeCap.Round,
                    if (l.converted) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())) else null,
                )
                if (run != null) {
                    val p = (run.value + if (i % 2 == 1) 0.5f else 0f) % 1f
                    val a = (minOf(p, 1f - p) / 0.15f).coerceIn(0f, 1f)
                    drawCircle(col.copy(alpha = col.alpha * a), 4.dp.toPx(), Offset(cx, y0 + (y1 - y0) * p))
                }
            }
            if (hasOff) {
                val y = (top + step * anchor).toPx()
                drawLine(
                    c.off, Offset((w - offW - 28.dp).toPx(), y), Offset((w - offW).toPx(), y), 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())),
                )
            }
        }
        // ---- 区間の札(タップで詳しく) ----
        for (i in 0 until n - 1) {
            val l = path.links[i]
            val label = l.fmt?.pill?.ifEmpty { null } ?: S(R.string.sig_unknown)
            Box(
                Modifier.offset(0.dp, top + step * i + step / 2 - 16.dp * fs).size((150.dp * fs).coerceAtMost(if (hasOff) w - offW - 6.dp else w), 32.dp * fs)
                    .clickable(remember { MutableInteractionSource() }, null) { picked = if (picked == i) -1 else i }
                    .semantics { contentDescription = "${stages[i].name} → ${stages[i + 1].name}: $label" },
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    label, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = c.tone(l.fmt?.tone ?: Tone.UNKNOWN).let { if (l.fmt == null) c.sub else it },
                    modifier = Modifier.padding(start = x + 12.dp).clip(CircleShape).background(c.pill)
                        .border(1.dp, if (picked == i) c.tone(l.fmt?.tone ?: Tone.UNKNOWN) else c.ring.copy(alpha = c.ring.alpha * 0.6f), CircleShape)
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
        }
        // ---- 機器 ----
        for (i in 0 until n) {
            val node = path.nodes[i]
            val y = top + step * i
            Box(
                Modifier.offset(x - 20.dp, y - 20.dp).size(40.dp).clip(CircleShape).background(c.node)
                    .border(if (node.dsp) 2.dp else 1.dp, if (node.dsp) c.blue else c.ring, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(icon(node.stage), null, Modifier.size(20.dp)) }
            val last = i == n - 1
            val room = (if (hasOff && i == anchor) w - offW - 34.dp - 52.dp else w - 52.dp).coerceAtLeast(40.dp)
            Column(Modifier.offset(52.dp, y - nameH / 2).width(room).height(nameH), verticalArrangement = Arrangement.Center) {
                Text(stages[i].name, fontSize = if (last) 13.sp else 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (stages[i].sub.isNotEmpty()) Text(stages[i].sub, fontSize = 10.sp, lineHeight = 14.sp, color = c.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // ---- バイパスした処理 ----
        if (hasOff) {
            Column(
                Modifier.offset(w - offW, top + step * anchor - 26.dp * fs).size(offW, 52.dp * fs)
                    .drawBehind {
                        drawRoundRect(
                            c.off, cornerRadius = CornerRadius(12.dp.toPx()),
                            style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))),
                        )
                    }
                    .semantics(mergeDescendants = true) { contentDescription = S(R.string.sig_bypass) + ": " + offNames.joinToString(", ") },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (st in path.bypassed) Icon(icon(st), null, Modifier.size(16.dp), tint = c.off) }
                Spacer(Modifier.height(4.dp))
                Text(S(R.string.sig_bypass), fontSize = 10.sp, lineHeight = 13.sp, color = c.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // ---- 区間の詳細(吹き出し) ----
        val i = picked
        if (i in 0 until n - 1) {
            val shape = RoundedCornerShape(12.dp)
            Column(
                // 札の下に出す。下に入りきらなければ札の上へ出し、どちらにしても図からはみ出さないようにする
                Modifier.layout { m, k ->
                    val b = m.measure(k.copy(minWidth = 0, minHeight = 0, maxWidth = (w - 76.dp).roundToPx().coerceAtLeast(0)))
                    val mid = (top + step * i + step / 2).roundToPx()
                    val gap = 16.dp.roundToPx()
                    val y = if (mid + gap + b.height <= k.maxHeight) mid + gap else mid - gap - b.height
                    layout(k.maxWidth, k.maxHeight) { b.place(72.dp.roundToPx(), y.coerceIn(0, (k.maxHeight - b.height).coerceAtLeast(0))) }
                }
                    .clip(shape).background(if (c.dark) Color(0xFF2E3034) else Color.White).border(1.dp, c.tone(path.links[i].fmt?.tone ?: Tone.UNKNOWN), shape)
                    .clickable(remember { MutableInteractionSource() }, null) { picked = -1 }.padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text("${stages[i].name} → ${stages[i + 1].name}", fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                for (t in info(i)) Text(t, fontSize = 11.sp, lineHeight = 15.sp, color = c.sub, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
