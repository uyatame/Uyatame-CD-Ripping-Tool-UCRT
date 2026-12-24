package com.uyatame.ucrt

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.uyatame.ucrt.glass.extendUp
import androidx.compose.ui.draw.drawBehind
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.data.Keys
import com.uyatame.ucrt.fluent.DropdownMenu
import com.uyatame.ucrt.fluent.DropdownMenuItem
import com.uyatame.ucrt.fluent.FluentIcons
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** ホームアプリのときのドック(よく使うアプリ 4 つ)。設定には「パッケージ/クラス」をカンマでつないで書く */
object HomeDock {
    const val MAX = 4

    fun parse(s: String): List<ComponentName> =
        s.split(',').mapNotNull { it.trim().takeIf { t -> t.isNotEmpty() }?.let { t -> ComponentName.unflattenFromString(t) } }.take(MAX)

    fun encode(list: List<ComponentName>): String = list.take(MAX).joinToString(",") { it.flattenToString() }

    /** 何も選んでいないときの標準: 電話・メッセージ・ブラウザ・カメラの既定のアプリ(見つかったものだけ) */
    fun defaults(ctx: Context, apps: List<HomeApps.Entry>): List<HomeApps.Entry> {
        val pm = ctx.packageManager
        val intents = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("smsto:")),
            Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://")),
            Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
        )
        val pkgs = intents.mapNotNull { i ->
            runCatching { pm.resolveActivity(i, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName }.getOrNull()
                ?.takeIf { it != "android" }
        }.distinct()
        return pkgs.mapNotNull { p -> apps.firstOrNull { it.packageName == p } }.take(MAX)
    }

    /** 今のドックのアプリ(設定が空なら標準) */
    fun entries(ctx: Context, s: AppSettings, apps: List<HomeApps.Entry>): List<HomeApps.Entry> {
        val chosen = parse(s.dockApps)
        if (chosen.isEmpty() && s.dockApps.isBlank()) return defaults(ctx, apps)
        return chosen.mapNotNull { c -> apps.firstOrNull { it.component == c } }
    }

    /** ドックに足す・外す(4 つを超える分は足さない)。足せなければ null */
    fun toggled(ctx: Context, s: AppSettings, apps: List<HomeApps.Entry>, e: HomeApps.Entry): String? {
        val cur = entries(ctx, s, apps).map { it.component }
        return when {
            e.component in cur -> encode(cur - e.component).ifEmpty { "-" }
            cur.size >= MAX -> null
            else -> encode(cur + e.component)
        }
    }
}

/**
 * リスニングルーム(ホームアプリのときのホーム)。背景は再生画面と同じジャケットの基調色(一時停止中は黒)。
 * 大きな時計と日付、その下に音質表示。再生中はジャケット 250 と曲名・操作、止まっているときは
 * 最後に聴いたアルバムとディスクのカード。下にドック(よく使うアプリ 4 つと「すべて」)
 */
@Composable
fun ListeningRoom(vm: MainViewModel, s: AppSettings, onOpenPlayer: () -> Unit, onOpenDisc: () -> Unit, onOpenApps: () -> Unit) {
    val p = vm.player
    val cur = p.current
    val art = if (cur != null) rememberArt(vm, cur) else null
    val tint = rememberTint(art)
    // ガラス: 地はジャケットの静止のぼかし。時計とジャケットは地に直接、再生の板とドックの 2 枚だけがガラス
    val glass = com.uyatame.ucrt.glass.LocalGlass.current
    val artBd = if (glass.on) com.uyatame.ucrt.glass.rememberArtBackdrop(art) else null
    val dim by androidx.compose.animation.core.animateFloatAsState(
        if (p.isPlaying || cur == null) 0f else 1f, androidx.compose.animation.core.tween(500), label = "roomDim",
    )
    androidx.compose.runtime.SideEffect { artBd?.dim = dim }
    CompositionLocalProvider(LocalCalmPal provides CalmPal.Dark, com.uyatame.ucrt.glass.LocalArtBackdrop provides artBd) {
        Box(Modifier.fillMaxSize()) {
            if (artBd != null) com.uyatame.ucrt.glass.ArtBlurBackground(artBd, Modifier.fillMaxSize().extendUp(com.uyatame.ucrt.glass.LocalStatusInset.current))
            else Box(if (glass.on) Modifier.fillMaxSize().extendUp(com.uyatame.ucrt.glass.LocalStatusInset.current) else Modifier.fillMaxSize()) {
                CalmBackground(0, tint, art, p.isPlaying || cur == null)
            }
            // (ガラスのときは、下部バーがこの画面に重なるので、その分だけ上げる)
            Column(Modifier.fillMaxSize().padding(bottom = barInset())) {
                val low = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 480
                // 時計と日付(1 分ごと)
                val now by produceState(System.currentTimeMillis()) {
                    while (true) {
                        value = System.currentTimeMillis()
                        delay(60_000L - value % 60_000L)
                    }
                }
                val ctx = LocalContext.current
                val time = remember(now) { android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(now)) }
                val date = remember(now) {
                    android.text.format.DateFormat.format(android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "MMMMdEEEE"), now).toString()
                }
                // ☰ と設定(LocalNav)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp).padding(horizontal = if (glass.on) 16.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
                    CompositionLocalProvider(com.uyatame.ucrt.fluent.LocalContentColor provides Color.White) { RoomNav(LocalNav.current.let { it.back != null || it.openMenu != null }) { NavLeading() } }
                    // (高さの無い画面(横向きのスマホ)では、時計を上の行に小さく出して、再生の操作の場所を空ける)
                    if (low) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Text(time, fontSize = 24.sp, fontWeight = FontWeight.Light, color = Color.White, style = TextStyle(fontFeatureSettings = "tnum"), maxLines = 1)
                        Spacer(Modifier.width(12.dp))
                        Text(date, fontSize = 13.sp, color = CalmInk.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else Spacer(Modifier.weight(1f))
                    CompositionLocalProvider(com.uyatame.ucrt.fluent.LocalContentColor provides Color.White) { RoomNav(LocalNav.current.openSettings != null) { NavTrailing() } }
                }
                if (!low) Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            time, fontSize = if (glass.on) 64.sp else 40.sp, fontWeight = FontWeight.Light, color = Color.White,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                        Text(date, fontSize = if (glass.on) 15.sp else 13.sp, color = CalmInk.Sub)
                    }
                }
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    // (横向きなど高さが足りないときは、操作のボタンが見切れないようにジャケットの方を縮める)
                    val artSize = (maxHeight - 170.dp).coerceAtMost(250.dp)
                    if (cur != null && glass.on) {
                        RoomPlaying(vm, cur, art, low, onOpenPlayer)
                    } else if (cur != null) {
                        Column(
                            Modifier.widthIn(max = 420.dp).padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (artSize >= 64.dp) {
                                Box(Modifier.size(artSize).clip(RoundedCornerShape(6.dp)).clickable(onClick = onOpenPlayer)) {
                                    CoverBox(art, Modifier.fillMaxSize(), 6.dp, themed = false)
                                }
                                Spacer(Modifier.height(16.dp))
                            }
                            Text(cur.title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOf(cur.artist, cur.album).filter { it.isNotEmpty() }.joinToString(S(R.string.separator)),
                                fontSize = 14.sp, color = CalmInk.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                                RoomButton(AppIcons.SkipPrevious, S(R.string.previous_track), 48.dp, 1.5.dp, Color.White.copy(alpha = 0.45f)) { p.prev() }
                                RoomButton(
                                    if (p.isPlaying) AppIcons.Pause else FluentIcons.Play, if (p.isPlaying) S(R.string.pause) else S(R.string.play),
                                    64.dp, 2.dp, Color.White,
                                ) { p.toggle() }
                                RoomButton(AppIcons.SkipNext, S(R.string.next_track), 48.dp, 1.5.dp, Color.White.copy(alpha = 0.45f)) { p.next() }
                            }
                        }
                    } else {
                        RoomIdleCards(vm, onOpenDisc)
                    }
                }
                com.uyatame.ucrt.glass.GlassIf(
                    if (glass.on) Modifier.align(Alignment.CenterHorizontally).widthIn(max = 560.dp).padding(horizontal = 16.dp).padding(bottom = 8.dp) else Modifier,
                    38.dp, com.uyatame.ucrt.glass.GlassKind.Clear, dark = true,
                ) { Dock(vm, s, onOpenApps) }
            }
        }
    }
}

/** 左右の上のボタン(Liquid Glass では 44dp の丸いガラス) */
@Composable
private fun RoomNav(any: Boolean, content: @Composable () -> Unit) {
    if (!any) return
    if (!com.uyatame.ucrt.glass.LocalGlass.current.on) { content(); return }
    com.uyatame.ucrt.glass.GlassPill(kind = com.uyatame.ucrt.glass.GlassKind.Clear, dark = true, adaptive = false) { content() }
}

/** Liquid Glass の再生中: ジャケットは地に直接、曲名・進み具合・操作は 1 枚の clear のガラス(角丸 32dp) */
@Composable
private fun RoomPlaying(vm: MainViewModel, cur: com.uyatame.ucrt.player.PlayItem, art: androidx.compose.ui.graphics.ImageBitmap?, low: Boolean, onOpenPlayer: () -> Unit) {
    val p = vm.player
    val ctx = LocalContext.current
    val detail by produceState<com.uyatame.ucrt.player.AudioInfo.Detail?>(null, cur) {
        value = null
        value = withContext(Dispatchers.IO) { runCatching { com.uyatame.ucrt.player.AudioInfo.detail(ctx, cur) }.getOrNull() }
    }
    Column(Modifier.widthIn(max = 560.dp).padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f, fill = false).padding(vertical = if (low) 4.dp else 16.dp), contentAlignment = Alignment.Center) {
            val side = minOf(maxWidth, maxHeight, 300.dp)
            if (side >= 40.dp) Box(Modifier.size(side).clip(RoundedCornerShape(20.dp)).clickable(onClick = onOpenPlayer)) { CoverBox(art, Modifier.fillMaxSize(), 20.dp, themed = false) }
        }
        com.uyatame.ucrt.glass.GlassSurface(Modifier.fillMaxWidth().padding(bottom = if (low) 4.dp else 16.dp), 32.dp, com.uyatame.ucrt.glass.GlassKind.Clear, dark = true, press = true) {
            Column(Modifier.clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = onOpenPlayer).padding(horizontal = 20.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(cur.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(cur.artist, cur.album).filter { it.isNotEmpty() }.joinToString(S(R.string.separator)),
                            fontSize = 13.sp, color = CalmInk.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    detail?.let { d ->
                        Spacer(Modifier.width(12.dp))
                        Text(d.text, fontSize = 12.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 130.dp))
                        if (d.hiRes) { Spacer(Modifier.width(6.dp)); HrMark() }
                    }
                }
                // 進み具合(描くときに位置を読む)
                Box(
                    Modifier.padding(vertical = 12.dp).fillMaxWidth().height(4.dp).drawBehind {
                        val cr = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
                        drawRoundRect(Color.White.copy(alpha = 0.35f), cornerRadius = cr)
                        val f = if (p.durationMs > 0) (p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f) else 0f
                        drawRoundRect(Color.White, size = androidx.compose.ui.geometry.Size(size.width * f, size.height), cornerRadius = cr)
                    },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    RoomButton(AppIcons.SkipPrevious, S(R.string.previous_track), 48.dp, 0.dp, Color.Transparent) { p.prev() }
                    RoomButton(if (p.isPlaying) AppIcons.Pause else FluentIcons.Play, if (p.isPlaying) S(R.string.pause) else S(R.string.play), 56.dp, 0.dp, Color.Transparent) { p.toggle() }
                    RoomButton(AppIcons.SkipNext, S(R.string.next_track), 48.dp, 0.dp, Color.Transparent) { p.next() }
                }
            }
        }
    }
}

@Composable
private fun RoomButton(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, size: androidx.compose.ui.unit.Dp, ring: androidx.compose.ui.unit.Dp, ringColor: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).then(if (ring > 0.dp) Modifier.border(ring, ringColor, CircleShape) else Modifier).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, Modifier.size(size * 0.44f), tint = Color.White) }
}

/** 止まっているとき: 最後に聴いたアルバム(押すと続きから再生)と、ディスクのカード */
@Composable
private fun RoomIdleCards(vm: MainViewModel, onOpenDisc: () -> Unit) {
    val last = remember(vm.store.history, vm.albums) {
        vm.store.history.firstNotNullOfOrNull { h -> vm.albumKeyOf(h.uri) }?.let { vm.albumByKey(it) }
    }
    Column(Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (last != null) {
            RoomCard(
                { ArtImage(last.key, last.first.uri, last.first.coverUri, Modifier.size(56.dp), 6.dp, 56.dp) },
                S(R.string.room_last_album), last.title + S(R.string.separator) + last.artist,
            ) { vm.playAlbum(last, 0) }
        }
        val hasDisc = vm.connected && vm.audioTracks.isNotEmpty()
        RoomCard(
            { Box(Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) { Icon(AppIcons.Album, null, tint = Color.White) } },
            if (hasDisc) S(R.string.home_rip_t) else S(R.string.disc),
            if (hasDisc) vm.albumTitle else S(R.string.home_rip_b),
            onOpenDisc,
        )
    }
}

@Composable
private fun RoomCard(lead: @Composable () -> Unit, title: String, sub: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.28f)).clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        lead()
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, fontSize = 12.sp, color = CalmInk.Sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** ドック(高さ 104): よく使うアプリ 4 つと「すべて」。長押しでドックから外す */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Dock(vm: MainViewModel, s: AppSettings, onOpenApps: () -> Unit) {
    val ctx = LocalContext.current
    val apps by produceState<List<HomeApps.Entry>>(emptyList(), vm.resumeTick) {
        value = withContext(Dispatchers.IO) { HomeApps.list(ctx) }
    }
    // (標準のドックは既定のアプリを端末に問い合わせて決めるので、画面の処理の外で調べる)
    val dock by produceState<List<HomeApps.Entry>>(emptyList(), apps, s.dockApps) {
        value = withContext(Dispatchers.IO) { HomeDock.entries(ctx, s, apps) }
    }
    // Liquid Glass: 高さ 76dp のガラス(角丸 38dp)
    val glassOn = com.uyatame.ucrt.glass.LocalGlass.current.on
    val box = if (glassOn) 44.dp else 52.dp
    val gapV = if (glassOn) 1.dp else 4.dp
    Row(
        if (glassOn) Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(horizontal = 12.dp) else Modifier.fillMaxWidth().heightIn(min = 104.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
    ) {
        for (e in dock) {
            var menu by remember(e.component) { mutableStateOf(false) }
            val px = with(androidx.compose.ui.platform.LocalDensity.current) { 52.dp.roundToPx() }
            val icon by produceState<Bitmap?>(null, e.component) { value = withContext(Dispatchers.IO) { HomeApps.icon(ctx, e, px) } }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.widthIn(max = if (glassOn) 64.dp else 72.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .combinedClickable(onClick = { HomeApps.launch(ctx, e) }, onLongClick = { menu = true }).padding(vertical = gapV),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(box)) { icon?.let { Image(it.asImageBitmap(), e.label, Modifier.size(box)) } }
                    Text(e.label, fontSize = 11.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(S(R.string.dock_remove)) }, onClick = {
                        menu = false
                        HomeDock.toggled(ctx, s, apps, e)?.let { vm.set(Keys.dockApps, it) }
                    })
                    DropdownMenuItem(text = { Text(S(R.string.apps_info)) }, onClick = { menu = false; HomeApps.openInfo(ctx, e) })
                }
            }
        }
        // すべて(アプリの一覧)
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Column(
            Modifier.widthIn(max = if (glassOn) 64.dp else 72.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpenApps).padding(vertical = gapV),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(box).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(AppIcons.Apps, null, tint = Color.White)
            }
            Text(S(R.string.all), fontSize = 11.sp, color = Color.White, maxLines = 1)
        } }
    }
}
