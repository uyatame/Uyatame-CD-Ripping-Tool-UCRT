package com.uyatame.ucrt

import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.uyatame.ucrt.glass.ripRing
import com.uyatame.ucrt.glass.backdropUnder
import com.uyatame.ucrt.glass.CapsuleProgress
import com.uyatame.ucrt.fluent.FluentIcons
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.basicMarquee
import androidx.activity.compose.BackHandler
import android.content.res.Configuration
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import com.uyatame.ucrt.fluent.NavigationRail
import com.uyatame.ucrt.fluent.NavigationRailItem
import com.uyatame.ucrt.fluent.ScaffoldDefaults
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.uyatame.ucrt.fluent.Card
import com.uyatame.ucrt.fluent.FilledIconButton
import com.uyatame.ucrt.fluent.FilledTonalButton
import com.uyatame.ucrt.fluent.FilledTonalIconButton
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.IconButton
import com.uyatame.ucrt.fluent.IconToggleButton
import com.uyatame.ucrt.fluent.LinearProgressIndicator
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.ModalBottomSheet
import com.uyatame.ucrt.fluent.RadioButton
import com.uyatame.ucrt.fluent.Scaffold
import com.uyatame.ucrt.fluent.SegmentedButton
import com.uyatame.ucrt.fluent.SegmentedButtonDefaults
import com.uyatame.ucrt.fluent.SingleChoiceSegmentedButtonRow
import com.uyatame.ucrt.fluent.Slider
import com.uyatame.ucrt.fluent.SnackbarDuration
import com.uyatame.ucrt.fluent.SnackbarHost
import com.uyatame.ucrt.fluent.SnackbarResult
import com.uyatame.ucrt.fluent.SnackbarHostState
import com.uyatame.ucrt.fluent.Surface
import com.uyatame.ucrt.fluent.Switch
import com.uyatame.ucrt.fluent.Text
import com.uyatame.ucrt.fluent.TextButton
import com.uyatame.ucrt.fluent.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.data.QUALITY_PRESETS
import com.uyatame.ucrt.data.presetIndex
import com.uyatame.ucrt.data.qualityLabel
import com.uyatame.ucrt.library.ArtLoader
import com.uyatame.ucrt.player.PlayItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import com.uyatame.ucrt.glass.backdropSource

@Composable
fun AppTheme(
    mode: Int, dynamic: Boolean, seed: Int, text: Int = 0,
    ui: UiTheme = UiThemes.classic, content: @Composable () -> Unit,
) {
    // 暗いかどうかは「テーマ」(自動・ライト・ダーク)だけで決める
    val dark = when (mode) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    com.uyatame.ucrt.fluent.FluentFlat.on = true
    val ctx = LocalContext.current
    // ブランドの色(Fluent 2 の Brand ramp)。ダイナミックカラーなら壁紙から決まるシステムの色、そうでなければ選んだ色(なければ Calm の青)
    val colors = if (dynamic && android.os.Build.VERSION.SDK_INT >= 31) {
        val a1 = ctx.getColor(android.R.color.system_accent1_500)
        val a3 = ctx.getColor(android.R.color.system_accent3_500)
        remember(a1, a3, dark) { ThemeColors.calm(dark, ThemeColors.brandRamp(a1), ThemeColors.brandRamp(a3)) }
    } else {
        remember(seed, dark) {
            ThemeColors.calm(dark, if (seed == 0) null else ThemeColors.brandRamp(seed), if (seed == 0) null else ThemeColors.paletteRamp(seed))
        }
    }
    // 文字の色を選んでいれば、本文の文字と、控えめな文字(説明など。背景の色に少し寄せる)をその色にする
    // (地の色に近すぎて読めない文字の色は使わない。画面が読めなくなって、設定を元に戻せなくなるのを防ぐ)
    val textOk = text != 0 && run {
        val a = androidx.compose.ui.graphics.Color(text).luminance() + 0.05f
        val b = colors.background1.luminance() + 0.05f
        maxOf(a, b) / minOf(a, b) >= 3f
    }
    val withText = if (!textOk) colors else remember(colors, text) {
        val c = androidx.compose.ui.graphics.Color(text)
        colors.copy(
            foreground1 = c,
            foreground2 = androidx.compose.ui.graphics.lerp(c, colors.background1, 0.3f),
            foreground3 = androidx.compose.ui.graphics.lerp(c, colors.background1, 0.45f),
        )
    }
    val typography = remember { com.uyatame.ucrt.fluent.calmTypography() }
    com.uyatame.ucrt.fluent.FluentTheme(withText, typography, com.uyatame.ucrt.fluent.FluentCorners.CALM) {
        androidx.compose.runtime.CompositionLocalProvider(LocalUiTheme provides ui, content = content)
    }
}

@Composable
fun App(vm: MainViewModel) {
    val s by vm.settings.collectAsState()
    val sp: com.uyatame.ucrt.spotify.SpotifyViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val ut = rememberUiTheme(s.uiTheme)
    AppTheme(s.themeMode, s.dynamicColor, s.themeColor, s.textColor, ut) {
        // Liquid Glass(段は、端末と状況で自動で下げる。取り込み・変換・書き込み・エージングの間は軽くする)
        val glassBusy = vm.busy || UpsampleJobs.running || com.uyatame.ucrt.aging.Aging.active
        val glass = com.uyatame.ucrt.glass.rememberGlassState(s, glassBusy, vm.glassJanky, vm.resumeTick)
        val host = remember { com.uyatame.ucrt.glass.GlassHost() }
        val glassCtx = LocalContext.current
        LaunchedEffect(s.look, s.loaded) {
            if (s.loaded) withContext(Dispatchers.IO) { runCatching { PlayerWidget.setGlass(glassCtx, s.look == 1) } }
        }
        com.uyatame.ucrt.glass.GlassJankWatch(glass.blur && !vm.glassJankIgnored) { vm.onGlassJank() }
        com.uyatame.ucrt.glass.GlassTilt(glass)
        CompositionLocalProvider(com.uyatame.ucrt.glass.LocalGlass provides glass, com.uyatame.ucrt.glass.LocalGlassHost provides host) {
        // 状態バー・ナビゲーションバーの文字の明暗を、端末ではなくアプリのテーマに合わせる(アプリだけダークにすると、黒い文字が読めなかった)
        val darkUi = FluentTheme.colors.dark
        val barView = androidx.compose.ui.platform.LocalView.current
        LaunchedEffect(darkUi) {
            (barView.context.findActivity())?.window?.let { androidx.core.view.WindowCompat.getInsetsController(it, barView) }?.run {
                isAppearanceLightStatusBars = !darkUi
                isAppearanceLightNavigationBars = !darkUi
            }
        }
        // 最初の設定の案内(入れたばかりのとき・ヘルプから開き直したとき)
        if (vm.showSetup) {
            SetupScreen(vm, s)
            return@CompositionLocalProvider
        }
        val view = LocalView.current
        val keep = vm.busy && s.keepScreenOn
        DisposableEffect(keep) {
            view.keepScreenOn = keep
            onDispose { view.keepScreenOn = false }
        }
        // ナビゲーションバーを隠す(設定)。ほかのアプリから戻ったときなどに出てしまう分は MainActivity でかけ直す
        DisposableEffect(s.hideNavBar, s.hideStatusBar) {
            (view.context as? android.app.Activity)?.let { applyNavBar(it, view, s.hideNavBar, s.hideStatusBar) }
            onDispose {}
        }
        // 窓の地の色もテーマの色にする(バーを隠したり出したりする間に、白い余白が見えないように)
        val bg = FluentTheme.colors.background1
        androidx.compose.runtime.SideEffect {
            (view.context as? android.app.Activity)?.window?.decorView?.setBackgroundColor(bg.toArgb())
        }
        // 下のメニューに出す画面(設定で選ぶ)。始めは、出している最初の画面
        // (使わない機能の画面は、下のメニューにも出さない)
        // ホーム画面として使っているか(UCRT が既定のホームのとき)。ホームの設定を変えて戻ってきたら、読み直す
        val homeCtx = LocalContext.current
        var isHome by remember { mutableStateOf(HomeApps.isDefaultHome(homeCtx)) }
        // 画面が前に出るたびに(MainActivity.onResume が resumeTick を増やす)、読み直す
        LaunchedEffect(vm.resumeTick) { isHome = HomeApps.isDefaultHome(homeCtx) }
        val navShown = s.navTabsShown().filter { t -> Features.ofNavTab(t)?.let { s.featureOn(it) } ?: true }.toSet()
        val navIds = buildList {
            // ホーム(リスニングルーム)は、ホームアプリにしているときだけ先頭に出す
            if (isHome) add(TAB_HOME)
            if (NavTabs.LIBRARY in navShown) add(0)
            if (NavTabs.DISC in navShown) add(1)
            if (NavTabs.STREAMING in navShown) add(TAB_STREAMING)
            if (NavTabs.UPSAMPLE in navShown) add(TAB_UPSAMPLE)
            if (NavTabs.AGING in navShown) add(TAB_AGING)
        }
        var tab by rememberSaveable { mutableIntStateOf(navIds.firstOrNull() ?: 0) }
        // ホームアプリをやめたら、ホーム(リスニングルーム)を開いたままにしない
        LaunchedEffect(isHome) { if (!isHome && tab == TAB_HOME) tab = navIds.firstOrNull() ?: 0 }
        // 設定を開く前のタブ(設定で戻ると、ここへ帰る)
        var beforeSettings by rememberSaveable { mutableIntStateOf(0) }
        // 下部バーに無い画面(サイドメニュー・設定から開いたもの)で戻ったときに帰るタブ
        var backTab by rememberSaveable { mutableIntStateOf(-1) }
        // サイドメニューを開いているか
        var menuOpen by rememberSaveable { mutableStateOf(false) }
        // 開いている画面の機能を使わないことにしたら、最初の画面へ戻る
        val tabOff = (tab == TAB_STREAMING && !s.featureOn(Features.STREAMING)) || (tab == TAB_UPSAMPLE && !s.featureOn(Features.UPSAMPLE)) ||
            (tab == TAB_AGING && !s.featureOn(Features.AGING))
        LaunchedEffect(tabOff) { if (tabOff) tab = navIds.firstOrNull() ?: 0 }
        var settingsPage by rememberSaveable { mutableIntStateOf(0) }
        var showPlayer by rememberSaveable { mutableStateOf(false) }
        var showSpotifyPlayer by rememberSaveable { mutableStateOf(false) }
        // ストリーミングのタブで Spotify の画面を開いているか
        var spotifyOpen by rememberSaveable { mutableStateOf(false) }
        // 再生画面やメニューから「アルバムを表示」などを選んだら、ライブラリのタブへ
        // ライブラリの取り込みの入口から、ディスクの画面へ
        var seenDiscReq by remember { mutableIntStateOf(vm.openDiscEvent) }
        LaunchedEffect(vm.openDiscEvent) {
            if (vm.openDiscEvent != seenDiscReq) {
                seenDiscReq = vm.openDiscEvent
                // ディスクが下部バーに無いときは、戻ると今の画面へ帰る
                if (1 !in navIds && tab != 1) backTab = tab
                tab = 1
            }
        }
        // ホームボタン(ホームアプリのとき): リスニングルーム(ホームのタブ)へ戻る
        var seenHome by remember { mutableIntStateOf(vm.homeEvent) }
        LaunchedEffect(vm.homeEvent) {
            if (vm.homeEvent != seenHome) {
                seenHome = vm.homeEvent
                showPlayer = false
                menuOpen = false
                tab = if (TAB_HOME in navIds) TAB_HOME else 0
            }
        }
        var seenNav by remember { mutableIntStateOf(vm.libNavEvent) }
        LaunchedEffect(vm.libNavEvent) {
            if (vm.libNavEvent != seenNav) {
                seenNav = vm.libNavEvent
                tab = 0
                showPlayer = false
            }
        }
        val snackHost = remember { SnackbarHostState() }

        // 新しい音楽CDを読み込んだら、ディスク画面を自動で開く
        var seenDisc by rememberSaveable { mutableIntStateOf(vm.discEvent) }
        LaunchedEffect(vm.discEvent) {
            if (vm.discEvent != seenDisc) {
                seenDisc = vm.discEvent
                if (s.autoOpenDisc) tab = 1
            }
        }
        // お知らせは 1 つずつ順に出す。LaunchedEffect(vm.snack) のように値をキーにすると、
        // 受け取ってすぐ null に戻した時点で作り直されて、表示中のお知らせがすぐ消えてしまうので、変化を集めて出す
        LaunchedEffect(Unit) {
            // 新しいお知らせが来たら、出ているものは閉じて新しいほうを出す(続けて操作したときに、古いお知らせが順番待ちで長く残らないように)。
            // 「元に戻す」は、すぐ下の操作の取り消しなので短めに出す
            // (null は流さない。受け取ってすぐ null に戻すと、その null が「新しい値」として届いて、表示中のお知らせを取り消してしまうため)
            androidx.compose.runtime.snapshotFlow { vm.actionSnack }.filterNotNull().collectLatest { a ->
                vm.actionSnack = null
                val res = snackHost.showSnackbar(
                    a.text, a.action, withDismissAction = true,
                    duration = if (a is ActionSnack.Undo) SnackbarDuration.Short else SnackbarDuration.Long,
                )
                if (res == SnackbarResult.ActionPerformed) {
                    when (a) {
                        is ActionSnack.OpenAlbum -> {
                            tab = 0
                            val key = vm.albums.firstOrNull { it.title == a.album && (it.artist == a.artist || it.tracks.any { t -> t.artist == a.artist }) }?.key
                                ?: vm.albums.firstOrNull { it.title == a.album }?.key
                            if (key != null) vm.libPush("album:$key")
                        }
                        is ActionSnack.UndoMeta -> vm.undoMeta()
                        is ActionSnack.Undo -> a.undo()
                        is ActionSnack.Act -> a.run()
                    }
                }
            }
        }
        LaunchedEffect(Unit) {
            androidx.compose.runtime.snapshotFlow { vm.snack }.collect { m ->
                if (m == null) return@collect
                vm.snack = null
                snackHost.showSnackbar(m)
            }
        }
        // 再生が終わって曲がなくなったら、再生画面を開いた印も戻す(次に再生したとき、勝手に全画面で開かないように)
        // (起動直後のまだ曲を読み込んでいないときは戻さない。曲があった状態から無くなったときだけ)
        val hasCurrent = vm.player.current != null
        var hadCurrent by remember { mutableStateOf(false) }
        LaunchedEffect(hasCurrent) {
            if (!hasCurrent && hadCurrent) showPlayer = false
            hadCurrent = hasCurrent
        }
        // 設定のトップで戻ると、設定を開く前のタブへ
        BackHandler(enabled = tab == TAB_SETTINGS && settingsPage == 0) { tab = beforeSettings }
        BackHandler(enabled = tab == TAB_SETTINGS && settingsPage != 0) { settingsPage = 0 }
        // 下部バーに出していない画面(設定・サイドメニューから開いたもの)では、戻ると開いた元へ
        BackHandler(enabled = tab != TAB_SETTINGS && tab != TAB_APPS && tab !in navIds) {
            tab = if (backTab >= 0 && backTab != tab) backTab else navIds.firstOrNull() ?: 0
        }

        // 横向きとタブレットモードでは、下のタブの代わりに左のレールで切り替える(ミニプレーヤーなどは中身の下に出す)
        val conf = LocalConfiguration.current
        val tablet = when (s.tabletMode) {
            1 -> true
            2 -> false
            else -> conf.smallestScreenWidthDp >= 600
        }
        val land = isLandscape() || tablet
        // タブレットモードで幅が広ければ、再生画面を右に出したままにする
        val pane = tablet && conf.screenWidthDp >= 840 && vm.player.current != null
        val paneWidth = (conf.screenWidthDp * 0.36f).coerceIn(340f, 440f).dp
        // 全画面の再生画面(UCRT の曲・ほかのアプリの曲)を出しているか。出している間は、お知らせが再生画面に隠れないように上に重ねる
        val playerOverlay = (showPlayer && vm.player.current != null && !pane) ||
            (vm.externalPlayerOpen && com.uyatame.ucrt.player.ExternalMedia.now != null) ||
            (showSpotifyPlayer && sp.hasTrack && s.spotifyEnabled)
        // ライブラリを表示中にもう一度押すと、ライブラリのトップへ戻る
        // (ストリーミングのタブも同じく、表示中にもう一度押すと、Spotify の中のトップ → ストリーミングのトップの順に戻る)
        val onTab: (Int) -> Unit = { t ->
            if (t == 0 && tab == 0) vm.libReselect()
            else if (t == TAB_STREAMING && tab == TAB_STREAMING) { if (spotifyOpen && sp.stack.isNotEmpty()) sp.home() else spotifyOpen = false }
            else tab = t
        }
        // 下部バーに無い画面を開く(戻ると今の画面へ)
        val goTo: (Int) -> Unit = { t ->
            if (t != tab) {
                if (t !in navIds && t != TAB_SETTINGS) backTab = if (tab == TAB_SETTINGS) TAB_SETTINGS else tab
                onTab(t)
            }
        }
        val openSettings: () -> Unit = {
            if (tab != TAB_SETTINGS) beforeSettings = tab
            settingsPage = 0
            tab = TAB_SETTINGS
        }
        // 再生画面の「⋮」から、設定のページを開く
        LaunchedEffect(vm.settingsPageRequest) {
            val page = vm.settingsPageRequest ?: return@LaunchedEffect
            vm.settingsPageRequest = null
            openSettings()
            settingsPage = page
            showPlayer = false
        }
        // ホームをやめたあとも「アプリ」を開いたままにならないよう、ホームでなくなったら、ほかのタブへ戻す
        LaunchedEffect(isHome) { if (!isHome && tab == TAB_APPS) tab = 0 }
        // ナビゲーションの出し方: 自動では、ホームアプリのとき・タブレットのときはサイドメニュー、それ以外は下部バー
        val sideNav = when (s.navStyle) {
            1 -> false
            2 -> true
            else -> isHome || tablet
        }
        // サイドメニューで画面が広いとき(横向き・タブレットで 900 dp 以上)は、☰ から開かずに左に出したままにする(サイドバー)
        val dockMenu = sideNav && land && conf.screenWidthDp >= 900
        // 横向きで、左の端(切り欠き・3 ボタンのバー)をレールかサイドバーが受け持っているか。どちらも無ければ中身の側で避ける
        val railed = land && (dockMenu || !sideNav)
        LaunchedEffect(sideNav, dockMenu) { if (!sideNav || dockMenu) menuOpen = false }
        // サイドメニューのときの「アプリ」は下部バーに無いので、戻ると開いた元の画面へ(戻れない画面を作らない)
        BackHandler(enabled = tab == TAB_APPS && sideNav) {
            tab = if (backTab >= 0 && backTab != TAB_APPS) backTab else navIds.firstOrNull() ?: 0
        }
        val tabs = navIds.map { id ->
            when (id) {
                TAB_HOME -> Triple(FluentIcons.Home, S(R.string.home), TAB_HOME)
                0 -> Triple(AppIcons.Library, S(R.string.library), 0)
                1 -> Triple(AppIcons.Album, S(R.string.disc), 1)
                TAB_STREAMING -> Triple(AppIcons.Cloud, S(R.string.streaming), TAB_STREAMING)
                TAB_UPSAMPLE -> Triple(AppIcons.Upsample, S(R.string.upsample), TAB_UPSAMPLE)
                else -> Triple(AppIcons.Headphones, S(R.string.aging), TAB_AGING)
            }
        } + (if (isHome && !sideNav) listOf(Triple(AppIcons.Apps, S(R.string.apps), TAB_APPS)) else emptyList())
        // サイドメニューの中身(☰ から開くメニューと、左に出したままのサイドバーで同じもの)
        var showOutputSheet by remember { mutableStateOf(false) }
        if (showOutputSheet) OutputDeviceSheet(vm, s) { showOutputSheet = false }
        val close = { menuOpen = false }
        // ライブラリの中の行き先を開く(ライブラリのトップから積み直す)
        val openLib: (String) -> Unit = { r -> close(); tab = 0; vm.libHome(); vm.libPush(r) }
        val openTab: (Int) -> Unit = { t -> close(); goTo(t) }
        val menuBody: @Composable ColumnScope.() -> Unit = {
            // 出力・設定・終了は、いつも見えるように下に固定する。高さの無い画面(横向きのスマホ)では、一覧と一緒に流す
            val low = conf.screenHeightDp < 480
            val tail: @Composable ColumnScope.() -> Unit = {
                val onGlassMenu = com.uyatame.ucrt.glass.LocalOnGlass.current
                if (!onGlassMenu) {
                    SideMenuDivider()
                    SideMenuItem(AppIcons.Speaker, S(R.string.output)) { close(); showOutputSheet = true }
                }
                SideMenuItem(FluentIcons.Settings, S(R.string.settings), tab == TAB_SETTINGS) { close(); openSettings() }
                SideMenuItem(FluentIcons.SignOut, S(R.string.quit_app)) {
                    close(); vm.quitApp { homeCtx.findActivity()?.finishAndRemoveTask() }
                }
                // Liquid Glass: いちばん下に出力先のカード(不透明の面。金の文字はこの上に出す)
                if (onGlassMenu) {
                    val fc = FluentTheme.colors
                    Column(
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(com.uyatame.ucrt.glass.groupColor())
                            .clickable { close(); showOutputSheet = true }.padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        val eng = com.uyatame.ucrt.player.AudioEngine
                        Text(
                            S(R.string.output) + " " + (eng.output?.name ?: S(R.string.auto)), style = FluentTheme.typography.caption1, color = fc.foreground2, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                        val bit = eng.bitPerfectActive
                        val st = if (bit) S(R.string.player_bitperfect) else eng.outputStatus
                        if (st.isNotEmpty()) Text(
                            st, style = FluentTheme.typography.caption1Strong, color = if (bit) fc.gold else fc.foreground1, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            SideMenuScroll {
                if (isHome) SideMenuItem(FluentIcons.Home, S(R.string.home), tab == TAB_HOME) { openTab(TAB_HOME) }
                if (vm.player.current != null) {
                    SideMenuItem(AppIcons.Queue, S(R.string.queue)) { close(); vm.playerStartPage = 2; showPlayer = true }
                }
                SideMenuItem(AppIcons.PlaylistAdd, S(R.string.playlists)) { openLib("cat:playlists") }
                SideMenuItem(FluentIcons.Heart, S(R.string.favorites)) { openLib("cat:favorites") }
                SideMenuItem(AppIcons.Headphones, S(R.string.sound_check)) { openLib("cat:check") }
                SideMenuDivider()
                SideMenuItem(AppIcons.Library, S(R.string.library), tab == 0) { openTab(0) }
                SideMenuItem(AppIcons.Album, S(R.string.albums)) { openLib("cat:albums") }
                SideMenuItem(FluentIcons.Person, S(R.string.artists)) { openLib("cat:artists") }
                SideMenuItem(AppIcons.MusicNote, S(R.string.songs)) { openLib("cat:songs") }
                SideMenuItem(AppIcons.Genre, S(R.string.genres)) { openLib("cat:genres") }
                SideMenuItem(AppIcons.Folder, S(R.string.folders)) { openLib("cat:folders") }
                SideMenuDivider()
                SideMenuItem(AppIcons.Album, S(R.string.disc), tab == 1) { openTab(1) }
                if (s.featureOn(Features.STREAMING)) SideMenuItem(AppIcons.Cloud, S(R.string.streaming), tab == TAB_STREAMING) { openTab(TAB_STREAMING) }
                if (s.featureOn(Features.UPSAMPLE)) SideMenuItem(AppIcons.Upsample, S(R.string.upsample), tab == TAB_UPSAMPLE) { openTab(TAB_UPSAMPLE) }
                if (s.featureOn(Features.AGING)) SideMenuItem(AppIcons.Headphones, S(R.string.aging), tab == TAB_AGING) { openTab(TAB_AGING) }
                if (isHome) SideMenuItem(AppIcons.Apps, S(R.string.apps), tab == TAB_APPS) { openTab(TAB_APPS) }
                if (low) tail()
            }
            if (!low) tail()
        }
        // (設定はタブにせず、各画面の右上の歯車から開く)
        CompositionLocalProvider(LocalTablet provides tablet, LocalShowArt provides s.listArt, LocalTrackArt provides s.trackArt, LocalCoverPlay provides s.coverPlay) {
        Box(Modifier.fillMaxSize()) {
        // 背景「和紙」: 再生中の曲のジャケットを、紙の地から薄く透かす(「なし」はテーマの地の色)
        val washi = s.appBg == 0
        // (全画面の再生画面が上にあるときは、下の和紙を描かない。見えないものを描かない)
        if (washi && !playerOverlay) {
            val sch = FluentTheme.colors
            val curItem = vm.player.current
            // 和紙に透かすジャケットは小さい画像で足りる(大きな画像を画面の後ろにずっと持たない)
            val art = if (curItem != null) rememberSmallItemArt(vm, curItem) else null
            val under = com.uyatame.ucrt.glass.rememberBackdrop(measure = false)
            WashiBackground(art, sch.background1, sch.background1.luminance() < 0.5f, Modifier.fillMaxSize().backdropUnder(under, glass.blur))
            DisposableEffect(under, glass.blur) {
                host.under = if (glass.blur) under else null
                onDispose { if (host.under === under) host.under = null }
            }
        }
        Row(Modifier.fillMaxSize()) {
        if (dockMenu) {
            // サイドバー(画面が広いときのサイドメニュー): 左に出したまま。中身はメニューと同じ
            val rs = FluentTheme.colors
            Column(
                Modifier.width(248.dp).fillMaxHeight().background(rs.background2).railLine(rs.stroke1)
                    .windowInsetsPadding(
                        WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Vertical + WindowInsetsSides.Start),
                    )
                    .padding(vertical = 12.dp),
            ) { menuBody() }
        } else if (land && !sideNav) {
            // 横向きの左のレール(Calm: 平らな地と右の線。選んだタブは差し色の薄い面)
            val rs = FluentTheme.colors
            val railColors = com.uyatame.ucrt.fluent.NavigationRailItemDefaults.colors(
                selectedIconColor = rs.brandForeground1, selectedTextColor = rs.foreground1, indicatorColor = rs.brandBackgroundTint,
            )
            NavigationRail(
                Modifier.fillMaxHeight().railLine(rs.stroke1),
                containerColor = rs.background1,
                windowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
                    .only(WindowInsetsSides.Vertical + WindowInsetsSides.Start),
            ) {
                // (低い画面で入りきらないときは、流せるようにする)
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                ) {
                    tabs.forEach { (icon, label, i) ->
                        NavigationRailItem(
                            tab == i, { onTab(i) }, { Icon(icon, null) },
                            label = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }, colors = railColors,
                        )
                    }
                }
            }
        }
        // タブを替えたら、縮めた下部バーを戻す
        LaunchedEffect(tab) { host.shrunk = false }
        // Liquid Glass: 下に浮かぶカプセル(下から、ミニプレーヤー・Spotify・取り込み中)
        val glassBottom: @Composable () -> Unit = {
            val sel = vm.selecting && tab == 0
            val caps = buildList {
                // (リスニングルームには同じ操作の板があるので、ミニプレーヤーは出さない)
                if (vm.player.current != null && !pane && tab != TAB_HOME) add(com.uyatame.ucrt.glass.Capsule("mini", { showPlayer = true }) { MiniPlayer(vm) { showPlayer = true } })
                if (s.spotifyEnabled && sp.connected && sp.hasTrack && (tab == TAB_STREAMING || !sp.paused)) {
                    add(com.uyatame.ucrt.glass.Capsule("spotify", { showSpotifyPlayer = true }) { SpotifyBar(sp) { showSpotifyPlayer = true } })
                }
                if (vm.busy) add(com.uyatame.ucrt.glass.Capsule("rip", { tab = 1 }) { RipBar(vm) { tab = 1 } })
            }
            val hasTabs = !land && !sideNav
            val ripP: (() -> Float)? = if (vm.busy) ({ vm.ripOverall }) else null
            if (caps.isNotEmpty() || hasTabs || sel) {
                val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
                val nb = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                val side = if (land) WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues().calculateEndPadding(dir) else 0.dp
                val now = tabs.firstOrNull { it.third == tab }
                val lead = if (land && !railed) WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues().calculateStartPadding(dir) else 0.dp
                Box(Modifier.padding(start = lead, end = side)) {
                    com.uyatame.ucrt.glass.GlassBottom(
                        host, caps, bottomPad = if (nb > 0.dp) nb + 4.dp else 14.dp, canShrink = hasTabs && now != null, onDot = { host.shrunk = false },
                        dot = if (now == null) null else ({
                            val acc = com.uyatame.ucrt.glass.glassAccent()
                            val track = com.uyatame.ucrt.glass.LocalGlassSub.current.copy(alpha = 0.35f)
                            Icon(
                                now.first, now.second,
                                Modifier.size(24.dp).then(if (now.third == 1 && ripP != null) Modifier.ripRing(track, acc, ripP) else Modifier), tint = acc,
                            )
                        }),
                        replaced = sel,
                        bar = when {
                            // 曲を選んでいる間は、下部バーの場所に選ぶ帯を出す
                            sel -> ({ SelectionBar(vm, Modifier) })
                            hasTabs -> ({ com.uyatame.ucrt.glass.GlassTabs(tabs, tab, onTab, s.navLabels, ripP) })
                            else -> null
                        },
                    )
                }
            }
        }
        // 下の帯(取り込み・ミニプレーヤー・Spotify・下部バー)
        val bottomBars: @Composable (Boolean) -> Unit = { barsShown ->
                Column(
                    when {
                        land -> Modifier.windowInsetsPadding(
                            WindowInsets.navigationBars.union(WindowInsets.displayCutout)
                                .only(WindowInsetsSides.Bottom + (if (railed) WindowInsetsSides.End else WindowInsetsSides.Horizontal)),
                        )
                        sideNav -> Modifier.background(if (barsShown) FluentTheme.colors.background3 else Color.Transparent)
                            .windowInsetsPadding(WindowInsets.navigationBars)
                        else -> Modifier
                    },
                ) {
                    if (vm.busy) RipBar(vm) { tab = 1 }
                    if (vm.player.current != null && !pane) MiniPlayer(vm) { showPlayer = true }
                    // Spotify アプリで再生中の曲(Spotify の機能を使っているとき。ストリーミングのタブでは、一時停止中でも出す)
                    if (s.spotifyEnabled && sp.connected && sp.hasTrack && (tab == TAB_STREAMING || !sp.paused)) SpotifyBar(sp) { showSpotifyPlayer = true }
                    if (!land && !sideNav) CalmNavBar(tabs, tab, onTab, s.navLabels, if (vm.busy) ({ vm.ripOverall }) else null)
                }
        }
        Scaffold(
            modifier = Modifier.weight(1f),
            containerColor = if (washi) Color.Transparent else FluentTheme.colors.background1,
            // 透明の背景からは文字の色が決まらず黒になってしまう(ダークモードで見えない)ので、背景の上の文字の色を指定する
            contentColor = FluentTheme.colors.foreground1,
            // 全画面の再生画面を出している間は、お知らせをその上に出す(下の重ね書きを参照)
            snackbarHost = { if (!playerOverlay) SnackbarHost(snackHost) },
            // 横向き: 左の端はレールがあればレールが受け持つので、中身は上・右・下だけ避ける
            contentWindowInsets = if (land) {
                WindowInsets.systemBars.union(WindowInsets.displayCutout)
                    .only(WindowInsetsSides.Top + WindowInsetsSides.Bottom + (if (railed) WindowInsetsSides.End else WindowInsetsSides.Horizontal))
            } else ScaffoldDefaults.contentWindowInsets,
            bottomBar = {
                // 下の帯(ミニプレーヤーなど)が、端末のナビゲーションバー(3 ボタン・ジェスチャーの線)の下に潜らないようにする。
                // 縦向きで下部バーがあるときは下部バーが、無いとき(サイドメニュー)はこの列が、その分を空ける
                val barsShown = vm.busy || (vm.player.current != null && !pane) || (s.spotifyEnabled && sp.connected && sp.hasTrack && (tab == TAB_STREAMING || !sp.paused))
                if (glass.on) glassBottom() else bottomBars(barsShown)
            },
        ) { pad ->
            // タブごとに、スクロールの位置などを覚えておく(タブを切り替えて戻ったときに、元の位置に戻れるように)
            val tabStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            val screens: @Composable () -> Unit = {
                // 見出しの ☰(サイドメニューのとき)・歯車(設定の中では出さない)・戻る(下部バーに無い画面)
                val navActs = NavActions(
                    openMenu = if (sideNav && !dockMenu) ({ menuOpen = true }) else null,
                    openSettings = if (tab == TAB_SETTINGS) null else openSettings,
                    back = if (tab == TAB_SETTINGS) ({ tab = beforeSettings }) else null,
                )
                CompositionLocalProvider(LocalNav provides navActs, LocalSideNav provides sideNav) {
                tabStates.SaveableStateProvider("tab$tab") {
                    when (tab) {
                        // ホームアプリのときは、リスニングルーム(時計・再生中の曲・ドック)
                        TAB_HOME -> ListeningRoom(vm, s, { showPlayer = true }, { goTo(1) }, { goTo(TAB_APPS) })
                        0 -> LibraryScreen(vm, s)
                        1 -> CdScreen(vm, s) { page -> openSettings(); settingsPage = page }
                        TAB_STREAMING -> StreamingScreen(vm, sp, s, spotifyOpen, { spotifyOpen = it }) { showSpotifyPlayer = true }
                        TAB_UPSAMPLE -> UpsampleScreen(vm, s)
                        TAB_APPS -> AppsScreen(vm, s)
                        // ほかの画面と同じ出し方(設定から開いたときは、戻ると設定へ。上の BackHandler)
                        TAB_AGING -> AgingScreen(vm, null)
                        else -> SettingsScreen(vm, s, settingsPage, onOpenTab = { goTo(it) }) { settingsPage = it }
                    }
                }
                }
            }
            if (glass.on) {
                // Liquid Glass: 中身は下のカプセルの下までくぐる(いちばん下は隠れない分だけ余白を足す。LocalBarInset)
                val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
                val inner = androidx.compose.foundation.layout.PaddingValues(
                    start = pad.calculateStartPadding(dir), end = pad.calculateEndPadding(dir), top = pad.calculateTopPadding(),
                )
                val shrinkStep = with(LocalDensity.current) { 24.dp.toPx() }
                val shrink = remember(host, shrinkStep) { com.uyatame.ucrt.glass.ShrinkOnScroll(host, shrinkStep) }
                CompositionLocalProvider(
                    LocalBarInset provides pad.calculateBottomPadding(),
                    com.uyatame.ucrt.glass.LocalStatusInset provides pad.calculateTopPadding(),
                ) {
                    RootSource(host, Modifier.fillMaxSize().nestedScroll(shrink)) { Box(Modifier.padding(inner).fillMaxSize()) { screens() } }
                }
            } else {
                Box(Modifier.padding(pad).fillMaxSize()) { screens() }
            }
        }
        if (pane) {
            // タブレットモード: 右に再生画面を出したままにする
            Box(Modifier.width(paneWidth).fillMaxHeight()) {
                CompositionLocalProvider(LocalInPane provides true) {
                    NowPlayingScreen(vm, s) {}
                }
            }
        }
        }
        // サイドメニュー(☰ から開く)。再生画面などの全画面の下、中身の上に重ねる(左に出したままのときは出さない)
        if (sideNav && !dockMenu) {
            SideMenu(menuOpen, { menuOpen = false }) { menuBody() }
        }
        AnimatedVisibility(
            visible = showPlayer && vm.player.current != null && !pane,
            enter = if (glass.on) slideInVertically(glass.motion(400)) { it } + androidx.compose.animation.fadeIn(glass.motion(250)) else slideInVertically { it },
            exit = if (glass.on) slideOutVertically(glass.motion(320)) { it } + androidx.compose.animation.fadeOut(glass.motion(320)) else slideOutVertically { it },
        ) {
            NowPlayingScreen(vm, s) { showPlayer = false }
        }
        // ほかの音楽アプリ(ストリーミングサービスなど)の曲の再生画面。そのアプリが終了したら閉じる
        val extNow = com.uyatame.ucrt.player.ExternalMedia.now != null
        LaunchedEffect(extNow) { if (!extNow) vm.externalPlayerOpen = false }
        AnimatedVisibility(
            visible = vm.externalPlayerOpen && com.uyatame.ucrt.player.ExternalMedia.now != null,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            ExternalPlayerScreen(vm, s) { vm.externalPlayerOpen = false }
        }
        // Spotify アプリで再生中の曲の全画面表示(下のバーをタップすると開く)
        AnimatedVisibility(
            visible = showSpotifyPlayer && sp.hasTrack && s.spotifyEnabled,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            SpotifyNowPlaying(sp, s, onClose = { showSpotifyPlayer = false }) {
                showSpotifyPlayer = false
                tab = TAB_STREAMING
                spotifyOpen = true
            }
        }
        if (playerOverlay) {
            SnackbarHost(
                snackHost,
                Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 16.dp),
            )
        }
        // 音量ボタンで DAC の音量を変えたときの表示(アプリの画面の上に、少しの間だけ)
        VolumeHud(vm, Modifier.align(Alignment.TopCenter).windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.Companion.statusBars).padding(top = 12.dp))
        }
        }
        GlobalSheets(vm)
        SpotifyDialogs(sp)
        // Spotify のお知らせ(つながらない・キューに追加したなど)も、画面の下に出す
        LaunchedEffect(Unit) {
            androidx.compose.runtime.snapshotFlow { sp.message }.collect { m ->
                if (m == null) return@collect
                sp.message = null
                snackHost.showSnackbar(m, withDismissAction = true)
            }
        }
        }
    }
}

// ---------------- 共通部品 ----------------

/**
 * 画面全体の写し(下に浮かぶカプセルの後ろ)。見出しの枠(GlassTopFrame)のある画面では、その画面の写しを使うので記録しない
 * (見出しのボタンもこの中にあるので、両方を使うと、ガラスが自分を映すことになる)
 */
@Composable
private fun RootSource(host: com.uyatame.ucrt.glass.GlassHost, modifier: Modifier, content: @Composable () -> Unit) {
    val g = com.uyatame.ucrt.glass.LocalGlass.current
    val b = com.uyatame.ucrt.glass.rememberBackdrop()
    b.under = host.under
    val on = g.blur && host.frames.isEmpty()
    DisposableEffect(on, b) {
        host.root = b
        onDispose { b.ready = false; if (host.root === b) host.root = null }
    }
    Box(modifier.backdropSource(b, on)) { content() }
}

/** ナビゲーションバーを隠す・出す。隠している間も、画面の下の端からスワイプすると一時的に出る */
fun applyNavBar(activity: android.app.Activity, view: android.view.View, hide: Boolean, hideStatus: Boolean = false) {
    val c = androidx.core.view.WindowCompat.getInsetsController(activity.window, view)
    val nav = androidx.core.view.WindowInsetsCompat.Type.navigationBars()
    val status = androidx.core.view.WindowInsetsCompat.Type.statusBars()
    // 中身は画面の端まで描く(隠したバーの場所に、白い余白が残らないように)
    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(activity.window, false)
    if (hide || hideStatus) {
        c.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
    if (hide) c.hide(nav) else c.show(nav)
    if (hideStatus) c.hide(status) else c.show(status)
}

/** タブレットモードか(設定と画面の大きさで決まる) */
val LocalTablet = androidx.compose.runtime.compositionLocalOf { false }

/** タブレットモードで、右に出したままの再生画面の中か */
val LocalInPane = androidx.compose.runtime.compositionLocalOf { false }
/** 縦でも横向きの並び(左右に分ける)にするか(ロック画面のタブレットモード) */
val LocalWideLayout = androidx.compose.runtime.compositionLocalOf { false }

/**
 * 横向きの画面か(幅が高さより広い)。横向きでは、下のタブの代わりに左のレールを使い、
 * 再生画面やアルバムのページを左右に分ける。縦向きのときの見た目は変えない
 */
@Composable
fun isLandscape(): Boolean {
    // タブレットモードの右の再生画面の中は、幅が狭いので縦向きと同じ並びにする
    if (LocalInPane.current) return false
    if (LocalWideLayout.current) return true
    val c = LocalConfiguration.current
    return c.orientation == Configuration.ORIENTATION_LANDSCAPE || c.screenWidthDp > c.screenHeightDp
}

/** 横向きのときだけ、中身を読みやすい幅にして左右の中央に寄せる(設定のページなど) */
@Composable
fun WideCenter(maxWidth: Dp = 720.dp, content: @Composable () -> Unit) {
    if (isLandscape() || LocalTablet.current) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = maxWidth).fillMaxSize()) { content() }
        }
    } else {
        content()
    }
}

@Composable
fun ScreenHeader(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    val nav = LocalNav.current
    if (com.uyatame.ucrt.glass.LocalGlass.current.on) {
        com.uyatame.ucrt.glass.GlassHeader(title, side = 0.dp, lead = { NavLeading() }) { actions(); NavTrailing() }
        return
    }
    val lead = nav.back != null || nav.openMenu != null
    Row(
        Modifier.fillMaxWidth().padding(start = if (lead) 0.dp else 20.dp, end = 0.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 左に ☰ か戻る、右端に設定の歯車(LocalNav)
        NavLeading()
        // 見出しの書き方はテーマで変わる
        ScreenTitle(title, Modifier.weight(1f).padding(start = if (lead) 4.dp else 0.dp))
        actions()
        NavTrailing()
    }
}

@Composable
fun PageHeader(title: String, onBack: () -> Unit) {
    if (com.uyatame.ucrt.glass.LocalGlass.current.on) {
        com.uyatame.ucrt.glass.GlassHeader(title, side = 0.dp, lead = { IconButton(onBack) { Icon(FluentIcons.ArrowLeft, S(R.string.back)) } }) {}
        return
    }
    Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(FluentIcons.ArrowLeft, S(R.string.back)) }
        Text(title, Modifier.weight(1f), style = FluentTheme.typography.title2, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun Section(title: String, help: String? = null, content: @Composable ColumnScope.() -> Unit) {
    // Liquid Glass: 見出しの下に、角丸 24dp の面(ガラスにしない)でまとめる
    if (com.uyatame.ucrt.glass.LocalGlass.current.on && !com.uyatame.ucrt.glass.LocalOnGlass.current) {
        Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)) {
            Row(Modifier.padding(start = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SectionTitle(title) }
                if (help != null) HelpButton(help)
            }
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(com.uyatame.ucrt.glass.groupColor()).padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
            )
        }
        return
    }
    // Calm: 枠なしの一続き。見出し(13sp・灰・中太)と行だけ
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 見出しの横に、言葉の説明を開くボタン(help があるとき)
        if (help != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SectionTitle(title) }
                HelpButton(help)
            }
        } else SectionTitle(title)
        content()
    }
}

@Composable
fun SwitchRow(title: String, desc: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = FluentTheme.typography.body1)
            if (desc != null) {
                Text(desc, style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
            }
        }
        Switch(checked, onChange)
    }
}

@Composable
fun IntSlider(
    title: String,
    value: Int,
    range: IntRange,
    label: (Int) -> String,
    desc: String? = null,
    enabled: Boolean = true,
    onDone: (Int) -> Unit,
) {
    var v by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = FluentTheme.typography.body1, modifier = Modifier.weight(1f))
            Text(label(v.roundToInt()), style = FluentTheme.typography.body2Strong, color = FluentTheme.colors.brandForeground1)
        }
        if (desc != null) {
            Text(desc, style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
        }
        Slider(
            value = v,
            onValueChange = { v = it },
            enabled = enabled,
            valueRange = range.first.toFloat()..range.last.toFloat(),
            onValueChangeFinished = { onDone(v.roundToInt()) },
        )
    }
}

@Composable
fun Segmented(title: String, options: List<String>, selected: Int, enabled: Boolean = true, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = FluentTheme.typography.body1)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, label ->
                SegmentedButton(
                    selected = selected == i,
                    onClick = { onSelect(i) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size), enabled = enabled,
                ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

@Composable
fun ChoiceList(title: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Column {
        Text(title, style = FluentTheme.typography.body1)
        options.forEachIndexed { i, o ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onSelect(i) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected == i, { onSelect(i) })
                Text(o, style = FluentTheme.typography.body2)
            }
        }
    }
}

@Composable
fun QualityOptions(vm: MainViewModel, s: AppSettings) {
    val cur = s.presetIndex()
    Column {
        QUALITY_PRESETS.forEachIndexed { i, p ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { vm.setPreset(p) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(cur == i, { vm.setPreset(p) })
                Column(Modifier.weight(1f)) {
                    Text(p.title, style = FluentTheme.typography.body1)
                    Text(p.desc, style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
                }
            }
        }
        if (cur < 0) {
            Text(
                S(R.string.custom_change_in_advanced_settings, s.qualityLabel()),
                style = FluentTheme.typography.caption1,
                color = FluentTheme.colors.brandForeground1,
                modifier = Modifier.padding(start = 12.dp, top = 4.dp),
            )
        }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(104.dp).clip(themedTileShape(CircleShape)).background(FluentTheme.colors.brandBackgroundTint),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(52.dp), tint = FluentTheme.colors.brandForegroundTint)
        }
        Text(title, style = FluentTheme.typography.title2, textAlign = TextAlign.Center)
        if (body.isNotEmpty()) {
            Text(
                body, style = FluentTheme.typography.body2, textAlign = TextAlign.Center,
                color = FluentTheme.colors.foreground2,
            )
        }
        if (action != null && onAction != null) UTonalButton(onAction) { Text(action) }
    }
}

@Composable
fun CoverBox(img: ImageBitmap?, modifier: Modifier, corner: Dp = 8.dp, themed: Boolean = true) {
    // テーマでジャケットの角を決めていれば、その丸みにする(再生画面の大きなジャケットは、再生画面の設定のまま)
    val c = if (themed) themedCorner(corner) else corner
    Box(
        modifier.clip(RoundedCornerShape(c)).background(FluentTheme.colors.background5),
        contentAlignment = Alignment.Center,
    ) {
        if (img != null) {
            // 正方形に近い画像は枠いっぱいに切り抜く。8cm CD の縦長の短冊ジャケットなど、縦横の比率が大きく違う画像は、
            // 切り抜くと絵の大部分が隠れるので、全体が収まるように縮めて出す
            val r = img.width.toFloat() / img.height.coerceAtLeast(1)
            Image(img, null, Modifier.fillMaxSize(), contentScale = if (r in 0.8f..1.25f) ContentScale.Crop else ContentScale.Fit)
        } else {
            Icon(AppIcons.Album, null, Modifier.fillMaxSize(0.45f), tint = FluentTheme.colors.foreground2)
        }
    }
}

/**
 * ジャケット画像(一覧など)。表示する大きさに合わせた小さな画像を読む。
 * 設定で「一覧にジャケットを表示」がオフなら、画像を読まずに目印だけ出す(性能の低い端末向け)
 */
@Composable
fun ArtImage(
    key: String?, trackUri: String?, coverUri: String?, modifier: Modifier, corner: Dp = 8.dp, size: Dp? = null,
    fallbackUri: String? = null,
) {
    if (!LocalShowArt.current) {
        CoverBox(null, modifier, corner)
        return
    }
    if (size != null) {
        // 大きさが決まっているとき(一覧の行など)は、BoxWithConstraints(行ごとに subcompose して重い)を使わない
        val px = with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }
        ArtImageAt(key, trackUri, coverUri, ArtLoader.bucketOf(px), modifier, corner, fallbackUri)
        return
    }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val w = if (constraints.hasBoundedWidth) constraints.maxWidth else 0
        val h = if (constraints.hasBoundedHeight) constraints.maxHeight else 0
        val px = maxOf(w, h).takeIf { it > 0 } ?: with(density) { 96.dp.roundToPx() }
        ArtImageAt(key, trackUri, coverUri, ArtLoader.bucketOf(px), Modifier.fillMaxSize(), corner, fallbackUri)
    }
}

@Composable
private fun ArtImageAt(key: String?, trackUri: String?, coverUri: String?, bucket: Int, modifier: Modifier, corner: Dp, fallbackUri: String? = null) {
    val ctx = LocalContext.current
    val gen = ArtLoader.generation
    val img by produceState(remember(key, bucket) { ArtLoader.peek(key, bucket) }, key, trackUri, coverUri, gen, bucket) {
        // 曲やアルバムが変わったら、まず前の画像を消してから読み込む
        value = ArtLoader.peek(key, bucket)
        if (key != null) {
            // 画面から外れたら(取り消されたら)、読み込みの順番待ちもやめる
            value = kotlinx.coroutines.runInterruptible(Dispatchers.IO) { ArtLoader.load(ctx, key, trackUri, coverUri, bucket, fallbackUri) } ?: value
        }
    }
    CoverBox(img, modifier, corner)
}

/** 一覧にジャケットを表示するか(設定) */
val LocalShowArt = androidx.compose.runtime.compositionLocalOf { true }

/** 曲の一覧で、曲ごとに埋め込まれたジャケットを出すか(設定。オフならアルバムのジャケット) */
val LocalTrackArt = androidx.compose.runtime.compositionLocalOf { true }

/** 曲の一覧に出すジャケット(曲ごと、またはアルバムのもの) */
@Composable
fun TrackArt(vm: MainViewModel, t: com.uyatame.ucrt.library.LibTrack, modifier: Modifier, corner: Dp, size: Dp) {
    val r = vm.artRef(t, LocalTrackArt.current)
    ArtImage(r.key, r.trackUri, r.coverUri, modifier, corner, size, r.fallbackUri)
}

@Composable
fun PlayArt(vm: MainViewModel, item: PlayItem, modifier: Modifier, corner: Dp = 8.dp, size: Dp? = null) {
    if (item.cdTrack != null) CoverBox(vm.cdCover, modifier, corner)
    else ArtImage(item.artKey, item.artTrackUri, item.artCoverUri, modifier, corner, size, item.artFallbackUri)
}

// ---------------- プレイヤー ----------------

/** 取り込みの進み具合(どのタブからでも見える) */
@Composable
fun RipBar(vm: MainViewModel, onOpen: () -> Unit) {
    val p = vm.ripOverall
    val elapsed = System.currentTimeMillis() - vm.ripStartMs
    val eta = if (p > 0.03f && vm.ripStartMs > 0) ((elapsed / p) * (1 - p)).toLong() else -1L
    var confirmCancel by remember { mutableStateOf(false) }
    if (confirmCancel) {
        com.uyatame.ucrt.fluent.AlertDialog(
            scroll = true,
            onDismissRequest = { confirmCancel = false },
            title = { Text(S(R.string.stop_ripping)) },
            text = {
                Text(
                    S(R.string.track_being_ripped_wont_be),
                )
            },
            confirmButton = { TextButton({ confirmCancel = false; vm.cancelRip() }) { Text(S(R.string.stop_2)) } },
            dismissButton = { TextButton({ confirmCancel = false }) { Text(S(R.string.continue_label)) } },
        )
    }
    if (com.uyatame.ucrt.glass.LocalInCapsule.current) {
        Box(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxSize().padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(AppIcons.Download, null, Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(vm.busyTitle(), style = FluentTheme.typography.body2Strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${(p * 100).toInt()}%" + if (eta >= 0) S(R.string.about_left, fmtMs(eta)) else "",
                        style = FluentTheme.typography.caption1, maxLines = 1, color = com.uyatame.ucrt.glass.LocalGlassSub.current,
                    )
                }
                TextButton({ confirmCancel = true }) { Text(S(R.string.stop)) }
            }
            CapsuleProgress { p }
        }
        return
    }
    BarSurface(onOpen, FluentTheme.colors.brandBackgroundTint) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(AppIcons.Download, null, Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        vm.busyTitle(),
                        style = FluentTheme.typography.body2Strong,
                    )
                    Text(
                        "${(p * 100).toInt()}%" + if (eta >= 0) S(R.string.about_left, fmtMs(eta)) else "",
                        style = FluentTheme.typography.caption1,
                    )
                }
                TextButton({ confirmCancel = true }) { Text(S(R.string.stop)) }
            }
            UProgress({ p }, Modifier.fillMaxWidth().padding(top = 4.dp, end = 12.dp))
        }
    }
}

@Composable
fun MiniPlayer(vm: MainViewModel, onOpen: () -> Unit) {
    val p = vm.player
    val cur = p.current ?: return
    val scope = rememberCoroutineScope()
    val shift = remember { Animatable(0f) }
    val density = LocalDensity.current
    val limit = with(density) { 72.dp.toPx() }
    val capsule = com.uyatame.ucrt.glass.LocalInCapsule.current
    val art = if (capsule) 40.dp else 44.dp
    BarSurface(onOpen) {
        Column {
            if (!capsule) UProgress(
                progress = { if (p.durationMs > 0) (p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
            )
            Row(
                // (カプセルは高さ 56dp で決まっているので、上下の余白は取らずに真ん中に置く)
                (if (capsule) Modifier.fillMaxHeight().padding(start = 8.dp, end = 6.dp) else Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp))
                    // 左右にスワイプすると、前後の曲へ
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                val v = shift.value
                                scope.launch {
                                    if (v <= -limit) vm.player.next() else if (v >= limit) vm.player.prev(fromSwipe = true)
                                    shift.animateTo(0f)
                                }
                            },
                            onDragCancel = { scope.launch { shift.animateTo(0f) } },
                        ) { change, d ->
                            change.consume()
                            scope.launch { shift.snapTo((shift.value + d).coerceIn(-limit * 2, limit * 2)) }
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f).graphicsLayer {
                        translationX = shift.value
                        alpha = 1f - (kotlin.math.abs(shift.value) / (limit * 2.5f)).coerceIn(0f, 0.7f)
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayArt(vm, cur, Modifier.size(art), if (capsule) 20.dp else 6.dp, art)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            cur.title, style = FluentTheme.typography.body2Strong, maxLines = 1, softWrap = false,
                            modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 2000, repeatDelayMillis = 3000),
                        )
                        Text(
                            (if (p.isCd) S(R.string.cd) else "") + cur.artist,
                            style = FluentTheme.typography.caption1, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = com.uyatame.ucrt.glass.LocalGlassSub.current.takeIf { com.uyatame.ucrt.glass.LocalOnGlass.current } ?: com.uyatame.ucrt.fluent.LocalContentColor.current.copy(alpha = 0.72f),
                        )
                    }
                }
                IconButton({ p.toggle() }) {
                    Icon(if (p.isPlaying) AppIcons.Pause else FluentIcons.Play, if (p.isPlaying) S(R.string.pause) else S(R.string.play))
                }
                IconButton({ p.next() }) { Icon(AppIcons.SkipNext, S(R.string.next_track)) }
            }
        }
        if (capsule) Box(Modifier.fillMaxSize()) {
            CapsuleProgress { if (p.durationMs > 0) (p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f) else 0f }
        }
    }
}

/** レールの右の端に細い線を引く(テーマの下のタブが line のとき) */
private fun Modifier.railLine(color: Color): Modifier = drawBehind {
    drawLine(color, androidx.compose.ui.geometry.Offset(size.width, 0f), androidx.compose.ui.geometry.Offset(size.width, size.height), 1.dp.toPx())
}

/** この Context の元になっている Activity(画面の部品の Context が包まれていても探す)。見つからなければ null */
internal fun android.content.Context.findActivity(): android.app.Activity? {
    var c: android.content.Context? = this
    while (c is android.content.ContextWrapper) {
        if (c is android.app.Activity) return c
        c = c.baseContext
    }
    return null
}

/** 音量ボタンで USB DAC の音量を変えたときの表示(1.5 秒で消える) */
@Composable
private fun VolumeHud(vm: MainViewModel, modifier: Modifier) {
    val at = vm.volumeHudAt
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(at) {
        if (at == 0L) return@LaunchedEffect
        shown = true
        kotlinx.coroutines.delay(1500)
        shown = false
    }
    if (!shown) return
    val v = remember(at) { com.uyatame.ucrt.player.usb.UsbDac.volume() }
    val sch = FluentTheme.colors
    Row(
        modifier.widthIn(max = 320.dp).fillMaxWidth(0.8f).clip(RoundedCornerShape(24.dp)).background(sch.background1)
            .then(Modifier.border(1.dp, sch.stroke1, RoundedCornerShape(24.dp))).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AppIcons.Volume, null, Modifier.size(20.dp), tint = sch.foreground2)
        Spacer(Modifier.width(10.dp))
        Text(S(R.string.dac_volume), style = FluentTheme.typography.caption1Strong, color = sch.foreground1)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(sch.stroke1)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth((v / 100f).coerceIn(0f, 1f)).background(sch.brandForeground1))
        }
        Spacer(Modifier.width(10.dp))
        Text("$v", style = FluentTheme.typography.caption1Strong.copy(fontFeatureSettings = "tnum"), color = sch.foreground1, modifier = Modifier.widthIn(min = 24.dp))
    }
}
