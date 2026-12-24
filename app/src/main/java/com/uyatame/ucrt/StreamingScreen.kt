package com.uyatame.ucrt

import androidx.compose.foundation.layout.Box
import com.uyatame.ucrt.glass.GlassTopFrame
import com.uyatame.ucrt.glass.topInset
import com.uyatame.ucrt.fluent.FluentIcons
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.Surface
import com.uyatame.ucrt.fluent.Switch
import com.uyatame.ucrt.fluent.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.data.Keys
import com.uyatame.ucrt.player.ExternalMedia
import com.uyatame.ucrt.spotify.SpotifyViewModel

/** ストリーミングのタブの番号(設定のタブ 2 の番号は、前の版から変えない) */
const val TAB_STREAMING = 3

/** Spotify アプリのパッケージ名 */
private const val SPOTIFY_PACKAGE = "com.spotify.music"

/**
 * ストリーミングのタブ。
 * - ほかの音楽アプリ(Spotify・Apple Music・Amazon Music など)で再生中の曲の表示と操作(「通知へのアクセス」の許可で、どのアプリでも)
 * - サービスごとの機能(今は Spotify。オンにすると、Spotify のライブラリを探して公式 Spotify アプリで再生できる)
 *
 * spotifyOpen: Spotify の画面を開いているか(再生画面から Spotify のページへ移るときなどに、外から開くため App が持つ)
 */
@Composable
fun StreamingScreen(
    vm: MainViewModel,
    sp: SpotifyViewModel,
    s: AppSettings,
    spotifyOpen: Boolean,
    onSpotifyOpen: (Boolean) -> Unit,
    onOpenSpotifyPlayer: () -> Unit,
) {
    var airplayOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // AirPlay を使い始めるとき、Android 17 では「付近のデバイス」の許可が要る(無いと iPhone に見つけてもらえない)
    val askLocal = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { if (it) com.uyatame.ucrt.airplay.AirPlayBridge.restart(ctx) }
    if (spotifyOpen && s.spotifyEnabled) {
        // Spotify の画面の中のページを戻りきったら、ストリーミングのトップへ
        BackHandler(enabled = sp.stack.isEmpty()) { onSpotifyOpen(false) }
        SpotifyScreen(sp, onBack = { sp.home(); onSpotifyOpen(false) }) { if (vm.player.isPlaying) vm.player.pause() }
        return
    }
    if (airplayOpen && s.airplayEnabled) {
        AirPlayDetailScreen(vm, s) { airplayOpen = false }
        return
    }
    WideCenter {
        // 見出し(ガラスのときは上の帯に、オフのときは一覧といっしょにスクロールする)
        val headTop: @Composable () -> Unit = {
            ScreenHeader(S(R.string.streaming))
        }
        val glassTop = com.uyatame.ucrt.glass.LocalGlass.current.on
        GlassTopFrame({ Box(Modifier.padding(horizontal = 16.dp)) { headTop() } }, inline = true) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = topInset(), bottom = 24.dp + barInset()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!glassTop) headTop()
                // ---- 再生中(ほかの音楽アプリ) ----
                val n = ExternalMedia.now
                if (n != null) {
                    // Spotify の機能を使っていて Spotify アプリにつながっていれば、Spotify の再生画面(次の曲・機器の切り替えなど)を開く
                    val spotify = n.packageName == SPOTIFY_PACKAGE && s.spotifyEnabled && sp.connected && sp.hasTrack
                    ExternalNowPlayingCard(vm, onOpen = if (spotify) onOpenSpotifyPlayer else null)
                } else {
                    Text(
                        if (s.externalMedia && ExternalMedia.permitted) S(R.string.streaming_nothing_playing)
                        else S(R.string.streaming_allow_to_show),
                        style = FluentTheme.typography.body2, color = FluentTheme.colors.foreground2,
                    )
                }
                // ---- サービスごとの機能 ----
                Section(S(R.string.streaming_services)) {
                    ServiceRow(
                        "Spotify", S(R.string.streaming_spotify_desc),
                        enabled = s.spotifyEnabled,
                        onToggle = { on ->
                            vm.set(Keys.spotifyEnabled, on)
                            if (!on) { sp.disconnect(); onSpotifyOpen(false) }
                        },
                        onOpen = { onSpotifyOpen(true) },
                    )
                    Text(
                        S(R.string.streaming_spotify_note),
                        style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                    )
                    ServiceRow(
                        "AirPlay", S(R.string.streaming_airplay_desc),
                        enabled = s.airplayEnabled,
                        onToggle = { on ->
                            vm.set(Keys.airplayEnabled, on)
                            if (!on) airplayOpen = false
                            if (on && !com.uyatame.ucrt.player.cast.CastManager.hasLocalNetwork(ctx)) {
                                askLocal.launch(com.uyatame.ucrt.player.cast.CastManager.LOCAL_NETWORK)
                            }
                        },
                        onOpen = { airplayOpen = true },
                    )
                    Text(
                        S(R.string.streaming_airplay_note),
                        style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                    )
                }
                // ---- ほかの音楽アプリの表示・操作(通知へのアクセス) ----
                ExternalMediaSection(vm, s)
            }
        }
    }
}

/** サービスの行: 名前・説明・使うかのスイッチ。使っていれば、行のタップでそのサービスの画面を開く */
@Composable
private fun ServiceRow(title: String, desc: String, enabled: Boolean, onToggle: (Boolean) -> Unit, onOpen: () -> Unit) {
    // 角の丸みはテーマで変わる
    val shape = RoundedCornerShape(themedCorner(16.dp))
    Surface(
        shape = shape,
        color = if (enabled) FluentTheme.colors.brandBackgroundTint else FluentTheme.colors.background4,
        modifier = Modifier.fillMaxWidth().clip(shape).clickable(enabled = enabled, onClick = onOpen),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.Cloud, null, Modifier.size(28.dp), tint = FluentTheme.colors.brandForeground1)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = FluentTheme.typography.body1Strong)
                Text(
                    if (enabled) S(R.string.streaming_tap_to_open) else desc,
                    style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                )
            }
            Switch(enabled, onToggle)
            if (enabled) {
                Spacer(Modifier.width(4.dp))
                Icon(FluentIcons.ChevronRight, null)
            }
        }
    }
}
