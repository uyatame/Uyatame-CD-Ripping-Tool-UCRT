package com.uyatame.ucrt.legacy

import android.content.Context
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.uyatame.ucrt.R
import com.uyatame.ucrt.S
import com.uyatame.ucrt.library.Cue
import com.uyatame.ucrt.library.LibAlbum
import com.uyatame.ucrt.library.LibTrack
import com.uyatame.ucrt.library.Quality
import com.uyatame.ucrt.library.QualityClass
import com.uyatame.ucrt.legacy.ui.ArtView
import com.uyatame.ucrt.legacy.ui.Btn
import com.uyatame.ucrt.legacy.ui.CheckView
import com.uyatame.ucrt.legacy.ui.chip
import com.uyatame.ucrt.legacy.ui.chipRow
import com.uyatame.ucrt.legacy.ui.Icons
import com.uyatame.ucrt.legacy.ui.Pal
import com.uyatame.ucrt.legacy.ui.Sheet
import com.uyatame.ucrt.legacy.ui.Type
import com.uyatame.ucrt.legacy.ui.UDialog
import com.uyatame.ucrt.legacy.ui.WRAP
import com.uyatame.ucrt.legacy.ui.add
import com.uyatame.ucrt.legacy.ui.addDivider
import com.uyatame.ucrt.legacy.ui.badge
import com.uyatame.ucrt.legacy.ui.bgd
import com.uyatame.ucrt.legacy.ui.button
import com.uyatame.ucrt.legacy.ui.dp
import com.uyatame.ucrt.legacy.ui.enabled
import com.uyatame.ucrt.legacy.ui.field
import com.uyatame.ucrt.legacy.ui.hbox
import com.uyatame.ucrt.legacy.ui.icon
import com.uyatame.ucrt.legacy.ui.sheetAction
import com.uyatame.ucrt.legacy.ui.tap
import com.uyatame.ucrt.legacy.ui.text
import com.uyatame.ucrt.legacy.ui.vbox
import java.io.File

/** 時間(ミリ秒)を「4:05」「1:02:03」の形にする(本家の fmtMs) */
fun fmtMs(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** CD のセクター数を時間にする(本家の fmtTime) */
fun fmtTime(sectors: Int): String = "%d:%02d".format(sectors / 75 / 60, sectors / 75 % 60)

/** 頭文字(高速スクロールの見出し) */
fun initialOf(s: String): String {
    val c = s.trim().firstOrNull() ?: return "#"
    return when {
        c.isLetter() -> c.uppercaseChar().toString()
        c.isDigit() -> "#"
        else -> c.toString()
    }
}

/** 検索用に文字をそろえる(全角/半角、大文字/小文字、カタカナ/ひらがな) */
fun norm(s: String): String {
    val n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC).lowercase()
    val sb = StringBuilder(n.length)
    for (c in n) sb.append(if (c in 'ァ'..'ヶ') (c - 0x60) else c)
    return sb.toString()
}

/** 曲の合計時間と曲数(例: 12曲 ・ 48:10) */
fun countText(tracks: List<LibTrack>): String = S(R.string.songs_6, tracks.size, fmtMs(tracks.sumOf { it.durationMs }))

/** 曲の「アーティストを表示」で開くアーティスト(アルバムアーティストがあればそちら) */
fun artistOf(t: LibTrack): String = t.albumArtist.ifEmpty { t.artist }

/**
 * 曲・アルバムの操作(本家の MainViewModel の、ライブラリと再生の部分)
 */
object Actions {
    private val app get() = LegacyApp.app

    fun artRef(ctx: Context, t: LibTrack, perTrack: Boolean = app.prefs.trackArt): ArtRef {
        val album = app.lib.albumKeyOf(t.uri)
        return if (perTrack) {
            ArtRef("t:" + t.uri, t.uri, t.coverUri, app.lib.albumByKey(album)?.first?.uri?.takeIf { it != t.uri })
        } else ArtRef(album ?: t.uri, t.uri, t.coverUri, null)
    }

    fun albumArt(a: LibAlbum) = ArtRef(a.key, a.first.uri, a.first.coverUri)

    /** source: どのリストか(設定の「最後まで再生したら次のリストへ」で、次のリストを探す) */
    fun playTracks(list: List<LibTrack>, start: Int, shuffle: Boolean = false, source: ListQueue.Src? = null) {
        if (list.isEmpty()) return
        ListQueue.source = source
        // シャッフルのボタンがオンなら、押した曲から始めて残りを混ぜる(以前は曲を押すたびにシャッフルがオフに戻っていた。本家と同じ)
        if (shuffle) app.player.play(list, (list.indices).random(), true) else app.player.play(list, start, app.player.shuffle)
    }

    fun playAlbum(a: LibAlbum, start: Int, shuffle: Boolean = false) = playTracks(a.tracks, start, shuffle, ListQueue.Src(ListQueue.ALBUM, a.key))

    /** 全曲シャッフル。全曲シャッフルに入れない曲・ジャンルは除く(本家と同じ)。1 曲も残らなければ知らせる */
    fun shuffleAll(act: LegacyActivity? = null) {
        val st = app.store
        val genres = st.skipGenres.toHashSet()
        val list = app.lib.albums.asSequence().flatMap { it.tracks.asSequence() }
            .filter { !st.isSkip(it.uri) && (genres.isEmpty() || it.genre !in genres) }.toList()
        if (list.isEmpty()) { if (app.lib.albums.isNotEmpty()) act?.snack(S(R.string.shuffle_skip_all_skipped)); return }
        playTracks(list, 0, shuffle = true)
    }

    /** 全曲シャッフルに入れない(on)・入れる(off)。「元に戻す」付きで知らせる */
    fun setShuffleSkip(act: LegacyActivity, list: List<LibTrack>, on: Boolean) {
        val before = app.store.skipTracks
        app.store.setSkip(list.map { it.uri }, on)
        act.snackAction(S(if (on) R.string.shuffle_skip_added else R.string.shuffle_skip_removed, list.size), S(R.string.undo)) { app.store.restoreSkip(before) }
    }

    fun playNext(act: LegacyActivity, list: List<LibTrack>) {
        if (list.isEmpty()) return
        val wasEmpty = app.player.current == null
        app.player.playNext(list)
        if (!wasEmpty) act.snack(S(R.string.playing_next_songs, list.size))
    }

    fun addToQueue(act: LegacyActivity, list: List<LibTrack>) {
        if (list.isEmpty()) return
        val wasEmpty = app.player.current == null
        app.player.addToQueue(list)
        if (!wasEmpty) act.snack(S(R.string.added_to_end_of_queue, list.size))
    }

    fun toggleFav(act: LegacyActivity, uri: String) {
        val on = !app.store.isFav(uri)
        val before = app.store.favTracks
        app.store.toggleFav(uri)
        // 外したときは「元に戻す」を出す(外す前の並びの位置に戻す。本家と同じ)
        if (on) act.snack(S(R.string.added_to_favorites))
        else act.snackAction(S(R.string.removed_from_favorites), S(R.string.undo)) { app.store.restoreFavTracks(before) }
    }

    fun toggleFavAlbum(act: LegacyActivity, key: String) {
        val on = !app.store.isFavAlbum(key)
        val before = app.store.favAlbums
        app.store.toggleFavAlbum(key)
        if (on) act.snack(S(R.string.album_added_to_favorites))
        else act.snackAction(S(R.string.removed_from_favorites), S(R.string.undo)) { app.store.restoreFavAlbums(before) }
    }

    fun toggleCheck(act: LegacyActivity, uri: String) {
        val on = !app.store.isCheck(uri)
        val before = app.store.checkTracks
        app.store.setCheck(listOf(uri), on)
        if (on) act.snack(S(R.string.added_to_sound_check))
        else act.snackAction(S(R.string.removed_from_sound_check), S(R.string.undo)) { app.store.restoreCheck(before) }
    }

    fun setCheck(act: LegacyActivity, list: List<LibTrack>, on: Boolean) {
        val before = app.store.checkTracks
        app.store.setCheck(list.map { it.uri }, on)
        if (on) act.snack(S(R.string.added_songs_to_sound_check, list.size))
        else act.snackAction(S(R.string.removed_from_sound_check), S(R.string.undo)) { app.store.restoreCheck(before) }
    }

    fun addToPlaylist(act: LegacyActivity, id: String, uris: List<String>) {
        if (uris.isEmpty()) return
        app.store.addToPlaylist(id, uris)
        val name = app.store.playlists.firstOrNull { it.id == id }?.name.orEmpty()
        act.snack(S(R.string.added_songs_to, uris.size, name))
    }

    fun createPlaylist(act: LegacyActivity, name: String, uris: List<String>) {
        app.store.createPlaylist(name, uris)
        act.snack(S(R.string.created_playlist, name.trim()))
    }

    /**
     * ジャンルを選んで(いくつでも)、その曲でプレイリストを作る(本家と同じ)。
     * ジャンルの順に、ジャンルのページと同じくアルバムごとにまとめて入れる。名前は選んだジャンル(変えられる)
     */
    fun genrePlaylistDialog(act: LegacyActivity, genres: List<Triple<String, Int, Int>>) {
        val picked = LinkedHashSet<String>()
        val label: (String) -> String = { g -> g.ifEmpty { S(R.string.unknown_genre) } }
        val d = UDialog(act).title(S(R.string.genre_playlist))
        val name = field(act, "", S(R.string.name))
        var edited = false
        var auto = ""
        val info = text(act, "", Type.BodySmall, Pal.onSurfaceVariant, lines = 0)
        fun update() {
            val newAuto = picked.joinToString(" / ") { label(it) }
            if (!edited) { name.setText(newAuto); name.setSelection(name.text.length) }
            auto = newAuto
            info.text = S(R.string.genre_playlist_desc, picked.size, genres.filter { it.first in picked }.sumOf { it.second })
        }
        name.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { if (s?.toString() != auto) edited = true }
        })
        d.view(name)
        d.body.add(info, t = 6, b = 4)
        for ((g, n, _) in genres) {
            val row = hbox(act)
            val cb = CheckView(act, false) { on -> if (on) picked.add(g) else picked.remove(g); update() }
            row.add(cb, w = 40, h = 40)
            row.add(text(act, label(g), Type.BodyLarge, Pal.onSurface), w = 0, weight = 1f, l = 4)
            row.add(text(act, S(R.string.songs_4, n), Type.BodySmall, Pal.onSurfaceVariant), w = WRAP, r = 4)
            row.setOnClickListener { cb.checked = !cb.checked; if (cb.checked) picked.add(g) else picked.remove(g); update() }
            d.body.add(row)
        }
        update()
        d.button(S(R.string.cancel)) { d.dismiss() }
        d.button(S(R.string.create)) {
            if (picked.isEmpty()) return@button
            val lib = app.lib
            val uris = picked.flatMap { g ->
                lib.albums.flatMap { a -> a.tracks.filter { it.genre == g } }.groupBy { lib.albumKeyOf(it.uri) ?: it.album }.values.flatten()
            }.map { it.uri }.distinct()
            if (uris.isEmpty()) return@button
            d.dismiss()
            createPlaylist(act, name.text.toString().ifBlank { auto }, uris)
        }
        d.show()
    }

    // ---------------- メニュー ----------------

    /** メニューの上に出す、曲・アルバムの見出し */
    private fun header(ctx: Context, art: ArtRef, title: String, sub: String, badgeText: String, hi: Boolean): View {
        val row = hbox(ctx)
        row.setPadding(dp(24), 0, dp(24), dp(12))
        val a = ArtView(ctx, 8f)
        a.enabledArt = app.prefs.listArt
        row.add(a, w = 56, h = 56, r = 14)
        a.bind(art, dp(56))
        val col = vbox(ctx)
        col.add(text(ctx, title, Type.TitleMedium, Pal.onSurface, lines = 2))
        col.add(text(ctx, sub, Type.BodySmall, Pal.onSurfaceVariant))
        col.add(badge(ctx, badgeText, hi), w = WRAP, t = 4)
        row.add(col, w = 0, weight = 1f)
        return row
    }

    /** 曲の操作メニュー(本家の TrackMenuSheet) */
    fun trackMenu(act: LegacyActivity, t: LibTrack, playlist: Pair<String, Int>? = null) {
        val s = Sheet(act)
        fun go(f: () -> Unit) { s.dismiss(); f() }
        s.add(header(act, artRef(act, t), t.title, t.artist + S(R.string.separator) + t.album, Quality.badge(t), Quality.classOf(t) == QualityClass.HiRes))
        s.body.addDivider()
        s.add(sheetAction(act, Icons.PlayNext, S(R.string.play_next)) { go { playNext(act, listOf(t)) } })
        s.add(sheetAction(act, Icons.Queue, S(R.string.add_to_queue)) { go { addToQueue(act, listOf(t)) } })
        val fav = app.store.isFav(t.uri)
        s.add(sheetAction(act, if (fav) Icons.Favorite else Icons.FavoriteBorder, S(if (fav) R.string.remove_from_favorites else R.string.add_to_favorites)) {
            go { toggleFav(act, t.uri) }
        })
        val check = app.store.isCheck(t.uri)
        s.add(sheetAction(act, Icons.Headphones, S(if (check) R.string.remove_from_sound_check else R.string.add_to_sound_check)) {
            go { toggleCheck(act, t.uri) }
        })
        s.add(sheetAction(act, Icons.PlaylistAdd, S(R.string.add_to_playlist)) { go { playlistPick(act, listOf(t.uri)) } })
        // 全曲シャッフルに入れない・入れる(ASMR・ポッドキャストなど)
        val skip = app.store.isSkip(t.uri)
        s.add(sheetAction(act, Icons.Shuffle, S(if (skip) R.string.shuffle_skip_include else R.string.shuffle_skip_exclude)) { go { setShuffleSkip(act, listOf(t), !skip) } })
        s.add(sheetAction(act, Icons.CheckCircle, S(R.string.select_multiple_add_to_playlist)) { go { act.startSelection(t.uri) } })
        if (playlist != null) {
            s.add(sheetAction(act, Icons.Delete, S(R.string.remove_from_this_playlist)) {
                go {
                    val before = app.store.playlistUris(playlist.first)
                    app.store.removeFromPlaylist(playlist.first, playlist.second)
                    // 「元に戻す」付きで知らせる(本家と同じ)
                    if (before != null) act.snackAction(S(R.string.removed_from_playlist), S(R.string.undo)) { app.store.restorePlaylist(playlist.first, before) }
                }
            })
        }
        app.lib.albumKeyOf(t.uri)?.let { k ->
            s.add(sheetAction(act, Icons.Album, S(R.string.go_to_album)) { go { act.openRoute("album:$k") } })
        }
        s.add(sheetAction(act, Icons.Person, S(R.string.go_to_artist)) { go { act.openRoute("artist:" + artistOf(t)) } })
        s.add(sheetAction(act, Icons.Info, S(R.string.song_details)) { go { trackInfo(act, t) } })
        // この曲に似た曲のプレイリスト(本家と同じ)
        s.add(sheetAction(act, Icons.Star, S(R.string.similar_playlist)) { go { createSimilarPlaylist(act, t) } })
        // 曲情報の編集(この曲のアルバムの編集を開く。本家と同じ)
        app.lib.albumByKey(app.lib.albumKeyOf(t.uri))?.let { a ->
            s.add(sheetAction(act, Icons.Edit, S(R.string.edit_track_info)) { go { Edit.editAlbum(act, a, focusUri = t.uri) } })
        }
        s.body.addDivider()
        s.add(sheetAction(act, Icons.Delete, S(R.string.delete_file)) { go { deleteDialog(act, listOf(t)) } })
        s.body.add(View(act), h = 16)
        s.show()
    }

    /** アルバムの操作メニュー(本家の AlbumMenuSheet) */
    fun albumMenu(act: LegacyActivity, a: LibAlbum) {
        val s = Sheet(act)
        fun go(f: () -> Unit) { s.dismiss(); f() }
        s.add(header(act, albumArt(a), a.title, a.artist + S(R.string.songs_5, a.tracks.size), Quality.badge(a), Quality.classOf(a) == QualityClass.HiRes))
        s.body.addDivider()
        s.add(sheetAction(act, Icons.PlayArrow, S(R.string.play)) { go { playAlbum(a, 0) } })
        s.add(sheetAction(act, Icons.Shuffle, S(R.string.shuffle)) { go { playAlbum(a, 0, true) } })
        s.add(sheetAction(act, Icons.PlayNext, S(R.string.play_next)) { go { playNext(act, a.tracks) } })
        s.add(sheetAction(act, Icons.Queue, S(R.string.add_to_queue)) { go { addToQueue(act, a.tracks) } })
        val fav = app.store.isFavAlbum(a.key)
        s.add(sheetAction(act, if (fav) Icons.Favorite else Icons.FavoriteBorder, S(if (fav) R.string.remove_from_favorites else R.string.add_album_to_favorites)) {
            go { toggleFavAlbum(act, a.key) }
        })
        val allCheck = a.tracks.all { app.store.isCheck(it.uri) }
        s.add(sheetAction(act, Icons.Headphones, S(if (allCheck) R.string.remove_album_from_sound_check else R.string.add_album_to_sound_check)) {
            go { setCheck(act, a.tracks, !allCheck) }
        })
        s.add(sheetAction(act, Icons.PlaylistAdd, S(R.string.add_to_playlist)) { go { playlistPick(act, a.tracks.map { it.uri }) } })
        val allSkip = a.tracks.all { app.store.isSkip(it.uri) }
        s.add(sheetAction(act, Icons.Shuffle, S(if (allSkip) R.string.shuffle_skip_include_album else R.string.shuffle_skip_exclude_album)) { go { setShuffleSkip(act, a.tracks, !allSkip) } })
        s.add(sheetAction(act, Icons.Person, S(R.string.go_to_artist)) { go { act.openRoute("artist:" + a.artist) } })
        if (act.libStack.lastOrNull() != "album:" + a.key) {
            s.add(sheetAction(act, Icons.Album, S(R.string.go_to_album)) { go { act.openRoute("album:" + a.key) } })
        }
        s.add(sheetAction(act, Icons.Edit, S(R.string.edit_track_info)) { go { Edit.editAlbum(act, a) } })
        s.add(sheetAction(act, Icons.Album, S(R.string.burn_to_cd)) { go { Burn.request(act, a.title, a.tracks) } })
        s.add(sheetAction(act, Icons.Upload, S(R.string.mb_upload)) { go { MbUpload.album(act, a) } })
        s.body.addDivider()
        s.add(sheetAction(act, Icons.Delete, S(R.string.delete_album_files)) { go { deleteDialog(act, a.tracks) } })
        s.body.add(View(act), h = 16)
        s.show()
    }

    /** プレイリストを選んで追加(新しく作ることもできる。本家の PlaylistPickDialog) */
    fun playlistPick(act: LegacyActivity, uris: List<String>) {
        val d = UDialog(act).title(S(R.string.add_to_playlist_2))
        d.message(S(R.string.songs_will_be_added, uris.size))
        val box = vbox(act)
        d.view(box)
        fun creating() {
            box.removeAllViews()
            val f = field(act, "", S(R.string.new_playlist_name))
            box.add(f, t = 8)
            d.button(S(R.string.cancel)) { d.dismiss() }
            d.button(S(R.string.create_and_add)) {
                val n = f.text.toString()
                if (n.isNotBlank()) { createPlaylist(act, n, uris); d.dismiss() }
            }
        }
        // スマートプレイリストは条件で中身が決まるので、手で追加する先には出さない(本家と同じ)
        val lists = app.store.playlists.filter { it.rule == null }
        if (lists.isEmpty()) creating() else {
            val add = hbox(act)
            add.setPadding(0, dp(12), 0, dp(12))
            add.add(icon(act, Icons.Add, Pal.primary), w = 24, h = 24, r = 16)
            add.add(text(act, S(R.string.new_playlist), Type.BodyLarge, Pal.primary))
            add.tap(8f) { d.dismiss(); playlistNew(act, uris) }
            box.add(add, t = 8)
            for (p in lists) {
                val row = hbox(act)
                row.setPadding(0, dp(12), 0, dp(12))
                row.add(icon(act, Icons.Queue, Pal.onSurfaceVariant), w = 24, h = 24, r = 16)
                row.add(text(act, p.name, Type.BodyLarge), w = 0, weight = 1f)
                row.add(text(act, S(R.string.label_2, p.uris.size), Type.LabelMedium, Pal.onSurfaceVariant), w = WRAP)
                row.tap(8f) { addToPlaylist(act, p.id, uris); d.dismiss() }
                box.add(row)
            }
            d.button(S(R.string.cancel)) { d.dismiss() }
        }
        d.show()
    }

    private fun playlistNew(act: LegacyActivity, uris: List<String>) {
        nameDialog(act, S(R.string.add_to_playlist_2), "", S(R.string.create_and_add)) { createPlaylist(act, it, uris) }
    }

    /** 名前を入れるダイアログ(本家の PlaylistNameDialog) */
    // ---------------- スマートプレイリスト(本家と同じ) ----------------

    /** 条件に合う曲(ランダムの並べ方は日ごとに変わる) */
    fun smartTracks(rule: com.uyatame.ucrt.library.SmartRule): List<LibTrack> {
        val last = HashMap<String, Long>()
        for (h in app.store.history) if ((last[h.uri] ?: 0L) < h.time) last[h.uri] = h.time
        val now = System.currentTimeMillis()
        return rule.select(
            app.lib.albums.flatMap { it.tracks }, app.store.counts, last, now, now / (24L * 60 * 60 * 1000),
            com.uyatame.ucrt.library.FeatureStore.snapshot(),
        )
    }

    /** この曲に似た曲のプレイリストを作る(似ている順のスマートプレイリスト。本家と同じ) */
    fun createSimilarPlaylist(act: LegacyActivity, t: LibTrack) {
        val r = com.uyatame.ucrt.library.SmartRule(order = 4, limit = 50, seed = t.uri)
        app.store.createPlaylist(S(R.string.similar_playlist_name, t.title), smartTracks(r).map { it.uri }, r.toJson())
        act.snack(S(R.string.similar_playlist_made, t.title))
    }

    /** おすすめのプレイリストを作る(まだ無いものだけ。本家と同じ) */
    fun recommendDialog(act: LegacyActivity) {
        val d = UDialog(act).title(S(R.string.rec_make))
        d.view(text(act, S(R.string.rec_make_desc, com.uyatame.ucrt.library.FeatureStore.count), Type.BodyMedium, lines = 0))
        d.button(S(R.string.cancel)) { d.dismiss() }
        d.button(S(R.string.rec_analyze)) { d.dismiss(); Rg.start(act, false) }
        d.button(S(R.string.create)) {
            d.dismiss()
            val presets = listOf(
                S(R.string.rec_similar_favorites) to com.uyatame.ucrt.library.SmartRule(order = 4, limit = 50),
                S(R.string.rec_relaxed) to com.uyatame.ucrt.library.SmartRule(tempo = 1, tone = 1, order = 1, limit = 50),
                S(R.string.rec_upbeat) to com.uyatame.ucrt.library.SmartRule(tempo = 3, tone = 2, order = 1, limit = 50),
                S(R.string.rec_rediscover) to com.uyatame.ucrt.library.SmartRule(plays = 3, notPlayedDays = 90, order = 1, limit = 50),
            )
            val have = app.store.playlists.map { it.name }.toHashSet()
            var made = 0
            for ((name, r) in presets) {
                if (name in have) continue
                app.store.createPlaylist(name, smartTracks(r).map { it.uri }, r.toJson())
                made++
            }
            act.snack(
                if (made == 0) S(R.string.rec_already)
                else S(R.string.rec_made, made) + if (com.uyatame.ucrt.library.FeatureStore.count < 20) S(R.string.separator) + S(R.string.rec_need_analysis) else "",
            )
        }
        d.show()
    }

    /** スマートプレイリストの中身を、今のライブラリと再生の記録で作り直す(id が null なら全部) */
    fun refreshSmart(id: String? = null) {
        if (app.lib.albums.isEmpty()) return
        for (p in app.store.playlists) {
            if (id != null && p.id != id) continue
            val rule = p.rule ?: continue
            val r = com.uyatame.ucrt.library.SmartRule.fromJson(rule) ?: continue
            app.store.setSmart(p.id, rule, smartTracks(r).map { it.uri })
        }
    }

    /** スマートプレイリストを作る・条件を変える(id が null なら新しく作る) */
    fun smartDialog(act: LegacyActivity, id: String?, initial: com.uyatame.ucrt.library.SmartRule?, initialName: String = "") {
        val i0 = initial ?: com.uyatame.ucrt.library.SmartRule()
        val dayChoices = listOf(0, 7, 30, 90, 365)
        val limitChoices = listOf(0, 25, 50, 100, 250)
        var quality = i0.quality
        var plays = i0.plays
        var notPlayed = dayChoices.indexOf(i0.notPlayedDays).coerceAtLeast(0)
        var added = dayChoices.indexOf(i0.addedDays).coerceAtLeast(0)
        var order = i0.order
        var limit = limitChoices.indexOf(i0.limit).coerceAtLeast(0)
        var tempo = i0.tempo
        var tone = i0.tone
        val genres = LinkedHashSet(i0.genres)
        val d = UDialog(act).title(if (id == null) S(R.string.smart_playlist) else S(R.string.smart_edit))
        val name = field(act, initialName, S(R.string.name))
        d.view(name)
        val count = text(act, "", Type.BodySmall, Pal.primary)
        count.setPadding(0, dp(6), 0, 0)
        d.view(count)
        val yearFrom = field(act, if (i0.yearFrom > 0) i0.yearFrom.toString() else "", S(R.string.smart_from))
        val yearTo = field(act, if (i0.yearTo > 0) i0.yearTo.toString() else "", S(R.string.smart_to))
        for (f in listOf(yearFrom, yearTo)) {
            f.inputType = android.text.InputType.TYPE_CLASS_NUMBER
            f.filters = arrayOf(android.text.InputFilter.LengthFilter(4))
        }
        val rule = {
            com.uyatame.ucrt.library.SmartRule(
                quality, plays, dayChoices[notPlayed], dayChoices[added], genres.toSet(),
                yearFrom.text.toString().toIntOrNull() ?: 0, yearTo.text.toString().toIntOrNull() ?: 0, order, limitChoices[limit],
                tempo, tone, i0.seed,
            )
        }
        val updateCount = { count.text = S(R.string.smart_count, smartTracks(rule()).size) }
        // 選ぶものの帯(チップ。選んだら並びを作り直す)
        fun choice(title: String, options: List<String>, get: () -> Int, set: (Int) -> Unit) {
            val h = text(act, title, Type.LabelLarge)
            h.setPadding(0, dp(12), 0, dp(4))
            d.view(h)
            val holder = android.widget.FrameLayout(act)
            fun build() {
                holder.removeAllViews()
                holder.addView(chipRow(act, options.mapIndexed { i, l -> chip(act, l, get() == i) { set(i); build(); updateCount() } }))
            }
            build()
            d.view(holder)
        }
        val days = listOf(S(R.string.smart_any), S(R.string.smart_days, 7), S(R.string.smart_days, 30), S(R.string.smart_days, 90), S(R.string.smart_days, 365))
        choice(S(R.string.smart_quality), listOf(S(R.string.smart_any), S(R.string.smart_hires), S(R.string.smart_cd), "DSD"), { quality }) { quality = it }
        choice(S(R.string.smart_plays), listOf(S(R.string.smart_any), S(R.string.smart_never), S(R.string.smart_once), S(R.string.smart_often)), { plays }) { plays = it }
        choice(S(R.string.smart_not_played), days, { notPlayed }) { notPlayed = it }
        choice(S(R.string.smart_added), days, { added }) { added = it }
        val yh = text(act, S(R.string.smart_year), Type.LabelLarge)
        yh.setPadding(0, dp(12), 0, dp(4))
        d.view(yh)
        val yr = hbox(act)
        yr.add(yearFrom, w = 0, weight = 1f)
        yr.add(text(act, "–", Type.BodyLarge), w = WRAP, l = 8, r = 8)
        yr.add(yearTo, w = 0, weight = 1f)
        d.view(yr)
        val watcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { updateCount() }
        }
        yearFrom.addTextChangedListener(watcher)
        yearTo.addTextChangedListener(watcher)
        // ジャンル(いくつでも。1 行に 3 つまで)
        val all = com.uyatame.ucrt.library.genreRows(app.lib.albums).map { it.first }
        if (all.isNotEmpty()) {
            val gh = text(act, S(R.string.genres), Type.LabelLarge)
            gh.setPadding(0, dp(12), 0, dp(4))
            d.view(gh)
            val holder = vbox(act)
            fun build() {
                holder.removeAllViews()
                for (chunk in all.chunked(3)) {
                    val row = chipRow(act, chunk.map { g ->
                        chip(act, g.ifEmpty { S(R.string.unknown_genre) }, g in genres) {
                            if (g in genres) genres.remove(g) else genres.add(g)
                            build(); updateCount()
                        }
                    })
                    holder.add(row, b = 6)
                }
            }
            build()
            d.view(holder)
        }
        // 曲の特徴(テンポ・音の明るさ)は、解析した曲だけが対象(本家と同じ)
        choice(
            S(R.string.smart_tempo),
            listOf(S(R.string.smart_any), S(R.string.smart_tempo_slow), S(R.string.smart_tempo_mid), S(R.string.smart_tempo_fast)),
            { tempo },
        ) { tempo = it }
        choice(S(R.string.smart_tone), listOf(S(R.string.smart_any), S(R.string.smart_tone_calm), S(R.string.smart_tone_bright)), { tone }) { tone = it }
        val fnote = text(act, S(R.string.smart_features_note, com.uyatame.ucrt.library.FeatureStore.count), Type.BodySmall, Pal.onSurfaceVariant, lines = 0)
        d.view(fnote)
        choice(
            S(R.string.smart_order),
            listOf(
                S(R.string.smart_order_library), S(R.string.smart_order_random), S(R.string.smart_order_plays), S(R.string.smart_order_added),
                S(R.string.smart_order_similar),
            ),
            { order },
        ) { order = it }
        // 似ている順のもとにする曲
        val seedTitle = app.lib.trackMap[i0.seed]?.title
        d.view(text(act, if (seedTitle != null) S(R.string.smart_seed, seedTitle) else S(R.string.smart_seed_plays), Type.BodySmall, Pal.onSurfaceVariant, lines = 0))
        choice(S(R.string.smart_limit), listOf(S(R.string.smart_any)) + limitChoices.drop(1).map { S(R.string.songs_4, it) }, { limit }) { limit = it }
        updateCount()
        d.button(S(R.string.cancel)) { d.dismiss() }
        d.button(if (id == null) S(R.string.create) else S(R.string.save)) {
            val r = rule()
            val n = name.text.toString().ifBlank { S(R.string.smart_playlist) }
            if (id == null) app.store.createPlaylist(n, smartTracks(r).map { it.uri }, r.toJson())
            else {
                app.store.setSmart(id, r.toJson(), smartTracks(r).map { it.uri })
                if (n != initialName) app.store.renamePlaylist(id, n)
            }
            d.dismiss()
        }
        d.show()
    }

    fun nameDialog(act: LegacyActivity, title: String, initial: String, ok: String = S(R.string.ok), onDone: (String) -> Unit) {
        val d = UDialog(act).title(title)
        val f = field(act, initial, S(R.string.name))
        d.view(f)
        d.button(S(R.string.cancel)) { d.dismiss() }
        d.button(ok) {
            val n = f.text.toString()
            if (n.isNotBlank()) { onDone(n); d.dismiss() }
        }
        d.show()
    }

    /** 曲の詳細情報(本家の TrackInfoDialog) */
    fun trackInfo(act: LegacyActivity, t: LibTrack) {
        val rows = ArrayList<Pair<String, String>>()
        rows.add(S(R.string.title_2) to t.title)
        rows.add(S(R.string.artist) to t.artist)
        rows.add(S(R.string.album_2) to t.album)
        if (t.albumArtist.isNotEmpty()) rows.add(S(R.string.album_artist) to t.albumArtist)
        if (t.track > 0) rows.add(S(R.string.track) to (if (t.disc > 1) "${t.disc}-${t.track}" else "${t.track}"))
        if (t.year.isNotEmpty()) rows.add(S(R.string.year) to t.year)
        if (t.genre.isNotEmpty()) rows.add(S(R.string.genre) to t.genre)
        rows.add(S(R.string.length) to fmtMs(t.durationMs))
        val det = Quality.detail(t)
        rows.add(S(R.string.format) to (Quality.codec(t) + if (det.isNotEmpty()) " $det" else ""))
        if (Quality.classOf(t) == QualityClass.HiRes) rows.add(S(R.string.quality) to S(R.string.hi_res))
        val f = Lib.fileOf(t.uri)
        if (f != null && f.length() > 0) rows.add(S(R.string.file_size) to String.format(java.util.Locale.US, "%.1f MB", f.length() / 1048576.0))
        if (f != null) rows.add(S(R.string.location) to f.path + if (Cue.isCue(t.uri)) " (CUE ${t.track})" else "")
        val d = UDialog(act).title(S(R.string.song_details))
        for ((k, v) in rows) {
            val col = vbox(act)
            col.setPadding(0, dp(6), 0, dp(6))
            col.add(text(act, k, Type.LabelMedium, Pal.primary))
            col.add(text(act, v, Type.BodyMedium, Pal.onSurface, lines = 0))
            d.view(col)
        }
        d.close(S(R.string.close))
        d.show()
    }

    /** 曲のファイルを削除する前の確認(本家の DeleteConfirmDialog) */
    fun deleteDialog(act: LegacyActivity, list: List<LibTrack>) {
        if (list.isEmpty()) return
        val d = UDialog(act).icon(Icons.Delete, Pal.error).title(S(R.string.delete_song_files, list.size))
        d.message(S(R.string.files_will_be_deleted_from), Pal.error)
        d.view(text(act, list.take(6).joinToString("\n") { it.title } + if (list.size > 6) "\n…" else "", Type.BodySmall, Pal.onSurfaceVariant, lines = 0).also {
            it.setPadding(0, dp(8), 0, dp(8))
        })
        var agree = false
        lateinit var del: android.widget.TextView
        val cb = CheckView(act, false) { agree = it; del.enabled(it) }
        val row = hbox(act)
        row.add(cb, w = 40, h = 40)
        row.add(text(act, S(R.string.i_understand_this_cant_be), Type.BodyMedium, Pal.onSurface, lines = 2), w = 0, weight = 1f)
        row.tap(8f) { cb.performClick() }
        d.view(row)
        d.button(S(R.string.cancel)) { d.dismiss() }
        del = d.button(S(R.string.delete), Pal.error, enabled = false) { if (agree) { d.dismiss(); deleteTracks(act, list) } }
        d.show()
    }

    fun deleteTracks(act: LegacyActivity, list: List<LibTrack>) {
        val chosen = list.map { it.uri }.toHashSet()
        val files = LinkedHashSet<String>()
        var kept = 0
        val all = app.lib.trackMap.values
        list.filter { !Cue.isCue(it.uri) }.forEach { files.add(it.uri) }
        list.filter { Cue.isCue(it.uri) }.groupBy { Cue.fileUri(it.uri) }.forEach { (file, parts) ->
            val sib = all.filter { Cue.isCue(it.uri) && Cue.fileUri(it.uri) == file }
            if (sib.all { it.uri in chosen }) {
                files.add(file)
                parts.mapNotNull { it.sheet }.distinct().forEach { files.add(it) }
            } else kept += parts.size
        }
        val q = app.player.queue
        for (i in q.indices.reversed()) if (q[i].uri in chosen) app.player.removeAt(i)
        var ok = 0
        var failed = 0
        for (u in files) {
            val f = Uri.parse(u).path?.let { File(it) }
            if (f != null && f.delete()) ok++ else failed++
        }
        act.snack(buildString {
            append(S(R.string.deleted_files, ok))
            if (failed > 0) append(S(R.string.could_not_be_deleted, failed))
            if (kept > 0) append(S(R.string.tracks_in_cue_sheet_cant))
        })
        app.lib.removeTracks(chosen + files)
    }

    /** 曲を選ぶモードの帯(本家の SelectionBar) */
    fun selectionBar(act: LegacyActivity): View {
        // 狭い画面では、文字のボタンをアイコンにする
        val narrow = LibraryPages.widthDp(act) < 480
        val bar = hbox(act)
        bar.bgd(com.uyatame.ucrt.legacy.ui.rounded(Pal.secondaryContainer, 20f))
        bar.setPadding(dp(4), dp(4), dp(8), dp(4))
        bar.add(com.uyatame.ucrt.legacy.ui.iconButton(act, Icons.Close, S(R.string.cancel), Pal.onSecondaryContainer) { act.endSelection() }, w = 48, h = 48)
        bar.add(text(act, S(R.string.songs_selected, act.selected.size), Type.TitleMedium, Pal.onSecondaryContainer), w = 0, weight = 1f)
        act.selectionPool?.let { pool ->
            val allPicked = pool.isNotEmpty() && pool.all { it.uri in act.selected }
            val label = S(if (allPicked) R.string.deselect_all else R.string.select_all)
            val toggle = {
                if (allPicked) pool.forEach { act.selected.remove(it.uri) } else pool.forEach { act.selected.add(it.uri) }
                Bus.emit(Bus.STORE)
            }
            if (narrow) bar.add(com.uyatame.ucrt.legacy.ui.iconButton(act, Icons.CheckCircle, label, if (allPicked) Pal.primary else Pal.onSecondaryContainer) { toggle() }, w = 48, h = 48)
            else bar.add(button(act, label, Btn.Text) { toggle() }, w = WRAP)
        }
        // 選んだ曲を全曲シャッフルに入れない(全部もう外していれば、入れる)
        val picked = act.selected.toList()
        val allSkip = picked.isNotEmpty() && picked.all { app.store.isSkip(it) }
        val sk = com.uyatame.ucrt.legacy.ui.iconButton(act, Icons.Shuffle, S(if (allSkip) R.string.shuffle_skip_include else R.string.shuffle_skip_exclude), Pal.onSecondaryContainer) {
            val tracks = picked.mapNotNull { app.lib.trackMap[it] }
            if (tracks.isNotEmpty()) { act.endSelection(); setShuffleSkip(act, tracks, !allSkip) }
        }
        if (picked.isEmpty()) sk.alpha = 0.38f
        bar.add(sk, w = 48, h = 48)
        val onAdd = {
            if (act.selected.isNotEmpty()) {
                val list = act.selected.toList()
                act.endSelection()
                playlistPick(act, list)
            }
        }
        // (帯と同じ色の Tonal では、ボタンに見えない)
        val add: View = if (narrow) com.uyatame.ucrt.legacy.ui.iconButton(act, Icons.PlaylistAdd, S(R.string.add_to_playlist), Pal.primary) { onAdd() }
        else button(act, S(R.string.add_to_playlist), Btn.Filled, Icons.PlaylistAdd) { onAdd() }
        if (narrow) bar.add(add, w = 48, h = 48) else bar.add(add, w = WRAP)
        if (act.selected.isEmpty()) add.alpha = 0.38f
        val wrap = LinearLayout(act)
        wrap.setPadding(dp(12), dp(8), dp(12), dp(8))
        wrap.gravity = Gravity.CENTER
        wrap.add(bar)
        return wrap
    }
}
