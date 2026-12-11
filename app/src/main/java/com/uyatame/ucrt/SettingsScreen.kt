package com.uyatame.ucrt

import com.uyatame.ucrt.fluent.FluentIcons
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import com.uyatame.ucrt.fluent.AlertDialog
import com.uyatame.ucrt.fluent.Card
import com.uyatame.ucrt.fluent.FilledTonalButton
import com.uyatame.ucrt.fluent.HorizontalDivider
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.DropdownMenu
import com.uyatame.ucrt.fluent.DropdownMenuItem
import androidx.compose.ui.text.font.FontWeight
import com.uyatame.ucrt.fluent.ListItem
import com.uyatame.ucrt.fluent.ListItemDefaults
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.OutlinedTextField
import com.uyatame.ucrt.fluent.Text
import com.uyatame.ucrt.fluent.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import com.uyatame.ucrt.fluent.Slider
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import com.uyatame.ucrt.fluent.IconButton
import com.uyatame.ucrt.fluent.LinearProgressIndicator
import com.uyatame.ucrt.fluent.OutlinedButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import com.uyatame.ucrt.data.qualityLabel
import com.uyatame.ucrt.player.AudioEngine
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.data.outputMode
import com.uyatame.ucrt.data.AudioFormat
import com.uyatame.ucrt.data.Keys
import com.uyatame.ucrt.data.MP3_RATES
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(vm: MainViewModel, s: AppSettings, page: Int, onOpenTab: (Int) -> Unit = {}, onPage: (Int) -> Unit) {
    val back = { onPage(0) }
    // 横向きでは、横に長くなりすぎないよう読みやすい幅にして中央に寄せる
    WideCenter {
    when (page) {
        1 -> SettingsPage(S(R.string.saving_ripping), back) { RipPage(vm, s) }
        2 -> SettingsPage(S(R.string.rip_quality), back) { QualityPage(vm, s) }
        3 -> SettingsPage(S(R.string.cd_drive), back) { DrivePage(vm, s) }
        4 -> SettingsPage(S(R.string.library), back) { LibraryFoldersPage(vm, s) }
        5 -> SettingsPage(S(R.string.display), back) { DisplayPage(vm, s) }
        9 -> SettingsPage(S(R.string.player_screen), back) { PlayerScreenPage(vm, s) }
        10 -> FileTagsPage(vm) { vm.closeFileTags(); back() }
        11 -> SettingsPage(S(R.string.profiles), back) { ProfilesPage(vm) }
        12 -> AgingScreen(vm, back)
        14 -> SettingsPage(S(R.string.features), back) { FeaturesContent(vm, s) }
        15 -> SettingsPage(S(R.string.lb_title), back) { ListenBrainzPage(vm, s) }
        13 -> SettingsPage(S(R.string.help), back) {
            UOutlinedButton({ vm.openSetup() }) { Text(S(R.string.setup_reopen)) }
            HelpContent(s)
        }
        6 -> LogPage(vm, s, back)
        7 -> LicensePage(vm, s, back)
        8 -> SettingsPage(SoundPage.title(SoundPage.MAIN), back) { SoundMain(vm, s) { onPage(80 + it) } }
        in 81..89 -> SettingsPage(SoundPage.title(page - 80), { onPage(8) }) { SoundSubPage(vm, s, page - 80) }
        else -> MainSettings(vm, s, onOpenTab, onPage)
    }
    }
}

fun folderLabel(uri: String?): String {
    if (uri == null) return S(R.string.not_set)
    // SDカードなど、保存場所ごとの名前を出す
    return com.uyatame.ucrt.library.StorageAccess.label(uri)
}

/** 各設定ページの共通の枠(見出し・戻るボタン・スクロール) */
@Composable
private fun SettingsPage(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize()) {
        PageHeader(title, onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp + barInset()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/** 設定のカテゴリ一行(アイコン・名前・今の設定の要約) */
@Composable
private fun CategoryRow(icon: ImageVector, title: String, summary: String, onClick: () -> Unit) {
    ListItem(
        // 行の面と線・アイコンの丸みはテーマで変わる
        modifier = Modifier.themedRow().clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            Box(
                Modifier.size(40.dp).clip(themedTileShape(CircleShape)).background(FluentTheme.colors.brandBackgroundTint),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, Modifier.size(22.dp), tint = FluentTheme.colors.brandForegroundTint) }
        },
        headlineContent = { Text(title) },
        supportingContent = { Text(summary, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        trailingContent = { Icon(FluentIcons.ChevronRight, null) },
    )
}

/** カード内の小見出し(詳細な設定の区切り) */
@Composable
private fun SubHeader(text: String) {
    Text(
        text, style = FluentTheme.typography.body2Strong, color = FluentTheme.colors.brandForeground1,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun MainSettings(vm: MainViewModel, s: AppSettings, onOpenTab: (Int) -> Unit, onPage: (Int) -> Unit) {
    val ctx = LocalContext.current
    val folders = 1 + s.libraryFolders.size - (if (s.outputUri == null) 1 else 0)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp + barInset()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenHeader(S(R.string.settings))
        // 設定の検索(名前で探して、そのページを開く)
        var query by rememberSaveable { mutableStateOf("") }
        // 検索から開いたページの「詳しい設定」を開いていた印は、ここに戻ったら外す
        LaunchedEffect(Unit) { SettingsUi.expandAll = false }
        SettingsSearchField(query) { query = it }
        if (query.isNotBlank()) {
            SettingsSearchResults(s, query, onPage)
            return@Column
        }
        // 下のメニューに出していない画面は、それぞれの欄の頭に出す(押すと、メニューから開いたときと同じ画面になる)
        val shown = NavTabs.parse(s.navTabs)
        @Composable
        fun screenRow(id: String, icon: ImageVector, label: Int, tabId: Int, summary: String = S(R.string.nav_not_in_menu)) {
            if (id in shown) return
            // 使わない機能の画面は、設定にも出さない
            Features.ofNavTab(id)?.let { if (!s.featureOn(it)) return }
            CategoryRow(icon, S(label), summary) { onOpenTab(tabId) }
            HorizontalDivider()
        }
        // ---- CD の取り込み ----
        GroupLabel(S(R.string.settings_group_rip))
        UCard(Modifier.fillMaxWidth()) {
            screenRow(NavTabs.DISC, AppIcons.Album, R.string.disc, 1)
            CategoryRow(
                AppIcons.Download, S(R.string.saving_ripping),
                folderLabel(s.outputUri) + S(R.string.auto_track_info) + if (s.autoMeta) "ON" else "OFF",
            ) { onPage(1) }
            HorizontalDivider()
            CategoryRow(AppIcons.MusicNote, S(R.string.rip_quality), s.qualityLabel()) { onPage(2) }
            HorizontalDivider()
            CategoryRow(
                AppIcons.Album, S(R.string.cd_drive),
                S(R.string.read_speed) + (if (s.speedX == 0) S(R.string.max) else "${s.speedX}x") +
                    S(R.string.retries_2, s.retries),
            ) { onPage(3) }
        }
        // ---- 音楽プレーヤー ----
        GroupLabel(S(R.string.settings_group_player))
        UCard(Modifier.fillMaxWidth()) {
            screenRow(NavTabs.LIBRARY, AppIcons.Library, R.string.library, 0)
            screenRow(NavTabs.STREAMING, AppIcons.Cloud, R.string.streaming, TAB_STREAMING)
            CategoryRow(
                AppIcons.Library, S(R.string.library),
                S(R.string.folders_add_music_from_your, folders.coerceAtLeast(0)),
            ) { onPage(4) }
            HorizontalDivider()
            CategoryRow(
                AppIcons.Headphones, S(R.string.sound_settings),
                (if (s.sourceDirect) S(R.string.source_direct) else S(R.string.eq) + (if (s.eqEnabled) "ON" else "OFF") +
                    (if (s.darMode != 0) S(R.string.separator) + "DAR" else "")) +
                    (if (s.outputMode == 2) S(R.string.usb_dac_direct) else ""),
            ) { onPage(8) }
            HorizontalDivider()
            CategoryRow(
                FluentIcons.Play, S(R.string.player_screen),
                S(R.string.ambient_mode) + " " + (if (s.ambientPlayer) "ON" else "OFF"),
            ) { onPage(9) }
            CategoryRow(
                FluentIcons.Scrobble, S(R.string.lb_title),
                if (s.lbEnabled && s.lbToken.isNotBlank()) S(R.string.on) else S(R.string.off),
            ) { onPage(15) }
        }
        // ---- 全般 ----
        GroupLabel(S(R.string.settings_group_general))
        UCard(Modifier.fillMaxWidth()) {
            // アプリの終了(戻るボタンでは終わらず裏へ回るので、止め方を目立つ場所に置く)
            CategoryRow(FluentIcons.SignOut, S(R.string.quit_app), S(R.string.quit_app_desc)) {
                vm.quitApp { (ctx as? android.app.Activity)?.finishAndRemoveTask() }
            }
            HorizontalDivider()
            CategoryRow(
                AppIcons.Smartphone, S(R.string.display),
                listOf(S(R.string.auto), S(R.string.light), S(R.string.dark))[s.themeMode.coerceIn(0, 2)] +
                    (if (AppLanguage.supported) S(R.string.separator) + languageLabel(AppLanguage.current(ctx)) else ""),
            ) { onPage(5) }
            HorizontalDivider()
            screenRow(NavTabs.UPSAMPLE, AppIcons.Upsample, R.string.upsample, TAB_UPSAMPLE)
            screenRow(
                NavTabs.AGING, AppIcons.Headphones, R.string.aging, TAB_AGING,
                if (com.uyatame.ucrt.aging.Aging.active) S(R.string.aging_notif, (com.uyatame.ucrt.aging.Aging.progress * 100).toInt())
                else S(R.string.aging_desc),
            )
            if (s.featureOn(Features.TAG_EDIT)) {
                CategoryRow(FluentIcons.Edit, S(R.string.tag_edit_files), S(R.string.tag_edit_files_desc)) { onPage(10) }
                HorizontalDivider()
            }
            CategoryRow(FluentIcons.Settings, S(R.string.profiles), S(R.string.profiles_desc)) { onPage(11) }
            HorizontalDivider()
            CategoryRow(
                FluentIcons.Settings, S(R.string.features),
                Features.parseOff(s.featuresOff).let { off -> if (off.isEmpty()) S(R.string.features_all) else S(R.string.features_n_hidden, off.size) },
            ) { onPage(14) }
            HorizontalDivider()
            CategoryRow(FluentIcons.Info, S(R.string.help), S(R.string.help_desc)) { onPage(13) }
            HorizontalDivider()
            CategoryRow(FluentIcons.Wrench, S(R.string.log), S(R.string.activity_log_for_troubleshooting)) { onPage(6) }
            HorizontalDivider()
            CategoryRow(
                FluentIcons.Info, S(R.string.about_this_app),
                S(R.string.version) + BuildConfigVersion.name(ctx) + S(R.string.licenses),
            ) { onPage(7) }
        }
        // ---- USB DAC の接続解除 ----
        if (vm.usbDacPresent) {
            UCard(Modifier.fillMaxWidth()) {
                CategoryRow(AppIcons.Usb, S(R.string.disconnect_usb_dac), S(R.string.disconnect_usb_dac_desc)) { vm.disconnectUsbDac() }
            }
        }
    }
}

/**
 * 好きなファイルの曲情報を編集する(ライブラリに無い曲も)。ファイルを選ぶとアルバムごとにまとめ、
 * 1 つならそのまま、いくつかあれば選んでから、ライブラリと同じ編集画面で開く
 */
@Composable
private fun FileTagsPage(vm: MainViewModel, onBack: () -> Unit) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) { if (vm.fileTagAlbums == null) onBack() } else vm.openFilesForTags(uris)
    }
    var picked by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!picked) { picked = true; pick.launch(arrayOf("audio/*")) } }
    val albums = vm.fileTagAlbums
    var open by remember(albums) { mutableStateOf(albums?.singleOrNull()) }
    val a = open
    if (a != null) {
        EditTagsPage(vm, a) {
            // 保存したら読み直す(アルバムが 1 つだけなら、そのまま設定へ戻る)
            if (albums?.size == 1) onBack() else { open = null; vm.openFilesForTags(emptyList()) }
        }
        return
    }
    SettingsPage(S(R.string.tag_edit_files), onBack) {
        if (albums == null) {
            Text(S(R.string.tag_edit_files_desc), color = FluentTheme.colors.foreground2)
        } else if (albums.isEmpty()) {
            Text(S(R.string.cannot_read_file))
        } else {
            Text(S(R.string.tag_edit_pick_album), color = FluentTheme.colors.foreground2)
            UCard(Modifier.fillMaxWidth()) {
                albums.forEachIndexed { i, al ->
                    if (i > 0) HorizontalDivider()
                    CategoryRow(AppIcons.Album, al.title, al.artist + S(R.string.separator) + S(R.string.tag_edit_n_files, al.tracks.size)) { open = al }
                }
            }
        }
        UTonalButton({ pick.launch(arrayOf("audio/*")) }) { Text(S(R.string.tag_edit_choose_files)) }
    }
}

/** 設定のトップの、カテゴリーのまとまりの見出し */
@Composable
private fun GroupLabel(text: String) {
    // 区切りの見出しの書き方はテーマで変わる
    val st = LocalUiTheme.current.sectionTitle
    Text(
        if (st == "caps") text.uppercase() else text,
        style = if (st == "bold") FluentTheme.typography.body1Strong else FluentTheme.typography.body2Strong,
        fontWeight = if (st == "accent") null else androidx.compose.ui.text.font.FontWeight.Bold,
        letterSpacing = if (st == "caps") 1.5.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
        color = if (st == "caps") FluentTheme.colors.foreground2 else FluentTheme.colors.brandForeground1,
        modifier = Modifier.padding(start = 8.dp, top = 8.dp),
    )
}

private fun languageLabel(tag: String): String = when {
    tag.startsWith("ja") -> "日本語"
    tag.startsWith("en") -> "English"
    else -> S(R.string.system_language)
}

@Composable
private fun RipPage(vm: MainViewModel, s: AppSettings) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.setOutputFolder(uri)
    }
    Section(S(R.string.save_folder)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(folderLabel(s.outputUri), style = FluentTheme.typography.body1, modifier = Modifier.weight(1f))
            UTonalButton({ picker.launch(null) }) { Text(if (s.outputUri == null) S(R.string.choose) else S(R.string.change)) }
        }
        SubHeader(S(R.string.folders_file_names))
        ChoiceList(
            S(R.string.folder_structure),
            listOf(S(R.string.artist_album_track), S(R.string.album_track), S(R.string.no_subfolders)),
            s.folderMode,
        ) { vm.set(Keys.folderMode, it) }
        ChoiceList(
            S(R.string.file_name),
            listOf(S(R.string.n01_title), S(R.string.n01_artist_title), "Track01"),
            s.fileNameMode,
        ) { vm.set(Keys.fileNameMode, it) }
    }
    Section(S(R.string.when_cd_is_inserted)) {
        SwitchRow(
            S(R.string.get_track_info_automatically),
            S(R.string.fetches_titles_artists_and_cover),
            s.autoMeta,
        ) { vm.set(Keys.autoMeta, it) }
        SwitchRow(S(R.string.open_disc_tab), null, s.autoOpenDisc) { vm.set(Keys.autoOpenDisc, it) }
    }
    Section(S(R.string.when_ripping)) {
        SwitchRow(S(R.string.embed_cover_art_in_files), null, s.embedCover) { vm.set(Keys.embedCover, it) }
        SwitchRow(S(R.string.save_cover_art_to_folder), null, s.saveCover) { vm.set(Keys.saveCover, it) }
        SwitchRow(S(R.string.eject_cd_after_ripping), null, s.ejectAfter) { vm.set(Keys.ejectAfter, it) }
        SwitchRow(S(R.string.keep_screen_on_while_ripping), null, s.keepScreenOn) { vm.set(Keys.keepScreenOn, it) }
    }
}

@Composable
private fun QualityPage(vm: MainViewModel, s: AppSettings) {
    Section(S(R.string.presets)) { QualityOptions(vm, s) }
    Section(S(R.string.custom_2)) {
        Segmented(S(R.string.format), AudioFormat.entries.map { it.label }, s.format.ordinal) { vm.set(Keys.format, it) }
        when (s.format) {
            AudioFormat.FLAC -> IntSlider(
                S(R.string.flac_compression_level), s.flacLevel, 0..8, { "$it" },
                S(R.string.sound_quality_is_same_at),
            ) { vm.set(Keys.flacLevel, it) }
            AudioFormat.AAC -> IntSlider(
                S(R.string.aac_bitrate), s.aacKbps, 64..320, { "${snap32(it)} kbps" },
                S(R.string.higher_bitrates_mean_better_quality),
            ) { vm.set(Keys.aacKbps, snap32(it)) }
            AudioFormat.MP3 -> {
                IntSlider(
                    S(R.string.mp3_bitrate), MP3_RATES.indexOf(s.mp3Kbps).coerceAtLeast(0), 0..MP3_RATES.lastIndex,
                    { "${MP3_RATES[it]} kbps" },
                    S(R.string.constant_bitrate_cbr_320_kbps),
                ) { vm.set(Keys.mp3Kbps, MP3_RATES[it]) }
                Segmented(
                    S(R.string.encoding_quality), listOf(S(R.string.fast), S(R.string.standard), S(R.string.high)),
                    when { s.mp3Quality >= 5 -> 0; s.mp3Quality >= 3 -> 1; else -> 2 },
                ) { vm.set(Keys.mp3Quality, listOf(7, 5, 2)[it]) }
            }
            AudioFormat.WAV -> Text(
                S(R.string.wav_files_are_saved_uncompressed),
                style = FluentTheme.typography.caption1,
            )
        }
        if (s.format == AudioFormat.FLAC || s.format == AudioFormat.MP3) {
            SwitchRow(S(R.string.use_ffmpeg), S(R.string.use_ffmpeg_desc), s.useFfmpeg) { vm.set(Keys.useFfmpeg, it) }
        }
    }
}

@Composable
private fun DrivePage(vm: MainViewModel, s: AppSettings) {
    Section(S(R.string.reading), help = "c2") {
        IntSlider(
            S(R.string.read_speed_2), s.speedX, 0..52, { if (it == 0) S(R.string.max) else "${it}x" },
            S(R.string.slower_speeds_can_help_read),
        ) { vm.set(Keys.speedX, it) }
        IntSlider(
            S(R.string.retries), s.retries, 0..20, { S(R.string.label_4, it) },
            S(R.string.how_many_times_to_retry),
        ) { vm.set(Keys.retries, it) }
        SwitchRow(
            S(R.string.stop_on_error), S(R.string.when_off_unreadable_parts_are),
            s.abortOnError,
        ) { vm.set(Keys.abortOnError, it) }
    }
    Section(S(R.string.advanced)) {
        IntSlider(
            S(R.string.read_offset_correction), s.offsetSamples, -2000..2000, { S(R.string.samples, it) },
            S(R.string.corrects_drives_read_position_offset),
        ) { vm.set(Keys.offsetSamples, it) }
        IntSlider(
            S(R.string.sectors_per_read), s.sectorsPerRead, 1..27, { "$it" },
            S(R.string.you_usually_dont_need_to),
        ) { vm.set(Keys.sectorsPerRead, it) }
        SwitchRow(
            S(R.string.c2_error_detection),
            S(R.string.works_only_on_supported_drives),
            s.useC2,
        ) { vm.set(Keys.useC2, it) }
    }
    Section(S(R.string.cd_playback)) {
        IntSlider(
            S(R.string.drive_speed_during_playback), s.cdPlaySpeed, 1..8, { "${it}x" },
            S(R.string.lower_speeds_make_drive_quieter),
        ) { vm.set(Keys.cdPlaySpeed, it) }
    }
    var confirmReset by remember { mutableStateOf(false) }
    UOutlinedButton({ confirmReset = true }, Modifier.fillMaxWidth()) { Text(S(R.string.reset_cd_drive_settings)) }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(S(R.string.reset_to_defaults)) },
            text = { Text(S(R.string.read_speed_retries_offset_and)) },
            confirmButton = { TextButton({ confirmReset = false; vm.resetDriveSettings() }) { Text(S(R.string.reset_3)) } },
            dismissButton = { TextButton({ confirmReset = false }) { Text(S(R.string.cancel)) } },
        )
    }
}

@Composable
private fun LibraryFoldersPage(vm: MainViewModel, s: AppSettings) {
    val addPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.addLibraryFolder(uri)
    }
    Section(S(R.string.folders_shown_in_library)) {
        Text(
            S(R.string.along_with_your_rip_folder),
            style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
        )
        if (s.outputUri != null) {
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = { Icon(AppIcons.Download, null) },
                headlineContent = { Text(folderLabel(s.outputUri)) },
                supportingContent = { Text(S(R.string.rip_folder)) },
            )
        }
        var removing by remember { mutableStateOf<String?>(null) }
        s.libraryFolders.sorted().forEach { f ->
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = { Icon(AppIcons.Library, null) },
                headlineContent = { Text(folderLabel(f)) },
                trailingContent = {
                    IconButton({ removing = f }) { Icon(FluentIcons.Dismiss, S(R.string.remove_from_library)) }
                },
            )
        }
        removing?.let { f ->
            AlertDialog(
                onDismissRequest = { removing = null },
                title = { Text(S(R.string.remove_from_library_2)) },
                text = {
                    Text(
                        folderLabel(f) + "\n\n" + S(R.string.songs_in_this_folder_will),
                    )
                },
                confirmButton = { TextButton({ removing = null; vm.removeLibraryFolder(f) }) { Text(S(R.string.remove)) } },
                dismissButton = { TextButton({ removing = null }) { Text(S(R.string.cancel)) } },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            UTonalButton({ addPicker.launch(null) }) { Text(S(R.string.add_folder)) }
            UOutlinedButton({ vm.refreshLibrary(fresh = true) }, enabled = !vm.libScanning) { Text(S(R.string.rescan)) }
        }
        Text(
            S(R.string.new_songs_are_added_automatically),
            style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
        )
        if (vm.libScanning && (vm.libFull || vm.libNew > 0)) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(
                if (vm.libFull) S(R.string.rescanning_all_songs, vm.libProgress)
                else S(R.string.loading_new_songs, vm.libProgress),
                style = FluentTheme.typography.caption1,
            )
        }
    }
    if (com.uyatame.ucrt.library.StorageAccess.allFilesSupported) AllFilesSection(vm)
    CacheSection(vm)
}

/** 「すべてのファイルへのアクセス」の許可(任意) */
@Composable
private fun AllFilesSection(vm: MainViewModel) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(com.uyatame.ucrt.library.StorageAccess.allFiles) }
    // 設定画面から戻ってきたときに反映する(アプリの画面に戻ったときに 1 回だけ確かめる)
    LaunchedEffect(vm.resumeTick) {
        val now = com.uyatame.ucrt.library.StorageAccess.allFiles
        if (now != granted) {
            granted = now
            if (now) vm.refreshLibrary(fresh = true)
        }
    }
    Section(S(R.string.all_files_access)) {
        Text(
            S(R.string.allowing_this_lets_app_read),
            style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
        )
        Text(
            if (granted) S(R.string.allowed) else S(R.string.not_allowed),
            style = FluentTheme.typography.body1,
            color = if (granted) FluentTheme.colors.brandForeground1 else FluentTheme.colors.foreground2,
        )
        UTonalButton({
            val sa = com.uyatame.ucrt.library.StorageAccess
            runCatching { ctx.startActivity(sa.requestIntent(ctx)) }
                .onFailure { runCatching { ctx.startActivity(sa.fallbackIntent()) } }
        }) { Text(if (granted) S(R.string.open_settings_to_revoke) else S(R.string.allow)) }
    }
}

/**
 * ロック画面(システムのロックの上に、再生画面を重ねて出す)の項目。解除のスワイプの向きを選べる。
 * アプリがロック画面そのものを置き換えることはできないので、PIN・指紋などの認証はシステムのまま(解除のスワイプで、システムの認証を求める)
 */
@Composable
private fun LockScreenSection(vm: MainViewModel, s: AppSettings) {
    val ctx = LocalContext.current
    // 許可の画面から戻ってきたときに、読み直す
    var notif by remember { mutableStateOf(LockScreen.notificationsAllowed(ctx)) }
    var fsi by remember { mutableStateOf(LockScreen.fullScreenAllowed(ctx)) }
    var overlay by remember { mutableStateOf(LockScreen.canStartFromBackground(ctx)) }
    LaunchedEffect(vm.resumeTick) {
        notif = LockScreen.notificationsAllowed(ctx)
        fsi = LockScreen.fullScreenAllowed(ctx)
        overlay = LockScreen.canStartFromBackground(ctx)
    }
    Section(S(R.string.lock_screen)) {
        // ロック画面のモード: 端末標準(システムのロック画面に再生の操作を出す)か、UCRT の画面を重ねて出すか
        Segmented(S(R.string.lock_mode), listOf(S(R.string.lock_mode_system), S(R.string.lock_mode_custom)), if (s.lockScreen) 1 else 0) {
            vm.set(Keys.lockScreen, it == 1)
        }
        Text(
            S(if (s.lockScreen) R.string.lock_screen_desc else R.string.lock_mode_system_desc),
            style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
        )
        if (s.lockScreen) {
            // 出し方(画面が出ない端末では、ここを変えて試す)
            Segmented(
                S(R.string.lock_launch),
                listOf(S(R.string.lock_launch_auto), S(R.string.lock_launch_direct), S(R.string.lock_launch_fsi)),
                s.lockLaunch.coerceIn(0, 2),
            ) { vm.set(Keys.lockLaunch, it) }
            Text(S(R.string.lock_launch_desc), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
            SwitchRow(S(R.string.lock_when_paused), S(R.string.lock_when_paused_desc), s.lockWhenPaused) { vm.set(Keys.lockWhenPaused, it) }
            SwitchRow(S(R.string.lock_always), S(R.string.lock_always_desc), s.lockAlways) { vm.set(Keys.lockAlways, it) }
            Segmented(
                S(R.string.lock_clock), listOf(S(R.string.lock_clock_top), S(R.string.lock_clock_bottom), S(R.string.lock_clock_none)),
                s.lockClock.coerceIn(0, 2),
            ) { vm.set(Keys.lockClock, it) }
            if (s.lockClock != 2) LockClockColorPicker(s.lockClockColor) { vm.set(Keys.lockClockColor, it) }
            Segmented(
                S(R.string.lock_orientation),
                listOf(S(R.string.lock_orientation_system), S(R.string.lock_orientation_portrait), S(R.string.lock_orientation_landscape), S(R.string.lock_orientation_sensor)),
                s.lockOrientation.coerceIn(0, 3),
            ) { vm.set(Keys.lockOrientation, it) }
            Segmented(S(R.string.lock_tablet), listOf(S(R.string.auto), S(R.string.on), S(R.string.off)), s.lockTablet.coerceIn(0, 2)) { vm.set(Keys.lockTablet, it) }
            Text(S(R.string.lock_tablet_desc), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
            // うまく出ないときの切り分け(コピーして送ってもらう)
            com.uyatame.ucrt.fluent.TextButton({
                val text = LockScreen.diagnose(ctx, vm)
                val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("UCRT lock screen", text))
                android.widget.Toast.makeText(ctx, S(R.string.lock_diagnose_copied), android.widget.Toast.LENGTH_SHORT).show()
            }) { Text(S(R.string.lock_diagnose)) }
            Segmented(
                S(R.string.lock_swipe_direction),
                listOf(S(R.string.lock_swipe_up), S(R.string.lock_swipe_down), S(R.string.lock_swipe_left), S(R.string.lock_swipe_right)),
                s.lockSwipe.coerceIn(0, 3),
            ) { vm.set(Keys.lockSwipe, it) }
            // いちばん確実なのは「他のアプリの上に重ねて表示」の許可(画面が消えたときに、先に出しておける)
            if (overlay) {
                Text(S(R.string.lock_screen_overlay_ok), style = FluentTheme.typography.caption1, color = FluentTheme.colors.brandForeground1)
            } else {
                Text(S(R.string.lock_screen_overlay_need), style = FluentTheme.typography.caption1, color = FluentTheme.colors.dangerForeground1)
                UOutlinedButton({ LockScreen.openOverlaySettings(ctx) }) { Text(S(R.string.lock_screen_overlay_allow)) }
            }
            // 許可が無いときは、画面を点けたときにフルスクリーン通知で出す(通知とフルスクリーン通知の許可が要る)
            if (overlay) {
                // (重ねて表示の許可があれば、通知の許可は要らない)
            } else if (!notif || !fsi) {
                Text(
                    S(if (!notif) R.string.lock_screen_need_notifications else R.string.lock_screen_need_full_screen),
                    style = FluentTheme.typography.caption1, color = FluentTheme.colors.dangerForeground1,
                )
                UOutlinedButton({ LockScreen.openPermissionSettings(ctx) }) { Text(S(R.string.lock_screen_allow)) }
            } else {
                Text(S(R.string.lock_screen_ready), style = FluentTheme.typography.caption1, color = FluentTheme.colors.brandForeground1)
            }
            // 最後に画面が点いたときの結果(出なかったときに、理由が分かるように)
            if (LockScreen.lastStatus.isNotEmpty()) {
                Text(
                    S(R.string.lock_screen_last, LockScreen.lastStatus),
                    style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                )
            }
            // ロックしなくても、見た目と解除のスワイプを確かめられる
            UOutlinedButton({ LockScreen.preview(ctx) }, enabled = vm.player.current != null) {
                Text(S(R.string.lock_screen_preview))
            }
            if (vm.player.current == null) {
                Text(S(R.string.lock_screen_preview_need_track), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
            }
        }
    }
}

/** UCRT をホーム画面(ホームボタンで開くアプリ)として使うための項目。選ぶと、下のバーに「アプリ」(アプリ一覧)が出る */
@Composable
private fun HomeSection(vm: MainViewModel) {
    val ctx = LocalContext.current
    // 既定のホームを選ぶ画面から戻ってきたときに、読み直す
    var isHome by remember { mutableStateOf(HomeApps.isDefaultHome(ctx)) }
    LaunchedEffect(vm.resumeTick) { isHome = HomeApps.isDefaultHome(ctx) }
    Section(S(R.string.home_screen)) {
        Text(
            if (isHome) S(R.string.home_screen_on) else S(R.string.home_screen_off),
            style = FluentTheme.typography.body2,
            color = if (isHome) FluentTheme.colors.brandForeground1 else FluentTheme.colors.foreground2,
        )
        Text(S(R.string.home_screen_desc), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
        UOutlinedButton({ HomeApps.openHomeSettings(ctx) }) { Text(S(R.string.home_screen_choose)) }
    }
    SilentSection(vm)
}

@Composable
private fun DisplayPage(vm: MainViewModel, s: AppSettings) {
    // よく使うもの(テーマ・見た目・言語・アイコン・下のメニュー)を先に、ホーム画面・ロック画面などは「詳しい設定」に
    ThemeSection(vm, s)
    // テーマ「Glass」(など glass のテーマ)を選んでいる間は、設定の「見た目」に関わらずリキッドグラス
    val themeGlass = LocalUiTheme.current.glass
    Section(S(R.string.appearance)) {
        Segmented(S(R.string.ui_style), listOf(S(R.string.ui_style_standard), S(R.string.ui_style_glass)), if (themeGlass) 1 else s.appearance) { vm.set(Keys.appearance, it) }
        Text(
            if (s.appearance == 1 || themeGlass) S(R.string.ui_style_glass_desc) else S(R.string.ui_style_standard_desc),
            style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
        )
        // ガラスのテーマ(Glass など)を選んでいる間は、ここの切り替えは効かない(テーマのほうが優先)
        if (themeGlass) {
            Text(S(R.string.ui_style_theme_glass), style = FluentTheme.typography.caption1, color = FluentTheme.colors.brandForeground1)
        }
        if (s.appearance == 1 || themeGlass) {
            // 透け具合(画面では「透明度」。濃さの逆)
            IntSlider(S(R.string.glass_transparency), 100 - s.glassOpacity, 5..90, { "$it%" }, S(R.string.glass_transparency_desc)) {
                vm.set(Keys.glassOpacity, 100 - it)
            }
            GlassTintPicker(s.glassTint) { vm.set(Keys.glassTint, it) }
        }
        Segmented(S(R.string.theme), listOf(S(R.string.auto), S(R.string.light), S(R.string.dark)), s.themeMode) { vm.set(Keys.themeMode, it) }
        // ダイナミックカラーは Android 12 から
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            SwitchRow(S(R.string.dynamic_color), S(R.string.matches_your_wallpaper_colors), s.dynamicColor) { vm.set(Keys.dynamicColor, it) }
        }
        if (!s.dynamicColor || android.os.Build.VERSION.SDK_INT < 31) {
            ThemeColorPicker(s.themeColor) { vm.set(Keys.themeColor, it) }
        }
        TextColorPicker(s.textColor) { vm.set(Keys.textColor, it) }
        SwitchRow(
            S(R.string.show_artwork_in_lists),
            S(R.string.turn_off_to_skip_loading),
            s.listArt,
        ) { vm.set(Keys.listArt, it) }
        SwitchRow(
            S(R.string.show_artwork_per_song),
            S(R.string.when_a_song_has_its_own_artwork),
            s.trackArt,
        ) { vm.set(Keys.trackArt, it) }
        SwitchRow(
            S(R.string.hide_navigation_bar),
            S(R.string.hides_navigation_bar_at_bottom),
            s.hideNavBar,
        ) { vm.set(Keys.hideNavBar, it) }
        SwitchRow(S(R.string.hide_status_bar), S(R.string.hide_status_bar_desc), s.hideStatusBar) { vm.set(Keys.hideStatusBar, it) }
        Segmented(S(R.string.tablet_mode), listOf(S(R.string.auto), S(R.string.on), S(R.string.off)), s.tabletMode) { vm.set(Keys.tabletMode, it) }
        Text(
            S(R.string.moves_tabs_to_left_side),
            style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
        )
    }
    LanguageSection()
    LauncherIconSection(s)
    NavTabsSection(vm, s)
    MoreSettings {
        if (s.featureOn(Features.HOME)) HomeSection(vm) else SilentSection(vm)
        if (s.featureOn(Features.LOCK_SCREEN)) LockScreenSection(vm, s)
    }
}

/** 再生画面の設定(アンビエントモード・ほかの音楽アプリ) */
@Composable
private fun PlayerScreenPage(vm: MainViewModel, s: AppSettings) {
    // ---- 再生画面に出すもの(情報の表示だけ。操作は隠さない) ----
    Section(S(R.string.player_show)) {
        Text(S(R.string.player_show_desc), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
        val hidden = PlayerShow.parseHidden(s.playerHide)
        for ((id, label) in listOf(
            PlayerShow.FORMAT to R.string.player_show_format, PlayerShow.CHIPS to R.string.player_show_chips,
            PlayerShow.DAR to R.string.player_show_dar, PlayerShow.COUNT to R.string.player_show_count,
        )) {
            SwitchRow(S(label), null, id !in hidden) { vm.set(Keys.playerHide, PlayerShow.toggle(s.playerHide, id, it)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            UOutlinedButton({ vm.set(Keys.playerHide, PlayerShow.encode(PlayerShow.SIMPLE_HIDDEN)) }) { Text(S(R.string.player_show_simple)) }
            UOutlinedButton({ vm.set(Keys.playerHide, "") }) { Text(S(R.string.player_show_all)) }
        }
    }
    Section(S(R.string.ambient_mode)) {
        SwitchRow(
            S(R.string.ambient_mode),
            S(R.string.tints_player_background_to_match),
            s.ambientPlayer,
        ) { vm.set(Keys.ambientPlayer, it) }
        // ぼかしは Android 12 から(それより前の端末では、もともとぼかさずに表示している)
        if (s.ambientPlayer && android.os.Build.VERSION.SDK_INT >= 31) {
            SwitchRow(
                S(R.string.blur_background),
                S(R.string.turn_off_to_show_album),
                s.ambientBlur,
            ) { vm.set(Keys.ambientBlur, it) }
            if (s.ambientBlur) {
                IntSlider(
                    S(R.string.blur_strength), s.ambientBlurLevel, 1..10, { "$it" },
                    S(R.string.blur_strength_desc),
                ) { vm.set(Keys.ambientBlurLevel, it) }
            }
        }
    }
    // 音量の細かさ
    Section(S(R.string.volume)) {
        SwitchRow(S(R.string.fine_volume), S(R.string.fine_volume_desc), s.fineVolume) { vm.set(Keys.fineVolume, it) }
        SwitchRow(S(R.string.auto_resume), S(R.string.auto_resume_desc), s.autoResume) { vm.set(Keys.autoResume, it) }
        SwitchRow(S(R.string.auto_next_list), S(R.string.auto_next_list_desc), s.autoNextList) { vm.set(Keys.autoNextList, it) }
        Segmented(S(R.string.swipe_prev_mode), listOf(S(R.string.swipe_prev_restart), S(R.string.swipe_prev_track)), s.swipePrevMode.coerceIn(0, 1)) {
            vm.set(Keys.swipePrevMode, it)
        }
        Text(S(R.string.swipe_prev_mode_desc), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
        Segmented(S(R.string.usb_volume_step), listOf("1", "2", "4"), listOf(1, 2, 4).indexOf(s.usbVolumeStep).coerceAtLeast(0)) {
            vm.set(Keys.usbVolumeStep, listOf(1, 2, 4)[it])
        }
        Text(S(R.string.usb_volume_step_desc), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
    }
    // Android Auto(試験的)。Google Play から入れていないと、Android Auto の設定を変えないと出てこないので、手順を必ず見せる
    MoreSettings {
        Section(S(R.string.android_auto)) {
            SwitchRow(S(R.string.android_auto), S(R.string.android_auto_desc), s.androidAuto) { vm.set(Keys.androidAuto, it) }
            UCard(
                Modifier.fillMaxWidth(),
                colors = com.uyatame.ucrt.fluent.CardDefaults.cardColors(
                    containerColor = FluentTheme.colors.dangerBackground1, contentColor = FluentTheme.colors.dangerForeground1,
                ),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(S(R.string.android_auto_steps_title), style = FluentTheme.typography.body2Strong)
                    Text(S(R.string.android_auto_steps_why), style = FluentTheme.typography.caption1)
                    listOf(
                        S(R.string.android_auto_step1), S(R.string.android_auto_step2), S(R.string.android_auto_step3),
                        S(R.string.android_auto_step4), S(R.string.android_auto_step5),
                    ).forEachIndexed { i, t ->
                        Row {
                            Text("${i + 1}.", style = FluentTheme.typography.body2, modifier = Modifier.width(22.dp))
                            Text(t, style = FluentTheme.typography.body2)
                        }
                    }
                    Text(S(R.string.android_auto_steps_note), style = FluentTheme.typography.caption1)
                }
            }
        }
    }
    // 再生操作のボタンの並び(左右の入れ替え)
    Section(S(R.string.control_order)) {
        val order = controlOrder(s.controlOrder)
        val names = mapOf('R' to S(R.string.repeat_all), 'P' to S(R.string.previous_track), 'X' to S(R.string.play), 'N' to S(R.string.next_track), 'S' to S(R.string.shuffle_2))
        val icons = mapOf('R' to AppIcons.Repeat, 'P' to AppIcons.SkipPrevious, 'X' to FluentIcons.Play, 'N' to AppIcons.SkipNext, 'S' to AppIcons.Shuffle)
        Text(S(R.string.control_order_desc), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
        order.forEachIndexed { i, c ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icons[c]!!, null, tint = FluentTheme.colors.brandForeground1)
                Spacer(Modifier.width(12.dp))
                Text(names[c]!!, Modifier.weight(1f))
                IconButton({ if (i > 0) vm.set(Keys.controlOrder, order.swap(i, i - 1)) }, enabled = i > 0) { Icon(FluentIcons.ChevronUp, S(R.string.move_up)) }
                IconButton({ if (i < 4) vm.set(Keys.controlOrder, order.swap(i, i + 1)) }, enabled = i < 4) { Icon(FluentIcons.ChevronDown, S(R.string.move_down)) }
            }
        }
        TextButton({ vm.set(Keys.controlOrder, "RPXNS") }) { Text(S(R.string.control_order_reset)) }
    }
    Section(S(R.string.spectrum)) {
        SwitchRow(S(R.string.spectrum), S(R.string.spectrum_desc), s.spectrum) { vm.set(Keys.spectrum, it) }
        if (s.spectrum) {
            Segmented(S(R.string.meter_show), listOf(S(R.string.meter_show_spectrum), S(R.string.meter_show_vu), S(R.string.meter_show_both)), s.meterShow) {
                vm.set(Keys.meterShow, it)
            }
            if (s.meterShow != MeterShow.SPECTRUM) {
                Segmented(S(R.string.vu_style), listOf(S(R.string.vu_style_needle), S(R.string.vu_style_bar)), s.vuStyle) { vm.set(Keys.vuStyle, it) }
                if (s.vuStyle == 0) {
                    Segmented(S(R.string.vu_mode), listOf(S(R.string.vu_mode_vu), S(R.string.vu_mode_peak)), s.vuMode) { vm.set(Keys.vuMode, it) }
                    // 文字盤の色(暖色・寒色・白盤)
                    Segmented(S(R.string.vu_face), listOf(S(R.string.vu_face_warm), S(R.string.vu_face_cool), S(R.string.vu_face_white)), s.vuFace) {
                        vm.set(Keys.vuFace, it)
                    }
                    // 0 VU の基準(1 dB ずつ。音圧の高い曲で振り切れるときは、0 に近づける)
                    IntSlider(S(R.string.vu_ref), s.vuRefDb, 0..30, { "−$it dBFS" }, S(R.string.vu_ref_desc)) { vm.set(Keys.vuRefDb, it) }
                } else {
                    // 赤にする音量(1 dB ずつ)
                    IntSlider(S(R.string.vu_red), s.vuRedDb, 0..30, { "−$it dBFS" }, S(R.string.vu_red_desc)) { vm.set(Keys.vuRedDb, it) }
                    SwitchRow(S(R.string.vu_hold), S(R.string.vu_hold_desc), s.vuHold) { vm.set(Keys.vuHold, it) }
                }
            }
        }
        if (s.spectrum && s.meterShow != MeterShow.VU) {
            ChoiceList(S(R.string.spectrum_style), (0 until SpectrumStyle.COUNT).map { SpectrumStyle.label(it) }, s.spectrumStyle) {
                vm.set(Keys.spectrumStyle, it)
            }
            SwitchRow(S(R.string.spectrum_vocal), S(R.string.spectrum_vocal_desc), s.spectrumVocal) { vm.set(Keys.spectrumVocal, it) }
        }
        // 更新の間隔・遅れ・色は、スペクトラムと VU メーターの両方で使う
        if (s.spectrum) {
            IntSlider(
                S(R.string.spectrum_refresh), s.spectrumRefreshMs, 8..200, { "$it ms (${1000 / it} fps)" },
                S(R.string.spectrum_refresh_desc),
            ) { vm.set(Keys.spectrumRefreshMs, it) }
            IntSlider(
                S(R.string.spectrum_delay), s.spectrumDelayMs, 0..500, { "$it ms" },
                S(R.string.spectrum_delay_desc),
            ) { vm.set(Keys.spectrumDelayMs, (it + 5) / 10 * 10) }
            SpectrumColorPicker(s.spectrumColor) { vm.set(Keys.spectrumColor, it) }
        }
    }
}

/** リキッドグラスの色(0 = テーマに合わせる)。文字の色は、ガラスの上で読みやすいように自動で切り替わる */
@Composable
private fun GlassTintPicker(value: Int, onChange: (Int) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val auto = glassTint()
    if (picking) {
        ColorPickerDialog(
            S(R.string.glass_color), if (value == 0) auto.toArgb() else value, { picking = false }, onChange,
            onReset = { onChange(0) },
        )
    }
    ColorSettingRow(
        S(R.string.glass_color), if (value == 0) S(R.string.glass_color_auto) else hexOf(value) + S(R.string.separator) + S(R.string.glass_color_text_auto),
        if (value == 0) auto else Color(value), value == 0,
    ) { picking = true }
}

/** ロック画面の時計の色(0 = 白) */
@Composable
private fun LockClockColorPicker(value: Int, onChange: (Int) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    if (picking) {
        ColorPickerDialog(
            S(R.string.lock_clock_color), if (value == 0) Color.White.toArgb() else value, { picking = false }, onChange,
            onReset = { onChange(0) },
            preview = { c ->
                // ロック画面に近い、暗い背景の上での見え方
                Box(Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFF202020)).padding(horizontal = 14.dp, vertical = 6.dp)) {
                    Text("12:34", color = Color(c), style = FluentTheme.typography.title1)
                }
            },
        )
    }
    ColorSettingRow(
        S(R.string.lock_clock_color), if (value == 0) S(R.string.lock_clock_color_default) else hexOf(value),
        if (value == 0) Color.White else Color(value), value == 0,
    ) { picking = true }
}

/** スペクトラムアナライザーの色(0 = 再生の画面の強調の色に合わせる) */
@Composable
private fun SpectrumColorPicker(value: Int, onChange: (Int) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val auto = FluentTheme.colors.brandForeground1
    if (picking) {
        ColorPickerDialog(
            S(R.string.spectrum_color), if (value == 0) auto.toArgb() else value, { picking = false }, onChange,
            onReset = { onChange(0) },
        )
    }
    ColorSettingRow(
        S(R.string.spectrum_color), if (value == 0) S(R.string.spectrum_color_auto) else hexOf(value),
        if (value == 0) auto else Color(value), value == 0,
    ) { picking = true }
}

/** キャッシュ(端末の一時的な置き場)の使用量と、種類ごとに消すボタン */
@Composable
private fun CacheSection(vm: MainViewModel) {
    val ctx = LocalContext.current
    var sizes by remember { mutableStateOf<List<Long>?>(null) }
    var rev by remember { mutableIntStateOf(0) }
    LaunchedEffect(rev) {
        sizes = withContext(Dispatchers.IO) {
            val c = ctx.cacheDir
            listOf(
                CacheCleaner.dirSize(java.io.File(c, CacheCleaner.NET_DIR)),
                CacheCleaner.dirSize(java.io.File(c, CacheCleaner.ART_DIR)),
                CacheCleaner.tempSize(c),
            )
        }
    }
    fun mb(n: Long) = String.format(java.util.Locale.ROOT, "%.1f MB", n / 1048576.0)
    val scope = rememberCoroutineScope()
    Section(S(R.string.cache)) {
        Text(S(R.string.cache_desc), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
        val rows = listOf(
            Triple(R.string.cache_net, R.string.cache_net_desc, 0),
            Triple(R.string.cache_art, R.string.cache_art_desc, 1),
            Triple(R.string.cache_temp, R.string.cache_temp_desc, 2),
        )
        for ((title, desc, i) in rows) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(S(title) + "  " + (sizes?.getOrNull(i)?.let { mb(it) } ?: "…"), style = FluentTheme.typography.body1)
                    Text(S(desc), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
                }
                // 作業の一時ファイルは、取り込み・書き込みの最中には消さない
                UOutlinedButton(
                    {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                val c = ctx.cacheDir
                                when (i) {
                                    0 -> CacheCleaner.clearDir(c, CacheCleaner.NET_DIR)
                                    1 -> { CacheCleaner.clearDir(c, CacheCleaner.ART_DIR); com.uyatame.ucrt.library.ArtLoader.clearMisses() }
                                    else -> CacheCleaner.clearTemp(c)
                                }
                            }
                            rev++
                        }
                    },
                    enabled = (sizes?.getOrNull(i) ?: 0L) > 0L && !(i == 2 && vm.busy),
                ) { Text(S(R.string.cache_clear)) }
            }
        }
    }
}

/** 下のメニューに出す画面(出していない画面は、設定のいちばん上から開ける) */
@Composable
private fun NavTabsSection(vm: MainViewModel, s: AppSettings) {
    val shown = NavTabs.parse(s.navTabs)
    Section(S(R.string.nav_menu)) {
        Text(S(R.string.nav_menu_desc), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
        for ((id, label) in listOf(
            NavTabs.LIBRARY to R.string.library, NavTabs.DISC to R.string.disc, NavTabs.STREAMING to R.string.streaming,
            NavTabs.UPSAMPLE to R.string.upsample, NavTabs.AGING to R.string.aging,
        )) {
            // 使わない機能の画面は、選べるものにも出さない
            if (Features.ofNavTab(id)?.let { !s.featureOn(it) } == true) continue
            SwitchRow(S(label), null, id in shown) { vm.set(Keys.navTabs, NavTabs.toggle(s.navTabs, id, it)) }
        }
    }
}

/** ホーム画面のアイコンを選ぶ(プルダウン。今のテーマのおすすめを先頭に出す。どれでも自由に選べる。画面を閉じたときに切り替わる) */
@Composable
private fun LauncherIconSection(s: AppSettings) {
    val ctx = LocalContext.current
    var cur by remember { mutableStateOf(LauncherIcons.current(ctx)) }
    var open by remember { mutableStateOf(false) }
    val rec = LauncherIcons.recommended(s.uiTheme)
    val order = listOf(rec) + LauncherIcons.ids.filter { it != rec }
    @Composable
    fun nameOf(id: String): String = when (id) {
        "default" -> S(R.string.theme_name_sumi)
        "prism" -> S(R.string.theme_name_classic)
        "halo" -> S(R.string.theme_name_stage)
        "amber" -> S(R.string.theme_name_instrument)
        "legacy" -> S(R.string.launcher_icon_legacy)
        else -> {
            val base = id.substringBefore('_')
            val side = if (id.endsWith("_light")) S(R.string.light) else if (id.endsWith("_dark")) S(R.string.dark) else ""
            val n = if (base.startsWith("rainbow")) S(R.string.launcher_icon_rainbow, if (base == "rainbow_ucrt") 1 else 2)
            else S(R.string.launcher_icon_alt, base.removePrefix("ucrt").toIntOrNull() ?: 1)
            if (side.isEmpty()) n else "$n · $side"
        }
    }
    @Composable
    fun Thumb(id: String, size: androidx.compose.ui.unit.Dp) {
        val res = LauncherIcons.preview(id)
        val shape = RoundedCornerShape(size * 0.24f)
        if (res != null) {
            Image(painterResource(res), null, Modifier.size(size).clip(shape))
        } else {
            // 以前のアイコン(背景の色の上に、前景の絵)
            Box(Modifier.size(size).clip(shape).background(colorResource(R.color.ic_launcher_background))) {
                Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize())
            }
        }
    }
    Section(S(R.string.launcher_icon)) {
        Text(S(R.string.launcher_icon_desc), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
        Box {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .border(1.dp, FluentTheme.colors.stroke1, RoundedCornerShape(14.dp))
                    .clickable { open = true }.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Thumb(cur, 44.dp)
                Column(Modifier.weight(1f)) {
                    Text(nameOf(cur), style = FluentTheme.typography.body1)
                    if (cur == rec) Text(S(R.string.launcher_icon_recommended), style = FluentTheme.typography.caption1, color = FluentTheme.colors.brandForeground1)
                }
                Icon(FluentIcons.CaretDown, null)
            }
            DropdownMenu(open, { open = false }) {
                for (id in order) {
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Thumb(id, 36.dp)
                                Column {
                                    Text(nameOf(id), fontWeight = if (id == cur) FontWeight.Bold else FontWeight.Normal)
                                    if (id == rec) Text(S(R.string.launcher_icon_recommended), style = FluentTheme.typography.caption2, color = FluentTheme.colors.brandForeground1)
                                }
                            }
                        },
                        onClick = { cur = id; LauncherIcons.request(ctx, id); open = false },
                    )
                }
            }
        }
    }
}

/** 表示言語(Android 13 から) */
@Composable
private fun LanguageSection() {
    if (AppLanguage.supported) {
        val ctx = LocalContext.current
        var lang by remember { mutableStateOf(AppLanguage.current(ctx)) }
        Section("言語 / Language") {
            val tags = listOf("", "ja", "en")
            val sel = tags.indexOfFirst { lang.startsWith(it) && it.isNotEmpty() }.let { if (it < 0) 0 else it }
            ChoiceList(
                S(R.string.display_language),
                listOf(S(R.string.system_default), "日本語", "English"),
                sel,
            ) { i ->
                lang = tags[i]
                AppLanguage.set(ctx, tags[i])
            }
        }
    }
}

private fun snap32(v: Int): Int = (((v + 16) / 32) * 32).coerceIn(64, 320)

@Composable
private fun LogPage(vm: MainViewModel, s: AppSettings, onBack: () -> Unit) {
    val ctx = LocalContext.current
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize()) {
        PageHeader(S(R.string.log), onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp + barInset()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SwitchRow(S(R.string.verbose_log), S(R.string.also_records_scsi_command_errors), s.verboseLog) { vm.set(Keys.verboseLog, it) }
            UTonalButton({
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("log", vm.logText))
            }) { Text(S(R.string.copy_log)) }
            SelectionContainer {
                Text(
                    if (vm.logText.isEmpty()) S(R.string.nothing_logged_yet) else vm.logText,
                    style = FluentTheme.typography.caption1,
                )
            }
        }
    }
}

private class LicenseInfo(
    val name: String,
    val version: String,
    val copyright: String,
    val license: String,
    val licenseUrl: String,
    val sourceUrl: String?,
    val note: String,
    val asset: String? = null,
)

private const val APACHE = "https://www.apache.org/licenses/LICENSE-2.0"
private const val LGPL21 = "https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html"

private val LICENSES: List<LicenseInfo> get() = listOf(
    LicenseInfo(
        "Uyatame CD Ripping Tool", "", "Copyright (C) 2026 uyatame",
        "GNU General Public License v3.0", "https://www.gnu.org/licenses/gpl-3.0.html",
        com.uyatame.ucrt.meta.MusicBrainz.PROJECT_URL,
        S(R.string.this_app_is_open_source),
        "GPL-3.0.txt",
    ),
    LicenseInfo(
        S(R.string.jump3r_mp3_encoder), "1.0.5",
        S(R.string.java_port_ken_h_ndel),
        S(R.string.gnu_lesser_general_public_license), LGPL21,
        "https://codeberg.org/sciss/jump3r",
        S(R.string.this_app_uses_jump3r_unmodified) +
            S(R.string.source_code_is_available_from) +
            S(R.string.under_lgpl_you_may_use) +
            S(R.string.you_can_use_this_projects) +
            S(R.string.full_text_of_lgpl_v2),
        "LGPL-2.1.txt",
    ),
    LicenseInfo(
        "FFmpeg", "8.1.3", "Copyright (c) 2000-2026 the FFmpeg developers",
        S(R.string.gnu_lesser_general_public_license), LGPL21,
        "https://github.com/FFmpeg/FFmpeg",
        S(R.string.ffmpeg_license_note) + S(R.string.ffmpeg_aac_tables_note) + S(R.string.full_text_of_lgpl_v2),
        "LGPL-2.1.txt",
    ),
    LicenseInfo(
        "LAME", "3.100", "Copyright (c) 1999-2017 The LAME Project",
        S(R.string.gnu_lesser_general_public_license), LGPL21,
        "https://lame.sourceforge.io/",
        S(R.string.lame_license_note),
        "LGPL-2.1.txt",
    ),
    LicenseInfo(
        "minimp3", "", "lieff",
        "CC0 1.0 Universal", "https://creativecommons.org/publicdomain/zero/1.0/",
        "https://github.com/lieff/minimp3",
        S(R.string.minimp3_license_note),
        "CC0-1.0.txt",
    ),
    LicenseInfo(
        "JNA (Java Native Access)", "5.14.0", "Copyright (c) 2007-2024 Timothy Wall and JNA contributors",
        S(R.string.apache_license_2_0_chosen),
        APACHE, "https://github.com/java-native-access/jna",
        S(R.string.used_for_usb_isochronous_transfers),
        "Apache-2.0.txt",
    ),
    LicenseInfo(
        "Spotify App Remote SDK", "0.8.0", "Copyright (c) 2015 Spotify AB",
        "Apache License 2.0", APACHE, "https://github.com/spotify/android-sdk",
        S(R.string.spotify_sdk_license_note),
        "Apache-2.0.txt",
    ),
    LicenseInfo(
        "Gson", "2.10.1", "Copyright 2008 Google Inc.",
        "Apache License 2.0", APACHE, "https://github.com/google/gson", "", "Apache-2.0.txt",
    ),
    LicenseInfo(
        S(R.string.kotlin_standard_library), "2.1.0", "Copyright JetBrains s.r.o. and Kotlin Programming Language contributors",
        "Apache License 2.0", APACHE, "https://github.com/JetBrains/kotlin", "", "Apache-2.0.txt",
    ),
    LicenseInfo(
        "kotlinx.coroutines", "1.9.0", "Copyright JetBrains s.r.o. and contributors",
        "Apache License 2.0", APACHE, "https://github.com/Kotlin/kotlinx.coroutines", "", "Apache-2.0.txt",
    ),
    LicenseInfo(
        "AndroidX(Core / Activity / Lifecycle / DataStore / DocumentFile)", "", "Copyright The Android Open Source Project",
        "Apache License 2.0", APACHE, "https://android.googlesource.com/platform/frameworks/support", "", "Apache-2.0.txt",
    ),
    LicenseInfo(
        "Jetpack Compose", "BOM 2025.04.01", "Copyright The Android Open Source Project",
        "Apache License 2.0", APACHE, "https://android.googlesource.com/platform/frameworks/support", "", "Apache-2.0.txt",
    ),
    LicenseInfo(
        "Bouncy Castle", "1.78.1", "Copyright (c) 2000-2023 The Legion of the Bouncy Castle Inc.",
        "MIT License", "https://www.bouncycastle.org/licence.html", "https://github.com/bcgit/bc-java",
        S(R.string.license_note_bouncycastle), "MIT-BouncyCastle.txt",
    ),
    LicenseInfo(
        "GoAirPlay", "", "Copyright (c) 2026 CrossDarkrix",
        "MIT License", "https://opensource.org/license/mit", "https://github.com/CrossDarkrix/GoAirPlay",
        S(R.string.license_note_goairplay), "MIT-GoAirPlay.txt",
    ),
    LicenseInfo(
        "playfair", "", "EstebanKubata (via shairplay / UxPlay)",
        "GNU General Public License v3.0", "https://www.gnu.org/licenses/gpl-3.0.html", "https://github.com/EstebanKubata/playfair",
        S(R.string.license_note_playfair), "GPL-3.0.txt",
    ),
    LicenseInfo(
        "Fluent UI System Icons / Fluent UI Android", "", "Copyright (c) Microsoft Corporation",
        "MIT License", "https://opensource.org/license/mit", "https://github.com/microsoft/fluentui-system-icons",
        S(R.string.fluent_license_note), "MIT-Fluent.txt",
    ),
    LicenseInfo(
        S(R.string.musicbrainz_track_data), "", "MetaBrainz Foundation and contributors",
        S(R.string.cc0_1_0_core_data), "https://creativecommons.org/publicdomain/zero/1.0/", "https://musicbrainz.org",
        S(R.string.titles_artist_names_and_similar),
        "CC0-1.0.txt",
    ),
    LicenseInfo(
        S(R.string.cover_art_archive_cover_art), "", S(R.string.images_are_copyright_of_their),
        S(R.string.set_by_each_images_rights), "https://coverartarchive.org", "https://coverartarchive.org",
        S(R.string.downloaded_cover_art_is_for),
    ),
    LicenseInfo(
        S(R.string.flac_encoder_mp4_id3_tagging), "", S(R.string.original_implementation_in_this_app),
        "—", "https://xiph.org/flac/", null,
        S(R.string.flac_is_open_royalty_free) +
            S(R.string.are_minimal_implementation_that_lets),
    ),
    LicenseInfo(
        S(R.string.aac_encoder_and_decoders), "", S(R.string.built_into_android),
        S(R.string.provided_by_os), "https://source.android.com/", null,
        S(R.string.aac_encoding_and_playback_use),
    ),
)

@Composable
private fun LicenseTextPage(title: String, asset: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val text by produceState<String?>(null, asset) {
        value = withContext(Dispatchers.IO) {
            runCatching { ctx.assets.open("licenses/$asset").bufferedReader().use { it.readText() } }.getOrNull()
                ?: S(R.string.license_text_not_found_it)
        }
    }
    Column(Modifier.fillMaxSize()) {
        PageHeader(title, onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp + barInset()),
        ) {
            SelectionContainer {
                Text(text ?: S(R.string.loading_2), style = FluentTheme.typography.caption1, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

@Composable
private fun LicensePage(vm: MainViewModel, s: AppSettings, onBack: () -> Unit) {
    val ctx = LocalContext.current
    BackHandler(onBack = onBack)
    var open by remember { mutableStateOf<LicenseInfo?>(null) }
    var reading by remember { mutableStateOf<LicenseInfo?>(null) }
    fun browse(url: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }
    val r = reading
    if (r != null && r.asset != null) {
        BackHandler { reading = null }
        LicenseTextPage(r.license, r.asset) { reading = null }
        return
    }
    Column(Modifier.fillMaxSize()) {
        PageHeader(S(R.string.about_this_app), onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp + barInset()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Section("Uyatame CD Ripping Tool (UCRT)") {
                Text(S(R.string.version) + BuildConfigVersion.name(ctx), style = FluentTheme.typography.body2)
                Text(
                    S(R.string.rip_and_play_audio_cds),
                    style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                )
            }
            Section(S(R.string.updates)) {
                SwitchRow(
                    S(R.string.check_for_updates_at_startup),
                    S(R.string.update_check_desc_inapp),
                    s.updateCheck,
                ) { vm.set(Keys.updateCheck, it) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UTonalButton({ vm.checkUpdate(manual = true) }, enabled = !vm.updateChecking) {
                        Text(if (vm.updateChecking) S(R.string.checking) else S(R.string.check_now))
                    }
                    TextButton({ browse(com.uyatame.ucrt.meta.UpdateCheck.RELEASES_PAGE) }) { Text(S(R.string.releases_page)) }
                }
            }
            Text(
                S(R.string.licenses_2), style = FluentTheme.typography.body1Strong,
                color = FluentTheme.colors.brandForeground1, modifier = Modifier.padding(start = 4.dp, top = 4.dp),
            )
            UCard(Modifier.fillMaxWidth()) {
                LICENSES.forEachIndexed { i, l ->
                    if (i > 0) HorizontalDivider()
                    ListItem(
                        modifier = Modifier.clickable { open = l },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text(l.name) },
                        supportingContent = { Text(l.license) },
                        trailingContent = { Icon(FluentIcons.ChevronRight, null) },
                    )
                }
            }
            Text(
                S(R.string.included_license_texts), style = FluentTheme.typography.body1Strong,
                color = FluentTheme.colors.brandForeground1, modifier = Modifier.padding(start = 4.dp, top = 4.dp),
            )
            UCard(Modifier.fillMaxWidth()) {
                LICENSES.filter { it.asset != null }.distinctBy { it.asset }.forEachIndexed { i, l ->
                    if (i > 0) HorizontalDivider()
                    ListItem(
                        modifier = Modifier.clickable { reading = l },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text(l.license) },
                        trailingContent = { Icon(FluentIcons.ChevronRight, null) },
                    )
                }
            }
        }
    }
    val l = open
    if (l != null) {
        AlertDialog(
            onDismissRequest = { open = null },
            confirmButton = { TextButton({ open = null }) { Text(S(R.string.close)) } },
            dismissButton = {
                TextButton({
                    if (l.asset != null) { open = null; reading = l } else browse(l.licenseUrl)
                }) { Text(if (l.asset != null) S(R.string.full_license_text) else S(R.string.official_site)) }
            },
            title = { Text(l.name) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (l.version.isNotEmpty()) Text(S(R.string.version_2, l.version), style = FluentTheme.typography.body2)
                    Text(S(R.string.copyright, l.copyright), style = FluentTheme.typography.body2)
                    Text(S(R.string.license, l.license), style = FluentTheme.typography.body2)
                    if (l.note.isNotEmpty()) Text(l.note, style = FluentTheme.typography.caption1)
                    if (l.sourceUrl != null) {
                        TextButton({ browse(l.sourceUrl) }) { Text(S(R.string.view_source_code_website)) }
                    }
                }
            },
        )
    }
}

/** テーマの色を選ぶ(見本から選ぶか、色相と鮮やかさを動かして決める) */
@Composable
private fun ThemeColorPicker(value: Int, onChange: (Int) -> Unit) {
    val std = ThemeColors.DEFAULT_SEED
    var picking by remember { mutableStateOf(false) }
    if (picking) {
        ColorPickerDialog(
            S(R.string.theme_color), if (value == 0) std else value, { picking = false }, onChange,
            onReset = { onChange(0) },
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(S(R.string.theme_color), style = FluentTheme.typography.body1)
        Text(
            S(R.string.used_when_dynamic_color_is),
            style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            for (c in ThemeColors.presets) {
                val sel = c == value
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(Color(if (c == 0) std else c))
                        .then(if (sel) Modifier.border(3.dp, FluentTheme.colors.foreground1, CircleShape) else Modifier)
                        .clickable { onChange(c) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (c == 0) Text(S(R.string.default_label), color = Color.White, style = FluentTheme.typography.caption2, fontSize = 9.sp, maxLines = 1, softWrap = false)
                }
            }
        }
        // 見本にない色は、カラーピッカーで自由に選ぶ
        val custom = value != 0 && value !in ThemeColors.presets
        ColorSettingRow(
            S(R.string.pick_any_color), if (custom) hexOf(value) else S(R.string.pick_any_color_desc),
            Color(if (value == 0) std else value), false,
        ) { picking = true }
    }
}

/** 文字の色(カラーピッカーで選ぶ。背景と近くて読みにくいときは知らせる) */
@Composable
private fun TextColorPicker(value: Int, onChange: (Int) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val scheme = FluentTheme.colors
    if (picking) {
        ColorPickerDialog(
            S(R.string.text_color), if (value == 0) scheme.foreground1.toArgb() else value, { picking = false }, onChange,
            onReset = { onChange(0) },
            preview = { c ->
                // 今の背景の上での見え方
                Box(
                    Modifier.clip(RoundedCornerShape(8.dp)).background(scheme.background1)
                        .border(1.dp, scheme.stroke1, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                ) { Text(S(R.string.text_sample), color = Color(c), style = FluentTheme.typography.body1Strong) }
            },
        )
    }
    ColorSettingRow(
        S(R.string.text_color),
        if (value == 0) S(R.string.text_color_default) else hexOf(value),
        if (value == 0) scheme.foreground1 else Color(value), value == 0,
    ) { picking = true }
    if (value != 0 && contrast(Color(value), scheme.background1) < 3f) {
        Text(S(R.string.text_color_low_contrast), style = FluentTheme.typography.caption1, color = scheme.dangerForeground1)
    }
}

/** 2 つの色の明るさの比(1〜21。4.5 以上なら本文として読みやすい) */
private fun contrast(a: Color, b: Color): Float {
    val la = a.luminance() + 0.05f
    val lb = b.luminance() + 0.05f
    return maxOf(la, lb) / minOf(la, lb)
}

/** ほかの音楽アプリ(ストリーミングサービスなど)の再生の表示・操作と、「通知へのアクセス」の許可 */
@Composable
internal fun ExternalMediaSection(vm: MainViewModel, s: AppSettings) {
    val ctx = LocalContext.current
    val ext = com.uyatame.ucrt.player.ExternalMedia
    // 許可の画面から戻ってきたときの反映は、MainActivity.onResume が行う(ここで 1 秒ごとに確かめると、
    // 開いている間ずっと、ほかのアプリの再生の情報を読み直して画面を描き直すことになり重い)
    LaunchedEffect(s.externalMedia) { ext.setEnabled(ctx, s.externalMedia) }
    Section(S(R.string.other_music_apps)) {
        SwitchRow(S(R.string.show_other_apps_playback), S(R.string.other_apps_playback_desc), s.externalMedia) {
            vm.set(Keys.externalMedia, it)
        }
        if (s.externalMedia) {
            Text(S(R.string.notification_access), style = FluentTheme.typography.body1)
            Text(
                S(R.string.notification_access_desc),
                style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
            )
            Text(
                if (ext.permitted) S(R.string.allowed) else S(R.string.not_allowed),
                style = FluentTheme.typography.body1,
                color = if (ext.permitted) FluentTheme.colors.brandForeground1 else FluentTheme.colors.foreground2,
            )
            UTonalButton({ ext.openPermissionSettings(ctx) }) {
                Text(if (ext.permitted) S(R.string.open_settings_to_revoke) else S(R.string.allow))
            }
            // Android 13 以降、GitHub などから入れたアプリは「制限付き設定」を許可するまで、通知へのアクセスをオンにできない
            if (!ext.permitted && android.os.Build.VERSION.SDK_INT >= 33) {
                Text(
                    S(R.string.restricted_settings_help),
                    style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                )
                TextButton({
                    runCatching {
                        ctx.startActivity(
                            android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                .setData(android.net.Uri.fromParts("package", ctx.packageName, null))
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }) { Text(S(R.string.open_app_info)) }
            }
        }
        Text(
            S(R.string.streaming_trademark_note),
            style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
        )
    }
}


private fun String.swap(a: Int, b: Int): String = toCharArray().also { val t = it[a]; it[a] = it[b]; it[b] = t }.concatToString()

/**
 * 設定のプロファイル: 今の設定を名前を付けて保存し、あとで切り替える。ファイルへの書き出し・読み込み(バックアップ・機種変更・共有)も
 */
@Composable
private fun ProfilesPage(vm: MainViewModel) {
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var gen by remember { mutableStateOf(0) }
    val profiles by androidx.compose.runtime.produceState(emptyList<com.uyatame.ucrt.data.SettingsProfiles.Profile>(), gen) {
        value = com.uyatame.ucrt.data.SettingsProfiles.list(ctx)
    }
    var naming by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    fun toast(id: Int) = android.widget.Toast.makeText(ctx, S(id), android.widget.Toast.LENGTH_SHORT).show()
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        if (u != null) scope.launch {
            val ok = runCatching {
                val o = com.uyatame.ucrt.data.SettingsProfiles.export(ctx)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(u, "wt")?.use { it.write(o.toString(1).toByteArray()) } ?: error("open")
                }
            }.isSuccess
            toast(if (ok) R.string.profiles_exported else R.string.profiles_failed)
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) scope.launch {
            val ok = runCatching {
                val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    ctx.contentResolver.openInputStream(u)?.use { readAtMost(it, 4 * 1024 * 1024) }?.toString(Charsets.UTF_8) ?: error("open")
                }
                com.uyatame.ucrt.data.SettingsProfiles.apply(ctx, org.json.JSONObject(text))
            }.getOrDefault(false)
            toast(if (ok) R.string.profiles_applied else R.string.profiles_bad_file)
        }
    }
    if (naming) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text(S(R.string.profiles_save_current)) },
            text = { com.uyatame.ucrt.fluent.OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(S(R.string.profiles_name)) }) },
            confirmButton = {
                TextButton({
                    naming = false
                    scope.launch { com.uyatame.ucrt.data.SettingsProfiles.save(ctx, name); gen++; toast(R.string.profiles_saved) }
                }, enabled = name.isNotBlank()) { Text(S(R.string.save)) }
            },
            dismissButton = { TextButton({ naming = false }) { Text(S(R.string.cancel)) } },
        )
    }
    confirm?.let { (msg, act) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            text = { Text(msg) },
            confirmButton = { TextButton({ confirm = null; act() }) { Text(S(R.string.ok)) } },
            dismissButton = { TextButton({ confirm = null }) { Text(S(R.string.cancel)) } },
        )
    }
    Text(S(R.string.profiles_intro), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
    Section(S(R.string.profiles)) {
        if (profiles.isEmpty()) {
            Text(S(R.string.profiles_none), style = FluentTheme.typography.body2, color = FluentTheme.colors.foreground2)
        }
        val fmt = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT) }
        for (p in profiles) {
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text(p.name, style = FluentTheme.typography.body1)
                if (p.savedAt > 0) Text(fmt.format(java.util.Date(p.savedAt)), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UTonalButton({
                        confirm = S(R.string.profiles_apply_confirm, p.name) to {
                            scope.launch { toast(if (com.uyatame.ucrt.data.SettingsProfiles.load(ctx, p.id)) R.string.profiles_applied else R.string.profiles_failed) }
                        }
                    }) { Text(S(R.string.profiles_apply)) }
                    TextButton({
                        confirm = S(R.string.profiles_overwrite_confirm, p.name) to {
                            scope.launch { com.uyatame.ucrt.data.SettingsProfiles.save(ctx, p.name, p.id); gen++; toast(R.string.profiles_saved) }
                        }
                    }) { Text(S(R.string.profiles_overwrite)) }
                    TextButton({
                        confirm = S(R.string.delete_2, p.name) to { scope.launch { com.uyatame.ucrt.data.SettingsProfiles.delete(ctx, p.id); gen++ } }
                    }) { Text(S(R.string.delete)) }
                }
            }
        }
        UOutlinedButton({ naming = true }) { Text(S(R.string.profiles_save_current)) }
    }
    Section(S(R.string.profiles_file)) {
        Text(S(R.string.profiles_file_desc), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            UOutlinedButton({ exporter.launch("UCRT_settings.json") }) { Text(S(R.string.profiles_export)) }
            UOutlinedButton({
                confirm = S(R.string.profiles_import_confirm) to { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
            }) { Text(S(R.string.profiles_import)) }
        }
    }
}

/** サイレントモード: 通知音・着信音などを止めて、音楽だけを鳴らす(ホーム画面にしている間だけ・いつも) */
@Composable
private fun SilentSection(vm: MainViewModel) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val silent = remember { com.uyatame.ucrt.player.SilentMode(ctx) }
    var access by remember { mutableStateOf(silent.hasPolicyAccess) }
    var active by remember { mutableStateOf(silent.isActive) }
    LaunchedEffect(vm.resumeTick, s.silentMode) {
        access = silent.hasPolicyAccess
        kotlinx.coroutines.delay(300)
        active = silent.isActive
    }
    Section(S(R.string.silent_mode)) {
        Segmented(
            S(R.string.silent_mode_when),
            listOf(S(R.string.off), S(R.string.silent_mode_home), S(R.string.silent_mode_always)),
            s.silentMode.coerceIn(0, 2),
        ) { vm.set(Keys.silentMode, it) }
        Text(S(R.string.silent_mode_desc), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
        if (s.silentMode != 0) {
            Text(
                S(if (active) R.string.silent_mode_now_on else R.string.silent_mode_now_off),
                style = FluentTheme.typography.caption1,
                color = if (active) FluentTheme.colors.brandForeground1 else FluentTheme.colors.foreground2,
            )
        }
        // おやすみモードの方式を使うための許可(無くても、音量を 0 にする方式で動く)
        Text(
            S(if (access) R.string.silent_mode_dnd_ok else R.string.silent_mode_dnd_need),
            style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
        )
        if (!access) {
            UOutlinedButton({
                runCatching { ctx.startActivity(silent.policyAccessIntent().addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Text(S(R.string.silent_mode_dnd_allow)) }
        }
    }
}

/** 聴いた曲の記録(ListenBrainz): オン・オフと、ユーザートークン */
@Composable
private fun ListenBrainzPage(vm: MainViewModel, s: AppSettings) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf(s.lbToken) }
    // 確かめた結果(null = まだ。"" = 使えない。それ以外 = ユーザー名。"\u0000" = つながらない)
    var check by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    Text(S(R.string.lb_desc), style = FluentTheme.typography.body2, color = FluentTheme.colors.foreground2)
    UCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SwitchRow(S(R.string.lb_enable), null, s.lbEnabled) { vm.set(Keys.lbEnabled, it) }
            OutlinedTextField(
                token, { token = it.trim(); check = null },
                Modifier.fillMaxWidth(),
                label = { Text(S(R.string.lb_token)) },
                supportingText = { Text(S(R.string.lb_token_hint)) },
                singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                UButton(
                    {
                        vm.set(Keys.lbToken, token)
                        checking = true
                        scope.launch {
                            check = withContext(Dispatchers.IO) {
                                runCatching { com.uyatame.ucrt.meta.ListenBrainz.validate(token) ?: "" }.getOrDefault("\u0000")
                            }
                            checking = false
                            if (check?.let { it.isNotEmpty() && it != "\u0000" } == true) vm.scrobbler.flush()
                        }
                    },
                    enabled = token.isNotBlank() && !checking,
                ) { Text(S(R.string.lb_check)) }
                UOutlinedButton({
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://listenbrainz.org/settings/"))) }
                }) { Text(S(R.string.lb_open_site)) }
            }
            if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
            check?.let { c ->
                val (msg, ok) = when (c) {
                    "" -> S(R.string.lb_invalid) to false
                    "\u0000" -> S(R.string.lb_offline) to false
                    else -> S(R.string.lb_valid, c) to true
                }
                Text(msg, style = FluentTheme.typography.body2Strong, color = if (ok) FluentTheme.colors.successForeground1 else FluentTheme.colors.dangerForeground1)
            }
            if (vm.scrobbler.pending > 0) {
                Text(S(R.string.lb_pending, vm.scrobbler.pending), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
            }
            if (vm.scrobbler.lastResult == com.uyatame.ucrt.meta.ListenBrainz.Result.BAD_TOKEN) {
                Text(S(R.string.lb_bad_token_now), style = FluentTheme.typography.caption1, color = FluentTheme.colors.dangerForeground1)
            }
        }
    }
}
