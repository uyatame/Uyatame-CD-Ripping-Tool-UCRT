package com.uyatame.ucrt.fluent

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/*
 * Android の窓まわり(下から出るシートを、画面の端まで広げた窓に出す)
 */

/** シートの窓: 画面の幅いっぱい・システムバーの下まで(中で避ける) */
internal fun sheetDialogProperties(): DialogProperties =
    DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)

/** シートの窓の後ろを窓では暗くしない(シートが自分で暗くして、開閉に合わせて濃さを変える) */
@Composable
internal fun SheetWindowSetup() {
    val view = LocalView.current
    val dark = FluentTheme.colors.dark
    SideEffect {
        (view.parent as? DialogWindowProvider)?.window?.let { w ->
            w.setDimAmount(0f)
            // 状態バー・ナビゲーションバーの文字の明暗(シートの窓は別の窓なので、ここでも決める。明るいテーマで白いボタンが見えなかった)
            androidx.core.view.WindowCompat.getInsetsController(w, view).run {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
            w.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
        }
    }
}
