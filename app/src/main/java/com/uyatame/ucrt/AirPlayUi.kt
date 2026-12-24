package com.uyatame.ucrt

import androidx.compose.foundation.layout.Box
import com.uyatame.ucrt.glass.GlassTopFrame
import com.uyatame.ucrt.glass.topInset
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.OutlinedTextField
import com.uyatame.ucrt.fluent.SegmentedButton
import com.uyatame.ucrt.fluent.SegmentedButtonDefaults
import com.uyatame.ucrt.fluent.SingleChoiceSegmentedButtonRow
import com.uyatame.ucrt.fluent.Text
import com.uyatame.ucrt.fluent.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.uyatame.ucrt.airplay.AirPlayBridge
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.data.Keys

/**
 * AirPlay 受信の詳細画面 (ストリーミングのタブから開く)。
 * 状態 (接続待ち・接続中・再生中) と接続元・再生中の曲を見せ、受信機の名前を変えられる。
 */
@Composable
fun AirPlayDetailScreen(vm: MainViewModel, s: AppSettings, onBack: () -> Unit) {
    BackHandler { onBack() }
    WideCenter {
        // 見出し(ガラスのときは上の帯に、オフのときは一覧といっしょにスクロールする)
        val headTop: @Composable () -> Unit = {
            PageHeader("AirPlay", onBack)
        }
        val glassTop = com.uyatame.ucrt.glass.LocalGlass.current.on
        GlassTopFrame({ Box(Modifier.padding(horizontal = 16.dp)) { headTop() } }, inline = true) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = topInset(), bottom = 24.dp + barInset()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!glassTop) headTop()
                Section(S(R.string.airplay_status)) {
                    val statusText = when (AirPlayBridge.status) {
                        AirPlayBridge.Status.OFF -> S(R.string.airplay_status_off)
                        AirPlayBridge.Status.WAITING -> S(R.string.airplay_status_waiting)
                        AirPlayBridge.Status.CONNECTED -> S(R.string.airplay_status_connected)
                        AirPlayBridge.Status.PLAYING -> S(R.string.airplay_status_playing)
                        AirPlayBridge.Status.NO_PERMISSION -> S(R.string.airplay_status_no_permission)
                        AirPlayBridge.Status.NO_NETWORK -> S(R.string.airplay_status_no_network)
                    }
                    Text(statusText, style = FluentTheme.typography.body1Strong)
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    // Android 17 から、iPhone に見つけてもらうには「付近のデバイス」の許可が要る
                    val ask = androidx.activity.compose.rememberLauncherForActivityResult(
                        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
                    ) { if (it) AirPlayBridge.restart(ctx) }
                    if (AirPlayBridge.status == AirPlayBridge.Status.NO_PERMISSION) {
                        Text(
                            S(R.string.airplay_needs_local_network),
                            style = FluentTheme.typography.body2, color = FluentTheme.colors.foreground2,
                        )
                        UButton({ ask.launch(com.uyatame.ucrt.player.cast.CastManager.LOCAL_NETWORK) }) { Text(S(R.string.allow)) }
                    }
                    if (AirPlayBridge.status == AirPlayBridge.Status.NO_NETWORK) {
                        Text(
                            S(R.string.airplay_no_network_hint),
                            style = FluentTheme.typography.body2, color = FluentTheme.colors.foreground2,
                        )
                    }
                    if (AirPlayBridge.lanAddress.isNotEmpty()) {
                        Text(
                            S(R.string.airplay_address) + ": " + AirPlayBridge.lanAddress,
                            style = FluentTheme.typography.body2, color = FluentTheme.colors.foreground2,
                        )
                    }
                    if (AirPlayBridge.status == AirPlayBridge.Status.WAITING) {
                        Text(
                            S(R.string.airplay_waiting_hint),
                            style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                        )
                    }
                    // 自動でオフになるとき(待機が 10 分続いた・ほかの曲を再生した)
                    Text(
                        S(R.string.airplay_auto_off_note),
                        style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                    )
                    if (AirPlayBridge.status != AirPlayBridge.Status.NO_PERMISSION) {
                        TextButton(onClick = { AirPlayBridge.restart(ctx) }) { Text(S(R.string.airplay_restart)) }
                    }
                    if (AirPlayBridge.clientLabel.isNotEmpty()) {
                        Text(
                            S(R.string.airplay_client) + ": " + AirPlayBridge.clientLabel,
                            style = FluentTheme.typography.body2, color = FluentTheme.colors.foreground2,
                        )
                    }
                    if (AirPlayBridge.nowTitle.isNotEmpty()) {
                        val line = if (AirPlayBridge.nowArtist.isNotEmpty()) {
                            AirPlayBridge.nowTitle + " — " + AirPlayBridge.nowArtist
                        } else {
                            AirPlayBridge.nowTitle
                        }
                        Text(line, style = FluentTheme.typography.body2, color = FluentTheme.colors.foreground2)
                    }
                }
                Section(S(R.string.airplay_receiver_name)) {
                    var name by remember(s.airplayName) { mutableStateOf(s.airplayName) }
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        S(R.string.airplay_name_hint),
                        style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                    )
                    Row(Modifier.fillMaxWidth()) {
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { vm.set(Keys.airplayName, name.trim()) }) {
                            Text(S(R.string.airplay_apply))
                        }
                    }
                }
                Section(S(R.string.airplay_mode)) {
                    val modes = listOf(S(R.string.airplay_mode_ap2), S(R.string.airplay_mode_ap1))
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        modes.forEachIndexed { i, label ->
                            SegmentedButton(
                                selected = s.airplay2 == (i == 0),
                                onClick = { vm.set(Keys.airplay2, i == 0) },
                                shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                            ) { Text(label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                        }
                    }
                    Text(
                        S(R.string.airplay_mode_desc),
                        style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                    )
                }
                Text(
                    S(R.string.streaming_airplay_note),
                    style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2,
                )
            }
        }
    }
}
