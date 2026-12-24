package com.uyatame.ucrt

/**
 * 最初の設定の案内を、いつ・どの形で出すか。
 * 入れたばかりの人には「ようこそ」から、前の版から更新した人には「新しくなったこと」から 1 度だけ出す。
 * Android の部品には頼らない(PC 上の単体テストで確かめられるように)
 */
object SetupGuide {
    /** 案内の版。次に大きく変わって、更新した人にもう一度見せたいときに 1 つ増やす(中身は SetupScreen の NEWS) */
    const val VERSION = 1
    /** 入れたばかりの案内の途中(終える前にアプリを閉じても、次に「更新した人」と間違えないための印) */
    const val STARTED = -1

    enum class Mode { None, First, Update }

    /** seen: 見終えた案内の版(0 = まだ)。done: 前の版で案内を終えていた。anyPrefs: 保存された設定があった(前から使っている) */
    fun mode(seen: Int, done: Boolean, anyPrefs: Boolean): Mode = when {
        seen >= VERSION -> Mode.None
        seen == STARTED -> Mode.First
        done || anyPrefs -> Mode.Update
        else -> Mode.First
    }
}
