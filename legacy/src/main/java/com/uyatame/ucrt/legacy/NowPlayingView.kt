package com.uyatame.ucrt.legacy

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.uyatame.ucrt.R
import com.uyatame.ucrt.S
import com.uyatame.ucrt.library.Cue
import com.uyatame.ucrt.library.LibTrack
import com.uyatame.ucrt.library.QualityClass
import com.uyatame.ucrt.legacy.compat.Api21
import com.uyatame.ucrt.legacy.compat.Api23
import com.uyatame.ucrt.legacy.ui.ArtView
import com.uyatame.ucrt.legacy.ui.Btn
import com.uyatame.ucrt.legacy.ui.Icons
import com.uyatame.ucrt.legacy.ui.marquee
import com.uyatame.ucrt.legacy.ui.ListPage
import com.uyatame.ucrt.legacy.ui.MATCH
import com.uyatame.ucrt.legacy.ui.Menu
import com.uyatame.ucrt.legacy.ui.Pager
import com.uyatame.ucrt.legacy.ui.Pal
import com.uyatame.ucrt.legacy.ui.Row
import com.uyatame.ucrt.legacy.ui.Sheet
import com.uyatame.ucrt.legacy.ui.SliderView
import com.uyatame.ucrt.legacy.ui.StaticRow
import com.uyatame.ucrt.legacy.ui.Type
import com.uyatame.ucrt.legacy.ui.UDialog
import com.uyatame.ucrt.legacy.ui.WRAP
import com.uyatame.ucrt.legacy.ui.add
import com.uyatame.ucrt.legacy.ui.badge
import com.uyatame.ucrt.legacy.ui.bgd
import com.uyatame.ucrt.legacy.ui.bold
import com.uyatame.ucrt.legacy.ui.button
import com.uyatame.ucrt.legacy.ui.circle
import com.uyatame.ucrt.legacy.ui.dp
import com.uyatame.ucrt.legacy.ui.dpf
import com.uyatame.ucrt.legacy.ui.field
import com.uyatame.ucrt.legacy.ui.hbox
import com.uyatame.ucrt.legacy.ui.icon
import com.uyatame.ucrt.legacy.ui.iconButton
import com.uyatame.ucrt.legacy.ui.pressBg
import com.uyatame.ucrt.legacy.ui.rounded
import com.uyatame.ucrt.legacy.ui.setIcon
import com.uyatame.ucrt.legacy.ui.style
import com.uyatame.ucrt.legacy.ui.tap
import com.uyatame.ucrt.legacy.ui.text
import com.uyatame.ucrt.legacy.ui.vbox
import com.uyatame.ucrt.player.LyricLine
import com.uyatame.ucrt.player.Lyrics
import com.uyatame.ucrt.player.LyricsCore
import java.io.File
import kotlin.math.abs

/** 再生画面の文字色など(本家の PlayerColors) */
class PlayerColors(val content: Int, val sub: Int, val accent: Int, val ambient: Boolean, val panel: Int) {
    companion object {
        fun of(ambient: Boolean) = if (ambient) {
            // Calm: 文字は白、補足は #C4C2BE。金はハイレゾとビットパーフェクトだけなので、差し色も白
            PlayerColors(Color.WHITE, 0xFFC4C2BE.toInt(), Color.WHITE, true, Pal.alpha(Color.WHITE, 0.12f))
        } else PlayerColors(Pal.onSurface, Pal.onSurfaceVariant, Pal.tertiary, false, Pal.secondaryContainer)
    }
}

/**
 * 全画面のプレイヤー(本家の NowPlayingScreen)。左右のページで「お気に入り|再生中|再生リスト」を切り替える。
 * アンビエントモードでは、ジャケットの色で画面を染め、一時停止中は暗くする
 */
/** inPane: タブレットモードで、右に出したままにしているとき(閉じるボタンは出さない) */
class NowPlayingView(private val act: LegacyActivity, private val inPane: Boolean = false) {
    private val app = LegacyApp.app
    private val p = app.player
    val view = FrameLayout(act)
    /** 背景(0 = アンビエント、1 = 和紙、2 = ジャケット、3 = なし) */
    private val bgMode = app.prefs.playerBg
    /** 白い文字の暗い地(アンビエント・ジャケット)。和紙・なしはテーマの色 */
    private val ambient = bgMode == 0 || bgMode == 2
    /** ジャケット(ジャケット)・縮めたジャケット(和紙)を敷く */
    private val bgImage = ImageView(act)
    /** 和紙の繊維 */
    private val fiberView = View(act)
    private val col = PlayerColors.of(ambient)
    private val tintView = View(act)
    private val dimView = View(act)
    private val pager = Pager(act)
    private val tabMarks = ArrayList<View>()
    private val glass = com.uyatame.ucrt.legacy.ui.Glass.on
    /** 上のボタンの並び(ガラスのとき。左右のページでは、流れる一覧を上の端で薄める) */
    private var topGlass: ViewGroup? = null

    /** 操作のガラス: 暗い地では clear、和紙・なしではテーマの面 */
    private fun glassBg(radiusDp: Float) = if (ambient) com.uyatame.ucrt.legacy.ui.Glass.clear(radiusDp) else com.uyatame.ucrt.legacy.ui.Glass.pane(Pal.dark, radiusDp)

    // 暗い地では、押したときの色を明るくする(明るいテーマの黒い波紋は、暗い地では見えない)
    private fun View.tap(radiusDp: Float = 12f, base: android.graphics.drawable.Drawable? = null, oval: Boolean = false, onClick: () -> Unit): View =
        tap(radiusDp, base, oval, onDark = ambient, onClick = onClick)
    private fun iconButton(ctx: android.content.Context, d: String, desc: String?, color: Int, onClick: () -> Unit): ImageView =
        iconButton(ctx, d, desc, color, 24, onDark = ambient, onClick = onClick)

    /** 状態バーなどの分だけ、中身を内側に寄せる(背景は画面いっぱいのまま) */
    fun insets(r: android.graphics.Rect) = colv.setPadding(r.left, r.top, r.right, r.bottom)
    private val colv = vbox(act)
    private val bot = hbox(act)
    private var playSize = 56
    private fun playIcon() = (playSize * if (glass) 0.68f else 0.52f).toInt()
    private var curId = -1L
    private var showLyrics = false
    private var lyrics: Lyrics? = null
    private var lyricsFor = ""

    // ---- 再生中のページの部品 ----
    private val page = FrameLayout(act)
    private val cover = ArtView(act, 12f)
    private val coverBox = FrameLayout(act)
    private val seekOverlay = text(act, "", Type.HeadlineMedium, Color.WHITE)
    private val lyricsBox = FrameLayout(act)
    private val lyricsList = ListView(act)
    private val lyricsAdapter = com.uyatame.ucrt.legacy.ui.RowAdapter()
    private val quality = text(act, " ", Type.TitleSmall, col.accent)
    private val hiRes = badge(act, "HR", true, onDark = ambient)
    /** 音質表示の 2 行目(状態 → 出力先) */
    private val statusText = TextView(act)
    private val title = text(act, "", Type.HeadlineSmall, col.content, lines = 2)
    private val artist = text(act, "", Type.TitleMedium, col.sub)
    private val album = text(act, "", Type.BodyMedium, col.sub)
    private val favBtn = icon(act, Icons.FavoriteBorder, col.sub)
    private val checkBtn = icon(act, Icons.Headphones, col.sub)
    private val lyricsBtn = icon(act, Icons.Lyrics, col.sub)
    private val seek: SliderView
    private val posText = text(act, "0:00", Type.LabelMedium, col.sub)
    private val leftText = text(act, "-0:00", Type.LabelMedium, col.sub)
    private val repeatBtn = icon(act, Icons.Repeat, col.sub)
    private val shuffleBtn = icon(act, Icons.Shuffle, col.sub)
    private val playBtn = icon(act, Icons.PlayArrow, col.content, 40)
    private val timerBtn = hbox(act, Gravity.CENTER)
    private val countText = text(act, "", Type.LabelMedium, col.sub)
    private var seeking: Float? = null
    private val favPage = ListPage(act)
    private val queuePage = ListPage(act)

    init {
        view.setBackgroundColor(if (ambient) Color.BLACK else Pal.surface)
        view.isClickable = true // 下の画面へタッチが抜けないように
        // ---- 背景 ----
        // アンビエント: ジャケットの基調色を暗くした地(明るすぎるときだけ暗くする)。一時停止中は #121314 に寄せる。
        // ジャケット: ジャケットを敷いて下へ地の色に溶かす。和紙: 縮めたジャケットを薄く透かして繊維を重ねる(本家と同じ)
        // (ガラスのときのアンビエントは、単色の代わりに、強くぼかして暗くしたジャケットを敷く)
        if (bgMode == 1 || bgMode == 2 || (bgMode == 0 && glass)) {
            bgImage.scaleType = ImageView.ScaleType.CENTER_CROP
            // (View の alpha だと描くたびに裏の面を作って重いので、画像そのものの濃さで薄くする。Android 4.0 から使える)
            @Suppress("DEPRECATION")
            if (bgMode == 1) bgImage.setAlpha(31)
            view.add(bgImage, h = MATCH)
        }
        view.add(tintView, h = MATCH)
        if (bgMode == 1) {
            val tile = android.graphics.drawable.BitmapDrawable(act.resources, com.uyatame.ucrt.ui.Washi.fiber(Pal.dark))
            tile.setTileModeXY(android.graphics.Shader.TileMode.REPEAT, android.graphics.Shader.TileMode.REPEAT)
            fiberView.bgd(tile)
            view.add(fiberView, h = MATCH)
        }
        dimView.setBackgroundColor(0xFF121314.toInt())
        dimView.alpha = 0f
        if (ambient) view.add(dimView, h = MATCH)
        // ---- 中身 ----
        view.add(colv, h = MATCH)
        val bar = topBar()
        if (glass) {
            // 上の帯を左右のページの一覧に重ねる(一覧のページでだけ、ガラスの面を出す)
            topGlass = bar as ViewGroup
            // 金の HR の札は、不透明な札にする
            hiRes.bgd(rounded(if (ambient) 0xFF1F2023.toInt() else Pal.containerLow, 3f, if (ambient) Pal.ON_MEDIA_GOLD else Pal.gold, 1.2f))
            hiRes.setPadding(dp(4), dp(1), dp(4), dp(1))
            val stack = com.uyatame.ucrt.legacy.ui.GlassStack(act) { t, _ ->
                favPage.insets(top = t)
                queuePage.insets(top = t)
                page.setPadding(0, t, 0, 0)
            }
            stack.set(pager, bar)
            colv.add(stack, h = 0, weight = 1f)
        } else {
            colv.add(bar)
            colv.add(pager, h = 0, weight = 1f)
        }
        seek = SliderView(act, 0f, { v -> seeking = v; showSeek() }, { v ->
            val d = p.durationMs
            seeking = null
            if (d > 0) p.seek((v * d).toLong())
            showSeek()
        })
        if (ambient) { seek.activeColor = Color.WHITE; seek.thumbColor = Color.WHITE; seek.inactiveColor = Pal.alpha(Color.WHITE, 0.28f) }
        buildPlayerPage()
        pager.pages(favPage, page, queuePage)
        pager.onPage = { updateTabs() }
        pager.post { pager.go(1, false); updateTabs() }
        if (!inPane) statusBar()
        refresh(-1)
    }

    private fun statusBar() {
        act.systemBars(ambient)
    }

    // =====================================================================
    // 上の帯: 閉じる・ページの切り替え・メニュー
    // =====================================================================

    /**
     * 上の帯(本家の Calm と同じ): 左に音質表示 2 行(形式と HR、状態 → 出力先。タップで音質設定)、
     * 右に 出力先・閉じる・その他。その下にページの点(お気に入り|再生中|再生リスト)
     */
    private fun topBar(): View {
        val wrap = vbox(act)
        val row = hbox(act)
        row.setPadding(dp(8), dp(4), dp(4), 0)
        val q = vbox(act)
        quality.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, com.uyatame.ucrt.legacy.ui.Ui.sp(13f))
        quality.setTextColor(col.content)
        quality.typeface = com.uyatame.ucrt.legacy.ui.Type.mediumFace
        quality.setSingleLine(true)
        quality.ellipsize = android.text.TextUtils.TruncateAt.END
        q.add(com.uyatame.ucrt.legacy.ui.HeadTail(act, quality, hiRes, 6), w = WRAP)
        statusText.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, com.uyatame.ucrt.legacy.ui.Ui.sp(12f))
        statusText.setSingleLine(true)
        statusText.ellipsize = android.text.TextUtils.TruncateAt.END
        q.add(statusText)
        if (glass) q.setPadding(dp(18), dp(3), dp(14), dp(3)) else q.setPadding(dp(8), dp(2), dp(8), dp(2))
        q.tap(if (glass) 22f else 8f, if (glass) glassBg(22f) else null) { openSound() }
        row.add(q, w = 0, weight = 1f, r = if (glass) 8 else 0)
        outShown = Output.icon(act)
        outBtn = iconButton(act, outShown, S(R.string.output), col.content) { Output.sheet(act) }
        row.add(outBtn!!, w = 44, h = 44)
        if (!inPane) row.add(iconButton(act, Icons.ArrowDown, S(R.string.close), col.content) { act.closePlayer() }, w = 44, h = 44)
        lateinit var more: View
        more = iconButton(act, Icons.MoreVert, S(R.string.menu), col.content) { menu(more) }
        row.add(more, w = 44, h = 44)
        wrap.add(row)
        // ページの点(今のページは幅 14、ほかは 6)
        val dots = hbox(act, Gravity.CENTER)
        for (i in 0..2) {
            val d = View(act)
            d.bgd(rounded(col.content, 3f))
            d.setOnClickListener { pager.go(i) }
            dots.add(d, w = 6, h = 6, l = 3, r = 3)
            tabMarks.add(d)
        }
        wrap.add(dots, h = 12)
        return wrap
    }

    private var castBtn: android.widget.ImageView? = null

    private fun updateCast() {
        val b = castBtn ?: return
        val on = com.uyatame.ucrt.legacy.cast.CastManager.connected != null
        b.setIcon(if (on) Icons.CastConnected else Icons.Cast, if (on) col.accent else col.sub)
    }

    private fun updateTabs() {
        topGlass?.let {
            com.uyatame.ucrt.legacy.ui.Glass.header(it, edge = !ambient && pager.page != 1, clear = ambient, dark = ambient || Pal.dark)
            // (一覧のページだけ、ボタンの隙間を押しても下の行が押されないように)
            it.isClickable = pager.page != 1
        }
        tabMarks.forEachIndexed { i, d ->
            val sel = pager.page == i
            d.alpha = if (sel) 1f else 0.4f
            d.layoutParams = d.layoutParams.also { it.width = dp(if (sel) 14 else 6) }
        }
    }

    private fun menu(anchor: View) {
        val cur = p.current ?: return
        val lib = app.lib.trackMap[cur.uri]
        val m = Menu(anchor)
        m.item(S(if (showLyrics) R.string.hide_lyrics else R.string.show_lyrics), Icons.Lyrics) { toggleLyrics(); pager.go(1) }
        m.item(S(R.string.sleep_timer), Icons.Timer) { sleepDialog() }
        m.item(S(R.string.song_details), Icons.Info) { Actions.trackInfo(act, cur.track) }
        if (lib != null) {
            app.lib.albumKeyOf(lib.uri)?.let { k -> m.item(S(R.string.go_to_album), Icons.Album) { act.openRoute("album:$k") } }
            // 曲情報の編集(この曲のアルバムの編集を開く。本家と同じ)
            app.lib.albumByKey(app.lib.albumKeyOf(lib.uri))?.let { a -> m.item(S(R.string.edit_track_info), Icons.Edit) { act.closePlayer(); Edit.editAlbum(act, a, focusUri = lib.uri) } }
            m.item(S(R.string.go_to_artist), Icons.Person) { act.openRoute("artist:" + artistOf(lib)) }
            m.item(S(R.string.add_to_playlist_2), Icons.PlaylistAdd) { Actions.playlistPick(act, listOf(lib.uri)) }
            m.item(S(R.string.select_multiple_add_to_playlist), Icons.CheckCircle) { act.closePlayer(); act.startSelection(lib.uri) }
            val check = app.store.isCheck(lib.uri)
            m.item(S(if (check) R.string.remove_from_sound_check else R.string.add_to_sound_check), Icons.Headphones) { Actions.toggleCheck(act, lib.uri) }
        }
        m.item(S(R.string.sound_settings), Icons.Tune) { openSound() }
        m.item(S(R.string.gesture_guide), Icons.Info) { guide() }
        m.divider()
        if (com.uyatame.ucrt.legacy.usb.UsbDac.findDac() != null) m.item(S(R.string.disconnect_usb_dac), Icons.Usb) { UsbAudio.disconnect() }
        m.item(S(R.string.stop_playback), Icons.Close) { p.stop(); act.closePlayer() }
        m.show()
    }

    /** 音質設定(下から出す。本家の AudioSettingsSheet) */
    private fun openSound() = Sound.sheet(act)

    // =====================================================================
    // 再生中のページ
    // =====================================================================

    private fun buildPlayerPage() {
        val portrait = inPane || !act.landscape
        val small = act.resources.displayMetrics.let { it.heightPixels / com.uyatame.ucrt.legacy.ui.Ui.density < 640 || it.widthPixels / com.uyatame.ucrt.legacy.ui.Ui.density < 340 }
        // 本家の Calm の操作の帯に合わせた大きさ(Legacy は小さい画面が多いので、再生 56・前後 44・端 40)
        playSize = if (small) 52 else 56
        val skipSize = if (small) 40 else 44
        // ジャケット(または歌詞)
        cover.square = false
        coverBox.add(cover, h = MATCH)
        seekOverlay.gravity = Gravity.CENTER
        seekOverlay.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, com.uyatame.ucrt.legacy.ui.Ui.sp(44f))
        seekOverlay.bold()
        seekOverlay.bgd(rounded(0x73000000, 12f))
        seekOverlay.visibility = View.GONE
        coverBox.add(seekOverlay, h = MATCH)
        lyricsList.divider = null
        lyricsList.selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
        lyricsList.cacheColorHint = Color.TRANSPARENT
        lyricsList.adapter = lyricsAdapter
        lyricsList.isVerticalScrollBarEnabled = false
        lyricsBox.add(lyricsList, h = MATCH)
        lyricsBox.visibility = View.GONE
        val artPane = FrameLayout(act)
        artPane.add(coverBox, w = MATCH, h = MATCH)
        artPane.add(lyricsBox, h = MATCH)
        coverGestures()

        // 曲の情報と操作
        val ctl = vbox(act, Gravity.CENTER_HORIZONTAL)
        // 曲名とお気に入り
        // 曲名の行: 左に音質チェック、真ん中に曲名とアーティスト、右にお気に入り(本家の Calm と同じ並び)
        val tr = hbox(act)
        favBtn.tap(oval = true) { app.lib.trackMap[p.current?.uri]?.let { Actions.toggleFav(act, it.uri) } }
        checkBtn.tap(oval = true) { app.lib.trackMap[p.current?.uri]?.let { Actions.toggleCheck(act, it.uri) } }
        tr.add(checkBtn, w = 48, h = 48)
        val tcol = vbox(act, Gravity.CENTER_HORIZONTAL)
        title.gravity = Gravity.CENTER
        // 曲名 17sp(Legacy)。2 行目はアーティストだけ
        title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, com.uyatame.ucrt.legacy.ui.Ui.sp(17f))
        title.bold()
        album.visibility = View.GONE
        // 長い曲名・狭い画面では 1 行に収めて流す
        title.marquee()
        artist.marquee()
        album.marquee()
        tcol.add(title)
        artist.gravity = Gravity.CENTER
        tcol.add(artist)
        album.gravity = Gravity.CENTER
        tcol.add(album)
        tcol.tap(12f) { related(tcol) }
        tr.add(tcol, w = 0, weight = 1f)
        tr.add(favBtn, w = 48, h = 48)
        lyricsBtn.tap(oval = true, base = if (glass) glassBg(22f) else null) { toggleLyrics() }
        ctl.add(tr, t = if (small) 4 else 10)
        // スペクトラムアナライザー(設定でオンにしたとき。とても狭い画面では出さない)
        val sp = act.app.prefs.sp
        if (sp.getBoolean("spectrum", false) && !(small && act.landscape)) {
            val color = sp.getInt("spectrumColor", 0).let { if (it == 0) col.accent else it }
            addMeters(ctl, act, color, col.sub, small)
        }
        // 再生位置
        ctl.add(seek, t = if (small) 4 else 12)
        val times = hbox(act)
        times.add(posText, w = 0, weight = 1f)
        times.add(leftText, w = WRAP)
        ctl.add(times, l = 10, r = 10)
        // 再生操作
        // 操作の帯(本家の Calm と同じ): 暗い角丸の帯に シャッフル・前・再生・次・リピート。
        // 再生は白い枠の円(枠 2)、前・次は細い枠の円(枠 1.5、白 45%)
        val ops = hbox(act, Gravity.CENTER_VERTICAL)
        ops.bgd(if (glass) glassBg(42f)
            else rounded(if (col.ambient) 0x47000000 else Pal.containerHigh, 24f))
        if (glass) ops.setPadding(dp(16), dp(10), dp(16), dp(10)) else ops.setPadding(dp(8), dp(8), dp(8), dp(8))
        repeatBtn.tap(oval = true) { p.cycleRepeat() }
        val ring = if (col.ambient) Pal.alpha(Color.WHITE, 0.45f) else Pal.alpha(col.content, 0.45f)
        val prev = icon(act, Icons.SkipPrevious, col.content, (skipSize * 0.5f).toInt())
        prev.contentDescription = S(R.string.previous_track)
        // 塗りの色を決めないと、Android 4.x では黒く塗られる
        prev.tap(oval = true, base = if (glass) null else GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0); setStroke(dp(1.5f), ring) }) { p.prev() }
        playBtn.setIcon(Icons.PlayArrow, col.content, playIcon())
        val circ = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0); setStroke(dp(2f), col.content) }
        playBtn.tap(oval = true, base = if (glass) null else circ) { p.toggle() }
        val next = icon(act, Icons.SkipNext, col.content, (skipSize * 0.5f).toInt())
        next.contentDescription = S(R.string.next_track)
        next.tap(oval = true, base = if (glass) null else GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0); setStroke(dp(1.5f), ring) }) { p.next() }
        shuffleBtn.tap(oval = true) { p.toggleShuffle() }
        // ボタンの並びは設定のまま(本家と同じ。R: リピート、P: 前、X: 再生、N: 次、S: シャッフル。標準は シャッフル・前・再生・次・リピート)
        controlOrder(act.app.prefs.sp.getString("controlOrder", null)).forEachIndexed { i, c ->
            if (i > 0) ops.add(View(act), w = 0, h = 1, weight = 1f)
            when (c) {
                'S' -> ops.add(shuffleBtn, w = 40, h = 40)
                'P' -> ops.add(prev, w = skipSize, h = skipSize)
                'X' -> ops.add(playBtn, w = playSize, h = playSize)
                'N' -> ops.add(next, w = skipSize, h = skipSize)
                'R' -> ops.add(repeatBtn, w = 40, h = 40)
            }
        }
        ctl.add(ops, t = if (small) 4 else 12)
        // 下の帯: 音量・タイマー・曲番号・再生リスト
        // 帯の下の行: 左に歌詞と音量、真ん中にタイマーと曲番号、右に再生リスト
        bot.add(lyricsBtn, w = 44, h = 44)
        val vol = iconButton(act, Icons.Volume, S(R.string.volume), col.sub) { volume() }
        if (glass) vol.tap(oval = true, base = glassBg(22f)) { volume() }
        bot.add(vol, w = 44, h = 44, l = if (glass) 8 else 0)
        timerBtn.tap(20f) { sleepDialog() }
        bot.add(timerBtn, w = WRAP, h = if (glass) 44 else 48, l = if (glass) 8 else 0)
        countText.gravity = Gravity.CENTER
        bot.add(countText, w = 0, weight = 1f, l = 4, r = 4)
        // キャスト(Chromecast。機器を探すのは Android 4.1 から)
        if (com.uyatame.ucrt.legacy.cast.CastManager.canDiscover) {
            val cb = iconButton(act, Icons.Cast, S(R.string.cast_title), col.sub) { CastSheet.show(act) }
            if (glass) cb.tap(oval = true, base = glassBg(22f)) { CastSheet.show(act) }
            castBtn = cb
            updateCast()
            bot.add(cb, w = 44, h = 44, r = if (glass) 8 else 0)
        }
        val que = iconButton(act, Icons.Queue, S(R.string.queue), col.sub) { pager.go(2) }
        if (glass) que.tap(oval = true, base = glassBg(22f)) { pager.go(2) }
        bot.add(que, w = 44, h = 44)
        ctl.add(bot, t = if (small) 0 else 6, b = if (small) 2 else 6)

        if (portrait) {
            val v = vbox(act, Gravity.CENTER_HORIZONTAL)
            v.setPadding(dp(if (small) 16 else 24), 0, dp(if (small) 16 else 24), 0)
            v.add(artPane, h = 0, weight = 1f, t = if (small) 6 else 14, b = if (small) 6 else 14)
            v.add(ctl)
            page.add(v, h = MATCH)
        } else {
            val h = hbox(act)
            h.setPadding(dp(16), 0, dp(16), 0)
            h.add(artPane, w = 0, h = MATCH, weight = 0.42f, t = 8, b = 8)
            val sc = android.widget.ScrollView(act)
            sc.addView(ctl)
            sc.isFillViewport = true
            ctl.gravity = Gravity.CENTER
            h.add(sc, w = 0, h = MATCH, weight = 0.58f, l = 20)
            page.add(h, h = MATCH)
        }
        // 下へスワイプで閉じる、上へスワイプで音の設定
        verticalSwipe(page)
    }

    /** ジャケット: 左右にスワイプで前後の曲へ、タップで歌詞(本家の SwipeCover) */
    private fun coverGestures() {
        var x0 = 0f
        var y0 = 0f
        var dragging = false
        /** 縦のスワイプの操作を、もう行ったか(指を動かしている間に、何枚もシートが開かないように) */
        var fired = false
        coverBox.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; dragging = false; fired = false; v.parent?.requestDisallowInterceptTouchEvent(true); true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - x0; val dy = e.rawY - y0
                    if (!dragging && abs(dx) > dp(12) && abs(dx) > abs(dy)) dragging = true
                    if (!dragging && abs(dy) > dp(24) && abs(dy) > abs(dx)) {
                        // 縦のスワイプは画面に任せる
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        if (!fired && abs(dy) > dp(110)) { fired = true; if (dy > 0) act.closePlayer() else openSound() }
                        return@setOnTouchListener false
                    }
                    if (dragging) {
                        v.translationX = dx
                        v.rotation = dx / v.width.coerceAtLeast(1) * 5f
                        v.alpha = 1f - (abs(dx) / v.width.coerceAtLeast(1) * 0.7f).coerceIn(0f, 0.7f)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val dx = e.rawX - x0
                    val w = v.width.toFloat().coerceAtLeast(1f)
                    if (dragging && abs(dx) >= w * 0.22f) {
                        val next = dx < 0
                        v.animate().translationX(if (next) -w else w).setDuration(150).setListener(object : android.animation.AnimatorListenerAdapter() {
                            override fun onAnimationEnd(a: android.animation.Animator) {
                                v.animate().setListener(null)
                                if (next) p.next() else p.prev(fromSwipe = true)
                                v.translationX = if (next) w * 0.6f else -w * 0.6f
                                v.rotation = 0f
                                v.animate().translationX(0f).alpha(1f).setDuration(220).start()
                            }
                        }).start()
                    } else {
                        v.animate().translationX(0f).rotation(0f).alpha(1f).setDuration(200).start()
                        if (!dragging && e.actionMasked == MotionEvent.ACTION_UP && abs(e.rawY - y0) < dp(12)) toggleLyrics()
                    }
                    dragging = false
                    true
                }
                else -> false
            }
        }
    }

    private fun verticalSwipe(v: View) {
        val gd = GestureDetector(act, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val s = e1 ?: return false
                val dy = e2.rawY - s.rawY
                if (abs(dy) < abs(e2.rawX - s.rawX)) return false
                if (dy > dp(110)) act.closePlayer() else if (dy < -dp(110)) openSound()
                return true
            }
        })
        v.setOnTouchListener { _, e -> gd.onTouchEvent(e); true }
    }

    private fun related(anchor: View) {
        val lib = app.lib.trackMap[p.current?.uri] ?: return
        val m = Menu(anchor)
        app.lib.albumKeyOf(lib.uri)?.let { k -> m.item(S(R.string.go_to_album_2, lib.album), Icons.Album) { act.openRoute("album:$k") } }
        val ar = artistOf(lib)
        m.item(S(R.string.go_to_artist_2, ar), Icons.Person) { act.openRoute("artist:$ar") }
        m.show()
    }

    private fun toggleLyrics() {
        showLyrics = !showLyrics
        updateLyrics()
    }

    private fun showSeek() {
        val s = seeking
        if (s != null) {
            seekOverlay.text = fmtMs((s * p.durationMs).toLong())
            seekOverlay.visibility = if (showLyrics) View.GONE else View.VISIBLE
        } else seekOverlay.visibility = View.GONE
        tick()
    }

    // =====================================================================
    // 表示の更新
    // =====================================================================

    private var outBtn: android.widget.ImageView? = null
    private var outShown = ""

    /** 出力先のアイコン(イヤホンや USB DAC を抜き差ししたら変える) */
    private fun updateOutput() {
        val d = Output.icon(act)
        if (d == outShown) return
        outShown = d
        outBtn?.setIcon(d, col.content, 24)
    }

    fun refresh(m: Int) {
        if (m and Bus.PLAYER != 0) { updateCast(); updateOutput() }
        val cur = p.current ?: return
        val lib = app.lib.trackMap[cur.uri]
        if (cur.id != curId) {
            curId = cur.id
            loadArt(cur.track)
            loadLyrics(cur.track)
        }
        // 音質
        val hi = com.uyatame.ucrt.library.Quality.classOf(cur.track) == QualityClass.HiRes
        hiRes.visibility = if (hi) View.VISIBLE else View.GONE
        quality.text = p.formatText.ifEmpty { com.uyatame.ucrt.library.Quality.badge(cur.track) }
        buildChips()
        title.text = cur.title
        artist.text = cur.artist
        album.text = cur.album
        album.visibility = if (cur.album.isEmpty()) View.GONE else View.VISIBLE
        val fav = lib != null && app.store.isFav(lib.uri)
        val check = lib != null && app.store.isCheck(lib.uri)
        favBtn.setIcon(if (fav) Icons.Favorite else Icons.FavoriteBorder, when { lib == null -> Pal.alpha(col.sub, 0.3f); fav -> col.accent; else -> col.sub })
        favBtn.contentDescription = S(if (fav) R.string.remove_from_favorites else R.string.add_to_favorites)
        checkBtn.setIcon(Icons.Headphones, when { lib == null -> Pal.alpha(col.sub, 0.3f); check -> col.accent; else -> col.sub })
        lyricsBtn.setIcon(Icons.Lyrics, when { showLyrics -> col.accent; lyrics != null -> col.content; else -> Pal.alpha(col.sub, 0.4f) })
        repeatBtn.setIcon(if (p.repeatMode == 2) Icons.RepeatOne else Icons.Repeat, if (p.repeatMode != 0) col.accent else col.sub)
        repeatBtn.contentDescription = S(when (p.repeatMode) { 1 -> R.string.repeat_all; 2 -> R.string.repeat_one; else -> R.string.repeat_off })
        shuffleBtn.setIcon(Icons.Shuffle, if (p.shuffle) col.accent else col.sub)
        playBtn.setIcon(if (p.isPlaying) Icons.Pause else Icons.PlayArrow, col.content, playIcon())
        playBtn.contentDescription = S(if (p.isPlaying) R.string.pause else R.string.play)
        countText.text = S(R.string.label_3, p.index + 1, p.queue.size)
        dimView.animate().alpha(if (p.isPlaying) 0f else if (glass && bgMode == 0) 0.6f else 1f).setDuration(500).start()
        updateTimer()
        if (m and (Bus.STORE or Bus.LIBRARY or Bus.PLAYER) != 0 || m == -1) {
            // 中身が変わったときだけ作り直す(再生・一時停止のたびに、長い再生リストの行を全部作り直さない)。
            // 一覧はどれも作り直すたびに新しいものになるので、同じものかどうかで比べる
            val lib = app.lib.trackMap
            val fav = app.store.favTracks
            val playing = p.current?.uri
            if (m == -1 || fav !== favFor || lib !== favLib || playing != favPlaying) {
                favFor = fav; favLib = lib; favPlaying = playing
                buildFavorites()
            }
            if (m == -1 || p.queue !== queueFor || p.index != queueIndex || m and Bus.LIBRARY != 0) {
                queueFor = p.queue; queueIndex = p.index
                buildQueue()
            } else updateQueueSub()
        }
        tick()
    }

    /** 音質表示の 2 行目: 状態(ソースダイレクト・EQ・USB DAC 直接出力)→ 出力先。状態は補足の色 */
    private fun buildChips() {
        val s = app.prefs
        val head = when {
            s.sourceDirect -> S(R.string.player_source_direct)
            s.eqEnabled -> S(R.string.player_eq, Sound.eqName())
            s.usbDirect -> S(R.string.usb_dac_direct).trim().trimStart('・', '·', ' ')
            else -> null
        }
        statusText.text = (if (head != null) "$head → " else "") + Output.name(act)
        statusText.setTextColor(col.sub)
    }

    private fun updateTimer() {
        if (com.uyatame.ucrt.legacy.ui.Glass.on && timerBtn.background !== timerGlass) timerBtn.tap(22f, glassBg(22f)) { sleepDialog() }
        timerGlass = timerBtn.background
        timerBtn.removeAllViews()
        val at = p.sleepAtMs
        val left = if (at > 0) ((at - SystemClock.elapsedRealtime()) / 60_000L + 1).coerceAtLeast(1) else 0L
        if (left > 0 || p.stopAfterTrack) {
            timerBtn.setPadding(dp(8), 0, dp(12), 0)
            timerBtn.add(icon(act, Icons.Timer, col.accent, 18), w = 18, h = 18, r = 4)
            timerBtn.add(text(act, if (p.stopAfterTrack) S(R.string.end_of_song) else S(R.string.min, left), Type.LabelMedium, col.accent).also { t ->
                // 狭い画面では、右のボタンを押し出さないように縮める
                val room = if (bot.width > 0) (bot.width / com.uyatame.ucrt.legacy.ui.Ui.density).toInt() else 312
                t.maxWidth = dp((room - (if (glass) 208 else 176) - 42).coerceIn(28, 120))
            }, w = WRAP)
        } else {
            timerBtn.setPadding(0, 0, 0, 0)
            timerBtn.add(icon(act, Icons.Timer, col.sub), w = if (glass) 44 else 48, h = if (glass) 44 else 48)
            timerBtn.contentDescription = S(R.string.sleep_timer)
        }
    }

    private var lastTimerMin = -1L
    private var timerGlass: android.graphics.drawable.Drawable? = null
    private var lastPos = ""
    // 最後にお気に入り・再生リストのページを作ったときの中身
    private var favFor: List<String>? = null
    private var favLib: Map<String, LibTrack>? = null
    private var favPlaying: String? = null
    private var queueFor: List<Any>? = null
    private var queueIndex = -2
    private var queueSub: TextView? = null
    private var queueAfter = 0L

    /** 再生リストの見出しの 2 行目(何曲目か・残り時間)。行を作り直さずに、ここだけ入れ直す */
    private fun updateQueueSub() {
        val left = queueAfter + (p.durationMs - p.positionMs).coerceAtLeast(0)
        queueSub?.text = S(R.string.of_left, p.index + 1, p.queue.size, fmtMs(left))
    }
    private var lastLeft = ""

    /** 0.25 秒ごと(再生位置・歌詞) */
    fun tick() {
        val d = p.durationMs.coerceAtLeast(1)
        val frac = seeking ?: (p.positionMs.toFloat() / d).coerceIn(0f, 1f)
        if (!seek.dragging) seek.value = frac
        // 文字は秒が変わったときだけ入れ直す(同じ文字でも入れ直すと、0.25 秒ごとに画面の配置をやり直すため)
        val pos = fmtMs((frac * d).toLong())
        if (pos != lastPos) { lastPos = pos; posText.text = pos }
        val left = "-" + fmtMs(((1f - frac) * d).toLong().coerceAtLeast(0))
        if (left != lastLeft) { lastLeft = left; leftText.text = left }
        val at = p.sleepAtMs
        val m = if (at > 0) (at - SystemClock.elapsedRealtime()) / 60_000L else -1L
        if (m != lastTimerMin) { lastTimerMin = m; updateTimer() }
        tickLyrics()
    }

    // ---- ジャケットと背景 ----

    private fun loadArt(t: LibTrack) {
        val my = ++artGen
        val ref = Actions.artRef(act, t)
        cover.enabledArt = true
        val dm = act.resources.displayMetrics
        cover.bind(ref, maxOf(dm.widthPixels, dm.heightPixels))
        Art.load(act, ref, maxOf(dm.widthPixels, dm.heightPixels)) { b -> if (my == artGen) applyArt(b) }
    }

    /** 今の曲のジャケットの番号(前の曲のジャケットが遅れて届いても、今の曲に使わない) */
    private var artGen = 0
    private var stillGen = 0

    private fun applyArt(b: Bitmap?) {
        val tint = if (b == null) 0xFF2A2B2D.toInt() else runCatching { dominant(b) }.getOrDefault(0xFF2A2B2D.toInt())
        val g = if (b == null) 0xFF2A2B2D.toInt() else calmGround(tint)
        if (bgMode == 0 && glass) {
            // 単色の地を先に出し、ぼかしたものができたら敷く(曲が変わっていたら捨てる)
            tintView.setBackgroundColor(0)
            view.setBackgroundColor(scaleRgb(g, 0.9f))
            val my = ++stillGen
            if (b == null) bgImage.setImageBitmap(null)
            else com.uyatame.ucrt.legacy.ui.Glass.still(b) { s -> if (my == stillGen) bgImage.setImageBitmap(s) }
            return
        }
        when (bgMode) {
            // ジャケット: 上は暗い幕(白の文字が読めるように)、下は地の色に溶かす
            2 -> {
                bgImage.setImageBitmap(b)
                tintView.bgd(GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x73000000, 0x40000000, Pal.alpha(g, 0.75f), g, g)))
            }
            // 和紙: 縮めたジャケットを薄く透かす(地はテーマの色)
            1 -> {
                bgImage.setImageBitmap(b?.let { runCatching { com.uyatame.ucrt.ui.Washi.small(it) }.getOrNull() })
                tintView.setBackgroundColor(0)
            }
            3 -> tintView.setBackgroundColor(0)
            else -> tintView.bgd(GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(g, scaleRgb(g, 0.78f))))
        }
    }

    private fun dominant(src: Bitmap): Int = dominantColor(src)

    // ---- 歌詞 ----

    private fun loadLyrics(t: LibTrack) {
        lyrics = null
        lyricsFor = t.uri
        updateLyrics()
        if (Cue.isCue(t.uri)) return
        Thread({
            val l = runCatching { sidecar(t) }.getOrNull() ?: runCatching { LyricsCore.embedded(act, android.net.Uri.parse(t.uri)) }.getOrNull()
            act.runOnUiThread {
                if (lyricsFor == t.uri) { lyrics = l; updateLyrics(); refresh(0) }
            }
        }, "ucrt-lyrics").start()
    }

    /** 曲と同じフォルダにある同じ名前の .lrc / .txt */
    private fun sidecar(t: LibTrack): Lyrics? {
        val f = Lib.fileOf(t.uri) ?: return null
        val base = f.name.substringBeforeLast('.')
        val dir = f.parentFile ?: return null
        val lrc = dir.listFiles()?.firstOrNull { it.name.equals("$base.lrc", true) }
            ?: dir.listFiles()?.firstOrNull { it.name.equals("$base.txt", true) } ?: return null
        return LyricsCore.parse(LyricsCore.decode(lrc.readBytes()))
    }

    private var nowLine = -1

    private fun updateLyrics() {
        lyricsBox.visibility = if (showLyrics) View.VISIBLE else View.GONE
        coverBox.visibility = if (showLyrics) View.GONE else View.VISIBLE
        val l = lyrics
        if (!showLyrics) return
        if (l == null) {
            val c = vbox(act, Gravity.CENTER_HORIZONTAL)
            c.setPadding(dp(24), dp(24), dp(24), dp(24))
            c.add(icon(act, Icons.Lyrics, col.sub, 40), w = 40, h = 40, b = 12)
            c.add(text(act, S(R.string.no_lyrics_found), Type.TitleMedium, col.content), w = WRAP, b = 6)
            val b = text(act, S(R.string.add_lrc_file_with_same), Type.BodySmall, col.sub, lines = 0)
            b.gravity = Gravity.CENTER
            c.add(b)
            c.add(button(act, S(R.string.back_to_artwork), Btn.Text) { toggleLyrics() }.also { (it.getChildAt(it.childCount - 1) as TextView).setTextColor(col.accent) }, w = WRAP)
            lyricsAdapter.rows = listOf(StaticRow(c))
            return
        }
        nowLine = -1
        lyricsAdapter.rows = l.lines.mapIndexed { i, line -> LyricRow(line, l.synced, i) }
        tickLyrics()
    }

    private inner class LyricRow(val line: LyricLine, val synced: Boolean, val i: Int) : Row(OTHER) {
        override fun create(ctx: android.content.Context): View = text(ctx, "", Type.TitleLarge, col.content, lines = 0)
        override fun bind(v: View) {
            val t = v as TextView
            t.text = line.text.ifEmpty { if (synced) "♪" else "" }
            t.style(if (synced) Type.TitleLarge else Type.BodyLarge, when { !synced -> col.content; i == nowLine -> col.content; else -> Pal.alpha(col.sub, 0.5f) })
            if (i == nowLine) t.bold()
            t.setPadding(dp(8), dp(if (synced) 7 else 2), dp(8), dp(if (synced) 7 else 2))
            if (synced) t.tap(8f) { p.seek(line.timeMs) } else { t.setOnClickListener(null); t.isClickable = false; t.bgd(null) }
        }
    }

    private fun tickLyrics() {
        val l = lyrics ?: return
        if (!showLyrics || !l.synced) return
        val pos = p.positionMs + 250
        val now = l.lines.indexOfLast { it.timeMs <= pos }
        if (now != nowLine) {
            nowLine = now
            lyricsAdapter.notifyDataSetChanged()
            if (now >= 0) lyricsList.smoothScrollToPositionFromTop((now - 2).coerceAtLeast(0), dp(32))
        }
    }

    // =====================================================================
    // お気に入り・再生リストのページ
    // =====================================================================

    /** 再生画面の一覧の行(本家の PanelRow) */
    private inner class PanelRow(val t: LibTrack, val active: Boolean, val onClick: () -> Unit, val handle: ((View) -> Unit)?, val trailing: Pair<String, () -> Unit>?, val trailColor: Int) : Row(PANEL) {
        override fun create(ctx: android.content.Context): View {
            val r = hbox(ctx)
            r.setPadding(dp(4), dp(6), 0, dp(6))
            r.add(icon(ctx, Icons.DragHandle, col.sub), w = 40, h = 40)
            r.add(ArtView(ctx, 6f), w = 44, h = 44, r = 12)
            val c = vbox(ctx)
            c.add(text(ctx, "", Type.BodyLarge, col.content))
            c.add(text(ctx, "", Type.BodySmall, col.sub))
            r.add(c, w = 0, weight = 1f)
            r.add(text(ctx, "", Type.LabelMedium, col.sub), w = WRAP, l = 6, r = 6)
            r.add(icon(ctx, Icons.Close, col.sub), w = 48, h = 48)
            return r
        }

        override fun bind(v: View) {
            val r = v as LinearLayout
            val hd = r.getChildAt(0)
            hd.visibility = if (handle != null) View.VISIBLE else View.GONE
            handle?.invoke(hd)
            val art = r.getChildAt(1) as ArtView
            art.enabledArt = app.prefs.listArt
            art.bind(Actions.artRef(act, t), dp(44))
            art.playing = active
            val c = r.getChildAt(2) as LinearLayout
            val tt = c.getChildAt(0) as TextView
            tt.text = t.title
            if (active) tt.bold() else tt.style(Type.BodyLarge, col.content)
            (c.getChildAt(1) as TextView).text = t.artist
            (r.getChildAt(3) as TextView).text = fmtMs(t.durationMs)
            val tr = r.getChildAt(4) as ImageView
            if (trailing != null) {
                tr.visibility = View.VISIBLE
                tr.setIcon(trailing.first, trailColor)
                tr.tap(oval = true) { trailing.second() }
            } else tr.visibility = View.GONE
            r.bgd(pressBg(if (active) rounded(col.panel, 12f) else null, 12f, if (ambient) 0x33FFFFFF else Pal.alpha(Pal.onSurface, 0.12f)))
            r.isClickable = true
            r.setOnClickListener { onClick() }
        }
    }

    private fun buildFavorites() {
        val map = app.lib.trackMap
        val songs = app.store.favTracks.mapNotNull { map[it] }
        val playing = p.current?.uri
        if (songs.isEmpty()) {
            val c = vbox(act, Gravity.CENTER_HORIZONTAL)
            c.setPadding(dp(32), dp(96), dp(32), dp(32))
            c.add(icon(act, Icons.FavoriteBorder, col.sub, 48), w = 48, h = 48, b = 12)
            c.add(text(act, S(R.string.no_favorite_songs_yet), Type.TitleMedium, col.content), w = WRAP, b = 6)
            val b = text(act, S(R.string.tap_heart_in_player_to), Type.BodySmall, col.sub, lines = 0)
            b.gravity = Gravity.CENTER
            c.add(b)
            favPage.setRows(listOf(StaticRow(c)))
            return
        }
        val rows = ArrayList<Row>()
        val head = hbox(act)
        head.setPadding(dp(4), dp(8), 0, dp(8))
        val hc = vbox(act)
        hc.add(text(act, S(R.string.favorite_songs), Type.TitleMedium, col.content))
        hc.add(text(act, S(R.string.songs_4, songs.size), Type.BodySmall, col.sub))
        head.add(hc, w = 0, weight = 1f)
        head.add(iconButton(act, Icons.Shuffle, S(R.string.shuffle_2), col.content) { Actions.playTracks(songs, 0, true) }, w = 48, h = 48)
        head.add(iconButton(act, Icons.PlayArrow, S(R.string.play), col.content) { Actions.playTracks(songs, 0) }, w = 48, h = 48)
        rows.add(StaticRow(head))
        songs.forEachIndexed { i, t ->
            rows.add(PanelRow(t, t.uri == playing, { Actions.playTracks(songs, i) }, null, Icons.Favorite to { Actions.toggleFav(act, t.uri) }, col.accent))
        }
        favPage.pad(dp(12), 0, dp(12), dp(24))
        favPage.setRows(rows)
    }

    private var queueScrolled = false

    private fun buildQueue() {
        val q = p.queue
        val rows = ArrayList<Row>()
        val head = hbox(act)
        head.setPadding(dp(8), dp(8), 0, dp(8))
        val hc = vbox(act)
        queueAfter = q.drop(p.index + 1).sumOf { it.track.durationMs }
        hc.add(text(act, S(R.string.queue), Type.TitleMedium, col.content))
        hc.add(text(act, "", Type.BodySmall, col.sub).also { queueSub = it })
        updateQueueSub()
        head.add(hc, w = 0, weight = 1f)
        if (q.isNotEmpty()) head.add(iconButton(act, Icons.PlaylistAdd, S(R.string.save_as_playlist), col.content) { saveQueue() }, w = 48, h = 48)
        if (p.index < q.lastIndex) head.add(iconButton(act, Icons.Delete, S(R.string.clear_upcoming), col.content) {
            val d = UDialog(act).title(S(R.string.clear_songs_after_this_one))
            d.button(S(R.string.cancel)) { d.dismiss() }
            d.button(S(R.string.clear)) { p.clearUpcoming(); d.dismiss() }
            d.show()
        }, w = 48, h = 48)
        rows.add(StaticRow(head))
        q.forEachIndexed { i, it ->
            rows.add(PanelRow(it.track, i == p.index, { p.jumpTo(i) }, { h -> Drag.attach(queuePage.list, h, i + 1) { a, b -> p.move(a - 1, b - 1) } },
                Icons.Close to { removeFromQueue(i) }, col.sub))
        }
        queuePage.pad(dp(8), 0, dp(8), dp(24))
        queuePage.setRows(rows)
        if (!queueScrolled) { queueScrolled = true; queuePage.list.setSelection(p.index.coerceAtLeast(0)) }
    }

    private fun saveQueue() {
        val name = java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
        val d = UDialog(act).title(S(R.string.save_as_playlist)).message(S(R.string.saves_songs_in_queue_except))
        val f = field(act, name, S(R.string.name))
        d.view(f)
        d.button(S(R.string.cancel)) { d.dismiss() }
        d.button(S(R.string.save)) {
            val n = f.text.toString()
            if (n.isNotBlank()) { Actions.createPlaylist(act, n, p.queue.map { it.uri }.filter { !it.startsWith("cd:") }); d.dismiss() }
        }
        d.show()
    }

    // =====================================================================
    // 音量・スリープタイマー・操作ガイド
    // =====================================================================

    private fun volume() = Volume.sheet(act)

    /** 再生リストから 1 曲外す。再生中でない曲なら「元に戻す」を出す(本家と同じ) */
    private fun removeFromQueue(i: Int) {
        val item = p.queue.getOrNull(i) ?: return
        val wasCurrent = i == p.index
        val origAt = p.original.indexOfFirst { it.id == item.id }
        p.removeAt(i)
        if (!wasCurrent && p.current != null) act.snackAction(S(R.string.removed_from_queue), S(R.string.undo)) { p.insertAt(i, item, origAt) }
    }

    private fun sleepDialog() {
        val at = p.sleepAtMs
        val left = if (at > 0) ((at - SystemClock.elapsedRealtime()) / 60_000L + 1).coerceAtLeast(1) else 0L
        val d = UDialog(act).title(S(R.string.sleep_timer))
        d.message(when {
            p.stopAfterTrack -> S(R.string.stops_at_end_of_this)
            left > 0 -> S(R.string.stops_in_about_min, left)
            else -> S(R.string.pauses_playback_after_selected_time)
        }, Pal.primary)
        for (m in listOf(15, 30, 45, 60, 90, 120)) {
            val t = text(act, S(R.string.min_2, m), Type.BodyLarge)
            t.setPadding(dp(8), dp(12), dp(8), dp(12))
            t.tap(8f, null, onDark = false) { p.setSleep(m); d.dismiss() }
            d.view(t)
        }
        val e = text(act, S(R.string.at_end_of_this_song), Type.BodyLarge)
        e.setPadding(dp(8), dp(12), dp(8), dp(12))
        e.tap(8f, null, onDark = false) { p.stopAtTrackEnd(true); d.dismiss() }
        d.view(e)
        // 止める前に少しずつ音を小さくする(本家と同じ)
        d.view(switchRow(act, S(R.string.sleep_fade), S(R.string.sleep_fade_desc), app.prefs.sleepFade) {
            app.prefs.set("sleepFade", it)
            p.sleepFade = it
        })
        d.button(S(R.string.close)) { d.dismiss() }
        if (left > 0 || p.stopAfterTrack) d.button(S(R.string.turn_off_timer)) { p.setSleep(0); d.dismiss() }
        d.show()
    }

    private fun guide() {
        val rows = listOf(
            S(R.string.swipe_artwork_left_or_right) to S(R.string.previous_next_song),
            S(R.string.tap_artwork) to S(R.string.show_or_hide_lyrics),
            S(R.string.swipe_screen_left_or_right) to S(R.string.favorites_queue),
            S(R.string.swipe_down) to S(R.string.close_player),
            S(R.string.swipe_up) to S(R.string.sound_settings),
            S(R.string.tap_title) to S(R.string.go_to_album_or_artist),
            S(R.string.swipe_mini_player_left_or) to S(R.string.previous_next_song),
            S(R.string.drag_handle_in_queue) to S(R.string.reorder_songs),
            S(R.string.long_press_song_or_album) to S(R.string.play_next_favorites_playlists_and),
        )
        val d = UDialog(act).title(S(R.string.gesture_guide))
        for ((k, v) in rows) {
            val c = vbox(act)
            c.setPadding(0, dp(6), 0, dp(6))
            c.add(text(act, k, Type.LabelLarge, Pal.primary))
            c.add(text(act, v, Type.BodyMedium, Pal.onSurface, lines = 0))
            d.view(c)
        }
        d.close(S(R.string.close))
        d.show()
    }

    /** 戻るボタン: 左右のページを表示中なら、再生中のページへ */
    fun back(): Boolean {
        if (pager.page != 1) { pager.go(1); return true }
        return false
    }

    /** 画面から外すとき: 遅れて届くジャケットと歌詞を使わない */
    fun dispose() { artGen++; stillGen++; lyricsFor = "" }
}

/** 再生操作のボタンの並び(本家と同じ。壊れた値なら初めの並び) */
fun controlOrder(v: String?): String = if (v != null && v.length == 5 && v.toSet() == "RPXNS".toSet()) v else "SPXNR"

/** ジャケットの代表色(本家の dominantColor と同じ。ロック画面でも使う) */
fun dominantColor(src: Bitmap): Int {
    val small = Bitmap.createScaledBitmap(src, 24, 24, true)
    val hsv = FloatArray(3)
    var r = 0.0; var g = 0.0; var b = 0.0; var w = 0.0
    for (y in 0 until small.height) for (x in 0 until small.width) {
        val c = small.getPixel(x, y)
        Color.colorToHSV(c, hsv)
        val wt = 0.05 + hsv[1] * hsv[2]
        r += Color.red(c) * wt; g += Color.green(c) * wt; b += Color.blue(c) * wt; w += wt
    }
    if (small !== src) small.recycle()
    if (w <= 0) return 0xFF2A2A2A.toInt()
    val avg = Color.rgb((r / w).toInt(), (g / w).toInt(), (b / w).toInt())
    Color.colorToHSV(avg, hsv)
    hsv[1] = hsv[1].coerceAtMost(0.75f)
    hsv[2] = hsv[2].coerceIn(0.32f, 0.58f)
    return Color.HSVToColor(hsv)
}

/** 色の明るさ(相対輝度) */
private fun luminanceOf(c: Int): Double {
    fun ch(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }
    return 0.2126 * ch((c shr 16) and 0xFF) + 0.7152 * ch((c shr 8) and 0xFF) + 0.0722 * ch(c and 0xFF)
}

/** 色を k 倍に暗くする */
fun scaleRgb(c: Int, k: Float): Int =
    Color.rgb((((c shr 16) and 0xFF) * k).toInt(), (((c shr 8) and 0xFF) * k).toInt(), ((c and 0xFF) * k).toInt())

/** Calm のアンビエントの地: 明るさが上限(相対輝度 0.065)を超えるときだけ暗くする(本家の calmGround と同じ) */
fun calmGround(tint: Int): Int {
    var c = tint or (0xFF shl 24)
    var i = 0
    while (luminanceOf(c) > 0.065 && i < 40) { c = scaleRgb(c, 0.93f); i++ }
    return c
}
