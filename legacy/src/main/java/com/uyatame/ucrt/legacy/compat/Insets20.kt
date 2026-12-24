package com.uyatame.ucrt.legacy.compat

import android.graphics.Rect
import android.os.Build
import android.view.View
import android.view.WindowInsets

/**
 * Android 4.4W(API 20)からの API。Android 15 からは画面が状態バー・ナビゲーションバーの下まで広がるので、
 * その分だけ中身を内側に寄せる(それより前の版では、もともと寄せてあるので 0 が届く)。カメラの切り欠きも避ける
 */
@android.annotation.TargetApi(20) // 呼ぶ側で Android の版を確かめてから使う(lint に知らせる印)
object Insets20 {
    @Suppress("DEPRECATION")
    fun watch(v: View, on: (Rect) -> Unit) {
        v.setOnApplyWindowInsetsListener { _, i ->
            val r = Rect(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, i.systemWindowInsetBottom)
            if (Build.VERSION.SDK_INT >= 28) Api28Cutout.add(i, r)
            on(r)
            i
        }
        v.requestApplyInsets()
    }
}

/** 画面の切り欠き(Android 9 から) */
@android.annotation.TargetApi(28) // 呼ぶ側で Android の版を確かめてから使う(lint に知らせる印)
private object Api28Cutout {
    fun add(i: WindowInsets, r: Rect) {
        val c = i.displayCutout ?: return
        r.left = maxOf(r.left, c.safeInsetLeft)
        r.top = maxOf(r.top, c.safeInsetTop)
        r.right = maxOf(r.right, c.safeInsetRight)
        r.bottom = maxOf(r.bottom, c.safeInsetBottom)
    }
}
