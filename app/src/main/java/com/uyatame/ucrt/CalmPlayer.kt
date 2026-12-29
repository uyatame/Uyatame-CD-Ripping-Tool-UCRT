package com.uyatame.ucrt

import androidx.compose.ui.graphics.graphicsLayer
import com.uyatame.ucrt.glass.lensThumb
import com.uyatame.ucrt.glass.onGlassChip
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.fluent.DropdownMenu
import com.uyatame.ucrt.fluent.DropdownMenuItem
import com.uyatame.ucrt.fluent.FluentIcons
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.HorizontalDivider
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.IconButton
import com.uyatame.ucrt.fluent.Text
import com.uyatame.ucrt.fluent.TextButton
import com.uyatame.ucrt.glass.artPlace
import com.uyatame.ucrt.player.AudioEngine
import com.uyatame.ucrt.player.AudioInfo
import com.uyatame.ucrt.player.Lyrics
import com.uyatame.ucrt.player.OutputKind
import com.uyatame.ucrt.player.PlayItem
import com.uyatame.ucrt.player.PlayerController
import kotlinx.coroutines.delay

// =====================================================================
// Calm の再生画面(ZX900・WM1AM3/WM1ZM3 型)。
// 上の帯: 左に音質表示 2 行、右に 出力先・音量・閉じる・その他。その下にページの点。
// ジャケット → 曲名(左に音質チェック、右にお気に入り)→ 時間 → シークバー → 暗い操作の帯 → 歌詞・メーター・再生リストの行。
// 地はジャケットの基調色を暗くした色で、一時停止中は黒に寄せる。文字は白、金はハイレゾとビットパーフェクトだけ
// =====================================================================

/**
 * 再生画面の文字と部品の色。アンビエント・ジャケットの背景と、暗いテーマの和紙・なしでは白の文字(dark)、
 * 明るいテーマの和紙・なしでは墨の文字(light)
 */
internal class CalmPal(
    val text: Color, val sub: Color, val gold: Color, val red: Color,
    /** 操作の帯の面 */
    val band: Color,
    /** 前・次の枠 */
    val skipRing: Color,
    /** 再生ボタンの塗り(null なら枠だけ)とアイコン */
    val playFill: Color?, val playIcon: Color,
    /** 「入」の丸いボタンの上のアイコン */
    val onFill: Color,
    val dark: Boolean,
) {
    companion object {
        val Dark = CalmPal(
            Color.White, Color(0xFFC4C2BE), Color(0xFFD8B460), Color(0xFFE07B70), Color.Black.copy(alpha = 0.28f),
            Color.White.copy(alpha = 0.45f), null, Color.White, Color(0xFF121314), true,
        )
        val Light = CalmPal(
            Color(0xFF1E1F22), Color(0xFF5D5F64), Color(0xFF7E5F16), Color(0xFFB3453A), Color(0xFFE9E7E3),
            Color(0xFF1E1F22).copy(alpha = 0.45f), Color(0xFF1E1F22), Color(0xFFF3F2EF), Color(0xFFF3F2EF), false,
        )
    }
}

internal val LocalCalmPal = androidx.compose.runtime.staticCompositionLocalOf { CalmPal.Dark }

/** 今の再生画面の色(LocalCalmPal から読む) */
internal object CalmInk {
    val Text: Color @Composable get() = LocalCalmPal.current.text
    val Sub: Color @Composable get() = LocalCalmPal.current.sub
    val Gold: Color @Composable get() = LocalCalmPal.current.gold
    val Red: Color @Composable get() = LocalCalmPal.current.red
    val Paused = Color(0xFF121314)
    val NoArt = Color(0xFF2A2B2D)
}

@Composable
internal fun calmPlayerColors(): PlayerColors {
    val p = LocalCalmPal.current
    return PlayerColors(p.text, p.sub, p.text, p.dark, p.text.copy(alpha = 0.12f))
}

/**
 * アンビエントの地の色: ジャケットの基調色の明るさが上限(相対輝度 0.065)を超えるときだけ暗くする
 * (一定の割合で暗くすると、明るいジャケットで金の文字が読みにくくなるため。上限で止めると白は約 9:1、金は 4.6:1 以上)
 */
internal fun calmGround(tint: Color): Color {
    var c = Color(tint.red, tint.green, tint.blue)
    var i = 0
    while (c.luminance() > 0.065f && i < 40) {
        c = Color(c.red * 0.93f, c.green * 0.93f, c.blue * 0.93f)
        i++
    }
    return c
}

/** 下の方を少し暗くした色 */
private fun deeper(c: Color) = Color(c.red * 0.78f, c.green * 0.78f, c.blue * 0.78f)

/**
 * 再生画面の背景(設定: 0 = アンビエント、1 = 和紙、2 = ジャケット、3 = なし)。
 * アンビエントとジャケットは、一時停止中に 0.5 秒で黒に寄せる。和紙・なしはテーマの明暗に従う
 */
@Composable
internal fun CalmBackground(mode: Int, tint: Color, art: ImageBitmap?, playing: Boolean) {
    val ground = if (art == null) CalmInk.NoArt else calmGround(tint)
    val top by animateColorAsState(if (!playing) CalmInk.Paused else ground, tween(if (playing) 300 else 500), label = "ground")
    val bottom by animateColorAsState(if (!playing) CalmInk.Paused else deeper(ground), tween(if (playing) 300 else 500), label = "ground2")
    when (mode) {
        1 -> {
            val sch = FluentTheme.colors
            WashiBackground(art, sch.background1, sch.background1.luminance() < 0.5f, Modifier.fillMaxSize())
        }
        2 -> Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(top, bottom)))) {
            if (art != null) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val w = maxWidth
                    androidx.compose.foundation.Image(
                        art, null, Modifier.fillMaxWidth().height(w),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    )
                    // 上は暗い幕(白の文字が読めるように)、下は地の色に溶かす
                    Box(
                        Modifier.fillMaxWidth().height(w).background(
                            Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.45f), 0.35f to Color.Black.copy(alpha = 0.25f),
                                0.7f to top.copy(alpha = 0.6f), 1f to top,
                            ),
                        ),
                    )
                }
            }
            val dim by androidx.compose.animation.core.animateFloatAsState(if (playing) 0f else 0.45f, tween(500), label = "dim")
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
        }
        3 -> Box(Modifier.fillMaxSize().background(FluentTheme.colors.background1))
        else -> Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(top, bottom))))
    }
}

/**
 * Liquid Glass の再生画面の背景。設定は Calm と同じ 4 つ(0 = アンビエントは、ジャケットをぼかしたもの)。
 * 返り値は、この上のガラスに透ける画像(まだ無ければ null)。paused: 一時停止の黒寄せ(0..1。和紙・なしは寄せない)
 */
@Composable
internal fun rememberGlassPage(mode: Int, tint: Color, art: ImageBitmap?, size: androidx.compose.ui.unit.IntSize, paused: Float): com.uyatame.ucrt.glass.ArtBackdrop? {
    val ground = if (art == null) CalmInk.NoArt else calmGround(tint)
    val bd = if (mode == 0) com.uyatame.ucrt.glass.rememberArtBackdrop(art)
    else com.uyatame.ucrt.glass.rememberPageBackdrop(mode, art, size, FluentTheme.colors.background1, ground, deeper(ground))
    androidx.compose.runtime.SideEffect { bd?.dim = if (mode == 1 || mode == 3) 0f else paused }
    return bd
}

/** rememberGlassPage の背景を描く */
@Composable
internal fun GlassPageBackground(mode: Int, tint: Color, art: ImageBitmap?, playing: Boolean, bd: com.uyatame.ucrt.glass.ArtBackdrop?, paused: Float) {
    when {
        mode == 0 && bd != null -> com.uyatame.ucrt.glass.ArtBlurBackground(bd, Modifier.fillMaxSize())
        mode == 0 -> CalmBackground(0, tint, art, playing)
        else -> Box(Modifier.fillMaxSize().then(if (bd != null) Modifier.artPlace(bd) else Modifier)) {
            // 一時停止の黒寄せは、ガラスに透ける画像とそろうように、上から同じ濃さで掛ける
            CalmBackground(mode, tint, art, playing = true)
            if (mode == 2) Box(Modifier.fillMaxSize().drawBehind { if (paused > 0f) drawRect(Color.Black.copy(alpha = paused * 0.45f)) })
        }
    }
}

/** 背景の設定とテーマの明暗に合う、再生画面の色 */
@Composable
internal fun calmPalFor(mode: Int): CalmPal =
    if ((mode == 1 || mode == 3) && FluentTheme.colors.background1.luminance() >= 0.5f) CalmPal.Light else CalmPal.Dark

/** ハイレゾの小さな印(金の枠と金の文字) */
@Composable
internal fun HrMark() {
    // ガラスの上では、金の文字をガラスに直接置かず、面の色の小さな下地に乗せる
    val g = com.uyatame.ucrt.glass.LocalOnGlass.current
    Text(
        "HR", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = CalmInk.Gold, maxLines = 1,
        modifier = Modifier.onGlassChip(g, LocalCalmPal.current.dark)
            .border(1.2.dp, CalmInk.Gold, RoundedCornerShape(3.dp)).padding(horizontal = 3.dp),
    )
}

/**
 * 左上の音質表示。1 行目は形式(ハイレゾなら HR の印)、2 行目は状態 → 出力先、UCRT で取り込んだ曲なら 3 行目に照合の結果。
 * タップでシグナルパス、3 行目はタップで取り込みログ。入りきらない行だけ横に流す。
 * 金は「音源のまま出せている」とき(ビットパーフェクト・ネイティブ DSD・DoP)だけ。注意があれば赤い印を前に付ける
 */
@Composable
private fun CalmQuality(detail: AudioInfo.Detail?, s: AppSettings, modifier: Modifier, rip: com.uyatame.ucrt.player.RipStatus?, onRip: () -> Unit, onPath: () -> Unit) {
    val cast = com.uyatame.ucrt.player.cast.CastManager.connected
    val air = com.uyatame.ucrt.airplay.AirPlaySendBridge.connected
    val status = AudioEngine.outputStatus
    val dar = AudioEngine.darInfo.lineSequence().firstOrNull().orEmpty()
    val warn = AudioEngine.darWarn
    val nativeDsd = S(R.string.native_dsd)
    val (head, gold) = when {
        cast != null || air != null -> S(R.string.cast_title) to false
        dar.isNotEmpty() && PlayerShow.DAR !in PlayerShow.parseHidden(s.playerHide) -> dar to false
        AudioEngine.bitPerfectActive -> when {
            status.endsWith("· DoP") -> "DoP"
            status.endsWith(nativeDsd) -> nativeDsd
            else -> S(R.string.player_bitperfect)
        } to true
        s.sourceDirect -> S(R.string.player_source_direct) to false
        s.eqEnabled -> S(R.string.player_eq, eqPresetName(s) ?: S(R.string.custom)) to false
        else -> null to false
    }
    val device = cast?.name ?: air?.let { S(R.string.cast_title) } ?: AudioEngine.output?.name ?: S(R.string.output)
    val line2 = buildAnnotatedString {
        // 注意(DSD を最大音量で出しているなど): 赤い印と、文字は白のまま(地の上で赤の文字は読みにくいため)
        if (warn.isNotEmpty()) {
            withStyle(SpanStyle(color = CalmInk.Red)) { append("● ") }
            withStyle(SpanStyle(color = CalmInk.Text)) { append(warn.lineSequence().first()) }
            withStyle(SpanStyle(color = CalmInk.Sub)) { append(" → ") }
        } else if (head != null) {
            withStyle(SpanStyle(color = if (gold) CalmInk.Gold else CalmInk.Sub, fontWeight = if (gold) FontWeight.Bold else FontWeight.Normal)) { append(head) }
            withStyle(SpanStyle(color = CalmInk.Sub)) { append(" → ") }
        }
        withStyle(SpanStyle(color = CalmInk.Sub)) { append(device) }
    }
    // 再生画面に出すもの(設定 > 再生画面): 形式・状態(チップ)・DAR の中身を出さないこともできる
    val hide = PlayerShow.parseHidden(s.playerHide)
    val onGlass = com.uyatame.ucrt.glass.LocalOnGlass.current
    val shape = RoundedCornerShape(8.dp)
    // 押せることが分かるように、細い枠を付ける(Liquid Glass では、ガラスの板がその役目をする)
    // (ロック画面では、読み上げの操作からもシートを開けないようにする)
    val lock = LocalLockMode.current
    val edge = if (com.uyatame.ucrt.glass.LocalGlass.current.on || lock) Modifier else Modifier.border(1.dp, CalmInk.Text.copy(alpha = 0.16f), shape)
    // (流れている間、ほかの部品まで描き直さないように、専用のレイヤーに描く)
    val flow = Modifier.graphicsLayer {}.basicMarquee(
        iterations = Int.MAX_VALUE, initialDelayMillis = 1500, repeatDelayMillis = 1500,
        spacing = androidx.compose.foundation.MarqueeSpacing(40.dp), velocity = 24.dp,
    )
    Column(
        modifier.clip(shape).then(edge).clickable(enabled = !lock, onClickLabel = S(R.string.sig_title), onClick = onPath).padding(horizontal = 8.dp, vertical = 2.dp)
            .semantics { contentDescription = listOfNotNull(detail?.text, head, device, warn.ifEmpty { null }).joinToString(", ") },
    ) {
        if (PlayerShow.FORMAT !in hide) Row(flow, verticalAlignment = Alignment.CenterVertically) {
            Text(
                detail?.text ?: " ", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = CalmInk.Text,
                maxLines = 1, softWrap = false,
            )
            if (detail?.hiRes == true) {
                Spacer(Modifier.width(6.dp))
                HrMark()
            }
        }
        if (PlayerShow.CHIPS !in hide) {
            if (onGlass && (warn.isNotEmpty() || (head != null && gold))) {
                // ガラスの上: 金(ビットパーフェクトなど)と赤(注意)の文字は、面の色の小さな下地に乗せる
                Row(flow, verticalAlignment = Alignment.CenterVertically) {
                    val chip = Modifier.onGlassChip(true, LocalCalmPal.current.dark).padding(horizontal = 4.dp)
                    if (warn.isNotEmpty()) {
                        Text(
                            buildAnnotatedString {
                                withStyle(SpanStyle(color = CalmInk.Red)) { append("● ") }
                                withStyle(SpanStyle(color = CalmInk.Text)) { append(warn.lineSequence().first()) }
                            },
                            fontSize = 12.sp, maxLines = 1, softWrap = false, modifier = chip,
                        )
                    } else {
                        Text(head.orEmpty(), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = CalmInk.Gold, maxLines = 1, modifier = chip)
                    }
                    Text(" → $device", fontSize = 12.sp, color = CalmInk.Sub, maxLines = 1, softWrap = false)
                }
            } else {
                Text(line2, fontSize = 12.sp, maxLines = 1, softWrap = false, modifier = flow)
            }
        }
        if (rip != null) {
            val color = when (rip.result.verdict) {
                com.uyatame.ucrt.rip.RipLogReader.Verdict.GOOD -> CalmInk.Gold
                com.uyatame.ucrt.rip.RipLogReader.Verdict.BAD -> CalmInk.Red
                com.uyatame.ucrt.rip.RipLogReader.Verdict.UNKNOWN -> CalmInk.Sub
            }
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = color)) { append("● ") }
                    append(ripStatusText(rip.result))
                },
                fontSize = 11.sp, color = CalmInk.Sub, maxLines = 1, softWrap = false,
                modifier = Modifier.fillMaxWidth().clickable(enabled = !lock, onClickLabel = S(R.string.rip_log_title), onClick = onRip).padding(vertical = 2.dp).then(flow),
            )
        }
    }
}

/** 上の帯(高さ 48): 左に音質表示、右に 出力先・音量・閉じる・その他(…)。ロック画面では右のボタンを隠す(場所は空けたまま) */
@Composable
internal fun CalmTopBar(
    detail: AudioInfo.Detail?,
    s: AppSettings,
    lock: Boolean,
    inPane: Boolean,
    rip: com.uyatame.ucrt.player.RipStatus?,
    onRip: () -> Unit,
    onPath: () -> Unit,
    onOutput: () -> Unit,
    onVolume: () -> Unit,
    onClose: () -> Unit,
    menu: @Composable (close: () -> Unit) -> Unit,
) {
    // キャストのボタンは再生中のページの下の行にある。使う機能でキャストをオフにしていて出ないときだけ、出力の印で接続中を示す
    val castBelow = s.featureOn(Features.CAST)
    if (com.uyatame.ucrt.glass.LocalGlass.current.on) {
        // Liquid Glass: 左に音質の板(48dp)、右に 2 本のピル(出力と音量 / 閉じると「…」)。キャストは下の行
        val dark = LocalCalmPal.current.dark
        val casting = com.uyatame.ucrt.player.cast.CastManager.connected != null || com.uyatame.ucrt.airplay.AirPlaySendBridge.connected != null
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // ロック画面では、ガラスは操作の板 1 枚だけ(音質は地に直接)
            if (lock) CalmQuality(detail, s, Modifier.weight(1f), rip, onRip, onPath)
            else Box(Modifier.weight(1f)) {
                com.uyatame.ucrt.glass.GlassSurface(Modifier.heightIn(min = 48.dp), 24.dp, com.uyatame.ucrt.glass.GlassKind.Clear, dark = dark, press = true) {
                    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) { CalmQuality(detail, s, Modifier.padding(horizontal = 8.dp, vertical = if (rip != null) 5.dp else 0.dp), rip, onRip, onPath) }
                }
            }
            if (!lock) {
                val clear = com.uyatame.ucrt.glass.GlassKind.Clear
                if (s.playerTopButtons) com.uyatame.ucrt.glass.GlassPill(kind = clear, dark = dark, adaptive = false) {
                    IconButton(onOutput, Modifier.size(44.dp)) {
                        Icon(if (casting && !castBelow) AppIcons.CastConnected else outputIcon(AudioEngine.output?.kind ?: OutputKind.Auto), S(R.string.output), Modifier.size(22.dp))
                    }
                    IconButton(onVolume, Modifier.size(44.dp)) { Icon(AppIcons.Volume, S(R.string.volume), Modifier.size(22.dp)) }
                }
                com.uyatame.ucrt.glass.GlassPill(kind = clear, dark = dark, adaptive = false) {
                    if (!inPane) IconButton(onClose, Modifier.size(44.dp)) { Icon(FluentIcons.ChevronDown, S(R.string.close), Modifier.size(24.dp)) }
                    var open by remember { mutableStateOf(false) }
                    Box {
                        IconButton({ open = true }, Modifier.size(44.dp)) { Icon(FluentIcons.MoreVertical, S(R.string.more_options), Modifier.size(22.dp)) }
                        DropdownMenu(open, { open = false }) { menu { open = false } }
                    }
                }
            }
        }
        return
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { CalmQuality(detail, s, Modifier, rip, onRip, onPath) }
        Row(Modifier.alpha(if (lock) 0f else 1f), verticalAlignment = Alignment.CenterVertically) {
            val casting = com.uyatame.ucrt.player.cast.CastManager.connected != null || com.uyatame.ucrt.airplay.AirPlaySendBridge.connected != null
            if (s.playerTopButtons) IconButton(onOutput, Modifier.size(44.dp), enabled = !lock) {
                Icon(
                    if (casting && !castBelow) AppIcons.CastConnected else outputIcon(AudioEngine.output?.kind ?: OutputKind.Auto),
                    S(R.string.output), Modifier.size(22.dp), tint = CalmInk.Text,
                )
            }
            if (s.playerTopButtons) IconButton(onVolume, Modifier.size(44.dp), enabled = !lock) { Icon(AppIcons.Volume, S(R.string.volume), Modifier.size(22.dp), tint = CalmInk.Text) }
            if (!inPane) {
                IconButton(onClose, Modifier.size(44.dp), enabled = !lock) { Icon(FluentIcons.ChevronDown, S(R.string.close), Modifier.size(24.dp), tint = CalmInk.Text) }
            }
            var open by remember { mutableStateOf(false) }
            Box {
                IconButton({ open = true }, Modifier.size(44.dp), enabled = !lock) {
                    Icon(FluentIcons.MoreVertical, S(R.string.more_options), Modifier.size(22.dp), tint = CalmInk.Text)
                }
                DropdownMenu(open, { open = false }) { menu { open = false } }
            }
        }
    }
}

/** ページの点(お気に入り|再生中|再生リスト)。今のページは幅 14、ほかは 6 */
@Composable
internal fun CalmPageDots(current: Int, onPage: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().height(12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        for (i in 0..2) {
            val w by animateDpAsState(if (i == current) 14.dp else 6.dp, tween(200), label = "dot")
            Box(
                Modifier.padding(horizontal = 3.dp).size(width = w, height = 6.dp).clip(CircleShape)
                    .background(if (i == current) CalmInk.Text else CalmInk.Text.copy(alpha = 0.4f))
                    .clickable(remember { MutableInteractionSource() }, null) { onPage(i) },
            )
        }
    }
}

/** 「…」の中身: この曲 / 再生 / 出力 / 終了 */
@Composable
internal fun CalmMenuItems(
    vm: MainViewModel,
    s: AppSettings,
    cur: PlayItem,
    close: () -> Unit,
    onTimer: () -> Unit,
    onSpeed: () -> Unit,
    onGuide: () -> Unit,
    onCast: () -> Unit,
    onStop: () -> Unit,
    onSound: () -> Unit = {},
    onPath: () -> Unit = {},
    onOutput: () -> Unit = {},
    onVolume: () -> Unit = {},
) {
    val lib = vm.libTrackOf(cur)
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // ---- この曲 ----
    if (lib != null && !com.uyatame.ucrt.library.Cue.isCue(lib.uri)) {
        DropdownMenuItem(text = { Text(S(R.string.lyrics_edit)) }, leadingIcon = { Icon(FluentIcons.Edit, null) }, onClick = { close(); vm.lyricsEditItem = cur })
    }
    DropdownMenuItem(text = { Text(S(R.string.song_details)) }, leadingIcon = { Icon(FluentIcons.Info, null) }, onClick = { close(); vm.infoItem = cur })
    if (lib != null) {
        // 曲情報の編集(この曲のアルバムの編集を開く)
        vm.albumKeyOf(lib.uri)?.let { k ->
            DropdownMenuItem(text = { Text(S(R.string.edit_track_info)) }, leadingIcon = { Icon(FluentIcons.Edit, null) }, onClick = { close(); vm.openRoute("edit:$k\n${lib.uri}") })
        }
        vm.albumKeyOf(lib.uri)?.let { k ->
            DropdownMenuItem(text = { Text(S(R.string.go_to_album)) }, leadingIcon = { Icon(AppIcons.Album, null) }, onClick = { close(); vm.openRoute("album:$k") })
        }
        DropdownMenuItem(text = { Text(S(R.string.go_to_artist)) }, leadingIcon = { Icon(FluentIcons.Person, null) }, onClick = { close(); vm.openRoute("artist:" + artistOf(lib)) })
        DropdownMenuItem(text = { Text(S(R.string.add_to_playlist_2)) }, leadingIcon = { Icon(AppIcons.PlaylistAdd, null) }, onClick = { close(); vm.playlistPick = listOf(lib.uri) })
        DropdownMenuItem(
            text = { Text(S(R.string.select_multiple_add_to_playlist)) }, leadingIcon = { Icon(FluentIcons.CheckmarkCircle, null) },
            onClick = { close(); vm.startSelection(lib.uri) },
        )
        val check = vm.store.isCheck(lib.uri)
        DropdownMenuItem(
            text = { Text(if (check) S(R.string.remove_from_sound_check) else S(R.string.add_to_sound_check)) },
            leadingIcon = { Icon(AppIcons.Headphones, null) }, onClick = { close(); vm.toggleCheck(lib.uri) },
        )
    }
    HorizontalDivider()
    // ---- 再生 ----
    DropdownMenuItem(text = { Text(S(R.string.sleep_timer)) }, leadingIcon = { Icon(AppIcons.Timer, null) }, onClick = { close(); onTimer() })
    DropdownMenuItem(
        text = { Text(S(R.string.play_speed)) }, leadingIcon = { Icon(FluentIcons.Speed, null) },
        trailingIcon = { Text(speedLabel(s.playSpeed), style = FluentTheme.typography.caption1) },
        onClick = { close(); onSpeed() },
    )
    DropdownMenuItem(text = { Text(S(R.string.sound_settings)) }, leadingIcon = { Icon(AppIcons.Tune, null) }, onClick = { close(); onSound() })
    // 音質表示を両方とも隠していると、タップする所が無いので、ここから開けるようにする
    if (PlayerShow.parseHidden(s.playerHide).let { PlayerShow.FORMAT in it && PlayerShow.CHIPS in it }) {
        DropdownMenuItem(text = { Text(S(R.string.sig_title)) }, leadingIcon = { Icon(AppIcons.Upsample, null) }, onClick = { close(); onPath() })
    }
    DropdownMenuItem(text = { Text(S(R.string.player_screen_settings)) }, leadingIcon = { Icon(FluentIcons.Settings, null) }, onClick = { close(); vm.settingsPageRequest = 9 })
    DropdownMenuItem(text = { Text(S(R.string.gesture_guide)) }, leadingIcon = { Icon(FluentIcons.Info, null) }, onClick = { close(); onGuide() })
    DropdownMenuItem(text = { Text(S(R.string.stop_playback)) }, leadingIcon = { Icon(FluentIcons.Dismiss, null) }, onClick = { close(); onStop() })
    // ---- 出力 ----
    val casting = com.uyatame.ucrt.player.cast.CastManager.connected != null || com.uyatame.ucrt.airplay.AirPlaySendBridge.connected != null
    if (!s.playerTopButtons || s.featureOn(Features.CAST) || casting || vm.usbDacPresent) HorizontalDivider()
    // 上の帯のボタンを消しているときは、ここから出力先と音量を開く
    if (!s.playerTopButtons) {
        DropdownMenuItem(
            text = { Text(S(R.string.output)) }, leadingIcon = { Icon(outputIcon(AudioEngine.output?.kind ?: OutputKind.Auto), null) }, onClick = { close(); onOutput() },
        )
        DropdownMenuItem(text = { Text(S(R.string.volume)) }, leadingIcon = { Icon(AppIcons.Volume, null) }, onClick = { close(); onVolume() })
    }
    if (s.featureOn(Features.CAST) || casting) {
        DropdownMenuItem(text = { Text(S(R.string.cast_title)) }, leadingIcon = { Icon(AppIcons.Cast, null) }, onClick = { close(); onCast() })
    }
    if (vm.usbDacPresent) {
        DropdownMenuItem(text = { Text(S(R.string.disconnect_usb_dac)) }, leadingIcon = { Icon(AppIcons.Usb, null) }, onClick = { close(); vm.disconnectUsbDac() })
    }
    HorizontalDivider()
    // ---- 終了 ----
    DropdownMenuItem(
        text = { Text(S(R.string.quit_app)) }, leadingIcon = { Icon(FluentIcons.SignOut, null) },
        onClick = { close(); vm.quitApp { ctx.findActivity()?.finishAndRemoveTask() } },
    )
}

/** 丸い枠のボタン(再生 72・枠 2、前後 52・枠 1.5) */
@Composable
private fun RingButton(size: Dp, ring: Dp, primary: Boolean, desc: String, icon: androidx.compose.ui.graphics.vector.ImageVector, iconSize: Dp, modifier: Modifier, onClick: () -> Unit) {
    val pal = LocalCalmPal.current
    // 再生は白い枠の円(明るい背景では墨の塗り)、前・次は細い枠の円
    if (com.uyatame.ucrt.glass.LocalGlass.current.on) {
        // Liquid Glass: 枠の無いアイコンだけ(ガラスの上に面や輪を重ねない)
        Box(
            modifier.size(size).clip(CircleShape).clickable(remember { MutableInteractionSource() }, null, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, desc, Modifier.size(iconSize * 1.25f), tint = pal.text) }
        return
    }
    val fill = if (primary) pal.playFill else null
    Box(
        modifier.size(size)
            .clip(CircleShape).background(fill ?: Color.Transparent)
            .border(ring, if (primary) pal.text else pal.skipRing, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, Modifier.size(iconSize), tint = if (fill != null) pal.playIcon else pal.text) }
}

/** シャッフル・リピート(オンは白と下に点、オフは副の色) */
@Composable
private fun ToggleButton(on: Boolean, desc: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, desc, Modifier.size(22.dp), tint = if (on) CalmInk.Text else CalmInk.Sub)
        if (on) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 7.dp).size(4.dp).clip(CircleShape).background(CalmInk.Text))
    }
}

/** 帯の下の行の丸いボタン(44)。on なら白い円の上に暗いアイコン */
@Composable
private fun RowButton(on: Boolean, dim: Boolean, desc: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    if (com.uyatame.ucrt.glass.LocalGlass.current.on) {
        // Liquid Glass: 44dp の丸いガラス(入のときは文字の色で塗る)
        com.uyatame.ucrt.glass.GlassSurface(modifier.size(44.dp), 22.dp, com.uyatame.ucrt.glass.GlassKind.Clear, dark = LocalCalmPal.current.dark, press = true) {
            Box(
                Modifier.fillMaxSize().background(if (on) CalmInk.Text else Color.Transparent)
                    .clickable(remember { MutableInteractionSource() }, null, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, desc, Modifier.size(22.dp), tint = if (on) LocalCalmPal.current.onFill else if (dim) CalmInk.Text.copy(alpha = 0.5f) else CalmInk.Text)
            }
        }
        return
    }
    Box(
        modifier.size(44.dp).clip(CircleShape).background(if (on) CalmInk.Text else Color.Transparent).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, Modifier.size(22.dp), tint = if (on) LocalCalmPal.current.onFill else if (dim) CalmInk.Text.copy(alpha = 0.4f) else CalmInk.Text)
    }
}

/** 帯の下の小さな札(タイマー・速度) */
@Composable
private fun SmallTag(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text, fontSize = 12.sp, color = CalmInk.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(horizontal = 2.dp).clip(CircleShape).border(1.dp, CalmInk.Text.copy(alpha = 0.3f), CircleShape)
            .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

/**
 * 時間の行(左に経過、中央に曲番号、右に曲の長さ。右をタップで残り時間に切り替え)とシークバー(線 4、つまみ 12、押している間は 20)。
 * 再生位置を読むのはここだけ(0.25 秒ごとの描き直しを、この部分だけにする)
 */
@Composable
private fun CalmSeek(
    p: PlayerController,
    seeking: Float?,
    remain: Boolean,
    count: String?,
    onToggleRemain: () -> Unit,
    onSeeking: (Float) -> Unit,
    onDone: () -> Unit,
) {
    val live = p.durationMs <= 0
    val dur = p.durationMs.coerceAtLeast(1)
    val frac = if (live) 0f else seeking ?: (p.positionMs.toFloat() / dur).coerceIn(0f, 1f)
    val timeStyle = TextStyle(fontSize = 12.sp, fontFeatureSettings = "tnum")
    // (時刻とバーは 0.25 秒ごとに変わるので、専用のレイヤーに描いて、ほかの部品まで描き直さないようにする)
    Row(Modifier.fillMaxWidth().heightIn(min = 16.dp).graphicsLayer {}, verticalAlignment = Alignment.CenterVertically) {
        Text(fmtMs(if (live) p.positionMs else (frac * dur).toLong()), style = timeStyle, color = CalmInk.Sub, modifier = Modifier.weight(1f))
        Text(count.orEmpty(), style = timeStyle, color = CalmInk.Sub)
        Text(
            when {
                live -> S(R.string.player_live)
                remain -> "-" + fmtMs(((1f - frac) * dur).toLong().coerceAtLeast(0))
                else -> fmtMs(dur)
            },
            style = timeStyle, color = CalmInk.Sub, textAlign = TextAlign.End,
            modifier = Modifier.weight(1f).clickable(enabled = !live, onClickLabel = S(R.string.player_time_toggle), onClick = onToggleRemain),
        )
    }
    Spacer(Modifier.height(10.dp))
    var pressed by remember { mutableStateOf(false) }
    var w by remember { mutableIntStateOf(1) }
    val seekNow by rememberUpdatedState(onSeeking)
    val doneNow by rememberUpdatedState(onDone)
    val thumb by animateDpAsState(if (pressed) 20.dp else 12.dp, tween(120), label = "thumb")
    val ink = CalmInk.Text
    val glass = com.uyatame.ucrt.glass.LocalGlass.current
    val lens by androidx.compose.animation.core.animateFloatAsState(if (pressed && glass.on) 1f else 0f, glass.motion(140), label = "seek-lens")
    val dark = LocalCalmPal.current.dark
    Box(
        Modifier.fillMaxWidth().height(32.dp).graphicsLayer {}.lockHotspot("seek").onSizeChanged { w = it.width.coerceAtLeast(1) }
            .pointerInput(live) {
                if (live) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    pressed = true
                    // (なぞっている途中で取り消されても、つまみと時刻が触ったままの状態で残らないように、必ず戻す)
                    try {
                        seekNow((down.position.x / w).coerceIn(0f, 1f))
                        while (true) {
                            val ev = awaitPointerEvent()
                            val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            seekNow((c.position.x / w).coerceIn(0f, 1f))
                            c.consume()
                        }
                    } finally {
                        pressed = false
                        doneNow()
                    }
                }
            }
            .drawBehind {
                val y = size.height / 2
                val r = if (glass.on) 6.dp.toPx() + 8.dp.toPx() * lens else thumb.toPx() / 2
                val x = (size.width * frac).coerceIn(r, (size.width - r).coerceAtLeast(r))
                val line = 4.dp.toPx()
                drawLine(ink.copy(alpha = 0.22f), Offset(0f, y), Offset(size.width, y), line, StrokeCap.Round)
                if (!live) {
                    drawLine(ink, Offset(0f, y), Offset(x, y), line, StrokeCap.Round)
                    // Liquid Glass: 触っている間だけ、つまみが 28dp のレンズになる
                    if (glass.on) lensThumb(Offset(x, y), 6.dp.toPx(), lens, ink, dark) {
                        drawLine(ink.copy(alpha = 0.22f), Offset(0f, y), Offset(size.width, y), line, StrokeCap.Round)
                        drawLine(if (dark) Color.White else ink, Offset(0f, y), Offset(x, y), line, StrokeCap.Round)
                    } else drawCircle(ink, r, Offset(x, y))
                }
            },
    )
}

/**
 * Calm の再生中のページ。ジャケット(またはメーター・歌詞)、曲名、時間とシークバー、操作の帯、帯の下の行。
 * 縦の並びの寸法は 390×844 を基準に、高さ 640 未満では余白を詰め、帯を 72(再生 60・前後 44)に下げる
 */
@Composable
internal fun CalmPlayerPage(
    vm: MainViewModel,
    s: AppSettings,
    cur: PlayItem,
    art: ImageBitmap?,
    lyrics: Lyrics?,
    /** 歌詞を読み終えたか */
    lyricsReady: Boolean,
    showLyrics: Boolean,
    col: PlayerColors,
    onToggleLyrics: () -> Unit,
    onClose: () -> Unit,
    onSound: () -> Unit,
    onTimer: () -> Unit,
    onQueue: () -> Unit,
    onSpeed: () -> Unit,
    /** キャスト(Chromecast・AirPlay の送信)を選ぶ。null ならボタンを出さない(使う機能でキャストをオフにしているとき) */
    onCast: (() -> Unit)? = null,
) {
    val p = vm.player
    val lockMode = LocalLockMode.current
    val closeNow by rememberUpdatedState(onClose)
    val soundNow by rememberUpdatedState(onSound)
    var drag by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(
        Modifier.fillMaxSize().pointerInput(lockMode) {
            if (lockMode) return@pointerInput
            // 下へスワイプで閉じる、上へスワイプで音質設定
            detectVerticalDragGestures(
                onDragEnd = {
                    if (drag > 80.dp.toPx()) closeNow() else if (drag < -80.dp.toPx()) soundNow()
                    drag = 0f
                },
                onDragCancel = { drag = 0f },
            ) { _, d -> drag += d }
        },
    ) {
        val compact = maxHeight < 640.dp
        val land = isLandscape()
        val glassOn = com.uyatame.ucrt.glass.LocalGlass.current.on
        val bandH = if (compact || land) 72.dp else if (glassOn) 84.dp else 88.dp
        // (幅の狭い画面でも、5 つのボタンが端で切れないように小さくする)
        val narrow = maxWidth < 360.dp
        val playSize = if (compact || land || narrow) 60.dp else 72.dp
        val skipSize = if (compact || land || narrow) 44.dp else 52.dp
        // 高さがとても足りない縦の画面では、下の帯のメーターを低くして、操作の行が下へはみ出さないようにする
        val lowMeter = !land && maxHeight < 430.dp
        var seeking by remember(cur.id) { mutableStateOf<Float?>(null) }
        val dur = p.durationMs.coerceAtLeast(1)
        val lib = vm.libTrackOf(cur)
        val hideInLock = Modifier.alpha(if (lockMode) 0f else 1f)
        val meterOn = s.spectrum
        val meterColor = if (s.spectrumColor == 0) CalmInk.Text else Color(s.spectrumColor)

        // ---- メーター ----
        // VU メーターは押すと針とバーを切り替える(設定の「VU メーターの見せ方」も変わる)。
        // ジャケットに重ねたときだけは切り替えない(押すとジャケットと同じく歌詞へ)
        // ジャケットに重ねるときは、下を暗くした上に描くので、色が「再生の画面に合わせる」なら白で描く
        // (明るい再生画面では文字の色が暗く、暗くした地の上で見えなくなるため)
        val overColor = if (s.spectrumColor == 0) Color.White else Color(s.spectrumColor)
        val vuC: @Composable (Int, Dp, ((Int) -> Unit)?, Color, Color) -> Unit = { style, h, onStyle, c, tc ->
            VuMeterView(
                style, s.vuMode, s.vuRefDb, s.vuRedDb, s.vuHold, s.spectrumRefreshMs, s.spectrumDelayMs,
                c, tc, h, onStyle = onStyle, face = s.vuFace,
            )
        }
        val vu: @Composable (Int, Dp, ((Int) -> Unit)?) -> Unit = { style, h, onStyle -> vuC(style, h, onStyle, meterColor, CalmInk.Sub) }
        // tappable が false なら押しても見せ方を変えない(ジャケットに重ねたときは、押すとジャケットと同じく歌詞へ)
        val specT: @Composable (Dp, Boolean) -> Unit = { h, tappable ->
            SpectrumView(
                s.spectrumStyle, s.spectrumVocal, s.spectrumRefreshMs, s.spectrumDelayMs, if (tappable) meterColor else overColor, h,
                onStyle = if (tappable) ({ vm.set(com.uyatame.ucrt.data.Keys.spectrumStyle, it) }) else null,
            )
        }
        val spec: @Composable (Dp) -> Unit = { h -> specT(h, true) }
        // VU メーターは、どこでも設定の「VU メーターの見せ方」(針・バー)どおり。押すと切り替える(設定も変わる)。
        // 高さは針なら needleH、バーなら barH(以前は場所ごとに針かバーが決まっていて、設定で変えられなかった)
        val toggleVu: (Int) -> Unit = { vm.set(com.uyatame.ucrt.data.Keys.vuStyle, it) }
        val vuS: @Composable (Dp, Dp) -> Unit = { needleH, barH -> vu(s.vuStyle, if (s.vuStyle == 1) barH else needleH, toggleVu) }
        val showSpec = s.meterShow != MeterShow.VU
        val showVu = s.meterShow != MeterShow.SPECTRUM
        // ジャケットと入れ替えたときの中身(出すものの設定どおり。両方なら上にスペクトラム、下に VU メーター(針・バーとも))
        val meterFull: @Composable () -> Unit = {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val h = maxHeight
                when (s.meterShow) {
                    MeterShow.VU -> vuS(h * 0.6f, 72.dp)
                    MeterShow.BOTH -> Column(verticalArrangement = Arrangement.Center) {
                        spec(if (s.vuStyle == 1) h * 0.55f else h * 0.45f)
                        Spacer(Modifier.height(16.dp))
                        vuS(h * 0.38f, 66.dp)
                    }
                    else -> spec(h * 0.7f)
                }
            }
        }
        // ジャケットの下に並べる中身(出すものの設定どおり。両方ならスペクトラムの下に VU メーター)
        val underCover: @Composable (Dp, Dp, Dp) -> Unit = { specH, needleH, barH ->
            if (showSpec) spec(specH)
            if (showSpec && showVu) Spacer(Modifier.height(6.dp))
            if (showVu) vuS(needleH, barH)
        }
        // ---- ジャケット(またはメーター・歌詞) ----
        val cover: @Composable (Modifier, (@Composable androidx.compose.foundation.layout.BoxScope.() -> Unit)?) -> Unit = { m, extra ->
            Box(m, contentAlignment = Alignment.Center) {
                SwipeCover(
                    art, compact,
                    overlay = seeking?.let { fmtMs((it * dur).toLong()) },
                    onPrev = { p.prev(fromSwipe = true) }, onNext = { p.next() }, onTap = onToggleLyrics,
                    corner = if (glassOn) 16.dp else 6.dp, extra = extra, hidden = s.playerHideArt,
                )
                if (lockMode) {
                    Box(
                        Modifier.size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center,
                    ) { Icon(FluentIcons.LockClosed, S(R.string.lock_locked), Modifier.size(32.dp), tint = Color.White) }
                }
            }
        }
        val artArea: @Composable (Modifier) -> Unit = { m ->
            Box(m, contentAlignment = Alignment.Center) {
                when {
                    showLyrics -> {
                        if (lyrics != null) {
                            LyricsView(lyrics, { p.positionMs }, col, Modifier.fillMaxSize(), s.lyricSubs != 0) { p.seek(it) }
                        } else {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                                Icon(AppIcons.Lyrics, null, Modifier.size(40.dp), tint = CalmInk.Sub)
                                Spacer(Modifier.height(12.dp))
                                Text(S(R.string.player_no_lyrics), style = FluentTheme.typography.body1Strong, color = CalmInk.Text)
                                Spacer(Modifier.height(6.dp))
                                Text(S(R.string.add_lrc_file_with_same), style = FluentTheme.typography.caption1, color = CalmInk.Sub, textAlign = TextAlign.Center)
                                TextButton(onToggleLyrics) { Text(S(R.string.back_to_artwork), color = CalmInk.Text) }
                            }
                        }
                    }
                    meterOn && s.meterPlace == 1 -> meterFull()
                    // ジャケットと並べる: 並べ方の設定どおり(横向きでも同じ。以前は横向きだと、いつもジャケットの下に針だった)
                    meterOn && s.meterPlace == 0 -> when (s.meterArrange) {
                        // ジャケットに重ねる: 下の方を暗くして針を重ねる
                        1 -> cover(Modifier.fillMaxSize()) {
                            BoxWithConstraints(Modifier.fillMaxSize()) {
                                val oh = maxHeight * 0.44f
                                Box(
                                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(oh)
                                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)))),
                                    contentAlignment = Alignment.BottomCenter,
                                ) {
                                    // (重ねたメーターは押しても切り替えない。押すとジャケットと同じく歌詞へ)
                                    Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                                        val vuH = if (s.vuStyle == 1) 48.dp.coerceAtMost(oh * 0.4f) else if (showSpec) oh * 0.5f else oh * 0.8f
                                        if (showSpec) specT(if (showVu) oh * 0.3f else oh * 0.6f, false)
                                        if (showSpec && showVu) Spacer(Modifier.height(4.dp))
                                        if (showVu) vuC(s.vuStyle, vuH, null, overColor, Color.White.copy(alpha = 0.7f))
                                    }
                                }
                            }
                        }
                        // ジャケット＋細い帯(メーターを低く出して、ジャケットを大きく残す)
                        2 -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                            cover(Modifier.weight(1f).fillMaxWidth(), null)
                            Spacer(Modifier.height(10.dp))
                            underCover(48.dp, 66.dp, 48.dp)
                        }
                        // 上下に分ける(標準): ジャケットを縮め、下に L・R の針
                        else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                            // (横向きは高さが足りないので、メーターは低め(72)にしてジャケットを大きく残す)
                            val nh = if (land) 72.dp else (maxHeight * 0.33f).coerceIn(80.dp, 130.dp)
                            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                                cover(Modifier.weight(1f).fillMaxWidth(), null)
                                Spacer(Modifier.height(10.dp))
                                // 両方のときは、スペクトラムと VU メーターで高さを分ける
                                if (showSpec && showVu) underCover(nh * 0.45f, nh * 0.75f, 48.dp) else underCover(nh, nh, 66.dp)
                            }
                        }
                    }
                    else -> cover(Modifier.fillMaxSize(), null)
                }
            }
        }

        // ---- 曲名の行: 左に音質チェック、真ん中に曲名とアーティスト・アルバム、右にお気に入り ----
        val titleRow: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val fav = lib != null && vm.store.isFav(lib.uri)
                val check = lib != null && vm.store.isCheck(lib.uri)
                IconButton({ lib?.let { vm.toggleCheck(it.uri) } }, hideInLock.size(48.dp), enabled = lib != null && !lockMode) {
                    Icon(
                        AppIcons.Headphones, if (check) S(R.string.remove_from_sound_check) else S(R.string.add_to_sound_check),
                        tint = when { lib == null -> CalmInk.Sub.copy(alpha = 0.3f); check -> CalmInk.Text; else -> CalmInk.Sub },
                    )
                }
                var related by remember { mutableStateOf(false) }
                Box(Modifier.weight(1f)) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = lib != null && !lockMode) { related = true }
                            .padding(vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        TitleLines(cur.title, cur.artist, cur.album)
                    }
                    if (lib != null) {
                        DropdownMenu(related, { related = false }) {
                            vm.albumKeyOf(lib.uri)?.let { k ->
                                DropdownMenuItem(
                                    text = { Text(S(R.string.go_to_album_2, lib.album)) }, leadingIcon = { Icon(AppIcons.Album, null) },
                                    onClick = { related = false; vm.openRoute("album:$k") },
                                )
                            }
                            val ar = artistOf(lib)
                            DropdownMenuItem(
                                text = { Text(S(R.string.go_to_artist_2, ar)) }, leadingIcon = { Icon(FluentIcons.Person, null) },
                                onClick = { related = false; vm.openRoute("artist:$ar") },
                            )
                        }
                    }
                }
                IconButton({ lib?.let { vm.toggleFav(it.uri) } }, hideInLock.size(48.dp), enabled = lib != null && !lockMode) {
                    Icon(
                        if (fav) FluentIcons.Heart else FluentIcons.HeartOutline,
                        if (fav) S(R.string.remove_from_favorites) else S(R.string.add_to_favorites),
                        tint = when { lib == null -> CalmInk.Sub.copy(alpha = 0.3f); fav -> CalmInk.Text; else -> CalmInk.Sub },
                    )
                }
            }
        }
        // ---- 曲名の下: DR・ラウドネス、聴き比べ、1 行の歌詞(どれも設定で選ぶ) ----
        val underTitle: @Composable () -> Unit = {
            // 縦の画面はスクロールしないので、高さが足りないときは、大事な順(歌詞・聴き比べ・DR)に入る分だけ出す
            // (操作のボタンが下へはみ出したり、ジャケットが消えたりしないように)
            val fs = androidx.compose.ui.platform.LocalDensity.current.fontScale
            val meterH = if (!meterOn || s.meterPlace != 2) 0.dp else if (s.meterShow == MeterShow.BOTH) 112.dp else 68.dp
            // (ジャケットの下にメーターを並べるときは、その分も足りるようにする。並べ方は artArea と同じ)
            val artMeterH = if (meterOn && s.meterPlace == 0 && !showLyrics) meterUnderArt(s.meterArrange, showSpec, showVu, s.vuStyle == 1).dp else 0.dp
            val clockH = if (!lockMode) 0.dp else if (s.lockClock == 1) 92.dp else if (s.lockClock == 0) 100.dp else 0.dp
            val room = if (land) 10000.dp else this@BoxWithConstraints.maxHeight - (52.dp * fs + 16.dp * fs + 42.dp + bandH + (if (lockMode) 24.dp else 58.dp) + 60.dp + meterH + artMeterH + clockH) - MIN_ART
            // (キャスト中は音量をそろえられないので、聴き比べは出さない)
            val casting = com.uyatame.ucrt.player.cast.CastManager.connected != null || com.uyatame.ucrt.airplay.AirPlaySendBridge.connected != null
            val fit = underTitleFit(
                room.value, fs,
                lyric = s.lyricLine, subs = s.lyricSubs == 2, ab = s.abCompare && !lockMode && !casting && vm.extras.pair != null, comparing = vm.extras.comparing,
                stats = s.trackStats && cur.cdTrack == null,
            )
            Column(Modifier.fillMaxWidth()) {
                if (fit.stats) TrackStatsLine(vm)
                if (fit.ab) AbCompareRow(vm, land || !fit.abNote)
                if (fit.lyric) LyricLine(lyrics, lyricsReady, showLyrics, s.lyricSubs == 2, { p.positionMs }, if (lockMode) null else onToggleLyrics)
            }
        }
        // ---- 時間とシークバー ----
        val seekBlock: @Composable () -> Unit = {
            CalmSeek(
                p, seeking, s.timeRemain,
                if (PlayerShow.COUNT in PlayerShow.parseHidden(s.playerHide)) null else S(R.string.label_3, p.index + 1, p.queue.size),
                onToggleRemain = { vm.set(com.uyatame.ucrt.data.Keys.timeRemain, !s.timeRemain) },
                onSeeking = { seeking = it },
            ) {
                seeking?.let { p.seek((it * dur).toLong()) }
                seeking = null
            }
        }
        // ---- 操作の帯(暗い角丸。左右に払っても曲送り) ----
        val band: @Composable () -> Unit = {
            var dx by remember { mutableFloatStateOf(0f) }
            // Liquid Glass: 高さ 84dp のカプセル。シートを開いている間は隠す(ガラスの上にガラスを重ねない)
            val host = com.uyatame.ucrt.glass.LocalGlassHost.current
            val seen = androidx.compose.animation.core.animateFloatAsState(if (glassOn && (host?.sheets ?: 0) > 0) 0f else 1f, tween(200), label = "band")
            // (ロック画面では、まとめた板の中なので、ここではガラスを重ねない)
            val plain = com.uyatame.ucrt.glass.LocalOnGlass.current
            val wrap: @Composable (@Composable () -> Unit) -> Unit = { c ->
                if (plain) c()
                else com.uyatame.ucrt.glass.GlassIf(
                    Modifier.fillMaxWidth().height(bandH).graphicsLayer { alpha = seen.value }, bandH / 2, com.uyatame.ucrt.glass.GlassKind.Clear,
                    dark = LocalCalmPal.current.dark, press = true,
                ) { c() }
            }
            wrap {
            Box(
                Modifier.fillMaxWidth().height(bandH).clip(RoundedCornerShape(if (glassOn) bandH / 2 else 24.dp))
                    .then(if (glassOn) Modifier else Modifier.background(LocalCalmPal.current.band))
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                val th = 64.dp.toPx()
                                if (dx > th) p.prev(fromSwipe = true) else if (dx < -th) p.next()
                                dx = 0f
                            },
                            onDragCancel = { dx = 0f },
                        ) { c, d -> dx += d; c.consume() }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                  // ボタンの並びは設定のまま(R: リピート、P: 前、X: 再生、N: 次、S: シャッフル。標準は シャッフル・前・再生・次・リピート)
                  for (c in calmOrder(s.controlOrder)) when (c) {
                    'S' -> ToggleButton(p.shuffle, S(R.string.shuffle_2), AppIcons.Shuffle, hideInLock) { if (!lockMode) p.toggleShuffle() }
                    'P' -> RingButton(
                        skipSize, 1.5.dp, false, S(R.string.previous_track), AppIcons.SkipPrevious, skipSize * 0.46f,
                        Modifier.lockHotspot("prev"),
                    ) { p.prev() }
                    'X' -> RingButton(
                        playSize, 2.dp, true, if (p.isPlaying) S(R.string.pause) else S(R.string.play),
                        if (p.isPlaying) AppIcons.Pause else FluentIcons.Play, playSize * 0.44f, Modifier.lockHotspot("play"),
                    ) { p.toggle() }
                    'N' -> RingButton(
                        skipSize, 1.5.dp, false, S(R.string.next_track), AppIcons.SkipNext, skipSize * 0.46f,
                        Modifier.lockHotspot("next"),
                    ) { p.next() }
                    'R' -> ToggleButton(
                        p.repeatMode != 0,
                        when (p.repeatMode) { 1 -> S(R.string.repeat_all); 2 -> S(R.string.repeat_one); else -> S(R.string.repeat_off) },
                        if (p.repeatMode == 2) AppIcons.RepeatOne else AppIcons.Repeat, hideInLock,
                    ) { if (!lockMode) p.cycleRepeat() }
                  }
                }
            }
            }
        }
        // ---- 帯の下の行: 左に歌詞とメーター、真ん中にタイマー・速度の札、右にキャスト・タイマー・再生リスト ----
        val underRow: @Composable () -> Unit = {
            BoxWithConstraints {
            // (狭い画面では、ボタンの間を詰めて、タイマーや速度の札の場所を空ける)
            val tightRow = maxWidth < 350.dp
            Row(
                Modifier.padding(top = if (glassOn) 10.dp else 0.dp).fillMaxWidth().height(48.dp).padding(horizontal = if (tightRow) 0.dp else if (glassOn) 4.dp else 10.dp).then(hideInLock),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (glassOn) (if (tightRow) 2.dp else 8.dp) else 0.dp),
            ) {
                RowButton(showLyrics, lyrics == null, if (showLyrics) S(R.string.hide_lyrics) else S(R.string.show_lyrics), AppIcons.Lyrics) { if (!lockMode) onToggleLyrics() }
                RowButton(meterOn, false, S(R.string.meter), AppIcons.Bars) {
                    if (!lockMode) vm.set(com.uyatame.ucrt.data.Keys.spectrum, !meterOn)
                }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    val sleepAt = p.sleepAtMs
                    fun leftNow() = if (sleepAt > 0) ((sleepAt - android.os.SystemClock.elapsedRealtime()) / 60_000L + 1).coerceAtLeast(1) else 0L
                    val sleepLeft by produceState(leftNow(), sleepAt) {
                        while (sleepAt > 0) {
                            value = leftNow()
                            delay(1000)
                        }
                        value = 0L
                    }
                    if (p.stopAfterTrack) SmallTag(S(R.string.end_of_song), Modifier.weight(1f, fill = false), onTimer)
                    else if (sleepLeft > 0) SmallTag(S(R.string.min, sleepLeft), Modifier.weight(1f, fill = false), onTimer)
                    if (s.playSpeed != 100) SmallTag(speedLabel(s.playSpeed), Modifier.weight(1f, fill = false), onSpeed)
                }
                // キャスト(つながっているときは点けた形)
                if (onCast != null) {
                    val casting = com.uyatame.ucrt.player.cast.CastManager.connected != null || com.uyatame.ucrt.airplay.AirPlaySendBridge.connected != null
                    RowButton(casting, false, S(R.string.cast_title), if (casting) AppIcons.CastConnected else AppIcons.Cast) { if (!lockMode) onCast() }
                }
                // スリープタイマー(使っているときは点けた形)
                RowButton(p.sleepAtMs > 0 || p.stopAfterTrack, false, S(R.string.sleep_timer), AppIcons.Timer) { if (!lockMode) onTimer() }
                RowButton(false, false, S(R.string.queue), AppIcons.Queue) { if (!lockMode) onQueue() }
            }
            }
        }
        // Liquid Glass のロック画面: 曲名・シークバー・操作を、1 枚の clear のガラス(角丸 32dp)にまとめる。メーターは板の外
        val lockPlate = lockMode && glassOn
        val details: @Composable ColumnScope.() -> Unit = {
            if (!lockPlate) { titleRow(); underTitle() }
            // 下の帯に出すメーター(曲名と時間の間、高さ 40)
            if (meterOn && s.meterPlace == 2) {
                Spacer(Modifier.height(8.dp))
                when (s.meterShow) {
                    MeterShow.VU -> vuS(if (lowMeter) 44.dp else 60.dp, if (lowMeter) 30.dp else 40.dp)
                    MeterShow.BOTH -> { spec(if (lowMeter) 24.dp else 40.dp); Spacer(Modifier.height(4.dp)); vuS(if (lowMeter) 40.dp else 60.dp, if (lowMeter) 28.dp else 40.dp) }
                    else -> spec(if (lowMeter) 28.dp else 40.dp)
                }
            }
            if (lockPlate) {
                if (meterOn && s.meterPlace == 2) Spacer(Modifier.height(10.dp))
                com.uyatame.ucrt.glass.GlassSurface(Modifier.fillMaxWidth(), 32.dp, com.uyatame.ucrt.glass.GlassKind.Clear, dark = LocalCalmPal.current.dark) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = if (narrow) 8.dp else 18.dp).padding(top = 12.dp, bottom = 4.dp)) {
                        titleRow()
                        underTitle()
                        Spacer(Modifier.height(if (compact || s.lyricLine) 4.dp else 10.dp))
                        seekBlock()
                        band()
                    }
                }
                Spacer(Modifier.height(if (compact) 8.dp else 24.dp))
            } else {
                // (1 行の歌詞を出しているときは、間を詰める)
                Spacer(Modifier.height(if (s.lyricLine) 6.dp else if (compact) 8.dp else 16.dp))
                seekBlock()
                Spacer(Modifier.height(if (compact) 10.dp else 20.dp))
                band()
                underRow()
            }
        }
        if (land) {
            // 横向き: 左にジャケット、右に同じ並び(足りなければ右だけスクロール)
            Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                artArea(Modifier.weight(0.42f).fillMaxHeight().padding(vertical = 8.dp))
                Spacer(Modifier.width(24.dp))
                val st = rememberScrollState()
                Column(Modifier.weight(0.58f).fillMaxHeight().verticalScroll(st, enabled = st.maxValue > 0)) {
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = this@BoxWithConstraints.maxHeight).padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.Center,
                        content = details,
                    )
                }
            }
        } else {
            // 縦: タブレットでは最大幅 480 で中央に
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Column(
                    // (下に時計を出すロック画面では、操作の板を時計の上まで上げる)
                    Modifier.fillMaxHeight().widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 16.dp)
                        .padding(bottom = if (!lockMode || s.lockClock != 1) 0.dp else if (lockPlate) 92.dp else 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    artArea(
                        Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp)
                            .padding(top = if (lockPlate && s.lockClock == 0 && bigLockClock()) 100.dp else if (lockMode && s.lockClock == 0) 56.dp else if (compact) 6.dp else 12.dp, bottom = if (compact) 10.dp else 20.dp),
                    )
                    details()
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}

/** 曲名と、その下のアーティスト・アルバム。1 行に収まらないときは、どちらも横に流して全部見せる */
@Composable
internal fun TitleLines(title: String, artist: String, album: String) {
    MarqueeText(title, TextStyle(fontSize = 20.sp, lineHeight = 28.sp), CalmInk.Text, FontWeight.SemiBold)
    MarqueeText(
        listOf(artist, album).filter { it.isNotEmpty() }.joinToString(S(R.string.separator)),
        com.uyatame.ucrt.fluent.LocalTextStyle.current.copy(fontSize = 14.sp, lineHeight = 20.sp), CalmInk.Sub,
    )
}

/** 縦の画面で、最低限残すジャケットの高さ */
private val MIN_ART = 96.dp

/** 縦の画面で、ジャケットの下に並べるメーターに要る高さ(dp。すき間も入れて、いちばん低くしたとき)。arrange は設定の meterArrange */
internal fun meterUnderArt(arrange: Int, spec: Boolean, vu: Boolean, bars: Boolean): Float {
    fun sum(specH: Float, needleH: Float, barH: Float) =
        10f + (if (spec) specH else 0f) + (if (spec && vu) 6f else 0f) + (if (vu) (if (bars) barH else needleH) else 0f)
    return when {
        arrange == 1 -> 0f
        arrange == 2 -> sum(48f, 66f, 48f)
        spec && vu -> sum(36f, 60f, 48f)
        else -> sum(80f, 80f, 66f)
    }
}

/** 曲名の下に出すもの */
internal class UnderTitleFit(val lyric: Boolean, val ab: Boolean, val abNote: Boolean, val stats: Boolean)

/** 使える高さ(dp)に、大事な順(1 行の歌詞・聴き比べ・DR・聴き比べの説明)に入る分だけ選ぶ */
internal fun underTitleFit(room: Float, fontScale: Float, lyric: Boolean, subs: Boolean, ab: Boolean, comparing: Boolean, stats: Boolean): UnderTitleFit {
    var left = room
    fun take(want: Boolean, h: Float): Boolean = (want && left >= h).also { if (it) left -= h }
    val l = take(lyric, 4f + (if (subs) 38f else 22f) * fontScale)
    val a = take(ab, if (comparing) maxOf(46f, 24f + 18f * fontScale) else 18f + 18f * fontScale)
    val s = take(stats, 18f * fontScale)
    val n = take(a && comparing, 3f + 30f * fontScale)
    return UnderTitleFit(l, a, n, s)
}

/** Calm の操作の帯の並び(設定の controlOrder。標準は ZX900 と同じ シャッフル・前・再生・次・リピート) */
internal fun calmOrder(v: String): String = controlOrder(v)
