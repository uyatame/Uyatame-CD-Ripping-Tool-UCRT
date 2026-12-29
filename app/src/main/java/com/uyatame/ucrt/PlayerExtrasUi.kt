package com.uyatame.ucrt

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.fluent.FluentIcons
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.IconButton
import com.uyatame.ucrt.fluent.ModalBottomSheet
import com.uyatame.ucrt.fluent.Text
import com.uyatame.ucrt.fluent.rememberModalBottomSheetState
import com.uyatame.ucrt.library.Versions
import com.uyatame.ucrt.player.LyricRows
import com.uyatame.ucrt.player.Lyrics
import com.uyatame.ucrt.player.RipStatus
import com.uyatame.ucrt.rip.RipLogReader
import java.util.Locale
import kotlin.math.abs

// =====================================================================
// 再生画面の曲名の下に出すもの: 1 行の歌詞、DR・ラウドネス、聴き比べの切り替え
// =====================================================================

/** ジャケットなどの背景に重なっても読めるよう、暗い背景では文字に薄い影を付ける */
@Composable
private fun lyricShadow(): Shadow? =
    if (LocalCalmPal.current.dark) with(LocalDensity.current) { Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 1.dp.toPx()), 3.dp.toPx()) } else null

/**
 * 1 行の歌詞。時間つきなら今の行を出し、次の行は下から入り、前の行は上へ抜ける。
 * 行の高さは、歌詞のあるなしや訳のあるなしで変えない(下のシークバーが動かないように)。
 * ready = 読み終えたか(読んでいる間に「歌詞なし」を出さない)、hidden = 全画面の歌詞を出している間
 */
@Composable
internal fun LyricLine(l: Lyrics?, ready: Boolean, hidden: Boolean, subs: Boolean, posMs: () -> Long, tap: (() -> Unit)?) {
    val rows = remember(l) { if (l?.synced == true) LyricRows.of(l) else emptyList() }
    // 今の行が変わったときだけ描き直す
    val now by remember(rows) { derivedStateOf { if (rows.isEmpty()) -1 else LyricRows.indexAt(rows, posMs()) } }
    val still = com.uyatame.ucrt.glass.LocalGlass.current.still
    val shadow = lyricShadow()
    val pal = LocalCalmPal.current
    val main = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, shadow = shadow)
    val note = TextStyle(fontSize = 13.sp, lineHeight = 22.sp, textAlign = TextAlign.Center, shadow = shadow)
    // (文字の大きさの設定に合わせて、高さも伸ばす。Android 14 からは小さい文字ほど大きく拡大されるので、行の高さではなく文字の大きさから求める)
    val h = with(LocalDensity.current) { 15.sp.toDp() * (22f / 15f) + if (subs) 12.sp.toDp() * (16f / 12f) else 0.dp } + 1.dp
    Box(
        Modifier.fillMaxWidth().padding(top = 4.dp).height(h).clip(RoundedCornerShape(6.dp))
            .then(if (tap != null && !hidden && l != null) Modifier.clickable(onClickLabel = S(R.string.show_lyrics), onClick = tap) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        when {
            hidden || !ready -> {}
            l == null -> Text(S(R.string.player_no_lyrics), style = note, color = pal.sub.copy(alpha = 0.6f), maxLines = 1)
            !l.synced -> Text(S(R.string.lyric_line_untimed), style = note, color = pal.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            else -> AnimatedContent(
                now, Modifier.fillMaxWidth(), contentAlignment = Alignment.Center, label = "lyric",
                transitionSpec = {
                    val ms = if (still) 0 else 320
                    // (シークで前へ戻ったときは、向きを逆にする)
                    val d = if (targetState >= initialState) 1 else -1
                    (slideInVertically(tween(ms)) { d * it / 2 } + fadeIn(tween(ms))) togetherWith
                        (slideOutVertically(tween(ms)) { -d * it / 2 } + fadeOut(tween(ms * 2 / 3)))
                },
            ) { i ->
                val r = rows.getOrNull(i)
                Column(Modifier.fillMaxWidth().height(h), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(r?.text?.ifEmpty { "♪" } ?: "♪", style = main, color = pal.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = r?.subs?.joinToString(" / ").orEmpty()
                    if (subs && sub.isNotEmpty()) {
                        Text(sub, style = main.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal), color = pal.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private fun num(v: Float): String = String.format(Locale.US, "%.1f", v).replace('-', '−')

/** 「DR 11　ラウドネス −13.2 LUFS　ピーク −0.4 dBTP」 */
@Composable
internal fun TrackStatsLine(vm: MainViewModel) {
    val st = vm.extras.stats
    val pal = LocalCalmPal.current
    val text = buildAnnotatedString {
        fun item(k: String, v: String, unit: String) {
            if (length > 0) append("　")
            append("$k ")
            withStyle(SpanStyle(color = pal.text, fontWeight = FontWeight.SemiBold)) { append(v) }
            if (unit.isNotEmpty()) append(" $unit")
        }
        if (st == null) append(if (vm.extras.measuring) S(R.string.stats_measuring) else "DR —")
        else {
            item("DR", st.dr?.toString() ?: "—", "")
            item(S(R.string.stats_loudness), st.lufs?.let { num(it) } ?: "—", "LUFS")
            item(S(R.string.stats_peak), st.peakDb?.let { num(it) } ?: "—", "dBTP")
        }
    }
    Text(text, fontSize = 12.sp, lineHeight = 18.sp, color = pal.sub, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
}

/** 同じ曲の聴き比べ。始める前は小さな札だけ、始めたら A・B の切り替えと、音量の補正の説明を出す */
@Composable
internal fun AbCompareRow(vm: MainViewModel, compact: Boolean) {
    val x = vm.extras
    val p = x.pair ?: return
    val pal = LocalCalmPal.current
    val edge = pal.text.copy(alpha = 0.3f)
    if (!x.comparing) {
        Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
            Text(
                S(R.string.ab_start, Versions.label(p.b)), fontSize = 12.sp, color = pal.sub, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clip(CircleShape).border(1.dp, edge, CircleShape).clickable { x.start() }.padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
        return
    }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(CircleShape).border(1.dp, edge, CircleShape)) {
                for (b in listOf(false, true)) {
                    val on = x.onB == b
                    Text(
                        (if (b) "B · " else "A · ") + Versions.label(if (b) p.b else p.a),
                        fontSize = 12.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = if (on) pal.onFill else pal.sub,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).clip(CircleShape).background(if (on) pal.text else Color.Transparent)
                            .clickable(role = Role.RadioButton) { x.switchTo(b) }.semantics { selected = on }.padding(horizontal = 10.dp, vertical = 9.dp),
                    )
                }
            }
            IconButton({ x.stop() }, Modifier.size(40.dp)) { Icon(FluentIcons.Dismiss, S(R.string.ab_stop), Modifier.size(18.dp), tint = pal.sub) }
        }
        if (!compact) {
            val t = x.trims
            Text(
                when {
                    t != null -> {
                        val db = minOf(t.first, t.second)
                        if (abs(db) < 0.05f) S(R.string.ab_same) else S(R.string.ab_trim, num(db))
                    }
                    x.matching -> S(R.string.ab_matching)
                    else -> S(R.string.ab_no_match)
                },
                fontSize = 11.sp, lineHeight = 15.sp, color = pal.sub, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

/** 取り込みの照合の結果の短い文(「AccurateRip 一致 · CTDB 確認済み」) */
internal fun ripStatusText(r: RipLogReader.Result): String {
    val ar = when (r.ar) {
        RipLogReader.Ar.MATCH -> S(R.string.rip_ar_match)
        RipLogReader.Ar.MISMATCH -> S(R.string.rip_ar_mismatch)
        RipLogReader.Ar.NOT_FOUND -> S(R.string.rip_ar_not_found)
        RipLogReader.Ar.NOT_CHECKED -> null
    }
    val ct = when (r.ctdb) {
        RipLogReader.Ctdb.VERIFIED -> S(R.string.rip_ctdb_verified)
        RipLogReader.Ctdb.REPAIRED -> S(R.string.rip_ctdb_repaired)
        RipLogReader.Ctdb.MISMATCH -> S(R.string.rip_ctdb_mismatch)
        RipLogReader.Ctdb.NOT_FOUND -> S(R.string.rip_ctdb_not_found)
        RipLogReader.Ctdb.NOT_CHECKED -> null
    }
    return listOfNotNull(if (r.interpolated) S(R.string.rip_interpolated) else null, ar, ct).ifEmpty { listOf(S(R.string.rip_not_checked)) }.joinToString(" · ")
}

/** 取り込みログの中身 */
@Composable
internal fun RipLogSheet(r: RipStatus, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 20.dp)) {
            Text(S(R.string.rip_log_title), fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(ripStatusText(r.result), fontSize = 13.sp, color = FluentTheme.colors.foreground2)
            Spacer(Modifier.height(12.dp))
            SelectionContainer {
                Text(
                    r.log.replace("\r\n", "\n").trimStart('\uFEFF').trimEnd(), fontSize = 11.sp, lineHeight = 16.sp, fontFamily = FontFamily.Monospace, softWrap = false,
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                )
            }
        }
    }
}
