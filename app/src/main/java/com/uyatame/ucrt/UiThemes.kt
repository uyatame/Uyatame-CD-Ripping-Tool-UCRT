package com.uyatame.ucrt

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

object UiThemes {
    const val DEFAULT_ID = "classic"

    /** Calm(暖かい灰色の地と落ち着いた青。明るい・暗いは表示の設定に従う) */
    val classic = UiTheme(DEFAULT_ID, "Classic", builtin = true)

    /** test0.12.2 から Calm だけ(前の Calm ダークは、明るさの設定の「ダーク」になった) */
    val builtins: List<UiTheme> = listOf(classic)

    fun find(id: String): UiTheme = builtins.firstOrNull { it.id == id } ?: classic
}

/** 設定で選んでいるテーマ(読み込み・削除のときは読み直す) */
@Composable
fun rememberUiTheme(id: String): UiTheme {
    return remember(id) { UiThemes.find(id) }
}

/** 今のテーマ(AppTheme の中で渡す。共通の部品がこれを読んで形を変える) */
val LocalUiTheme = androidx.compose.runtime.staticCompositionLocalOf { UiThemes.classic }
