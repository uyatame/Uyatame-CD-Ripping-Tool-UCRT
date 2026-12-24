package com.uyatame.ucrt

import com.uyatame.ucrt.fluent.FluentIcons
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import com.uyatame.ucrt.fluent.AlertDialog
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.IconButton
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.OutlinedTextField
import com.uyatame.ucrt.fluent.Text
import com.uyatame.ucrt.fluent.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** 言葉の名前と説明の文言 */
private fun helpRes(id: String): Pair<Int, Int>? = when (id) {
    "hires" -> R.string.help_hires_t to R.string.help_hires_b
    "rate_bits" -> R.string.help_rate_bits_t to R.string.help_rate_bits_b
    "pcm" -> R.string.help_pcm_t to R.string.help_pcm_b
    "usb_direct" -> R.string.help_usb_direct_t to R.string.help_usb_direct_b
    "bitperfect" -> R.string.help_bitperfect_t to R.string.help_bitperfect_b
    "source_direct" -> R.string.help_source_direct_t to R.string.help_source_direct_b
    "dar" -> R.string.help_dar_t to R.string.help_dar_b
    "upsampling" -> R.string.help_upsampling_t to R.string.help_upsampling_b
    "dsd" -> R.string.help_dsd_t to R.string.help_dsd_b
    "native_dsd" -> R.string.help_native_dsd_t to R.string.help_native_dsd_b
    "dop" -> R.string.help_dop_t to R.string.help_dop_b
    "dither" -> R.string.help_dither_t to R.string.help_dither_b
    "replaygain" -> R.string.help_replaygain_t to R.string.help_replaygain_b
    "gapless" -> R.string.help_gapless_t to R.string.help_gapless_b
    "eq" -> R.string.help_eq_t to R.string.help_eq_b
    "spectrum" -> R.string.help_spectrum_t to R.string.help_spectrum_b
    "vu" -> R.string.help_vu_t to R.string.help_vu_b
    "aging" -> R.string.help_aging_t to R.string.help_aging_b
    "ripping" -> R.string.help_ripping_t to R.string.help_ripping_b
    "formats" -> R.string.help_formats_t to R.string.help_formats_b
    "c2" -> R.string.help_c2_t to R.string.help_c2_b
    "offset" -> R.string.help_offset_t to R.string.help_offset_b
    "accuraterip" -> R.string.help_accuraterip_t to R.string.help_accuraterip_b
    "isrc" -> R.string.help_isrc_t to R.string.help_isrc_b
    "secure_rip" -> R.string.help_secure_rip_t to R.string.help_secure_rip_b
    "retries" -> R.string.help_retries_t to R.string.help_retries_b
    "cue" -> R.string.help_cue_t to R.string.help_cue_b
    "musicbrainz" -> R.string.help_musicbrainz_t to R.string.help_musicbrainz_b
    "dsre" -> R.string.help_dsre_t to R.string.help_dsre_b
    "resampler" -> R.string.help_resampler_t to R.string.help_resampler_b
    "dsre_engine" -> R.string.help_dsre_engine_t to R.string.help_dsre_engine_b
    "hybrid" -> R.string.help_hybrid_t to R.string.help_hybrid_b
    "lrc" -> R.string.help_lrc_t to R.string.help_lrc_b
    "tags" -> R.string.help_tags_t to R.string.help_tags_b
    "nas" -> R.string.help_nas_t to R.string.help_nas_b
    "cast" -> R.string.help_cast_t to R.string.help_cast_b
    "airplay" -> R.string.help_airplay_t to R.string.help_airplay_b
    "ambient" -> R.string.help_ambient_t to R.string.help_ambient_b
    else -> null
}

fun helpTitle(id: String): String = helpRes(id)?.let { S(it.first) } ?: id
fun helpBody(id: String): String = helpRes(id)?.let { S(it.second) } ?: ""

private fun groupName(g: HelpTerms.Group): String = when (g) {
    HelpTerms.Group.SOUND -> S(R.string.help_group_sound)
    HelpTerms.Group.CD -> S(R.string.help_group_cd)
    HelpTerms.Group.UPSAMPLE -> S(R.string.help_group_upsample)
    HelpTerms.Group.OTHER -> S(R.string.help_group_other)
}

/** ヘルプ(用語の説明)の中身。探す欄と、まとまりごとの言葉の一覧(押すと説明が開く) */
@Composable
fun HelpContent(s: com.uyatame.ucrt.data.AppSettings? = null) {
    var query by rememberSaveable { mutableStateOf("") }
    var open by rememberSaveable { mutableStateOf("") }
    OutlinedTextField(
        query, { query = it }, Modifier.fillMaxWidth(),
        placeholder = { Text(S(R.string.help_search)) },
        leadingIcon = { Icon(FluentIcons.Search, null) },
        singleLine = true,
    )
    // 使わない機能の言葉は出さない
    val shown = HelpTerms.all.filter { t ->
        (s == null || Features.ofHelpTerm(t.id)?.let { s.featureOn(it) } != false) &&
            HelpTerms.matches(query, helpTitle(t.id), helpBody(t.id))
    }
    if (shown.isEmpty()) {
        Text(S(R.string.help_no_match), color = FluentTheme.colors.foreground2)
        return
    }
    for (g in HelpTerms.Group.entries) {
        val terms = shown.filter { it.group == g }
        if (terms.isEmpty()) continue
        Section(groupName(g)) {
            for (t in terms) {
                // 探しているときは、当てはまった言葉の説明を開いて見せる
                val expanded = open == t.id || query.isNotBlank()
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .clickable { open = if (open == t.id) "" else t.id }.animateContentSize().padding(vertical = 4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(helpTitle(t.id), style = FluentTheme.typography.body1, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Icon(if (expanded) FluentIcons.ChevronUp else FluentIcons.ChevronDown, null)
                    }
                    if (expanded) {
                        Text(
                            helpBody(t.id), style = FluentTheme.typography.body2, color = FluentTheme.colors.foreground2,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

/** 言葉の説明を開く小さな「i」のボタン(設定などの見出しの横に置く) */
@Composable
fun HelpButton(id: String) {
    var show by remember { mutableStateOf(false) }
    IconButton({ show = true }, Modifier.size(32.dp)) {
        Icon(FluentIcons.Info, S(R.string.help_open) + ": " + helpTitle(id), Modifier.size(18.dp), tint = FluentTheme.colors.foreground2)
    }
    if (show) {
        AlertDialog(
            scroll = true,
            onDismissRequest = { show = false },
            title = { Text(helpTitle(id)) },
            text = { Text(helpBody(id)) },
            confirmButton = { TextButton({ show = false }) { Text(S(R.string.close)) } },
        )
    }
}
