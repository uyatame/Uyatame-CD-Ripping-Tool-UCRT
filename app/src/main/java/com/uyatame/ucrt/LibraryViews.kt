@file:OptIn(ExperimentalFoundationApi::class)

package com.uyatame.ucrt

import androidx.compose.foundation.layout.widthIn
import com.uyatame.ucrt.fluent.FluentIcons
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.uyatame.ucrt.fluent.AlertDialog
import com.uyatame.ucrt.fluent.FilledIconButton
import com.uyatame.ucrt.fluent.HorizontalDivider
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.IconButton
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.ModalBottomSheet
import com.uyatame.ucrt.fluent.rememberModalBottomSheetState
import com.uyatame.ucrt.fluent.OutlinedTextField
import com.uyatame.ucrt.fluent.Text
import com.uyatame.ucrt.fluent.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.uyatame.ucrt.library.LibAlbum
import com.uyatame.ucrt.library.LibTrack
import com.uyatame.ucrt.library.Quality
import com.uyatame.ucrt.library.QualityClass
import com.uyatame.ucrt.player.AudioInfo
import com.uyatame.ucrt.player.PlayItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ---------------- 音質のバッジ ----------------

/** ハイレゾの金色 */
val HiResGold = Color(0xFFE2B24A)

/**
 * 形式・音質の小さな札(例: FLAC 96/24)。ハイレゾは金の枠と金の文字(Calm: 金はハイレゾとビットパーフェクトだけ)、
 * それ以外は灰色の枠だけ
 */
@Composable
fun QualityBadge(text: String, q: QualityClass, modifier: Modifier = Modifier, onDark: Boolean = false) {
    if (text.isEmpty()) return
    val shape = RoundedCornerShape(3.dp)
    val base = if (onDark) Color.White.copy(alpha = 0.75f) else FluentTheme.colors.foreground2
    val gold = if (onDark) OnMediaGold else FluentTheme.colors.gold
    val m = when (q) {
        QualityClass.HiRes -> modifier.border(1.2.dp, gold, shape)
        else -> modifier.border(0.8.dp, base.copy(alpha = 0.6f), shape)
    }
    Box(m.padding(horizontal = 4.dp, vertical = 1.dp)) {
        Text(
            text, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            color = if (q == QualityClass.HiRes) gold else base,
        )
    }
}

/** ジャケットの色・暗い地の上の金(再生画面など。Calm の決まりの #D8B460) */
val OnMediaGold = Color(0xFFD8B460)

@Composable
fun TrackBadge(t: LibTrack, modifier: Modifier = Modifier) = QualityBadge(Quality.badge(t), Quality.classOf(t), modifier)

// ---------------- 一覧の部品 ----------------

/** 区切りの見出し(右側に「すべて表示」などを置ける) */
@Composable
fun ListHeading(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        // 見出しの書き方はテーマで変わる(標準・小さく字間を空ける・大きく太く)
        val st = LocalUiTheme.current.sectionTitle
        Text(
            if (st == "caps") text.uppercase() else text,
            style = when (st) { "caps" -> FluentTheme.typography.caption1Strong; "bold" -> FluentTheme.typography.title2; else -> FluentTheme.typography.body1Strong },
            fontWeight = when (st) { "caps" -> FontWeight.Bold; "bold" -> FontWeight.Black; else -> FontWeight.SemiBold },
            letterSpacing = if (st == "caps") 1.5.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
            color = if (st == "caps") FluentTheme.colors.foreground2 else androidx.compose.ui.graphics.Color.Unspecified,
            modifier = Modifier.weight(1f),
        )
        action?.invoke()
    }
}

/** 曲の行。長押し(または右端のボタン)で操作メニューを開く */
@Composable
fun TrackRow(
    vm: MainViewModel,
    t: LibTrack,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    number: String? = null,
    showArt: Boolean = true,
    sub: String? = null,
    trailingText: String? = null,
    playlist: Pair<String, Int>? = null,
    handle: (@Composable () -> Unit)? = null,
) {
    val playing = vm.player.current?.uri?.toString() == t.uri
    // 長押しでメニューを出すときは、軽く震わせる
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    // 曲を選んでいる間は、タップ・長押しで選ぶ(再生しない)
    val selected: Boolean? = if (vm.selecting) vm.isSelected(t.uri) else null
    val tap: () -> Unit = if (selected != null) ({ vm.toggleSelected(t.uri) }) else onClick
    Row(
        // 行の面と線はテーマで変わる(標準・行ごとの面・区切り線)
        modifier.fillMaxWidth().themedRow(playing)
            .combinedClickable(onClick = tap, onLongClick = { if (selected != null) tap() else { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); vm.showTrackMenu(t, playlist) } })
            .padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (handle != null) handle()
        if (selected != null) {
            com.uyatame.ucrt.fluent.Checkbox(selected, { tap() })
            Spacer(Modifier.width(4.dp))
        }
        when {
            number != null -> Box(Modifier.widthIn(min = 30.dp), contentAlignment = Alignment.CenterEnd) {
                if (playing) Icon(AppIcons.Bars, null, Modifier.size(18.dp), tint = FluentTheme.colors.brandForeground1)
                else Text(number, style = FluentTheme.typography.body2Strong, color = FluentTheme.colors.foreground2)
            }
            showArt -> Box {
                TrackArt(vm, t, Modifier.size(48.dp), 6.dp, 48.dp)
                if (playing) {
                    Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(themedCorner(6.dp))).background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center,
                    ) { Icon(AppIcons.Bars, null, Modifier.size(20.dp), tint = Color.White) }
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                t.title, style = FluentTheme.typography.body1, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (playing) FontWeight.SemiBold else null,
                color = if (playing) FluentTheme.colors.brandForegroundTint else FluentTheme.colors.foreground1,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TrackBadge(t)
                if (Quality.badge(t).isNotEmpty()) Spacer(Modifier.width(6.dp))
                Text(
                    sub ?: t.artist, style = FluentTheme.typography.caption1, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = FluentTheme.colors.foreground2,
                )
            }
        }
        Text(
            trailingText ?: fmtMs(t.durationMs), style = FluentTheme.typography.caption1Strong,
            color = FluentTheme.colors.foreground2, modifier = Modifier.padding(start = 8.dp),
        )
        IconButton({ vm.showTrackMenu(t, playlist) }) {
            Icon(FluentIcons.MoreVertical, S(R.string.more_options), tint = FluentTheme.colors.foreground2)
        }
    }
}

/**
 * アルバムのタイル(グリッド表示)。長押しで操作メニュー。
 * order: このタイルが並んでいる一覧の並び(アルバムのキーの順)。開く・再生するときに渡して、最後まで再生したら次のアルバムへ、その並びで進む
 */
@Composable
fun AlbumTile(vm: MainViewModel, a: LibAlbum, modifier: Modifier = Modifier, sub: String? = null, order: MainViewModel.AlbumOrder? = null) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Column(
        modifier.clip(RoundedCornerShape(4.dp))
            .combinedClickable(onClick = { vm.openAlbum(a, order) }, onLongClick = { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); vm.showAlbumMenu(a, order) }),
    ) {
        Box {
            ArtImage(a.key, a.first.uri, a.first.coverUri, Modifier.fillMaxWidth().aspectRatio(1f), 4.dp)
            // ジャケットの上には何も重ねない(再生ボタンは設定でオンにしたときだけ)
            if (LocalCoverPlay.current) {
                FilledIconButton(
                    { vm.playAlbum(a, 0, order = order) },
                    Modifier.align(Alignment.BottomEnd).padding(8.dp).size(38.dp),
                ) { Icon(FluentIcons.Play, S(R.string.play)) }
            }
        }
        Text(
            a.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 2.dp, top = 8.dp),
        )
        Row(Modifier.padding(start = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            // 音質の印: ハイレゾは金の「HR」、圧縮音源は灰の形式名、CD 音質は印なし
            when (Quality.classOf(a)) {
                QualityClass.HiRes -> { QualityBadge("HR", QualityClass.HiRes); Spacer(Modifier.width(6.dp)) }
                QualityClass.Lossy -> { QualityBadge(Quality.badge(a).substringBefore(' '), QualityClass.Lossy); Spacer(Modifier.width(6.dp)) }
                else -> {}
            }
            Text(
                sub ?: a.artist, fontSize = 12.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = FluentTheme.colors.foreground2,
            )
        }
    }
}

/** アルバムのジャケットに再生ボタンを重ねるか(設定) */
val LocalCoverPlay = androidx.compose.runtime.compositionLocalOf { false }

/** アルバムの行(リスト表示) */
@Composable
fun AlbumListRow(vm: MainViewModel, a: LibAlbum, sub: String? = null, order: MainViewModel.AlbumOrder? = null) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth().themedRow()
            .combinedClickable(onClick = { vm.openAlbum(a, order) }, onLongClick = { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); vm.showAlbumMenu(a, order) })
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtImage(a.key, a.first.uri, a.first.coverUri, Modifier.size(56.dp), 8.dp, 56.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(a.title, style = FluentTheme.typography.body1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val badge = Quality.badge(a)
                QualityBadge(badge, Quality.classOf(a))
                if (badge.isNotEmpty()) Spacer(Modifier.width(6.dp))
                Text(
                    sub ?: (a.artist + S(R.string.songs_5, a.tracks.size)),
                    style = FluentTheme.typography.caption1, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = FluentTheme.colors.foreground2,
                )
            }
        }
        IconButton({ vm.playAlbum(a, 0, order = order) }) { Icon(FluentIcons.Play, S(R.string.play)) }
    }
}

/** カテゴリー一覧の行(アーティスト・ジャンル・年・フォルダなど) */
@Composable
fun GroupRow(
    title: String,
    sub: String,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().themedRow().clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = FluentTheme.typography.body1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 丸いアイコン(ジャンル・年などの頭に置く) */
@Composable
fun RoundIcon(icon: ImageVector, size: Int = 48) {
    Box(
        Modifier.size(size.dp).clip(themedTileShape(CircleShape)).background(FluentTheme.colors.brandBackgroundTint),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size((size * 0.5f).dp), tint = FluentTheme.colors.brandForegroundTint) }
}

/** 頭文字の丸(アーティスト) */
@Composable
fun InitialAvatar(name: String, size: Int = 48) {
    Box(
        Modifier.size(size.dp).clip(themedTileShape(CircleShape)).background(FluentTheme.colors.paletteBackground),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().take(1).uppercase().ifEmpty { "?" }, style = FluentTheme.typography.body1Strong,
            color = FluentTheme.colors.paletteForegroundTint, fontWeight = FontWeight.Bold,
        )
    }
}

// ---------------- 並べ替え(ドラッグ) ----------------

/**
 * LazyColumn の項目を、つまみをドラッグして並べ替える。
 * headerCount は、並べ替える項目より前にある項目(見出しなど)の数。
 */
class ReorderState(private val list: LazyListState, private val headerCount: Int, private val onMove: (Int, Int) -> Unit) {
    var dragging by mutableStateOf<Int?>(null)
        private set
    var dy by mutableFloatStateOf(0f)
        private set

    fun start(i: Int) {
        dragging = i
        dy = 0f
    }

    fun drag(delta: Float) {
        val i = dragging ?: return
        dy += delta
        val items = list.layoutInfo.visibleItemsInfo
        val me = items.firstOrNull { it.index == i + headerCount } ?: return
        val center = me.offset + dy + me.size / 2f
        val target = items.firstOrNull {
            it.index != me.index && it.index >= headerCount && center >= it.offset && center <= it.offset + it.size
        } ?: return
        val to = target.index - headerCount
        onMove(i, to)
        dy += (me.offset - target.offset).toFloat()
        dragging = to
    }

    fun end() {
        dragging = null
        dy = 0f
    }
}

@Composable
fun rememberReorder(list: LazyListState, headerCount: Int, onMove: (Int, Int) -> Unit): ReorderState {
    val move by rememberUpdatedState(onMove)
    return remember(list, headerCount) { ReorderState(list, headerCount) { a, b -> move(a, b) } }
}

/** ドラッグ中の項目を浮かせて指に追従させる */
fun Modifier.reorderItem(state: ReorderState, index: Int): Modifier =
    if (state.dragging == index) this.zIndex(1f).graphicsLayer { translationY = state.dy; shadowElevation = 12f } else this

/** 並べ替えのつまみ */
@Composable
fun DragHandle(state: ReorderState, index: Int, tint: Color = FluentTheme.colors.foreground2) {
    val idx by rememberUpdatedState(index)
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Box(
        Modifier.size(40.dp).pointerInput(state) {
            detectDragGestures(
                // つかんだことが指でわかるように、軽く震わせる
                onDragStart = { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); state.start(idx) },
                onDragEnd = { state.end() },
                onDragCancel = { state.end() },
            ) { change, amount ->
                change.consume()
                state.drag(amount.y)
            }
        },
        contentAlignment = Alignment.Center,
    ) { Icon(AppIcons.DragHandle, S(R.string.drag_to_reorder), tint = tint) }
}

// ---------------- どの画面からでも開くメニュー ----------------

@Composable
private fun SheetAction(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = FluentTheme.colors.foreground2)
        Spacer(Modifier.width(20.dp))
        Text(text, style = FluentTheme.typography.body1)
    }
}

/** 曲・アルバムの操作メニュー、プレイリストの選択、曲の詳細情報 */
@Composable
fun GlobalSheets(vm: MainViewModel) {
    TrackMenuSheet(vm)
    AlbumMenuSheet(vm)
    PlaylistPickDialog(vm)
    TrackInfoDialog(vm)
    DeleteConfirmDialog(vm)
    UpdateDialog(vm)
    BurnTracksDialog(vm)
    BurnDialog(vm)
    MbExistingDialog(vm)
    MbSubmitSheet(vm)
}

/**
 * 新しい版が出ていることを知らせる。リリースに APK があれば、アプリの中でダウンロードして更新できる
 * (確かめてから Android のインストーラーに渡す)。リリースのページも開ける
 */
@Composable
private fun UpdateDialog(vm: MainViewModel) {
    val r = vm.updateOffer ?: return
    val ctx = LocalContext.current
    val cur = BuildConfigVersion.name(ctx)
    val downloading = vm.updateProgress != null
    // 「提供元不明のアプリ」の許可の画面から戻ってきたら、入れる
    LaunchedEffect(vm.resumeTick) { if (vm.updateReady != null) vm.installUpdate() }
    fun open() {
        runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(r.pageUrl))) }
        vm.updateOffer = null
    }
    fun close() {
        vm.cancelUpdate()
        vm.updateError = null
        vm.updateOffer = null
    }
    AlertDialog(
        onDismissRequest = { if (!downloading) close() },
        title = { Text(S(R.string.update_available)) },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                Text(
                    S(R.string.version_is_available_current_version, r.version, cur),
                    style = FluentTheme.typography.body2,
                )
                val a = r.apk
                if (a != null && !downloading) {
                    Spacer(Modifier.height(4.dp))
                    val mb = "%.1f".format(java.util.Locale.US, a.size / 1048576.0)
                    Text(
                        S(R.string.update_size, mb) + if (AppUpdater.metered(ctx)) S(R.string.update_metered) else "",
                        style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                    )
                }
                vm.updateProgress?.let { p ->
                    Spacer(Modifier.height(12.dp))
                    Text(S(R.string.update_downloading, (p * 100).toInt()), style = FluentTheme.typography.caption1)
                    Spacer(Modifier.height(4.dp))
                    UProgress({ p }, Modifier.fillMaxWidth())
                }
                if (vm.updateReady != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(S(R.string.update_need_permission), style = FluentTheme.typography.caption1, color = FluentTheme.colors.brandForeground1)
                }
                vm.updateError?.let {
                    Spacer(Modifier.height(12.dp))
                    Text(it, style = FluentTheme.typography.caption1, color = FluentTheme.colors.dangerForeground1)
                }
                if (r.notes.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(S(R.string.whats_new), style = FluentTheme.typography.body2Strong)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        notesText(r.notes),
                        style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                    )
                }
            }
        },
        confirmButton = {
            when {
                downloading -> TextButton({ vm.cancelUpdate() }) { Text(S(R.string.cancel)) }
                vm.updateReady != null -> TextButton({
                    runCatching { ctx.startActivity(AppUpdater.permissionIntent(ctx)) }
                }) { Text(S(R.string.update_open_permission)) }
                r.apk != null -> TextButton({
                    vm.downloadUpdate(r) { i -> runCatching { ctx.startActivity(i) } }
                }) { Text(S(R.string.update_download_install)) }
                else -> TextButton({ open() }) { Text(S(R.string.open_download_page)) }
            }
        },
        dismissButton = {
            if (!downloading) {
                if (r.apk != null) TextButton({ open() }) { Text(S(R.string.update_open_page)) }
                TextButton({
                    vm.set(com.uyatame.ucrt.data.Keys.updateSkip, r.version)
                    close()
                }) { Text(S(R.string.skip_this_version)) }
                TextButton({ close() }) { Text(S(R.string.later)) }
            }
        },
    )
}

/** リリースの説明(Markdown)を、ダイアログで読みやすい文章にする */
private fun notesText(md: String): String =
    md.lines().map { it.trimEnd() }
        .filter { !it.startsWith("#") }
        .map { l ->
            val t = l.trimStart()
            val indent = l.length - t.length
            val body = t.replace("**", "").replace(Regex("""\[([^\]]+)]\([^)]+\)"""), "$1")
            when {
                t.startsWith("- ") || t.startsWith("* ") -> (if (indent > 0) "　・" else "・") + body.drop(2)
                else -> body
            }
        }
        .joinToString("\n").trim().take(3000)

/** 曲のファイルを削除する前の確認(元に戻せないので、曲名を見せて確かめる) */
@Composable
private fun DeleteConfirmDialog(vm: MainViewModel) {
    val list = vm.deleteRequest ?: return
    var agree by remember(list) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { vm.deleteRequest = null },
        icon = { Icon(FluentIcons.Delete, null, tint = FluentTheme.colors.dangerForeground1) },
        title = { Text(S(R.string.delete_song_files, list.size)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    S(R.string.files_will_be_deleted_from),
                    color = FluentTheme.colors.dangerForeground1,
                )
                Text(
                    list.take(6).joinToString("\n") { it.title } + if (list.size > 6) "\n…" else "",
                    style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                )
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { agree = !agree },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    com.uyatame.ucrt.fluent.Checkbox(agree, { agree = it })
                    Text(S(R.string.i_understand_this_cant_be))
                }
            }
        },
        confirmButton = {
            TextButton({ vm.deleteTracks(list) }, enabled = agree) {
                Text(S(R.string.delete), color = if (agree) FluentTheme.colors.dangerForeground1 else androidx.compose.ui.graphics.Color.Unspecified)
            }
        },
        dismissButton = { TextButton({ vm.deleteRequest = null }) { Text(S(R.string.cancel)) } },
    )
}

/** 曲の「アーティストを表示」で開くアーティスト(アルバムアーティストがあればそちら) */
fun artistOf(t: LibTrack): String = t.albumArtist.ifEmpty { t.artist }

@Composable
private fun TrackMenuSheet(vm: MainViewModel) {
    val t = vm.menuTrack ?: return
    val ctxPl = vm.menuTrackPlaylist
    val close = { vm.menuTrack = null; vm.menuTrackPlaylist = null }
    val land = isLandscape()
    // 横向きでは高さが足りないので、半分だけ開かずに全体を出し、スクロールできるようにする
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = land)) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                TrackArt(vm, t, Modifier.size(56.dp), 8.dp, 56.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.title, style = FluentTheme.typography.body1Strong, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        t.artist + S(R.string.separator) + t.album, style = FluentTheme.typography.caption1, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, color = FluentTheme.colors.foreground2,
                    )
                    TrackBadge(t, Modifier.padding(top = 4.dp))
                }
            }
            HorizontalDivider()
            SheetAction(AppIcons.PlayNext, S(R.string.play_next)) { vm.playNext(listOf(t)); close() }
            SheetAction(AppIcons.Queue, S(R.string.add_to_queue)) { vm.addToQueue(listOf(t)); close() }
            val fav = vm.store.isFav(t.uri)
            SheetAction(
                if (fav) FluentIcons.Heart else FluentIcons.HeartOutline,
                if (fav) S(R.string.remove_from_favorites) else S(R.string.add_to_favorites),
            ) { vm.toggleFav(t.uri); close() }
            val check = vm.store.isCheck(t.uri)
            SheetAction(AppIcons.Headphones, if (check) S(R.string.remove_from_sound_check) else S(R.string.add_to_sound_check)) {
                vm.toggleCheck(t.uri); close()
            }
            SheetAction(AppIcons.PlaylistAdd, S(R.string.add_to_playlist)) { vm.playlistPick = listOf(t.uri); close() }
            // 全曲シャッフルに入れない・入れる(ASMR・ポッドキャストなど)
            val skip = vm.store.isSkip(t.uri)
            SheetAction(AppIcons.Shuffle, if (skip) S(R.string.shuffle_skip_include) else S(R.string.shuffle_skip_exclude)) {
                vm.setShuffleSkip(listOf(t), !skip); close()
            }
            SheetAction(FluentIcons.CheckmarkCircle, S(R.string.select_multiple_add_to_playlist)) { close(); vm.startSelection(t.uri) }
            if (ctxPl != null) {
                SheetAction(FluentIcons.Delete, S(R.string.remove_from_this_playlist)) {
                    val before = vm.store.playlistUris(ctxPl.first)
                    vm.store.removeFromPlaylist(ctxPl.first, ctxPl.second); close()
                    // 「元に戻す」付きで知らせる(外す前の並びに戻す)
                    if (before != null) vm.actionSnack = ActionSnack.Undo(S(R.string.removed_from_playlist)) { vm.store.restorePlaylist(ctxPl.first, before) }
                }
            }
            vm.albumKeyOf(t.uri)?.let { k ->
                SheetAction(AppIcons.Album, S(R.string.go_to_album)) { close(); vm.openRoute("album:$k") }
            }
            SheetAction(FluentIcons.Person, S(R.string.go_to_artist)) { close(); vm.openRoute("artist:" + artistOf(t)) }
            SheetAction(FluentIcons.Info, S(R.string.song_details)) { vm.infoItem = vm.itemOf(t); close() }
            // この曲に似た曲のプレイリスト(似ている順のスマートプレイリスト)
            SheetAction(FluentIcons.Star, S(R.string.similar_playlist)) { close(); vm.createSimilarPlaylist(t) }
            // 曲情報の編集(この曲のアルバムの編集を開く)
            vm.albumKeyOf(t.uri)?.let { k ->
                SheetAction(FluentIcons.Edit, S(R.string.edit_track_info)) { close(); vm.openRoute("edit:$k\n${t.uri}") }
            }
            HorizontalDivider()
            SheetAction(FluentIcons.Delete, S(R.string.delete_file)) { vm.deleteRequest = listOf(t); close() }
            Spacer(Modifier.size(16.dp))
        }
    }
}

@Composable
private fun AlbumMenuSheet(vm: MainViewModel) {
    val a = vm.menuAlbum ?: return
    val close = { vm.showAlbumMenu(null) }
    val menuOrder = vm.menuAlbumOrder
    // (設定は State として読む。.value を直接読むと、使う機能を変えたときに出し直されない)
    val settings by vm.settings.collectAsState()
    val land = isLandscape()
    // 横向きでは高さが足りないので、半分だけ開かずに全体を出し、スクロールできるようにする
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = land)) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                ArtImage(a.key, a.first.uri, a.first.coverUri, Modifier.size(56.dp), 8.dp, 56.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.title, style = FluentTheme.typography.body1Strong, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        a.artist + S(R.string.songs_5, a.tracks.size), style = FluentTheme.typography.caption1,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, color = FluentTheme.colors.foreground2,
                    )
                    QualityBadge(Quality.badge(a), Quality.classOf(a), Modifier.padding(top = 4.dp))
                }
            }
            HorizontalDivider()
            SheetAction(FluentIcons.Play, S(R.string.play)) { vm.playAlbum(a, 0, order = menuOrder); close() }
            SheetAction(AppIcons.Shuffle, S(R.string.shuffle)) { vm.playAlbum(a, 0, shuffle = true, order = menuOrder); close() }
            SheetAction(AppIcons.PlayNext, S(R.string.play_next)) { vm.playNext(a.tracks); close() }
            SheetAction(AppIcons.Queue, S(R.string.add_to_queue)) { vm.addToQueue(a.tracks); close() }
            val fav = vm.store.isFavAlbum(a.key)
            SheetAction(
                if (fav) FluentIcons.Heart else FluentIcons.HeartOutline,
                if (fav) S(R.string.remove_from_favorites) else S(R.string.add_album_to_favorites),
            ) { vm.toggleFavAlbum(a.key); close() }
            val allCheck = a.tracks.all { vm.store.isCheck(it.uri) }
            SheetAction(AppIcons.Headphones, if (allCheck) S(R.string.remove_album_from_sound_check) else S(R.string.add_album_to_sound_check)) {
                vm.setCheck(a.tracks, !allCheck); close()
            }
            SheetAction(AppIcons.PlaylistAdd, S(R.string.add_to_playlist)) { vm.playlistPick = a.tracks.map { it.uri }; close() }
            // アルバムの曲を全部、全曲シャッフルに入れない・入れる
            val allSkip = a.tracks.all { vm.store.isSkip(it.uri) }
            SheetAction(AppIcons.Shuffle, if (allSkip) S(R.string.shuffle_skip_include_album) else S(R.string.shuffle_skip_exclude_album)) {
                vm.setShuffleSkip(a.tracks, !allSkip); close()
            }
            SheetAction(FluentIcons.Person, S(R.string.go_to_artist)) { close(); vm.openRoute("artist:" + a.artist) }
            if (vm.libStack.lastOrNull() != "album:" + a.key) {
                SheetAction(AppIcons.Album, S(R.string.go_to_album)) { close(); vm.openRoute("album:" + a.key) }
            }
            SheetAction(FluentIcons.Edit, S(R.string.edit_track_info)) { close(); vm.openRoute("edit:" + a.key) }
            if (settings.featureOn(Features.BURN)) {
                SheetAction(AppIcons.Album, S(R.string.burn_to_cd)) { vm.burnRequest = a.title to a.tracks; close() }
            }
            SheetAction(AppIcons.Upload, S(R.string.mb_upload)) { vm.uploadAlbumToMusicBrainz(a); close() }
            HorizontalDivider()
            SheetAction(FluentIcons.Delete, S(R.string.delete_album_files)) { vm.deleteRequest = a.tracks; close() }
            Spacer(Modifier.size(16.dp))
        }
    }
}

/** プレイリストを選んで追加(新しく作ることもできる) */
@Composable
private fun PlaylistPickDialog(vm: MainViewModel) {
    val uris = vm.playlistPick ?: return
    // スマートプレイリストは条件で中身が決まるので、手で追加する先には出さない
    val lists = remember(vm.store.playlists) { vm.store.playlists.filter { it.rule == null } }
    var creating by remember { mutableStateOf(lists.isEmpty()) }
    var name by remember { mutableStateOf("") }
    val close = { vm.playlistPick = null }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(S(R.string.add_to_playlist_2)) },
        text = {
            Column {
                Text(
                    S(R.string.songs_will_be_added, uris.size),
                    style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                )
                Spacer(Modifier.size(8.dp))
                if (creating) {
                    OutlinedTextField(
                        name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(S(R.string.new_playlist_name)) },
                    )
                } else {
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        item {
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { creating = true }.padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(FluentIcons.Add, null, tint = FluentTheme.colors.brandForeground1)
                                Spacer(Modifier.width(16.dp))
                                Text(S(R.string.new_playlist), color = FluentTheme.colors.brandForeground1)
                            }
                        }
                        items(lists, key = { it.id }) { p ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                    .clickable { vm.addToPlaylist(p.id, uris); close() }.padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(AppIcons.Queue, null, tint = FluentTheme.colors.foreground2)
                                Spacer(Modifier.width(16.dp))
                                Text(p.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    S(R.string.label_2, p.uris.size), style = FluentTheme.typography.caption1Strong,
                                    color = FluentTheme.colors.foreground2,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (creating) {
                TextButton({ vm.createPlaylist(name, uris); close() }, enabled = name.isNotBlank()) { Text(S(R.string.create_and_add)) }
            }
        },
        dismissButton = { TextButton(close) { Text(S(R.string.cancel)) } },
    )
}

/** 曲の詳細情報 */
@Composable
private fun TrackInfoDialog(vm: MainViewModel) {
    val item = vm.infoItem ?: return
    val ctx = LocalContext.current
    val detail by produceState<AudioInfo.Detail?>(null, item) {
        value = withContext(Dispatchers.IO) { runCatching { AudioInfo.detail(ctx, item) }.getOrNull() }
    }
    val t = item.uri?.toString()?.let { vm.trackMap[it] }
    val rows = buildList {
        add(S(R.string.title_2) to item.title)
        add(S(R.string.artist) to item.artist)
        add(S(R.string.album_2) to item.album)
        if (t != null) {
            if (t.albumArtist.isNotEmpty()) add(S(R.string.album_artist) to t.albumArtist)
            if (t.track > 0) add(S(R.string.track) to (if (t.disc > 1) "${t.disc}-${t.track}" else "${t.track}"))
            if (t.year.isNotEmpty()) add(S(R.string.year) to t.year)
            if (t.genre.isNotEmpty()) add(S(R.string.genre) to t.genre)
        }
        add(S(R.string.length) to fmtMs(item.durationMs))
        detail?.let { d ->
            add(S(R.string.format) to d.text)
            if (d.hiRes) add(S(R.string.quality) to S(R.string.hi_res))
            if (d.sizeBytes > 0) add(S(R.string.file_size) to String.format(java.util.Locale.US, "%.1f MB", d.sizeBytes / 1048576.0))
        }
        item.uri?.let { u ->
            val path = runCatching { Uri.decode(DocumentsContract.getDocumentId(u)).substringAfter(':') }.getOrNull()
            if (!path.isNullOrEmpty()) add(S(R.string.location) to path)
        }
        if (item.cdTrack != null) add(S(R.string.location) to S(R.string.audio_cd_track, item.cdTrack.number))
    }
    AlertDialog(
        onDismissRequest = { vm.infoItem = null },
        title = { Text(S(R.string.song_details)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 460.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                items(rows) { (k, v) ->
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(k, style = FluentTheme.typography.caption1Strong, color = FluentTheme.colors.brandForeground1)
                        Text(v, style = FluentTheme.typography.body2)
                    }
                }
            }
        },
        confirmButton = { TextButton({ vm.infoItem = null }) { Text(S(R.string.close)) } },
    )
}

/** PlayItem から、ライブラリの曲を引く(CD の曲なら null) */
fun MainViewModel.libTrackOf(item: PlayItem?): LibTrack? = item?.uri?.toString()?.let { trackMap[it] }

/** 再生・シャッフルの 2 つのボタン */
@Composable
fun PlayShuffleButtons(onPlay: () -> Unit, onShuffle: () -> Unit, modifier: Modifier = Modifier) {
    if (com.uyatame.ucrt.glass.LocalGlass.current.on) {
        // Liquid Glass: 「再生」は青いガラス、「シャッフル」は素のガラスのカプセル
        ButtonFlow(modifier, 10.dp) {
            com.uyatame.ucrt.glass.GlassButton(onPlay, FluentIcons.Play, S(R.string.play), blue = true)
            com.uyatame.ucrt.glass.GlassButton(onShuffle, AppIcons.Shuffle, S(R.string.shuffle_2))
        }
        return
    }
    ButtonFlow(modifier, 12.dp) {
        UButton(onPlay) {
            Icon(FluentIcons.Play, null, Modifier.size(18.dp))
            Text(S(R.string.play))
        }
        UTonalButton(onShuffle) {
            Icon(AppIcons.Shuffle, null, Modifier.size(18.dp))
            Text(S(R.string.shuffle_2))
        }
    }
}
