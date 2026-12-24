package com.uyatame.ucrt

import com.uyatame.ucrt.fluent.AlertDialog
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.Text
import com.uyatame.ucrt.fluent.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.data.Keys

/** 機能の名前と説明 */
fun featureName(id: String): String = when (id) {
    Features.STREAMING -> S(R.string.streaming)
    Features.NAS -> S(R.string.feature_nas)
    Features.UPSAMPLE -> S(R.string.upsample)
    Features.AGING -> S(R.string.aging)
    Features.BURN -> S(R.string.feature_burn)
    Features.CAST -> S(R.string.cast_title)
    Features.LOCK_SCREEN -> S(R.string.lock_screen)
    Features.HOME -> S(R.string.home_screen)
    Features.TAG_EDIT -> S(R.string.tag_edit_files)
    else -> id
}

private fun featureDesc(id: String): String = when (id) {
    Features.STREAMING -> S(R.string.feature_streaming_desc)
    Features.NAS -> S(R.string.feature_nas_desc)
    Features.UPSAMPLE -> S(R.string.feature_upsample_desc)
    Features.AGING -> S(R.string.feature_aging_desc)
    Features.BURN -> S(R.string.feature_burn_desc)
    Features.CAST -> S(R.string.feature_cast_desc)
    Features.LOCK_SCREEN -> S(R.string.feature_lock_desc)
    Features.HOME -> S(R.string.feature_home_desc)
    Features.TAG_EDIT -> S(R.string.feature_tagedit_desc)
    else -> ""
}

/** 今動いていて、使わないことにする前に止める必要があるもの(止めるときの説明)。動いていなければ null */
private fun activeNote(vm: MainViewModel, s: AppSettings, id: String, ctx: android.content.Context): String? = when (id) {
    Features.AGING -> if (com.uyatame.ucrt.aging.Aging.active) S(R.string.feature_stop_aging) else null
    Features.UPSAMPLE -> if (UpsampleJobs.running) S(R.string.feature_stop_upsample) else null
    Features.CAST -> if (com.uyatame.ucrt.player.cast.CastManager.connected != null || com.uyatame.ucrt.airplay.AirPlaySendBridge.connected != null) S(R.string.feature_stop_cast) else null
    Features.LOCK_SCREEN -> if (s.lockScreen) S(R.string.feature_stop_lock) else null
    Features.STREAMING -> if (s.spotifyEnabled || s.airplayEnabled) S(R.string.feature_stop_spotify) else null
    Features.HOME -> if (HomeApps.isDefaultHome(ctx)) S(R.string.feature_stop_home) else null
    Features.BURN -> if (vm.burn != null && vm.busy) S(R.string.feature_burning) else null
    else -> null
}

/** 動いているものを止める(使わないことにする前) */
private fun stopFeature(vm: MainViewModel, id: String, ctx: android.content.Context) {
    when (id) {
        Features.AGING -> com.uyatame.ucrt.aging.Aging.stop(ctx)
        Features.UPSAMPLE -> UpsampleJobs.stop()
        Features.CAST -> {
            com.uyatame.ucrt.player.cast.CastManager.disconnect()
            com.uyatame.ucrt.airplay.AirPlaySendBridge.disconnect()
        }
        Features.LOCK_SCREEN -> vm.set(Keys.lockScreen, false)
        Features.STREAMING -> {
            vm.set(Keys.spotifyEnabled, false)
            vm.set(Keys.airplayEnabled, false)
        }
        // ホーム画面は Android の設定で選び直してもらう(アプリからは外せない)
        Features.HOME -> HomeApps.openHomeSettings(ctx)
    }
}

/** 設定 > 使う機能。使わない機能は、タブ・設定の行・画面の中のボタンから隠す(機能も設定も消さない) */
@Composable
fun FeaturesContent(vm: MainViewModel, s: AppSettings) {
    val ctx = LocalContext.current
    var confirm by remember { mutableStateOf<Pair<String, String>?>(null) }
    Section(S(R.string.features)) {
        Text(S(R.string.features_desc), style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
        for (id in Features.ALL) {
            SwitchRow(featureName(id), featureDesc(id), s.featureOn(id)) { use ->
                val note = if (!use) activeNote(vm, s, id, ctx) else null
                if (note != null) {
                    confirm = id to note
                } else {
                    vm.set(Keys.featuresOff, Features.toggle(s.featuresOff, id, use))
                }
            }
        }
        UOutlinedButton({ vm.set(Keys.featuresOff, "") }) { Text(S(R.string.features_all_on)) }
    }
    confirm?.let { (id, note) ->
        // 書き込みの途中は止められないので、知らせるだけ
        val canStop = id != Features.BURN
        AlertDialog(
            scroll = true,
            onDismissRequest = { confirm = null },
            title = { Text(featureName(id)) },
            text = { Text(note) },
            confirmButton = {
                if (canStop) {
                    TextButton({
                        stopFeature(vm, id, ctx)
                        vm.set(Keys.featuresOff, Features.toggle(s.featuresOff, id, false))
                        confirm = null
                    }) { Text(S(R.string.features_stop_and_hide)) }
                } else TextButton({ confirm = null }) { Text(S(R.string.ok)) }
            },
            dismissButton = { if (canStop) TextButton({ confirm = null }) { Text(S(R.string.cancel)) } },
        )
    }
}
