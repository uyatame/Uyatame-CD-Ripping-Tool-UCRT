package com.uyatame.ucrt.legacy

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.uyatame.ucrt.R
import com.uyatame.ucrt.S
import com.uyatame.ucrt.legacy.compat.Api21
import com.uyatame.ucrt.legacy.compat.Api23
import com.uyatame.ucrt.legacy.compat.Insets20
import com.uyatame.ucrt.legacy.ui.Glass
import com.uyatame.ucrt.legacy.ui.GlassDock
import com.uyatame.ucrt.legacy.ui.GlassStack
import com.uyatame.ucrt.legacy.ui.ArtView
import com.uyatame.ucrt.legacy.ui.Icons
import com.uyatame.ucrt.legacy.ui.MATCH
import com.uyatame.ucrt.legacy.ui.Pal
import com.uyatame.ucrt.legacy.ui.ProgressBarView
import com.uyatame.ucrt.legacy.ui.Type
import com.uyatame.ucrt.legacy.ui.WRAP
import com.uyatame.ucrt.legacy.ui.add
import com.uyatame.ucrt.legacy.ui.bgd
import com.uyatame.ucrt.legacy.ui.dp
import com.uyatame.ucrt.legacy.ui.hbox
import com.uyatame.ucrt.legacy.ui.icon
import com.uyatame.ucrt.legacy.ui.iconButton
import com.uyatame.ucrt.legacy.ui.rounded
import com.uyatame.ucrt.legacy.ui.setIcon
import com.uyatame.ucrt.legacy.ui.tap
import com.uyatame.ucrt.legacy.ui.text
import com.uyatame.ucrt.legacy.ui.vbox
import kotlin.math.abs

/**
 * UCRT Legacy の画面(本家の App と同じ作り)。
 * 下のタブ(ライブラリ・ディスク・設定)、取り込みの帯、ミニプレーヤー、全画面の再生画面。
 * 横向きでは、下のタブの代わりに左のレールで切り替える
 */
class LegacyActivity : Activity() {
    val app: LegacyApp get() = LegacyApp.app
    private val main = Handler(Looper.getMainLooper())

    lateinit var root: FrameLayout; private set
    private lateinit var content: FrameLayout
    private lateinit var bottom: LinearLayout
    private var rail: LinearLayout? = null
    private var navBar: LinearLayout? = null
    private var miniBox: LinearLayout? = null
    private var miniArt: ArtView? = null
    private var miniTitle: TextView? = null
    private var miniSub: TextView? = null
    private var miniPlay: android.widget.ImageView? = null
    private var miniProgress: ProgressBarView? = null
    private var snackView: LinearLayout? = null
    private var snackText: TextView? = null
    private var snackAct: TextView? = null
    var ripBar: View? = null
    /** 中身に重なる下の帯の高さ(px。ガラスのときだけ) */
    private var bottomInset = 0

    /** 今のタブ(0 = ライブラリ、1 = ディスク、2 = 設定、3 = アプリ。アプリは UCRT Legacy をホーム画面にしているときだけ) */
    var tab = 0; private set
    /** UCRT Legacy が今の既定のホーム画面か(画面に戻ってくるたびに確かめる) */
    private var isHome = false
    /** ライブラリの行き先(本家の libStack と同じ文字列) */
    val libStack = ArrayList<String>()
    /** 設定のページ(0 = トップ) */
    var settingsPage = 0
    private var page: Page? = null
    private var pageKey = ""
    private val scroll = HashMap<String, IntArray>()
    /** 全画面の再生画面 */
    private var nowPlaying: NowPlayingView? = null
    private val unsubs = ArrayList<() -> Unit>()

    // ---- 曲を選ぶ(まとめてプレイリストへ) ----
    var selecting = false; private set
    val selected = LinkedHashSet<String>()
    var selectionPool: List<com.uyatame.ucrt.library.LibTrack>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        lastDiscEvent = Disc.discEvent
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        isHome = AppsPage.isDefaultHome(this)
        savedInstanceState?.let {
            tab = it.getInt("tab")
            settingsPage = it.getInt("settingsPage")
            it.getStringArrayList("libStack")?.let { s -> libStack.addAll(s) }
        }
        if (tab == 3 && !isHome) tab = 0
        // ホームボタンで起動された(ホーム画面のとき)ら、前の画面を戻さず、最初の画面(ライブラリのトップ)から
        if (isHomeIntent(intent)) { tab = 0; libStack.clear(); settingsPage = 0 }
        com.uyatame.ucrt.legacy.ui.Ui.init(this)
        build()
        // 通知を押して始まったときは、再生画面を開く(すでに開いているときは onNewIntent に来る)
        if (savedInstanceState == null && intent?.getBooleanExtra("openPlayer", false) == true) {
            if (app.player.current != null) openPlayer(false) else openWhenReady = true
        }
        // 新しい Android(Android 16 から。この版向けに作ったアプリ)では、戻る操作で onBackPressed が呼ばれず、
        // 画面がすぐ閉じてしまうので、戻る操作を直接受け取る(何も開いていなければ、本家と同じく裏に回す)
        if (Build.VERSION.SDK_INT >= 33) com.uyatame.ucrt.legacy.compat.Api33.onBack(this) { if (!handleBack() && !isHome) moveTaskToBack(true) }
        unsubs += Bus.on(-1) { m -> onEvent(m) }
        app.player.onError = { snack(it) }
        Permissions.ask(this)
        CrashLog.showIfAny(this)
        // 設定の「起動時に更新を確認」(アプリを起動して 1 回だけ)
        Update.check(this, false)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab", tab)
        out.putInt("settingsPage", settingsPage)
        out.putStringArrayList("libStack", ArrayList(libStack))
    }

    override fun onResume() {
        super.onResume()
        // ホーム画面にした・やめたときに、サイレントモードを合わせる
        Silent.sync(this)
        current = this
        Disc.scan()
        // ホーム画面の設定が変わっていたら、下のタブ(「アプリ」の有無)を作り直す
        val home = AppsPage.isDefaultHome(this)
        if (home != isHome) {
            isHome = home
            if (!home && tab == 3) tab = 0
            build()
        }
        // カメラ・決済アプリなどに音を取られて止まっていたら、続きを再生する
        app.player.resumeAfterInterruption()
        if (Burn.session != null) Burn.dialog()
        keepOn()
    }

    /** 取り込み中は画面を消さない(設定がオンのとき) */
    private fun keepOn() {
        val on = Disc.busy && app.prefs.keepScreenOn
        if (on) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onDestroy() {
        if (current === this) { current = null; Glass.onOverlay = null }
        unsubs.forEach { it() }
        Burn.leave(this)
        page?.dispose()
        app.player.onError = null
        super.onDestroy()
    }

    override fun onPause() {
        super.onPause()
        app.writeResume()
    }

    // 再生位置などの表示の更新(0.25 秒ごと)は、画面が見えている間だけ。
    // 画面を消している間・ほかのアプリの間は止め、戻ったらすぐに今の位置を出す
    override fun onStart() {
        super.onStart()
        main.removeCallbacks(tick)
        main.post(tick)
    }

    override fun onStop() {
        main.removeCallbacks(tick)
        super.onStop()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        com.uyatame.ucrt.legacy.ui.Ui.init(this) // 画面の大きさ・文字の大きさが変わっていることがある
        // 向きが変わったら、並びを作り直す(横向きでは左のレール)
        val wasPlayer = nowPlaying != null
        savePageScroll()
        build()
        if (wasPlayer) openPlayer(false)
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        app.lib.refresh(false)
        Bus.emit(Bus.LIBRARY)
    }

    /** 横向き(幅が高さより広い) */
    val landscape: Boolean get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /** タブレットモード(設定: 0 = 画面の大きさで決める、1 = オン、2 = オフ) */
    val tablet: Boolean get() = when (app.prefs.sp.getInt("tabletMode", 0)) {
        1 -> true
        2 -> false
        else -> resources.configuration.smallestScreenWidthDp >= 600
    }

    /** 下のタブの代わりに左のレールで切り替えるか(横向き・タブレットモード) */
    val useRail: Boolean get() = landscape || tablet

    /** タブレットモードで幅が広ければ、再生画面を右に出したままにする */
    private val wantPane: Boolean get() = tablet && resources.configuration.screenWidthDp >= 840 && app.player.current != null

    /** 右に出したままの再生画面の幅(dp。出していなければ 0) */
    val paneWidthDp: Int get() = if (paneView != null) (resources.configuration.screenWidthDp * 0.36f).toInt().coerceIn(340, 440) else 0
    private var paneView: NowPlayingView? = null

    // =====================================================================
    // 画面の組み立て
    // =====================================================================

    private fun build() {
        Pal.apply(this, app.prefs.themeMode, app.prefs.themeColor, app.prefs.textColor)
        themeSig = app.prefs.let { "${it.themeMode}/${it.themeColor}/${it.textColor}/${it.appBg}/${it.navLabels}/${it.look}/${it.glassContrast}/${it.glassStill}" }
        layoutSig = "$tablet/${app.prefs.sp.getBoolean("hideNavBar", false)}/${app.prefs.sp.getBoolean("hideStatusBar", false)}"
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Pal.surface))
        // 背景は画面いっぱい(状態バーなどの下まで)に敷き、中身(root)はその上に重ねて、バーと切り欠きの分だけ内側に寄せる
        val frame = FrameLayout(this)
        frame.setBackgroundColor(Pal.surface)
        root = FrameLayout(this)
        // 背景「和紙」(本家と同じ): 地の色の上に、とても小さく縮めた再生中の曲のジャケットを 12% だけ透かし、和紙の繊維を重ねる
        washiArt = null
        washiKey = null
        if (app.prefs.appBg == 0) {
            val art = android.widget.ImageView(this)
            art.scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            // (View の alpha だと描くたびに裏の面を作って重いので、画像そのものの濃さで薄くする)
            @Suppress("DEPRECATION")
            art.setAlpha(31)
            frame.add(art, h = MATCH)
            washiArt = art
            val fiber = View(this)
            val tile = android.graphics.drawable.BitmapDrawable(resources, com.uyatame.ucrt.ui.Washi.fiber(Pal.dark))
            tile.setTileModeXY(android.graphics.Shader.TileMode.REPEAT, android.graphics.Shader.TileMode.REPEAT)
            fiber.bgd(tile)
            frame.add(fiber, h = MATCH)
        }
        frame.add(root, h = MATCH)
        systemBars(false)
        content = FrameLayout(this)
        bottom = vbox(this)
        bottomInset = 0
        // Liquid Glass: 下部バーとミニプレーヤーを、中身の上に浮かぶカプセルにする(中身はその下まで流れる)
        dock = null
        val glass = if (Glass.on) GlassStack(this) { _, b -> bottomInset = b; page?.onBottomInset(b) } else null
        if (glass != null) {
            val d = GlassDock(this)
            dock = d
            content = ScrollWatch(this) { down -> d.shrink(down) }
            glass.set(content, bottom = d)
        }
        Glass.onOverlay = { dock?.hide(it) }
        val shell: LinearLayout
        paneView?.dispose()
        paneView = null
        nowPlaying?.dispose()
        if (useRail) {
            shell = hbox(this, Gravity.TOP)
            rail = buildRail()
            shell.add(rail!!, w = 80, h = MATCH)
            val col = vbox(this)
            if (glass == null) {
                col.add(content, h = 0, weight = 1f)
                col.add(bottom)
            }
            shell.add(glass ?: col, w = 0, h = MATCH, weight = 1f)
            navBar = null
            if (wantPane) {
                val pv = NowPlayingView(this, inPane = true)
                paneView = pv
                shell.add(pv.view, w = paneWidthDp, h = MATCH)
            }
        } else {
            shell = vbox(this)
            if (glass != null) shell.add(glass, h = MATCH) else {
                shell.add(content, h = 0, weight = 1f)
                shell.add(bottom)
            }
            rail = null
        }
        root.add(shell, h = MATCH)
        shellView = shell
        buildBottom()
        val snack = hbox(this)
        snack.bgd(rounded(Pal.inverseSurface, 4f))
        snack.setPadding(dp(16), dp(4), dp(8), dp(4))
        snack.minimumHeight = dp(48)
        val st = text(this, "", Type.BodyMedium, Pal.inverseOnSurface, lines = 3)
        st.setPadding(0, dp(10), 0, dp(10))
        snack.add(st, w = 0, weight = 1f)
        val sa = text(this, "", Type.LabelLarge, if (Pal.dark) Pal.onPrimary else Pal.primaryContainer)
        sa.setPadding(dp(12), dp(12), dp(12), dp(12))
        snack.add(sa, w = WRAP)
        snack.visibility = View.GONE
        root.add(snack, h = WRAP, l = 12, r = 12, b = 96, gravity = Gravity.BOTTOM)
        snackView = snack; snackText = st; snackAct = sa
        setContentView(frame)
        applySys()
        if (Build.VERSION.SDK_INT >= 20) Insets20.watch(frame) { r -> if (r != sys) { sys.set(r); applySys() } }
        applyNavBar()
        nowPlaying = null
        pageKey = ""
        show()
        // 向きが変わっても、編集中の画面はそのまま出しておく
        for (o in overlays) {
            (o.holder.parent as? ViewGroup)?.removeView(o.holder)
            root.addView(o.holder, root.indexOfChild(snack), FrameLayout.LayoutParams(MATCH, MATCH))
        }
    }

    /** 状態バー・ナビゲーションバー・切り欠きの幅(px。Android 14 までは、たいてい 0) */
    private val sys = android.graphics.Rect()
    private var shellView: View? = null

    /** 重なりの分だけ、中身を内側に寄せる(背景は寄せない) */
    private fun applySys() {
        shellView?.setPadding(sys.left, sys.top, sys.right, sys.bottom)
        nowPlaying?.insets(sys)
        for (o in overlays) o.holder.setPadding(sys.left, sys.top, sys.right, sys.bottom)
    }

    /**
     * 状態バーとナビゲーションバーの色。dark: 暗い地の画面(再生画面)を出している。
     * ボタンや文字を暗い色にできない版(状態バーは Android 5、ナビゲーションバーは 7 まで)では、明るいテーマでも黒にする
     */
    fun systemBars(dark: Boolean) {
        val light = !dark && !Pal.dark
        if (Build.VERSION.SDK_INT >= 21) {
            val black = 0xFF000000.toInt()
            Api21.statusBar(window, if (dark || (light && Build.VERSION.SDK_INT < 23)) black else Pal.surface)
            Api21.navBar(window, if (dark || (light && Build.VERSION.SDK_INT < 26)) black else Pal.container)
        }
        if (Build.VERSION.SDK_INT >= 23) Api23.lightStatusBar(root, light)
        if (Build.VERSION.SDK_INT >= 26) com.uyatame.ucrt.legacy.compat.Api26.lightNavBar(root, light)
    }

    private val tabs: List<Triple<String, String, Int>>
        get() = listOf(
            Triple(Icons.Library, S(R.string.library), 0),
            Triple(Icons.Album, S(R.string.disc), 1),
            Triple(Icons.Settings, S(R.string.settings), 2),
        ) + if (isHome) listOf(Triple(Icons.Grid, S(R.string.apps), 3)) else emptyList()

    /**
     * 下のタブ(本家の CalmNavBar): 地の色の上に細い線、選んだタブは差し色の薄い面とアイコン。
     * 名前は設定で出すときだけ(出さないときは、長押しで名前を出す)
     */
    private fun buildNav(): LinearLayout {
        val outer = vbox(this)
        outer.setBackgroundColor(Pal.surface)
        val line = View(this)
        line.setBackgroundColor(Pal.outlineVariant)
        outer.add(line, h = 1)
        val off = Pal.onSurfaceVariant
        val labels = app.prefs.navLabels
        val bar = hbox(this, Gravity.CENTER)
        for ((ic, label, i) in tabs) {
            val item = vbox(this, Gravity.CENTER)
            val pill = FrameLayout(this)
            val sel = tab == i
            pill.bgd(rounded(if (sel) Pal.primaryContainer else 0, 16f))
            pill.add(icon(this, ic, if (sel) Pal.primary else off, 24), w = 24, h = 24, gravity = Gravity.CENTER)
            item.add(pill, w = 56, h = 32)
            if (labels) item.add(text(this, label, Type.LabelMedium, if (sel) Pal.onSurface else off), w = WRAP, t = 4)
            item.contentDescription = label
            item.minimumHeight = dp(if (labels) 72 else 64)
            item.tap(0f) { onTab(i) }
            if (!labels) item.setOnLongClickListener { snack(label); true }
            bar.add(item, w = 0, weight = 1f)
        }
        outer.add(bar)
        return outer
    }

    /** 横向きの左のレール(本家の NavigationRail) */
    private fun buildRail(): LinearLayout {
        // 本家の横向きのレール(Calm): 平らな地と右の線。選んだタブは差し色の薄い面
        val bar = vbox(this, Gravity.CENTER)
        bar.bgd(android.graphics.drawable.LayerDrawable(arrayOf(
            android.graphics.drawable.ColorDrawable(Pal.outlineVariant),
            android.graphics.drawable.ColorDrawable(Pal.surface),
        )).apply { setLayerInset(1, 0, 0, dp(1), 0) })
        for ((ic, label, i) in tabs) {
            val item = vbox(this, Gravity.CENTER)
            val pill = FrameLayout(this)
            val sel = tab == i
            pill.bgd(rounded(if (sel) Pal.primaryContainer else 0, 16f))
            pill.add(icon(this, ic, if (sel) Pal.primary else Pal.onSurfaceVariant, 24), w = 24, h = 24, gravity = Gravity.CENTER)
            item.add(pill, w = 56, h = 32)
            item.add(text(this, label, Type.LabelMedium, if (sel) Pal.onSurface else Pal.onSurfaceVariant), w = WRAP, t = 4)
            item.setPadding(0, dp(6), 0, dp(10))
            item.tap(0f) { onTab(i) }
            bar.add(item, w = MATCH)
        }
        return bar
    }

    /** 下に浮かぶカプセル(Liquid Glass のとき) */
    private var dock: GlassDock? = null
    /** 前に選んでいたタブ(泡をそこから流す) */
    private var bubbleFrom = -1

    /** 中身が流れた向きを見る入れ物(下へ流すと true。触るのを横取りはしない) */
    private class ScrollWatch(ctx: android.content.Context, private val onDir: (Boolean) -> Unit) : FrameLayout(ctx) {
        private var y0 = 0f
        private var dir = 0
        private val l = android.view.ViewTreeObserver.OnScrollChangedListener { if (dir != 0) { onDir(dir > 0); dir = 0 } }
        override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { y0 = e.y; dir = 0 }
                android.view.MotionEvent.ACTION_MOVE -> { val d = e.y - y0; if (abs(d) > dp(24)) { dir = if (d < 0) 1 else -1; y0 = e.y } }
            }
            return super.dispatchTouchEvent(e)
        }
        override fun onAttachedToWindow() { super.onAttachedToWindow(); viewTreeObserver.addOnScrollChangedListener(l) }
        override fun onDetachedFromWindow() { viewTreeObserver.removeOnScrollChangedListener(l); super.onDetachedFromWindow() }
    }

    /** Liquid Glass の下部バーの中身(アイコンだけ。選んだタブに泡) */
    private fun buildGlassTabs(): View {
        val list = tabs
        val to = list.indexOfFirst { it.third == tab }.coerceAtLeast(0)
        val from = if (bubbleFrom in list.indices) bubbleFrom else to
        bubbleFrom = to
        val row = com.uyatame.ucrt.legacy.ui.GlassTabs(this, list.size, from, to)
        val labels = app.prefs.navLabels
        for ((ic, label, i) in list) {
            val item = vbox(this, Gravity.CENTER)
            val sel = tab == i
            item.add(icon(this, ic, if (sel) Pal.primary else Pal.onSurface, if (labels) 22 else 24), w = 24, h = 24)
            if (labels) item.add(text(this, label, Type.LabelMedium, if (sel) Pal.onSurface else Glass.sub), w = WRAP, t = 2)
            item.contentDescription = label
            item.isSelected = sel
            item.isClickable = true
            item.setOnClickListener { onTab(i) }
            if (!labels) item.setOnLongClickListener { snack(label); true }
            row.add(item, w = 0, h = MATCH, weight = 1f)
        }
        return row
    }

    private fun buildBottom() {
        val d = dock
        if (d != null) {
            bottom.removeAllViews()
            ripBar = Rip.bar(this)?.also { it.bgd(rounded(Pal.primaryContainer, 28f)) }
            buildMini()
            val now = tabs.firstOrNull { it.third == tab }
            val dot = if (now == null) null else icon(this, now.first, Pal.primary, 24).also { v ->
                v.contentDescription = now.second
                v.setOnClickListener { d.shrink(false) }
            }
            d.set(if (useRail) null else buildGlassTabs(), dot, listOfNotNull(miniBox, ripBar))
            if (useRail) refreshRail()
            return
        }
        bottom.removeAllViews()
        ripBar = Rip.bar(this)?.also { bottom.add(it) }
        buildMini()
        if (!useRail) {
            navBar = buildNav()
            bottom.add(navBar!!)
        } else refreshRail()
    }

    private fun refreshRail() {
        val r = rail ?: return
        val parent = r.parent as ViewGroup
        val idx = parent.indexOfChild(r)
        parent.removeView(r)
        rail = buildRail()
        parent.addView(rail, idx, LinearLayout.LayoutParams(dp(80), MATCH))
    }

    // ---- ミニプレーヤー(本家の MiniPlayer。左右にスワイプで前後の曲) ----

    private fun buildMini() {
        val p = app.player
        val cur = p.current
        // 右に再生画面を出しているときは、ミニプレーヤーはいらない
        if (cur == null || paneView != null) { miniBox = null; return }
        val box = vbox(this)
        // 本家のミニプレーヤー(Calm): 地の色より一段明るい面
        val cap = dock != null
        if (cap) box.bgd(Glass.pane(radiusDp = 28f, floating = true)) else box.setBackgroundColor(Pal.containerLow)
        val prog = ProgressBarView(this, 0f, 2)
        prog.trackColor = Pal.secondaryContainer
        // (カプセルでは、進み具合を下の縁に細く出す)
        if (!cap) box.add(prog)
        val row = hbox(this)
        if (cap) row.setPadding(dp(8), dp(4), dp(8), 0) else row.setPadding(dp(12), dp(8), dp(4), dp(8))
        val art = ArtView(this, if (cap) 20f else 6f)
        if (cap) row.add(art, w = 40, h = 40, r = 12) else row.add(art, w = 44, h = 44, r = 12)
        val col = vbox(this)
        val t = text(this, cur.title, Type.TitleSmall)
        val s = text(this, cur.artist, Type.BodySmall, Glass.sub)
        col.add(t); col.add(s)
        row.add(col, w = 0, weight = 1f)
        val play = iconButton(this, if (p.isPlaying) Icons.Pause else Icons.PlayArrow, S(R.string.play), Pal.onSurface) { p.toggle() }
        row.add(play, w = if (cap) 44 else 48, h = if (cap) 44 else 48)
        row.add(iconButton(this, Icons.SkipNext, S(R.string.next_track), Pal.onSurface) { p.next() }, w = if (cap) 44 else 48, h = if (cap) 44 else 48)
        box.add(row)
        if (cap) box.add(prog, l = 28, r = 28, t = 3)
        box.isClickable = true
        box.setOnClickListener { openPlayer(true) }
        swipe(row, onLeft = { p.next() }, onRight = { p.prev(fromSwipe = true) }, onTap = { openPlayer(true) })
        if (!cap) bottom.addView(box, if (ripBar != null) 1 else 0)
        miniBox = box; miniArt = art; miniTitle = t; miniSub = s; miniPlay = play; miniProgress = prog
        updateMini()
        main.removeCallbacks(tick)
        main.post(tick)
    }

    /** 和紙に透かすジャケット(曲が変わったときだけ読み直す) */
    private var washiArt: android.widget.ImageView? = null
    private var washiKey: String? = null

    private fun updateWashi() {
        val v = washiArt ?: return
        val cur = app.player.current
        val key = cur?.track?.uri
        if (key == washiKey) return
        washiKey = key
        if (cur == null) { v.setImageBitmap(null); return }
        Art.load(this, Actions.artRef(this, cur.track), dp(96)) { b ->
            if (washiKey == key) v.setImageBitmap(b?.let { runCatching { com.uyatame.ucrt.ui.Washi.small(it) }.getOrNull() })
        }
    }

    private fun updateMini() {
        updateWashi()
        val p = app.player
        val cur = p.current ?: return
        miniTitle?.text = cur.title
        miniSub?.text = cur.artist
        miniPlay?.setIcon(if (p.isPlaying) Icons.Pause else Icons.PlayArrow, Pal.onSurface)
        miniPlay?.contentDescription = S(if (p.isPlaying) R.string.pause else R.string.play)
        miniArt?.enabledArt = app.prefs.listArt
        miniArt?.bind(Actions.artRef(this, cur.track), dp(44))
    }

    private val tick = object : Runnable {
        override fun run() {
            val p = app.player
            val d = p.durationMs
            miniProgress?.progress = if (d > 0) (p.positionMs.toFloat() / d).coerceIn(0f, 1f) else 0f
            nowPlaying?.tick()
            paneView?.tick()
            if (miniBox != null || nowPlaying != null || paneView != null) main.postDelayed(this, if (p.isPlaying) 250 else 1000)
        }
    }

    /** 左右のスワイプとタップ(ミニプレーヤー) */
    private fun swipe(v: View, onLeft: () -> Unit, onRight: () -> Unit, onTap: () -> Unit) {
        var x0 = 0f
        var moved = false
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { x0 = e.rawX; moved = false; false }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - x0
                    if (abs(dx) > dp(16)) { moved = true; view.translationX = dx * 0.6f; view.alpha = 1f - (abs(dx) / dp(240)).coerceIn(0f, 0.7f) }
                    moved
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    val dx = e.rawX - x0
                    view.animate().translationX(0f).alpha(1f).setDuration(150).start()
                    if (moved) {
                        if (dx <= -dp(72)) onLeft() else if (dx >= dp(72)) onRight()
                        true
                    } else {
                        if (e.actionMasked == android.view.MotionEvent.ACTION_UP && abs(dx) < dp(8)) onTap()
                        false
                    }
                }
                else -> false
            }
        }
    }

    // =====================================================================
    // 画面の切り替え
    // =====================================================================

    fun onTab(t: Int) {
        if (t == 0 && tab == 0) {
            // トップにいるときは、一覧の先頭へ戻す(本家と同じ)。開いている画面があればトップへ
            if (libStack.isEmpty()) (page as? LibraryPages.ListBased)?.list?.list?.setSelection(0) else libHome()
            return
        }
        if (t == 2 && tab == 2 && settingsPage != 0) { settingsPage = 0; show(); return }
        savePageScroll()
        dock?.shrink(false)
        tab = t
        buildBottom()
        show()
    }

    private fun currentKey(): String = when (tab) {
        0 -> "lib:" + (libStack.lastOrNull() ?: "home")
        1 -> "disc"
        2 -> "set:$settingsPage"
        else -> "apps"
    }

    private fun savePageScroll() {
        val p = page ?: return
        p.scrollState()?.let { scroll[pageKey] = it }
    }

    /** 今の行き先の画面を作って出す */
    fun show() {
        val key = currentKey()
        savePageScroll()
        page?.dispose()
        content.removeAllViews()
        val pg = when (tab) {
            0 -> LibraryPages.make(this, libStack.lastOrNull())
            1 -> DiscPage(this)
            2 -> SettingsPages.make(this, settingsPage)
            else -> AppsPage(this)
        }
        page = pg
        pageKey = key
        if (bottomInset > 0) pg.onBottomInset(bottomInset)
        content.addView(pg.view, FrameLayout.LayoutParams(MATCH, MATCH))
        pg.restoreScroll(scroll[key])
    }

    fun libPush(route: String) {
        savePageScroll()
        libStack.add(route)
        show()
    }

    fun libPop() {
        if (libStack.isEmpty()) return
        scroll.remove(currentKey())
        libStack.removeAt(libStack.lastIndex)
        show()
    }

    fun libReplaceTop(route: String) {
        if (libStack.isNotEmpty()) libStack.removeAt(libStack.lastIndex)
        libStack.add(route)
        show()
    }

    private fun isHomeIntent(i: Intent?): Boolean = i?.action == Intent.ACTION_MAIN && i.hasCategory(Intent.CATEGORY_HOME)

    /** ホームボタンを押したとき: 再生画面を閉じて、ライブラリのトップへ(編集中の画面などは閉じない。消えると困るため) */
    private fun goHome() {
        closePlayer()
        if (selecting) endSelection()
        savePageScroll()
        libStack.clear()
        if (tab != 0) { tab = 0; buildBottom() }
        show()
    }

    fun libHome() {
        libStack.clear()
        show()
    }

    /** 再生画面やメニューから「アルバムを表示」などを選んだとき: ライブラリのタブへ */
    fun openRoute(route: String) {
        closePlayer()
        if (tab != 0) { savePageScroll(); tab = 0; buildBottom() }
        if (libStack.lastOrNull() != route) libStack.add(route)
        show()
    }

    fun openSettings(p: Int) {
        if (tab != 2) { savePageScroll(); tab = 2; buildBottom() }
        settingsPage = p
        show()
    }

    // =====================================================================
    // 画面いっぱいに重ねる画面(曲情報の編集など)
    // =====================================================================

    private class Overlay(val view: View, val holder: FrameLayout, val onBack: () -> Unit)
    private val overlays = ArrayList<Overlay>()

    /** 画面いっぱいに重ねて出す(戻るボタンで onBack) */
    fun openOverlay(v: View, onBack: () -> Unit) {
        // (テーマを変えても、開いている間は文字と地の色がそろうように、地の色は入れ物が持つ)
        val holder = FrameLayout(this)
        holder.setBackgroundColor(Pal.surface)
        holder.isClickable = true
        holder.setPadding(sys.left, sys.top, sys.right, sys.bottom)
        holder.add(v, h = MATCH)
        overlays += Overlay(v, holder, onBack)
        // スナックより下に置く
        val idx = snackView?.let { root.indexOfChild(it) }?.takeIf { it >= 0 } ?: root.childCount
        root.addView(holder, idx, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    fun closeOverlay(v: View) {
        val o = overlays.firstOrNull { it.view === v } ?: return
        overlays.remove(o)
        hideKeyboard(v)
        root.removeView(o.holder)
        o.holder.removeAllViews()
    }

    // ---- 画像を選ぶ(ジャケットの変更) ----

    private var imageCb: ((android.net.Uri) -> Unit)? = null

    fun pickImage(cb: (android.net.Uri) -> Unit) {
        imageCb = cb
        val i = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent.createChooser(i, null), REQ_IMAGE)
        } catch (e: Exception) {
            imageCb = null
            snack(S(R.string.could_not_load_image))
        }
    }

    private var docsCb: ((List<android.net.Uri>) -> Unit)? = null

    /**
     * ファイルを選ぶ(プレイリストなど)。multiple: いくつも選べるか(Android 4.3 から。それより前は 1 つ)。
     * 選んだファイルは、この画面が開いている間だけ読める
     */
    fun pickFiles(mime: String, multiple: Boolean, open: Boolean = false, cb: (List<android.net.Uri>) -> Unit) {
        docsCb = cb
        // open: 書き換えるファイル(Android 4.4 からは OPEN_DOCUMENT で選んでもらう。GET_CONTENT だと読むだけのことがある)
        val action = if (open && Build.VERSION.SDK_INT >= 19) "android.intent.action.OPEN_DOCUMENT" else Intent.ACTION_GET_CONTENT
        val i = Intent(action).setType(mime).addCategory(Intent.CATEGORY_OPENABLE)
        if (multiple && Build.VERSION.SDK_INT >= 18) i.putExtra("android.intent.extra.ALLOW_MULTIPLE", true)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(if (open && Build.VERSION.SDK_INT >= 19) i else Intent.createChooser(i, null), REQ_DOCS)
        } catch (e: Exception) {
            docsCb = null
            snack(S(R.string.cant_open_file))
        }
    }

    private var createCb: ((android.net.Uri) -> Unit)? = null

    /** 保存先のファイルを選んでもらう(Android 4.4 から)。選んだら cb にその場所を渡す */
    fun createFile(name: String, mime: String, cb: (android.net.Uri) -> Unit) {
        createCb = cb
        val i = Intent("android.intent.action.CREATE_DOCUMENT").addCategory(Intent.CATEGORY_OPENABLE).setType(mime)
            .putExtra(Intent.EXTRA_TITLE, name)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, REQ_CREATE)
        } catch (e: Exception) {
            createCb = null
            snack(S(R.string.cant_open_file))
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_DOCS) {
            val cb = docsCb
            docsCb = null
            if (resultCode != RESULT_OK || data == null || cb == null) return
            val list = ArrayList<android.net.Uri>()
            if (Build.VERSION.SDK_INT >= 16) list.addAll(com.uyatame.ucrt.legacy.compat.Api16.clipUris(data))
            if (list.isEmpty()) data.data?.let { list.add(it) }
            if (list.isNotEmpty()) cb(list)
            return
        }
        if (requestCode == REQ_CREATE) {
            val cb = createCb
            createCb = null
            val u = data?.data
            if (resultCode == RESULT_OK && u != null && cb != null) cb(u)
            return
        }
        if (requestCode == REQ_IMAGE) {
            val cb = imageCb
            imageCb = null
            val u = data?.data
            if (resultCode == RESULT_OK && u != null && cb != null) cb(u)
        }
    }

    /** 選んだ画像を読む(大きすぎるものは断る) */
    fun readImage(u: android.net.Uri): ByteArray? = runCatching {
        contentResolver.openInputStream(u)?.use { ins ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > 40 shl 20) throw java.io.IOException("too large")
            }
            out.toByteArray()
        }
    }.getOrNull()

    fun hideKeyboard(v: View) {
        runCatching {
            (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
        }
    }

    // =====================================================================
    // 全画面の再生画面
    // =====================================================================

    fun openPlayer(animate: Boolean) {
        if (app.player.current == null || nowPlaying != null || paneView != null) return
        val v = NowPlayingView(this)
        nowPlaying = v
        v.insets(sys)
        root.addView(v.view, FrameLayout.LayoutParams(MATCH, MATCH))
        if (animate) {
            v.view.translationY = resources.displayMetrics.heightPixels.toFloat()
            v.view.animate().translationY(0f).setDuration(260).start()
        }
        main.removeCallbacks(tick)
        main.post(tick)
    }

    fun closePlayer() {
        val v = nowPlaying ?: return
        nowPlaying = null
        v.dispose()
        v.view.animate().translationY(resources.displayMetrics.heightPixels.toFloat()).setDuration(220)
            .setListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { root.removeView(v.view) }
            }).start()
        systemBars(false)
    }

    // =====================================================================
    // 知らせ
    // =====================================================================

    private var hadCurrent = false

    private var lastDiscEvent = 0

    private fun onEvent(m: Int) {
        if (m and Bus.LIBRARY != 0 && pendingAlbum != null && !app.lib.scanning) tryPendingAlbum()
        if (m and Bus.DISC != 0 && Disc.discEvent != lastDiscEvent) {
            // 新しい音楽 CD を読み込んだら、ディスクのタブを開く(本家と同じ)
            lastDiscEvent = Disc.discEvent
            if (tab != 1) { closePlayer(); onTab(1) }
        }
        if (m and Bus.SETTINGS != 0) {
            // テーマが変わったら作り直す
            val p = app.prefs
            val sig = "${p.themeMode}/${p.themeColor}/${p.textColor}/${p.appBg}/${p.navLabels}/${p.look}/${p.glassContrast}/${p.glassStill}"
            if (sig != themeSig) { themeSig = sig; savePageScroll(); build(); return }
            // タブレットモード・ナビゲーションバー・ステータスバーの設定が変わったら作り直す
            val lay = "$tablet/${p.sp.getBoolean("hideNavBar", false)}/${p.sp.getBoolean("hideStatusBar", false)}"
            if (lay != layoutSig) { layoutSig = lay; savePageScroll(); build(); return }
            // メーターの設定が変わったら、出ている再生画面(タブレットの横の再生画面・全画面の再生画面)を作り直して、すぐ反映する
            // (以前は開き直すまで前の設定のままだった)
            val ms = meterSigNow()
            if (meterSig != null && ms != meterSig) {
                meterSig = ms
                if (paneView != null) { savePageScroll(); build(); return }
                if (nowPlaying != null) { closePlayer(); openPlayer(false) }
            }
            meterSig = ms
        }
        if (m and Bus.PLAYER != 0 && wantPane != (paneView != null)) { savePageScroll(); build(); return }
        if (m and (Bus.PLAYER or Bus.RIP) != 0) {
            val has = app.player.current != null
            if (m and Bus.RIP != 0) keepOn()
            // 取り込みの帯は、出す・消すときだけ作り直す(進み具合は書き換えるだけ)
            // (右に再生画面を出している間は、ミニプレーヤーを出さない。それも「出ている」と数えないと、毎回作り直してしまう)
            if ((has && paneView == null) != (miniBox != null) || Disc.busy != (ripBar != null)) buildBottom() else { updateMini(); Rip.update(this, ripBar) }
            if (!has && hadCurrent) closePlayer()
            hadCurrent = has
            // 通知から始まって、前の続きを読み終えた
            if (has && openWhenReady) { openWhenReady = false; openPlayer(false) }
        }
        if (m and (Bus.SETTINGS or Bus.ART) != 0) updateMini()
        nowPlaying?.refresh(m)
        paneView?.refresh(m)
        val pg = page ?: return
        if (pg.mask and m != 0) pg.refresh(m)
    }

    private var themeSig = ""
    /** 前の続きを読み終えたら、再生画面を開く */
    private var openWhenReady = false
    /** スペクトラム・VU メーターの設定(変わったら、開いている再生画面のメーターを作り直す) */
    private var meterSig: String? = null
    /** 再生画面の中でメーターを押して見せ方を変えたとき(その画面はもう合っているので、作り直さない) */
    fun syncMeterSig() { meterSig = meterSigNow() }
    private fun meterSigNow(): String {
        val sp = app.prefs.sp
        return listOf(
            sp.getBoolean("spectrum", false), sp.getInt("meterShow", 0), sp.getInt("vuStyle", 0), sp.getInt("vuMode", 0),
            sp.getInt("vuRefDb", 18), sp.getInt("vuRedDb", 6), sp.getBoolean("vuHold", true), sp.getInt("legacySpectrumMs", 50),
            sp.getInt("spectrumColor", 0),
        ).joinToString("/")
    }
    private var layoutSig = ""

    /**
     * ナビゲーションバー・ステータスバーを隠す(設定。画面の端からスワイプで一時的に出せる)。
     * 隠した分は中身を広げる(LAYOUT_HIDE_NAVIGATION・LAYOUT_FULLSCREEN。これが無いと、隠した場所に余白が残る)。
     * ナビゲーションバーは Android 4.4 から。ステータスバーは 4.4 より前は全画面のウィンドウにして隠す
     */
    @Suppress("DEPRECATION")
    private fun applyNavBar() {
        val hideNav = Build.VERSION.SDK_INT >= 19 && app.prefs.sp.getBoolean("hideNavBar", false)
        val hideStatus = app.prefs.sp.getBoolean("hideStatusBar", false)
        if (Build.VERSION.SDK_INT < 19) {
            if (hideStatus) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
            else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
            return
        }
        var f = 0
        if (hideNav) f = f or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        if (hideStatus) f = f or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        if (f != 0) f = f or 0x00001000 /* SYSTEM_UI_FLAG_IMMERSIVE_STICKY */
        window.decorView.systemUiVisibility = f
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyNavBar()
    }

    // ---- お知らせ(本家の Snackbar) ----

    private val hideSnack = Runnable { snackView?.visibility = View.GONE }

    fun snack(msg: String) = snackAction(msg, null, null)

    /** ボタンつきのお知らせ(「元に戻す」など) */
    fun snackAction(msg: String, action: String?, onAction: (() -> Unit)?) {
        val v = snackView ?: return
        snackText?.text = msg
        val a = snackAct!!
        if (action != null && onAction != null) {
            a.text = action
            a.visibility = View.VISIBLE
            a.tap(4f) { v.visibility = View.GONE; onAction() }
        } else a.visibility = View.GONE
        // 下の帯(ガラスでは浮かぶカプセル)の上に出す。再生画面・編集の画面を出しているときは、画面の下から決まった高さに
        val under = if (nowPlaying != null || overlays.isNotEmpty()) dp(84) else if (dock != null) bottomInset else bottom.height
        (v.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            lp.setMargins(dp(12) + sys.left, 0, dp(12) + sys.right, under + dp(12) + sys.bottom)
            v.layoutParams = lp
        }
        v.visibility = View.VISIBLE
        v.bringToFront()
        main.removeCallbacks(hideSnack)
        main.postDelayed(hideSnack, if (action != null) 7000 else 4000)
    }

    /** 取り込みのあと「ライブラリで見る」: 読み込み直しが終わったら、そのアルバムを開く */
    private var pendingAlbum: Pair<String, String>? = null

    fun openAlbum(title: String, artist: String) {
        pendingAlbum = title to artist
        if (!tryPendingAlbum()) openRoute("cat:albums")
    }

    private fun tryPendingAlbum(): Boolean {
        val (t, a) = pendingAlbum ?: return false
        val al = app.lib.albums.firstOrNull { it.title == t && it.artist == a } ?: app.lib.albums.firstOrNull { it.title == t } ?: return false
        pendingAlbum = null
        if (tab == 0 && libStack.lastOrNull() == "cat:albums") libStack.removeAt(libStack.lastIndex)
        openRoute("album:${al.key}")
        return true
    }

    // ---- 曲を選ぶモード ----

    fun startSelection(first: String?) {
        selecting = true
        selected.clear()
        if (first != null) selected.add(first)
        Bus.emit(Bus.STORE)
    }

    fun toggleSelected(uri: String) {
        if (!selected.remove(uri)) selected.add(uri)
        Bus.emit(Bus.STORE)
    }

    fun endSelection() {
        selecting = false
        selected.clear()
        Bus.emit(Bus.STORE)
    }

    // ---- 戻るボタン ----

    /**
     * 本体の音量ボタン: USB DAC へ直接出していて DAC に音量があれば、DAC の音量を変える(設定の幅。本家と同じ)。
     * それ以外は Android の音量(いつも通り)
     */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
        val up = keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP
        val down = keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN
        // (設定でオフにしていれば、いつも Android の音量。本家と同じ)
        if ((up || down) && UsbAudio.inUse && UsbAudio.hasVolume && app.prefs.sp.getBoolean("dacVolumeKeys", true)) {
            val step = app.prefs.sp.getInt("usbVolumeStep", 4)
            val v = (UsbAudio.volume + if (up) step else -step).coerceIn(0, 100)
            UsbAudio.setVolume(v, true)
            snack(S(R.string.dac_volume) + " " + v)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    /** 戻る操作を、開いているもの(再生画面・ダイアログ・選ぶモード・ページ)の順に受け取る。受け取ったら true */
    private fun handleBack(): Boolean {
        if (nowPlaying?.back() == true) return true
        if (nowPlaying != null) { closePlayer(); return true }
        overlays.lastOrNull()?.let { it.onBack(); return true }
        if (selecting) { endSelection(); return true }
        if (page?.back() == true) return true
        if (tab == 0 && libStack.isNotEmpty()) { libPop(); return true }
        if (tab == 2 && settingsPage != 0) {
            settingsPage = if (settingsPage in 81..89) 8 else 0
            show(); return true
        }
        return false
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (handleBack()) return
        // ホーム画面として使っているときは、戻る操作で裏に回さない(ホーム画面が消えたように見えるため)
        if (isHome) return
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("openPlayer", false)) openPlayer(false)
        // ホームボタン: 最初の画面(ライブラリのトップ)に戻る
        if (isHomeIntent(intent)) goHome()
        if (intent.action == android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED) Disc.scan()
    }

    companion object {
        /** いま出ている画面(取り込みなどの知らせを出す先) */
        @Volatile var current: LegacyActivity? = null
        private const val REQ_IMAGE = 7101
        private const val REQ_DOCS = 7102
        private const val REQ_CREATE = 7103
    }
}
