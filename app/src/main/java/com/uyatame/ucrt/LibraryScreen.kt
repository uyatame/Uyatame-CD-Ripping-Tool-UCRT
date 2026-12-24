@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.uyatame.ucrt

import com.uyatame.ucrt.glass.GlassLead
import com.uyatame.ucrt.glass.GlassTopFrame
import com.uyatame.ucrt.glass.backdropSource
import com.uyatame.ucrt.glass.onGlassSub
import com.uyatame.ucrt.glass.onGlassText
import com.uyatame.ucrt.glass.topInset
import com.uyatame.ucrt.glass.artBlurHeader
import com.uyatame.ucrt.fluent.FluentIcons
import androidx.compose.runtime.collectAsState
import com.uyatame.ucrt.fluent.DropdownMenuItem
import com.uyatame.ucrt.fluent.DropdownMenu
import androidx.compose.ui.graphics.luminance
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.uyatame.ucrt.player.ExternalMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import com.uyatame.ucrt.library.ArtLoader
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import com.uyatame.ucrt.fluent.AlertDialog
import com.uyatame.ucrt.fluent.Checkbox
import com.uyatame.ucrt.fluent.FilledTonalButton
import com.uyatame.ucrt.fluent.LocalContentColor
import com.uyatame.ucrt.fluent.FilterChip
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.IconButton
import com.uyatame.ucrt.fluent.LinearProgressIndicator
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.ModalBottomSheet
import com.uyatame.ucrt.fluent.OutlinedTextField
import com.uyatame.ucrt.fluent.Surface
import com.uyatame.ucrt.fluent.Text
import com.uyatame.ucrt.fluent.TextButton
import com.uyatame.ucrt.fluent.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.data.Keys
import com.uyatame.ucrt.library.genreRows
import com.uyatame.ucrt.library.sortGenres
import com.uyatame.ucrt.library.LibAlbum
import com.uyatame.ucrt.library.LibTrack
import com.uyatame.ucrt.library.Quality
import com.uyatame.ucrt.library.QualityClass
import com.uyatame.ucrt.library.UNKNOWN_ALBUM
import com.uyatame.ucrt.library.UNKNOWN_ARTIST
import com.uyatame.ucrt.meta.ReleaseCandidate
import com.uyatame.ucrt.tags.TagEditor

// =====================================================================
// ライブラリ: トップ(カテゴリーのアイコン)から、カテゴリー → アルバム → 曲 とたどる。
// 行き先は vm.libStack に積む(戻るボタンで 1 つ戻る)。
// =====================================================================

@Composable
fun LibraryScreen(vm: MainViewModel, s: AppSettings) {
    val route = vm.libStack.lastOrNull()
    BackHandler(enabled = route != null) { vm.libPop() }
    // 曲情報を変えるとアルバムのまとまりが変わるので、新しい名前で開き直す
    LaunchedEffect(vm.albums, vm.pendingAlbumTitle, vm.tagSaving, vm.libScanning) {
        val t = vm.pendingAlbumTitle ?: return@LaunchedEffect
        if (vm.tagSaving || vm.libScanning) return@LaunchedEffect
        vm.albums.firstOrNull { it.title == t }?.let { a ->
            if (vm.libStack.lastOrNull()?.startsWith("album:") == true) vm.libReplaceTop("album:" + a.key)
            else vm.libPush("album:" + a.key)
        }
        vm.pendingAlbumTitle = null
    }
    // 行き先ごとに、スクロールの位置などを覚えておく(曲を再生してから戻ったときなどに、元の位置に戻れるように)
    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val glass = com.uyatame.ucrt.glass.LocalGlass.current
    Box(Modifier.fillMaxSize()) {
        // 選んでいる間は、一覧の終わりが下の帯に隠れないよう、その分だけ上げる
        // (Liquid Glass では、選ぶ帯は下部バーの場所に出す(Ui.kt)。一覧の下の余白は自動で合う)
        val lift = if (vm.selecting && !glass.on) 72.dp else 0.dp
        Box(Modifier.fillMaxSize().padding(bottom = lift)) {
            holder.SaveableStateProvider(route ?: "home") { LibraryRoute(vm, s, route) }
        }
        if (vm.selecting && !glass.on) SelectionBar(vm, Modifier.align(Alignment.BottomCenter).padding(bottom = barInset()))
    }
    // 選んでいる間の戻るボタンは、選ぶのをやめる(ページの戻るより先に受け取る)
    BackHandler(enabled = vm.selecting) { vm.endSelection() }
}

@Composable
private fun LibraryRoute(vm: MainViewModel, s: AppSettings, route: String?) {
    when {
        route == null -> if (s.libTop == 1) LibraryHome(vm, s) else LibraryTop(vm, s)
        route == "search" -> SearchPage(vm)
        route.startsWith("cat:") -> CategoryPage(vm, s, route.removePrefix("cat:"))
        route.startsWith("album:") -> {
            val a = vm.albumByKey(route.removePrefix("album:"))
            if (a != null) AlbumDetail(vm, a) else MissingPage(vm)
        }
        // 曲情報の編集(曲・アルバムのメニューや再生画面から開く。アルバムの画面の編集と同じもの)
        // ("edit:<アルバム>\n<曲>" なら、その曲までスクロールして開く)
        route.startsWith("edit:") -> {
            val rest = route.removePrefix("edit:")
            val a = vm.albumByKey(rest.substringBefore('\n'))
            val focus = rest.substringAfter('\n', "").takeIf { it.isNotEmpty() }
            if (a != null) EditTagsPage(vm, a, focus) { vm.libPop() } else MissingPage(vm)
        }
        route.startsWith("artist:") -> ArtistPage(vm, route.removePrefix("artist:"))
        route.startsWith("genre:") -> GenrePage(vm, route.removePrefix("genre:"))
        route.startsWith("year:") -> {
            val y = route.removePrefix("year:")
            AlbumCollectionPage(
                vm, s, y.ifEmpty { S(R.string.unknown_year) },
                // 一覧を作り直すのは、ライブラリが変わったときだけ(画面を描き直すたびに全アルバムを調べない)
                remember(vm.albums, y) { vm.albums.filter { it.year == y } }, sortable = false, key = route,
            )
        }
        route.startsWith("folder:") -> {
            val f = route.removePrefix("folder:")
            AlbumCollectionPage(
                vm, s, f.substringAfterLast('/').ifEmpty { "/" },
                // そのフォルダの下(子フォルダも含む)のアルバム
                remember(vm.albums, f) {
                    vm.albums.filter { a -> a.tracks.any { trackFolder(it).let { p -> p == f || p.startsWith("$f/") } } }.sortedBy { folderPath(it).lowercase() }
                },
                sortable = false, key = route, subtitle = f,
            )
        }
        route.startsWith("playlist:") -> PlaylistPage(vm, route.removePrefix("playlist:"))
        route.startsWith("dir:") -> FolderBrowsePage(vm, route.removePrefix("dir:"))
        route.startsWith("files:") -> FileExplorerPage(vm, route.removePrefix("files:"))
        route.startsWith("netdir:") -> NetworkBrowsePage(vm, route.removePrefix("netdir:"))
        route == "shuffleskip" -> ShuffleSkipPage(vm)
        route == "duplicates" -> DuplicatesPage(vm)
        else -> LibraryHome(vm, s)
    }
}

// ---------------- 共通の部品 ----------------

/** 戻るボタン付きの見出し */
@Composable
internal fun PageTop(vm: MainViewModel, title: String, sub: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    if (com.uyatame.ucrt.glass.LocalGlass.current.on) {
        com.uyatame.ucrt.glass.GlassHeader(title, sub, lead = { IconButton({ vm.libPop() }) { Icon(FluentIcons.ArrowLeft, S(R.string.back)) } }, actions = actions)
        return
    }
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ vm.libPop() }) { Icon(FluentIcons.ArrowLeft, S(R.string.back)) }
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            // (右にボタンが多いと題の幅が狭いので、2 行まで折り返す)
            Text(title, style = FluentTheme.typography.title2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!sub.isNullOrEmpty()) {
                Text(sub, style = FluentTheme.typography.caption1, color = onGlassSub(FluentTheme.colors.foreground2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        actions()
    }
}

@Composable
private fun MissingPage(vm: MainViewModel) {
    GlassTopFrame({
        Column {
            PageTop(vm, "")
        }
    }) {
        EmptyArea {
            EmptyState(
                AppIcons.Album, S(R.string.not_found),
                S(R.string.library_may_still_be_loading),
            )
        }
    }
}

/** 曲の合計時間と曲数(例: 12曲 ・ 48:10) */
private fun countText(tracks: List<LibTrack>): String {
    val d = fmtMs(tracks.sumOf { it.durationMs })
    return S(R.string.songs_6, tracks.size, d)
}

/** 検索用に文字をそろえる(全角/半角、大文字/小文字、カタカナ/ひらがな) */
private fun norm(s: String): String {
    val n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC).lowercase()
    val sb = StringBuilder(n.length)
    for (c in n) sb.append(if (c in 'ァ'..'ヶ') (c - 0x60) else c)
    return sb.toString()
}

// ---------------- 曲を選ぶ(まとめてプレイリストへ) ----------------

/** 選ぶモードを始めるボタン(ページの上の帯に置く) */
@Composable
private fun SelectButton(vm: MainViewModel) {
    IconButton({ vm.startSelection(null) }) { Icon(FluentIcons.CheckmarkCircle, S(R.string.select_songs)) }
}

/** このページの曲を「すべて選択」の対象にする(ページを離れたら外す) */
@Composable
private fun SelectionPool(vm: MainViewModel, all: List<LibTrack>) {
    DisposableEffect(all) {
        vm.selectionPool = all
        onDispose { if (vm.selectionPool === all) vm.selectionPool = null }
    }
}

/**
 * 選ぶモードの帯(ライブラリの下に重ねて出す)。やめる・選んだ数・すべて選択・プレイリストに追加。
 * ページを移っても選んだ曲は残るので、いくつかのアルバムから選んでまとめて入れられる
 */
@Composable
internal fun SelectionBar(vm: MainViewModel, modifier: Modifier) {
    val glassOn = com.uyatame.ucrt.glass.LocalGlass.current.on
    val box: @Composable (@Composable () -> Unit) -> Unit = { inner ->
        // (Liquid Glass では、下部バーのカプセルの中に出る)
        if (glassOn) Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { inner() }
        else Surface(
            modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            shape = RoundedCornerShape(themedCorner(20.dp)),
            color = FluentTheme.colors.brandBackgroundTint,
            shadowElevation = 6.dp,
        ) { inner() }
    }
    box {
        Row(Modifier.padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ vm.endSelection() }) { Icon(FluentIcons.Dismiss, S(R.string.cancel)) }
            Text(
                S(R.string.songs_selected, vm.selectedSongs.size), style = FluentTheme.typography.body1Strong,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            vm.selectionPool?.let { pool ->
                val allPicked = pool.isNotEmpty() && pool.all { vm.isSelected(it.uri) }
                val label = if (allPicked) S(R.string.deselect_all) else S(R.string.select_all)
                val flip = { if (allPicked) vm.unselectAll(pool) else vm.selectAll(pool) }
                // (狭い画面や大きな文字では、選んだ曲の数が見えるようにアイコンにする)
                if (roomWidth() < 380f) IconButton(flip) {
                    Icon(FluentIcons.CheckmarkCircle, label, tint = if (allPicked) FluentTheme.colors.brandForeground1 else LocalContentColor.current)
                } else TextButton(flip) { Text(label, maxLines = 1) }
            }
            // 選んだ曲を全曲シャッフルに入れない(全部もう外していれば、入れる)
            val picked = vm.selectedSongs.toList()
            val allSkip = picked.isNotEmpty() && picked.all { vm.store.isSkip(it) }
            IconButton({
                val tracks = picked.mapNotNull { vm.trackMap[it] }
                if (tracks.isNotEmpty()) { vm.setShuffleSkip(tracks, !allSkip); vm.endSelection() }
            }, enabled = picked.isNotEmpty()) {
                Icon(AppIcons.Shuffle, if (allSkip) S(R.string.shuffle_skip_include) else S(R.string.shuffle_skip_exclude))
            }
            UTonalButton({ vm.addSelectedToPlaylist() }, enabled = vm.selectedSongs.isNotEmpty()) {
                // (狭い画面では、選んだ曲の数が見えるようにアイコンだけにする)
                val wide = androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp / it.fontScale.coerceAtLeast(1f) >= 480 }
                Icon(AppIcons.PlaylistAdd, if (wide) null else S(R.string.add_to_playlist), Modifier.size(18.dp))
                if (wide) {
                    Text(S(R.string.add_to_playlist))
                }
            }
        }
    }
}

// ---------------- トップ ----------------

private val TILE_IDS = listOf(
    "albums", "artists", "songs", "favorites", "check", "playlists", "recent", "history", "top", "hires", "genres", "years", "folders", "network",
)

private fun tileIcon(id: String): ImageVector = when (id) {
    "albums" -> AppIcons.Album
    "artists" -> FluentIcons.Person
    "songs" -> AppIcons.MusicNote
    "favorites" -> FluentIcons.Heart
    "check" -> AppIcons.Headphones
    "playlists" -> AppIcons.Queue
    "recent" -> AppIcons.NewAdded
    "history" -> AppIcons.History
    "top" -> AppIcons.Trending
    "hires" -> AppIcons.HiRes
    "genres" -> AppIcons.Genre
    "years" -> FluentIcons.Calendar
    "network" -> AppIcons.Network
    else -> AppIcons.Folder
}

private fun tileLabel(id: String): String = when (id) {
    "albums" -> S(R.string.albums)
    "artists" -> S(R.string.artists)
    "songs" -> S(R.string.songs)
    "favorites" -> S(R.string.favorites)
    "check" -> S(R.string.sound_check)
    "playlists" -> S(R.string.playlists)
    "recent" -> S(R.string.recently_added)
    "history" -> S(R.string.recently_played)
    "top" -> S(R.string.most_played)
    "hires" -> S(R.string.by_quality)
    "genres" -> S(R.string.genres)
    "years" -> S(R.string.years)
    "network" -> S(R.string.network)
    else -> S(R.string.folders)
}

/** 設定の文字列 → (カテゴリー, 表示するか) の並び */
private fun tileOrder(setting: String): List<Pair<String, Boolean>> {
    val out = ArrayList<Pair<String, Boolean>>()
    setting.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { e ->
        val id = e.removePrefix("-")
        if (id in TILE_IDS && out.none { it.first == id }) out.add(id to !e.startsWith("-"))
    }
    TILE_IDS.forEach { id -> if (out.none { it.first == id }) out.add(id to true) }
    return out
}

private fun encodeTiles(list: List<Pair<String, Boolean>>): String =
    list.joinToString(",") { (if (it.second) "" else "-") + it.first }

/**
 * トップにジャケットの列(最近追加・最近再生)を出すか。カテゴリーと同じ設定の文字列に「-strip:recent」のように書く
 * (書いていなければ出す)。これは今までの設定で、最近追加・最近再生だけ。ほかのカテゴリーは artOn を使う
 */
private fun stripOn(setting: String, id: String): Boolean =
    setting.split(',').none { it.trim() == "-strip:$id" }

/** ジャケットの列をほかのカテゴリーでも使えるようにした分(ネットワークはジャケットが無いので除く) */
private val ART_IDS = TILE_IDS.filter { it != "network" }

/**
 * トップに、そのカテゴリーのジャケットの列を出すか(カテゴリーの表示とは別に、列だけの設定)。
 * 最近追加・最近再生は今までの「-strip:recent」(書いていなければ出す。今までのトップは変わらない)。
 * ほかは「art:favorites」のように書く(書いていなければ出さない)
 */
private fun artOn(setting: String, id: String): Boolean =
    if (id == "recent" || id == "history") stripOn(setting, id) else setting.split(',').any { it.trim() == "art:$id" }

/** 列の設定の書き出し(artOn の逆。最近追加・最近再生は「-strip:」、ほかは「art:」) */
private fun artToken(id: String, on: Boolean): String =
    if (id == "recent" || id == "history") (if (on) "" else ",-strip:$id") else (if (on) ",art:$id" else "")

/** そのカテゴリーのアイコンを消すか(設定に「noicon:favorites」と書く。列だけで開けるようにするとき) */
private fun iconOff(setting: String, id: String): Boolean =
    setting.split(',').any { it.trim() == "noicon:$id" }

/** ジャケットの列の中身の最大の数 */
private const val ART_ROW_MAX = 15

/** ライブラリ(アルバムの一覧)だけで決まる列。再生履歴やお気に入りが変わっても作り直さない */
private val LIBRARY_ROWS = setOf("albums", "songs", "recent", "hires", "artists", "genres", "years", "folders")

/** グループの列の 1 件(アーティスト・ジャンル・年・フォルダ・プレイリスト): 名前・件数・開く行き先・ジャケット(代表のアルバム) */
private class GroupArt(val name: String, val sub: String, val route: String, val cover: LibAlbum?)

/** ジャケットの列の中身: アルバムの列(押すとそのアルバム)か、グループの列(押すとそのグループのページ) */
private class ArtRow(val albums: List<LibAlbum> = emptyList(), val groups: List<GroupArt> = emptyList()) {
    val isEmpty get() = albums.isEmpty() && groups.isEmpty()
}

/**
 * ジャケットの列に並べるもの(カテゴリーごと。最大 ART_ROW_MAX 件)。
 * アルバムの列は、押したジャケットの並びのまま、最後まで再生したら次のアルバムへ進む。
 * グループの列(アーティスト・ジャンル・年・フォルダ・プレイリスト)は、ジャケットに名前を添え、押すとそのグループのページを開く
 */
private fun artRow(vm: MainViewModel, id: String, albums: List<LibAlbum>, albumByKey: Map<String, LibAlbum>): ArtRow {
    val store = vm.store
    fun fromTracks(uris: Sequence<String>) =
        uris.mapNotNull { vm.albumKeyOf(it) }.distinct().mapNotNull { albumByKey[it] }.take(ART_ROW_MAX).toList()
    fun albumsOf(l: List<LibAlbum>) = ArtRow(albums = l)
    return when (id) {
        "albums" -> albumsOf(albums.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() })).take(ART_ROW_MAX))
        "recent", "songs" -> albumsOf(albums.sortedByDescending { it.added }.take(ART_ROW_MAX))
        "history" -> albumsOf(fromTracks(store.history.asSequence().map { it.uri }))
        "favorites" -> albumsOf((store.favAlbums.mapNotNull { albumByKey[it] } + fromTracks(store.favTracks.asSequence())).distinctBy { it.key }.take(ART_ROW_MAX))
        "check" -> albumsOf(fromTracks(store.checkTracks.asSequence()))
        "top" -> albumsOf(fromTracks(store.counts.entries.asSequence().filter { it.value > 0 }.sortedByDescending { it.value }.map { it.key }))
        "hires" -> albumsOf(albums.filter { Quality.classOf(it) == QualityClass.HiRes }.sortedByDescending { it.added }.take(ART_ROW_MAX))
        // アーティスト: アルバムの多い順。ジャケットは新しいアルバム
        "artists" -> ArtRow(groups = albums.groupBy { it.artist }.entries.sortedByDescending { it.value.size }.take(ART_ROW_MAX)
            .map { (n, l) -> GroupArt(n, S(R.string.albums_3, l.size), "artist:$n", l.maxByOrNull { it.year }) })
        // ジャンル: 曲のあるジャンルを、アルバムの多い順に
        "genres" -> ArtRow(groups = albums.groupBy { a -> a.first.genre }.filterKeys { it.isNotEmpty() }.entries
            .sortedByDescending { it.value.size }.take(ART_ROW_MAX)
            .map { (g, l) -> GroupArt(g, S(R.string.albums_3, l.size), "genre:$g", l.maxByOrNull { it.added }) })
        // 年: 新しい年から
        "years" -> ArtRow(groups = albums.filter { it.year.isNotEmpty() }.groupBy { it.year }.entries.sortedByDescending { it.key }.take(ART_ROW_MAX)
            .map { (y, l) -> GroupArt(y, S(R.string.albums_3, l.size), "year:$y", l.maxByOrNull { it.added }) })
        // フォルダ: 名前順(アルバムが直接入っているフォルダ)
        "folders" -> ArtRow(groups = albums.groupBy { a -> folderPath(a) }.entries.sortedBy { it.key.lowercase() }.take(ART_ROW_MAX)
            .map { (f, l) -> GroupArt(f.substringAfterLast('/').ifEmpty { "/" }, S(R.string.albums_3, l.size), "dir:$f", l.maxByOrNull { it.added }) })
        // プレイリスト: 名前順に。ジャケットは 1 曲目(ライブラリに無ければ無し)
        "playlists" -> ArtRow(groups = store.playlists.take(ART_ROW_MAX).map { p ->
            val cover = p.uris.firstNotNullOfOrNull { vm.albumKeyOf(it) }?.let { albumByKey[it] }
            GroupArt(p.name, S(R.string.tracks, p.uris.size), "playlist:" + p.id, cover)
        })
        else -> ArtRow()
    }
}

/** グループの列(ジャケットに名前を添える)。押すと、そのグループのページを開く */
@Composable
private fun GroupStrip(vm: MainViewModel, list: List<GroupArt>) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
        items(list, key = { it.route }) { g ->
            Column(
                Modifier.width(132.dp).clip(RoundedCornerShape(themedCorner(12.dp))).clickable { vm.libPush(g.route) },
            ) {
                val c = g.cover
                if (c != null) ArtImage(c.key, c.first.uri, c.first.coverUri, Modifier.fillMaxWidth().aspectRatio(1f), 12.dp)
                else CoverBox(null, Modifier.fillMaxWidth().aspectRatio(1f), 12.dp)
                Text(
                    g.name, style = FluentTheme.typography.body2Strong, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                )
                Text(
                    g.sub, style = FluentTheme.typography.caption1, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = FluentTheme.colors.foreground2, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
                )
            }
        }
    }
}

/**
 * ライブラリのトップ(リスト。UAPP のような形): 上に棚(最近再生・最近追加・よく聴く。CD が入っていれば取り込みの入口)、
 * 下にカテゴリーの一覧(アイコン・名前・件数)。並びと出す・出さないは、アイコンのトップと同じ設定(libTiles)。
 * 右上は 検索・ライブラリの表示・並べ替え・設定
 */
@Composable
private fun LibraryTop(vm: MainViewModel, s: AppSettings) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.addLibraryFolder(uri)
    }
    var viewSheet by remember { mutableStateOf(false) }
    if (viewSheet) LibraryViewSheet(vm, s) { viewSheet = false }
    var editTiles by remember { mutableStateOf(false) }
    if (editTiles) TileEditDialog(vm, s) { editTiles = false }
    val albums = vm.albums
    val store = vm.store
    val counts = rememberLibCounts(vm)
    val albumByKey = remember(albums) { albums.associateBy { it.key } }
    // 棚の中身は、その持ち主(ライブラリ・再生履歴・再生回数)が変わったときだけ、画面の処理の外で作る
    // (よく聴くは再生回数の全部を並べ替えるので、曲が変わるたびに画面の処理の中で作ると引っかかる)
    val played by androidx.compose.runtime.produceState<List<LibAlbum>>(emptyList(), albums, store.history) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { artRow(vm, "history", albums, albumByKey).albums }
    }
    val added by androidx.compose.runtime.produceState<List<LibAlbum>>(emptyList(), albums) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { artRow(vm, "recent", albums, albumByKey).albums }
    }
    val top by androidx.compose.runtime.produceState<List<LibAlbum>>(emptyList(), albums, store.counts) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { artRow(vm, "top", albums, albumByKey).albums }
    }
    // サイドメニューのとき: カテゴリーはメニューにあるので、一覧の代わりに最近の曲をジャケットの格子で出す
    val side = LocalSideNav.current
    // 2 枚に満たない棚は出さない(1 枚だけだと寂しく見えるため)。出さない棚は、下の一覧から開ける
    val shelves = if (side) emptyList() else listOf(
        Triple("history", R.string.home_shelf_played, played),
        Triple("recent", R.string.home_shelf_added, added),
        Triple("top", R.string.home_shelf_top, top),
    ).filter { it.third.size >= 2 }
    val shelfIds = shelves.map { it.first }.toSet()
    val nasOn = s.featureOn(Features.NAS)
    val rows = remember(s.libTiles, nasOn, shelfIds) {
        tileOrder(s.libTiles).filter { (id, on) -> on && (nasOn || id != "network") && id !in shelfIds }.map { it.first }
    }
    val st = androidx.compose.foundation.lazy.rememberLazyListState()
    // トップでライブラリのタブをもう一度押したら、先頭へ戻す
    ResetScrollOn(vm.libScrollTop) { st.animateScrollToItem(0) }
    Box(Modifier.fillMaxSize()) {
    // 見出し(ガラスのときは上の帯に、オフのときは一覧といっしょにスクロールする)
    val headTop: @Composable () -> Unit = {
        ScreenHeader(S(R.string.library)) {
            IconButton({ vm.libPush("search") }, Modifier.size(44.dp)) { Icon(FluentIcons.Search, S(R.string.search_songs_albums_and_artists)) }
            IconButton({ viewSheet = true }, Modifier.size(44.dp)) { Icon(AppIcons.Tune, S(R.string.lib_view)) }
            IconButton({ editTiles = true }, Modifier.size(44.dp)) { Icon(FluentIcons.Edit, S(R.string.reorder_categories)) }
        }
    }
    val glassTop = com.uyatame.ucrt.glass.LocalGlass.current.on
    GlassTopFrame({ Box(Modifier.padding(horizontal = 16.dp)) { headTop() } }, inline = true) {
        LazyColumn(
            Modifier.fillMaxSize(), state = st,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = topInset(), bottom = 24.dp + barInset()),
        ) {
            item(key = "\u0000head") {
                if (!glassTop) headTop()
            }
            // 新しい曲を探している間は、細い線と件数(新しい曲が無いときの自動の確認では、何も出さない)
            if (vm.libScanning && (vm.libFull || vm.libNew > 0 || albums.isEmpty())) {
                item(key = "scan") {
                    Column {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(
                            if (vm.libFull) S(R.string.rescanning_library, vm.libProgress) else S(R.string.scanning_for_new_songs, vm.libProgress),
                            style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2, modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                }
            }
            if (albums.isEmpty() && !vm.libScanning) {
                item(key = "empty") {
                    EmptyState(
                        AppIcons.Library, S(R.string.no_songs_yet), S(R.string.ripped_cds_appear_here_you), S(R.string.add_music_folder),
                    ) { picker.launch(null) }
                }
                return@LazyColumn
            }
            // 「○枚・○曲」と全曲シャッフル(前の版のトップと同じ)
            item(key = "summary") {
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        S(R.string.albums_songs, albums.size, albums.sumOf { it.tracks.size }),
                        style = FluentTheme.typography.body2Strong, color = FluentTheme.colors.foreground2,
                        modifier = Modifier.weight(1f).padding(start = 4.dp),
                    )
                    UTonalButton({ vm.shuffleAll() }) {
                        Icon(AppIcons.Shuffle, null, Modifier.size(18.dp))
                        Text(S(R.string.shuffle_all))
                    }
                }
            }
            if (side) {
                // 最近再生・最近追加・よく聴く を、それぞれ 3 列 × 2 段の格子で(見出しの「すべて」で全部)
                for ((id, title, list) in listOf(
                    Triple("history", R.string.home_shelf_played, played),
                    Triple("recent", R.string.home_shelf_added, added),
                    Triple("top", R.string.home_shelf_top, top),
                )) {
                    if (list.isEmpty()) continue
                    item(key = "gh:$id") {
                        ListHeading(S(title), Modifier.padding(start = 4.dp, top = 8.dp)) {
                            TextButton({ vm.libPush("cat:$id") }) { Text(S(R.string.all)) }
                        }
                    }
                    val order = MainViewModel.AlbumOrder("lib:$id", list.map { it.key })
                    list.take(6).chunked(3).forEachIndexed { i, row ->
                        item(key = "g:$id:$i") {
                            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                for (a in row) AlbumTile(vm, a, Modifier.weight(1f), order = order)
                                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
            item(key = "shelves") { LibraryShelves(vm, shelves) }
            if (shelves.isNotEmpty()) item(key = "catHead") { Spacer(Modifier.height(8.dp)) }
            // カテゴリーの一覧(行 56: 灰のアイコン・名前・件数)。サイドメニューのときはメニューにあるので出さない
            items(if (side) emptyList() else rows, key = { "cat:$it" }) { id ->
                Row(
                    Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(12.dp)).clickable { vm.libPush("cat:$id") }.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(tileIcon(id), null, Modifier.size(24.dp), tint = FluentTheme.colors.foreground2)
                    Spacer(Modifier.width(20.dp))
                    Text(tileLabel(id), fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    counts[id]?.takeIf { it.isNotEmpty() }?.let { Text(it, fontSize = 13.sp, color = FluentTheme.colors.foreground2, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")) }
                    Spacer(Modifier.width(8.dp))
                    Icon(FluentIcons.ChevronRight, null, Modifier.size(18.dp), tint = FluentTheme.colors.foreground3)
                }
            }
        }
    }
    }
}

/** カテゴリーごとの件数(アイコンのトップと、リストのトップで使う) */
@Composable
private fun rememberLibCounts(vm: MainViewModel): Map<String, String> {
    val albums = vm.albums
    val store = vm.store
    val netCtx = androidx.compose.ui.platform.LocalContext.current
    // ネットワークの場所の数は保存場所から読むので、画面の処理の外で(画面に戻ったときに読み直す)
    val netCount by androidx.compose.runtime.produceState(0, vm.resumeTick) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.uyatame.ucrt.network.NetSourceStore.all(netCtx).size }.getOrDefault(0)
        }
    }
    // ライブラリから数えるもの(全曲を調べるので重い)は、ライブラリが変わったときだけ、画面の処理の外で数える
    // (数え終わるまでは前の数を出したまま。曲の多いライブラリで画面が引っかからないように)。
    // 再生履歴は曲が変わるたびに増えるので、そちらは別に数える
    val libCounts by androidx.compose.runtime.produceState<Map<String, String>>(emptyMap(), albums) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val tracks = albums.sumOf { it.tracks.size }
        mapOf(
            "albums" to "${albums.size}",
            "artists" to "${albums.map { it.artist }.distinct().size}",
            "songs" to "$tracks",
            "hires" to S(R.string.hi_res_2, albums.count { Quality.classOf(it) == QualityClass.HiRes }),
            "genres" to "${HashSet<String>().also { g -> for (a in albums) for (t in a.tracks) if (t.genre.isNotEmpty()) g.add(t.genre) }.size}",
            "years" to "${albums.map { it.year }.filter { it.isNotEmpty() }.distinct().size}",
            // フォルダの名前は、同じフォルダでは 1 度だけ作る(曲ごとに Uri.decode しない)
            "folders" to "${HashSet<String>().also { f -> val seen = HashSet<String>(); for (a in albums) for (t in a.tracks) if (seen.add(t.folderId)) f.add(trackFolder(t)) }.size}",
        )
    } }
    val counts = remember(libCounts, netCount, vm.trackMap, store.favTracks, store.favAlbums, store.favArtists, store.checkTracks, store.playlists, store.history) {
        libCounts + mapOf(
            "favorites" to "${store.favTracks.size + store.favAlbums.size + store.favArtists.size}",
            // ライブラリに今ある曲だけを数える(無くなった曲を数えない)
            "check" to "${store.checkTracks.count { vm.trackMap.containsKey(it) }}",
            "network" to "${netCount}",
            "playlists" to "${store.playlists.size}",
            "history" to "${store.history.size}",
        )
    }
    return counts
}

/** 「ライブラリの表示」: トップ(アルバム/アイコン)、アルバムの列数、ジャケットに再生ボタン、リスト表示、読み直す */
@Composable
internal fun LibraryViewSheet(vm: MainViewModel, s: AppSettings, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(S(R.string.lib_view), style = FluentTheme.typography.title3)
            Segmented(S(R.string.lib_top), listOf(S(R.string.lib_top_list), S(R.string.lib_top_icons)), s.libTop) { vm.set(Keys.libTop, it) }
            Segmented(S(R.string.lib_cols), listOf("2", "3"), s.albumCols - 2) { vm.set(Keys.albumCols, it + 2) }
            SwitchRow(S(R.string.lib_cover_play), null, s.coverPlay) { vm.set(Keys.coverPlay, it) }
            SwitchRow(S(R.string.list_view), null, s.libraryList) { vm.set(Keys.libraryList, it) }
            val hasFolders = s.outputUri != null || s.libraryFolders.isNotEmpty()
            UOutlinedButton({ onDismiss(); vm.refreshLibrary(fresh = true) }, enabled = !vm.libScanning && hasFolders) {
                Icon(FluentIcons.ArrowClockwise, null, Modifier.size(18.dp))
                Text(S(R.string.rescan_library))
            }
        }
    }
}

@Composable
private fun LibraryHome(vm: MainViewModel, s: AppSettings) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.addLibraryFolder(uri)
    }
    val hasFolders = s.outputUri != null || s.libraryFolders.isNotEmpty()
    var editTiles by remember { mutableStateOf(false) }
    if (editTiles) TileEditDialog(vm, s) { editTiles = false }
    var viewSheet by remember { mutableStateOf(false) }
    if (viewSheet) LibraryViewSheet(vm, s) { viewSheet = false }
    val albums = vm.albums
    val store = vm.store
    val counts = rememberLibCounts(vm)
    // (NAS を使わないなら、ネットワークのカテゴリーは出さない)
    val nasOn = s.featureOn(Features.NAS)
    val order = remember(s.libTiles, nasOn) { tileOrder(s.libTiles).filter { nasOn || it.first != "network" } }
    // アイコンを出すカテゴリー(表示がオンで、アイコンを消していないもの)
    val tiles = remember(order, s.libTiles) { order.filter { it.second && !iconOff(s.libTiles, it.first) }.map { it.first } }
    // ジャケットの列を出すカテゴリー(列の並びも、カテゴリーの並びに従う)。
    // 最近追加・最近再生は今までどおり(カテゴリーがオンで、列もオフにしていないとき)。ほかは、列をオンにしたとき。
    // カテゴリーがオフでも、列をオンにしていれば出す(アイコンを出さずに、ジャケットだけから開ける)
    // どのカテゴリーも同じ規則: アイコン = 表示オン かつ アイコンを消していない / 列 = 列がオン(カテゴリーの表示がオフでも、列がオンなら出す)
    val rowIds = remember(order, s.libTiles) {
        order.filter { (id, on) ->
            if (id == "recent" || id == "history") {
                // 今までの設定を守る: カテゴリーがオフなら、列も出さない(「-recent」と書いてあるトップは変わらない)。
                // 新しく「アイコンだけ消して列を出す」ときは、カテゴリーはオンのまま noicon: を書く
                on && stripOn(s.libTiles, id)
            } else id in ART_IDS && artOn(s.libTiles, id)
        }.map { it.first }
    }
    // 曲が変わるたびに作り直すので、アルバムはキーの表で引く(列は最大 ART_ROW_MAX 枚)
    val albumByKey = remember(albums) { albums.associateBy { it.key } }
    // 列の中身: ライブラリだけで決まる列(アルバム・年・フォルダなど)は、ライブラリが変わったときだけ作り直す。
    // 再生履歴・お気に入りなどで変わる列は、その持ち主(store)が変わったときだけ作り直す(曲が変わるたびに全部を作り直さない)
    // (どちらも画面の処理の外で作る。作り終わるまでは前の列を出したまま)
    val libRows by androidx.compose.runtime.produceState<Map<String, ArtRow>>(emptyMap(), rowIds, albums) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            rowIds.filter { it in LIBRARY_ROWS }.associateWith { artRow(vm, it, albums, albumByKey) }
        }
    }
    val storeRows by androidx.compose.runtime.produceState<Map<String, ArtRow>>(
        emptyMap(), rowIds, albums, store.history, store.favAlbums, store.favTracks, store.checkTracks, store.counts, store.playlists,
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            rowIds.filter { it !in LIBRARY_ROWS }.associateWith { artRow(vm, it, albums, albumByKey) }
        }
    }
    val full: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

    val homeState = rememberLazyGridState()
    // トップでライブラリのタブをもう一度押したら、先頭へ戻す
    ResetScrollOn(vm.libScrollTop) { homeState.animateScrollToItem(0) }
    Box(Modifier.fillMaxSize()) {
    // 見出し(ガラスのときは上の帯に、オフのときは一覧といっしょにスクロールする)
    val headTop: @Composable () -> Unit = {
        ScreenHeader(S(R.string.library)) {
            // ライブラリの表示(トップをアルバムに戻すなど)。アイコンのトップからも必ず開けるようにする
            IconButton({ viewSheet = true }) { Icon(AppIcons.Tune, S(R.string.lib_view)) }
            IconButton({ editTiles = true }) { Icon(FluentIcons.Edit, S(R.string.reorder_categories)) }
            // 手動の更新: すべての曲を読み直す(普段は新しく入った曲だけを自動で読み込む)
            IconButton({ vm.refreshLibrary(fresh = true) }, enabled = !vm.libScanning && hasFolders) {
                Icon(FluentIcons.ArrowClockwise, S(R.string.rescan_library))
            }
        }
    }
    val glassTop = com.uyatame.ucrt.glass.LocalGlass.current.on
    GlassTopFrame({ Box(Modifier.padding(horizontal = 16.dp)) { headTop() } }, inline = true) {
        LazyVerticalGrid(
            state = homeState,
            // カードの格子(電話の縦は 3 列。幅があれば増やす)
            columns = GridCells.Adaptive(108.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = topInset(), bottom = 24.dp + barInset()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "\u0000head", span = full) {
                if (!glassTop) headTop()
            }
            // 新しい曲が無いときの自動確認では、何も表示しない
            if (vm.libScanning && (vm.libFull || vm.libNew > 0 || albums.isEmpty())) {
                item(key = "scan", span = full) {
                    Column {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(
                            if (vm.libFull) S(R.string.rescanning_library, vm.libProgress)
                            else S(R.string.scanning_for_new_songs, vm.libProgress),
                            style = FluentTheme.typography.caption1,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                }
            }
            if (albums.isEmpty() && !vm.libScanning) {
                item(key = "empty", span = full) {
                    EmptyState(
                        AppIcons.Library, S(R.string.no_songs_yet),
                        S(R.string.ripped_cds_appear_here_you),
                        S(R.string.add_music_folder),
                    ) { picker.launch(null) }
                }
                return@LazyVerticalGrid
            }
            item(key = "search", span = full) {
                Surface(
                    onClick = { vm.libPush("search") },
                    // 検索の枠の形は、テーマのボタンの形に合わせる
                    shape = themedButtonShape(),
                    color = FluentTheme.colors.background4,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                ) {
                    Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(FluentIcons.Search, null, tint = FluentTheme.colors.foreground2)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            S(R.string.search_songs_albums_and_artists),
                            color = FluentTheme.colors.foreground2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            item(key = "shuffle", span = full) {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        S(R.string.albums_songs, albums.size, albums.sumOf { it.tracks.size }),
                        style = FluentTheme.typography.body2Strong, color = FluentTheme.colors.foreground2,
                        modifier = Modifier.weight(1f).padding(start = 4.dp),
                    )
                    UTonalButton({ vm.shuffleAll() }) {
                        Icon(AppIcons.Shuffle, null, Modifier.size(18.dp))
                        Text(S(R.string.shuffle_all))
                    }
                }
            }
            items(tiles, key = { "tile:$it" }) { id ->
                CategoryTile(tileIcon(id), tileLabel(id), counts[id].orEmpty()) { vm.libPush("cat:$id") }
            }
            // ジャケットの列(カテゴリーごと。見出しを押すと、そのカテゴリーのページへ)
            for (id in rowIds) {
                val row = libRows[id] ?: storeRows[id] ?: continue
                // 中身が空でも、見出しは出す(アイコンを消したカテゴリーでも、入口がなくならないように)。見出しを押すと、そのカテゴリーが開く
                item(key = "rowHead:$id", span = full) {
                    val title = if (id == "recent") S(R.string.recently_added_2) else if (id == "history") S(R.string.recently_played_2) else tileLabel(id)
                    ListHeading(title, Modifier.clip(RoundedCornerShape(8.dp)).clickable { vm.libPush("cat:$id") }.padding(start = 4.dp)) {
                        TextButton({ vm.libPush("cat:$id") }) { Text(if (id == "history") S(R.string.history) else S(R.string.all)) }
                    }
                }
                if (!row.isEmpty) {
                    item(key = "row:$id", span = full) {
                        if (row.groups.isNotEmpty()) GroupStrip(vm, row.groups) else AlbumStrip(vm, row.albums, "strip:$id")
                    }
                }
            }
        }
    }
    ScrollTopButton(remember(homeState) { derivedStateOf { homeState.firstVisibleItemIndex > 6 } }.value) { homeState.scrollToItem(0) }
    }
}

/** 横に流れるアルバムの列 */
@Composable
private fun AlbumStrip(vm: MainViewModel, list: List<LibAlbum>, from: String, tile: androidx.compose.ui.unit.Dp = 132.dp) {
    // 列に並んでいる順(最近追加・最近再生など)で、次のアルバムへ進む
    val order = remember(list, from) { MainViewModel.AlbumOrder(from, list.map { it.key }) }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
        items(list, key = { it.key }) { a -> AlbumTile(vm, a, Modifier.width(tile), order = order) }
    }
}

/**
 * ライブラリのトップ(アルバム)の上の棚: 最近再生・最近追加・よく聴く(前の版のホームの役割)。
 * CD が入っていて取り込み中でなければ、先頭に取り込みの入口も出す
 */
@Composable
private fun LibraryShelves(vm: MainViewModel, shelves: List<Triple<String, Int, List<LibAlbum>>>) {
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        if (vm.connected && vm.audioTracks.isNotEmpty() && !vm.busy) {
            UCard(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Row(
                    Modifier.fillMaxWidth().clickable { vm.requestOpenDisc() }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(FluentTheme.colors.brandBackgroundTint),
                        contentAlignment = Alignment.Center,
                    ) { Icon(AppIcons.Album, null, Modifier.size(24.dp), tint = FluentTheme.colors.brandForeground1) }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(S(R.string.home_rip_t), style = FluentTheme.typography.body1Strong)
                        Text(vm.albumTitle, style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(FluentIcons.ChevronRight, null, tint = FluentTheme.colors.foreground2)
                }
            }
        }
        for ((id, title, list) in shelves) {
            ListHeading(S(title), Modifier.padding(start = 4.dp)) {
                TextButton({ vm.libPush("cat:$id") }) { Text(S(R.string.all)) }
            }
            AlbumStrip(vm, list, "lib:$id", 120.dp)
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** カテゴリーのアイコン(タップで一覧へ) */
@Composable
private fun CategoryTile(icon: ImageVector, label: String, count: String, onClick: () -> Unit) {
    // Calm: 平らな面に細い線の四角いカード。左上に灰のアイコン、下に名前と件数(左寄せ)
    val sch = FluentTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().heightIn(min = 88.dp).clip(shape).background(sch.background2)
            .border(1.dp, sch.stroke1, shape).clickable(onClick = onClick).padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = sch.foreground2)
        Column(Modifier.padding(top = 4.dp)) {
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                count.ifEmpty { " " }, fontSize = 12.sp, color = sch.foreground2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
            )
        }
    }
}

/**
 * トップに並べるカテゴリーの並べ替え・表示の切り替え。
 * カテゴリーごとに「アイコン」と「ジャケット(その中身をジャケットの列で出す)」を選べる。
 * 両方出す・アイコンだけ(今まで)・ジャケットだけ(アイコンを出さずに、ジャケットから開く)。
 * 最近追加・最近再生は、今までどおり、カテゴリーをオンにするとアイコンと列が出る(列だけをオフにもできる)
 */
@Composable
private fun TileEditDialog(vm: MainViewModel, s: AppSettings, onDismiss: () -> Unit) {
    val list = remember {
        mutableStateListOf<Pair<String, Boolean>>().apply { addAll(tileOrder(s.libTiles).filter { s.featureOn(Features.NAS) || it.first != "network" }) }
    }
    // カテゴリーごとに、アイコンと列(ジャケット)を別々に選ぶ。
    // icon: アイコンを出すか / art: ジャケットの列を出すか。どちらもオフなら、カテゴリーごと隠す(list の表示がオフ)
    val icon = remember {
        mutableStateMapOf<String, Boolean>().apply { list.forEach { (id, on) -> put(id, on && !iconOff(s.libTiles, id)) } }
    }
    val art = remember {
        mutableStateMapOf<String, Boolean>().apply {
            ART_IDS.forEach { id ->
                // 最近追加・最近再生は、今までの設定(カテゴリーがオンで、列もオフにしていない)と同じ意味で読む
                val on = list.first { it.first == id }.second
                put(id, if (id == "recent" || id == "history") on && stripOn(s.libTiles, id) else artOn(s.libTiles, id))
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(S(R.string.reorder_categories_2)) },
        text = {
            Column {
                Text(S(R.string.home_layout_desc), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
                LazyColumn(Modifier.heightIn(max = 460.dp).padding(top = 8.dp)) {
                    itemsIndexed(list, key = { _, it -> it.first }) { i, (id, _) ->
                        val hasArt = id in ART_IDS
                        Column(Modifier.padding(vertical = 2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                // アイコンのチェック
                                Checkbox(icon[id] == true, { checked ->
                                    icon[id] = checked
                                    list[i] = id to (checked || art[id] == true)
                                })
                                Icon(tileIcon(id), null, Modifier.size(20.dp), tint = FluentTheme.colors.foreground2)
                                Spacer(Modifier.width(10.dp))
                                Text(tileLabel(id), modifier = Modifier.weight(1f))
                                IconButton({ if (i > 0) list.add(i - 1, list.removeAt(i)) }, enabled = i > 0) {
                                    Icon(FluentIcons.ChevronUp, S(R.string.up))
                                }
                                IconButton({ if (i < list.lastIndex) list.add(i + 1, list.removeAt(i)) }, enabled = i < list.lastIndex) {
                                    Icon(FluentIcons.ChevronDown, S(R.string.down))
                                }
                            }
                            if (hasArt) {
                                Row(Modifier.padding(start = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(art[id] == true, { checked ->
                                        art[id] = checked
                                        // 列だけをオンにしても、アイコンのチェックは変えない(アイコンを消したままジャケットだけ出せる)
                                        list[i] = id to (checked || icon[id] == true)
                                    })
                                    Text(S(R.string.home_show_artwork_row), style = FluentTheme.typography.body2)
                                }
                            } else {
                                Text(
                                    S(R.string.home_no_artwork), Modifier.padding(start = 48.dp),
                                    style = FluentTheme.typography.caption2, color = FluentTheme.colors.foreground2,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton({
                // 書き出し: カテゴリーの並びと表示(アイコンか列のどちらかが出ていれば表示オン)、列(最近追加・最近再生は -strip:、ほかは art:)、
                // アイコンを消すカテゴリー(列だけ出すもの)は noicon:。最近追加・最近再生で「アイコンだけ消して列を出す」ときも noicon: を使う
                val shown = list.map { (id, _) -> id to (icon[id] == true || art[id] == true) }
                val tokens = ART_IDS.joinToString("") { id ->
                    artToken(id, art[id] == true) + (if (icon[id] != true && art[id] == true) ",noicon:$id" else "")
                }
                vm.set(Keys.libTiles, encodeTiles(shown) + tokens)
                onDismiss()
            }) { Text(S(R.string.save)) }
        },
        dismissButton = {
            TextButton({ vm.set(Keys.libTiles, ""); onDismiss() }) { Text(S(R.string.reset_2)) }
            TextButton(onDismiss) { Text(S(R.string.cancel)) }
        },
    )
}

// ---------------- カテゴリー ----------------

@Composable
private fun CategoryPage(vm: MainViewModel, s: AppSettings, id: String) {
    when (id) {
        "albums" -> AlbumCollectionPage(vm, s, tileLabel(id), vm.albums, sortable = true, key = "albums")
        "recent" -> {
            val ymdFmt = remember { java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale.getDefault()) }
            AlbumCollectionPage(
                vm, s, tileLabel(id), remember(vm.albums) { vm.albums.sortedByDescending { it.added } }, sortable = false, key = "recent",
                subOf = { a -> ymdFmt.format(java.util.Date(a.added)) },
            )
        }
        "hires" -> AlbumCollectionPage(vm, s, tileLabel(id), vm.albums, sortable = true, key = "hires", initialQuality = 0)
        "artists" -> ArtistsPage(vm)
        "songs" -> SongsPage(vm)
        "favorites" -> FavoritesPage(vm)
        "check" -> SoundCheckPage(vm)
        "playlists" -> PlaylistsPage(vm)
        "history" -> HistoryPage(vm)
        "top" -> TopPage(vm)
        "genres" -> GenresPage(vm)
        "years" -> YearsPage(vm)
        "network" -> NetworkPage(vm, s)
        // フォルダ: 見せ方の設定(今までの・エクスプローラー)
        else -> if (s.folderView == 1) FileExplorerPage(vm, "") else FoldersPage(vm)
    }
}

/**
 * アルバムの一覧(グリッド / リスト)。並べ替えと、音質での絞り込みができる。
 * initialQuality: 最初に選んでおく音質(-1 = すべて、0 = ハイレゾ、1 = CD音質、2 = 圧縮音源)
 */
@Composable
private fun AlbumCollectionPage(
    vm: MainViewModel,
    s: AppSettings,
    title: String,
    albums: List<LibAlbum>,
    sortable: Boolean,
    key: String,
    subtitle: String? = null,
    initialQuality: Int = -1,
    subOf: ((LibAlbum) -> String)? = null,
    /** 一覧のいちばん上に出すもの(ライブラリのトップの棚) */
    header: (@Composable () -> Unit)? = null,
) {
    // 並べ替えと逆の順(選んでいる並べ替えのチップをもう一度押すと切り替わる。発売年は設定の古い順・新しい順を使う)。
    // 一覧ごとに覚えておき、アプリを開き直しても同じ並びにする
    val (sort, rev) = remember(s.listSorts, key) { com.uyatame.ucrt.library.ListSorts.get(s.listSorts, key) }
    // (押したときの最新の設定から作る。画面に出ている値から作ると、続けて押したときに 1 回分が消えることがある)
    val tapSort: (Int) -> Unit = { i -> vm.set(Keys.listSorts, com.uyatame.ucrt.library.ListSorts.tap(vm.settings.value.listSorts, key, i)) }
    var qf by rememberSaveable(key) { mutableIntStateOf(initialQuality) }
    // 音質の区分の中の細かい分類(ハイレゾなら "DSD256"・"96kHz/24bit"、圧縮音源なら "AAC" など。空 = すべて)
    var qd by rememberSaveable(key) { mutableStateOf("") }
    val listView = s.libraryList
    val inClass = remember(albums, qf) { if (qf < 0) albums else albums.filter { Quality.classOf(it).ordinal == qf } }
    val details = remember(inClass, qf) {
        if (qf < 0) emptyList() else {
            val counts = inClass.groupingBy { Quality.detail(it) }.eachCount()
            val order = inClass.groupBy { Quality.detail(it) }.mapValues { (_, l) -> l.minOf { Quality.detailOrder(it) } }
            counts.keys.sortedWith(
                if (qf == QualityClass.HiRes.ordinal) compareBy({ order[it] }, { it })
                else compareBy({ -counts.getValue(it) }, { it }),
            ).map { it to counts.getValue(it) }
        }
    }
    val yearAsc = s.albumYearAsc
    val shown = remember(inClass, sort, qd, sortable, yearAsc, rev) {
        val f = if (qd.isEmpty()) inClass else inClass.filter { Quality.detail(it) == qd }
        if (!sortable) f else {
            // 小文字にした鍵はアルバムごとに 1 度だけ作る(比べるたびに作ると、大きなライブラリで重い)
            val sorted = when (sort) {
                1 -> f.map { it to it.title.lowercase() }.sortedBy { it.second }.map { it.first }
                2 -> f.sortedByDescending { it.added }
                3 -> f.sortedWith(com.uyatame.ucrt.library.albumYearOrder(yearAsc).thenBy { it.artist.lowercase() })
                else -> f.map { Triple(it, it.artist.lowercase(), it.title.lowercase()) }
                    .sortedWith(compareBy({ it.second }, { it.third })).map { it.first }
            }
            if (rev && sort != 3) sorted.asReversed() else sorted
        }
    }
    // 今見えている並び(ソート・音質の絞り込みのあと)。アルバムを開く・再生するとき、最後まで再生したら
    // 次のアルバムへ、この並びで進む。並びが変わったときだけ作り直す
    val order = remember(shown, key) { MainViewModel.AlbumOrder(key, shown.map { it.key }) }
    // 日付の書式は 1 つを使い回す(アルバムごとに作ると、大きなライブラリでは重い)
    val ymFmt = remember { java.text.SimpleDateFormat("yyyy/MM", java.util.Locale.getDefault()) }
    val labelOf: (LibAlbum) -> String = { a ->
        if (!sortable) initialOf(a.title) else when (sort) {
            1 -> initialOf(a.title)
            2 -> ymFmt.format(java.util.Date(a.added))
            3 -> a.year.ifEmpty { "?" }
            else -> initialOf(a.artist)
        }
    }
    // 高速スクロール用(先頭の操作欄 = 0 番を含む)
    val labels = remember(shown, sort) { listOf(shown.firstOrNull()?.let(labelOf).orEmpty()) + shown.map(labelOf) }
    val controls: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            if (sortable) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(S(R.string.artist), S(R.string.album), S(R.string.date_added)).forEachIndexed { i, l ->
                        SortChip(sort == i, rev, l) { tapSort(i) }
                    }
                    // 発売年: もう一度押すと、古い順・新しい順を切り替える
                    FilterChip(
                        sort == 3,
                        { if (sort == 3) vm.set(Keys.albumYearAsc, !yearAsc) else tapSort(3) },
                        label = { Text(S(R.string.year) + " " + if (yearAsc) S(R.string.year_old_first) else S(R.string.year_new_first)) },
                    )
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(qf < 0, { qf = -1; qd = "" }, label = { Text(S(R.string.all)) })
                QualityClass.entries.forEach { q ->
                    FilterChip(qf == q.ordinal, { qf = q.ordinal; qd = "" }, label = { Text(Quality.label(q)) })
                }
            }
            // 区分を選んでいるときは、その中をさらに絞り込める(種類が 2 つ以上あるときだけ)
            if (details.size > 1) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(qd.isEmpty(), { qd = "" }, label = { Text(S(R.string.all)) })
                    details.forEach { (d, n) ->
                        FilterChip(qd == d, { qd = if (qd == d) "" else d }, label = { Text("$d ($n)") })
                    }
                }
            }
            // 年・フォルダのページは、最後まで再生したら次の年・フォルダへ進めるように、どのリストかを覚えておく
            val src = when {
                key.startsWith("year:") -> MainViewModel.PlaySource(MainViewModel.PlaySource.YEAR, key.removePrefix("year:"))
                key.startsWith("folder:") -> MainViewModel.PlaySource(MainViewModel.PlaySource.FOLDER, key.removePrefix("folder:"))
                else -> null
            }
            PlayShuffleButtons(
                onPlay = { vm.playTracks(shown.flatMap { it.tracks }, 0, source = src) },
                onShuffle = { vm.playTracks(shown.flatMap { it.tracks }, 0, shuffle = true, source = src) },
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
    GlassTopFrame({
        Column {
            PageTop(vm, title, subtitle ?: S(R.string.albums_3, shown.size)) {
                IconButton({ vm.set(Keys.libraryList, !listView) }) {
                    Icon(if (listView) AppIcons.Grid else AppIcons.ListView, if (listView) S(R.string.grid_view) else S(R.string.list_view))
                }
            }
        }
    }) {
        if (shown.isEmpty() && qf < 0) {
            EmptyArea {
                EmptyState(AppIcons.Album, S(R.string.no_albums), "")
            }
            return@GlassTopFrame
        }
        Box(Modifier.fillMaxSize()) {
            if (listView) {
                val st = rememberLazyListState()
                ResetScrollOn(Triple(sort, rev, yearAsc)) { st.scrollToItem(0) }
                LazyColumn(
                    state = st,
                    contentPadding = PaddingValues(start = 12.dp, end = 24.dp, top = topInset(), bottom = 24.dp + barInset()),
                ) {
                    if (header != null) item(key = "\u0000header") { header() }
                    item(key = "\u0000controls") { controls() }
                    items(shown, key = { it.key }) { a -> AlbumListRow(vm, a, subOf?.invoke(a), order) }
                }
                FastScroller(st) { labels.getOrElse(it) { "" } }
            } else {
                val st = rememberLazyGridState()
                ResetScrollOn(Triple(sort, rev, yearAsc)) { st.scrollToItem(0) }
                // 縦の電話は設定の列数(2 か 3)、横向き・タブレットは幅で決める(ジャケットは最小 134)
                val wide = isLandscape() || LocalTablet.current
                LazyVerticalGrid(
                    state = st,
                    columns = if (wide) GridCells.Adaptive(134.dp) else GridCells.Fixed(s.albumCols),
                    contentPadding = PaddingValues(start = 20.dp, end = 24.dp, top = topInset(), bottom = 24.dp + barInset()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    if (header != null) item(key = "\u0000header", span = { GridItemSpan(maxLineSpan) }) { header() }
                    item(key = "\u0000controls", span = { GridItemSpan(maxLineSpan) }) { controls() }
                    items(shown, key = { it.key }) { a -> AlbumTile(vm, a, sub = subOf?.invoke(a), order = order) }
                }
                FastScroller(st) { labels.getOrElse(it) { "" } }
            }
        }
    }
}

/**
 * key が変わったら(並べ替え・向きを変えたら)、scroll で一覧の先頭へ戻す。
 * 画面を開いたとき(戻ってきたときも)は動かさない(見ていた位置のまま)
 */
@Composable
private fun ResetScrollOn(key: Any, scroll: suspend () -> Unit) {
    var last by remember { mutableStateOf(key) }
    val head = com.uyatame.ucrt.glass.LocalHeaderScroll.current
    LaunchedEffect(key) { if (key != last) { last = key; scroll(); head?.reset() } }
}

/** 並べ替えのチップ。選んでいるときは向きの矢印を出し、もう一度押すと逆の順にする */
@Composable
private fun SortChip(selected: Boolean, rev: Boolean, label: String, onClick: () -> Unit) {
    FilterChip(
        selected, onClick, label = { Text(label) },
        trailingIcon = if (!selected) null else {
            {
                Icon(
                    if (rev) FluentIcons.ChevronUp else FluentIcons.ChevronDown,
                    S(if (rev) R.string.sort_reversed else R.string.sort_normal), Modifier.size(16.dp),
                )
            }
        },
    )
}

private class ArtistEntry(val name: String, val albums: List<LibAlbum>, val tracks: Int)

@Composable
private fun ArtistsPage(vm: MainViewModel) {
    // お気に入りのアーティストだけを出す
    var favOnly by rememberSaveable { mutableStateOf(false) }
    // 0 = 名前、1 = アルバムの数(多い順)。選んでいるチップをもう一度押すと逆の順
    val ss by vm.settings.collectAsState()
    val (sort, rev) = remember(ss.listSorts) { com.uyatame.ucrt.library.ListSorts.get(ss.listSorts, "artists") }
    val byName = remember(vm.albums) {
        vm.albums.groupBy { it.artist }.map { (n, l) -> ArtistEntry(n, l, l.sumOf { it.tracks.size }) }
            .map { it to it.name.lowercase() }.sortedBy { it.second }.map { it.first }
    }
    val all = remember(byName, sort, rev) {
        val l = if (sort == 1) byName.sortedByDescending { it.albums.size } else byName
        if (rev) l.asReversed() else l
    }
    val artists = remember(all, favOnly, vm.store.favArtistSet) { if (favOnly) all.filter { vm.store.isFavArtist(it.name) } else all }
    // 高速スクロール用(先頭の並べ替えの欄 = 0 番を含む)
    val labels = remember(artists, sort) {
        val l = artists.map { if (sort == 1) it.albums.size.toString() else initialOf(it.name) }
        listOf(l.firstOrNull().orEmpty()) + l
    }
    // 見えているアーティストの並び(お気に入りだけの絞り込み後)
    val artistOrder = remember(artists, favOnly) { MainViewModel.AlbumOrder(if (favOnly) "artists:fav" else "artists", artists.map { it.name }) }
    GlassTopFrame({
        Column {
            PageTop(vm, tileLabel("artists"), S(R.string.artists_2, artists.size)) {
                FilterChip(favOnly, { favOnly = !favOnly }, label = { Text(S(R.string.fav_artists_only)) }, modifier = Modifier.padding(end = 8.dp))
            }
        }
    }) {
        Box(Modifier.fillMaxSize()) {
            val st = rememberLazyListState()
            ResetScrollOn(sort to rev) { st.scrollToItem(0) }
            LazyColumn(state = st, contentPadding = PaddingValues(start = 12.dp, end = 24.dp, top = topInset(), bottom = 24.dp + barInset())) {
                item(key = "\u0000controls") {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(start = 8.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(S(R.string.name), S(R.string.artist_sort_albums)).forEachIndexed { i, l ->
                            SortChip(sort == i, rev, l) { vm.set(Keys.listSorts, com.uyatame.ucrt.library.ListSorts.tap(vm.settings.value.listSorts, "artists", i)) }
                        }
                    }
                }
                if (artists.isEmpty() && favOnly) {
                    item(key = "\u0000none") {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                S(R.string.no_favorite_artists_yet),
                                style = FluentTheme.typography.body2, color = FluentTheme.colors.foreground2,
                            )
                            // その場で絞り込みを外せるように
                            TextButton({ favOnly = false }) { Text(S(R.string.clear_filter)) }
                        }
                    }
                }
                items(artists, key = { it.name }) { e ->
                    val a = e.albums.first()
                    GroupRow(
                        e.name, S(R.string.albums_songs, e.albums.size, e.tracks),
                        { vm.openArtist(e.name, artistOrder) },
                    ) { ArtImage(a.key, a.first.uri, a.first.coverUri, Modifier.size(48.dp), 24.dp, 48.dp) }
                }
            }
            FastScroller(st) { labels.getOrElse(it) { "" } }
        }
    }
}

@Composable
private fun ArtistPage(vm: MainViewModel, name: String) {
    val yearAsc = vm.settings.collectAsState().value.albumYearAsc
    val main = remember(vm.albums, name, yearAsc) {
        vm.albums.filter { it.artist == name }.sortedWith(com.uyatame.ucrt.library.albumYearOrder(yearAsc))
    }
    val guest = remember(vm.albums, name) {
        vm.albums.filter { a -> a.artist != name && a.tracks.any { it.artist == name } }
    }
    val tracks = remember(main, guest, name) { main.flatMap { it.tracks } + guest.flatMap { a -> a.tracks.filter { it.artist == name } } }
    // 見えている並び(そのアーティストのアルバムを新しい順に、そのあと参加したアルバム)
    val order = remember(main, guest, name) { MainViewModel.AlbumOrder("artist:$name", (main + guest).map { it.key }) }
    val full: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    GlassTopFrame({
        Column {
            PageTop(vm, name) {
                // アーティストをお気に入りに
                val fav = vm.store.isFavArtist(name)
                IconButton({ vm.store.toggleFavArtist(name) }) {
                    Icon(
                        if (fav) FluentIcons.Heart else FluentIcons.HeartOutline,
                        S(if (fav) R.string.remove_from_favorites else R.string.add_to_favorites),
                        tint = if (fav) FluentTheme.colors.brandForeground1 else LocalContentColor.current,
                    )
                }
            }
        }
    }) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = topInset(), bottom = 24.dp + barInset()),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "\u0000head", span = full) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    InitialAvatar(name, 64)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, style = FluentTheme.typography.title2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            S(R.string.albums_4, main.size + guest.size) + countText(tracks),
                            style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                        )
                        val src = MainViewModel.PlaySource(MainViewModel.PlaySource.ARTIST, name, vm.artistOrderFor(name)?.keys)
                        PlayShuffleButtons(
                            { vm.playTracks(tracks, 0, source = src) }, { vm.playTracks(tracks, 0, shuffle = true, source = src) },
                            Modifier.padding(top = 8.dp),
                        )
                        // アルバムの発売年の並び(押すと、古い順・新しい順を切り替える)
                        if (main.size > 1) {
                            FilterChip(
                                true, { vm.set(Keys.albumYearAsc, !yearAsc) },
                                label = { Text(S(R.string.year) + " " + if (yearAsc) S(R.string.year_old_first) else S(R.string.year_new_first)) },
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
            items(main, key = { it.key }) { a -> AlbumTile(vm, a, sub = a.year.ifEmpty { a.artist }, order = order) }
            if (guest.isNotEmpty()) {
                item(key = "guestHead", span = full) { ListHeading(S(R.string.appears_on)) }
                items(guest, key = { "g:" + it.key }) { a -> AlbumTile(vm, a, order = order) }
            }
        }
    }
}

/** 曲の並べ替えの鍵(小文字にした文字を 2 つまで) */
private class SortRow(val t: LibTrack, val a: String, val b: String)

@Composable
private fun SongsPage(vm: MainViewModel) {
    val ss by vm.settings.collectAsState()
    val (sort, rev) = remember(ss.listSorts) { com.uyatame.ucrt.library.ListSorts.get(ss.listSorts, "songs") }
    val all = remember(vm.albums, sort, rev) {
        val t = vm.albums.flatMap { it.tracks }
        // 小文字にした鍵は、曲ごとに 1 度だけ作る(比べるたびに lowercase を呼ぶと、曲の多いライブラリで何十万回にもなる)。
        // 同じ鍵の曲は元の順のまま(並べ替えは安定)
        when (sort) {
            1 -> t.map { SortRow(it, it.artist.lowercase(), it.album.lowercase()) }
                .sortedWith(compareBy<SortRow>({ it.a }, { it.b }, { it.t.disc }, { it.t.track })).map { it.t }
            2 -> t.map { SortRow(it, it.album.lowercase(), "") }
                .sortedWith(compareBy<SortRow>({ it.a }, { it.t.disc }, { it.t.track })).map { it.t }
            3 -> t.sortedByDescending { it.modified }
            else -> t.map { SortRow(it, it.title.lowercase(), "") }.sortedBy { it.a }.map { it.t }
        }.let { if (rev) it.asReversed() else it }
    }
    val labels = remember(all, sort) {
        // 日付の書式は 1 つを使い回す(曲ごとに作ると、曲の多いライブラリでは重い)
        val ymFmt = java.text.SimpleDateFormat("yyyy/MM", java.util.Locale.getDefault())
        val lab: (LibTrack) -> String = { t ->
            when (sort) {
                1 -> initialOf(t.artist)
                2 -> initialOf(t.album)
                3 -> ymFmt.format(java.util.Date(t.modified))
                else -> initialOf(t.title)
            }
        }
        listOf(all.firstOrNull()?.let(lab).orEmpty()) + all.map(lab)
    }
    SelectionPool(vm, all)
    GlassTopFrame({
        Column {
            PageTop(vm, tileLabel("songs"), remember(all) { countText(all) }) { SelectButton(vm) }
        }
    }) {
        Box(Modifier.fillMaxSize()) {
            val st = rememberLazyListState()
            ResetScrollOn(sort to rev) { st.scrollToItem(0) }
            LazyColumn(state = st, contentPadding = PaddingValues(start = 8.dp, end = 24.dp, top = topInset(), bottom = 24.dp + barInset())) {
                item(key = "\u0000controls") {
                    Column(Modifier.padding(start = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(S(R.string.title_2), S(R.string.artist), S(R.string.album_2), S(R.string.date_added))
                                .forEachIndexed { i, l -> SortChip(sort == i, rev, l) { vm.set(Keys.listSorts, com.uyatame.ucrt.library.ListSorts.tap(vm.settings.value.listSorts, "songs", i)) } }
                        }
                        PlayShuffleButtons({ vm.playTracks(all, 0) }, { vm.playTracks(all, 0, shuffle = true) })
                    }
                }
                itemsIndexed(all, key = { _, t -> t.uri }) { i, t ->
                    TrackRow(
                        vm, t, { vm.playTracks(all, i) },
                        sub = t.artist + S(R.string.separator) + t.album,
                    )
                }
            }
            FastScroller(st) { labels.getOrElse(it) { "" } }
        }
    }
}

/** 曲の一覧(アルバムごとに見出しを付ける)。ジャンルなどで使う */
@Composable
private fun GroupedTracks(vm: MainViewModel, title: String, tracks: List<LibTrack>, source: MainViewModel.PlaySource? = null) {
    val groups = remember(tracks) {
        tracks.groupBy { vm.albumKeyOf(it.uri) ?: it.album }.toList()
    }
    val flat = remember(groups) { groups.flatMap { it.second } }
    SelectionPool(vm, flat)
    GlassTopFrame({
        Column {
            PageTop(vm, title, countText(tracks)) { SelectButton(vm) }
        }
    }) {
        LazyColumn(contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = topInset(), bottom = 24.dp + barInset())) {
            item(key = "\u0000controls") {
                PlayShuffleButtons(
                    { vm.playTracks(flat, 0, source = source) }, { vm.playTracks(flat, 0, shuffle = true, source = source) },
                    Modifier.padding(start = 8.dp, bottom = 8.dp),
                )
            }
            groups.forEach { (k, list) ->
                val first = list.first()
                item(key = "h:$k") {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable { vm.albumKeyOf(first.uri)?.let { vm.libPush("album:$it") } }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ArtImage(vm.albumKeyOf(first.uri) ?: first.uri, first.uri, first.coverUri, Modifier.size(40.dp), 6.dp, 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(first.album, style = FluentTheme.typography.body2Strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                artistOf(first), style = FluentTheme.typography.caption1, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = FluentTheme.colors.foreground2,
                            )
                        }
                    }
                }
                items(list, key = { "t:" + it.uri }) { t ->
                    TrackRow(
                        vm, t, { vm.playTracks(flat, flat.indexOf(t), source = source) },
                        number = if (t.track > 0) "${t.track}" else "", showArt = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun GenresPage(vm: MainViewModel) {
    // (ジャンル, 曲の数, アルバムの数)。アルバムは名前ではなくアルバムごとに数える(同じ名前の別のアルバムを 1 つにしない)
    val byName = remember(vm.albums) { genreRows(vm.albums) }
    // 0 = 名前、1 = アルバムの数(多い順)。選んでいるチップをもう一度押すと逆の順。不明のジャンルはいつも最後
    val ss by vm.settings.collectAsState()
    val (sort, rev) = remember(ss.listSorts) { com.uyatame.ucrt.library.ListSorts.get(ss.listSorts, "genres") }
    val genres = remember(byName, sort, rev) { sortGenres(byName, sort, rev) }
    // ジャンルを選んでプレイリストを作る
    var makePl by remember { mutableStateOf(false) }
    if (makePl) GenrePlaylistDialog(vm, genres) { makePl = false }
    GlassTopFrame({
        Column {
            PageTop(vm, tileLabel("genres"), S(R.string.genres_2, genres.count { it.first.isNotEmpty() })) {
                IconButton({ makePl = true }, enabled = genres.isNotEmpty()) { Icon(AppIcons.PlaylistAdd, S(R.string.genre_playlist)) }
            }
        }
    }) {
        val listSt = rememberLazyListState()
        // 並べ替え・向きを変えたら、一覧の先頭へ戻す
        ResetScrollOn(sort to rev) { listSt.scrollToItem(0) }
        LazyColumn(state = listSt, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = topInset(), bottom = 24.dp + barInset())) {
            item(key = "\u0000controls") {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(start = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(S(R.string.name), S(R.string.artist_sort_albums)).forEachIndexed { i, l ->
                        SortChip(sort == i, rev, l) { vm.set(Keys.listSorts, com.uyatame.ucrt.library.ListSorts.tap(vm.settings.value.listSorts, "genres", i)) }
                    }
                }
            }
            items(genres, key = { it.first }) { (g, n, al) ->
                GroupRow(
                    g.ifEmpty { S(R.string.unknown_genre) }, S(R.string.albums_songs, al, n),
                    { vm.libPush("genre:$g") },
                ) { RoundIcon(AppIcons.Genre) }
            }
        }
    }
}

@Composable
private fun GenrePage(vm: MainViewModel, g: String) {
    val tracks = remember(vm.albums, g) {
        vm.albums.flatMap { a -> a.tracks.filter { it.genre == g } }
    }
    GroupedTracks(vm, g.ifEmpty { S(R.string.unknown_genre) }, tracks, MainViewModel.PlaySource(MainViewModel.PlaySource.GENRE, g))
}

@Composable
private fun YearsPage(vm: MainViewModel) {
    // 並びはアルバムの発売年の設定(古い順・新しい順)に合わせる。右上のチップで切り替え
    val yearAsc = vm.settings.collectAsState().value.albumYearAsc
    val years = remember(vm.albums, yearAsc) {
        vm.albums.groupBy { it.year }.map { (y, l) -> Triple(y, l.size, l.sumOf { it.tracks.size }) }
            .sortedWith(
                compareBy<Triple<String, Int, Int>> { it.first.isEmpty() }
                    .then(if (yearAsc) compareBy { it.first } else compareByDescending { it.first }),
            )
    }
    GlassTopFrame({
        Column {
            PageTop(vm, tileLabel("years")) {
                SortChip(true, yearAsc, if (yearAsc) S(R.string.year_old_first) else S(R.string.year_new_first)) {
                    vm.set(Keys.albumYearAsc, !yearAsc)
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }) {
        val listSt = rememberLazyListState()
        // 並べ替え・向きを変えたら、一覧の先頭へ戻す
        ResetScrollOn(yearAsc) { listSt.scrollToItem(0) }
        LazyColumn(state = listSt, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = topInset(), bottom = 24.dp + barInset())) {
            items(years, key = { it.first }) { (y, n, t) ->
                GroupRow(
                    y.ifEmpty { S(R.string.unknown_year) }, S(R.string.albums_songs, n, t),
                    { vm.libPush("year:$y") },
                ) { RoundIcon(FluentIcons.Calendar) }
            }
        }
    }
}

/** フォルダの木の 1 つ(path はルートからの道筋。例: "Music/Artist") */
private class FolderNode(val path: String, val name: String) {
    val children = java.util.TreeMap<String, FolderNode>(String.CASE_INSENSITIVE_ORDER)
    /** このフォルダにじかに入っているアルバム */
    val albums = ArrayList<LibAlbum>()
    /** この下(子フォルダも含む)のアルバム(数を数えるため)と曲の数 */
    val albumKeys = HashSet<String>()
    val albumCount: Int get() = albumKeys.size
    var trackCount = 0
}

/** 曲の入っているフォルダ(例: Music/Artist/Album/disc1) */
private fun trackFolder(t: LibTrack): String = Uri.decode(t.folderId).substringAfter(':', "")

/** フォルダ(子フォルダも含む)の曲を、フォルダ・ディスク・曲順に並べる(フォルダ単位の再生) */
private fun folderTracks(vm: MainViewModel, path: String): List<LibTrack> = vm.folderTracksOf(path)

/**
 * 曲の入っているフォルダから、実際のフォルダの階層どおりの木を作る。
 * 1 つのアルバムが disc1 / disc2 のように複数のフォルダに分かれていれば、それぞれのフォルダに出す
 */
private fun buildFolderTree(albums: List<LibAlbum>): FolderNode {
    val root = FolderNode("", "")
    for (a in albums) {
        for ((folder, tracks) in a.tracks.groupBy { trackFolder(it) }) {
            val parts = folder.split('/').filter { it.isNotEmpty() }
            var n = root
            n.albumKeys.add(a.key); n.trackCount += tracks.size
            for (p in parts) {
                n = n.children.getOrPut(p) { FolderNode(if (n.path.isEmpty()) p else n.path + "/" + p, p) }
                n.albumKeys.add(a.key); n.trackCount += tracks.size
            }
            if (n.albums.none { it.key == a.key }) n.albums.add(a)
        }
    }
    // 実際のフォルダの階層どおりに出す(まとめない)。アルバムはフォルダの名前の順
    fun sortAlbums(n: FolderNode) {
        n.albums.sortBy { folderName(it).lowercase() }
        n.children.values.forEach { sortAlbums(it) }
    }
    sortAlbums(root)
    return root
}

/** 作ったフォルダの木(同じライブラリなら使い回す。フォルダを 1 つ潜るたびに全曲から作り直さないように。画面の処理からだけ使う) */
private var folderTreeCache: Pair<List<LibAlbum>, FolderNode>? = null

private fun folderTreeOf(albums: List<LibAlbum>): FolderNode {
    folderTreeCache?.let { (a, t) -> if (a === albums) return t }
    return buildFolderTree(albums).also { folderTreeCache = albums to it }
}

/**
 * フォルダの中(エクスプローラーのように潜っていく)。上に今いる場所(タップでその階層へ)、
 * その下に中のフォルダとアルバムを並べる。フォルダをタップすると 1 つ下へ、戻るで 1 つ上へ
 */
@Composable
private fun FolderBrowsePage(vm: MainViewModel, path: String) {
    val node = remember(vm.albums, path) {
        var n: FolderNode? = folderTreeOf(vm.albums)
        for (p in path.split('/').filter { it.isNotEmpty() }) n = n?.children?.get(p)
        n
    }
    val parts = path.split('/').filter { it.isNotEmpty() }
    GlassTopFrame({
        Column {
            PageTop(vm, parts.lastOrNull() ?: "/", node?.let { S(R.string.albums_songs, it.albumCount, it.trackCount) }) {
                // このフォルダの曲をまとめて再生する(子フォルダも含む)
                val src = MainViewModel.PlaySource(MainViewModel.PlaySource.FOLDER, path)
                IconButton({ folderTracks(vm, path).takeIf { it.isNotEmpty() }?.let { vm.playTracks(it, 0, source = src) } }) {
                    Icon(FluentIcons.Play, S(R.string.play_folder))
                }
                IconButton({ folderTracks(vm, path).takeIf { it.isNotEmpty() }?.let { vm.playTracks(it, 0, shuffle = true, source = src) } }) {
                    Icon(AppIcons.Shuffle, S(R.string.shuffle_folder))
                }
                // この下のアルバムをまとめて一覧にする
                IconButton({ vm.libPush("folder:$path") }) { Icon(AppIcons.ListView, S(R.string.show_all_albums_in_this)) }
            }
            // 今いる場所(パンくず)。タップでその階層へ移る
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                parts.forEachIndexed { i, p ->
                    if (i > 0) Icon(FluentIcons.ChevronRight, null, Modifier.size(16.dp), tint = onGlassSub(FluentTheme.colors.foreground2))
                    val target = parts.take(i + 1).joinToString("/")
                    Text(
                        p, style = FluentTheme.typography.body2Strong,
                        color = if (i == parts.lastIndex) onGlassText(FluentTheme.colors.foreground1) else onGlassSub(FluentTheme.colors.brandForeground1),
                        modifier = Modifier.clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = i < parts.lastIndex) { vm.libReplaceTop("dir:$target") }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }) {
        if (node == null) {
            EmptyArea {
                EmptyState(AppIcons.Folder, S(R.string.folder_not_found), "")
            }
            return@GlassTopFrame
        }
        val children = remember(node) { node.children.values.toList() }
        // 見えているアルバムの並び(そのフォルダの直下のアルバム)
        val dirOrder = remember(node, path) { MainViewModel.AlbumOrder("dir:$path", node.albums.map { it.key }) }
        Box(Modifier.fillMaxSize()) {
            val st = rememberLazyListState()
            LazyColumn(state = st, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = topInset(), bottom = 24.dp + barInset())) {
                items(children, key = { "f:" + it.path }) { c ->
                    GroupRow(
                        c.name, S(R.string.albums_songs, c.albumCount, c.trackCount),
                        { vm.libPush("dir:" + c.path) },
                    ) { RoundIcon(AppIcons.Folder) }
                }
                items(node.albums, key = { "a:" + it.key }) { a -> AlbumListRow(vm, a, order = dirOrder) }
            }
            ScrollTopButton(remember(st) { derivedStateOf { st.firstVisibleItemIndex > 8 } }.value) { st.scrollToItem(0) }
        }
    }
}

/** 表示する 1 行(フォルダかアルバム)。parent はその行が入っているフォルダ(同じアルバムが複数のフォルダに出るので、キーに使う) */
private class FolderRow(val depth: Int, val folder: FolderNode?, val album: LibAlbum?, val parent: String = "")

/**
 * フォルダ別: フォルダの階層をたどって開いていく。行をタップすると中のフォルダとアルバムを開き、もう一度タップで閉じる。
 * 右のボタンで、そのフォルダの下のアルバムをまとめて一覧にする
 */
@Composable
private fun FoldersPage(vm: MainViewModel) {
    val tree = remember(vm.albums) { folderTreeOf(vm.albums) }
    // 開いているフォルダ(戻ってきたときも同じように開いておく)
    val open = rememberSaveable(saver = androidx.compose.runtime.saveable.listSaver<androidx.compose.runtime.snapshots.SnapshotStateList<String>, String>(
        save = { it.toList() }, restore = { mutableStateListOf<String>().apply { addAll(it) } },
    )) {
        // 一番上のフォルダが 1 つだけなら、最初から開いておく
        mutableStateListOf<String>().apply { if (tree.children.size == 1) add(tree.children.values.first().path) }
    }
    val rows = remember(tree, open.toList()) {
        val out = ArrayList<FolderRow>()
        fun walk(n: FolderNode, depth: Int) {
            for (c in n.children.values) {
                out.add(FolderRow(depth, c, null))
                if (c.path in open) walk(c, depth + 1)
            }
            for (a in n.albums) out.add(FolderRow(depth, null, a, n.path))
        }
        walk(tree, 0)
        out
    }
    // 見えているアルバムの並び(開いているフォルダの中を、上から順に)
    val folderOrder = remember(rows) { MainViewModel.AlbumOrder("folders", rows.mapNotNull { it.album?.key }.distinct()) }
    GlassTopFrame({
        Column {
            PageTop(vm, tileLabel("folders")) {
                // 見せ方の切り替え(エクスプローラーのように、フォルダとファイルを並べる)
                IconButton({ vm.set(Keys.folderView, 1) }) { Icon(AppIcons.Folder, S(R.string.folder_view_files)) }
            }
        }
    }) {
        Box(Modifier.fillMaxSize()) {
            val st = rememberLazyListState()
            LazyColumn(state = st, contentPadding = PaddingValues(start = 8.dp, end = 12.dp, top = topInset(), bottom = 24.dp + barInset())) {
                // disc1 / disc2 のように分かれたアルバムは複数のフォルダに出るので、入っているフォルダもキーに含める
                items(rows, key = { r -> r.folder?.let { "f:" + it.path } ?: ("a:" + r.parent + "\u0000" + r.album!!.key) }) { r ->
                    val f = r.folder
                    if (f != null) {
                        val isOpen = f.path in open
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .clickable { if (isOpen) open.remove(f.path) else open.add(f.path) }
                                .padding(start = folderIndent(r.depth), top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (isOpen) FluentIcons.ChevronDown else FluentIcons.ChevronRight,
                                if (isOpen) S(R.string.collapse) else S(R.string.expand),
                                Modifier.size(24.dp), tint = FluentTheme.colors.foreground2,
                            )
                            Spacer(Modifier.width(4.dp))
                            RoundIcon(AppIcons.Folder, 40)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(f.name, style = FluentTheme.typography.body1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    S(R.string.albums_songs, f.albumCount, f.trackCount),
                                    style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            // このフォルダの曲を再生する(子フォルダも含む)
                            IconButton({ folderTracks(vm, f.path).takeIf { it.isNotEmpty() }?.let { vm.playTracks(it, 0, source = MainViewModel.PlaySource(MainViewModel.PlaySource.FOLDER, f.path)) } }) {
                                Icon(FluentIcons.Play, S(R.string.play_folder))
                            }
                            // このフォルダの中へ入る(エクスプローラーのように、階層を潜っていく)
                            IconButton({ vm.libPush("dir:" + f.path) }) {
                                Icon(AppIcons.Grid, S(R.string.open_folder))
                            }
                        }
                    } else {
                        Box(Modifier.padding(start = folderIndent(r.depth + 1))) { AlbumListRow(vm, r.album!!, order = folderOrder) }
                    }
                }
            }
            ScrollTopButton(remember(st) { derivedStateOf { st.firstVisibleItemIndex > 8 } }.value) { st.scrollToItem(0) }
        }
    }
}

/** 階層の字下げ。深くなるほど 1 段を小さくして、名前の幅が無くならないようにする */
private fun folderIndent(depth: Int): androidx.compose.ui.unit.Dp = (minOf(depth, 4) * 20 + minOf((depth - 4).coerceAtLeast(0) * 6, 48)).dp

@Composable
private fun FavoritesPage(vm: MainViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val map = vm.trackMap
    val favSettings by vm.settings.collectAsState()
    val sort = favSettings.favSort
    // 逆の順(並べ替えの横の矢印で切り替える。アプリを開き直しても覚えておく)
    val rev = remember(favSettings.listSorts) { com.uyatame.ucrt.library.ListSorts.get(favSettings.listSorts, "fav").second }
    // 並べ替え(追加した順・曲名・アーティスト・アルバム)。大文字・小文字は区別しない
    val songs = remember(vm.store.favTracks, map, sort, rev) {
        val l = vm.store.favTracks.mapNotNull { map[it] }
        when (sort) {
            1 -> l.sortedBy { it.title.lowercase() }
            2 -> l.sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.disc }, { it.track }))
            3 -> l.sortedWith(compareBy({ it.album.lowercase() }, { it.disc }, { it.track }))
            else -> l
        }.let { if (rev) it.asReversed() else it }
    }
    val favYearAsc = vm.settings.collectAsState().value.albumYearAsc
    val albums = remember(vm.store.favAlbums, vm.albums, sort, favYearAsc, rev) {
        val l = vm.store.favAlbums.mapNotNull { k -> vm.albumByKey(k) }
        when (sort) {
            1 -> l.sortedBy { it.title.lowercase() }
            2 -> l.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
            3 -> l.sortedWith(com.uyatame.ucrt.library.albumYearOrder(favYearAsc).thenBy { it.title.lowercase() })
            else -> l
        }.let { if (rev) it.asReversed() else it }
    }
    // 見えているアルバムの並び(お気に入りのアルバムを、選んだ並べ替えの順に)
    val favOrder = remember(albums) { MainViewModel.AlbumOrder("favorites", albums.map { it.key }) }
    // お気に入りのアーティスト(ライブラリにいるアーティストだけ。追加した順)
    val favArtists = remember(vm.store.favArtists, vm.albums) {
        val by = vm.albums.groupBy { it.artist }
        vm.store.favArtists.mapNotNull { n -> by[n]?.let { l -> ArtistEntry(n, l, l.sumOf { it.tracks.size }) } }
    }
    // 見えているアーティストの並び(お気に入りに追加した順)
    val favArtistOrder = remember(favArtists) { MainViewModel.AlbumOrder("favorites", favArtists.map { it.name }) }
    var sortMenu by remember { mutableStateOf(false) }
    val sortNames = listOf(
        S(R.string.fav_sort_added), S(R.string.fav_sort_title), S(R.string.fav_sort_artist),
        if (tab == 0) S(R.string.fav_sort_album) else S(R.string.fav_sort_year),
    )
    GlassTopFrame({
        Column {
            PageTop(vm, tileLabel("favorites"))
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                // (狭い画面・大きい文字では、チップだけを横に流せるようにして、並べ替えのボタンが押し出されないようにする)
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(tab == 0, { tab = 0 }, label = { Text(S(R.string.songs_2, songs.size)) })
                    FilterChip(tab == 1, { tab = 1 }, label = { Text(S(R.string.albums_2, albums.size)) })
                    FilterChip(tab == 2, { tab = 2 }, label = { Text(S(R.string.fav_artists_chip, favArtists.size)) })
                }
                if (tab != 2) Box {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ sortMenu = true }) { Text(sortNames[sort.coerceIn(sortNames.indices)]) }
                        IconButton({ vm.set(Keys.listSorts, com.uyatame.ucrt.library.ListSorts.put(vm.settings.value.listSorts, "fav", 0, !rev)) }, Modifier.size(40.dp)) {
                            Icon(
                                if (rev) FluentIcons.ChevronUp else FluentIcons.ChevronDown,
                                S(if (rev) R.string.sort_reversed else R.string.sort_normal), Modifier.size(18.dp),
                            )
                        }
                    }
                    DropdownMenu(sortMenu, { sortMenu = false }) {
                        sortNames.forEachIndexed { i, n ->
                            DropdownMenuItem(text = { Text(n) }, onClick = { sortMenu = false; vm.set(com.uyatame.ucrt.data.Keys.favSort, i) })
                        }
                    }
                }
            }
        }
    }) {
        if (tab == 0) {
            if (songs.isEmpty()) {
                EmptyArea {
                    EmptyState(
                        FluentIcons.HeartOutline, S(R.string.no_favorite_songs_yet),
                        S(R.string.add_songs_with_heart_button),
                    )
                }
                return@GlassTopFrame
            }
            val favSt = rememberLazyListState()
            // 並べ替え・向きを変えたら、一覧の先頭へ戻す
            ResetScrollOn(sort to rev) { favSt.scrollToItem(0) }
            LazyColumn(state = favSt, contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = topInset(), bottom = 24.dp + barInset())) {
                item(key = "\u0000controls") {
                    PlayShuffleButtons(
                        { vm.playTracks(songs, 0) }, { vm.playTracks(songs, 0, shuffle = true) },
                        Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
                    )
                }
                itemsIndexed(songs, key = { _, t -> t.uri }) { i, t -> TrackRow(vm, t, { vm.playTracks(songs, i) }) }
            }
        } else if (tab == 1) {
            if (albums.isEmpty()) {
                EmptyArea {
                    EmptyState(
                        FluentIcons.HeartOutline, S(R.string.no_favorite_albums_yet),
                        S(R.string.add_albums_with_heart_button),
                    )
                }
                return@GlassTopFrame
            }
            val favGridSt = rememberLazyGridState()
            ResetScrollOn(Triple(sort, rev, favYearAsc)) { favGridSt.scrollToItem(0) }
            LazyVerticalGrid(
                state = favGridSt,
                columns = GridCells.Adaptive(150.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp + topInset(), bottom = 16.dp + barInset()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // お気に入りのアルバムの曲を、まとめて再生・シャッフル再生する
                item(key = "\u0000controls", span = { GridItemSpan(maxLineSpan) }) {
                    val all = albums.flatMap { it.tracks }
                    PlayShuffleButtons({ vm.playTracks(all, 0) }, { vm.playTracks(all, 0, shuffle = true) })
                }
                items(albums, key = { it.key }) { a -> AlbumTile(vm, a, order = favOrder) }
            }
        } else {
            if (favArtists.isEmpty()) {
                EmptyArea {
                    EmptyState(FluentIcons.HeartOutline, S(R.string.no_favorite_artists_yet), S(R.string.add_artists_with_heart_button))
                }
                return@GlassTopFrame
            }
            LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp + topInset(), bottom = 24.dp + barInset())) {
                // お気に入りのアーティストの曲を、まとめて再生・シャッフル再生する
                item(key = "\u0000controls") {
                    val all = favArtists.flatMap { vm.artistTracks(it.name) }
                    PlayShuffleButtons({ vm.playTracks(all, 0) }, { vm.playTracks(all, 0, shuffle = true) }, Modifier.padding(bottom = 8.dp))
                }
                items(favArtists, key = { it.name }) { e ->
                    val a = e.albums.first()
                    GroupRow(
                        e.name, S(R.string.albums_songs, e.albums.size, e.tracks),
                        { vm.openArtist(e.name, favArtistOrder) },
                    ) { ArtImage(a.key, a.first.uri, a.first.coverUri, Modifier.size(48.dp), 24.dp, 48.dp) }
                }
            }
        }
    }
}

/**
 * 音質チェック用の曲。イヤホン・DAC・設定を変えたときに聴き比べる決まった曲を、お気に入りと同じ手軽さで集めておく
 */
@Composable
private fun SoundCheckPage(vm: MainViewModel) {
    val map = vm.trackMap
    val songs = remember(vm.store.checkTracks, map) { vm.store.checkTracks.mapNotNull { map[it] } }
    var confirm by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val st = rememberLazyListState()
    // 掴んで並べ替える(ライブラリに無い曲は飛ばして、今の中身から位置を求め直す)
    val reorder = rememberReorder(st, 1) { from, to ->
        val now = vm.store.checkTracks
        val pos = now.indices.filter { vm.trackMap[now[it]] != null }
        val a = pos.getOrNull(from)
        val b = pos.getOrNull(to)
        if (a != null && b != null) vm.store.moveCheck(a, b)
    }
    if (confirm) {
        AlertDialog(
            scroll = true,
            onDismissRequest = { confirm = false },
            title = { Text(S(R.string.clear_sound_check_title)) },
            text = { Text(S(R.string.clear_sound_check_body)) },
            confirmButton = { TextButton({ vm.setCheck(songs, false); confirm = false }) { Text(S(R.string.clear)) } },
            dismissButton = { TextButton({ confirm = false }) { Text(S(R.string.cancel)) } },
        )
    }
    GlassTopFrame({
        Column {
            PageTop(vm, tileLabel("check"), S(R.string.sound_check_desc)) {
                if (songs.isNotEmpty()) {
                    // 並べ替え(名前順・アーティスト順。並びは保存され、そのあと掴んで自由に動かせる)
                    Box {
                        TextButton({ menu = true }) { Text(S(R.string.check_sort)) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text(S(R.string.fav_sort_title)) }, onClick = {
                                menu = false
                                vm.store.sortCheck { u -> map[u]?.title?.lowercase() ?: "" }
                            })
                            DropdownMenuItem(text = { Text(S(R.string.fav_sort_artist)) }, onClick = {
                                menu = false
                                vm.store.sortCheck { u -> map[u]?.let { (it.artist + "\u0000" + it.title).lowercase() } ?: "" }
                            })
                        }
                    }
                    IconButton({ confirm = true }) { Icon(FluentIcons.Delete, S(R.string.clear_sound_check_title)) }
                }
            }
        }
    }) {
        if (songs.isEmpty()) {
            EmptyArea {
                EmptyState(AppIcons.Headphones, S(R.string.no_sound_check_songs_yet), S(R.string.add_sound_check_hint))
            }
            return@GlassTopFrame
        }
        LazyColumn(state = st, contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = topInset(), bottom = 24.dp + barInset())) {
            item(key = "\u0000controls") {
                PlayShuffleButtons(
                    { vm.playTracks(songs, 0) }, { vm.playTracks(songs, 0, shuffle = true) },
                    Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
                )
            }
            itemsIndexed(songs, key = { _, t -> t.uri }) { i, t ->
                TrackRow(vm, t, { vm.playTracks(songs, i) }, modifier = Modifier.reorderItem(reorder, i), handle = { DragHandle(reorder, i) })
            }
        }
    }
}

@Composable
private fun HistoryPage(vm: MainViewModel) {
    val map = vm.trackMap
    val list = remember(vm.store.history, map) { vm.store.history.mapNotNull { h -> map[h.uri]?.let { it to h.time } } }
    val tracks = remember(list) { list.map { it.first } }
    var confirm by remember { mutableStateOf(false) }
    if (confirm) {
        AlertDialog(
            scroll = true,
            onDismissRequest = { confirm = false },
            title = { Text(S(R.string.clear_play_history)) },
            text = { Text(S(R.string.this_resets_recently_played_and)) },
            confirmButton = { TextButton({ vm.store.clearHistory(); confirm = false }) { Text(S(R.string.clear)) } },
            dismissButton = { TextButton({ confirm = false }) { Text(S(R.string.cancel)) } },
        )
    }
    GlassTopFrame({
        Column {
            PageTop(vm, tileLabel("history"), S(R.string.songs_4, list.size)) {
                if (list.isNotEmpty()) IconButton({ confirm = true }) { Icon(FluentIcons.Delete, S(R.string.clear_history)) }
            }
        }
    }) {
        if (list.isEmpty()) {
            EmptyArea {
                EmptyState(AppIcons.History, S(R.string.nothing_played_yet), "")
            }
            return@GlassTopFrame
        }
        LazyColumn(contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = topInset(), bottom = 24.dp + barInset())) {
            itemsIndexed(list, key = { _, p -> p.first.uri }) { i, (t, time) ->
                TrackRow(
                    vm, t, { vm.playTracks(tracks, i) },
                    sub = t.artist,
                    trailingText = android.text.format.DateUtils.getRelativeTimeSpanString(
                        time, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS,
                        android.text.format.DateUtils.FORMAT_ABBREV_RELATIVE,
                    ).toString(),
                )
            }
        }
    }
}

@Composable
private fun TopPage(vm: MainViewModel) {
    val map = vm.trackMap
    val list = remember(vm.store.counts, map) {
        vm.store.counts.entries.filter { it.value > 0 }.sortedByDescending { it.value }
            .mapNotNull { e -> map[e.key]?.let { it to e.value } }.take(100)
    }
    val tracks = remember(list) { list.map { it.first } }
    GlassTopFrame({
        Column {
            PageTop(vm, tileLabel("top"))
        }
    }) {
        if (list.isEmpty()) {
            EmptyArea {
                EmptyState(AppIcons.Trending, S(R.string.nothing_played_yet), "")
            }
            return@GlassTopFrame
        }
        LazyColumn(contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = topInset(), bottom = 24.dp + barInset())) {
            item(key = "\u0000controls") {
                PlayShuffleButtons(
                    { vm.playTracks(tracks, 0) }, { vm.playTracks(tracks, 0, shuffle = true) },
                    Modifier.padding(start = 8.dp, bottom = 8.dp),
                )
            }
            itemsIndexed(list, key = { _, p -> p.first.uri }) { i, (t, n) ->
                TrackRow(vm, t, { vm.playTracks(tracks, i) }, number = "${i + 1}", showArt = true, trailingText = S(R.string.label, n))
            }
        }
    }
}

// ---------------- プレイリスト ----------------

@Composable
private fun PlaylistNameDialog(title: String, initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        scroll = true,
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(S(R.string.name)) }) },
        confirmButton = { TextButton({ onDone(name); onDismiss() }, enabled = name.isNotBlank()) { Text(S(R.string.ok)) } },
        dismissButton = { TextButton(onDismiss) { Text(S(R.string.cancel)) } },
    )
}

@Composable
private fun PlaylistsPage(vm: MainViewModel) {
    var creating by remember { mutableStateOf(false) }
    if (creating) PlaylistNameDialog(S(R.string.new_playlist), "", { creating = false }) { vm.createPlaylist(it, emptyList()) }
    var smart by remember { mutableStateOf(false) }
    if (smart) SmartPlaylistDialog(vm, null, null) { smart = false }
    var recommend by remember { mutableStateOf(false) }
    if (recommend) {
        // おすすめのプレイリスト(似た曲・ゆったり・アップテンポ・しばらく聞いていないお気に入り)を作る
        AlertDialog(
            scroll = true,
            onDismissRequest = { recommend = false },
            title = { Text(S(R.string.rec_make)) },
            text = { Text(S(R.string.rec_make_desc, com.uyatame.ucrt.library.FeatureStore.count)) },
            confirmButton = { TextButton({ recommend = false; vm.createRecommendedPlaylists() }) { Text(S(R.string.create)) } },
            dismissButton = {
                TextButton({ recommend = false; vm.analyzeReplayGain(false) }, enabled = !vm.rgAnalyzing) { Text(S(R.string.rec_analyze)) }
                TextButton({ recommend = false }) { Text(S(R.string.cancel)) }
            },
        )
    }
    val map = vm.trackMap
    // ほかのアプリのプレイリスト(M3U など)を読み込む
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) vm.importPlaylists(it) }
    GlassTopFrame({
        Column {
            PageTop(vm, tileLabel("playlists")) {
                IconButton({ importer.launch(arrayOf("audio/x-mpegurl", "audio/mpegurl", "application/vnd.apple.mpegurl", "audio/x-scpls", "application/xspf+xml", "application/vnd.ms-wpl", "text/*", "application/octet-stream")) }) {
                    Icon(AppIcons.Download, S(R.string.playlist_import))
                }
                IconButton({ recommend = true }, enabled = vm.albums.isNotEmpty()) { Icon(FluentIcons.Star, S(R.string.rec_make)) }
                IconButton({ smart = true }, enabled = vm.albums.isNotEmpty()) { Icon(FluentIcons.Tune, S(R.string.smart_playlist)) }
                IconButton({ creating = true }) { Icon(FluentIcons.Add, S(R.string.new_playlist)) }
            }
        }
    }) {
        if (vm.store.playlists.isEmpty()) {
            EmptyArea {
                EmptyState(
                    AppIcons.Queue, S(R.string.no_playlists_yet),
                    S(R.string.create_one_from_song_or),
                    S(R.string.new_playlist),
                ) { creating = true }
            }
            return@GlassTopFrame
        }
        // 並べ替え(0 = 追加した順、1 = 名前)。選んでいるチップをもう一度押すと逆の順
        val ss by vm.settings.collectAsState()
        val (sort, rev) = remember(ss.listSorts) { com.uyatame.ucrt.library.ListSorts.get(ss.listSorts, "playlists") }
        val shown = remember(vm.store.playlists, sort, rev) {
            val l = if (sort == 1) vm.store.playlists.map { it to it.name.lowercase() }.sortedBy { it.second }.map { it.first } else vm.store.playlists
            if (rev) l.asReversed() else l
        }
        val listSt = rememberLazyListState()
        // 並べ替え・向きを変えたら、一覧の先頭へ戻す
        ResetScrollOn(sort to rev) { listSt.scrollToItem(0) }
        LazyColumn(state = listSt, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = topInset(), bottom = 24.dp + barInset())) {
            item(key = "\u0000controls") {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(start = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(S(R.string.fav_sort_added), S(R.string.name)).forEachIndexed { i, l ->
                        SortChip(sort == i, rev, l) { vm.set(Keys.listSorts, com.uyatame.ucrt.library.ListSorts.tap(vm.settings.value.listSorts, "playlists", i)) }
                    }
                }
            }
            items(shown, key = { it.id }) { p ->
                // 曲の一覧から作るものは、プレイリストかライブラリが変わったときだけ作り直す(行を描き直すたびに作らない)
                val (first, count) = remember(p.uris, map) {
                    val ts = p.uris.mapNotNull { map[it] }
                    ts.firstOrNull() to countText(ts)
                }
                GroupRow(p.name, count, { vm.libPush("playlist:" + p.id) }) {
                    if (first != null) ArtImage(vm.albumKeyOf(first.uri) ?: first.uri, first.uri, first.coverUri, Modifier.size(48.dp), 8.dp, 48.dp)
                    else RoundIcon(AppIcons.Queue)
                }
            }
        }
    }
}

@Composable
private fun PlaylistPage(vm: MainViewModel, id: String) {
    val p = vm.store.playlists.firstOrNull { it.id == id }
    if (p == null) {
        LaunchedEffect(Unit) { vm.libPop() }
        return
    }
    val map = vm.trackMap
    // (プレイリストの中の位置, 曲)。ライブラリに見つからない曲は表示しない
    val entries = remember(p, map) { p.uris.mapIndexedNotNull { i, u -> map[u]?.let { i to it } } }
    val tracks = remember(entries) { entries.map { it.second } }
    // 並べ替えても変わらない項目のキー(同じ曲が何回目に出てくるか)
    val keys = remember(entries) {
        val seen = HashMap<String, Int>()
        entries.map { (_, t) -> val n = (seen[t.uri] ?: 0) + 1; seen[t.uri] = n; t.uri + "#" + n }
    }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    // スマートプレイリスト: 開いたときに今の記録で作り直す。手で並べ替える・外すことはできない(作り直すと戻るため)
    val rule = remember(p.rule) { com.uyatame.ucrt.library.SmartRule.fromJson(p.rule) }
    LaunchedEffect(id) { if (rule != null) vm.refreshSmartPlaylists(id) }
    var editing by remember { mutableStateOf(false) }
    if (editing && rule != null) SmartPlaylistDialog(vm, p.id, rule, p.name) { editing = false }
    if (renaming) PlaylistNameDialog(S(R.string.rename), p.name, { renaming = false }) { vm.store.renamePlaylist(p.id, it) }
    if (deleting) {
        AlertDialog(
            scroll = true,
            onDismissRequest = { deleting = false },
            title = { Text(S(R.string.delete_2, p.name)) },
            text = { Text(S(R.string.song_files_wont_be_deleted)) },
            confirmButton = { TextButton({ deleting = false; vm.store.deletePlaylist(p.id) }) { Text(S(R.string.delete)) } },
            dismissButton = { TextButton({ deleting = false }) { Text(S(R.string.cancel)) } },
        )
    }
    val st = rememberLazyListState()
    val reorder = rememberReorder(st, 1) { from, to ->
        // 続けて動かしたときに古い位置を使わないよう、今の中身から位置を求め直す
        val now = vm.store.playlists.firstOrNull { it.id == id } ?: return@rememberReorder
        val m = vm.trackMap
        val pos = now.uris.indices.filter { m[now.uris[it]] != null }
        val a = pos.getOrNull(from)
        val b = pos.getOrNull(to)
        if (a != null && b != null) vm.store.movePlaylistItem(id, a, b)
    }
    // 並べ替えのために選んだ曲(プレイリストの中の位置)。null なら選んでいない
    var picked by remember(id) { mutableStateOf<Set<Int>?>(null) }
    GlassTopFrame({
        Column {
            val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { u -> if (u != null) vm.exportPlaylist(p, u) }
            PageTop(vm, p.name, countText(tracks)) {
                if (rule != null) {
                    IconButton({ editing = true }) { Icon(FluentIcons.Tune, S(R.string.smart_edit)) }
                } else IconButton({ picked = if (picked == null) emptySet() else null }) {
                    Icon(FluentIcons.CheckmarkCircle, S(R.string.playlist_arrange), tint = if (picked != null) FluentTheme.colors.brandForeground1 else LocalContentColor.current)
                }
                IconButton({ exporter.launch(p.name + ".m3u8") }) { Icon(AppIcons.Upload, S(R.string.playlist_export)) }
                IconButton({ renaming = true }) { Icon(FluentIcons.Edit, S(R.string.rename)) }
                IconButton({ deleting = true }) { Icon(FluentIcons.Delete, S(R.string.delete)) }
            }
            // 選んだ曲をまとめて動かす帯
            picked?.let { sel ->
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(S(R.string.playlist_picked, sel.size), style = FluentTheme.typography.body2Strong, modifier = Modifier.padding(horizontal = 8.dp))
                    val on = sel.isNotEmpty()
                    UTonalButton({ picked = vm.store.movePlaylistItems(id, sel, -2) }, enabled = on) { Text(S(R.string.move_top)) }
                    UTonalButton({ picked = vm.store.movePlaylistItems(id, sel, -1) }, enabled = on) { Text(S(R.string.move_up)) }
                    UTonalButton({ picked = vm.store.movePlaylistItems(id, sel, 1) }, enabled = on) { Text(S(R.string.move_down)) }
                    UTonalButton({ picked = vm.store.movePlaylistItems(id, sel, 2) }, enabled = on) { Text(S(R.string.move_bottom)) }
                    TextButton({
                        val before = vm.store.playlistUris(id)
                        vm.store.removePlaylistItems(id, sel); picked = emptySet()
                        if (before != null) vm.actionSnack = ActionSnack.Undo(S(R.string.removed_from_playlist)) { vm.store.restorePlaylist(id, before) }
                    }, enabled = on) { Text(S(R.string.remove_from_playlist_short)) }
                    TextButton({ picked = null }) { Text(S(R.string.done)) }
                }
            }
        }
    }) {
        LazyColumn(state = st, contentPadding = PaddingValues(start = 4.dp, end = 8.dp, top = topInset(), bottom = 24.dp + barInset())) {
            item(key = "\u0000controls") {
                if (rule != null) {
                    Text(
                        S(R.string.smart_note), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                    )
                }
                if (tracks.isEmpty()) {
                    Text(
                        if (rule != null) S(R.string.smart_empty) else S(R.string.use_add_to_playlist_in),
                        style = FluentTheme.typography.body2, color = FluentTheme.colors.foreground2,
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    val src = MainViewModel.PlaySource(MainViewModel.PlaySource.PLAYLIST, id)
                    PlayShuffleButtons(
                        { vm.playTracks(tracks, 0, source = src) }, { vm.playTracks(tracks, 0, shuffle = true, source = src) },
                        Modifier.padding(start = 12.dp, bottom = 8.dp),
                    )
                }
            }
            itemsIndexed(entries, key = { i, _ -> keys[i] }) { i, (pos, t) ->
                val sel = picked
                TrackRow(
                    vm, t, {
                        if (sel != null) picked = if (pos in sel) sel - pos else sel + pos
                        else vm.playTracks(tracks, i, source = MainViewModel.PlaySource(MainViewModel.PlaySource.PLAYLIST, id))
                    },
                    modifier = if (rule != null) Modifier else Modifier.reorderItem(reorder, i),
                    playlist = if (rule != null) null else p.id to pos,
                    handle = if (rule != null) null else ({
                        if (sel != null) com.uyatame.ucrt.fluent.Checkbox(pos in sel, { picked = if (it) sel + pos else sel - pos })
                        else DragHandle(reorder, i)
                    }),
                )
            }
        }
    }
}

// ---------------- 検索 ----------------

@Composable
private fun SearchPage(vm: MainViewModel) {
    var q by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    // キーボードの「検索」キーで、キーボードを閉じて結果を見えるようにする
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    // 最近の検索語(検索欄が空のときだけ出す。長押しで消す)
    val recentRaw = vm.settings.collectAsState().value.recentSearches
    val recent = remember(recentRaw) { recentRaw.split('\n').filter { it.isNotBlank() } }
    val rememberQuery: (String) -> Unit = { w ->
        val t = w.trim()
        if (t.isNotEmpty()) vm.set(Keys.recentSearches, (listOf(t) + recent.filter { it != t }).take(5).joinToString("\n"))
    }
    // 結果が出ていた言葉は、検索を閉じたときに覚えておく
    val latestQ by rememberUpdatedState(q)
    // (画面を描き直さない入れ物にする。描くたびに書くので、状態にすると無駄な描き直しになる)
    val hadResults = remember { booleanArrayOf(false) }
    // (閉じたときの最近の検索語の一覧で覚える。開いたときの一覧のままだと、途中で消した言葉が戻ってしまう)
    val saveQuery by rememberUpdatedState(rememberQuery)
    DisposableEffect(Unit) { onDispose { if (hadResults[0]) saveQuery(latestQ) } }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val key = norm(q.trim())
    val albums = vm.albums
    // 検索用にそろえた文字は、ライブラリが変わったときだけ作る(1 文字打つたびに全曲を Normalizer にかけない)。
    // 最初に文字を打ったときに一度だけ作る
    val index = remember(albums) {
        lazy {
            val artists = albums.map { it.artist }.distinct().map { it to norm(it) }
            val al = albums.map { it to (norm(it.title) + "\u0000" + norm(it.artist)) }
            val songs = albums.flatMap { it.tracks }.map { it to (norm(it.title) + "\u0000" + norm(it.artist)) }
            Triple(artists, al, songs)
        }
    }
    // 探すのは画面のスレッドの外で(曲の多いライブラリでも、文字を打つたびに画面が止まらないように)。
    // 次の文字を打つと、前の検索は取り消される。結果が出るまでは前の結果を出しておく
    // 「さらに表示」を押した回数(アルバム 30・曲 200 ずつ増やす)。言葉を変えたら最初に戻す
    var more by remember(key) { mutableIntStateOf(1) }
    val result by produceState<Triple<List<String>, List<LibAlbum>, List<LibTrack>>?>(null, key, index, more) {
        // 打っている間は待ち、入力が 0.15 秒止まってから絞り込む(大きなライブラリで、1 文字ごとに全曲を調べない)
        if (key.isNotEmpty()) kotlinx.coroutines.delay(150)
        value = if (key.isEmpty()) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val (ia, ial, isg) = index.value
            // 必要な数が見つかったら、そこで探すのをやめる(全曲を最後まで調べない)
            val artists = ia.asSequence().filter { it.second.contains(key) }.take(10).map { it.first }.toList()
            // 1 件多く探して、まだ続きがあるかを知る(続きがあれば「さらに表示」を出す)
            val al = ial.asSequence().filter { it.second.contains(key) }.take(30 * more + 1).map { it.first }.toList()
            val songs = isg.asSequence().filter { it.second.contains(key) }.take(200 * more + 1).map { it.first }.toList()
            Triple(artists, al, songs)
        }
    }
    Box(Modifier.fillMaxSize().imePadding()) {
    GlassTopFrame({
        Column {
            val gl = com.uyatame.ucrt.glass.LocalGlass.current.on
            Row(
                Modifier.fillMaxWidth().padding(start = if (gl) 16.dp else 4.dp, end = if (gl) 16.dp else 12.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (gl) 8.dp else 0.dp),
            ) {
                GlassLead { IconButton({ vm.libPop() }) { Icon(FluentIcons.ArrowLeft, S(R.string.back)) } }
                OutlinedTextField(
                    q, { q = it }, Modifier.weight(1f).focusRequester(focus),
                    placeholder = { Text(S(R.string.songs_albums_artists)) },
                    leadingIcon = { Icon(FluentIcons.Search, null) },
                    trailingIcon = { if (q.isNotEmpty()) IconButton({ q = "" }) { Icon(FluentIcons.Dismiss, S(R.string.clear)) } },
                    singleLine = true,
                    shape = themedButtonShape(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); rememberQuery(q) }),
                )
            }
        }
    }) {
        val r = result
        if (r == null || q.isBlank()) {
            EmptyArea {
                Text(
                    S(R.string.search_ignores_kana_and_character),
                    style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                    modifier = Modifier.padding(24.dp),
                )
                if (q.isBlank() && recent.isNotEmpty()) {
                    ListHeading(S(R.string.search_recent), Modifier.padding(start = 16.dp))
                    recent.forEach { w ->
                        Row(
                            Modifier.fillMaxWidth().combinedClickable(
                                onClick = { q = w },
                                // 長押しで、その言葉を消す
                                onLongClick = { vm.set(Keys.recentSearches, recent.filter { it != w }.joinToString("\n")) },
                                onLongClickLabel = S(R.string.search_recent_remove),
                            ).padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(AppIcons.History, null, Modifier.size(20.dp), tint = FluentTheme.colors.foreground2)
                            Spacer(Modifier.width(16.dp))
                            Text(w, style = FluentTheme.typography.body1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            return@GlassTopFrame
        }
        val (artists, alAll, songsAll) = r
        hadResults[0] = artists.isNotEmpty() || alAll.isNotEmpty() || songsAll.isNotEmpty()
        // 打ち切ったか(1 件多く探してある)。打ち切ったときは、いちばん下に「さらに表示」を出す
        val cut = alAll.size > 30 * more || songsAll.size > 200 * more
        val al = alAll.take(30 * more)
        val songs = songsAll.take(200 * more)
        if (artists.isEmpty() && al.isEmpty() && songs.isEmpty()) {
            EmptyArea {
                EmptyState(FluentIcons.Search, S(R.string.no_results), "")
            }
            return@GlassTopFrame
        }
        // 見えているアルバムの並び(検索の結果の順)
        val searchOrder = remember(al) { MainViewModel.AlbumOrder("search", al.map { it.key }) }
        LazyColumn(contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = topInset(), bottom = 24.dp + barInset())) {
            if (artists.isNotEmpty()) {
                item(key = "ah") { ListHeading(S(R.string.artists), Modifier.padding(start = 8.dp)) }
                items(artists, key = { "a:$it" }) { name ->
                    GroupRow(name, "", { vm.libPush("artist:$name") }) { InitialAvatar(name) }
                }
            }
            if (al.isNotEmpty()) {
                item(key = "alh") { ListHeading(S(R.string.albums), Modifier.padding(start = 8.dp)) }
                items(al, key = { "al:" + it.key }) { a -> AlbumListRow(vm, a, order = searchOrder) }
            }
            if (songs.isNotEmpty()) {
                item(key = "sh") { ListHeading(S(R.string.songs_3), Modifier.padding(start = 8.dp)) }
                itemsIndexed(songs, key = { _, t -> "s:" + t.uri }) { i, t ->
                    TrackRow(vm, t, { vm.playTracks(songs, i) }, sub = t.artist + S(R.string.separator) + t.album)
                }
            }
            if (cut) {
                item(key = "more") {
                    TextButton({ more++ }, Modifier.padding(start = 8.dp, top = 4.dp)) { Text(S(R.string.search_show_more)) }
                }
            }
        }
    }
    }
}

// ---------------- アルバム ----------------

@Composable
private fun AlbumDetail(vm: MainViewModel, a: LibAlbum) {
    var editing by remember { mutableStateOf(false) }
    var lookup by remember { mutableStateOf(false) }
    // 編集は画面いっぱいに出す(ダイアログだと狭くて入力しにくいため)
    if (editing) {
        EditTagsPage(vm, a) { editing = false }
        return
    }
    if (lookup) LookupSheet(vm, a) { lookup = false }
    val discs = remember(a) { a.tracks.groupBy { it.disc }.toList().sortedBy { it.first } }
    // 曲のアルバムの中での位置(行ごとに全曲を比べて探さない)
    val posOf = remember(a) { HashMap<String, Int>(a.tracks.size * 2).also { m -> a.tracks.forEachIndexed { i, t -> m[t.uri] = i } } }
    SelectionPool(vm, a.tracks)
    val multiDisc = discs.size > 1
    val fav = vm.store.isFavAlbum(a.key)
    val land = isLandscape()
    val favButton: @Composable () -> Unit = {
        IconButton({ vm.toggleFavAlbum(a.key) }) {
            Icon(
                if (fav) FluentIcons.Heart else FluentIcons.HeartOutline,
                if (fav) S(R.string.remove_from_favorites) else S(R.string.add_to_favorites),
                tint = if (fav) FluentTheme.colors.brandForeground1 else FluentTheme.colors.foreground2,
            )
        }
    }
    val bar: @Composable () -> Unit = bar@{
        if (com.uyatame.ucrt.glass.LocalGlass.current.on) {
            com.uyatame.ucrt.glass.GlassBarRow(
                a.title, lead = { IconButton({ vm.libPop() }) { Icon(FluentIcons.ArrowLeft, S(R.string.back)) } },
            ) {
                if (vm.tagSaving) {
                    Text(S(R.string.saving), style = FluentTheme.typography.body2Strong, modifier = Modifier.padding(horizontal = 16.dp))
                } else {
                    if (land) favButton()
                    IconButton({ lookup = true; vm.libLookup(a) }) { Icon(FluentIcons.Search, S(R.string.get_track_info)) }
                    IconButton({ editing = true }) { Icon(FluentIcons.Edit, S(R.string.edit_track_info)) }
                    IconButton({ vm.showAlbumMenu(a, vm.orderFor(a.key)) }) { Icon(FluentIcons.MoreVertical, S(R.string.more_options)) }
                }
            }
            return@bar
        }
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ vm.libPop() }) { Icon(FluentIcons.ArrowLeft, S(R.string.back)) }
            Spacer(Modifier.weight(1f))
            if (vm.tagSaving) {
                Text(S(R.string.saving), style = FluentTheme.typography.body2Strong, modifier = Modifier.padding(end = 12.dp))
            } else {
                // 横向きでは左の列が狭いので、お気に入りのボタンは上の帯に出す
                if (land) favButton()
                IconButton({ lookup = true; vm.libLookup(a) }) { Icon(FluentIcons.Search, S(R.string.get_track_info)) }
                IconButton({ editing = true }) { Icon(FluentIcons.Edit, S(R.string.edit_track_info)) }
                IconButton({ vm.showAlbumMenu(a, vm.orderFor(a.key)) }) { Icon(FluentIcons.MoreVertical, S(R.string.more_options)) }
            }
        }
    }
    // 上の地: ジャケットの色を薄く敷く(縦向き)
    val actx = androidx.compose.ui.platform.LocalContext.current
    val washColor by androidx.compose.runtime.produceState<Color?>(null, a.key) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val img = ArtLoader.peek(a.key, ArtLoader.bucketOf(96)) ?: ArtLoader.load(actx, a.key, a.first.uri, a.first.coverUri, ArtLoader.bucketOf(96))
                img?.let { dominantColor(it) }
            }.getOrNull()
        }
    }
    val dark = FluentTheme.colors.background1.luminance() < 0.5f
    // ガラスのときは、上の地をジャケットのぼかし(静止画)にする
    val glassOn = com.uyatame.ucrt.glass.LocalGlass.current.on
    val headArt by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, a.key, glassOn) {
        value = if (!glassOn) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { ArtLoader.peek(a.key, ArtLoader.bucketOf(96)) ?: ArtLoader.load(actx, a.key, a.first.uri, a.first.coverUri, ArtLoader.bucketOf(96)) }.getOrNull()
        }
    }
    val headBlur = com.uyatame.ucrt.glass.rememberArtBlurHeader(headArt)
    val head: @Composable (Modifier) -> Unit = { artMod ->
        Column(Modifier.fillMaxWidth().padding(horizontal = if (land) 16.dp else 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ArtImage(a.key, a.first.uri, a.first.coverUri, artMod, 6.dp)
            Spacer(Modifier.height(20.dp))
            Text(a.title, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Text(
                a.artist, fontSize = 15.sp, color = FluentTheme.colors.brandForeground1,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { vm.libPush("artist:" + a.artist) }.padding(horizontal = 6.dp, vertical = 2.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                val badge = Quality.badge(a)
                QualityBadge(badge, Quality.classOf(a))
                if (badge.isNotEmpty()) Spacer(Modifier.width(8.dp))
                Text(
                    (if (a.year.isNotEmpty()) a.year + S(R.string.separator) else "") + countText(a.tracks),
                    style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                )
            }
            Row(Modifier.padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                PlayShuffleButtons({ vm.playAlbum(a, 0) }, { vm.playAlbum(a, 0, shuffle = true) })
                if (!land) {
                    Spacer(Modifier.width(4.dp))
                    favButton()
                }
            }
        }
    }
    val tracks: LazyListScope.() -> Unit = {
        discs.forEach { (disc, list) ->
            if (multiDisc) {
                item(key = "disc:$disc") {
                    Text(
                        "Disc $disc", fontSize = 13.sp, color = FluentTheme.colors.foreground2,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 24.dp, top = 12.dp, bottom = 4.dp),
                    )
                }
            }
            items(list, key = { it.uri }) { t ->
                val i = posOf[t.uri] ?: 0
                TrackRow(
                    vm, t, { vm.playAlbum(a, i) }, Modifier.padding(horizontal = 8.dp),
                    number = if (t.track > 0) "${t.track}" else "${i + 1}", showArt = false,
                    sub = if (t.artist != a.artist) t.artist else "",
                )
            }
        }
    }
    if (land) {
        // 横向き: 左にジャケットと操作、右に曲の一覧(それぞれでスクロール)。
        // 左の列は再生・シャッフルのボタンが並ぶ幅(300dp)より狭くしない
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val left = (maxWidth * 0.42f).coerceAtLeast(300.dp).coerceAtMost(maxWidth * 0.6f)
            GlassTopFrame({ bar() }) {
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.width(left).fillMaxHeight().verticalScroll(rememberScrollState()).padding(top = topInset(), bottom = 24.dp + barInset())) {
                        head(Modifier.fillMaxWidth(0.8f).widthIn(max = 360.dp).aspectRatio(1f))
                    }
                    LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(end = 8.dp, top = topInset(), bottom = 24.dp + barInset()), content = tracks)
                }
            }
        }
    } else {
        val listSt = rememberLazyListState()
        // ガラスの上の帯は、スクロールしたら出す(いちばん上では、ジャケットの地の上にボタンだけを置く)
        val scrolled by remember(listSt) { derivedStateOf { listSt.firstVisibleItemIndex > 0 || listSt.firstVisibleItemScrollOffset > 24 } }
        GlassTopFrame({ bar() }, inline = true, plate = scrolled) {
            LazyColumn(Modifier.fillMaxSize(), state = listSt, contentPadding = PaddingValues(bottom = 24.dp + barInset())) {
                item(key = "top") {
                    Column(
                        Modifier.fillMaxWidth().then(
                            if (headBlur != null) Modifier.artBlurHeader(headBlur, FluentTheme.colors.background1)
                            else washColor?.let { c ->
                                Modifier.background(Brush.verticalGradient(listOf(c.copy(alpha = if (dark) 0.40f else 0.26f), Color.Transparent)))
                            } ?: Modifier,
                        ),
                    ) {
                        if (glassOn) Spacer(Modifier.height(topInset())) else bar()
                        head(Modifier.size(232.dp))
                    }
                }
                tracks()
            }
        }
    }
}

/** 取り込み済みのアルバムの曲情報を編集する画面(画面いっぱい)。詳しい情報と歌詞も書ける(FLAC・MP3・M4A) */
@Composable
internal fun EditTagsPage(vm: MainViewModel, a: LibAlbum, focusUri: String? = null, onDone: () -> Unit) {
    val form = remember(a) {
        TagForm(
            a.title, a.artist, a.first.year, a.first.genre,
            a.tracks.mapIndexed { i, t ->
                TrackForm(
                    trackLabel(if (t.track > 0) t.track else i + 1), t.title, t.artist, lengthText(t.durationMs),
                    com.uyatame.ucrt.tags.TagExtra.supported(t.uri),
                    trackNo = if (t.track > 0) t.track.toString() else "", discNo = if (t.disc > 0) t.disc.toString() else "",
                )
            },
            numbers = true,
            trackTotal = maxOf(a.tracks.size, a.tracks.maxOfOrNull { it.track } ?: 0).toString(),
            discTotal = (a.tracks.maxOfOrNull { it.disc } ?: 1).coerceAtLeast(1).toString(),
        )
    }
    // 曲ごとの詳しい情報(今の値)を読んでから入力できるようにする。読めなかった曲は書き換えない
    var extras by remember(a) { mutableStateOf<List<com.uyatame.ucrt.tags.TagExtra?>?>(null) }
    LaunchedEffect(a) {
        val list = vm.readAlbumExtras(a)
        list.forEachIndexed { i, e ->
            val f = form.tracks.getOrNull(i) ?: return@forEachIndexed
            if (e == null) return@forEachIndexed
            f.composer = e.composer.orEmpty(); f.lyricist = e.lyricist.orEmpty()
            f.comment = e.comment.orEmpty(); f.lyrics = e.lyrics.orEmpty()
        }
        list.firstOrNull { it != null }?.genre?.takeIf { it.isNotBlank() }?.let { form.genre = it }
        extras = list
    }
    var cover by remember { mutableStateOf<Uri?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) cover = it }
    val unsupported = a.tracks.count { !TagEditor.supported(it.uri) }
    TagEditorPage(
        S(R.string.edit_track_info), form,
        focus = if (focusUri == null) -1 else a.tracks.indexOfFirst { it.uri == focusUri },
        onCancel = onDone,
        onSave = {
            val read = extras
            vm.saveAlbumTags(
                a, form.album, form.albumArtist, form.date,
                form.tracks.map { it.title }, form.tracks.map { it.artist }, cover,
                extras = form.tracks.mapIndexed { i, t -> if (read?.getOrNull(i) == null) null else t.extra(form.genre) },
                numbers = MainViewModel.TagNumbers(
                    form.tracks.map { it.trackNo.toIntOrNull() }, form.trackTotal.toIntOrNull(),
                    form.tracks.map { it.discNo.toIntOrNull() }, form.discTotal.toIntOrNull(),
                ),
            )
            onDone()
        },
        loading = extras == null,
        note = if (unsupported > 0) S(R.string.songs_cant_be_edited_because, unsupported) else null,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArtImage(a.key, a.first.uri, a.first.coverUri, Modifier.size(72.dp), 8.dp, 72.dp)
            Spacer(Modifier.width(12.dp))
            UTonalButton({
                pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) { Text(if (cover == null) S(R.string.change_cover) else S(R.string.new_image_selected)) }
        }
    }
}

/** 取り込み済みアルバムの曲情報を、インターネットから探して書き込む */
@Composable
private fun LookupSheet(vm: MainViewModel, a: LibAlbum, onDismiss: () -> Unit) {
    var album by remember { mutableStateOf(a.title.takeIf { it != UNKNOWN_ALBUM }.orEmpty()) }
    var artist by remember { mutableStateOf(a.artist.takeIf { it != UNKNOWN_ARTIST }.orEmpty()) }
    var pick by remember { mutableStateOf<ReleaseCandidate?>(null) }
    val n = a.tracks.size
    val search = { if (album.isNotBlank() || artist.isNotBlank()) vm.libSearch(a, album, artist) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(
            Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(S(R.string.get_track_info), style = FluentTheme.typography.title2, modifier = Modifier.weight(1f))
                    TextButton(onDismiss) { Text(S(R.string.close)) }
                }
                Text(
                    S(R.string.finds_matching_cds_by_song, n),
                    style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                )
            }
            item {
                OutlinedTextField(
                    album, { album = it }, Modifier.fillMaxWidth().padding(top = 8.dp),
                    label = { Text(S(R.string.album)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                )
            }
            item {
                OutlinedTextField(
                    artist, { artist = it }, Modifier.fillMaxWidth(),
                    label = { Text(S(R.string.artist)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                )
            }
            item {
                ButtonFlow {
                    UTonalButton(search, enabled = !vm.libSearching && (album.isNotBlank() || artist.isNotBlank())) {
                        Icon(FluentIcons.Search, null, Modifier.size(18.dp))
                        Text(S(R.string.search_by_name))
                    }
                    TextButton({ vm.libLookup(a) }, enabled = !vm.libSearching) { Text(S(R.string.match_by_length)) }
                }
                if (vm.libSearching || vm.libApplying) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                if (vm.libMessage.isNotEmpty()) {
                    Text(vm.libMessage, style = FluentTheme.typography.caption1, modifier = Modifier.padding(vertical = 4.dp))
                }
            }
            items(vm.libCandidates) { c ->
                CandidateRow(c, n, !vm.libApplying && !vm.tagSaving, false) { pick = c }
            }
        }
    }
    val c = pick
    if (c != null) {
        AlertDialog(
            scroll = true,
            onDismissRequest = { pick = null },
            title = { Text(S(R.string.overwrite_with_these_details)) },
            text = {
                Text(
                    "${c.meta.title}\n${c.meta.artist}\n\n" + S(R.string.this_rewrites_title_artist_album, n),
                )
            },
            confirmButton = {
                TextButton({
                    pick = null
                    vm.libApply(a, c) { onDismiss() }
                }) { Text(S(R.string.overwrite)) }
            },
            dismissButton = { TextButton({ pick = null }) { Text(S(R.string.cancel)) } },
        )
    }
}

/** アルバムが入っているフォルダの名前(例: Music/Artist/Album の Album) */
private fun folderPath(a: LibAlbum): String = Uri.decode(a.first.folderId).substringAfter(':', "")

private fun folderName(a: LibAlbum): String = folderPath(a).substringAfterLast('/')


// ---------------- 全曲シャッフルに入れない曲 ----------------

/**
 * 全曲シャッフルに入れない曲とジャンル(ASMR・ポッドキャストなど、曲を聴きたいときに混ざると困るもの)。
 * ジャンルは押して選ぶ(いくつでも)。曲は、曲の長押し・アルバムのメニュー・曲を選んでまとめて(シャッフルのボタン)から外す
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ShuffleSkipPage(vm: MainViewModel) {
    val map = vm.trackMap
    val songs = remember(vm.store.skipTracks, map) { vm.store.skipTracks.mapNotNull { map[it] } }
    val genres = remember(vm.albums) { genreRows(vm.albums).map { it.first }.filter { it.isNotEmpty() } }
    val skipG = vm.store.skipGenres.toSet()
    SelectionPool(vm, songs)
    GlassTopFrame({
        Column {
            PageTop(vm, S(R.string.shuffle_skip_title), S(R.string.shuffle_skip_summary, songs.size, skipG.size)) { SelectButton(vm) }
        }
    }) {
        LazyColumn(contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = topInset(), bottom = 24.dp + barInset())) {
            item(key = "desc") {
                Text(
                    S(R.string.shuffle_skip_desc), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                )
            }
            if (genres.isNotEmpty()) {
                item(key = "gh") { ListHeading(S(R.string.shuffle_skip_genres), Modifier.padding(start = 8.dp)) }
                item(key = "gs") {
                    androidx.compose.foundation.layout.FlowRow(
                        Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        for (g in genres) {
                            val on = g in skipG
                            FilterChip(on, { vm.store.setSkipGenre(g, !on) }, label = { Text(g) })
                        }
                    }
                }
            }
            item(key = "sh") {
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ListHeading(S(R.string.shuffle_skip_songs, songs.size), Modifier.weight(1f))
                    if (songs.isNotEmpty()) TextButton({ vm.setShuffleSkip(songs, false) }) { Text(S(R.string.shuffle_skip_clear)) }
                }
            }
            if (songs.isEmpty()) {
                item(key = "\u0000none") {
                    Text(
                        S(R.string.shuffle_skip_none), style = FluentTheme.typography.body2, color = FluentTheme.colors.foreground2,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            itemsIndexed(songs, key = { _, t -> t.uri }) { i, t ->
                TrackRow(vm, t, { vm.playTracks(songs, i) }, sub = t.artist + S(R.string.separator) + t.album)
            }
        }
    }
}

/**
 * 重なっている曲(同じ曲名・アーティストで長さもほぼ同じ、別のファイル)。組ごとに、音質のよい順に並べる。
 * ファイルは消さない(どれを残すかは、長押しのメニューなどで選んでもらう)
 */
@Composable
private fun DuplicatesPage(vm: MainViewModel) {
    val albums = vm.albums
    val groups by produceState<List<List<LibTrack>>?>(null, albums) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { com.uyatame.ucrt.library.Duplicates.find(albums.flatMap { it.tracks }) }
    }
    val g = groups
    GlassTopFrame({
        Column {
            PageTop(vm, S(R.string.duplicates_title), g?.let { S(R.string.duplicates_summary, it.size, it.sumOf { x -> x.size }) })
        }
    }) {
        LazyColumn(contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = topInset(), bottom = 24.dp + barInset())) {
            item(key = "desc") {
                Text(
                    S(R.string.duplicates_desc), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                )
            }
            if (g == null) {
                item(key = "wait") { Text(S(R.string.duplicates_searching), Modifier.padding(16.dp), color = FluentTheme.colors.foreground2) }
            } else if (g.isEmpty()) {
                item(key = "\u0000none") { Text(S(R.string.duplicates_none), Modifier.padding(16.dp), color = FluentTheme.colors.foreground2) }
            }
            g?.forEachIndexed { gi, list ->
                item(key = "h$gi") {
                    ListHeading(list.first().title + S(R.string.separator) + list.first().artist, Modifier.padding(start = 8.dp, top = 8.dp))
                }
                itemsIndexed(list, key = { _, t -> "d$gi:" + t.uri }) { i, t ->
                    TrackRow(
                        vm, t, { vm.playTracks(list, i) },
                        // (音質は行の印に出るので、ここはアルバムと場所)
                        sub = t.album + S(R.string.separator) + trackFolder(t),
                    )
                }
            }
        }
    }
}

/** 選ぶものの帯(チップを横に並べる。狭い画面では横に動かせる) */
@Composable
private fun SmartChoice(title: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Text(title, style = FluentTheme.typography.body2Strong, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEachIndexed { i, l -> FilterChip(selected == i, { onSelect(i) }, label = { Text(l) }) }
    }
}

/**
 * スマートプレイリストを作る・条件を変える(id が null なら新しく作る)。
 * 音質・再生回数・しばらく聞いていない・最近加わった・ジャンル・年・並べ方・曲数で選ぶ。合う曲の数をその場で見せる
 */
@Composable
private fun SmartPlaylistDialog(vm: MainViewModel, id: String?, initial: com.uyatame.ucrt.library.SmartRule?, initialName: String = "", onDismiss: () -> Unit) {
    val i0 = initial ?: com.uyatame.ucrt.library.SmartRule()
    var quality by remember { mutableIntStateOf(i0.quality) }
    var plays by remember { mutableIntStateOf(i0.plays) }
    val dayChoices = listOf(0, 7, 30, 90, 365)
    var notPlayed by remember { mutableIntStateOf(dayChoices.indexOf(i0.notPlayedDays).coerceAtLeast(0)) }
    var added by remember { mutableIntStateOf(dayChoices.indexOf(i0.addedDays).coerceAtLeast(0)) }
    var order by remember { mutableIntStateOf(i0.order) }
    val limitChoices = listOf(0, 25, 50, 100, 250)
    var limit by remember { mutableIntStateOf(limitChoices.indexOf(i0.limit).coerceAtLeast(0)) }
    var yearFrom by remember { mutableStateOf(if (i0.yearFrom > 0) i0.yearFrom.toString() else "") }
    var yearTo by remember { mutableStateOf(if (i0.yearTo > 0) i0.yearTo.toString() else "") }
    val genres = remember { mutableStateListOf<String>().apply { addAll(i0.genres) } }
    var showGenres by remember { mutableStateOf(i0.genres.isNotEmpty()) }
    var name by remember { mutableStateOf(initialName) }
    var tempo by remember { mutableIntStateOf(i0.tempo) }
    var tone by remember { mutableIntStateOf(i0.tone) }
    val rule = com.uyatame.ucrt.library.SmartRule(
        quality, plays, dayChoices[notPlayed], dayChoices[added], genres.toSet(),
        yearFrom.toIntOrNull() ?: 0, yearTo.toIntOrNull() ?: 0, order, limitChoices[limit],
        tempo, tone, i0.seed,
    )
    val count = remember(rule, vm.albums, vm.store.counts) { vm.smartTracks(rule).size }
    val allGenres = remember(vm.albums) { genreRows(vm.albums) }
    val days = listOf(S(R.string.smart_any), S(R.string.smart_days, 7), S(R.string.smart_days, 30), S(R.string.smart_days, 90), S(R.string.smart_days, 365))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (id == null) S(R.string.smart_playlist) else S(R.string.smart_edit)) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(S(R.string.name)) },
                )
                Text(
                    S(R.string.smart_count, count), style = FluentTheme.typography.caption1,
                    color = FluentTheme.colors.brandForeground1, modifier = Modifier.padding(top = 6.dp),
                )
                SmartChoice(S(R.string.smart_quality), listOf(S(R.string.smart_any), S(R.string.smart_hires), S(R.string.smart_cd), "DSD"), quality) { quality = it }
                SmartChoice(S(R.string.smart_plays), listOf(S(R.string.smart_any), S(R.string.smart_never), S(R.string.smart_once), S(R.string.smart_often)), plays) { plays = it }
                SmartChoice(S(R.string.smart_not_played), days, notPlayed) { notPlayed = it }
                SmartChoice(S(R.string.smart_added), days, added) { added = it }
                Text(S(R.string.smart_year), style = FluentTheme.typography.body2Strong, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    val digits = { s: String -> s.filter { it.isDigit() }.take(4) }
                    // (入力欄は横いっぱいに広がろうとするので、半分ずつの枠に入れる)
                    Box(Modifier.weight(1f)) {
                        OutlinedTextField(
                            yearFrom, { yearFrom = digits(it) }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text(S(R.string.smart_from)) },
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                        )
                    }
                    Text("–", Modifier.padding(start = 8.dp, end = 8.dp, bottom = 10.dp))
                    Box(Modifier.weight(1f)) {
                        OutlinedTextField(
                            yearTo, { yearTo = digits(it) }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text(S(R.string.smart_to)) },
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(8.dp)).clickable { showGenres = !showGenres }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(S(R.string.genres), style = FluentTheme.typography.body2Strong, modifier = Modifier.weight(1f))
                    Text(
                        if (genres.isEmpty()) S(R.string.smart_any) else genres.size.toString(),
                        style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                    )
                    Icon(if (showGenres) FluentIcons.ChevronUp else FluentIcons.ChevronDown, null)
                }
                if (showGenres) for ((g, n, _) in allGenres) {
                    val on = g in genres
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .clickable { if (on) genres.remove(g) else genres.add(g) }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        com.uyatame.ucrt.fluent.Checkbox(on, { if (on) genres.remove(g) else genres.add(g) })
                        Spacer(Modifier.width(8.dp))
                        Text(g.ifEmpty { S(R.string.unknown_genre) }, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(S(R.string.songs_4, n), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
                    }
                }
                // 曲の特徴(テンポ・音の明るさ)は、解析した曲だけが対象
                SmartChoice(
                    S(R.string.smart_tempo),
                    listOf(S(R.string.smart_any), S(R.string.smart_tempo_slow), S(R.string.smart_tempo_mid), S(R.string.smart_tempo_fast)),
                    tempo,
                ) { tempo = it }
                SmartChoice(S(R.string.smart_tone), listOf(S(R.string.smart_any), S(R.string.smart_tone_calm), S(R.string.smart_tone_bright)), tone) { tone = it }
                if (tempo != 0 || tone != 0 || order == 4) {
                    Text(
                        S(R.string.smart_features_note, com.uyatame.ucrt.library.FeatureStore.count),
                        style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                    )
                }
                SmartChoice(
                    S(R.string.smart_order),
                    listOf(
                        S(R.string.smart_order_library), S(R.string.smart_order_random), S(R.string.smart_order_plays), S(R.string.smart_order_added),
                        S(R.string.smart_order_similar),
                    ),
                    order,
                ) { order = it }
                // 似ている順: もとにする曲(曲のメニューから作ったときはその曲。無ければ、よく聞く曲)
                if (order == 4) {
                    val seedTitle = remember(i0.seed, vm.albums) { vm.trackMap[i0.seed]?.title }
                    Text(
                        if (seedTitle != null) S(R.string.smart_seed, seedTitle) else S(R.string.smart_seed_plays),
                        style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                    )
                }
                SmartChoice(S(R.string.smart_limit), listOf(S(R.string.smart_any)) + limitChoices.drop(1).map { S(R.string.songs_4, it) }, limit) { limit = it }
            }
        },
        confirmButton = {
            TextButton({
                val n = name.ifBlank { S(R.string.smart_playlist) }
                if (id == null) vm.createSmartPlaylist(n, rule)
                else {
                    vm.editSmartPlaylist(id, rule)
                    if (n != initialName) vm.store.renamePlaylist(id, n)
                }
                onDismiss()
            }) { Text(if (id == null) S(R.string.create) else S(R.string.save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(S(R.string.cancel)) } },
    )
}

/** ジャンルを選んで(いくつでも)、その曲でプレイリストを作る。名前は選んだジャンル(変えられる) */
@Composable
private fun GenrePlaylistDialog(vm: MainViewModel, genres: List<Triple<String, Int, Int>>, onDismiss: () -> Unit) {
    val picked = remember { mutableStateListOf<String>() }
    var name by remember { mutableStateOf("") }
    var nameEdited by remember { mutableStateOf(false) }
    val label: (String) -> String = { g -> g.ifEmpty { S(R.string.unknown_genre) } }
    // 名前を自分で変えていなければ、選んだジャンルの名前にする
    val autoName = picked.joinToString(" / ") { label(it) }
    val shownName = if (nameEdited) name else autoName
    val count = genres.filter { it.first in picked }.sumOf { it.second }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(S(R.string.genre_playlist)) },
        text = {
            Column {
                OutlinedTextField(
                    shownName, { name = it; nameEdited = true }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(S(R.string.name)) },
                )
                Text(
                    S(R.string.genre_playlist_desc, picked.size, count), style = FluentTheme.typography.caption1,
                    color = FluentTheme.colors.foreground2, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
                )
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    items(genres, key = { it.first }) { (g, n, _) ->
                        val on = g in picked
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                .clickable { if (on) picked.remove(g) else picked.add(g) }.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            com.uyatame.ucrt.fluent.Checkbox(on, { if (on) picked.remove(g) else picked.add(g) })
                            Spacer(Modifier.width(8.dp))
                            Text(label(g), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(S(R.string.songs_4, n), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton({ vm.createGenrePlaylist(shownName.ifBlank { autoName }, picked.toList()); onDismiss() }, enabled = picked.isNotEmpty() && count > 0) {
                Text(S(R.string.create))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(S(R.string.cancel)) } },
    )
}

// ---------------- フォルダ(エクスプローラーの見せ方) ----------------

/**
 * エクスプローラーの見せ方のための、フォルダとファイルの索引。
 * folders: フォルダ → 直下のフォルダの名前、files: フォルダ → 直下の曲、counts: フォルダ → この下(子フォルダも含む)の曲の数
 */
private class FileIndex(
    val folders: Map<String, List<String>>,
    val files: Map<String, List<LibTrack>>,
    val counts: Map<String, Int>,
)

private fun buildFileIndex(albums: List<LibAlbum>): FileIndex {
    val folders = HashMap<String, java.util.TreeSet<String>>()
    val files = HashMap<String, ArrayList<LibTrack>>()
    val counts = HashMap<String, Int>()
    for (a in albums) for (t in a.tracks) {
        val f = trackFolder(t)
        files.getOrPut(f) { ArrayList() }.add(t)
        // 根("")から、この曲のフォルダまでの各階層に数え、親子をつなぐ
        counts[""] = (counts[""] ?: 0) + 1
        var parent = ""
        for (p in f.split('/').filter { it.isNotEmpty() }) {
            val here = if (parent.isEmpty()) p else "$parent/$p"
            folders.getOrPut(parent) { java.util.TreeSet(com.uyatame.ucrt.network.NaturalOrder) }.add(p)
            counts[here] = (counts[here] ?: 0) + 1
            parent = here
        }
    }
    return FileIndex(folders.mapValues { it.value.toList() }, files, counts)
}

/** 作った索引(同じライブラリなら使い回す。フォルダを 1 つ潜るたびに全曲から作り直さないように。画面の処理からだけ使う) */
private var fileIndexCache: Pair<List<LibAlbum>, FileIndex>? = null

private fun fileIndexOf(albums: List<LibAlbum>): FileIndex {
    fileIndexCache?.let { (a, t) -> if (a === albums) return t }
    return buildFileIndex(albums).also { fileIndexCache = albums to it }
}

/** 曲のファイル名(CUE シートで分けた曲は、曲名) */
private fun fileNameOf(t: LibTrack): String =
    if (com.uyatame.ucrt.library.Cue.isCue(t.uri) || t.startMs > 0) t.title
    else Uri.decode(t.uri).substringAfterLast('/').substringAfterLast(':').ifEmpty { t.title }

/**
 * フォルダ(エクスプローラーの見せ方。ZArchiver のような、一般的なファイルの一覧)。
 * 上に今いる場所(タップでその階層へ)、その下にフォルダ、そのあとに曲のファイルをファイル名で並べる。
 * フォルダを押すと 1 つ下へ、戻るで 1 つ上へ。ファイルを押すと、このフォルダのファイルを、押したものから順に再生する。
 * 長押しで曲のメニュー
 */
@Composable
private fun FileExplorerPage(vm: MainViewModel, path: String) {
    val idx = remember(vm.albums) { fileIndexOf(vm.albums) }
    val ss by vm.settings.collectAsState()
    // 並べ替え(0 = 名前、1 = 追加・更新した日、2 = 長さ、3 = 音質)。選んでいるチップをもう一度押すと逆の順
    val (sort, rev) = remember(ss.listSorts) { com.uyatame.ucrt.library.ListSorts.get(ss.listSorts, "files") }
    val subs = remember(idx, path, sort, rev) { (idx.folders[path] ?: emptyList()).let { if (rev && sort == 0) it.asReversed() else it } }
    val files = remember(idx, path, sort, rev) {
        val l = idx.files[path] ?: emptyList()
        val sorted = if (sort == 1) l.sortedByDescending { it.modified }
        else if (sort == 2) l.sortedByDescending { it.durationMs }
        else if (sort == 3) l.sortedWith(compareByDescending<LibTrack> { it.bits == 1 }.thenByDescending { it.rate }.thenByDescending { it.bits })
        else l.map { it to fileNameOf(it) }.sortedWith { a, b -> com.uyatame.ucrt.network.NaturalOrder.compare(a.second.lowercase(), b.second.lowercase()) }.map { it.first }
        if (rev) sorted.asReversed() else sorted
    }
    SelectionPool(vm, files)
    val parts = path.split('/').filter { it.isNotEmpty() }
    GlassTopFrame({
        Column {
            PageTop(vm, parts.lastOrNull() ?: tileLabel("folders"), S(R.string.files_summary, subs.size, files.size)) {
                // 見せ方の切り替え(今までの見せ方へ)
                if (path.isEmpty()) {
                    IconButton({ vm.set(Keys.folderView, 0) }) { Icon(AppIcons.Album, S(R.string.folder_view_albums)) }
                }
                SelectButton(vm)
            }
            // 今いる場所(パンくず)。タップでその階層へ移る
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "/", style = FluentTheme.typography.body2Strong,
                    color = if (parts.isEmpty()) onGlassText(FluentTheme.colors.foreground1) else onGlassSub(FluentTheme.colors.brandForeground1),
                    modifier = Modifier.clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = parts.isNotEmpty()) { vm.libReplaceTop("files:") }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
                parts.forEachIndexed { i, p ->
                    Icon(FluentIcons.ChevronRight, null, Modifier.size(16.dp), tint = onGlassSub(FluentTheme.colors.foreground2))
                    val target = parts.take(i + 1).joinToString("/")
                    Text(
                        p, style = FluentTheme.typography.body2Strong,
                        color = if (i == parts.lastIndex) onGlassText(FluentTheme.colors.foreground1) else onGlassSub(FluentTheme.colors.brandForeground1),
                        modifier = Modifier.clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = i < parts.lastIndex) { vm.libReplaceTop("files:$target") }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }) {
        Box(Modifier.fillMaxSize()) {
            val st = rememberLazyListState()
            ResetScrollOn(sort to rev) { st.scrollToItem(0) }
            LazyColumn(state = st, contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = topInset(), bottom = 24.dp + barInset())) {
                item(key = "\u0000controls") {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        listOf(S(R.string.name), S(R.string.date_added), S(R.string.files_sort_length), S(R.string.files_sort_quality)).forEachIndexed { i, l ->
                            SortChip(sort == i, rev, l) { vm.set(Keys.listSorts, com.uyatame.ucrt.library.ListSorts.tap(vm.settings.value.listSorts, "files", i)) }
                        }
                        // このフォルダ(子フォルダも含む)をまとめて再生・シャッフル
                        val src = MainViewModel.PlaySource(MainViewModel.PlaySource.FOLDER, path)
                        if (idx.counts[path] ?: 0 > 0) {
                            IconButton({ folderTracks(vm, path).takeIf { it.isNotEmpty() }?.let { vm.playTracks(it, 0, source = src) } }) {
                                Icon(FluentIcons.Play, S(R.string.play_folder))
                            }
                            IconButton({ folderTracks(vm, path).takeIf { it.isNotEmpty() }?.let { vm.playTracks(it, 0, shuffle = true, source = src) } }) {
                                Icon(AppIcons.Shuffle, S(R.string.shuffle_folder))
                            }
                        }
                    }
                }
                if (subs.isEmpty() && files.isEmpty()) {
                    item(key = "empty") { EmptyState(AppIcons.Folder, S(R.string.folder_empty), "") }
                }
                items(subs, key = { "d:$it" }) { name ->
                    val child = if (path.isEmpty()) name else "$path/$name"
                    FileRowLayout(
                        { RoundIcon(AppIcons.Folder, 40) }, name, S(R.string.songs_4, idx.counts[child] ?: 0), false,
                        onClick = { vm.libPush("files:$child") }, onLongClick = null,
                    )
                }
                itemsIndexed(files, key = { _, t -> "f:" + t.uri }) { i, t ->
                    val playing = vm.player.current?.uri?.toString() == t.uri
                    val selected: Boolean? = if (vm.selecting) vm.isSelected(t.uri) else null
                    FileRowLayout(
                        {
                            if (selected != null) com.uyatame.ucrt.fluent.Checkbox(selected, { vm.toggleSelected(t.uri) })
                            else RoundIcon(if (playing) AppIcons.Bars else AppIcons.MusicNote, 40)
                        },
                        fileNameOf(t),
                        fmtMs(t.durationMs) + S(R.string.separator) + Quality.badge(t) +
                            (if (sort == 3 && Quality.detail(t) != Quality.badge(t)) S(R.string.separator) + Quality.detail(t) else ""),
                        playing,
                        // (どのフォルダの再生かを渡す。設定の「最後まで再生したら次のリストへ」で、次のフォルダへ進めるように)
                        onClick = { if (selected != null) vm.toggleSelected(t.uri) else vm.playTracks(files, i, source = MainViewModel.PlaySource(MainViewModel.PlaySource.FOLDER, path)) },
                        onLongClick = { if (selected != null) vm.toggleSelected(t.uri) else vm.showTrackMenu(t, null) },
                    )
                }
            }
            ScrollTopButton(remember(st) { derivedStateOf { st.firstVisibleItemIndex > 8 } }.value) { st.scrollToItem(0) }
        }
    }
}

/** エクスプローラーの 1 行(左にアイコン、名前と補足。押す・長押し) */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun FileRowLayout(
    lead: @Composable () -> Unit,
    name: String,
    sub: String,
    active: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth().themedRow(active)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick?.let { f -> { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); f() } })
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { lead() }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                name, style = FluentTheme.typography.body1, maxLines = 2, overflow = TextOverflow.Ellipsis,
                fontWeight = if (active) FontWeight.SemiBold else null,
                color = if (active) FluentTheme.colors.brandForegroundTint else FluentTheme.colors.foreground1,
            )
            Text(sub, style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
