package com.uyatame.ucrt

import com.uyatame.ucrt.fluent.FluentIcons
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import com.uyatame.ucrt.fluent.HorizontalDivider
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.IconButton
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.OutlinedTextField
import com.uyatame.ucrt.fluent.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.uyatame.ucrt.data.AppSettings

/** 設定のページの名前(検索の結果に、どこにあるかとして出す) */
fun settingsPageTitle(page: Int): String = when (page) {
    1 -> S(R.string.saving_ripping)
    2 -> S(R.string.rip_quality)
    3 -> S(R.string.cd_drive)
    4 -> S(R.string.library)
    5 -> S(R.string.display)
    6 -> S(R.string.log)
    7 -> S(R.string.about_this_app)
    8 -> S(R.string.sound_settings)
    9 -> S(R.string.player_screen)
    10 -> S(R.string.tag_edit_files)
    11 -> S(R.string.profiles)
    13 -> S(R.string.help)
    14 -> S(R.string.features)
    15 -> S(R.string.lb_title)
    in 81..89 -> S(R.string.sound_settings) + " > " + SoundPage.title(page - 80)
    else -> S(R.string.settings)
}

/** 設定の検索の欄 */
@Composable
fun SettingsSearchField(query: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        query, onChange, Modifier.fillMaxWidth(),
        placeholder = { Text(S(R.string.settings_search)) },
        leadingIcon = { Icon(FluentIcons.Search, null) },
        trailingIcon = { if (query.isNotEmpty()) IconButton({ onChange("") }) { Icon(FluentIcons.Dismiss, S(R.string.clear)) } },
        singleLine = true,
    )
}

/**
 * 設定の検索の結果: 名前が当てはまる設定と、それがあるページ。押すとそのページを開く。
 * ヘルプの言葉にも当てはまれば、ヘルプを開く行も出す
 */
@Composable
fun SettingsSearchResults(s: AppSettings, query: String, onPage: (Int) -> Unit) {
    val hits = SettingsIndex.all.filter { e ->
        (e.feature == null || s.featureOn(e.feature)) && HelpTerms.matches(query, S(e.title), settingsPageTitle(e.page))
    }
    val helpHits = HelpTerms.all.filter { t ->
        Features.ofHelpTerm(t.id)?.let { s.featureOn(it) } != false && HelpTerms.matches(query, helpTitle(t.id), "")
    }
    if (hits.isEmpty() && helpHits.isEmpty()) {
        Text(S(R.string.help_no_match), color = FluentTheme.colors.foreground2)
        return
    }
    if (hits.isNotEmpty()) {
        Section(S(R.string.settings)) {
            hits.forEachIndexed { i, e ->
                if (i > 0) HorizontalDivider()
                Column(Modifier.fillMaxWidth().clickable { SettingsUi.expandAll = true; onPage(e.page) }.padding(vertical = 8.dp)) {
                    Text(S(e.title), style = FluentTheme.typography.body1)
                    Text(settingsPageTitle(e.page), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
                }
            }
        }
    }
    if (helpHits.isNotEmpty()) {
        Section(S(R.string.help)) {
            helpHits.forEachIndexed { i, t ->
                if (i > 0) HorizontalDivider()
                Column(Modifier.fillMaxWidth().clickable { onPage(13) }.padding(vertical = 8.dp)) {
                    Text(helpTitle(t.id), style = FluentTheme.typography.body1)
                    Text(helpBody(t.id), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** 設定の画面の状態(検索から開いたページでは「詳しい設定」も開いておく) */
object SettingsUi {
    var expandAll by androidx.compose.runtime.mutableStateOf(false)
}

/** 「詳しい設定」: ふだんは閉じておく設定のまとまり(押すと開く。検索から開いたときは初めから開く) */
@Composable
fun MoreSettings(content: @Composable () -> Unit) {
    var open by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(SettingsUi.expandAll) }
    androidx.compose.runtime.LaunchedEffect(SettingsUi.expandAll) {
        if (SettingsUi.expandAll) open = true
    }
    com.uyatame.ucrt.fluent.TextButton({ open = !open }) {
        Text(S(R.string.more_settings))
        Icon(
            if (open) FluentIcons.ChevronUp else FluentIcons.ChevronDown, null,
            Modifier.padding(start = 4.dp),
        )
    }
    if (open) content()
}
