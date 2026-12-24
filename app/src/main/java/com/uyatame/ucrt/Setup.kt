package com.uyatame.ucrt

import com.uyatame.ucrt.fluent.FluentIcons
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.Surface
import com.uyatame.ucrt.fluent.Text
import com.uyatame.ucrt.fluent.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.library.StorageAccess

/**
 * 最初の設定の案内(入れたばかりのとき・前の版から更新したときに 1 度だけ。設定 > ヘルプ から開き直せる)。
 * 更新した人には、「ようこそ」の代わりに新しくなったことを見せる。今の設定は選ばれた状態で出し、何も変えずに終えることもできる。
 * 取り込んだ曲の保存先・ライブラリに出す曲・通知の許可を、何に使うかを説明しながら順に決める。
 * どの段も「あとで」で飛ばせて、あとから設定で変えられる
 */
@Composable
fun SetupScreen(vm: MainViewModel, s: AppSettings) {
    val ctx = LocalContext.current
    val askNotif = android.os.Build.VERSION.SDK_INT >= 33
    // 段: 0 ようこそ / 1 保存先 / 2 ライブラリ / 3 通知(Android 13 から) / 5 使う機能 / 6 見た目(ガラス) / 4 おわり
    val steps = if (askNotif) listOf(0, 1, 2, 3, 5, 6) else listOf(0, 1, 2, 5, 6)
    val updated = vm.setupUpdated
    // 1 つずつ選んだ機能の組み合わせ(案内を開いたときのもの)。「今の選択のまま」に戻せるように覚えておく(空 = 組み合わせではない)
    val customOff = rememberSaveable { if (Features.parseOff(s.featuresOff).size in 1 until Features.SIMPLE_OFF.size) s.featuresOff else "" }
    var at by rememberSaveable { mutableStateOf(0) }
    val step = steps[at.coerceIn(0, steps.lastIndex)]
    val next: () -> Unit = { if (at < steps.lastIndex) at++ else vm.finishSetup() }
    BackHandler(enabled = at > 0) { at-- }

    // 許可の画面から戻ってきたときに読み直す
    var allFiles by remember { mutableStateOf(StorageAccess.allFiles) }
    var notifOk by remember { mutableStateOf(notificationsGranted(ctx)) }
    LaunchedEffect(vm.resumeTick) {
        allFiles = StorageAccess.allFiles
        notifOk = notificationsGranted(ctx)
    }
    val pickOutput = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.setOutputFolder(uri)
    }
    val pickLibrary = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.addLibraryFolder(uri)
    }
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifOk = it }

    Surface(Modifier.fillMaxSize(), color = FluentTheme.colors.background1) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 進み具合(段の数だけの点)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                steps.indices.forEach { i ->
                    Box(
                        Modifier.size(8.dp).clip(CircleShape)
                            .background(if (i <= at) FluentTheme.colors.brandForeground1 else FluentTheme.colors.background5),
                    )
                }
            }
            Column(
                Modifier.weight(1f).widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                when (step) {
                    0 -> if (updated) {
                        StepBody(AppIcons.NewAdded, S(R.string.setup_news_t), S(R.string.setup_news_b))
                        NEWS.forEach { NewsRow(it.first, S(it.second), S(it.third)) }
                    } else StepBody(AppIcons.Album, S(R.string.setup_welcome_t), S(R.string.setup_welcome_b))
                    1 -> {
                        StepBody(AppIcons.Download, S(R.string.setup_output_t), S(R.string.setup_output_b))
                        Done(if (s.outputUri != null) folderLabel(s.outputUri) else null)
                        UTonalButton({ pickOutput.launch(null) }) {
                            Text(S(if (s.outputUri != null) R.string.setup_change_folder else R.string.setup_choose_folder))
                        }
                    }
                    2 -> {
                        StepBody(AppIcons.Library, S(R.string.setup_library_t), S(R.string.setup_library_b))
                        val n = s.libraryFolders.size
                        Done(
                            listOfNotNull(
                                if (n > 0) S(R.string.setup_folders_added, n) else null,
                                if (allFiles) S(R.string.setup_all_files_allowed) else null,
                            ).joinToString(" · ").ifEmpty { null },
                        )
                        UTonalButton({ pickLibrary.launch(null) }) { Text(S(R.string.setup_add_folder)) }
                        if (StorageAccess.allFilesSupported && !allFiles) {
                            UOutlinedButton({
                                runCatching { ctx.startActivity(StorageAccess.requestIntent(ctx)) }
                                    .onFailure { runCatching { ctx.startActivity(StorageAccess.fallbackIntent()) } }
                            }) { Text(S(R.string.setup_allow_all_files)) }
                            Text(
                                S(R.string.setup_all_files_note), style = FluentTheme.typography.caption1,
                                color = FluentTheme.colors.foreground2, textAlign = TextAlign.Center,
                            )
                        }
                    }
                    3 -> {
                        StepBody(FluentIcons.Alert, S(R.string.setup_notif_t), S(R.string.setup_notif_b))
                        Done(if (notifOk) S(R.string.allowed) else null)
                        if (!notifOk) UTonalButton({ notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text(S(R.string.allow)) }
                    }
                    5 -> {
                        StepBody(FluentIcons.Settings, S(R.string.setup_features_t), S(R.string.setup_features_b))
                        val simple = Features.parseOff(s.featuresOff) == Features.SIMPLE_OFF
                        val all = s.featuresOff.isBlank()
                        if (customOff.isNotEmpty()) ChoiceRow(S(R.string.setup_features_keep), S(R.string.setup_features_keep_desc), s.featuresOff == customOff) {
                            vm.set(com.uyatame.ucrt.data.Keys.featuresOff, customOff)
                        }
                        ChoiceRow(S(R.string.setup_features_simple), S(R.string.setup_features_simple_desc), simple) {
                            vm.set(com.uyatame.ucrt.data.Keys.featuresOff, Features.encodeOff(Features.SIMPLE_OFF))
                        }
                        ChoiceRow(S(R.string.setup_features_all), S(R.string.setup_features_all_desc), all) {
                            vm.set(com.uyatame.ucrt.data.Keys.featuresOff, "")
                        }
                    }
                    6 -> {
                        // 最後に、見た目を選ぶ(新しく入れた人は Calm が選ばれた状態)
                        StepBody(AppIcons.Tune, S(R.string.setup_look), S(R.string.setup_look_desc))
                        com.uyatame.ucrt.glass.LookCards(s.look) { vm.set(com.uyatame.ucrt.data.Keys.look, it) }
                        Text(
                            S(R.string.setup_done_b), style = FluentTheme.typography.caption1,
                            color = FluentTheme.colors.foreground2, textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            // 下の操作: 戻る / 次へ(まだ何も決めていない段では「あとで」)
            Row(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 520.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (at > 0) TextButton({ at-- }) { Text(S(R.string.setup_back)) }
                else if (updated) TextButton({ vm.finishSetup() }) { Text(S(R.string.setup_keep_all)) }
                else Spacer(Modifier.size(1.dp))
                Spacer(Modifier.weight(1f))
                if (step in 1..3) {
                    val decided = when (step) {
                        1 -> s.outputUri != null
                        2 -> s.libraryFolders.isNotEmpty() || allFiles
                        else -> notifOk
                    }
                    if (!decided) TextButton(next) { Text(S(R.string.setup_later)) }
                    else UButton(next) { Text(S(R.string.setup_next)) }
                } else {
                    UButton(next) { Text(S(when (step) { 0 -> if (updated) R.string.setup_check else R.string.setup_start; 6 -> if (updated) R.string.done else R.string.setup_finish; else -> R.string.setup_next })) }
                }
            }
        }
    }
}

/** 段の見出しと説明(上に大きなアイコン) */
@Composable
private fun StepBody(icon: ImageVector, title: String, body: String) {
    Box(
        Modifier.size(72.dp).clip(CircleShape).background(FluentTheme.colors.brandBackgroundTint),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(36.dp), tint = FluentTheme.colors.brandForegroundTint) }
    Text(title, style = FluentTheme.typography.title2, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    Text(body, style = FluentTheme.typography.body1, color = FluentTheme.colors.foreground2, textAlign = TextAlign.Center)
}

/** 前の版(v0.9.0)から新しくなったこと。次に案内をもう一度見せるとき(SetupGuide.VERSION を増やすとき)は、ここも書き換える */
private val NEWS = listOf(
    Triple(AppIcons.Tune, R.string.setup_news_look_t, R.string.setup_news_look_b),
    Triple(FluentIcons.Settings, R.string.setup_news_nav_t, R.string.setup_news_nav_b),
    Triple(AppIcons.AirPlay, R.string.setup_news_airplay_t, R.string.setup_news_airplay_b),
    Triple(AppIcons.Album, R.string.setup_news_rip_t, R.string.setup_news_rip_b),
    Triple(AppIcons.MusicNote, R.string.setup_news_play_t, R.string.setup_news_play_b),
    Triple(AppIcons.Queue, R.string.setup_news_list_t, R.string.setup_news_list_b),
)

/** 新しくなったことの 1 行(アイコン・名前・説明) */
@Composable
private fun NewsRow(icon: ImageVector, title: String, desc: String) {
    Row(
        Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(themedCorner(16.dp)))
            .background(FluentTheme.colors.background4).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = FluentTheme.colors.brandForeground1)
        Column(Modifier.padding(start = 16.dp)) {
            Text(title, style = FluentTheme.typography.body1Strong)
            Text(desc, style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
        }
    }
}

/** 選ぶ行(丸い選択の印・名前・説明) */
@Composable
private fun ChoiceRow(title: String, desc: String, selected: Boolean, onClick: () -> Unit) {
    com.uyatame.ucrt.fluent.Surface(
        onClick = onClick,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(themedCorner(16.dp)),
        color = if (selected) FluentTheme.colors.brandBackgroundTint else FluentTheme.colors.background4,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            com.uyatame.ucrt.fluent.RadioButton(selected, onClick)
            Column(Modifier.padding(start = 8.dp)) {
                Text(title, style = FluentTheme.typography.body1Strong)
                Text(desc, style = FluentTheme.typography.caption1, color = FluentTheme.colors.foreground2)
            }
        }
    }
}

/** 決めたこと(決めていれば、チェックの印と一緒に出す) */
@Composable
private fun Done(text: String?) {
    if (text == null) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(FluentIcons.CheckmarkCircle, null, Modifier.size(18.dp), tint = FluentTheme.colors.brandForeground1)
        Spacer(Modifier.size(6.dp))
        Text(text, style = FluentTheme.typography.body2, color = FluentTheme.colors.brandForeground1)
    }
    Spacer(Modifier.height(0.dp))
}

private fun notificationsGranted(ctx: android.content.Context): Boolean =
    android.os.Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
