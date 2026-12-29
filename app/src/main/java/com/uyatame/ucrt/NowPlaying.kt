@file:OptIn(ExperimentalFoundationApi::class)

package com.uyatame.ucrt

import com.uyatame.ucrt.glass.backdropSource
import androidx.compose.foundation.layout.asPaddingValues
import com.uyatame.ucrt.fluent.FluentIcons
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.basicMarquee
import android.app.Activity
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.composed
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.uyatame.ucrt.fluent.AlertDialog
import com.uyatame.ucrt.fluent.DropdownMenu
import com.uyatame.ucrt.fluent.DropdownMenuItem
import com.uyatame.ucrt.fluent.FilterChip
import com.uyatame.ucrt.fluent.FilterChipDefaults
import com.uyatame.ucrt.fluent.HorizontalDivider
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.IconButton
import com.uyatame.ucrt.fluent.LocalContentColor
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.ModalBottomSheet
import com.uyatame.ucrt.fluent.rememberModalBottomSheetState
import com.uyatame.ucrt.fluent.OutlinedIconButton
import com.uyatame.ucrt.fluent.OutlinedTextField
import com.uyatame.ucrt.fluent.Slider
import com.uyatame.ucrt.fluent.SliderDefaults
import com.uyatame.ucrt.fluent.Text
import com.uyatame.ucrt.fluent.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.data.outputMode
import com.uyatame.ucrt.library.ArtLoader
import com.uyatame.ucrt.library.QualityClass
import com.uyatame.ucrt.player.AudioEngine
import com.uyatame.ucrt.player.AudioInfo
import com.uyatame.ucrt.player.EqBands
import com.uyatame.ucrt.player.Lyrics
import com.uyatame.ucrt.player.LyricsLoader
import com.uyatame.ucrt.player.OutputKind
import com.uyatame.ucrt.player.PlayItem
import com.uyatame.ucrt.player.PlayerController
import com.uyatame.ucrt.player.usb.UsbDac
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** 再生中の曲のジャケット画像 */
@Composable
internal fun rememberArt(vm: MainViewModel, item: PlayItem): ImageBitmap? {
    if (item.cdTrack != null) return vm.cdCover
    val ctx = LocalContext.current
    val gen = ArtLoader.generation
    val img by produceState<ImageBitmap?>(ArtLoader.peek(item.artKey), item.artKey, item.artTrackUri, gen) {
        val k = item.artKey
        // 一覧で読んだ小さな画像があれば先に出し、再生画面用の元の大きさの画像に差し替える
        value = ArtLoader.peek(k)
        if (k != null) {
            value = kotlinx.coroutines.runInterruptible(Dispatchers.IO) { ArtLoader.load(ctx, k, item.artTrackUri, item.artCoverUri, fallbackUri = item.artFallbackUri) } ?: value
        }
    }
    return img
}

/** 再生中の曲のジャケットの小さな画像(和紙の背景など、ぼかして薄く敷くだけのもの) */
@Composable
internal fun rememberSmallItemArt(vm: MainViewModel, item: PlayItem): ImageBitmap? {
    if (item.cdTrack != null) return vm.cdCover
    val ctx = LocalContext.current
    val gen = ArtLoader.generation
    val img by produceState<ImageBitmap?>(ArtLoader.peek(item.artKey, 96), item.artKey, gen) {
        val k = item.artKey
        value = ArtLoader.peek(k, 96)
        if (k != null && value == null) {
            value = kotlinx.coroutines.runInterruptible(Dispatchers.IO) { ArtLoader.load(ctx, k, item.artTrackUri, item.artCoverUri, 96, item.artFallbackUri) }
        }
    }
    return img
}

/**
 * ジャケットの代表色。鮮やかな色を重く数えて平均し、背景に使いやすい明るさにそろえる。
 */
internal fun dominantColor(img: ImageBitmap): Color {
    val raw = img.asAndroidBitmap()
    // (描画用の画像は画素を読めないので、読める形に写す)
    val src = if (android.os.Build.VERSION.SDK_INT >= 26 && raw.config == Bitmap.Config.HARDWARE) raw.copy(Bitmap.Config.ARGB_8888, false) ?: return Color(0xFF2A2A2A) else raw
    val small = Bitmap.createScaledBitmap(src, 24, 24, true)
    val hsv = FloatArray(3)
    var r = 0.0
    var g = 0.0
    var b = 0.0
    var w = 0.0
    for (y in 0 until small.height) for (x in 0 until small.width) {
        val c = small.getPixel(x, y)
        android.graphics.Color.colorToHSV(c, hsv)
        val wt = 0.05 + hsv[1] * hsv[2]
        r += android.graphics.Color.red(c) * wt
        g += android.graphics.Color.green(c) * wt
        b += android.graphics.Color.blue(c) * wt
        w += wt
    }
    if (small !== src) small.recycle()
    if (w <= 0) return Color(0xFF2A2A2A)
    val avg = android.graphics.Color.rgb((r / w).toInt(), (g / w).toInt(), (b / w).toInt())
    android.graphics.Color.colorToHSV(avg, hsv)
    hsv[1] = hsv[1].coerceAtMost(0.75f)
    hsv[2] = hsv[2].coerceIn(0.32f, 0.58f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/** 再生画面の文字色など */
internal class PlayerColors(val content: Color, val sub: Color, val accent: Color, val ambient: Boolean, val panel: Color)

/** 再生画面の色。テーマに差し色があれば、アンビエントモード(暗い背景)のときだけその色を使う */
@Composable
private fun playerColors(ambient: Boolean, accent: Int = 0): PlayerColors {
    val c = playerColorsBase(ambient)
    return if (accent == 0 || !ambient) c else PlayerColors(c.content, c.sub, Color(accent), c.ambient, c.panel)
}

@Composable
private fun playerColorsBase(ambient: Boolean): PlayerColors = if (ambient) {
    PlayerColors(Color.White, Color.White.copy(alpha = 0.75f), Color(0xFFF3D58C), true, Color.White.copy(alpha = 0.12f))
} else {
    PlayerColors(
        FluentTheme.colors.foreground1, FluentTheme.colors.foreground2,
        FluentTheme.colors.paletteForeground, false, FluentTheme.colors.brandBackgroundTint,
    )
}

/** 再生画面の背景が暗いときは、状態バーの文字を白にする(右に出したままの再生画面では変えない) */
@Composable
private fun PlayerStatusBar(ambient: Boolean, inPane: Boolean) {
    val dark = ambient || FluentTheme.colors.background1.let { (it.red + it.green + it.blue) / 3 < 0.5f }
    val view = LocalView.current
    DisposableEffect(dark, inPane) {
        if (inPane) return@DisposableEffect onDispose {}
        val w = (view.context as? Activity)?.window
        val c = w?.let { WindowCompat.getInsetsController(it, view) }
        val before = c?.isAppearanceLightStatusBars
        c?.isAppearanceLightStatusBars = !dark
        onDispose { if (before != null) c?.isAppearanceLightStatusBars = before }
    }
}

/** ジャケットの代表色(背景の色付けに使う。色が変わるときはゆっくり変える) */
@Composable
internal fun rememberTint(art: ImageBitmap?): Color {
    val base by produceState(Color(0xFF2A2A2A), art) {
        val a = art
        value = if (a == null) Color(0xFF2A2A2A) else withContext(Dispatchers.Default) { runCatching { dominantColor(a) }.getOrNull() } ?: Color(0xFF2A2A2A)
    }
    val tint by animateColorAsState(base, tween(700), label = "tint")
    return tint
}

/**
 * 再生画面の背景。アンビエントモードでは、ジャケットを敷いて(設定によってぼかし)その色で染め、
 * 一時停止中は dim の分だけ暗くする。オフのときは上の方を薄く色付けする
 */
@Composable
private fun PlayerBackground(ambient: Boolean, blur: Boolean, blurLevel: Int, art: ImageBitmap?, tint: Color, dim: Float) {
    if (ambient) {
        if (art != null) {
            // ぼかさない設定では、ぼかしに対応していない端末(Android 11 以前)と同じく、そのまま薄く敷く
            Image(
                // ぼかしの強さは設定で 1〜10(1 段階で半径 14dp。5 が以前と同じ 70dp)
                art, null, if (blur) Modifier.fillMaxSize().blur((blurLevel * 14).dp) else Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop, alpha = 0.85f,
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(tint.copy(alpha = 0.55f), tint.copy(alpha = 0.35f), Color.Black.copy(alpha = 0.8f))),
            ),
        )
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
        // Fluent のアクリルの手ざわり(細かいノイズ)
        Box(Modifier.fillMaxSize().drawBehind { drawRect(noiseBrush, alpha = 0.04f) })
    } else {
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(tint.copy(alpha = 0.22f), Color.Transparent)),
            ),
        )
    }
}

/**
 * 全画面のプレイヤー。左右のページで「お気に入り|再生中|再生リスト」を切り替える。
 * アンビエントモードでは、ジャケットの色で画面を染め、一時停止中は暗くする。
 */
/**
 * ロック画面(システムのロックの上に重ねる再生画面)として出しているか。そのときは、ライブラリへ移る・曲を編集する・再生を止める・
 * キャストなど、ロックのまま触らせたくない操作を出さず、画面を閉じる操作も受け付けない(閉じるのは、解除のスワイプだけ)
 */
val LocalLockMode = androidx.compose.runtime.compositionLocalOf { false }

/**
 * ロック画面で操作できる部品(再生/一時停止・前へ・次へ・再生バー)の、画面の中の場所。
 * ロック画面は全体を受け止める層で覆い、ここに載っている場所だけ指を通す(ほかのボタンは見た目だけ)
 */
val LocalLockHotspots = androidx.compose.runtime.compositionLocalOf<MutableMap<String, androidx.compose.ui.geometry.Rect>?> { null }

/** ロック画面で操作できる部品として、場所を知らせる(ロック画面でなければ何もしない) */
fun Modifier.lockHotspot(key: String): Modifier = composed {
    val m = LocalLockHotspots.current
    if (m == null) this else this.onGloballyPositioned { m[key] = it.boundsInRoot() }
}

@Composable
fun NowPlayingScreen(vm: MainViewModel, s: AppSettings, onClose: () -> Unit) {
    val p = vm.player
    val cur = p.current ?: return
    val lock = LocalLockMode.current
    // 歌詞の編集(画面いっぱい。ロック画面では出さない)
    vm.lyricsEditItem?.let { item ->
        if (!lock) {
            LyricsEditorPage(vm, item) { vm.lyricsEditItem = null }
            return
        }
    }
    val ctx = LocalContext.current
    val art = rememberArt(vm, cur)
    val tint = rememberTint(art)
    val dim by animateFloatAsState(if (p.isPlaying) 0f else 0.4f, tween(500), label = "dim")
    val detail by produceState<AudioInfo.Detail?>(null, cur) {
        value = null
        value = withContext(Dispatchers.IO) { runCatching { AudioInfo.detail(ctx, cur) }.getOrNull() }
    }
    // (first = 読み終えたか。読んでいる間に「歌詞なし」を出さないため)
    val lyricsState by produceState<Pair<Boolean, Lyrics?>>(false to null, cur.id, cur.uri, vm.lyricsGen) {
        value = false to null
        value = true to withContext(Dispatchers.IO) { runCatching { LyricsLoader.load(ctx, cur) }.getOrNull() }
    }
    val lyrics = lyricsState.second
    LaunchedEffect(vm.trackMap) { vm.extras.onLibrary() }
    // UCRT で取り込んだ曲の、照合の結果(同じフォルダのログから)
    val rip by produceState<com.uyatame.ucrt.player.RipStatus?>(null, cur.uri, s.ripStatus) {
        value = null
        if (s.ripStatus) value = withContext(Dispatchers.IO) { com.uyatame.ucrt.player.RipStatus.load(ctx, cur) }
    }
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    var showSound by remember { mutableStateOf(false) }
    var showOutput by remember { mutableStateOf(false) }
    var showPath by remember { mutableStateOf(false) }
    var showRip by remember { mutableStateOf(false) }
    var showVolume by remember { mutableStateOf(false) }
    var showTimer by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }
    var showGuide by remember { mutableStateOf(false) }
    var savingQueue by remember { mutableStateOf(false) }
    var showCast by remember { mutableStateOf(false) }
    if (showCast) CastSheet { showCast = false }
    if (showSound) AudioSettingsSheet(vm, s) { showSound = false }
    if (showOutput) OutputDeviceSheet(vm, s) { showOutput = false }
    if (showPath) SignalPathSheet(vm, s, detail, { showOutput = true }, { showVolume = true }, { showSound = true }) { showPath = false }
    if (showRip) rip?.let { r -> RipLogSheet(r) { showRip = false } }
    if (showVolume) VolumeSheet(vm, { showVolume = false })
    if (showTimer) SleepTimerDialog(p, s.sleepFade, { vm.set(com.uyatame.ucrt.data.Keys.sleepFade, it) }) { showTimer = false }
    if (showSpeed) SpeedDialog(vm, s) { showSpeed = false }
    if (showGuide) GuideDialog { showGuide = false }
    if (savingQueue) SaveQueueDialog(vm) { savingQueue = false }

    // サイドメニューの「再生リスト」から開いたときは、再生リストのページから
    val startPage = remember { vm.playerStartPage }
    val pager = rememberPagerState(initialPage = startPage) { 3 }
    // (タブレットモードで右に出したままのときも、そのページへ移る)
    LaunchedEffect(vm.playerStartPage) {
        val to = vm.playerStartPage
        if (to != 1) {
            if (pager.currentPage != to) pager.animateScrollToPage(to)
            vm.playerStartPage = 1
        }
    }
    val scope = rememberCoroutineScope()
    // タブレットモードの右の再生画面は閉じない(戻るは左の画面に任せる)
    val inPane = LocalInPane.current
    // ロック画面では、戻るでは閉じない(閉じるのは、解除のスワイプだけ)
    BackHandler(enabled = !inPane && !lock, onBack = onClose)
    // 左右のページを表示中は、戻るで再生中のページへ
    BackHandler(enabled = pager.currentPage != 1) { scope.launch { pager.animateScrollToPage(1) } }

    // Calm の再生画面(ZX900 型。CalmPlayer.kt)。文字の色は背景の設定とテーマの明暗で決まる
    // Liquid Glass でも、背景は設定どおり。操作のガラスには、背景を小さくぼかした静止画(曲ごとに 1 回だけ作る)を切り取って映す
    val glass = com.uyatame.ucrt.glass.LocalGlass.current
    val pal = calmPalFor(s.playerBg)
    var pageSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    // シートとメニューの後ろに映す写し
    val cover = com.uyatame.ucrt.glass.rememberBackdrop(measure = false)
    if (glass.blur && !inPane) com.uyatame.ucrt.glass.RegisterFrame(cover, cover = true)
    PlayerStatusBar(pal.dark, inPane)
    CompositionLocalProvider(LocalCalmPal provides pal) {
    val col = calmPlayerColors()
    // 一時停止の黒寄せ(今の見た目と同じ 0.5 秒)
    val pausedDim by animateFloatAsState(if (p.isPlaying) 0f else 1f, tween(500), label = "glassDim")
    val artBd = if (glass.on) rememberGlassPage(s.playerBg, tint, art, pageSize, pausedDim) else null

    // 下にある画面へタッチが抜けないよう、空の pointerInput で受け止める
    Box(Modifier.fillMaxSize().onSizeChanged { pageSize = it }.backdropSource(cover, glass.blur && !inPane).background(if (pal.dark) Color.Black else FluentTheme.colors.background1).pointerInput(Unit) {}) {
        if (glass.on) GlassPageBackground(s.playerBg, tint, art, p.isPlaying, artBd, pausedDim)
        else CalmBackground(s.playerBg, tint, art, p.isPlaying)
        CompositionLocalProvider(
            LocalContentColor provides col.content,
            com.uyatame.ucrt.glass.LocalArtBackdrop provides artBd,
            // 再生画面の中では、アプリの一覧を透ける元にしない
            com.uyatame.ucrt.glass.LocalBackdrop provides null,
        ) {
            // 横向きでは、カメラの切り欠きが左右に来るので、そこも避ける
            val bars = when {
                inPane -> Modifier.windowInsetsPadding(
                    WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.End),
                )
                isLandscape() -> Modifier.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                // (ロック画面では状態バーを隠すので、切り欠きの分も見る)
                else -> Modifier.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Vertical))
            }
            Column(Modifier.fillMaxSize().then(bars)) {
                // ---- 上の帯: 閉じる・ページの切り替え・メニュー ----
                CalmTopBar(
                    detail, s, lock, inPane,
                    rip, onRip = { showRip = true }, onPath = { showPath = true },
                    onOutput = { showOutput = true }, onVolume = { showVolume = true }, onClose = onClose,
                ) { close ->
                    CalmMenuItems(
                        vm, s, cur, close,
                        onTimer = { showTimer = true }, onSpeed = { showSpeed = true }, onGuide = { showGuide = true },
                        onCast = { showCast = true }, onStop = { p.stop(); onClose() },
                        onSound = { showSound = true }, onPath = { showPath = true },
                        onOutput = { showOutput = true }, onVolume = { showVolume = true },
                    )
                }
                // (Liquid Glass のロック画面では大きい時計と重なり、ページも替えられないので、点は場所だけ残す)
                // (ロック画面ではページをめくれず、時計とも重なるので、場所だけ空けて出さない)
                if (lock) Box(Modifier.alpha(0f)) { CalmPageDots(pager.currentPage) {} }
                else CalmPageDots(pager.currentPage) { scope.launch { pager.animateScrollToPage(it) } }
                HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), userScrollEnabled = !lock) { page ->
                    when (page) {
                        0 -> FavoritesPanel(vm, col)
                        1 -> CalmPlayerPage(
                            vm, s, cur, art, lyrics, lyricsState.first, showLyrics, col,
                            onToggleLyrics = { showLyrics = !showLyrics },
                            onClose = onClose,
                            onSound = { showSound = true },
                            onTimer = { showTimer = true },
                            onQueue = { scope.launch { pager.animateScrollToPage(2) } },
                            onSpeed = { showSpeed = true },
                            onCast = if (s.featureOn(Features.CAST)) ({ showCast = true }) else null,
                        )
                        else -> QueuePanel(vm, col) { savingQueue = true }
                    }
                }
            }
        }
    }
    }
}

// =====================================================================
// 再生中のページ
// =====================================================================

/** 前・次のボタン(形はテーマで変わる: outline・solid・capsule アイコンだけ / square 角丸の四角) */
@Composable
private fun TransportSkip(prev: Boolean, enabled: Boolean, size: Dp, col: PlayerColors, ctl: String, modifier: Modifier, onClick: () -> Unit) {
    val tint = if (enabled) col.content else col.sub.copy(alpha = 0.3f)
    val m = modifier.size(size)
    val icon: @Composable () -> Unit = {
        Icon(
            if (prev) AppIcons.SkipPrevious else AppIcons.SkipNext,
            if (prev) S(R.string.previous_track) else S(R.string.next_track),
            Modifier.size(size * (if (ctl == "square") 0.47f else 0.55f)), tint = tint,
        )
    }
    when (ctl) {
        "solid", "capsule" -> IconButton(onClick, m, enabled = enabled) { icon() }
        "square" -> OutlinedIconButton(
            onClick, m, enabled = enabled, shape = RoundedCornerShape(FluentTheme.corners.popover), border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
            colors = com.uyatame.ucrt.fluent.IconButtonDefaults.outlinedIconButtonColors(
                containerColor = if (col.ambient) Color.Black.copy(alpha = 0.25f) else col.panel,
            ),
        ) { icon() }
        // 標準: 輪を付けず、アイコンだけ(Fluent の Subtle のボタン。押すと薄い面が出る)
        else -> IconButton(onClick, m, enabled = enabled) { icon() }
    }
}

/** 再生・一時停止のボタン(outline アイコンだけ / solid 文字の色で塗る / capsule・square 差し色で塗る) */
@Composable
private fun TransportPlay(playing: Boolean, size: Dp, col: PlayerColors, ctl: String, modifier: Modifier, onClick: () -> Unit) {
    val onAccent = if (col.accent.luminance() > 0.5f) Color(0xFF101418) else Color.White
    val onContent = if (col.content.luminance() > 0.5f) Color(0xFF0B1E3A) else Color.White
    val fg = when (ctl) { "solid" -> onContent; "capsule", "square" -> onAccent; else -> col.content }
    val icon: @Composable () -> Unit = {
        Icon(
            if (playing) AppIcons.Pause else FluentIcons.Play,
            if (playing) S(R.string.pause) else S(R.string.play),
            // (輪のない標準では、アイコンを大きめに)
            Modifier.size(size * (if (ctl == "outline") 0.62f else 0.52f)), tint = fg,
        )
    }
    when (ctl) {
        "solid", "capsule", "square" -> com.uyatame.ucrt.fluent.FilledIconButton(
            onClick, modifier.size(if (ctl == "capsule") size * 0.86f else size),
            shape = if (ctl == "square") RoundedCornerShape(FluentTheme.corners.surface) else CircleShape,
            colors = com.uyatame.ucrt.fluent.IconButtonDefaults.filledIconButtonColors(
                containerColor = if (ctl == "solid") col.content else col.accent, contentColor = fg,
            ),
        ) { icon() }
        // 標準: 輪を付けず、大きなアイコンだけ
        else -> IconButton(onClick, modifier.size(size)) { icon() }
    }
}

/** 再生の速さの表示(1.25× など) */
internal fun speedLabel(pct: Int): String =
    S(R.string.speed_x, java.math.BigDecimal(pct).movePointLeft(2).stripTrailingZeros().let { if (it.scale() < 1) it.setScale(1) else it }.toPlainString())

/** 再生速度(0.5〜2 倍。音程は変えない)。動かすとすぐに効く */
@Composable
private fun SpeedDialog(vm: MainViewModel, s: AppSettings, onDismiss: () -> Unit) {
    var v by remember { mutableStateOf(s.playSpeed.toFloat()) }
    fun apply(pct: Int) { v = pct.toFloat(); vm.set(com.uyatame.ucrt.data.Keys.playSpeed, pct) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(FluentIcons.Speed, null) },
        title = { Text(S(R.string.play_speed)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(S(R.string.play_speed_desc), style = FluentTheme.typography.body2, color = FluentTheme.colors.foreground2)
                Text(
                    speedLabel((v / 5f).roundToInt() * 5), style = FluentTheme.typography.largeTitle,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
                Slider(
                    value = v, onValueChange = { v = it }, valueRange = 50f..200f, steps = 29,
                    onValueChangeFinished = { apply((v / 5f).roundToInt() * 5) },
                )
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (pct in listOf(75, 100, 125, 150, 200)) {
                        FilterChip(selected = (v / 5f).roundToInt() * 5 == pct, onClick = { apply(pct) }, label = { Text(speedLabel(pct)) })
                    }
                }
                if (AudioEngine.wantUsbDirect || AudioEngine.bitPerfectActive) {
                    Text(S(R.string.play_speed_unavailable), style = FluentTheme.typography.caption1, color = FluentTheme.colors.warningForeground1)
                }
            }
        },
        dismissButton = { TextButton({ apply(100) }) { Text(S(R.string.reset)) } },
        confirmButton = { TextButton(onDismiss) { Text(S(R.string.close)) } },
    )
}

/** 前・再生・次をまとめる帯(テーマが capsule のときだけ面を付ける) */
@Composable
private fun TransportGroup(col: PlayerColors, ctl: String, content: @Composable () -> Unit) {
    if (ctl != "capsule") { content(); return }
    Row(
        Modifier.clip(CircleShape).background(if (col.ambient) Color.Black.copy(alpha = 0.32f) else col.panel).padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) { content() }
}

/** ジャケット。左右にスワイプすると前後の曲へ、タップで歌詞 */
@Composable
internal fun SwipeCover(
    art: ImageBitmap?,
    compact: Boolean,
    overlay: String?,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onTap: () -> Unit,
    corner: Dp = 12.dp,
    frame: Boolean = false,
    glow: Color? = null,
    /** ジャケットの上に重ねるもの(Calm のメーターの「重ねる」) */
    extra: (@Composable androidx.compose.foundation.layout.BoxScope.() -> Unit)? = null,
    /** ジャケットを描かない(設定「ジャケットを隠す」。左右へのスワイプ・タップはそのまま使える) */
    hidden: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val shift = remember { Animatable(0f) }
    val shape = RoundedCornerShape(corner)
    var width by remember { mutableIntStateOf(1) }
    val prevNow by rememberUpdatedState(onPrev)
    val nextNow by rememberUpdatedState(onNext)
    Box(
        // 画像の縦横の比率のまま出す(正方形に切り抜かない。8cm CD の短冊ジャケット(約 1:2.5)も収まるよう、1:3〜3:1 まで)
        Modifier.widthIn(max = 460.dp).aspectRatio(
            art?.let { (it.width.toFloat() / it.height.coerceAtLeast(1)).coerceIn(0.33f, 3f) } ?: 1f,
            matchHeightConstraintsFirst = true,
        )
            .onSizeChanged { width = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        val v = shift.value
                        val w = width.toFloat()
                        scope.launch {
                            when {
                                v <= -w * 0.22f -> {
                                    shift.animateTo(-w, tween(150))
                                    nextNow()
                                    shift.snapTo(w * 0.6f)
                                    shift.animateTo(0f, tween(220))
                                }
                                v >= w * 0.22f -> {
                                    shift.animateTo(w, tween(150))
                                    prevNow()
                                    shift.snapTo(-w * 0.6f)
                                    shift.animateTo(0f, tween(220))
                                }
                                else -> shift.animateTo(0f, tween(200))
                            }
                        }
                    },
                    onDragCancel = { scope.launch { shift.animateTo(0f, tween(200)) } },
                ) { change, d ->
                    change.consume()
                    scope.launch { shift.snapTo(shift.value + d) }
                }
            }
            .graphicsLayer {
                translationX = shift.value
                rotationZ = shift.value / width * 5f
                alpha = 1f - (abs(shift.value) / width * 0.7f).coerceIn(0f, 0.7f)
            }
            // テーマ: 額縁(細い線で囲む)・光(影をテーマの差し色にする)
            .then(
                if (frame && !hidden) Modifier.border(1.dp, LocalContentColor.current.copy(alpha = 0.4f), RoundedCornerShape(corner + 3.dp)).padding(3.dp)
                else Modifier,
            )
            .then(
                if (hidden) Modifier
                else if (glow != null) Modifier.shadow(if (compact) 18.dp else 32.dp, shape, ambientColor = glow, spotColor = glow)
                // Calm: 影は使わない
                else if (com.uyatame.ucrt.fluent.FluentFlat.on) Modifier
                else Modifier.shadow(if (compact) 12.dp else 24.dp, shape),
            )
            .clip(shape)
            .clickable(remember { MutableInteractionSource() }, null, onClick = onTap),
    ) {
        if (!hidden) CoverBox(art, Modifier.fillMaxSize(), corner, themed = false)
        extra?.invoke(this)
        if (overlay != null) {
            // 再生位置をドラッグしている間は、ジャケットの上に大きく時刻を出す
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                val big = with(androidx.compose.ui.platform.LocalDensity.current) { minOf(44.sp.toPx(), width / 4.6f).toSp() }
                Text(overlay, color = Color.White, fontSize = big, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** 歌詞。時刻付きなら今の行を強調して追いかけ、行をタップするとその位置へ */
@Composable
internal fun LyricsView(l: Lyrics, posMs: () -> Long, col: PlayerColors, modifier: Modifier, subs: Boolean = true, onSeek: (Long) -> Unit) {
    val st = rememberLazyListState()
    // 訳と読みの行(同じ時刻に続けて書かれた行)は、歌う行の下に小さく出す
    val rows = remember(l) { com.uyatame.ucrt.player.LyricRows.of(l) }
    // 今の行が変わったときだけ描き直す(再生位置が変わるたびには描き直さない)
    val now by remember(l) { derivedStateOf { if (l.synced) com.uyatame.ucrt.player.LyricRows.indexAt(rows, posMs()) else -1 } }
    LaunchedEffect(now) {
        if (now >= 0) runCatching { st.animateScrollToItem((now - 2).coerceAtLeast(0)) }
    }
    LazyColumn(state = st, modifier = modifier, contentPadding = PaddingValues(vertical = 32.dp)) {
        itemsIndexed(rows) { i, line ->
            val active = i == now
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = l.synced) { onSeek(line.timeMs) }
                    .padding(horizontal = 8.dp, vertical = if (l.synced) 7.dp else 2.dp),
            ) {
            Text(
                line.text.ifEmpty { if (l.synced) "♪" else "" },
                style = if (l.synced) FluentTheme.typography.title2 else FluentTheme.typography.body1,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                color = when {
                    !l.synced -> col.content
                    active -> col.content
                    else -> col.sub.copy(alpha = 0.5f)
                },
            )
            if (subs) for (t in line.subs) {
                Text(t, style = FluentTheme.typography.body1, color = if (active) col.sub else col.sub.copy(alpha = 0.45f), modifier = Modifier.padding(top = 2.dp))
            }
            }
        }
    }
}

// =====================================================================
// お気に入り・再生リストのページ
// =====================================================================

/** 再生画面の一覧の行 */
@Composable
private fun PanelRow(
    vm: MainViewModel,
    item: PlayItem,
    active: Boolean,
    col: PlayerColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (active) col.panel else Color.Transparent)
            .clickable(onClick = onClick).padding(start = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        Box {
            PlayArt(vm, item, Modifier.size(44.dp), 6.dp, 44.dp)
            if (active) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(AppIcons.Bars, null, Modifier.size(18.dp), tint = Color.White) }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.title, style = FluentTheme.typography.body1, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, color = col.content,
            )
            Text(item.artist, style = FluentTheme.typography.caption1, maxLines = 1, overflow = TextOverflow.Ellipsis, color = col.sub)
        }
        Text(fmtMs(item.durationMs), style = FluentTheme.typography.caption1Strong, color = col.sub, modifier = Modifier.padding(horizontal = 6.dp))
        trailing?.invoke()
    }
}

@Composable
private fun FavoritesPanel(vm: MainViewModel, col: PlayerColors) {
    val map = vm.trackMap
    val songs = remember(vm.store.favTracks, map) { vm.store.favTracks.mapNotNull { map[it] } }
    val items = remember(songs) { songs.map { vm.itemOf(it) } }
    val playingUri = vm.player.current?.uri?.toString()
    if (songs.isEmpty()) {
        Column(
            Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(FluentIcons.HeartOutline, null, Modifier.size(48.dp), tint = col.sub)
            Spacer(Modifier.height(12.dp))
            Text(S(R.string.no_favorite_songs_yet), style = FluentTheme.typography.body1Strong, color = col.content)
            Spacer(Modifier.height(6.dp))
            Text(
                S(R.string.tap_heart_in_player_to),
                style = FluentTheme.typography.caption1, color = col.sub, textAlign = TextAlign.Center,
            )
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
        item(key = "\u0000head") {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(S(R.string.favorite_songs), style = FluentTheme.typography.body1Strong, color = col.content)
                    Text(S(R.string.songs_4, songs.size), style = FluentTheme.typography.caption1, color = col.sub)
                }
                IconButton({ vm.playTracks(songs, 0, shuffle = true) }) { Icon(AppIcons.Shuffle, S(R.string.shuffle_2), tint = col.content) }
                IconButton({ vm.playTracks(songs, 0) }) { Icon(FluentIcons.Play, S(R.string.play), tint = col.content) }
            }
        }
        itemsIndexed(items, key = { i, _ -> "f:" + songs[i].uri }) { i, it ->
            PanelRow(
                vm, it, it.artTrackUri == playingUri, col, { vm.playTracks(songs, i) },
                trailing = {
                    IconButton({ vm.toggleFav(songs[i].uri) }) {
                        Icon(FluentIcons.Heart, S(R.string.remove_from_favorites), tint = col.accent)
                    }
                },
            )
        }
    }
}

@Composable
private fun QueuePanel(vm: MainViewModel, col: PlayerColors, onSave: () -> Unit) {
    val p = vm.player
    val q = p.queue
    val st = rememberLazyListState(initialFirstVisibleItemIndex = p.index.coerceAtLeast(0))
    val reorder = rememberReorder(st, 1) { a, b -> p.move(a, b) }
    var confirmClear by remember { mutableStateOf(false) }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(S(R.string.clear_songs_after_this_one)) },
            confirmButton = { TextButton({ p.clearUpcoming(); confirmClear = false }) { Text(S(R.string.clear)) } },
            dismissButton = { TextButton({ confirmClear = false }) { Text(S(R.string.cancel)) } },
        )
    }
    // 後ろの曲の合計は、再生リストが変わったときだけ数える(再生位置は見出しの中で読む)
    val after = remember(q, p.index) { q.drop(p.index + 1).sumOf { it.durationMs } }
    // 保存できる曲があるか(再生位置が進むたびに全曲を調べ直さない)
    val savable = remember(q) { q.any { it.uri != null } }
    // 残り時間は秒が変わったときだけ描き直す(0.25 秒ごとの再生位置の更新を、毎回の描き直しにしない)
    val left by remember(after) { derivedStateOf { (after + (p.durationMs - p.positionMs).coerceAtLeast(0)) / 1000 * 1000 } }
    LazyColumn(state = st, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 24.dp)) {
        item(key = "\u0000head") {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(S(R.string.queue), style = FluentTheme.typography.body1Strong, color = col.content)
                    Text(
                        S(R.string.of_left, p.index + 1, q.size, fmtMs(left)),
                        style = FluentTheme.typography.caption1, color = col.sub,
                    )
                }
                if (savable) {
                    IconButton(onSave) { Icon(AppIcons.PlaylistAdd, S(R.string.save_as_playlist), tint = col.content) }
                }
                if (p.index < q.lastIndex) {
                    IconButton({ confirmClear = true }) { Icon(FluentIcons.Delete, S(R.string.clear_upcoming), tint = col.content) }
                }
            }
        }
        itemsIndexed(q, key = { _, it -> it.id }) { i, it ->
            val dragging = reorder.dragging == i
            PanelRow(
                vm, it, i == p.index, col, { p.jumpTo(i) },
                modifier = Modifier.reorderItem(reorder, i).then(
                    if (dragging) Modifier.clip(RoundedCornerShape(12.dp)).background(
                        if (col.ambient) Color.Black.copy(alpha = 0.7f) else FluentTheme.colors.background5,
                    ) else Modifier,
                ),
                leading = { DragHandle(reorder, i, col.sub) },
                trailing = {
                    IconButton({ vm.removeFromQueue(i) }) { Icon(FluentIcons.Dismiss, S(R.string.remove_from_queue), tint = col.sub) }
                },
            )
        }
    }
}

@Composable
private fun SaveQueueDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    var name by remember {
        mutableStateOf(java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date()))
    }
    AlertDialog(
        scroll = true,
        onDismissRequest = onDismiss,
        title = { Text(S(R.string.save_as_playlist)) },
        text = {
            Column {
                Text(
                    S(R.string.saves_songs_in_queue_except),
                    style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(S(R.string.name)) })
            }
        },
        confirmButton = { TextButton({ vm.saveQueueAsPlaylist(name); onDismiss() }, enabled = name.isNotBlank()) { Text(S(R.string.save)) } },
        dismissButton = { TextButton(onDismiss) { Text(S(R.string.cancel)) } },
    )
}

// =====================================================================
// 音量・スリープタイマー・操作ガイド
// =====================================================================

/** 音量。USB DAC 直接出力のときは DAC の音量、それ以外は端末のメディア音量 */
@Composable
private fun VolumeSheet(vm: MainViewModel, onDismiss: () -> Unit, system: Boolean = false) {
    val ctx = LocalContext.current
    // ほかのアプリの音(system)は、DAC を直接使っていても Android の音量で変える
    val st by vm.settings.collectAsState()
    // まだ鳴らしていない(DAC を開く前)でも、USB DAC 直接出力を使う設定で DAC がつながっていれば、DAC の音量(100 段階)を出す
    // (端末の音量の 15 段階を出すと、DAC の音量が変えられない)
    val usb = !system && (AudioEngine.output?.kind == OutputKind.UsbDirect || UsbDac.inUse ||
        (st.outputMode == 2 && remember(st.outputMode) { UsbDac.findDac() != null }))
    // 細かい音量: 通常の出力では、アプリの中の音量(0.5 dB ごと、200 段階)を変える
    val fine = !system && !usb && st.fineVolume
    val am = remember { androidx.core.content.ContextCompat.getSystemService(ctx, AudioManager::class.java)!! }
    val max = if (usb) 100 else if (fine) 200 else am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    fun read(): Int = if (usb) UsbDac.volume() else if (fine) vm.settings.value.appVolumeStep else am.getStreamVolume(AudioManager.STREAM_MUSIC)
    var v by remember(usb) { mutableIntStateOf(read()) }
    var touching by remember { mutableStateOf(false) }
    // 本体の音量ボタンで変えたときも表示を合わせる
    LaunchedEffect(usb) {
        while (true) {
            delay(400)
            // 画面が見えていない間は、ここで待つ(音量を何度も問い合わせない)
            androidx.compose.runtime.withFrameNanos { }
            if (!touching) v = read()
        }
    }
    fun setVol(nv: Int, save: Boolean) {
        val x = nv.coerceIn(0, max)
        v = x
        if (usb) vm.setUsbVolume(x, save)
        else if (fine) {
            AudioEngine.appVolume = AudioEngine.appVolumeOf(x)
            if (save) vm.set(com.uyatame.ucrt.data.Keys.appVolumeStep, x)
        } else runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, x, 0) }
    }
    val land = isLandscape()
    val title: @Composable () -> Unit = {
        Text(S(R.string.volume), style = FluentTheme.typography.title2)
        Text(
            (AudioEngine.output?.name ?: S(R.string.output)) + (if (usb) S(R.string.dac_volume_2) else "") +
                (if (fine) S(R.string.fine_volume_now, "%.1f".format((v - 200) * 0.5f)) else ""),
            style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
        )
    }
    val buttons: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedIconButton({ setVol(v - 1, true) }, Modifier.size(52.dp)) { Text("−", fontSize = 24.sp) }
            Spacer(Modifier.width(48.dp))
            OutlinedIconButton({ setVol(v + 1, true) }, Modifier.size(52.dp)) { Text("+", fontSize = 24.sp) }
        }
        Text(
            S(R.string.trace_around_dial_for_larger),
            style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
    // 半分だけ開くと、画面の高さが足りない端末ではダイヤルの下のボタンが隠れるので、いつも全体を出す
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        if (land) {
            // 横向き: 左にダイヤル、右に名前とボタン
            Row(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
            ) {
                VolumeDial(v, max, { touching = it }, { setVol(it, false) }, { setVol(v, true) }, 200.dp)
                Spacer(Modifier.width(32.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    title()
                    Spacer(Modifier.height(16.dp))
                    buttons()
                }
            }
        } else {
            // ダイヤルは画面の高さに合わせて小さくし(高さの 4 割まで)、それでも収まらなければスクロールできるようにする
            val dial = minOf(240, (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.4f).toInt()).coerceAtLeast(160).dp
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                title()
                Spacer(Modifier.height(16.dp))
                VolumeDial(v, max, { touching = it }, { setVol(it, false) }, { setVol(v, true) }, dial)
                Spacer(Modifier.height(8.dp))
                buttons()
            }
        }
    }
}

/**
 * 大きなダイヤル。指でなぞった角度の分だけ変わる(急に最大にならないよう、触った場所へは飛ばない)。
 */
@Composable
private fun VolumeDial(value: Int, max: Int, onTouch: (Boolean) -> Unit, onChange: (Int) -> Unit, onDone: () -> Unit, dialSize: Dp = 240.dp) {
    val startAngle = 135f
    val sweep = 270f
    val cur by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val touch by rememberUpdatedState(onTouch)
    val track = FluentTheme.colors.background5
    val active = FluentTheme.colors.brandForeground1
    Box(
        Modifier.size(dialSize).pointerInput(max) {
            var acc = 0f
            var prev = 0f
            fun angleOf(o: Offset): Float =
                Math.toDegrees(atan2((o.y - size.height / 2f).toDouble(), (o.x - size.width / 2f).toDouble())).toFloat()
            detectDragGestures(
                onDragStart = { o -> touch(true); acc = cur.toFloat(); prev = angleOf(o) },
                onDragEnd = { touch(false); done() },
                onDragCancel = { touch(false); done() },
            ) { ch, _ ->
                ch.consume()
                val a = angleOf(ch.position)
                var d = a - prev
                if (d > 180f) d -= 360f
                if (d < -180f) d += 360f
                prev = a
                acc = (acc + d / sweep * max).coerceIn(0f, max.toFloat())
                val nv = acc.roundToInt()
                if (nv != cur) change(nv)
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize().padding(16.dp)) {
            val stroke = 18.dp.toPx()
            val inset = stroke / 2
            val arcSize = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke)
            val tl = Offset(inset, inset)
            drawArc(track, startAngle, sweep, false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            val f = (value.toFloat() / max).coerceIn(0f, 1f)
            drawArc(active, startAngle, sweep * f, false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            val ang = Math.toRadians((startAngle + sweep * f).toDouble())
            val rad = (size.width - stroke) / 2f
            val c = Offset(size.width / 2f + rad * cos(ang).toFloat(), size.height / 2f + rad * sin(ang).toFloat())
            drawCircle(Color.White, stroke * 0.75f, c)
            drawCircle(active, stroke * 0.75f, c, style = Stroke(3.dp.toPx()))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // (文字の大きさの設定が大きくても、ダイヤルの輪に重ならないように、ダイヤルの大きさから決める)
            Text("$value", fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { (dialSize * 0.233f).toSp() }, fontWeight = FontWeight.Bold, maxLines = 1)
            Text("/ $max", style = FluentTheme.typography.body2Strong, color = FluentTheme.colors.foreground2)
        }
    }
}

@Composable
private fun SleepTimerDialog(p: PlayerController, fade: Boolean, onFade: (Boolean) -> Unit, onDismiss: () -> Unit) {
    val left = if (p.sleepAtMs > 0) ((p.sleepAtMs - SystemClock.elapsedRealtime()) / 60_000L + 1).coerceAtLeast(1) else 0L
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(S(R.string.sleep_timer)) },
        text = {
            // 横向きの電話では収まらないので、スクロールできるようにする
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    when {
                        p.stopAfterTrack -> S(R.string.stops_at_end_of_this)
                        left > 0 -> S(R.string.stops_in_about_min, left)
                        else -> S(R.string.pauses_playback_after_selected_time)
                    },
                    style = FluentTheme.typography.body2, color = FluentTheme.colors.brandForeground1,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                listOf(15, 30, 45, 60, 90, 120).forEach { m ->
                    Text(
                        S(R.string.min_2, m),
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { p.setSleep(m); onDismiss() }
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                        style = FluentTheme.typography.body1,
                    )
                }
                Text(
                    S(R.string.at_end_of_this_song),
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { p.stopAtTrackEnd(true); onDismiss() }
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                    style = FluentTheme.typography.body1,
                )
                SwitchRow(S(R.string.sleep_fade), S(R.string.sleep_fade_desc), fade, onFade)
            }
        },
        confirmButton = {
            if (left > 0 || p.stopAfterTrack) {
                TextButton({ p.setSleep(0); onDismiss() }) { Text(S(R.string.turn_off_timer)) }
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(S(R.string.close)) } },
    )
}

@Composable
private fun GuideDialog(onDismiss: () -> Unit) {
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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(S(R.string.gesture_guide)) },
        text = {
            LazyColumn {
                itemsIndexed(rows) { _, (k, v) ->
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(k, style = FluentTheme.typography.body2Strong, color = FluentTheme.colors.brandForeground1)
                        Text(v, style = FluentTheme.typography.body2)
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(S(R.string.close)) } },
    )
}

// =====================================================================
// ほかの音楽アプリ(ストリーミングサービスなど)の再生画面
// =====================================================================

/**
 * ほかのアプリで再生中の曲を、このアプリの再生画面と同じ見た目(アンビエントモードを含む)で表示・操作する。
 * 音はそのアプリから出るので、音質の表示や再生リストなどは無い
 */
@Composable
fun ExternalPlayerScreen(vm: MainViewModel, s: AppSettings, onClose: () -> Unit) {
    val ext = com.uyatame.ucrt.player.ExternalMedia
    val n = ext.now ?: return
    val ctx = LocalContext.current
    // 背景の設定: 0 = アンビエント(ジャケットをぼかす)、1 = 和紙、2 = ジャケット、3 = なし。和紙と「なし」は、テーマの明暗の上に出す
    val ambient = s.playerBg == 0 || s.playerBg == 2
    val art = n.art
    val tint = rememberTint(art)
    val dim by animateFloatAsState(if (n.playing) 0f else 0.4f, tween(500), label = "dim")
    var showVolume by remember { mutableStateOf(false) }
    if (showVolume) VolumeSheet(vm, { showVolume = false }, system = true)
    BackHandler(onBack = onClose)
    PlayerStatusBar(ambient, inPane = false)
    val ut = LocalUiTheme.current
    val col = playerColors(ambient, ut.accent)
    // 再生位置は自分で進める(アプリからの知らせは、再生・一時停止・移動のときにしか来ない)
    var pos by remember { androidx.compose.runtime.mutableLongStateOf(n.positionNow()) }
    LaunchedEffect(n) {
        while (true) {
            pos = n.positionNow()
            // 止まっている間は位置が進まない(再生し直すと n が変わるので、ここからやり直す)
            if (!n.playing) break
            delay(500)
        }
    }
    var seeking by remember(n.title) { mutableStateOf<Float?>(null) }
    val dur = n.durationMs.coerceAtLeast(1)

    // シートとメニューの後ろに映す写し(Liquid Glass)
    val blurOn = com.uyatame.ucrt.glass.LocalGlass.current.blur
    val cover = com.uyatame.ucrt.glass.rememberBackdrop(measure = false)
    if (blurOn) com.uyatame.ucrt.glass.RegisterFrame(cover, cover = true)
    Box(Modifier.fillMaxSize().backdropSource(cover, blurOn).playerBackdrop(ambient).pointerInput(Unit) {}) {
        if (s.playerBg == 1) CalmBackground(1, tint, art, n.playing)
        else PlayerBackground(ambient, s.playerBg == 0, 5, art, tint, dim)
        CompositionLocalProvider(LocalContentColor provides col.content) {
            val bars = if (isLandscape()) Modifier.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
            else Modifier.systemBarsPadding()
            Column(Modifier.fillMaxSize().then(bars)) {
                // ---- 上の帯: 閉じる・どのアプリで再生中か・アプリを開く ----
                Row(Modifier.fillMaxWidth().padding(top = 4.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClose) { Icon(FluentIcons.ChevronDown, S(R.string.close), tint = col.content) }
                    Text(
                        S(R.string.playing_in_app, n.appName), style = FluentTheme.typography.body2Strong, fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconButton({ menu = true }) { Icon(FluentIcons.MoreVertical, S(R.string.menu), tint = col.content) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(S(R.string.open_app, n.appName)) },
                                leadingIcon = { Icon(FluentIcons.SignOut, null) },
                                onClick = { menu = false; ext.openApp(ctx) },
                            )
                        }
                    }
                }
                var drag by remember { mutableStateOf(0f) }
                BoxWithConstraints(
                    Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
                        // 下へスワイプで閉じる(いつもの再生画面と同じ)
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (drag > 80.dp.toPx()) onClose()
                                drag = 0f
                            },
                            onDragCancel = { drag = 0f },
                        ) { _, d -> drag += d }
                    },
                ) {
                    val compact = maxHeight < 640.dp || maxWidth < 340.dp
                    val tiny = maxHeight < 540.dp
                    val land = isLandscape()
                    val tight = land && maxHeight < 420.dp
                    val pageH = maxHeight
                    val playSize = if (tight) 56.dp else if (compact) 64.dp else 80.dp
                    val skipSize = if (tight) 44.dp else if (compact) 50.dp else 60.dp
                    val artPane: @Composable (Modifier) -> Unit = { m ->
                        Box(m, contentAlignment = Alignment.Center) {
                            SwipeCover(
                                art, compact,
                                overlay = seeking?.let { fmtMs((it * dur).toLong()) },
                                onPrev = { if (n.canPrev) ext.previous() }, onNext = { if (n.canNext) ext.next() }, onTap = {},
                                corner = ut.artCorner.dp, frame = ut.artFrame, glow = if (ut.artGlow) col.accent else null,
                                hidden = s.playerHideArt,
                            )
                        }
                    }
                    val controls: @Composable ColumnScope.() -> Unit = {
                        // ---- 再生しているアプリ(タップで開く) ----
                        val chipColors = if (col.ambient) {
                            FilterChipDefaults.filterChipColors(labelColor = col.sub)
                        } else FilterChipDefaults.filterChipColors()
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            FilterChip(
                                selected = false,
                                onClick = { ext.openApp(ctx) },
                                label = { Text(n.appName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingIcon = {
                                    Icon(
                                        AppIcons.MusicNote, null, Modifier.size(18.dp),
                                        tint = if (col.ambient) col.sub else FluentTheme.colors.brandForeground1,
                                    )
                                },
                                colors = chipColors,
                                border = if (col.ambient) BorderStroke(1.dp, col.sub) else FilterChipDefaults.filterChipBorder(enabled = true, selected = false),
                                modifier = Modifier.widthIn(max = 180.dp),
                            )
                        }
                        Spacer(Modifier.height(if (compact) 4.dp else 10.dp))
                        // ---- 曲名 ----
                        MarqueeText(
                            n.title, if (compact) FluentTheme.typography.title2 else FluentTheme.typography.title2,
                            LocalContentColor.current, FontWeight.Bold,
                        )
                        if (n.artist.isNotEmpty()) {
                            MarqueeText(n.artist, if (compact) FluentTheme.typography.body1 else FluentTheme.typography.body1Strong, col.sub)
                        }
                        if (n.album.isNotEmpty() && !tiny) MarqueeText(n.album, FluentTheme.typography.body2, col.sub)
                        Spacer(Modifier.height(if (compact) 4.dp else 12.dp))
                        // ---- 再生位置(長さが分からない曲・シークできないアプリでは操作できない) ----
                        if (n.durationMs > 0) {
                            val frac = seeking ?: (pos.toFloat() / dur).coerceIn(0f, 1f)
                            Slider(
                                value = frac,
                                onValueChange = { seeking = it },
                                onValueChangeFinished = {
                                    seeking?.let { ext.seekTo((it * dur).toLong()) }
                                    seeking = null
                                },
                                enabled = n.canSeek,
                                colors = if (col.ambient) {
                                    SliderDefaults.colors(
                                        thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.28f),
                                        disabledThumbColor = Color.White.copy(alpha = 0.6f), disabledActiveTrackColor = Color.White.copy(alpha = 0.6f),
                                        disabledInactiveTrackColor = Color.White.copy(alpha = 0.2f),
                                    )
                                } else SliderDefaults.colors(),
                            )
                            Row(Modifier.fillMaxWidth()) {
                                Text(fmtMs((frac * dur).toLong()), style = FluentTheme.typography.caption1Strong, color = col.sub)
                                Spacer(Modifier.weight(1f))
                                Text("-" + fmtMs(((1f - frac) * dur).toLong().coerceAtLeast(0)), style = FluentTheme.typography.caption1Strong, color = col.sub)
                            }
                        }
                        Spacer(Modifier.height(if (compact) 2.dp else 10.dp))
                        // ---- 再生操作 ----
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            IconButton({ showVolume = true }) { Icon(AppIcons.Volume, S(R.string.volume), tint = col.sub) }
                            // 前・再生・次の形はテーマで変わる(UCRT の曲の再生画面と同じ)
                            TransportGroup(col, ut.controls) {
                                TransportSkip(true, n.canPrev, skipSize, col, ut.controls, Modifier) { ext.previous() }
                                TransportPlay(n.playing, playSize, col, ut.controls, Modifier) { ext.playPause() }
                                TransportSkip(false, n.canNext, skipSize, col, ut.controls, Modifier) { ext.next() }
                            }
                            IconButton({ ext.openApp(ctx) }) {
                                Icon(FluentIcons.SignOut, S(R.string.open_app, n.appName), tint = col.sub)
                            }
                        }
                        Spacer(Modifier.height(if (compact) 2.dp else 8.dp))
                        Text(
                            S(R.string.external_audio_note), style = FluentTheme.typography.caption2, color = col.sub,
                            textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp),
                        )
                        Spacer(Modifier.height(if (compact) 2.dp else 6.dp))
                    }
                    if (land) {
                        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            artPane(Modifier.weight(0.42f).fillMaxHeight().padding(vertical = 8.dp))
                            Spacer(Modifier.width(20.dp))
                            val st = rememberScrollState()
                            Column(Modifier.weight(0.58f).fillMaxHeight().verticalScroll(st, enabled = st.maxValue > 0)) {
                                Column(
                                    Modifier.fillMaxWidth().heightIn(min = pageH).padding(vertical = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                    content = controls,
                                )
                            }
                        }
                    } else {
                        Column(
                            Modifier.fillMaxSize().padding(horizontal = if (compact) 16.dp else 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            artPane(Modifier.weight(1f).fillMaxWidth().padding(vertical = if (compact) 6.dp else 14.dp))
                            controls()
                        }
                    }
                }
            }
        }
    }
}


/**
 * 1 行に収まらない文字を、横に流して全部見せる(収まるときは真ん中に止めて出す)。
 * 再生画面の曲名など。狭い画面でも途中で切れない
 */
@Composable
fun MarqueeText(text: String, style: androidx.compose.ui.text.TextStyle, color: Color, weight: FontWeight? = null, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            text, style = style, color = color, fontWeight = weight, maxLines = 1, softWrap = false,
            // (流れている間、ほかの部品まで描き直さないように、専用のレイヤーに描く)
            modifier = Modifier.graphicsLayer {}.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1500, repeatDelayMillis = 2000, velocity = 40.dp),
        )
    }
}


/** 再生画面の下地(アンビエントモードなら黒) */
@Composable
private fun Modifier.playerBackdrop(ambient: Boolean): Modifier {
    val sch = FluentTheme.colors
    return background(if (ambient) Color.Black else sch.background1)
}


/** 再生操作のボタンの並び(壊れた値なら初めの並び) */
fun controlOrder(v: String): String = if (v.length == 5 && v.toSet() == "RPXNS".toSet()) v else "SPXNR"
