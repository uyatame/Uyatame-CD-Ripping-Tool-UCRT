package com.uyatame.ucrt.legacy.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import com.uyatame.ucrt.legacy.compat.Api21

// =====================================================================
// ダイアログ・下から出す画面・メニュー(本家の AlertDialog・ModalBottomSheet・DropdownMenu)
// =====================================================================

/** 確認のダイアログ(本家の AlertDialog と同じ形) */
class UDialog(ctx: Context) : Dialog(ctx) {
    val body: LinearLayout
    private val titleView: TextView
    private val buttons: Flow
    private val iconBox: FrameLayout
    private val scroll: ScrollView

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        val card = vbox(ctx)
        card.bgd(rounded(Pal.containerHigh, 28f))
        card.setPadding(dp(24), dp(24), dp(24), dp(18))
        iconBox = card.add(FrameLayout(ctx), h = WRAP, b = 0)
        iconBox.visibility = View.GONE
        titleView = card.add(text(ctx, "", Type.HeadlineSmall, Pal.onSurface, lines = 3), b = 16)
        titleView.visibility = View.GONE
        scroll = ScrollView(ctx)
        body = vbox(ctx)
        scroll.addView(body)
        card.add(scroll, h = WRAP, weight = 1f)
        buttons = Flow(ctx, end = true) // 長い名前のボタンは、次の行へ送る
        card.add(buttons, t = 20)
        setContentView(card)
        val w = ctx.resources.displayMetrics.widthPixels
        window?.setLayout(minOf(w - dp(48), dp(560)), WindowManager.LayoutParams.WRAP_CONTENT)
    }

    override fun show() { if (canShow(context)) super.show() }
    override fun dismiss() { runCatching { super.dismiss() } }

    fun title(s: String?): UDialog {
        titleView.text = s.orEmpty()
        titleView.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
        return this
    }

    fun icon(d: String, color: Int): UDialog {
        iconBox.removeAllViews()
        iconBox.add(icon(context, d, color, 24), w = WRAP, h = 24, b = 16, gravity = Gravity.CENTER_HORIZONTAL)
        iconBox.visibility = View.VISIBLE
        return this
    }

    fun message(s: CharSequence, color: Int = Pal.onSurfaceVariant): UDialog {
        body.add(text(context, s, Type.BodyMedium, color, lines = 0))
        return this
    }

    fun view(v: View): UDialog {
        body.add(v)
        return this
    }

    /** ボタン(右から順に足していく見た目にするため、足した順に左から並べる) */
    fun button(label: String, color: Int = Pal.primary, enabled: Boolean = true, onClick: () -> Unit): TextView {
        val t = text(context, label, Type.LabelLarge, color)
        t.gravity = Gravity.CENTER
        t.minHeight = dp(40)
        t.setPadding(dp(12), 0, dp(12), 0)
        t.tap(20f) { onClick() }
        buttons.add(t, w = WRAP, h = WRAP, l = 8)
        t.enabled(enabled)
        return t
    }

    /** 中身とボタンを消す(作り直すとき) */
    fun clear() {
        body.removeAllViews()
        buttons.removeAllViews()
    }

    /** 閉じるだけのボタン */
    fun close(label: String): UDialog {
        button(label) { dismiss() }
        return this
    }
}

/** ダイアログを出せる画面か(閉じかけの画面に出すと落ちる) */
private fun canShow(c: Context): Boolean {
    var x: Context? = c
    while (x is android.content.ContextWrapper) {
        if (x is android.app.Activity) return !x.isFinishing && (Build.VERSION.SDK_INT < 17 || !x.isDestroyed)
        x = x.baseContext
    }
    return true
}

/** 下から出す画面(本家の ModalBottomSheet) */
class Sheet(ctx: Context, full: Boolean = false) : Dialog(ctx) {
    val body: LinearLayout
    private val root: LinearLayout

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        root = vbox(ctx, Gravity.CENTER_HORIZONTAL)
        root.bgd(if (Glass.on) Glass.pane(radiusDp = 32f) else roundedTop(Pal.containerLow, 28f))
        if (Glass.on) root.clipRound() // (下の角も丸いので、押したときの波紋がはみ出さないように)
        // つまみ
        val handle = View(ctx)
        handle.bgd(rounded(Pal.alpha(Pal.onSurfaceVariant, 0.4f), 2f))
        root.add(handle, w = 32, h = 4, t = 16, b = 12)
        val sc = ScrollView(ctx)
        body = vbox(ctx)
        sc.addView(body)
        root.add(sc, h = WRAP)
        // Liquid Glass: 左右と下を 8dp 離して浮かせる
        // 高さは画面の 9 割まで(中身があとから増えても、向きが変わっても守る)
        val outer = CapBox(ctx) { (ctx.resources.displayMetrics.heightPixels * if (full) 0.95f else 0.9f).toInt() }
        if (Glass.on) outer.setPadding(dp(8), 0, dp(8), dp(8))
        outer.add(root)
        if (Glass.on) sc.isVerticalFadingEdgeEnabled = false
        setContentView(outer)
        setCanceledOnTouchOutside(true)
        window?.let { w ->
            w.setGravity(Gravity.BOTTOM)
            val dm = ctx.resources.displayMetrics
            val wide = minOf(dm.widthPixels, dp(640))
            w.setLayout(wide, WindowManager.LayoutParams.WRAP_CONTENT)
        }
    }

    override fun dismiss() { runCatching { super.dismiss() } }

    override fun show() {
        if (!canShow(context)) return
        super.show()
        // 下から出てくる
        root.translationY = dpf(400)
        root.animate().translationY(0f).setDuration(if (Glass.on) Glass.ms(300) else 220).start()
    }

    /** 重なりに数えたか(開いている間にガラスの設定を変えても、数が合うように) */
    private var counted = false
    override fun onStart() { super.onStart(); if (Glass.on && !counted) { counted = true; Glass.overlay(true) } }
    override fun onStop() { if (counted) { counted = false; Glass.overlay(false) }; super.onStop() }

    fun add(v: View, h: Int = WRAP): View = body.add(v, h = h)
}

/** 下から出す画面の操作の 1 行(本家の SheetAction) */
fun sheetAction(ctx: Context, d: String, label: String, color: Int = Pal.onSurface, onClick: () -> Unit): View {
    val row = hbox(ctx)
    row.setPadding(dp(24), dp(14), dp(24), dp(14))
    row.add(icon(ctx, d, if (color == Pal.onSurface) Pal.onSurfaceVariant else color, 24), w = 24, h = 24, r = 20)
    row.add(text(ctx, label, Type.BodyLarge, color), w = 0, weight = 1f)
    row.tap(if (Glass.on) 20f else 0f) { onClick() }
    return row
}

/** 本家の DropdownMenu(ボタンの近くに出す小さなメニュー) */
class Menu(private val anchor: View) {
    private val ctx = anchor.context
    private val box = vbox(ctx)
    private val pop: PopupWindow
    private val body: View

    init {
        if (!Glass.on) box.bgd(rounded(Pal.container, 4f))
        box.setPadding(0, dp(8), 0, dp(8))
        val sc = ScrollView(ctx)
        sc.addView(box)
        // Liquid Glass: 角丸 24dp のガラス。影のぶんだけ窓を大きくする
        val outer: View = if (Glass.on) FrameLayout(ctx).also {
            it.setPadding(dp(16), dp(12), dp(16), dp(20))
            it.clipChildren = false; it.clipToPadding = false
            sc.bgd(Glass.pane(radiusDp = 24f, floating = true))
            it.add(sc)
        } else sc
        body = sc
        pop = PopupWindow(outer, dp(if (Glass.on) 272 else 240), ViewGroup.LayoutParams.WRAP_CONTENT, true)
        pop.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        pop.isOutsideTouchable = true
        if (Build.VERSION.SDK_INT >= 21 && !Glass.on) Api21.elevation(sc, dpf(3))
    }

    fun item(label: String, d: String? = null, onClick: () -> Unit): Menu {
        val row = hbox(ctx)
        row.minimumHeight = dp(48)
        row.setPadding(dp(12), 0, dp(12), 0)
        if (d != null) row.add(icon(ctx, d, Pal.onSurfaceVariant, 24), w = 24, h = 24, r = 12)
        row.add(text(ctx, label, Type.BodyLarge, Pal.onSurface, lines = 2), w = 0, weight = 1f)
        row.tap(if (Glass.on) 16f else 0f) { pop.dismiss(); onClick() }
        box.add(row)
        return this
    }

    fun divider(): Menu {
        box.addDivider()
        return this
    }

    fun show() {
        if (!Glass.on) { pop.showAsDropDown(anchor, 0, -anchor.height / 2); return }
        pop.setOnDismissListener { Glass.overlay(false) }
        pop.showAsDropDown(anchor, 0, -anchor.height)
        Glass.overlay(true)
        // 押したボタンの角からふくらむ(約 250ms)
        if (Glass.still) return
        val at = IntArray(2)
        anchor.getLocationOnScreen(at)
        val right = at[0] + anchor.width / 2 > ctx.resources.displayMetrics.widthPixels / 2
        body.pivotX = if (right) dpf(240) else 0f
        body.pivotY = 0f
        body.scaleX = 0.3f; body.scaleY = 0.3f; body.alpha = 0f
        body.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(250).setInterpolator(android.view.animation.DecelerateInterpolator(1.8f)).start()
    }
}

/** 文字の入力欄(本家の OutlinedTextField) */
fun field(ctx: Context, value: String, label: String, singleLine: Boolean = true, onDone: (() -> Unit)? = null): EditText =
    EditText(ctx).apply {
        setText(value)
        hint = label
        style(Type.BodyLarge, Pal.onSurface)
        setHintTextColor(Pal.onSurfaceVariant)
        bgd(rounded(0, 4f, Pal.outline, 1f))
        setPadding(dp(16), dp(14), dp(16), dp(14))
        if (singleLine) {
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_DONE
            inputType = InputType.TYPE_CLASS_TEXT
        } else {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
            gravity = Gravity.TOP
        }
        if (onDone != null) setOnEditorActionListener { _, _, _ -> onDone(); true }
        setSelection(text.length)
    }

/** 入力欄の上に小さく名前を出したもの */
fun labeled(ctx: Context, label: String, f: View): View {
    val col = vbox(ctx)
    col.add(text(ctx, label, Type.LabelMedium, Pal.primary), l = 4, b = 4)
    col.add(f)
    return col
}
