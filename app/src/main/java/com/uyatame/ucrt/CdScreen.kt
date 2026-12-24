package com.uyatame.ucrt

import androidx.compose.foundation.layout.widthIn
import com.uyatame.ucrt.glass.GlassTopFrame
import com.uyatame.ucrt.glass.topInset
import com.uyatame.ucrt.glass.artBlurHeader
import com.uyatame.ucrt.fluent.FluentIcons
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.sp
import com.uyatame.ucrt.fluent.DropdownMenu
import com.uyatame.ucrt.fluent.DropdownMenuItem
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import com.uyatame.ucrt.fluent.AlertDialog
import com.uyatame.ucrt.fluent.RadioButton
import com.uyatame.ucrt.fluent.AssistChip
import com.uyatame.ucrt.fluent.Button
import com.uyatame.ucrt.fluent.Card
import com.uyatame.ucrt.fluent.CardDefaults
import com.uyatame.ucrt.fluent.Checkbox
import com.uyatame.ucrt.fluent.FilledTonalButton
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.IconButton
import com.uyatame.ucrt.fluent.LinearProgressIndicator
import com.uyatame.ucrt.fluent.ListItem
import com.uyatame.ucrt.fluent.ListItemDefaults
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.OutlinedTextField
import com.uyatame.ucrt.fluent.Text
import com.uyatame.ucrt.fluent.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.fluent.HorizontalDivider
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import com.uyatame.ucrt.fluent.ModalBottomSheet
import com.uyatame.ucrt.fluent.rememberModalBottomSheetState
import androidx.compose.ui.text.input.ImeAction
import com.uyatame.ucrt.library.UNKNOWN_ALBUM
import com.uyatame.ucrt.library.UNKNOWN_ARTIST
import com.uyatame.ucrt.meta.ReleaseCandidate
import com.uyatame.ucrt.data.qualityLabel

@Composable
fun CdScreen(vm: MainViewModel, s: AppSettings, onOpenSettings: (page: Int) -> Unit) {
    var showEdit by remember { mutableStateOf(false) }
    var showQuality by remember { mutableStateOf(false) }
    var confirmUnknown by remember { mutableStateOf(false) }
    val audio = vm.audioTracks
    // 保存先が未設定なら、その場でフォルダを選んで取り込みを始める
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            vm.setOutputFolder(uri)
            vm.prepareRip(uri.toString())
        }
    }
    val requestRip: () -> Unit = {
        when {
            vm.audioTracks.none { vm.selected[it.number] == true } -> vm.snack = S(R.string.select_tracks_to_rip)
            vm.meta?.title == null || vm.meta?.title == UNKNOWN_ALBUM -> confirmUnknown = true
            s.outputUri == null -> folderPicker.launch(null)
            else -> vm.prepareRip()
        }
    }

    // 曲情報の編集は画面いっぱいに出す(ダイアログだと狭くて入力しにくいため)
    if (showEdit && vm.meta != null) {
        EditMetaPage(vm, s) { showEdit = false }
        return
    }

    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        if (u != null) vm.pickCdCover(u)
    }
    // 見出し(ガラスのときは上の帯に、オフのときは一覧といっしょにスクロールする)
    val headTop: @Composable () -> Unit = {
        ScreenHeader(S(R.string.disc)) {
            IconButton({ vm.eject() }, Modifier.size(44.dp), enabled = vm.connected && !vm.busy) { Icon(AppIcons.Eject, S(R.string.eject)) }
            // 「…」: このディスク / 書き込み / ドライブ
            var more by remember { mutableStateOf(false) }
            Box {
                IconButton({ more = true }, Modifier.size(44.dp)) { Icon(FluentIcons.MoreVertical, S(R.string.more_options)) }
                DropdownMenu(more, { more = false }) {
                    val has = vm.connected && audio.isNotEmpty()
                    DropdownMenuItem(
                        text = { Text(S(R.string.reload_disc)) }, leadingIcon = { Icon(FluentIcons.ArrowClockwise, null) },
                        enabled = vm.connected && !vm.busy && !vm.discBusy, onClick = { more = false; vm.refreshDisc() },
                    )
                    DropdownMenuItem(
                        text = { Text(S(R.string.matches_and_search)) }, leadingIcon = { Icon(FluentIcons.Search, null) },
                        enabled = has && !vm.busy, onClick = { more = false; vm.openChooser() },
                    )
                    // 自分で入力した曲情報(MusicBrainz から取ったものでないとき)は、MusicBrainz に登録できる
                    if (vm.meta != null && vm.meta?.releaseId == null) {
                        DropdownMenuItem(
                            text = { Text(S(R.string.mb_upload)) }, leadingIcon = { Icon(AppIcons.Upload, null) },
                            enabled = has && !vm.busy && !vm.metaSearching && !vm.mbUploadBusy, onClick = { more = false; vm.uploadToMusicBrainz() },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(S(R.string.disc_pick_cover)) }, leadingIcon = { Icon(AppIcons.Album, null) },
                        enabled = has && !vm.busy,
                        onClick = { more = false; pickCover.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    )
                    HorizontalDivider()
                    // 空の CD-R に、この CD と同じ内容を書く
                    DropdownMenuItem(
                        text = { Text(S(R.string.copy_cd)) }, leadingIcon = { Icon(AppIcons.Album, null) },
                        enabled = has && !vm.busy && !vm.discBusy, onClick = { more = false; vm.startCopy() },
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(S(R.string.disc_rip_settings)) }, leadingIcon = { Icon(AppIcons.Tune, null) },
                        onClick = { more = false; showQuality = true },
                    )
                    DropdownMenuItem(
                        text = { Text(S(R.string.disc_log)) }, leadingIcon = { Icon(FluentIcons.Info, null) },
                        onClick = { more = false; onOpenSettings(6) },
                    )
                }
            }
        }
    }
    val glassTop = com.uyatame.ucrt.glass.LocalGlass.current.on
    GlassTopFrame({ Box(Modifier.padding(horizontal = 16.dp)) { headTop() } }, inline = true) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = topInset(), bottom = 24.dp + barInset()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                if (!glassTop) headTop()
            }
            when {
                !vm.connected -> item {
                    EmptyState(
                        AppIcons.Album, S(R.string.no_drive_connected),
                        S(R.string.connect_external_drive_over_usb, vm.status),
                        S(R.string.search_again),
                    ) { vm.scan() }
                }
                audio.isEmpty() -> item {
                    if (vm.discBusy) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            LinearProgressIndicator(Modifier.width(160.dp))
                            Spacer(Modifier.size(16.dp))
                            Text(S(R.string.reading_disc), style = FluentTheme.typography.body1)
                        }
                    } else {
                        val loading = vm.discText == S(R.string.loading_disc)
                        EmptyState(
                            AppIcons.Album,
                            vm.discText.ifEmpty { S(R.string.insert_disc) },
                            if (loading) S(R.string.wait_few_seconds_while_disc)
                            else S(R.string.audio_cds_are_read_automatically) +
                                "\n" + S(R.string.if_nothing_appears_tap_reload),
                            S(R.string.reload),
                        ) { vm.refreshDisc() }
                    }
                }
                else -> {
                    item { DiscTop(vm, { showEdit = true }) }
                    // 取り込む・再生と設定の 1 行 → 取り込み中は進み具合 → 取り込み後は結果
                    item {
                        val r = vm.ripResult
                        when {
                            vm.busy -> RipProgressCard(vm, s)
                            r != null -> RipResultCard(vm, r, onOpenSettings)
                            else -> RipActions(vm, s, requestRip) { showQuality = true }
                        }
                    }
                    item {
                        val total = audio.sumOf { it.endLba - it.startLba }
                        Row(Modifier.fillMaxWidth().padding(top = 12.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                S(R.string.disc_tracks_total, audio.size, fmtTime(total)), style = FluentTheme.typography.body2,
                                color = FluentTheme.colors.foreground2, modifier = Modifier.weight(1f),
                            )
                            val all = audio.all { vm.selected[it.number] == true }
                            TextButton({ vm.selectAll(!all) }, enabled = !vm.busy) { Text(if (all) S(R.string.deselect_all) else S(R.string.select_all)) }
                        }
                    }
                    // 取り込み中・取り込み後は、チェックの代わりに状態の印を出す
                    val marks = vm.busy || vm.ripResult != null
                    items(audio, key = { it.number }) { t -> DiscTrackRow(vm, t, marks) }
                }
            }
            if (vm.connected) {
                item {
                    Text(
                        vm.driveName, style = FluentTheme.typography.caption1,
                        color = FluentTheme.colors.foreground2, modifier = Modifier.padding(top = 16.dp, start = 4.dp),
                    )
                }
            }
        }
    }

    if (vm.showChooser) MetaChooserDialog(vm)
    if (confirmUnknown) {
        AlertDialog(
            scroll = true,
            onDismissRequest = { confirmUnknown = false },
            title = { Text(S(R.string.no_track_info)) },
            text = {
                Text(
                    S(R.string.tracks_will_be_named_track),
                )
            },
            confirmButton = {
                TextButton({
                    confirmUnknown = false
                    if (s.outputUri == null) folderPicker.launch(null) else vm.prepareRip()
                }) { Text(S(R.string.rip_anyway)) }
            },
            dismissButton = {
                TextButton({ confirmUnknown = false; vm.openChooser() }) { Text(S(R.string.choose_track_info)) }
            },
        )
    }
    vm.ripPlan?.let { RipConfirmDialog(vm, s, it) }
    if (showQuality) {
        AlertDialog(
            onDismissRequest = { showQuality = false },
            confirmButton = { TextButton({ showQuality = false }) { Text(S(R.string.close)) } },
            title = { Text(S(R.string.rip_quality)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { QualityOptions(vm, s) } },
        )
    }
}

/**
 * 上の部分: ジャケット 120(タップで写真から選ぶ)を左、右にアルバム名・アーティスト・年・曲数・時間と、曲情報の出どころ。
 * 右上に鉛筆(曲情報を編集)。地はジャケットの色を左上から薄く敷く
 */
@Composable
private fun DiscTop(vm: MainViewModel, onEdit: () -> Unit) {
    val audio = vm.audioTracks
    val totalSec = audio.sumOf { it.endLba - it.startLba }
    val year = vm.meta?.date?.take(4).orEmpty()
    val cover = vm.cdCover
    val tint by androidx.compose.runtime.produceState<Color?>(null, cover) {
        value = cover?.let { c -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { dominantColor(c) }.getOrNull() } }
    }
    val dark = FluentTheme.colors.background1.luminance() < 0.5f
    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        if (u != null) vm.pickCdCover(u)
    }
    // ガラスのときは、上の地をジャケットのぼかし(静止画)にする
    val coverBlur = com.uyatame.ucrt.glass.rememberArtBlurHeader(cover)
    val wash = if (coverBlur != null) Modifier.artBlurHeader(coverBlur, FluentTheme.colors.background1) else tint?.let { c ->
        Modifier.background(
            Brush.linearGradient(listOf(c.copy(alpha = if (dark) 0.40f else 0.26f), Color.Transparent), start = androidx.compose.ui.geometry.Offset.Zero),
        )
    } ?: Modifier
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).then(wash).padding(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        CoverBox(
            cover,
            Modifier.size(120.dp).clip(RoundedCornerShape(6.dp)).clickable(enabled = !vm.busy) {
                pickCover.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            6.dp,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                vm.albumTitle, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable(enabled = !vm.busy) { vm.openChooser() },
            )
            Text(vm.albumArtist, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = FluentTheme.colors.foreground2)
            Text(
                listOf(year, S(R.string.tracks, audio.size), fmtTime(totalSec)).filter { it.isNotEmpty() }.joinToString(S(R.string.label_5)),
                fontSize = 12.sp, color = FluentTheme.colors.foreground2,
            )
            if (vm.metaSearching) LinearProgressIndicator(Modifier.width(120.dp).padding(top = 4.dp))
            // 曲情報の出どころ(タップで候補)
            Text(
                vm.metaStatus.ifEmpty { S(R.string.tap_to_choose_different_track) }, fontSize = 12.sp, color = FluentTheme.colors.brandForeground1,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp).clickable(enabled = !vm.busy) { vm.openChooser() },
            )
        }
        IconButton(onEdit, Modifier.size(44.dp), enabled = !vm.busy) { Icon(FluentIcons.Edit, S(R.string.edit_track_info)) }
    }
}

/** 「取り込む」(塗り)と「再生」(枠線)、その下に形式と保存先の 1 行(タップで取り込みの設定) */
@Composable
private fun RipActions(vm: MainViewModel, s: AppSettings, onRip: () -> Unit, onSettings: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        if (com.uyatame.ucrt.glass.LocalGlass.current.on) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // Liquid Glass: 「取り込む」は青いガラスのカプセル
            com.uyatame.ucrt.glass.GlassButton(onRip, AppIcons.Download, S(R.string.rip), Modifier.weight(1.4f), blue = true, enabled = !vm.busy && !vm.discBusy)
            com.uyatame.ucrt.glass.GlassButton({ vm.playCd() }, FluentIcons.Play, S(R.string.play), Modifier.weight(1f), enabled = !vm.busy)
        } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            UButton(onRip, Modifier.weight(1.4f).heightIn(min = 48.dp), enabled = !vm.busy && !vm.discBusy) {
                Icon(AppIcons.Download, null, Modifier.size(18.dp))
                Text(S(R.string.rip))
            }
            UOutlinedButton({ vm.playCd() }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = !vm.busy) {
                Icon(FluentIcons.Play, null, Modifier.size(18.dp))
                Text(S(R.string.play))
            }
        }
        Text(
            s.qualityLabel() + "  |  " + (s.outputUri?.let { folderLabel(it) } ?: S(R.string.disc_dest_unset)),
            style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onSettings)
                .padding(horizontal = 4.dp, vertical = 8.dp),
        )
    }
}

/** 取り込み中: 「取り込み中 5 / 12」「残り 約4分 ・ FLAC」、中止、太さ 4 のバー */
@Composable
private fun RipProgressCard(vm: MainViewModel, s: AppSettings) {
    val p = vm.ripOverall
    val elapsed = System.currentTimeMillis() - vm.ripStartMs
    val eta = if (p > 0.03f && vm.ripStartMs > 0) ((elapsed / p) * (1 - p)).toLong() else -1L
    var confirmCancel by remember { mutableStateOf(false) }
    if (confirmCancel) {
        AlertDialog(
            scroll = true,
            onDismissRequest = { confirmCancel = false },
            title = { Text(S(R.string.stop_ripping)) },
            text = { Text(S(R.string.track_being_ripped_wont_be)) },
            confirmButton = { TextButton({ confirmCancel = false; vm.cancelRip() }) { Text(S(R.string.stop_2)) } },
            dismissButton = { TextButton({ confirmCancel = false }) { Text(S(R.string.continue_label)) } },
        )
    }
    UCard(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(S(R.string.disc_ripping_n, (vm.ripIndex + 1).coerceAtMost(vm.ripCount), vm.ripCount), style = FluentTheme.typography.body1Strong)
                    Text(
                        listOfNotNull(if (eta >= 0) S(R.string.disc_left, fmtMs(eta)) else null, s.format.name).joinToString(S(R.string.label_5)),
                        style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                    )
                }
                TextButton({ confirmCancel = true }) { Text(S(R.string.stop)) }
            }
            UProgress({ p }, Modifier.fillMaxWidth().height(4.dp).padding(top = 0.dp, end = 8.dp))
        }
    }
}

/**
 * 取り込み後の結果。エラーなしは「12曲を取り込みました」、エラーありは赤の印と曲ごとのエラーの数。
 * アルバムを開く・取り出す(または取り込み直す)・ログ。✕ で閉じると、取り込むボタンに戻る
 */
@Composable
private fun RipResultCard(vm: MainViewModel, r: MainViewModel.RipResult, onOpenSettings: (Int) -> Unit) {
    val errs = r.errorTracks
    val red = FluentTheme.colors.dangerForeground1
    UCard(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                if (errs.isNotEmpty() || r.end == 2) {
                    Icon(FluentIcons.Alert, null, Modifier.padding(top = 2.dp, end = 8.dp).size(20.dp), tint = red)
                } else if (r.end == 0) {
                    Icon(FluentIcons.CheckmarkCircle, null, Modifier.padding(top = 2.dp, end = 8.dp).size(20.dp), tint = FluentTheme.colors.brandForeground1)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            r.end == 1 -> S(R.string.disc_canceled_t)
                            r.end == 2 -> S(R.string.disc_failed_t)
                            errs.isNotEmpty() -> S(R.string.disc_done_err_t, r.ripped - errs.size, errs.size)
                            else -> S(R.string.disc_done_t, r.ripped)
                        },
                        style = FluentTheme.typography.body1Strong,
                    )
                    val sub = buildList {
                        if (r.end != 0) add(S(R.string.disc_partial, r.ripped))
                        else if (errs.isEmpty()) add(S(R.string.disc_done_noerr))
                        add(fmtMs(r.ms))
                    }.joinToString(S(R.string.label_5))
                    Text(sub, style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
                    if (r.skipped > 0) Text(S(R.string.disc_skipped, r.skipped), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
                    for ((n, sec) in errs.take(5)) {
                        Text(S(R.string.disc_err_line, n, sec), style = FluentTheme.typography.caption1, color = red)
                    }
                    r.ctdb?.takeIf { it.isNotEmpty() }?.let { Text(it, style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2) }
                    // エラーは無いが確かでない曲(読み直しが多い・AccurateRip と合わない)
                    for ((n, why) in r.unsure.take(5)) {
                        Text(S(R.string.disc_unsure_line, n, why), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
                    }
                }
                IconButton({ vm.dismissRipResult() }, Modifier.size(40.dp)) { Icon(FluentIcons.Dismiss, S(R.string.close), Modifier.size(18.dp)) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (errs.isNotEmpty() || r.unsure.isNotEmpty()) {
                    TextButton({ vm.retryTracks((errs.map { it.first } + r.unsure.map { it.first }).distinct()) }, enabled = vm.connected && !vm.discBusy) {
                        Text(if (errs.isEmpty()) S(R.string.disc_retry_unsure) else S(R.string.disc_retry))
                    }
                }
                if (r.ripped > 0) {
                    // 取り込んだアルバム(ライブラリに入ったもの)
                    val ripped = vm.albums.firstOrNull { it.title == r.album && it.artist == r.artist }
                        ?: vm.albums.firstOrNull { it.title == r.album }
                    TextButton({ ripped?.key?.let { vm.openRoute("album:$it") } }, enabled = ripped != null) { Text(S(R.string.disc_open_album)) }
                    // そのまま再生する(ライブラリに入ったら出す)
                    if (ripped != null) TextButton({ vm.playAlbum(ripped, 0) }) { Text(S(R.string.play)) }
                }
                if (errs.isEmpty()) TextButton({ vm.eject() }, enabled = vm.connected) { Text(S(R.string.eject)) }
                TextButton({ onOpenSettings(6) }) { Text(S(R.string.disc_log)) }
            }
        }
    }
}

/**
 * 曲の行(高さ 56): チェック(取り込み中・後は状態の印)・番号(再生中は青の棒)・曲名(アルバムと違うときだけアーティスト)・時間。
 * 外した曲は薄く。取り込み中の曲は曲名の下に細いバーと %、エラーは赤
 */
@Composable
private fun DiscTrackRow(vm: MainViewModel, t: com.uyatame.ucrt.usb.TocTrack, marks: Boolean) {
    val playing = vm.player.isCd && vm.player.current?.cdTrack?.number == t.number
    val sel = vm.selected[t.number] == true
    val state = vm.trackState[t.number]
    val err = vm.trackErrors[t.number] ?: 0
    val pr = vm.progress[t.number] ?: 0f
    val sch = FluentTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).themedRow(playing).clickable(enabled = !vm.busy) { vm.playCd(t) }
            .alpha(if (sel || state != null) 1f else 0.5f).padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            if (!marks) {
                Checkbox(sel, { vm.toggle(t.number) }, enabled = !vm.busy)
            } else when (state) {
                MainViewModel.RipState.DONE -> Icon(
                    if (err > 0) FluentIcons.Alert else FluentIcons.Checkmark, null, Modifier.size(20.dp),
                    tint = if (err > 0) sch.dangerForeground1 else sch.brandForeground1,
                )
                MainViewModel.RipState.RIPPING -> com.uyatame.ucrt.fluent.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                MainViewModel.RipState.WAITING -> Box(Modifier.size(14.dp).border(1.5.dp, sch.foreground3, CircleShape))
                MainViewModel.RipState.FAILED -> Icon(FluentIcons.Alert, null, Modifier.size(20.dp), tint = sch.dangerForeground1)
                else -> Text("−", color = sch.foreground3)
            }
        }
        Box(Modifier.widthIn(min = 26.dp), contentAlignment = Alignment.Center) {
            if (playing) Box(Modifier.size(width = 3.dp, height = 16.dp).clip(RoundedCornerShape(2.dp)).background(sch.brandForeground1))
            else Text("${t.number}", fontSize = 13.sp, color = sch.foreground2, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"))
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(
                vm.trackTitle(t), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (playing) FontWeight.SemiBold else null, color = if (playing) sch.brandForeground1 else sch.foreground1,
            )
            val ar = vm.trackArtist(t)
            if (ar.isNotEmpty() && ar != vm.albumArtist) {
                Text(ar, fontSize = 12.sp, color = sch.foreground2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (state == MainViewModel.RipState.RIPPING && pr < 1f) {
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    UProgress({ pr }, Modifier.weight(1f).height(2.dp))
                    Text("${(pr * 100).toInt()}%", fontSize = 11.sp, color = sch.foreground2, modifier = Modifier.padding(start = 8.dp))
                }
            } else if (state == MainViewModel.RipState.DONE && err > 0) {
                Text(S(R.string.disc_row_err, err), fontSize = 12.sp, color = sch.dangerForeground1)
            }
            // 取り込みの結果の文(完了・AccurateRip の照合結果・スキップ・失敗など。前の版と同じ中身)
            val st = vm.trackStatus[t.number].orEmpty()
            if (st.isNotEmpty() && state != null && state != MainViewModel.RipState.RIPPING && !(state == MainViewModel.RipState.DONE && err > 0)) {
                Text(
                    st, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (state == MainViewModel.RipState.FAILED) sch.dangerForeground1 else sch.foreground2,
                )
            }
        }
        Text(fmtTime(t.endLba - t.startLba), fontSize = 12.sp, color = sch.foreground2, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"))
    }
}

@Composable
internal fun CandidateRow(c: ReleaseCandidate, cdTracks: Int, enabled: Boolean, inUse: Boolean, onClick: () -> Unit) {
    val countOk = c.trackCount == cdTracks
    ListItem(
        modifier = Modifier.themedRow(inUse).clickable(enabled = enabled, onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        overlineContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(c.source, style = FluentTheme.typography.caption2)
                if (inUse) {
                    Text(
                        S(R.string.in_use), style = FluentTheme.typography.caption2,
                        color = FluentTheme.colors.brandForegroundTint, fontWeight = FontWeight.Bold,
                    )
                }
                if (c.exact) {
                    Text(
                        S(R.string.disc_match), style = FluentTheme.typography.caption2,
                        color = FluentTheme.colors.brandForeground1, fontWeight = FontWeight.Bold,
                    )
                }
            }
        },
        headlineContent = { Text(c.meta.title.ifBlank { "-" }, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                Text(c.meta.artist, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(c.summary, style = FluentTheme.typography.caption1)
                if (!countOk && c.trackCount > 0) {
                    Text(
                        S(R.string.track_count_differs_cd_has, cdTracks),
                        style = FluentTheme.typography.caption2, color = FluentTheme.colors.dangerForeground1,
                    )
                }
            }
        },
    )
}

@Composable
private fun MetaChooserDialog(vm: MainViewModel) {
    val cdTracks = vm.audioTracks.size
    val cur = vm.meta
    var album by remember { mutableStateOf(cur?.title?.takeIf { it != UNKNOWN_ALBUM }.orEmpty()) }
    var artist by remember { mutableStateOf(cur?.artist?.takeIf { it != UNKNOWN_ARTIST }.orEmpty()) }
    val busy = vm.applyingCandidate
    fun inUse(c: ReleaseCandidate): Boolean {
        val m = vm.meta ?: return false
        return if (c.meta.releaseId != null) c.meta.releaseId == m.releaseId
        else m.releaseId == null && c.meta.title == m.title && c.meta.artist == m.artist
    }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val doSearch = { if (album.isNotBlank() || artist.isNotBlank()) vm.searchByName(album, artist) }
    ModalBottomSheet(onDismissRequest = { vm.closeChooser() }, sheetState = sheet) {
            LazyColumn(
                Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(S(R.string.choose_track_info), style = FluentTheme.typography.title2, modifier = Modifier.weight(1f))
                        TextButton({ vm.closeChooser() }) { Text(S(R.string.close)) }
                    }
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            S(R.string.matches_for_this_disc), style = FluentTheme.typography.body2Strong,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton({ vm.fetchMeta(openChooserAlways = true) }, enabled = !vm.metaSearching && !busy) {
                            Text(S(R.string.retry))
                        }
                    }
                }
                if (vm.metaSearching) {
                    item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp)) }
                } else if (vm.metaError.isNotEmpty()) {
                    item {
                        Text(
                            S(R.string.couldnt_search_due_to_network),
                            style = FluentTheme.typography.body2, color = FluentTheme.colors.dangerForeground1,
                        )
                        Text(vm.metaError, style = FluentTheme.typography.caption1, modifier = Modifier.padding(top = 4.dp))
                    }
                } else if (vm.candidates.isEmpty()) {
                    item {
                        Text(
                            S(R.string.no_matches_found_you_can),
                            style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                        )
                    }
                }
                items(vm.candidates) { c -> CandidateRow(c, cdTracks, !busy, inUse(c)) { vm.applyCandidate(c) } }
                item {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Text(S(R.string.search_by_name), style = FluentTheme.typography.body2Strong)
                }
                item {
                    OutlinedTextField(
                        album, { album = it }, Modifier.fillMaxWidth(),
                        label = { Text(S(R.string.album)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { doSearch() }),
                    )
                }
                item {
                    OutlinedTextField(
                        artist, { artist = it }, Modifier.fillMaxWidth(),
                        label = { Text(S(R.string.artist)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { doSearch() }),
                    )
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        UTonalButton(
                            { vm.searchByName(album, artist) },
                            enabled = !vm.searchBusy && !busy && (album.isNotBlank() || artist.isNotBlank()),
                        ) {
                            Icon(FluentIcons.Search, null, Modifier.size(18.dp))
                            Text(S(R.string.search))
                        }
                        if (vm.searchBusy || busy) {
                            Spacer(Modifier.width(12.dp))
                            LinearProgressIndicator(Modifier.weight(1f))
                        }
                    }
                    if (vm.searchMessage.isNotEmpty()) {
                        Text(vm.searchMessage, style = FluentTheme.typography.caption1, modifier = Modifier.padding(top = 4.dp))
                    }
                }
                items(vm.searchResults) { c -> CandidateRow(c, cdTracks, !busy, inUse(c)) { vm.applyCandidate(c) } }
            }
    }
}

/** 曲情報がすでに MusicBrainz にあったとき(登録はしない)。CD の画面とライブラリの両方から使う */
@Composable
internal fun MbExistingDialog(vm: MainViewModel) {
    val e = vm.mbExisting ?: return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun open(url: String) {
        runCatching {
            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
        }
    }
    AlertDialog(
        scroll = true,
        onDismissRequest = { vm.mbExisting = null },
        title = { Text(S(R.string.mb_upload)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(e.message)
                Text(e.title, style = FluentTheme.typography.body1Strong)
                if (e.summary.isNotBlank()) {
                    Text(e.summary, style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
                }
                if (e.releaseUrl != null) {
                    TextButton({ open(e.releaseUrl) }) { Text(S(R.string.mb_open_release)) }
                }
            }
        },
        confirmButton = {
            if (e.attachUrl != null) {
                TextButton({ open(e.attachUrl); vm.mbExisting = null }) { Text(S(R.string.mb_add_disc_id)) }
            } else {
                TextButton({ vm.mbExisting = null }) { Text(S(R.string.close)) }
            }
        },
        dismissButton = if (e.attachUrl != null) ({ TextButton({ vm.mbExisting = null }) { Text(S(R.string.close)) } }) else null,
    )
}

/** CD の曲情報を編集する画面(画面いっぱい)。詳しい情報と歌詞は、取り込むときにファイルに書く */
@Composable
private fun EditMetaPage(vm: MainViewModel, s: AppSettings, onDone: () -> Unit) {
    val m = vm.meta ?: return
    val audio = vm.audioTracks
    // WAV には詳しい情報と歌詞を書けない
    val detail = s.format != com.uyatame.ucrt.data.AudioFormat.WAV
    val form = remember(m) {
        TagForm(
            m.title, m.artist, m.date, m.genre,
            m.tracks.mapIndexed { i, t ->
                val tt = audio.getOrNull(i)
                TrackForm(
                    trackLabel(tt?.number ?: (i + 1)), t.title, if (t.artist == m.artist) "" else t.artist,
                    tt?.let { fmtTime(it.endLba - it.startLba) }.orEmpty(), detail,
                    t.composer, t.lyricist, t.comment, t.lyrics,
                )
            },
            discNo = m.discNo.coerceAtLeast(1).toString(), discTotal = m.discTotal.coerceAtLeast(1).toString(),
        )
    }
    TagEditorPage(
        S(R.string.edit_track_info), form,
        onCancel = onDone,
        onSave = {
            val artist = form.albumArtist.trim()
            vm.updateMeta(
                m.copy(
                    title = form.album.trim(), artist = artist, date = form.date.trim(), genre = form.genre.trim(),
                    discTotal = (form.discTotal.toIntOrNull() ?: m.discTotal).coerceAtLeast(1),
                    discNo = (form.discNo.toIntOrNull() ?: m.discNo).coerceIn(1, (form.discTotal.toIntOrNull() ?: m.discTotal).coerceAtLeast(1)),
                    tracks = m.tracks.mapIndexed { i, tm ->
                        val f = form.tracks.getOrNull(i) ?: return@mapIndexed tm
                        tm.copy(
                            title = f.title.trim(), artist = f.artist.trim().ifEmpty { artist },
                            composer = f.composer.trim(), lyricist = f.lyricist.trim(), comment = f.comment.trim(), lyrics = f.lyrics.trim(),
                        )
                    },
                ),
            )
            onDone()
        },
        dateLabel = S(R.string.release_date_e_g_2024),
        note = if (!detail) S(R.string.tag_detail_wav) else null,
    )
}

/** 取り込む前の確認(保存先・曲数・容量・同じ名前のファイル) */
@Composable
private fun RipConfirmDialog(vm: MainViewModel, s: AppSettings, plan: MainViewModel.RipPlan) {
    // 取り込み直し(読み取りエラーの曲)では、あるファイルを置き換えるのが目的なので、標準で上書きにする
    var skip by remember(plan) { mutableStateOf(!plan.retry) }
    AlertDialog(
        onDismissRequest = { vm.dismissRipPlan() },
        title = { Text(S(R.string.confirm_ripping)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(S(R.string.tracks_2, plan.count, s.qualityLabel()))
                Text(
                    S(R.string.save_to) + plan.dest,
                    style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                )
                Text(
                    S(R.string.size_about) + String.format(java.util.Locale.US, "%.0f MB", plan.sizeBytes / 1048576.0) +
                        S(R.string.make_sure_you_have_enough),
                    style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                )
                if (plan.existing.isNotEmpty()) {
                    Text(
                        S(R.string.files_with_same_name_already, plan.existing.size),
                        color = FluentTheme.colors.dangerForeground1, style = FluentTheme.typography.body2,
                    )
                    Text(
                        plan.existing.take(5).joinToString("\n") + if (plan.existing.size > 5) "\n…" else "",
                        style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                    )
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { skip = true },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(skip, { skip = true })
                        Text(S(R.string.skip_existing_tracks))
                    }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { skip = false },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(!skip, { skip = false })
                        Text(S(R.string.overwrite_replaced_only_after_successful))
                    }
                }
            }
        },
        confirmButton = {
            TextButton({ vm.confirmRip(plan.existing.isNotEmpty() && skip) }) { Text(S(R.string.rip)) }
        },
        dismissButton = { TextButton({ vm.dismissRipPlan() }) { Text(S(R.string.cancel)) } },
    )
}
