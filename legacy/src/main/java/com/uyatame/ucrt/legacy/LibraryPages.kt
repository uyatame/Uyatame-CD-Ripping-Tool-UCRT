package com.uyatame.ucrt.legacy

import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.uyatame.ucrt.R
import com.uyatame.ucrt.S
import com.uyatame.ucrt.library.LibAlbum
import com.uyatame.ucrt.library.LibTrack
import com.uyatame.ucrt.library.Quality
import com.uyatame.ucrt.library.QualityClass
import com.uyatame.ucrt.legacy.ui.ArtView
import com.uyatame.ucrt.legacy.ui.Btn
import com.uyatame.ucrt.legacy.ui.CheckView
import com.uyatame.ucrt.legacy.ui.Icons
import com.uyatame.ucrt.legacy.ui.ListPage
import com.uyatame.ucrt.legacy.ui.MATCH
import com.uyatame.ucrt.legacy.ui.Pal
import com.uyatame.ucrt.legacy.ui.ProgressBarView
import com.uyatame.ucrt.legacy.ui.Row
import com.uyatame.ucrt.legacy.ui.StaticRow
import com.uyatame.ucrt.legacy.ui.Type
import com.uyatame.ucrt.legacy.ui.UDialog
import com.uyatame.ucrt.legacy.ui.Menu
import com.uyatame.ucrt.legacy.ui.WRAP
import com.uyatame.ucrt.legacy.ui.add
import com.uyatame.ucrt.legacy.ui.Glass
import com.uyatame.ucrt.legacy.ui.GlassStack
import com.uyatame.ucrt.legacy.ui.bgd
import com.uyatame.ucrt.legacy.ui.bold
import com.uyatame.ucrt.legacy.ui.button
import com.uyatame.ucrt.legacy.ui.chip
import com.uyatame.ucrt.legacy.ui.chipRow
import com.uyatame.ucrt.legacy.ui.dp
import com.uyatame.ucrt.legacy.ui.hbox
import com.uyatame.ucrt.legacy.ui.icon
import com.uyatame.ucrt.legacy.ui.iconButton
import com.uyatame.ucrt.legacy.ui.rounded
import com.uyatame.ucrt.legacy.ui.tap
import com.uyatame.ucrt.legacy.ui.text
import com.uyatame.ucrt.legacy.ui.vbox

// =====================================================================
// ライブラリ: トップ(カテゴリーのアイコン)から、カテゴリー → アルバム → 曲 とたどる(本家の LibraryScreen)。
// 行き先は act.libStack に積む(戻るボタンで 1 つ戻る)
// =====================================================================

object LibraryPages {
    private val app get() = LegacyApp.app

    /** ページごとの並べ替え・絞り込み(戻ってきたときも同じにする) */
    /** 検索の作業用のスレッド(1 本) */
    private val searchExec by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "ucrt-search").apply { isDaemon = true } }
    }
    /** 一覧ごとの並べ替え(番号と逆の順か。アプリを開き直しても覚えておく。本家と同じ書き方) */
    private fun sorts(): String = app.prefs.sp.getString("listSorts", "") ?: ""
    private fun sortGet(key: String) = com.uyatame.ucrt.library.ListSorts.get(sorts(), key)
    /** チップを押したとき: 選んでいる並べ替えなら逆の順に、ほかのなら選び直す(設定が変わると一覧は作り直される) */
    private fun sortTap(key: String, i: Int) = app.prefs.set("listSorts", com.uyatame.ucrt.library.ListSorts.tap(sorts(), key, i))

    /** 並べ替えのチップの文字(選んでいるときは向きの矢印を付ける) */
    private fun sortLabel(l: String, selected: Boolean, rev: Boolean) = if (!selected) l else l + if (rev) " \u2191" else " \u2193"

    /** 小文字にした鍵で並べる(鍵は 1 件に 1 度だけ作る。比べるたびに作ると、曲の多いライブラリで重い) */
    private inline fun <T> List<T>.sortedByKey(crossinline k: (T) -> String): List<T> =
        map { it to k(it) }.sortedBy { it.second }.map { it.first }
    private val qfOf = HashMap<String, Int>()
    private val qdOf = HashMap<String, String>()

    fun make(act: LegacyActivity, route: String?): Page = when {
        route == null -> HomePage(act)
        route == "search" -> SearchPage(act)
        route.startsWith("cat:") -> category(act, route.removePrefix("cat:"))
        route.startsWith("album:") -> AlbumPage(act, route.removePrefix("album:"))
        route.startsWith("artist:") -> ArtistPage(act, route.removePrefix("artist:"))
        route.startsWith("genre:") -> {
            val g = route.removePrefix("genre:")
            GroupedPage(act, g.ifEmpty { S(R.string.unknown_genre) }, ListQueue.Src(ListQueue.GENRE, g)) { app.lib.albums.flatMap { a -> a.tracks.filter { it.genre == g } } }
        }
        route.startsWith("year:") -> {
            val y = route.removePrefix("year:")
            AlbumsPage(act, y.ifEmpty { S(R.string.unknown_year) }, route, sortable = false) { app.lib.albums.filter { it.year == y } }
        }
        route.startsWith("folder:") -> {
            val f = route.removePrefix("folder:")
            AlbumsPage(act, f.substringAfterLast('/').ifEmpty { "/" }, route, sortable = false, subtitle = f) {
                app.lib.albums.filter { a -> a.tracks.any { Lib.trackFolder(it).let { p -> p == f || p.startsWith("$f/") } } }
                    .sortedBy { folderPath(it).lowercase() }
            }
        }
        route.startsWith("playlist:") -> PlaylistPage(act, route.removePrefix("playlist:"))
        route.startsWith("dir:") -> FolderBrowsePage(act, route.removePrefix("dir:"))
        route == "shuffleskip" -> ShuffleSkipPage(act)
        route == "duplicates" -> DuplicatesPage(act)
        route.startsWith("files:") -> FileExplorerPage(act, route.removePrefix("files:"))
        else -> HomePage(act)
    }

    // ---------------- 全曲シャッフルに入れない曲(本家と同じ) ----------------

    class ShuffleSkipPage(act: LegacyActivity) : ListBased(act) {
        init { refresh(-1) }

        override fun refresh(m: Int) {
            if (m == Bus.PLAYER) return
            val st = app.store
            val map = app.lib.trackMap
            val songs = st.skipTracks.mapNotNull { map[it] }
            act.selectionPool = songs
            setup(pageTop(act, S(R.string.shuffle_skip_title), S(R.string.shuffle_skip_summary, songs.size, st.skipGenres.size)) { acts ->
                acts.add(selectButton(act), w = 48, h = 48)
            })
            list.pad(dp(8), 0, dp(8), dp(24))
            val rows = ArrayList<Row>()
            val d = text(act, S(R.string.shuffle_skip_desc), Type.BodySmall, Pal.onSurfaceVariant, lines = 0)
            d.setPadding(dp(8), 0, dp(8), dp(8))
            rows.add(StaticRow(d))
            val genres = com.uyatame.ucrt.library.genreRows(app.lib.albums).map { it.first }.filter { it.isNotEmpty() }
            if (genres.isNotEmpty()) {
                rows.add(StaticRow(headingView(act, S(R.string.shuffle_skip_genres), padStart = 8)))
                val skipG = st.skipGenres.toHashSet()
                // ジャンルは何行かに分けて並べる(1 行に 4 つまで。横に長くならないように)
                for (chunk in genres.chunked(4)) {
                    val row = chipRow(act, chunk.map { g -> chip(act, g, g in skipG) { st.setSkipGenre(g, g !in skipG) } })
                    row.setPadding(dp(8), 0, 0, dp(6))
                    rows.add(StaticRow(row))
                }
            }
            val head = hbox(act)
            head.add(headingView(act, S(R.string.shuffle_skip_songs, songs.size), padStart = 8), w = 0, weight = 1f)
            if (songs.isNotEmpty()) head.add(button(act, S(R.string.shuffle_skip_clear), Btn.Text) { Actions.setShuffleSkip(act, songs, false) }, w = WRAP)
            rows.add(StaticRow(head))
            if (songs.isEmpty()) {
                val n = text(act, S(R.string.shuffle_skip_none), Type.BodyMedium, Pal.onSurfaceVariant)
                n.setPadding(dp(16), dp(8), dp(16), dp(8))
                rows.add(StaticRow(n))
            }
            songs.forEachIndexed { i, t -> rows.add(TrackRowItem(act, t, { Actions.playTracks(songs, i) }, sub = t.artist + S(R.string.separator) + t.album)) }
            list.setRows(rows)
            updateSelectionBar()
        }
    }

    /** 重なっている曲(同じ曲が別のファイルで何度も入っている。組ごとに音質のよい順。本家と同じ) */
    class DuplicatesPage(act: LegacyActivity) : ListBased(act) {
        init { refresh(-1) }

        override fun refresh(m: Int) {
            if (m == Bus.PLAYER) return
            val groups = com.uyatame.ucrt.library.Duplicates.find(app.lib.albums.flatMap { it.tracks })
            setup(pageTop(act, S(R.string.duplicates_title), S(R.string.duplicates_summary, groups.size, groups.sumOf { it.size })) { })
            list.pad(dp(8), 0, dp(8), dp(24))
            val rows = ArrayList<Row>()
            val d = text(act, S(R.string.duplicates_desc), Type.BodySmall, Pal.onSurfaceVariant, lines = 0)
            d.setPadding(dp(8), 0, dp(8), dp(8))
            rows.add(StaticRow(d))
            if (groups.isEmpty()) {
                val n = text(act, S(R.string.duplicates_none), Type.BodyMedium, Pal.onSurfaceVariant)
                n.setPadding(dp(16), dp(8), dp(16), dp(8))
                rows.add(StaticRow(n))
            }
            for (g in groups) {
                rows.add(StaticRow(headingView(act, g.first().title + S(R.string.separator) + g.first().artist, padStart = 8)))
                g.forEachIndexed { i, t ->
                    rows.add(TrackRowItem(act, t, { Actions.playTracks(g, i) },
                        sub = t.album + S(R.string.separator) + Lib.trackFolder(t)))
                }
            }
            list.setRows(rows)
        }
    }

    // ---------------- フォルダ(エクスプローラーの見せ方。本家と同じ) ----------------

    /** フォルダ → 直下のフォルダの名前、フォルダ → 直下の曲、フォルダ → この下の曲の数 */
    private class FileIndex(val folders: Map<String, List<String>>, val files: Map<String, List<LibTrack>>, val counts: Map<String, Int>)
    private var fileIndexFor: List<LibAlbum>? = null
    private var fileIndexCache: FileIndex? = null

    private fun fileIndexOf(albums: List<LibAlbum>): FileIndex {
        fileIndexCache?.let { if (fileIndexFor === albums) return it }
        val folders = HashMap<String, java.util.TreeSet<String>>()
        val files = HashMap<String, ArrayList<LibTrack>>()
        val counts = HashMap<String, Int>()
        for (a in albums) for (t in a.tracks) {
            val f = Lib.trackFolder(t)
            files.getOrPut(f) { ArrayList() }.add(t)
            counts[""] = (counts[""] ?: 0) + 1
            var parent = ""
            for (p in f.split('/').filter { it.isNotEmpty() }) {
                val here = if (parent.isEmpty()) p else "$parent/$p"
                folders.getOrPut(parent) { java.util.TreeSet(com.uyatame.ucrt.network.NaturalOrder) }.add(p)
                counts[here] = (counts[here] ?: 0) + 1
                parent = here
            }
        }
        return FileIndex(folders.mapValues { it.value.toList() }, files, counts).also { fileIndexCache = it; fileIndexFor = albums }
    }

    /** 曲のファイル名(CUE シートで分けた曲は、曲名) */
    private fun fileNameOf(t: LibTrack): String =
        if (com.uyatame.ucrt.library.Cue.isCue(t.uri) || t.startMs > 0) t.title
        else android.net.Uri.decode(t.uri).substringAfterLast('/').substringAfterLast(':').ifEmpty { t.title }

    /**
     * フォルダ(エクスプローラーの見せ方。ZArchiver のような、一般的なファイルの一覧)。上にフォルダ、そのあとに曲のファイルをファイル名で。
     * フォルダを押すと 1 つ下へ。ファイルを押すと、このフォルダのファイルを押したものから順に再生する。右の … で曲のメニュー
     */
    class FileExplorerPage(act: LegacyActivity, private val path: String) : ListBased(act) {
        init { refresh(-1) }

        override fun refresh(m: Int) {
            val idx = fileIndexOf(app.lib.albums)
            val (sort, rev) = sortGet("files")
            val subs = (idx.folders[path] ?: emptyList()).let { if (rev && sort == 0) it.asReversed() else it }
            val files = (idx.files[path] ?: emptyList()).let { l ->
                if (sort == 1) l.sortedByDescending { it.modified }
                else if (sort == 2) l.sortedByDescending { it.durationMs }
                else if (sort == 3) l.sortedWith(compareByDescending<com.uyatame.ucrt.library.LibTrack> { it.bits == 1 }.thenByDescending { it.rate }.thenByDescending { it.bits })
                else l.map { it to fileNameOf(it).lowercase() }.sortedWith { a, b -> com.uyatame.ucrt.network.NaturalOrder.compare(a.second, b.second) }.map { it.first }
            }.let { if (rev) it.asReversed() else it }
            val parts = path.split('/').filter { it.isNotEmpty() }
            val top = vbox(act)
            top.add(pageTop(act, parts.lastOrNull() ?: tileLabel("folders"), S(R.string.files_summary, subs.size, files.size)) { acts ->
                // 見せ方の切り替え(今までの見せ方へ)
                if (path.isEmpty()) acts.add(iconButton(act, Icons.Album, S(R.string.folder_view_albums)) { app.prefs.set("folderView", 0); act.libReplaceTop("cat:folders") }, w = 48, h = 48)
            })
            // 今いる場所(パンくず)。タップでその階層へ
            val crumbs = hbox(act)
            val root = text(act, "/", Type.LabelLarge, if (parts.isEmpty()) Pal.onSurface else crumbColor())
            root.setPadding(dp(6), dp(4), dp(6), dp(4))
            if (parts.isNotEmpty()) root.tap(6f) { act.libReplaceTop("files:") }
            crumbs.add(root, w = WRAP)
            parts.forEachIndexed { i, p ->
                crumbs.add(icon(act, Icons.ArrowRight, Glass.sub, 16), w = 16, h = 16)
                val target = parts.take(i + 1).joinToString("/")
                val t = text(act, p, Type.LabelLarge, if (i == parts.lastIndex) Pal.onSurface else crumbColor())
                t.setPadding(dp(6), dp(4), dp(6), dp(4))
                if (i < parts.lastIndex) t.tap(6f) { act.libReplaceTop("files:$target") }
                crumbs.add(t, w = WRAP)
            }
            val sc = HorizontalScrollView(act)
            sc.isHorizontalScrollBarEnabled = false
            sc.addView(crumbs)
            top.add(sc, l = 12, r = 12, b = 2)
            setup(top)
            val rows = ArrayList<Row>()
            val ctl = vbox(act)
            ctl.add(chipRow(act, listOf(S(R.string.name), S(R.string.date_added), S(R.string.files_sort_length), S(R.string.files_sort_quality)).mapIndexed { i, l ->
                chip(act, sortLabel(l, sort == i, rev), sort == i) { sortTap("files", i); toTopAfterRefresh() }
            }))
            if ((idx.counts[path] ?: 0) > 0) {
                val src = ListQueue.Src(ListQueue.FOLDER, path)
                val all = { app.lib.albums.flatMap { it.tracks }.filter { Lib.trackFolder(it).let { f -> path.isEmpty() || f == path || f.startsWith("$path/") } } }
                ctl.add(playShuffle(act, { Actions.playTracks(all(), 0, source = src) }, { Actions.playTracks(all(), 0, true, src) }), t = 4)
            }
            ctl.setPadding(dp(8), 0, 0, dp(8))
            rows.add(StaticRow(ctl))
            if (subs.isEmpty() && files.isEmpty()) rows.add(StaticRow(emptyState(act, Icons.Folder, S(R.string.folder_empty), "")))
            for (name in subs) {
                val child = if (path.isEmpty()) name else "$path/$name"
                rows.add(GroupRowItem(name, S(R.string.songs_4, idx.counts[child] ?: 0), Lead.Round(Icons.Folder)) { act.libPush("files:$child") })
            }
            val playing = app.player.current?.uri
            files.forEachIndexed { i, t ->
                val sub = fmtMs(t.durationMs) + S(R.string.separator) + com.uyatame.ucrt.library.Quality.badge(t) + if (t.uri == playing) "  ♪" else ""
                rows.add(GroupRowItem(fileNameOf(t), sub, Lead.Round(Icons.MusicNote), trailing = { tr ->
                    tr.add(iconButton(act, Icons.MoreVert, S(R.string.more_options), Pal.onSurfaceVariant) { Actions.trackMenu(act, t) }, w = 44, h = 44)
                }) { Actions.playTracks(files, i, source = ListQueue.Src(ListQueue.FOLDER, path)) })
            }
            list.pad(dp(8), 0, dp(8), dp(24))
            list.setRows(rows)
        }
    }

    private fun category(act: LegacyActivity, id: String): Page = when (id) {
        "albums" -> AlbumsPage(act, tileLabel(id), "albums", sortable = true) { app.lib.albums }
        "recent" -> {
            val ymd = java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale.getDefault())
            AlbumsPage(act, tileLabel(id), "recent", sortable = false, subOf = { ymd.format(java.util.Date(it.added)) }) {
                app.lib.albums.sortedByDescending { it.added }
            }
        }
        "hires" -> AlbumsPage(act, tileLabel(id), "hires", sortable = true, initialQuality = 0) { app.lib.albums }
        "artists" -> ArtistsPage(act)
        "songs" -> SongsPage(act)
        "favorites" -> FavoritesPage(act)
        "check" -> CheckPage(act)
        "playlists" -> PlaylistsPage(act)
        "history" -> HistoryPage(act)
        "top" -> TopPage(act)
        "genres" -> GenresPage(act)
        "years" -> YearsPage(act)
        // フォルダ: 見せ方の設定(今までの・エクスプローラー。本家と同じ)
        else -> if (app.prefs.sp.getInt("folderView", 0) == 1) FileExplorerPage(act, "") else FoldersPage(act)
    }

    fun folderPath(a: LibAlbum): String = Lib.trackFolder(a.first)
    fun folderName(a: LibAlbum): String = folderPath(a).substringAfterLast('/')

    // ---------------- カテゴリー ----------------

    val TILE_IDS = listOf("albums", "artists", "songs", "favorites", "check", "playlists", "recent", "history", "top", "hires", "genres", "years", "folders")

    fun tileIcon(id: String): String = when (id) {
        "albums" -> Icons.Album
        "artists" -> Icons.Person
        "songs" -> Icons.MusicNote
        "favorites" -> Icons.Favorite
        "check" -> Icons.Headphones
        "playlists" -> Icons.Queue
        "recent" -> Icons.NewAdded
        "history" -> Icons.History
        "top" -> Icons.Trending
        "hires" -> Icons.HiRes
        "genres" -> Icons.Genre
        "years" -> Icons.DateRange
        else -> Icons.Folder
    }

    fun tileLabel(id: String): String = when (id) {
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
        else -> S(R.string.folders)
    }

    fun tileOrder(setting: String): List<Pair<String, Boolean>> {
        val out = ArrayList<Pair<String, Boolean>>()
        setting.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { e ->
            val id = e.removePrefix("-")
            if (id in TILE_IDS && out.none { it.first == id }) out.add(id to !e.startsWith("-"))
        }
        TILE_IDS.forEach { id -> if (out.none { it.first == id }) out.add(id to true) }
        return out
    }

    fun encodeTiles(list: List<Pair<String, Boolean>>): String = list.joinToString(",") { (if (it.second) "" else "-") + it.first }

    fun stripOn(setting: String, id: String): Boolean = setting.split(',').none { it.trim() == "-strip:$id" }

    /** 画面の幅(dp。横向きでは左のレールの分を除く) */
    /** フォルダの段の字下げ(深い段でも、名前が読める幅を残す) */
    fun indentOf(act: LegacyActivity, depth: Int): Int = (depth * 20).coerceAtMost(widthDp(act) / 4)

    fun widthDp(act: LegacyActivity): Int {
        val dm = act.resources.displayMetrics
        return (dm.widthPixels / com.uyatame.ucrt.legacy.ui.Ui.density).toInt() - (if (act.useRail) 80 else 0) - act.paneWidthDp
    }

    /** アルバムのタイルの列の数(本家の GridCells.Adaptive(150dp)) */
    fun albumCols(act: LegacyActivity): Int = ((widthDp(act) - 40 + 12) / (150 + 12)).coerceIn(1, TilesRow.MAX)

    /** アルバムを列ごとに分けた行 */
    fun tileRows(act: LegacyActivity, list: List<LibAlbum>, labels: ((LibAlbum) -> String)? = null, subOf: ((LibAlbum) -> String)? = null): List<Row> {
        val cols = albumCols(act)
        return list.chunked(cols).map { ch -> TilesRow(act, ch, cols, subOf, labels?.invoke(ch.first()).orEmpty()) }
    }

    /** パンくずの、上の階層の文字(ガラスの上には色の付いた細い文字を直接置かない) */
    private fun crumbColor() = if (Glass.on) Glass.sub else Pal.primary

    // ---------------- 共通の枠 ----------------

    /** 見出しと一覧(選ぶモードの帯も重ねる) */
    abstract class ListBased(act: LegacyActivity, fast: Boolean = false) : Page(act) {
        val frame = FrameLayout(act)
        val col = vbox(act)
        val list = ListPage(act, fast)
        private var bar: View? = null
        override val view: View get() = frame
        /** ガラスのとき: 見出しを一覧に重ねる入れ物 */
        private val stack = if (Glass.on) GlassStack(act) { t, _ -> list.insets(top = t) } else null
        /** 下に出す帯(曲を選ぶとき・並べ替え)を置く場所。下の帯(ガラス)に隠れないよう、その高さだけ上げる */
        val bars = FrameLayout(act)

        init {
            frame.add(stack ?: col, h = MATCH)
            frame.add(bars, h = MATCH)
        }

        override fun onBottomInset(px: Int) {
            list.insets(bottom = px)
            bars.setPadding(0, 0, 0, px)
        }

        /** 並べ替え・向きを変えたあと、作り直した一覧の先頭へ戻す(作り直しは設定が変わった知らせのあとに来るので、そのあとで) */
        fun toTopAfterRefresh() { list.post { list.list.setSelection(0) } }

        /** 見出しと一覧を並べる(top は見出し) */
        fun setup(top: View?) {
            if (stack != null) {
                (top as? android.view.ViewGroup)?.let { Glass.header(it, edge = true) }
                // 見出しの隙間を押したとき、下に隠れた行が押されないように
                top?.isClickable = true
                stack.set(list, top)
                if (top == null) list.insets(top = 0)
                return
            }
            col.removeAllViews()
            if (top != null) col.add(top)
            col.add(list, h = 0, weight = 1f)
        }

        fun updateSelectionBar() {
            bar?.let { bars.removeView(it) }
            bar = null
            if (act.selecting) {
                val b = Actions.selectionBar(act)
                bars.add(b, h = WRAP, gravity = Gravity.BOTTOM)
                bar = b
                list.padBottom(80)
            } else list.padBottom(24)
        }

        override fun scrollState(): IntArray? = list.position()
        override fun restoreScroll(p: IntArray?) = list.restore(p)
    }

    // ---------------- トップ ----------------

    private var countsFor: List<LibAlbum>? = null
    private var countsCache: Map<String, String> = emptyMap()

    private fun libCounts(albums: List<LibAlbum>): Map<String, String> {
        if (countsFor === albums) return countsCache
        val tracks = albums.sumOf { it.tracks.size }
        countsCache = mapOf(
            "albums" to "${albums.size}",
            "artists" to "${albums.map { it.artist }.distinct().size}",
            "songs" to "$tracks",
            "hires" to S(R.string.hi_res_2, albums.count { Quality.classOf(it) == QualityClass.HiRes }),
            "genres" to "${albums.flatMap { a -> a.tracks.map { it.genre } }.filter { it.isNotEmpty() }.distinct().size}",
            "years" to "${albums.map { it.year }.filter { it.isNotEmpty() }.distinct().size}",
            "folders" to "${albums.flatMap { a -> a.tracks.map { Lib.trackFolder(it) } }.distinct().size}",
        )
        countsFor = albums
        return countsCache
    }

    class HomePage(act: LegacyActivity) : ListBased(act) {
        init {
            setup(null)
            refresh(-1)
        }

        override val mask = Bus.LIBRARY or Bus.STORE or Bus.SETTINGS or Bus.SCAN or Bus.ART or Bus.PLAYER

        override fun refresh(m: Int) {
            if (m == Bus.PLAYER) return
            val lib = app.lib
            val s = app.prefs
            val albums = lib.albums
            val store = app.store
            val hasFolders = lib.folders().isNotEmpty()
            val rows = ArrayList<Row>()
            // 見出し
            val head = hbox(act)
            head.setPadding(dp(4), dp(12), 0, 0)
            if (Glass.on) Glass.header(head, edge = false)
            head.add(text(act, S(R.string.library), Type.HeadlineMedium), w = 0, weight = 1f)
            // 本家と同じく、検索は見出しのボタンから
            head.add(iconButton(act, Icons.Search, S(R.string.search_songs_albums_and_artists)) { act.libPush("search") }, w = 48, h = 48)
            head.add(iconButton(act, Icons.Edit, S(R.string.reorder_categories)) { tileEdit(act) }, w = 48, h = 48)
            val rf = iconButton(act, Icons.Refresh, S(R.string.rescan_library)) { lib.refresh(true) }
            if (lib.scanning || !hasFolders) rf.alpha = 0.38f
            rf.isEnabled = !lib.scanning && hasFolders
            head.add(rf, w = 48, h = 48)
            rows.add(StaticRow(pad(head)))
            if (lib.scanning && (lib.full || lib.newCount > 0 || albums.isEmpty())) {
                val c = vbox(act)
                c.add(ProgressBarView(act))
                c.add(text(act, if (lib.full) S(R.string.rescanning_library, lib.progress) else S(R.string.scanning_for_new_songs, lib.progress), Type.BodySmall), t = 4, b = 4)
                rows.add(StaticRow(pad(c)))
            }
            if (!Permissions.granted(act)) {
                rows.add(StaticRow(emptyState(act, Icons.Library, S(R.string.legacy_permission_needed), "", S(R.string.legacy_allow)) { Permissions.ask(act, force = true) }))
                list.setRows(rows); return
            }
            if (albums.isEmpty() && !lib.scanning) {
                val bad = lib.unreadable
                val body = S(R.string.ripped_cds_appear_here_you) + if (bad.isNotEmpty()) "\n\n" + S(R.string.legacy_load_failed, bad.joinToString("\n")) else ""
                rows.add(StaticRow(emptyState(act, Icons.Library, S(R.string.no_songs_yet), body, S(R.string.add_music_folder)) {
                    FolderPicker.pick(act, null) { addFolder(act, it) }
                }))
                list.setRows(rows); return
            }
            // 全曲シャッフル
            val counts = libCounts(albums) + mapOf(
                "favorites" to "${store.favTracks.size + store.favAlbums.size + store.favArtists.size}",
                // ライブラリに今ある曲だけを数える(無くなった曲を数えない)
                "check" to "${store.checkTracks.count { app.lib.trackMap.containsKey(it) }}",
                "playlists" to "${store.playlists.size}",
                "history" to "${store.history.size}",
            )
            val sh = hbox(act)
            sh.setPadding(0, dp(4), 0, dp(4))
            sh.add(text(act, S(R.string.albums_songs, albums.size, albums.sumOf { it.tracks.size }), Type.LabelLarge, Pal.onSurfaceVariant), w = 0, weight = 1f, l = 4)
            sh.add(button(act, S(R.string.shuffle_all), Btn.Tonal, Icons.Shuffle) { Actions.shuffleAll(act) }, w = WRAP)
            rows.add(StaticRow(pad(sh)))
            // ジャケットの棚(本家と同じ並び: 最近再生・最近追加。2 枚に満たない棚は出さない)
            val tiles = tileOrder(s.libTiles).filter { it.second }.map { it.first }
            val shelfIds = HashSet<String>()
            if (stripOn(s.libTiles, "history")) {
                val played = store.history.asSequence().mapNotNull { lib.albumKeyOf(it.uri) }.distinct().mapNotNull { lib.albumByKey(it) }.take(15).toList()
                if (played.size >= 2) {
                    rows.add(StaticRow(pad(headingView(act, S(R.string.home_shelf_played), S(R.string.all)) { act.libPush("cat:history") })))
                    rows.add(StaticRow(strip(act, played)))
                    shelfIds.add("history")
                }
            }
            if (stripOn(s.libTiles, "recent")) {
                val recent = albums.sortedByDescending { it.added }.take(15)
                if (recent.size >= 2) {
                    rows.add(StaticRow(pad(headingView(act, S(R.string.home_shelf_added), S(R.string.all)) { act.libPush("cat:recent") })))
                    rows.add(StaticRow(strip(act, recent)))
                    shelfIds.add("recent")
                }
            }
            if (stripOn(s.libTiles, "top")) {
                // よく聴く(再生回数の多い曲のアルバム。本家と同じ)
                val top = store.counts.entries.asSequence().filter { it.value > 0 }.sortedByDescending { it.value }
                    .mapNotNull { lib.albumKeyOf(it.key) }.distinct().mapNotNull { lib.albumByKey(it) }.take(15).toList()
                if (top.size >= 2) {
                    rows.add(StaticRow(pad(headingView(act, S(R.string.home_shelf_top), S(R.string.all)) { act.libPush("cat:top") })))
                    rows.add(StaticRow(strip(act, top)))
                    shelfIds.add("top")
                }
            }
            // カテゴリー(本家と同じ一覧: アイコン・名前・数・>)。棚に出したものは一覧に出さない
            if (shelfIds.isNotEmpty()) rows.add(StaticRow(View(act).apply { minimumHeight = dp(8) }))
            for (id in tiles) {
                if (id in shelfIds) continue
                rows.add(StaticRow(homeCategoryRow(act, tileIcon(id), tileLabel(id), counts[id].orEmpty()) { act.libPush("cat:$id") }))
            }
            list.setRows(rows)
            updateSelectionBar()
        }

        private fun pad(v: View, top: Int = 0, bottom: Int = 0): View {
            val f = FrameLayout(act)
            f.setPadding(dp(16), dp(top), dp(16), dp(bottom))
            f.add(v, h = WRAP)
            return f
        }
    }

    /** カテゴリーの 1 行(本家の一覧: 線のアイコン・名前・数・>。タップで一覧へ) */
    private fun homeCategoryRow(act: LegacyActivity, d: String, label: String, count: String, onClick: () -> Unit): View {
        val r = hbox(act)
        r.setPadding(dp(24), 0, dp(20), 0)
        r.minimumHeight = dp(56)
        r.add(icon(act, d, Pal.onSurfaceVariant, 24), w = 24, h = 24, r = 20)
        r.add(text(act, label, Type.BodyLarge), w = 0, weight = 1f)
        if (count.isNotEmpty()) r.add(text(act, count, Type.BodyMedium, Pal.onSurfaceVariant), w = WRAP, r = 8)
        r.add(icon(act, Icons.ArrowRight, Pal.outlineVariant, 18), w = 18, h = 18)
        r.tap(12f) { onClick() }
        return r
    }

    /** 横に流れるアルバムの列(本家の AlbumStrip) */
    private fun strip(act: LegacyActivity, list: List<LibAlbum>): View {
        val sc = HorizontalScrollView(act)
        sc.isHorizontalScrollBarEnabled = false
        val row = hbox(act, Gravity.TOP)
        row.setPadding(dp(20), 0, dp(20), 0)
        list.forEachIndexed { i, a ->
            val t = TilesRow.tile(act)
            TilesRow.bindTile(act, t, a, null, dp(132))
            row.add(t, w = 132, r = if (i < list.lastIndex) 12 else 0)
        }
        sc.addView(row)
        return sc
    }

    /** トップに並べるカテゴリーの並べ替え・表示の切り替え(本家の TileEditDialog) */
    private fun tileEdit(act: LegacyActivity) {
        val s = app.prefs.libTiles
        val list = tileOrder(s).toMutableList()
        var recentStrip = stripOn(s, "recent")
        var playedStrip = stripOn(s, "history")
        val d = UDialog(act).title(S(R.string.reorder_categories_2))
        val box = vbox(act)
        d.view(box)
        fun build() {
            box.removeAllViews()
            list.forEachIndexed { i, (id, on) ->
                val r = hbox(act)
                r.add(CheckView(act, on) { list[i] = id to it; build() }, w = 40, h = 40)
                r.add(icon(act, tileIcon(id), Pal.onSurfaceVariant, 20), w = 20, h = 20, r = 10)
                r.add(text(act, tileLabel(id), Type.BodyMedium), w = 0, weight = 1f)
                val up = iconButton(act, Icons.ArrowUp, S(R.string.up)) { if (i > 0) { list.add(i - 1, list.removeAt(i)); build() } }
                if (i == 0) up.alpha = 0.38f
                r.add(up, w = 40, h = 40)
                val dn = iconButton(act, Icons.ArrowDown, S(R.string.down)) { if (i < list.lastIndex) { list.add(i + 1, list.removeAt(i)); build() } }
                if (i == list.lastIndex) dn.alpha = 0.38f
                r.add(dn, w = 40, h = 40)
                box.add(r)
            }
            box.add(text(act, S(R.string.show_as_artwork_rows), Type.TitleSmall, Pal.primary), t = 12)
            val recentTile = list.firstOrNull { it.first == "recent" }?.second == true
            val playedTile = list.firstOrNull { it.first == "history" }?.second == true
            val r1 = hbox(act)
            r1.add(CheckView(act, recentStrip && recentTile) { recentStrip = it }.also { it.isEnabled = recentTile }, w = 40, h = 40)
            r1.add(text(act, S(R.string.recently_added_2), Type.BodyMedium))
            box.add(r1)
            val r2 = hbox(act)
            r2.add(CheckView(act, playedStrip && playedTile) { playedStrip = it }.also { it.isEnabled = playedTile }, w = 40, h = 40)
            r2.add(text(act, S(R.string.recently_played_2), Type.BodyMedium))
            box.add(r2)
        }
        build()
        d.button(S(R.string.reset_2)) { app.prefs.set("libTiles", ""); d.dismiss() }
        d.button(S(R.string.cancel)) { d.dismiss() }
        d.button(S(R.string.save)) {
            val strips = (if (recentStrip) "" else ",-strip:recent") + (if (playedStrip) "" else ",-strip:history")
            app.prefs.set("libTiles", encodeTiles(list) + strips)
            d.dismiss()
        }
        d.show()
    }

    /** 音楽のフォルダをライブラリに追加する */
    fun addFolder(act: LegacyActivity, path: String) {
        app.prefs.set("libraryFolders", app.prefs.libraryFolders + path)
        app.lib.refresh(false)
    }

    // ---------------- アルバムの一覧 ----------------

    /**
     * アルバムの一覧(グリッド / リスト)。並べ替えと、音質での絞り込みができる(本家の AlbumCollectionPage)。
     * initialQuality: 最初に選んでおく音質(-1 = すべて、0 = ハイレゾ、1 = CD音質、2 = 圧縮音源)
     */
    class AlbumsPage(
        act: LegacyActivity, private val title: String, private val key: String, private val sortable: Boolean,
        private val subtitle: String? = null, initialQuality: Int = -1, private val subOf: ((LibAlbum) -> String)? = null,
        private val source: () -> List<LibAlbum>,
    ) : ListBased(act, fast = true) {
        private val sort: Int get() = sortGet(key).first
        private val rev: Boolean get() = sortGet(key).second
        private var qf: Int get() = qfOf[key] ?: initQ; set(v) { qfOf[key] = v }
        private var qd: String get() = qdOf[key] ?: ""; set(v) { qdOf[key] = v }
        private val initQ = initialQuality

        init { refresh(-1) }

        override fun refresh(m: Int) {
            if (m == Bus.PLAYER) return
            val albums = source()
            val listView = app.prefs.libraryList
            val inClass = if (qf < 0) albums else albums.filter { Quality.classOf(it).ordinal == qf }
            val details = if (qf < 0) emptyList() else {
                val counts = inClass.groupingBy { Quality.detail(it) }.eachCount()
                val order = inClass.groupBy { Quality.detail(it) }.mapValues { (_, l) -> l.minOf { Quality.detailOrder(it) } }
                counts.keys.sortedWith(
                    if (qf == QualityClass.HiRes.ordinal) compareBy({ order[it] }, { it }) else compareBy({ -counts.getValue(it) }, { it }),
                ).map { it to counts.getValue(it) }
            }
            val f = if (qd.isEmpty()) inClass else inClass.filter { Quality.detail(it) == qd }
            val shown = if (!sortable) f else when (sort) {
                1 -> f.sortedByKey { it.title.lowercase() }
                2 -> f.sortedByDescending { it.added }
                // 発売年: 設定の古い順・新しい順(年の無いアルバムは最後。本家と同じ)
                3 -> f.sortedWith(com.uyatame.ucrt.library.albumYearOrder(app.prefs.sp.getBoolean("albumYearAsc", false)).thenBy { it.artist.lowercase() })
                else -> f.sortedByKey { it.artist.lowercase() + "\u0000" + it.title.lowercase() }
            }.let { if (sortable && rev) it.asReversed() else it }
            val ym = java.text.SimpleDateFormat("yyyy/MM", java.util.Locale.getDefault())
            val labelOf: (LibAlbum) -> String = { a ->
                if (!sortable) initialOf(a.title) else when (sort) {
                    1 -> initialOf(a.title)
                    2 -> ym.format(java.util.Date(a.added))
                    3 -> a.year.ifEmpty { "?" }
                    else -> initialOf(a.artist)
                }
            }
            setup(pageTop(act, title, subtitle ?: S(R.string.albums_3, shown.size)) { acts ->
                acts.add(iconButton(act, if (listView) Icons.Grid else Icons.ListView, S(if (listView) R.string.grid_view else R.string.list_view)) {
                    app.prefs.set("libraryList", !listView)
                }, w = 48, h = 48)
            })
            val rows = ArrayList<Row>()
            if (shown.isEmpty() && qf < 0) {
                rows.add(StaticRow(emptyState(act, Icons.Album, S(R.string.no_albums), "")))
                list.setRows(rows); return
            }
            // 並べ替え・絞り込み・再生
            val ctl = vbox(act)
            ctl.setPadding(dp(16), 0, dp(16), dp(8))
            if (sortable) {
                ctl.add(chipRow(act, listOf(S(R.string.artist), S(R.string.album), S(R.string.date_added), S(R.string.year)).mapIndexed { i, l ->
                    chip(act, sortLabel(l, sort == i, rev), sort == i) { sortTap(key, i); toTopAfterRefresh() }
                }), b = 4)
            }
            ctl.add(chipRow(act, listOf(chip(act, S(R.string.all), qf < 0) { qf = -1; qd = ""; refresh(-1) }) +
                QualityClass.entries.map { q -> chip(act, Quality.label(q), qf == q.ordinal) { qf = q.ordinal; qd = ""; refresh(-1) } }), b = 4)
            if (details.size > 1) {
                ctl.add(chipRow(act, listOf(chip(act, S(R.string.all), qd.isEmpty()) { qd = ""; refresh(-1) }) +
                    details.map { (d, n) -> chip(act, "$d ($n)", qd == d) { qd = if (qd == d) "" else d; refresh(-1) } }), b = 4)
            }
            // 年・フォルダのページは、最後まで再生したら次の年・フォルダへ進めるように、どのリストかを覚えておく
            val src = when {
                key.startsWith("year:") -> ListQueue.Src(ListQueue.YEAR, key.removePrefix("year:"))
                key.startsWith("folder:") -> ListQueue.Src(ListQueue.FOLDER, key.removePrefix("folder:"))
                else -> null
            }
            ctl.add(playShuffle(act, { Actions.playTracks(shown.flatMap { it.tracks }, 0, source = src) }, { Actions.playTracks(shown.flatMap { it.tracks }, 0, true, src) }), t = 4)
            rows.add(StaticRow(ctl, shown.firstOrNull()?.let(labelOf).orEmpty()))
            if (listView) {
                shown.forEach { a -> rows.add(AlbumRowItem(act, a, subOf?.invoke(a), labelOf(a)).also { }) }
            } else {
                rows.addAll(tileRows(act, shown, labelOf, subOf))
            }
            list.pad(if (listView) dp(12) else 0, 0, if (listView) dp(24) else 0, dp(24))
            list.setRows(rows)
            updateSelectionBar()
        }
    }

    // ---------------- アーティスト ----------------

    class ArtistsPage(act: LegacyActivity) : ListBased(act, fast = true) {
        init { refresh(-1) }

        override fun refresh(m: Int) {
            if (m == Bus.PLAYER) return
            val (sort, rev) = sortGet("artists")
            // 0 = 名前、1 = アルバムの数(多い順)。選んでいるチップをもう一度押すと逆の順
            val all = app.lib.albums.groupBy { it.artist }.map { (n, l) -> Triple(n, l, l.sumOf { it.tracks.size }) }.sortedByKey { it.first.lowercase() }
                .let { l -> if (sort == 1) l.sortedByDescending { it.second.size } else l }
                .let { if (rev) it.asReversed() else it }
            // お気に入りのアーティストだけを出す(本家と同じ)
            val artists = if (artistsFavOnly) all.filter { app.store.isFavArtist(it.first) } else all
            setup(pageTop(act, tileLabel("artists"), S(R.string.artists_2, artists.size)) { acts ->
                acts.add(chip(act, S(R.string.fav_artists_only), artistsFavOnly) { artistsFavOnly = !artistsFavOnly; refresh(-1) }, w = WRAP, r = 8)
            })
            list.pad(dp(12), 0, dp(24), dp(24))
            val ctl = chipRow(act, listOf(S(R.string.name), S(R.string.artist_sort_albums)).mapIndexed { i, l ->
                chip(act, sortLabel(l, sort == i, rev), sort == i) { sortTap("artists", i); toTopAfterRefresh() }
            })
            ctl.setPadding(dp(8), 0, 0, dp(8))
            val lab: (Triple<String, List<LibAlbum>, Int>) -> String = { if (sort == 1) it.second.size.toString() else initialOf(it.first) }
            // お気に入りだけに絞って 0 件のときは、その場で絞り込みを外せるようにする(本家と同じ)
            val none = if (artists.isEmpty() && artistsFavOnly) {
                val c = vbox(act)
                c.setPadding(dp(16), dp(8), dp(16), dp(8))
                c.add(text(act, S(R.string.no_favorite_artists_yet), Type.BodyMedium, Pal.onSurfaceVariant, lines = 0))
                c.add(button(act, S(R.string.clear_filter), Btn.Text) { artistsFavOnly = false; refresh(-1) }, w = WRAP, t = 4)
                listOf<Row>(StaticRow(c))
            } else emptyList()
            list.setRows(listOf<Row>(StaticRow(ctl, artists.firstOrNull()?.let(lab).orEmpty())) + none + artists.map { e ->
                val (name, albums, n) = e
                val a = albums.first()
                GroupRowItem(name, S(R.string.albums_songs, albums.size, n), Lead.Art(Actions.albumArt(a), 24f), lab(e)) {
                    act.libPush("artist:$name")
                }
            })
        }
    }

    class ArtistPage(act: LegacyActivity, private val name: String) : ListBased(act) {
        init { refresh(-1) }

        override fun refresh(m: Int) {
            if (m == Bus.PLAYER) return
            val albums = app.lib.albums
            // 発売年の並びは設定どおり(古い順・新しい順。年の無いアルバムは最後。本家と同じ)
            val main = albums.filter { it.artist == name }.sortedWith(com.uyatame.ucrt.library.albumYearOrder(app.prefs.sp.getBoolean("albumYearAsc", false)))
            val guest = albums.filter { a -> a.artist != name && a.tracks.any { it.artist == name } }
            val tracks = main.flatMap { it.tracks } + guest.flatMap { a -> a.tracks.filter { it.artist == name } }
            setup(pageTop(act, name) { acts ->
                // アーティストをお気に入りに(本家と同じ)
                val fav = app.store.isFavArtist(name)
                acts.add(iconButton(act, if (fav) Icons.Favorite else Icons.FavoriteBorder,
                    S(if (fav) R.string.remove_from_favorites else R.string.add_to_favorites), if (fav) Pal.primary else Pal.onSurfaceVariant) {
                    app.store.toggleFavArtist(name); refresh(-1)
                }, w = 48, h = 48)
            })
            val rows = ArrayList<Row>()
            val head = hbox(act)
            head.setPadding(dp(16), 0, dp(16), dp(16))
            val lead = FrameLayout(act)
            GroupRowItem.leadView(act, Lead.Initial(name, 64), lead)
            head.add(lead, w = 64, h = 64, r = 16)
            val c = vbox(act)
            c.add(text(act, name, Type.HeadlineSmall, Pal.onSurface, lines = 2))
            c.add(text(act, S(R.string.albums_4, main.size + guest.size) + countText(tracks), Type.BodySmall, Pal.onSurfaceVariant))
            val src = ListQueue.Src(ListQueue.ARTIST, name)
            c.add(playShuffle(act, { Actions.playTracks(tracks, 0, source = src) }, { Actions.playTracks(tracks, 0, true, src) }), t = 8)
            head.add(c, w = 0, weight = 1f)
            rows.add(StaticRow(head))
            rows.addAll(tileRows(act, main, subOf = { it.year.ifEmpty { it.artist } }))
            if (guest.isNotEmpty()) {
                val h = FrameLayout(act); h.setPadding(dp(16), 0, dp(16), 0); h.add(headingView(act, S(R.string.appears_on), padStart = 0), h = WRAP)
                rows.add(StaticRow(h))
                rows.addAll(tileRows(act, guest))
            }
            list.setRows(rows)
        }
    }

    // ---------------- 曲 ----------------

    class SongsPage(act: LegacyActivity) : ListBased(act, fast = true) {
        private val sort: Int get() = sortGet("songs").first
        private val rev: Boolean get() = sortGet("songs").second
        // 並べた結果(ライブラリ・並べ替え・向きが同じなら使い回す。再生・一時停止のたびに全曲を並べ直さない)
        private var cacheFor: Triple<List<LibAlbum>, Int, Boolean>? = null
        private var cached: List<LibTrack> = emptyList()
        init { refresh(-1) }

        override fun refresh(m: Int) {
            val albums = app.lib.albums
            val ck = Triple(albums, sort, rev)
            val c = cacheFor
            val all = if (c != null && c.first === albums && c.second == sort && c.third == rev) cached else {
                val t = albums.flatMap { it.tracks }
                // 小文字にした鍵は曲ごとに 1 度だけ作る(並べ替えは安定なので、同じ鍵の曲は元の順のまま)
                when (sort) {
                    1 -> t.sortedWith(compareBy({ it.disc }, { it.track })).sortedByKey { it.artist.lowercase() + "\u0000" + it.album.lowercase() }
                    2 -> t.sortedWith(compareBy({ it.disc }, { it.track })).sortedByKey { it.album.lowercase() }
                    3 -> t.sortedByDescending { it.modified }
                    else -> t.sortedByKey { it.title.lowercase() }
                }.let { if (rev) it.asReversed() else it }.also { cached = it; cacheFor = ck }
            }
            val ym = java.text.SimpleDateFormat("yyyy/MM", java.util.Locale.getDefault())
            val lab: (LibTrack) -> String = { x ->
                when (sort) {
                    1 -> initialOf(x.artist)
                    2 -> initialOf(x.album)
                    3 -> ym.format(java.util.Date(x.modified))
                    else -> initialOf(x.title)
                }
            }
            act.selectionPool = all
            setup(pageTop(act, tileLabel("songs"), countText(all)) { acts -> acts.add(selectButton(act), w = 48, h = 48) })
            val rows = ArrayList<Row>()
            val ctl = vbox(act)
            ctl.setPadding(dp(8), 0, 0, dp(8))
            ctl.add(chipRow(act, listOf(S(R.string.title_2), S(R.string.artist), S(R.string.album_2), S(R.string.date_added)).mapIndexed { i, l ->
                chip(act, sortLabel(l, sort == i, rev), sort == i) { sortTap("songs", i); toTopAfterRefresh() }
            }), b = 4)
            ctl.add(playShuffle(act, { Actions.playTracks(all, 0) }, { Actions.playTracks(all, 0, true) }))
            rows.add(StaticRow(ctl, all.firstOrNull()?.let(lab).orEmpty()))
            all.forEachIndexed { i, x ->
                rows.add(TrackRowItem(act, x, { Actions.playTracks(all, i) }, sub = x.artist + S(R.string.separator) + x.album, label = lab(x)))
            }
            list.pad(dp(8), 0, dp(24), dp(24))
            list.setRows(rows)
            updateSelectionBar()
        }
    }

    /** 選ぶモードを始めるボタン */
    fun selectButton(act: LegacyActivity): View = iconButton(act, Icons.CheckCircle, S(R.string.select_songs)) { act.startSelection(null) }

    /** 曲の一覧(アルバムごとに見出しを付ける。本家の GroupedTracks) */
    class GroupedPage(act: LegacyActivity, private val title: String, private val src: ListQueue.Src? = null, private val source: () -> List<LibTrack>) : ListBased(act) {
        init { refresh(-1) }

        override fun refresh(m: Int) {
            val tracks = source()
            val lib = app.lib
            val groups = tracks.groupBy { lib.albumKeyOf(it.uri) ?: it.album }.toList()
            val flat = groups.flatMap { it.second }
            act.selectionPool = flat
            setup(pageTop(act, title, countText(tracks)) { acts -> acts.add(selectButton(act), w = 48, h = 48) })
            val rows = ArrayList<Row>()
            val ctl = FrameLayout(act)
            ctl.setPadding(dp(8), 0, 0, dp(8))
            ctl.add(playShuffle(act, { Actions.playTracks(flat, 0, source = src) }, { Actions.playTracks(flat, 0, true, src) }), w = WRAP)
            rows.add(StaticRow(ctl))
            for ((k, l) in groups) {
                val first = l.first()
                val h = hbox(act)
                h.setPadding(dp(8), dp(8), dp(8), dp(8))
                val art = ArtView(act, 6f)
                art.enabledArt = app.prefs.listArt
                h.add(art, w = 40, h = 40, r = 12)
                art.bind(ArtRef(lib.albumKeyOf(first.uri) ?: first.uri, first.uri, first.coverUri), dp(40))
                val c = vbox(act)
                c.add(text(act, first.album, Type.TitleSmall))
                c.add(text(act, artistOf(first), Type.BodySmall, Pal.onSurfaceVariant))
                h.add(c, w = 0, weight = 1f)
                h.tap(12f) { lib.albumKeyOf(first.uri)?.let { act.libPush("album:$it") } }
                rows.add(StaticRow(h))
                l.forEach { x -> rows.add(TrackRowItem(act, x, { Actions.playTracks(flat, flat.indexOf(x), source = src) }, number = if (x.track > 0) "${x.track}" else "", showArt = false)) }
            }
            list.pad(dp(8), 0, dp(8), dp(24))
            list.setRows(rows)
            updateSelectionBar()
        }
    }

    class GenresPage(act: LegacyActivity) : ListBased(act) {
        init { refresh(-1) }

        override fun refresh(m: Int) {
            if (m == Bus.PLAYER) return
            // 0 = 名前、1 = アルバムの数(多い順)。選んでいるチップをもう一度押すと逆の順(本家と同じ)
            val (sort, rev) = sortGet("genres")
            val genres = com.uyatame.ucrt.library.sortGenres(com.uyatame.ucrt.library.genreRows(app.lib.albums), sort, rev)
            setup(pageTop(act, tileLabel("genres"), S(R.string.genres_2, genres.count { it.first.isNotEmpty() })) { acts ->
                // ジャンルを選んでプレイリストを作る(本家と同じ)
                acts.add(iconButton(act, Icons.PlaylistAdd, S(R.string.genre_playlist)) { Actions.genrePlaylistDialog(act, genres) }, w = 48, h = 48)
            })
            list.pad(dp(12), 0, dp(12), dp(24))
            val ctl = chipRow(act, listOf(S(R.string.name), S(R.string.artist_sort_albums)).mapIndexed { i, l ->
                chip(act, sortLabel(l, sort == i, rev), sort == i) { sortTap("genres", i); toTopAfterRefresh() }
            })
            ctl.setPadding(dp(8), 0, 0, dp(8))
            list.setRows(listOf<Row>(StaticRow(ctl)) + genres.map { (g, n, al) ->
                GroupRowItem(g.ifEmpty { S(R.string.unknown_genre) }, S(R.string.albums_songs, al, n), Lead.Round(Icons.Genre)) { act.libPush("genre:$g") }
            })
        }
    }

    class YearsPage(act: LegacyActivity) : ListBased(act) {
        init { refresh(-1) }

        override fun refresh(m: Int) {
            if (m == Bus.PLAYER) return
            // 古い順・新しい順(右上のチップで切り替え。本家と同じ設定)
            val asc = app.prefs.sp.getBoolean("albumYearAsc", false)
            val years = app.lib.albums.groupBy { it.year }.map { (y, l) -> Triple(y, l.size, l.sumOf { it.tracks.size }) }
                .sortedWith(
                    compareBy<Triple<String, Int, Int>> { it.first.isEmpty() }
                        .then(if (asc) compareBy { it.first } else compareByDescending { it.first }),
                )
            setup(pageTop(act, tileLabel("years")) { acts ->
                acts.add(chip(act, sortLabel(S(if (asc) R.string.year_old_first else R.string.year_new_first), true, asc), true) {
                    app.prefs.set("albumYearAsc", !asc)
                    toTopAfterRefresh()
                }, w = WRAP, r = 8)
            })
            list.pad(dp(12), 0, dp(12), dp(24))
            list.setRows(years.map { (y, n, t) ->
                GroupRowItem(y.ifEmpty { S(R.string.unknown_year) }, S(R.string.albums_songs, n, t), Lead.Round(Icons.DateRange)) { act.libPush("year:$y") }
            })
        }
    }

    // ---------------- フォルダ ----------------

    class FolderNode(val path: String, val name: String) {
        val children = java.util.TreeMap<String, FolderNode>(String.CASE_INSENSITIVE_ORDER)
        val albums = ArrayList<LibAlbum>()
        val albumKeys = HashSet<String>()
        val albumCount: Int get() = albumKeys.size
        var trackCount = 0
    }

    private var treeFor: List<LibAlbum>? = null
    private var treeCache: FolderNode? = null

    fun folderTree(albums: List<LibAlbum>): FolderNode {
        treeCache?.let { if (treeFor === albums) return it }
        val root = FolderNode("", "")
        for (a in albums) {
            for ((folder, tracks) in a.tracks.groupBy { Lib.trackFolder(it) }) {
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
        fun sortAlbums(n: FolderNode) {
            n.albums.sortBy { folderName(it).lowercase() }
            n.children.values.forEach { sortAlbums(it) }
        }
        sortAlbums(root)
        treeFor = albums
        treeCache = root
        return root
    }

    /** フォルダの中(エクスプローラーのように潜っていく。本家の FolderBrowsePage) */
    class FolderBrowsePage(act: LegacyActivity, private val path: String) : ListBased(act) {
        init { refresh(-1) }

        override fun refresh(m: Int) {
            if (m == Bus.PLAYER) return
            var node: FolderNode? = folderTree(app.lib.albums)
            for (p in path.split('/').filter { it.isNotEmpty() }) node = node?.children?.get(p)
            val parts = path.split('/').filter { it.isNotEmpty() }
            val top = vbox(act)
            top.add(pageTop(act, parts.lastOrNull() ?: "/", node?.let { S(R.string.albums_songs, it.albumCount, it.trackCount) }) { acts ->
                acts.add(iconButton(act, Icons.ListView, S(R.string.show_all_albums_in_this)) { act.libPush("folder:$path") }, w = 48, h = 48)
            })
            // 今いる場所(パンくず)。タップでその階層へ
            val crumbs = hbox(act)
            parts.forEachIndexed { i, p ->
                if (i > 0) crumbs.add(icon(act, Icons.ArrowRight, Glass.sub, 16), w = 16, h = 16)
                val target = parts.take(i + 1).joinToString("/")
                val t = text(act, p, Type.LabelLarge, if (i == parts.lastIndex) Pal.onSurface else crumbColor())
                t.setPadding(dp(6), dp(4), dp(6), dp(4))
                if (i < parts.lastIndex) t.tap(6f) { act.libReplaceTop("dir:$target") }
                crumbs.add(t, w = WRAP)
            }
            val sc = HorizontalScrollView(act)
            sc.isHorizontalScrollBarEnabled = false
            sc.addView(crumbs)
            top.add(sc, l = 12, r = 12, b = 2)
            setup(top)
            val n = node
            if (n == null) {
                list.setRows(listOf(StaticRow(emptyState(act, Icons.Folder, S(R.string.folder_not_found), ""))))
                return
            }
            val rows = ArrayList<Row>()
            // このフォルダ(子フォルダも含む)の曲を、フォルダ・曲順に並べて再生する(本家と同じ)
            val all = folderTracks(n)
            if (all.isNotEmpty()) {
                val c = FrameLayout(act); c.setPadding(dp(4), dp(4), 0, dp(8))
                val src = ListQueue.Src(ListQueue.FOLDER, path)
                c.add(playShuffle(act, { Actions.playTracks(all, 0, source = src) }, { Actions.playTracks(all, 0, true, src) }), w = WRAP)
                rows.add(StaticRow(c))
            }
            n.children.values.forEach { c ->
                rows.add(GroupRowItem(c.name, S(R.string.albums_songs, c.albumCount, c.trackCount), Lead.Round(Icons.Folder)) { act.libPush("dir:" + c.path) })
            }
            n.albums.forEach { a -> rows.add(AlbumRowItem(act, a)) }
            list.pad(dp(12), 0, dp(12), dp(24))
            list.setRows(rows)
        }
    }

    /** フォルダの曲(このフォルダのアルバムの曲のあとに、子フォルダの曲を名前順に) */
    fun folderTracks(n: FolderNode): List<LibTrack> =
        n.albums.flatMap { it.tracks } + n.children.values.sortedBy { it.name.lowercase() }.flatMap { folderTracks(it) }

    /** 開いているフォルダ(フォルダ別のページ。戻ってきたときも同じように開いておく) */
    private val openFolders = HashSet<String>()
    private var openInit = false

    /** フォルダ別: フォルダの階層をたどって開いていく(本家の FoldersPage) */
    class FoldersPage(act: LegacyActivity) : ListBased(act) {
        init { refresh(-1) }

        override fun refresh(m: Int) {
            if (m == Bus.PLAYER) return
            val tree = folderTree(app.lib.albums)
            if (!openInit) {
                openInit = true
                if (tree.children.size == 1) openFolders.add(tree.children.values.first().path)
            }
            setup(pageTop(act, tileLabel("folders")) { acts ->
                // 見せ方の切り替え(エクスプローラーのように、フォルダとファイルを並べる)
                acts.add(iconButton(act, Icons.Folder, S(R.string.folder_view_files)) { app.prefs.set("folderView", 1); act.libReplaceTop("cat:folders") }, w = 48, h = 48)
            })
            val rows = ArrayList<Row>()
            fun walk(n: FolderNode, depth: Int) {
                for (c in n.children.values) {
                    val open = c.path in openFolders
                    rows.add(FolderRow(act, c, depth, open) {
                        if (open) openFolders.remove(c.path) else openFolders.add(c.path)
                        refresh(-1)
                    })
                    if (open) walk(c, depth + 1)
                }
                for (a in n.albums) rows.add(AlbumRowItem(act, a, indentDp = indentOf(act, depth + 1)))
            }
            walk(tree, 0)
            list.pad(dp(8), 0, dp(12), dp(24))
            list.setRows(rows)
        }
    }

    private class FolderRow(val act: LegacyActivity, val f: FolderNode, val depth: Int, val open: Boolean, val onToggle: () -> Unit) : Row(FOLDER) {
        override fun create(ctx: android.content.Context): View = hbox(ctx)
        override fun bind(v: View) {
            val r = v as LinearLayout
            r.removeAllViews()
            r.setPadding(dp(indentOf(act, depth)), dp(4), 0, dp(4))
            r.add(icon(act, if (open) Icons.ArrowDown else Icons.ArrowRight, Pal.onSurfaceVariant, 24).also {
                it.contentDescription = S(if (open) R.string.collapse else R.string.expand)
            }, w = 24, h = 24, r = 4)
            val lead = FrameLayout(act)
            GroupRowItem.leadView(act, Lead.Round(Icons.Folder, 40), lead)
            r.add(lead, w = 40, h = 40, r = 12)
            val c = vbox(act)
            c.add(text(act, f.name, Type.BodyLarge))
            c.add(text(act, S(R.string.albums_songs, f.albumCount, f.trackCount), Type.BodySmall, Pal.onSurfaceVariant))
            r.add(c, w = 0, weight = 1f)
            r.add(iconButton(act, Icons.Grid, S(R.string.open_folder)) { act.libPush("dir:" + f.path) }, w = 48, h = 48)
            r.tap(12f) { onToggle() }
        }
    }

    // ---------------- お気に入り・音質チェック・履歴・よく聴く曲 ----------------

    private var favTab = 0
    /** アーティストの一覧で、お気に入りだけを出すか */
    private var artistsFavOnly = false

    class FavoritesPage(act: LegacyActivity) : ListBased(act) {
        init { refresh(-1) }

        override fun refresh(m: Int) {
            val lib = app.lib
            val map = lib.trackMap
            // 並べ替え(本家と同じ。追加した順・曲名・アーティスト・アルバム(アルバムは年))
            val sort = app.prefs.sp.getInt("favSort", 0)
            val rev = sortGet("fav").second
            val songs = app.store.favTracks.mapNotNull { map[it] }.let { l ->
                when (sort) {
                    1 -> l.sortedBy { it.title.lowercase() }
                    2 -> l.sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.disc }, { it.track }))
                    3 -> l.sortedWith(compareBy({ it.album.lowercase() }, { it.disc }, { it.track }))
                    else -> l
                }.let { if (rev) it.asReversed() else it }
            }
            val albums = app.store.favAlbums.mapNotNull { lib.albumByKey(it) }.let { l ->
                when (sort) {
                    1 -> l.sortedBy { it.title.lowercase() }
                    2 -> l.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
                    3 -> l.sortedWith(com.uyatame.ucrt.library.albumYearOrder(app.prefs.sp.getBoolean("albumYearAsc", false)).thenBy { it.title.lowercase() })
                    else -> l
                }.let { if (rev) it.asReversed() else it }
            }
            // お気に入りのアーティスト(ライブラリにいるアーティストだけ。追加した順)
            val byArtist = lib.albums.groupBy { it.artist }
            val favArtists = app.store.favArtists.mapNotNull { n -> byArtist[n]?.let { l -> Triple(n, l, l.sumOf { it.tracks.size }) } }
            val top = vbox(act)
            top.add(pageTop(act, tileLabel("favorites")))
            top.add(chipRow(act, listOf(
                chip(act, S(R.string.songs_2, songs.size), favTab == 0) { favTab = 0; refresh(-1) },
                chip(act, S(R.string.albums_2, albums.size), favTab == 1) { favTab = 1; refresh(-1) },
                chip(act, S(R.string.fav_artists_chip, favArtists.size), favTab == 2) { favTab = 2; refresh(-1) },
            )), l = 16, r = 16)
            val sortNames = listOf(
                S(R.string.fav_sort_added), S(R.string.fav_sort_title), S(R.string.fav_sort_artist),
                if (favTab == 0) S(R.string.fav_sort_album) else S(R.string.fav_sort_year),
            )
            if (favTab != 2) top.add(chipRow(act, sortNames.mapIndexed { i, n ->
                chip(act, sortLabel(n, sort == i, rev), sort == i) {
                    if (sort == i) app.prefs.set("listSorts", com.uyatame.ucrt.library.ListSorts.put(sorts(), "fav", 0, !rev))
                    else { app.prefs.sp.edit().putString("listSorts", com.uyatame.ucrt.library.ListSorts.put(sorts(), "fav", 0, false)).apply(); app.prefs.set("favSort", i) }
                    toTopAfterRefresh()
                }
            }), l = 16, r = 16, t = 6)
            setup(top)
            val rows = ArrayList<Row>()
            if (favTab == 0) {
                if (songs.isEmpty()) {
                    rows.add(StaticRow(emptyState(act, Icons.FavoriteBorder, S(R.string.no_favorite_songs_yet), S(R.string.add_songs_with_heart_button))))
                } else {
                    val c = FrameLayout(act); c.setPadding(dp(8), dp(8), 0, dp(8))
                    c.add(playShuffle(act, { Actions.playTracks(songs, 0) }, { Actions.playTracks(songs, 0, true) }), w = WRAP)
                    rows.add(StaticRow(c))
                    songs.forEachIndexed { i, t -> rows.add(TrackRowItem(act, t, { Actions.playTracks(songs, i) })) }
                }
                list.pad(dp(8), 0, dp(8), dp(24))
            } else if (favTab == 1) {
                if (albums.isEmpty()) {
                    rows.add(StaticRow(emptyState(act, Icons.FavoriteBorder, S(R.string.no_favorite_albums_yet), S(R.string.add_albums_with_heart_button))))
                } else {
                    // お気に入りのアルバムの曲を、まとめて再生・シャッフル再生する
                    val all = albums.flatMap { it.tracks }
                    val c = FrameLayout(act); c.setPadding(dp(16), dp(8), 0, dp(8))
                    c.add(playShuffle(act, { Actions.playTracks(all, 0) }, { Actions.playTracks(all, 0, true) }), w = WRAP)
                    rows.add(StaticRow(c))
                    rows.addAll(tileRows(act, albums))
                }
                list.pad(0, 0, 0, dp(24))
            } else {
                if (favArtists.isEmpty()) {
                    rows.add(StaticRow(emptyState(act, Icons.FavoriteBorder, S(R.string.no_favorite_artists_yet), S(R.string.add_artists_with_heart_button))))
                } else {
                    // お気に入りのアーティストの曲を、まとめて再生・シャッフル再生する
                    val all = favArtists.flatMap { ListQueue.artistTracks(it.first) }
                    val c = FrameLayout(act); c.setPadding(dp(8), dp(8), 0, dp(8))
                    c.add(playShuffle(act, { Actions.playTracks(all, 0) }, { Actions.playTracks(all, 0, true) }), w = WRAP)
                    rows.add(StaticRow(c))
                    for ((name, albs, n) in favArtists) {
                        val a = albs.first()
                        rows.add(GroupRowItem(name, S(R.string.albums_songs, albs.size, n), Lead.Art(Actions.albumArt(a), 24f), initialOf(name)) {
                            act.libPush("artist:$name")
                        })
                    }
                }
                list.pad(dp(12), 0, dp(12), dp(24))
            }
            list.setRows(rows)
        }
    }

    class CheckPage(act: LegacyActivity) : ListBased(act) {
        init { refresh(-1) }

        override fun refresh(m: Int) {
            val map = app.lib.trackMap
            val songs = app.store.checkTracks.mapNotNull { map[it] }
            setup(pageTop(act, tileLabel("check"), S(R.string.sound_check_desc)) { acts ->
                // 並べ替え(名前順・アーティスト順。並びは保存され、そのあと右のつまみを掴んで自由に動かせる)
                if (songs.size > 1) {
                    var sortBtn: View? = null
                    sortBtn = text(act, S(R.string.check_sort), Type.LabelLarge, Pal.primary).also { b ->
                        b.setPadding(dp(12), dp(12), dp(12), dp(12))
                        b.tap(if (Glass.on) 22f else 12f, if (Glass.on) Glass.pane(radiusDp = 22f) else null) {
                            Menu(sortBtn!!)
                                .item(S(R.string.fav_sort_title)) { app.store.sortCheck { u -> map[u]?.title?.lowercase() ?: "" } }
                                .item(S(R.string.fav_sort_artist)) { app.store.sortCheck { u -> map[u]?.let { (it.artist + "\u0000" + it.title).lowercase() } ?: "" } }
                                .show()
                        }
                    }
                    acts.add(sortBtn, w = WRAP)
                }
                if (songs.isNotEmpty()) acts.add(iconButton(act, Icons.Delete, S(R.string.clear_sound_check_title)) {
                    val d = UDialog(act).title(S(R.string.clear_sound_check_title)).message(S(R.string.clear_sound_check_body))
                    d.button(S(R.string.cancel)) { d.dismiss() }
                    d.button(S(R.string.clear)) { Actions.setCheck(act, songs, false); d.dismiss() }
                    d.show()
                }, w = 48, h = 48)
            })
            val rows = ArrayList<Row>()
            if (songs.isEmpty()) {
                rows.add(StaticRow(emptyState(act, Icons.Headphones, S(R.string.no_sound_check_songs_yet), S(R.string.add_sound_check_hint))))
            } else {
                val c = FrameLayout(act); c.setPadding(dp(8), dp(8), 0, dp(8))
                c.add(playShuffle(act, { Actions.playTracks(songs, 0) }, { Actions.playTracks(songs, 0, true) }), w = WRAP)
                rows.add(StaticRow(c))
                songs.forEachIndexed { i, t ->
                    rows.add(TrackRowItem(act, t, { Actions.playTracks(songs, i) }, handle = { h ->
                        Drag.attach(list.list, h, i + 1) { from, to ->
                            val now = app.store.checkTracks
                            val m2 = app.lib.trackMap
                            val pos = now.indices.filter { m2[now[it]] != null }
                            val a = pos.getOrNull(from - 1)
                            val b = pos.getOrNull(to - 1)
                            if (a != null && b != null) app.store.moveCheck(a, b)
                        }
                    }))
                }
            }
            list.pad(dp(8), 0, dp(8), dp(24))
            list.setRows(rows)
        }
    }

    class HistoryPage(act: LegacyActivity) : ListBased(act) {
        init { refresh(-1) }

        override fun refresh(m: Int) {
            val map = app.lib.trackMap
            val items = app.store.history.mapNotNull { h -> map[h.uri]?.let { it to h.time } }
            val tracks = items.map { it.first }
            setup(pageTop(act, tileLabel("history"), S(R.string.songs_4, items.size)) { acts ->
                if (items.isNotEmpty()) acts.add(iconButton(act, Icons.Delete, S(R.string.clear_history)) {
                    val d = UDialog(act).title(S(R.string.clear_play_history)).message(S(R.string.this_resets_recently_played_and))
                    d.button(S(R.string.cancel)) { d.dismiss() }
                    d.button(S(R.string.clear)) { app.store.clearHistory(); d.dismiss() }
                    d.show()
                }, w = 48, h = 48)
            })
            if (items.isEmpty()) {
                list.setRows(listOf(StaticRow(emptyState(act, Icons.History, S(R.string.nothing_played_yet), ""))))
                return
            }
            val now = System.currentTimeMillis()
            list.pad(dp(8), 0, dp(8), dp(24))
            list.setRows(items.mapIndexed { i, (t, time) ->
                TrackRowItem(act, t, { Actions.playTracks(tracks, i) }, sub = t.artist,
                    trailing = android.text.format.DateUtils.getRelativeTimeSpanString(time, now, android.text.format.DateUtils.MINUTE_IN_MILLIS,
                        android.text.format.DateUtils.FORMAT_ABBREV_RELATIVE).toString())
            })
        }
    }

    class TopPage(act: LegacyActivity) : ListBased(act) {
        init { refresh(-1) }

        override fun refresh(m: Int) {
            val map = app.lib.trackMap
            val items = app.store.counts.entries.filter { it.value > 0 }.sortedByDescending { it.value }.mapNotNull { e -> map[e.key]?.let { it to e.value } }.take(100)
            val tracks = items.map { it.first }
            setup(pageTop(act, tileLabel("top")))
            if (items.isEmpty()) {
                list.setRows(listOf(StaticRow(emptyState(act, Icons.Trending, S(R.string.nothing_played_yet), ""))))
                return
            }
            val rows = ArrayList<Row>()
            val c = FrameLayout(act); c.setPadding(dp(8), 0, 0, dp(8))
            c.add(playShuffle(act, { Actions.playTracks(tracks, 0) }, { Actions.playTracks(tracks, 0, true) }), w = WRAP)
            rows.add(StaticRow(c))
            items.forEachIndexed { i, (t, n) -> rows.add(TrackRowItem(act, t, { Actions.playTracks(tracks, i) }, number = "${i + 1}", showArt = true, trailing = S(R.string.label, n))) }
            list.pad(dp(8), 0, dp(8), dp(24))
            list.setRows(rows)
        }
    }

    // ---------------- プレイリスト ----------------

    class PlaylistsPage(act: LegacyActivity) : ListBased(act) {
        init {
            // スマートプレイリストの曲の数を、今の記録に合わせておく
            Actions.refreshSmart()
            refresh(-1)
        }

        override fun refresh(m: Int) {
            val map = app.lib.trackMap
            val create = { Actions.nameDialog(act, S(R.string.new_playlist), "") { Actions.createPlaylist(act, it, emptyList()) } }
            setup(pageTop(act, tileLabel("playlists")) { acts ->
                // ほかのアプリのプレイリスト(M3U など)を読み込む
                acts.add(iconButton(act, Icons.Download, S(R.string.playlist_import)) { act.pickFiles("*/*", true) { PlaylistIO.import(act, it) } }, w = 48, h = 48)
                // 条件で曲が自動で入るプレイリスト(本家と同じ)
                if (app.lib.albums.isNotEmpty()) {
                    // おすすめのプレイリスト(本家と同じ)
                    acts.add(iconButton(act, Icons.Star, S(R.string.rec_make)) { Actions.recommendDialog(act) }, w = 48, h = 48)
                    acts.add(iconButton(act, Icons.Tune, S(R.string.smart_playlist)) { Actions.smartDialog(act, null, null) }, w = 48, h = 48)
                }
                acts.add(iconButton(act, Icons.Add, S(R.string.new_playlist)) { create() }, w = 48, h = 48)
            })
            val pls = app.store.playlists
            if (pls.isEmpty()) {
                list.setRows(listOf(StaticRow(emptyState(act, Icons.Queue, S(R.string.no_playlists_yet), S(R.string.create_one_from_song_or), S(R.string.new_playlist)) { create() })))
                return
            }
            list.pad(dp(12), 0, dp(12), dp(24))
            // 並べ替え(0 = 追加した順、1 = 名前)。選んでいるチップをもう一度押すと逆の順(本家と同じ)
            val (sort, rev) = sortGet("playlists")
            val shown = (if (sort == 1) pls.sortedByKey { it.name.lowercase() } else pls).let { if (rev) it.asReversed() else it }
            val ctl = chipRow(act, listOf(S(R.string.fav_sort_added), S(R.string.name)).mapIndexed { i, l ->
                chip(act, sortLabel(l, sort == i, rev), sort == i) { sortTap("playlists", i); toTopAfterRefresh() }
            })
            ctl.setPadding(dp(8), 0, 0, dp(8))
            list.setRows(listOf<Row>(StaticRow(ctl)) + shown.map { p ->
                val ts = p.uris.mapNotNull { map[it] }
                val first = ts.firstOrNull()
                val lead = if (first != null) Lead.Art(ArtRef(app.lib.albumKeyOf(first.uri) ?: first.uri, first.uri, first.coverUri), 8f) else Lead.Round(Icons.Queue)
                GroupRowItem(p.name, countText(ts), lead) { act.libPush("playlist:" + p.id) }
            })
        }
    }

    class PlaylistPage(act: LegacyActivity, private val id: String) : ListBased(act) {
        /** 「選んで並べ替え」で選んでいる曲(プレイリストの中の位置。null なら選ぶモードではない) */
        private var picked: MutableSet<Int>? = null
        private var pickBar: View? = null

        init {
            // スマートプレイリストは、開いたときに今の記録で作り直す(本家と同じ)
            Actions.refreshSmart(id)
            refresh(-1)
        }

        override fun back(): Boolean {
            if (picked == null) return false
            picked = null
            refresh(-1)
            return true
        }

        override fun refresh(m: Int) {
            val p = app.store.playlists.firstOrNull { it.id == id }
            if (p == null) { act.libPop(); return }
            val map = app.lib.trackMap
            val entries = p.uris.mapIndexedNotNull { i, u -> map[u]?.let { i to it } }
            val tracks = entries.map { it.second }
            // スマートプレイリスト: 手で並べ替える・外すことはできない(作り直すと戻るため)。条件を変えるボタンを出す
            val rule = com.uyatame.ucrt.library.SmartRule.fromJson(p.rule)
            if (rule != null) picked = null
            val pk = picked
            setup(pageTop(act, p.name, countText(tracks)) { acts ->
                if (rule != null) {
                    acts.add(iconButton(act, Icons.Tune, S(R.string.smart_edit)) { Actions.smartDialog(act, p.id, rule, p.name) }, w = 48, h = 48)
                    if (tracks.isNotEmpty()) acts.add(iconButton(act, Icons.Upload, S(R.string.playlist_export)) { PlaylistIO.export(act, p.id) }, w = 48, h = 48)
                } else if (tracks.isNotEmpty()) {
                    // いくつかの曲を選んで、まとめて動かす・外す(本家と同じ)
                    acts.add(iconButton(act, Icons.CheckCircle, S(R.string.playlist_arrange), if (pk != null) Pal.primary else Pal.onSurfaceVariant) {
                        picked = if (picked == null) HashSet() else null
                        refresh(-1)
                    }, w = 48, h = 48)
                    acts.add(iconButton(act, Icons.Upload, S(R.string.playlist_export)) { PlaylistIO.export(act, p.id) }, w = 48, h = 48)
                }
                acts.add(iconButton(act, Icons.Edit, S(R.string.rename)) {
                    Actions.nameDialog(act, S(R.string.rename), p.name) { app.store.renamePlaylist(p.id, it) }
                }, w = 48, h = 48)
                acts.add(iconButton(act, Icons.Delete, S(R.string.delete)) {
                    val d = UDialog(act).title(S(R.string.delete_2, p.name)).message(S(R.string.song_files_wont_be_deleted))
                    d.button(S(R.string.cancel)) { d.dismiss() }
                    d.button(S(R.string.delete)) { d.dismiss(); app.store.deletePlaylist(p.id) }
                    d.show()
                }, w = 48, h = 48)
            })
            val rows = ArrayList<Row>()
            if (rule != null) {
                val n = text(act, S(R.string.smart_note), Type.BodySmall, Pal.onSurfaceVariant, lines = 0)
                n.setPadding(dp(12), 0, dp(12), dp(8))
                rows.add(StaticRow(n))
            }
            if (tracks.isEmpty()) {
                val t = text(act, if (rule != null) S(R.string.smart_empty) else S(R.string.use_add_to_playlist_in), Type.BodyMedium, Pal.onSurfaceVariant, lines = 0)
                t.setPadding(dp(16), dp(16), dp(16), dp(16))
                rows.add(StaticRow(t))
            } else if (pk == null) {
                val c = FrameLayout(act); c.setPadding(dp(12), 0, 0, dp(8))
                val src = ListQueue.Src(ListQueue.PLAYLIST, id)
                c.add(playShuffle(act, { Actions.playTracks(tracks, 0, source = src) }, { Actions.playTracks(tracks, 0, true, src) }), w = WRAP)
                rows.add(StaticRow(c))
            }
            entries.forEachIndexed { i, (pos, t) ->
                rows.add(TrackRowItem(act, t, { Actions.playTracks(tracks, i, source = ListQueue.Src(ListQueue.PLAYLIST, id)) }, playlist = if (rule != null) null else p.id to pos, handle = if (rule != null) null else { h ->
                    Drag.attach(list.list, h, i + 1) { from, to ->
                        val now = app.store.playlists.firstOrNull { it.id == id } ?: return@attach
                        val m2 = app.lib.trackMap
                        val posList = now.uris.indices.filter { m2[now.uris[it]] != null }
                        val a = posList.getOrNull(from - 1)
                        val b = posList.getOrNull(to - 1)
                        if (a != null && b != null) app.store.movePlaylistItem(id, a, b)
                    }
                }, pick = pk?.let { pos in it }, onPick = {
                    picked?.let { s2 -> if (!s2.remove(pos)) s2.add(pos) }
                    refresh(-1)
                }))
            }
            list.pad(dp(4), 0, dp(8), dp(if (pk == null) 24 else if (LibraryPages.widthDp(act) < 440) 140 else 96))
            list.setRows(rows)
            // 選んでいる間は、下に動かすボタンの帯を出す
            pickBar?.let { bars.removeView(it) }
            pickBar = null
            if (pk != null) {
                // 狭い画面では、曲数と動かすボタンを 2 段に分ける
                val narrow = LibraryPages.widthDp(act) < 440
                val box = vbox(act)
                box.bgd(rounded(Pal.secondaryContainer, 20f))
                box.setPadding(dp(8), dp(4), dp(8), dp(4))
                val bar = hbox(act, Gravity.CENTER_VERTICAL)
                box.add(bar)
                val moves = if (narrow) box.add(hbox(act, Gravity.CENTER)) else bar
                bar.add(iconButton(act, Icons.Close, S(R.string.cancel), Pal.onSecondaryContainer) { back() }, w = 44, h = 44)
                bar.add(text(act, S(R.string.playlist_picked, pk.size), Type.TitleSmall, Pal.onSecondaryContainer), w = 0, weight = 1f)
                fun move(how: Int) {
                    val cur = picked ?: return
                    if (cur.isEmpty()) return
                    picked = app.store.movePlaylistItems(id, cur, how).toMutableSet()
                    refresh(-1)
                }
                val en = pk.isNotEmpty()
                val c = if (en) Pal.onSecondaryContainer else Pal.alpha(Pal.onSecondaryContainer, 0.4f)
                moves.add(iconButton(act, Icons.ArrowUp, S(R.string.move_up), c) { move(-1) }, w = 44, h = 44)
                moves.add(iconButton(act, Icons.ArrowDown, S(R.string.move_down), c) { move(1) }, w = 44, h = 44)
                moves.add(text(act, S(R.string.move_top), Type.LabelLarge, c).also { it.setPadding(dp(8), dp(10), dp(8), dp(10)); it.tap(8f) { move(-2) } }, w = WRAP)
                moves.add(text(act, S(R.string.move_bottom), Type.LabelLarge, c).also { it.setPadding(dp(8), dp(10), dp(8), dp(10)); it.tap(8f) { move(2) } }, w = WRAP)
                bar.add(iconButton(act, Icons.Delete, S(R.string.remove_from_playlist_short), c) {
                    val cur = picked ?: return@iconButton
                    if (cur.isEmpty()) return@iconButton
                    val before = app.store.playlistUris(id)
                    app.store.removePlaylistItems(id, cur)
                    if (before != null) act.snackAction(S(R.string.removed_from_playlist), S(R.string.undo)) { app.store.restorePlaylist(id, before) }
                    picked = HashSet()
                    refresh(-1)
                }, w = 44, h = 44)
                bars.add(box, h = WRAP, gravity = Gravity.BOTTOM, l = 12, r = 12, b = 12)
                pickBar = box
            }
        }
    }

    // ---------------- 検索 ----------------

    private var lastQuery = ""

    class SearchPage(act: LegacyActivity) : ListBased(act) {
        private val main = android.os.Handler(android.os.Looper.getMainLooper())
        /** 「さらに表示」を押した回数(言葉を変えたら最初に戻す) */
        @Volatile private var more = 1
        @Volatile private var gen = 0
        private var index: Triple<List<Pair<String, String>>, List<Pair<LibAlbum, String>>, List<Pair<LibTrack, String>>>? = null
        private var indexFor: List<LibAlbum>? = null
        private val field = com.uyatame.ucrt.legacy.ui.field(act, lastQuery, S(R.string.songs_albums_artists))
        /** キーボードを出す */
        private val showKeys = Runnable {
            (act.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(field, 0)
        }
        /** いまの言葉で結果が出ていたか(検索を閉じたときに、最近の検索語として覚えるため) */
        private var hadResults = false

        // 最近の検索語(新しい順に 5 件まで。本家と同じ)。検索欄が空のときだけ出し、長押しで消す
        private fun recent(): List<String> = (app.prefs.sp.getString("recentSearches", "") ?: "").split('\n').filter { it.isNotBlank() }
        private fun saveRecent(w: String) {
            val t = w.trim()
            if (t.isNotEmpty()) app.prefs.set("recentSearches", (listOf(t) + recent().filter { it != t }).take(5).joinToString("\n"))
        }

        init {
            val top = hbox(act)
            top.setPadding(dp(4), dp(8), dp(12), 0)
            top.add(iconButton(act, Icons.ArrowBack, S(R.string.back), Pal.onSurface) { act.libPop() }, w = 48, h = 48)
            field.bgd(rounded(Pal.containerHigh, 28f))
            field.setPadding(dp(20), dp(12), dp(20), dp(12))
            top.add(field, w = 0, weight = 1f)
            setup(top)
            field.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { lastQuery = s?.toString().orEmpty(); more = 1; search() }
            })
            // キーボードの「検索」キーで、キーボードを閉じて結果を見えるようにする(本家と同じ)
            field.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            field.setOnEditorActionListener { v, id, _ ->
                if (id == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                    (act.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                        .hideSoftInputFromWindow(v.windowToken, 0)
                    saveRecent(lastQuery)
                    true
                } else false
            }
            field.requestFocus()
            main.postDelayed(showKeys, 200)
            search()
        }

        override val mask = Bus.LIBRARY or Bus.PLAYER

        override fun refresh(m: Int) { if (m and Bus.LIBRARY != 0) { index = null; search() } else list.adapter.notifyDataSetChanged() }

        override fun dispose() {
            // (閉じたあとにキーボードが出たり、探し終えた結果を並べ直したりしないように)
            main.removeCallbacks(showKeys)
            gen++
            (act.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                .hideSoftInputFromWindow(field.windowToken, 0)
            if (hadResults) saveRecent(lastQuery)
        }

        private fun search() {
            val key = norm(lastQuery.trim())
            val my = ++gen
            if (key.isEmpty()) {
                hadResults = false
                val t = text(act, S(R.string.search_ignores_kana_and_character), Type.BodySmall, Pal.onSurfaceVariant, lines = 0)
                t.setPadding(dp(24), dp(24), dp(24), dp(24))
                val rows = arrayListOf<Row>(StaticRow(t))
                val words = recent()
                if (words.isNotEmpty()) {
                    rows.add(StaticRow(headingView(act, S(R.string.search_recent), padStart = 16)))
                    for (w in words) {
                        val r = text(act, w, Type.BodyLarge, Pal.onSurface)
                        r.setPadding(dp(20), dp(12), dp(20), dp(12))
                        r.setOnClickListener { field.setText(w); field.setSelection(w.length) }
                        r.setOnLongClickListener {
                            app.prefs.set("recentSearches", recent().filter { it != w }.joinToString("\n"))
                            search()
                            true
                        }
                        r.contentDescription = w
                        rows.add(StaticRow(r))
                    }
                }
                list.setRows(rows)
                return
            }
            val albums = app.lib.albums
            // 検索は 1 本のスレッドで順に(速く打っても、索引を同時にいくつも作らない)。
            // 順番が来たときにもう次の文字が打たれていれば、その検索は飛ばす
            searchExec.execute {
                if (my != gen) return@execute
                // 打っている間は待ち、入力が 0.15 秒止まってから絞り込む(本家と同じ)
                runCatching { Thread.sleep(150) }
                if (my != gen) return@execute
                // (画面のスレッドが途中で index を消すことがあるので、手元の値で進める)
                var ix = index
                if (indexFor !== albums || ix == null) {
                    ix = Triple(
                        albums.map { it.artist }.distinct().map { it to norm(it) },
                        albums.map { it to (norm(it.title) + "\u0000" + norm(it.artist)) },
                        albums.flatMap { it.tracks }.map { it to (norm(it.title) + "\u0000" + norm(it.artist)) },
                    )
                    index = ix
                    indexFor = albums
                }
                val (ia, ial, isg) = ix
                // 必要な数が見つかったら、そこで探すのをやめる
                val artists = ia.asSequence().filter { it.second.contains(key) }.take(10).map { it.first }.toList()
                // 1 件多く探して、まだ続きがあるかを知る(続きがあれば「さらに表示」を出す。本家と同じ)
                val m = more
                val al = ial.asSequence().filter { it.second.contains(key) }.take(30 * m + 1).map { it.first }.toList()
                val songs = isg.asSequence().filter { it.second.contains(key) }.take(200 * m + 1).map { it.first }.toList()
                main.post { if (my == gen) show(artists, al, songs, m) }
            }
        }

        private fun show(artists: List<String>, alAll: List<LibAlbum>, songsAll: List<LibTrack>, m: Int) {
            hadResults = artists.isNotEmpty() || alAll.isNotEmpty() || songsAll.isNotEmpty()
            val cut = alAll.size > 30 * m || songsAll.size > 200 * m
            val al = alAll.take(30 * m)
            val songs = songsAll.take(200 * m)
            if (artists.isEmpty() && al.isEmpty() && songs.isEmpty()) {
                list.setRows(listOf(StaticRow(emptyState(act, Icons.Search, S(R.string.no_results), ""))))
                return
            }
            val rows = ArrayList<Row>()
            if (artists.isNotEmpty()) {
                rows.add(StaticRow(headingView(act, S(R.string.artists), padStart = 8)))
                artists.forEach { n -> rows.add(GroupRowItem(n, "", Lead.Initial(n)) { act.libPush("artist:$n") }) }
            }
            if (al.isNotEmpty()) {
                rows.add(StaticRow(headingView(act, S(R.string.albums), padStart = 8)))
                al.forEach { a -> rows.add(AlbumRowItem(act, a)) }
            }
            if (songs.isNotEmpty()) {
                rows.add(StaticRow(headingView(act, S(R.string.songs_3), padStart = 8)))
                songs.forEachIndexed { i, t -> rows.add(TrackRowItem(act, t, { Actions.playTracks(songs, i) }, sub = t.artist + S(R.string.separator) + t.album)) }
            }
            if (cut) {
                val b = button(act, S(R.string.search_show_more), Btn.Text) { more++; search() }
                val f = FrameLayout(act)
                f.setPadding(dp(8), dp(4), 0, dp(4))
                f.add(b, w = WRAP, h = WRAP)
                rows.add(StaticRow(f))
            }
            list.pad(dp(8), 0, dp(8), dp(24))
            list.setRows(rows)
        }
    }

    // ---------------- アルバム ----------------

    class AlbumPage(act: LegacyActivity, private val key: String) : ListBased(act) {
        init { refresh(-1) }

        override fun refresh(m: Int) {
            val a = app.lib.albumByKey(key) ?: Edit.renamed(key)?.let { app.lib.albumByKey(it) }
            if (a == null) {
                setup(pageTop(act, ""))
                list.setRows(listOf(StaticRow(emptyState(act, Icons.Album, S(R.string.not_found), S(R.string.library_may_still_be_loading)))))
                return
            }
            act.selectionPool = a.tracks
            val discs = a.tracks.groupBy { it.disc }.toList().sortedBy { it.first }
            val fav = app.store.isFavAlbum(a.key)
            val rows = ArrayList<Row>()
            // 上の帯
            val bar = hbox(act)
            bar.setPadding(dp(4), dp(4), dp(4), dp(4))
            bar.add(iconButton(act, Icons.ArrowBack, S(R.string.back), Pal.onSurface) { act.libPop() }, w = 48, h = 48)
            bar.add(View(act), w = 0, h = 1, weight = 1f)
            if (Edit.saving) {
                bar.add(text(act, S(R.string.saving), Type.LabelLarge), w = WRAP, r = 12)
            } else {
                bar.add(iconButton(act, Icons.Search, S(R.string.get_track_info)) { Edit.lookup(act, a) }, w = 48, h = 48)
                bar.add(iconButton(act, Icons.Edit, S(R.string.edit_track_info)) { Edit.editAlbum(act, a) }, w = 48, h = 48)
                bar.add(iconButton(act, Icons.MoreVert, S(R.string.more_options)) { Actions.albumMenu(act, a) }, w = 48, h = 48)
            }
            // ガラスのときは上に重ねたままにする(一覧と一緒に流さない)
            if (Glass.on) setup(bar) else { setup(null); rows.add(StaticRow(bar)) }
            // ジャケットと曲の情報
            val head = vbox(act, Gravity.CENTER_HORIZONTAL)
            head.setPadding(dp(24), 0, dp(24), 0)
            val art = ArtView(act, 16f)
            // 広い画面・横向きでは、画面の高さの 6 割までにする(曲の一覧が見えるように)
            val hDp = act.resources.displayMetrics.heightPixels / com.uyatame.ucrt.legacy.ui.Ui.density
            val w = minOf(LibraryPages.widthDp(act) * 0.66f, hDp * 0.6f, 400f).toInt().coerceAtLeast(120)
            head.add(art, w = w, h = w)
            art.bind(Actions.albumArt(a), dp(w))
            val t = text(act, a.title, Type.HeadlineSmall, Pal.onSurface, lines = 0)
            t.gravity = Gravity.CENTER
            head.add(t, t = 20)
            val ar = text(act, a.artist, Type.TitleMedium, Pal.primary)
            ar.setPadding(dp(6), dp(2), dp(6), dp(2))
            ar.tap(8f) { act.libPush("artist:" + a.artist) }
            head.add(ar, w = WRAP)
            val line = hbox(act, Gravity.CENTER)
            line.add(com.uyatame.ucrt.legacy.ui.badge(act, Quality.badge(a), Quality.classOf(a) == QualityClass.HiRes), w = WRAP, r = 8)
            line.add(text(act, (if (a.year.isNotEmpty()) a.year + S(R.string.separator) else "") + countText(a.tracks), Type.BodySmall, Pal.onSurfaceVariant), w = WRAP)
            head.add(line, w = WRAP, t = 4)
            val ctl = hbox(act)
            ctl.add(playShuffle(act, { Actions.playAlbum(a, 0) }, { Actions.playAlbum(a, 0, true) }), w = WRAP, r = 4)
            ctl.add(iconButton(act, if (fav) Icons.Favorite else Icons.FavoriteBorder, S(if (fav) R.string.remove_from_favorites else R.string.add_to_favorites),
                if (fav) Pal.primary else Pal.onSurfaceVariant) { Actions.toggleFavAlbum(act, a.key) }, w = 48, h = 48)
            head.add(ctl, w = WRAP, t = 16, b = 16)
            rows.add(StaticRow(head))
            // 曲のアルバムの中での位置(行ごとに全曲を比べて探さない)
            val posOf = HashMap<String, Int>(a.tracks.size * 2).also { m -> a.tracks.forEachIndexed { i, t -> m[t.uri] = i } }
            for ((disc, l) in discs) {
                if (discs.size > 1) {
                    val dt = text(act, "Disc $disc", Type.TitleSmall, Pal.primary).bold()
                    dt.setPadding(dp(24), dp(12), 0, dp(4))
                    rows.add(StaticRow(dt))
                }
                l.forEach { x ->
                    val i = posOf[x.uri] ?: 0
                    rows.add(TrackRowItem(act, x, { Actions.playAlbum(a, i) }, number = if (x.track > 0) "${x.track}" else "${i + 1}", showArt = false,
                        sub = if (x.artist != a.artist) x.artist else ""))
                }
            }
            list.pad(dp(8), 0, dp(8), dp(24))
            list.setRows(rows)
            updateSelectionBar()
        }
    }
}

/**
 * 一覧の行をつまみでドラッグして並べ替える(本家の DragHandle)。
 * つまみを押したまま上下に動かすと、指の下の行と入れ替わる
 */
object Drag {
    /** ドラッグ中の行の位置(-1 = ドラッグしていない)。行の部品は使い回されるので、部品ではなくここで覚える */
    private var cur = -1

    fun attach(list: android.widget.ListView, handle: View, index: Int, onMove: (Int, Int) -> Unit) {
        handle.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    cur = index; list.requestDisallowInterceptTouchEvent(true)
                    // つかんだことが指でわかるように、軽く震わせる(本家と同じ。端末の振動の設定に従う)
                    handle.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (cur >= 0) {
                        val loc = IntArray(2)
                        list.getLocationOnScreen(loc)
                        val y = (e.rawY - loc[1]).toInt()
                        val p = list.pointToPosition(dp(40), y)
                        if (p != android.widget.AdapterView.INVALID_POSITION && p != cur && p >= 1) {
                            onMove(cur, p)
                            cur = p
                        }
                    }
                }
                else -> { cur = -1; list.requestDisallowInterceptTouchEvent(false) }
            }
            true
        }
    }
}
