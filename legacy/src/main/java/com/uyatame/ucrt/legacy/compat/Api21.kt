package com.uyatame.ucrt.legacy.compat

import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.view.Window

/** Android 5.0 からの API(呼ぶ前に版を確かめる) */
@android.annotation.TargetApi(21) // 呼ぶ側で Android の版を確かめてから使う(lint に知らせる印)
object Api21 {
    /** 通知の種類を「アラーム」にする(フルスクリーン通知で画面を開いてもらいやすくする) */
    fun alarmCategory(b: android.app.Notification.Builder) { b.setCategory(android.app.Notification.CATEGORY_ALARM) }

    /** 触ったときに波紋が広がる背景 */
    fun ripple(color: Int, content: Drawable?, mask: Drawable?): Drawable = RippleDrawable(ColorStateList.valueOf(color), content, mask)

    fun statusBar(w: Window, color: Int) {
        // (Holo のテーマでは、この印を付けないと色が効かず、黒いままになる)
        w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        w.statusBarColor = color
    }

    fun navBar(w: Window, color: Int) {
        w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        w.navigationBarColor = color
    }

    /** 中身を、背景の形(角丸)で切り抜く */
    fun clipRound(v: View) { v.clipToOutline = true }

    fun elevation(v: View, px: Float) {
        v.elevation = px
    }
}
