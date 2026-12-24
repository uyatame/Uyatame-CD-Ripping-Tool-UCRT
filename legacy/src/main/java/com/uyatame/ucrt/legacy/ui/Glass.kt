package com.uyatame.ucrt.legacy.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.uyatame.ucrt.glass.GlassMath
import com.uyatame.ucrt.legacy.LegacyApp

/**
 * Liquid Glass の「静止」(本家と同じ値)。背景は写さず、半透明の面(85〜92%)と動かない縁の光だけ。
 * 泡・縮む・メニューの動きは残す。再生画面とロック画面では、ジャケットを 64×64 でぼかした静止画を地に敷く。
 * どれも Android 4.0 から動く描き方(clipPath や Outline は使わない)
 */
object Glass {
    val on: Boolean get() = LegacyApp.app.prefs.look == 1
    val contrast: Boolean get() = LegacyApp.app.prefs.glassContrast

    /** 動きを減らす(設定か、OS の「アニメーションを削除」)。形の変化は切り替えだけにする */
    val still: Boolean get() = LegacyApp.app.prefs.glassStill || runCatching {
        @Suppress("DEPRECATION")
        val key = if (Build.VERSION.SDK_INT >= 17) android.provider.Settings.Global.ANIMATOR_DURATION_SCALE else android.provider.Settings.System.ANIMATOR_DURATION_SCALE
        val cr = LegacyApp.app.contentResolver
        @Suppress("DEPRECATION")
        (if (Build.VERSION.SDK_INT >= 17) android.provider.Settings.Global.getFloat(cr, key, 1f) else android.provider.Settings.System.getFloat(cr, key, 1f)) == 0f
    }.getOrDefault(false)

    fun ms(v: Long): Long = if (still) 0L else v

    /** ガラスの上の補足の文字(半透明の地でも読めるよう、普段より濃く・明るくする) */
    val sub: Int get() = if (!on) Pal.onSurfaceVariant else if (Pal.dark) 0xFFC9C7C3.toInt() else 0xFF44464B.toInt()

    /** 設定などのまとまりの面(ガラスにしない) */
    val group: Int get() = if (Pal.dark) Pal.mix(Pal.surface, Pal.onSurface, 0.07f) else Pal.mix(Pal.surface, 0xFFFFFFFF.toInt(), 0.85f)

    /** ガラスの面(静止)。floating: 影を付ける(浮かぶ部品だけ。親は clipChildren = false にする) */
    fun pane(dark: Boolean = Pal.dark, radiusDp: Float = 0f, floating: Boolean = false): Drawable {
        val a = GlassMath.surface(GlassMath.Part.TEXT, dark, if (dark) 0.6f else 0.4f, GlassMath.Look(tier = GlassMath.STATIC, contrast = contrast))
        val c = if (contrast) (if (dark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()) else if (dark) 0xFF1F2023.toInt() else 0xFFFAF9F7.toInt()
        return Pane(Pal.alpha(c, a), dark, dpf(radiusDp), floating, contrast)
    }

    /** clear(再生画面・ロック画面): 面の色なし。暗くぼかしたジャケットの上に、うすい白と縁の光だけ */
    fun clear(radiusDp: Float): Drawable = if (contrast) pane(true, radiusDp) else Pane(0x1AFFFFFF, true, dpf(radiusDp), false, false)

    /** 面と縁の光を c に描く */
    private class Painter(private val dark: Boolean, private val contrast: Boolean) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val rect = RectF()
        private var shaderFor = ""

        fun draw(c: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float, tint: Int, floating: Boolean) {
            if (r <= l || b <= t) return
            val rad = radius.coerceAtMost(minOf(r - l, b - t) / 2)
            if (floating) {
                // 影: 下 4dp、ぼかし約 14dp(薄い角丸を外から重ねる)
                val n = 6
                for (i in 0 until n) {
                    val g = dpf(14) * (n - i) / n - dpf(3)
                    fill.color = Pal.alpha(0xFF000000.toInt(), 0.028f)
                    rect.set(l - g, t - g + dpf(4), r + g, b + g + dpf(4))
                    c.drawRoundRect(rect, rad + g, rad + g, fill)
                }
            }
            fill.color = tint
            rect.set(l, t, r, b)
            c.drawRoundRect(rect, rad, rad, fill)
            if (contrast) {
                line.shader = null
                line.color = if (dark) 0xE6FFFFFF.toInt() else 0xCC000000.toInt()
                ring(c, l, t, r, b, rad, dpf(1.5f), 0f)
                return
            }
            // 縁の光: 左上に白 70%、右下に白 25%(明るい地では、下の縁をうすい黒で締める)
            val key = "$l/$t/$r/$b"
            if (key != shaderFor) {
                shaderFor = key
                line.shader = LinearGradient(
                    l, t, l + (r - l) * 0.35f, b,
                    intArrayOf(if (dark) 0x80FFFFFF.toInt() else 0xF2FFFFFF.toInt(), if (dark) 0x26FFFFFF else 0x14000000, if (dark) 0x40FFFFFF else 0x1F000000),
                    floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
                )
            }
            line.alpha = 70
            ring(c, l, t, r, b, rad, dpf(3), dpf(1))
            line.alpha = 255
            ring(c, l, t, r, b, rad, dpf(1), 0f)
        }

        private fun ring(c: Canvas, l: Float, t: Float, r: Float, b: Float, rad: Float, w: Float, inset: Float) {
            line.strokeWidth = w
            val h = w / 2 + inset
            if (r - l <= h * 2 || b - t <= h * 2) return
            rect.set(l + h, t + h, r - h, b - h)
            val rr = (rad - h).coerceAtLeast(0f)
            c.drawRoundRect(rect, rr, rr, line)
        }
    }

    private class Pane(private val tint: Int, dark: Boolean, private val r: Float, private val floating: Boolean, contrast: Boolean) : Drawable() {
        private val p = Painter(dark, contrast)
        override fun draw(c: Canvas) {
            val b = bounds
            if (!b.isEmpty) p.draw(c, b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), r, tint, floating)
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /**
     * 見出しの後ろ: アイコンのボタンの下に 44dp の丸いガラス(並んでいれば 1 本のピル)を描く。
     * edge: 上の帯の代わりに、流れる中身を上の端で薄める。clear: 再生画面の暗い地の上
     */
    fun header(v: ViewGroup, edge: Boolean, clear: Boolean = false, dark: Boolean = Pal.dark) {
        val first = v.background !is HeaderBg
        v.bgd(HeaderBg(v, edge, clear, dark))
        if (first) v.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> v.background?.invalidateSelf() }
        // 一覧の 1 行として置くときは、親が行の大きさで切り抜くので、影が四角く切れる。切り抜かないようにする
        if (!edge && first) v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(x: View) {
                var p = x.parent as? ViewGroup
                for (i in 0 until 3) { p?.clipChildren = false; if (p is android.widget.AbsListView) break; p = p?.parent as? ViewGroup }
            }
            override fun onViewDetachedFromWindow(x: View) {}
        })
    }

    private class HeaderBg(private val v: ViewGroup, private val edge: Boolean, private val clear: Boolean, dark: Boolean) : Drawable() {
        private val p = Painter(dark, contrast)
        private val fade = Paint()
        private val tint = GlassMath.surface(GlassMath.Part.ICON, dark, if (dark) 0.6f else 0.4f, GlassMath.Look(tier = GlassMath.STATIC, contrast = contrast)).let { a ->
            if (clear && !contrast) 0x1AFFFFFF
            else Pal.alpha(if (contrast) (if (dark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()) else if (dark) 0xFF1F2023.toInt() else 0xFFFAF9F7.toInt(), a)
        }

        override fun onBoundsChange(b: Rect) {
            fade.shader = if (!edge || b.height() <= 0) null else LinearGradient(
                0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
                intArrayOf(Pal.alpha(Pal.surface, 0.97f), Pal.alpha(Pal.surface, 0.90f), Pal.alpha(Pal.surface, 0f)), floatArrayOf(0f, 0.66f, 1f), Shader.TileMode.CLAMP,
            )
        }

        override fun draw(c: Canvas) {
            if (fade.shader != null) c.drawRect(bounds, fade)
            runs(c, v, 0f, 0f)
        }

        /** 隣り合うアイコンのボタンを 1 本にまとめて描く */
        private fun runs(c: Canvas, g: ViewGroup, x: Float, y: Float) {
            var from: View? = null
            var to: View? = null
            fun flush() {
                val a = from ?: return
                val b = to ?: return
                val cy = y + a.top + a.height / 2f
                val h = dpf(22)
                val pad = ((a.height - dpf(44)) / 2).coerceAtLeast(0f)
                p.draw(c, x + a.left + pad, cy - h, x + b.right - pad, cy + h, h, tint, !clear)
                from = null; to = null
            }
            for (i in 0 until g.childCount) {
                val k = g.getChildAt(i)
                if (k.visibility != View.VISIBLE || k.width <= 0) continue
                if (k is ImageView && k.isClickable && k.height >= dp(40)) { if (from == null) from = k; to = k } else {
                    flush()
                    if (k is ViewGroup && k !is android.widget.AbsListView && k !is android.widget.ScrollView) runs(c, k, x + k.left, y + k.top)
                }
            }
            flush()
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /** シート・メニューを開いている数。開いている間は、下に浮かぶカプセルを隠す(ガラスの上にガラスを重ねない) */
    private var overlays = 0
    var onOverlay: ((Boolean) -> Unit)? = null
    fun overlay(open: Boolean) {
        overlays = (overlays + if (open) 1 else -1).coerceAtLeast(0)
        onOverlay?.invoke(overlays > 0)
    }

    /** ジャケットを 64×64 でぼかし、白い文字が読める暗さにしたもの(裏で作り、できたら画面のスレッドで渡す) */
    fun still(src: Bitmap, done: (Bitmap?) -> Unit) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        Thread({
            val out = runCatching {
                val n = 64
                val soft = if (Build.VERSION.SDK_INT >= 26 && src.config == Bitmap.Config.HARDWARE) src.copy(Bitmap.Config.ARGB_8888, false) else src
                val px = IntArray(n * n)
                val tiny = Bitmap.createScaledBitmap(soft, n, n, true)
                tiny.getPixels(px, 0, n, 0, 0, n, n)
                // 途中の画像はすぐ手放す(元の画像は、ほかでも使っているので残す)
                if (tiny !== soft && tiny !== src) tiny.recycle()
                if (soft !== src) soft.recycle()
                val blurred = GlassMath.blur(px, n, n, 4)
                val dark = GlassMath.darken(blurred, GlassMath.dimFor(GlassMath.averageLuminance(blurred)))
                Bitmap.createBitmap(dark, n, n, Bitmap.Config.ARGB_8888)
            }.getOrNull()
            main.post { done(out) }
        }, "ucrt-glass").start()
    }
}

/**
 * 中身を画面いっぱいに置き、上の帯(header)と下の帯(footer)をその上に重ねる入れ物。
 * 帯の高さは、中身を測る前に onInset で渡す(中身はその分の余白を取り、帯の下までスクロールできる)
 */
class GlassStack(ctx: Context, private val onInset: (top: Int, bottom: Int) -> Unit) : FrameLayout(ctx) {
    private var header: View? = null
    private var footer: View? = null
    private var lastTop = -1
    private var lastBottom = -1

    init { clipChildren = false; clipToPadding = false }

    fun set(content: View, top: View? = null, bottom: View? = null) {
        // 中身が同じなら付けたままにして、上と下の帯だけを替える(外すと、押している途中の操作やスクロールが切れる)
        if (childCount > 0 && getChildAt(0) === content) {
            for (i in childCount - 1 downTo 1) removeViewAt(i)
            requestLayout()
        } else {
            removeAllViews()
            add(content, h = MATCH)
        }
        header = top
        footer = bottom
        if (top != null) add(top, h = WRAP, gravity = Gravity.TOP)
        if (bottom != null) add(bottom, h = WRAP, gravity = Gravity.BOTTOM)
        lastTop = -1; lastBottom = -1
    }

    private fun heightOf(v: View?, w: Int, h: Int): Int {
        if (v == null || v.visibility == GONE) return 0
        measureChildWithMargins(v, w, 0, h, 0)
        return v.measuredHeight
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val t = heightOf(header, widthMeasureSpec, heightMeasureSpec)
        val b = heightOf(footer, widthMeasureSpec, heightMeasureSpec)
        if (t != lastTop || b != lastBottom) { lastTop = t; lastBottom = b; onInset(t, b) }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

/**
 * 下に浮かぶカプセル(本家の GlassBottom と同じ並び): 下部バー(高さ 62dp)の上に、ミニプレーヤーと取り込み中の帯。
 * 下へ流すと、下部バーは今のタブの丸(48dp)に縮み、ミニプレーヤーが横に並ぶ。高さはいつも同じ(一覧の余白を動かさない)
 */
class GlassDock(ctx: Context) : ViewGroup(ctx) {
    private var bar: FrameLayout? = null
    private var tabs: View? = null
    private var dot: View? = null
    private var caps: List<View> = emptyList()
    private var p = 0f
    private var anim: android.animation.ValueAnimator? = null
    private var held: View? = null
    var shrunk = false
        private set

    init { clipChildren = false; clipToPadding = false }

    /** tabs: 下部バーの中身(無ければ null)、dot: 縮んだときの丸の中身、caps: 下から順のカプセル */
    fun set(tabs: View?, dot: View?, caps: List<View>) {
        removeAllViews()
        this.tabs = tabs
        this.dot = dot
        this.caps = caps
        bar = if (tabs == null) null else FrameLayout(context).also { f ->
            f.bgd(Glass.pane(radiusDp = 31f, floating = true))
            f.isClickable = true
            f.add(tabs, h = MATCH)
            if (dot != null) f.add(dot, h = MATCH)
            addView(f)
        }
        caps.forEach { (it.parent as? ViewGroup)?.removeView(it); addView(it) }
        look()
    }

    private fun look() {
        tabs?.let { it.alpha = (1f - p * 2f).coerceIn(0f, 1f); it.visibility = if (p >= 0.5f) View.INVISIBLE else View.VISIBLE }
        dot?.let { it.alpha = (p * 2f - 1f).coerceIn(0f, 1f); it.visibility = if (p > 0.5f) View.VISIBLE else View.INVISIBLE }
    }

    fun shrink(on: Boolean) {
        if (on == shrunk || (on && bar == null)) return
        shrunk = on
        anim?.cancel()
        val to = if (on) 1f else 0f
        if (Glass.still) { p = to; look(); requestLayout(); return }
        anim = android.animation.ValueAnimator.ofFloat(p, to).apply {
            duration = 350
            addUpdateListener { p = it.animatedValue as Float; look(); requestLayout() }
            start()
        }
    }

    /** シート・メニューを開いている間は隠す */
    fun hide(on: Boolean) { animate().alpha(if (on) 0f else 1f).setDuration(Glass.ms(180)).start() }

    private fun margin(w: Int) = if (w < dp(340)) dp(10) else dp(16)
    private fun full(w: Int) = (w - margin(w) * 2).coerceAtMost(dp(560)).coerceAtLeast(0)
    private fun mix(a: Int, b: Int) = (a + (b - a) * p + 0.5f).toInt()
    private fun exact(v: Int) = MeasureSpec.makeMeasureSpec(v, MeasureSpec.EXACTLY)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val full = full(w)
        val gap = dp(8)
        val b = bar
        b?.measure(exact(mix(full, dp(48))), exact(mix(dp(62), dp(48))))
        var h = 0
        caps.forEachIndexed { i, c ->
            val cw = if (i == 0 && b != null) mix(full, (full - dp(48) - gap).coerceAtLeast(0)) else full
            c.measure(exact(cw), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            if (c.measuredHeight < dp(56)) c.measure(exact(cw), exact(dp(56)))
            h += c.measuredHeight + gap
        }
        if (b != null) h += dp(62) + gap
        setMeasuredDimension(w, if (h == 0) 0 else h + dp(10))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, bt: Int) {
        val w = r - l
        val left = (w - full(w)) / 2
        val gap = dp(8)
        val base = (bt - t) - dp(10)
        val b = bar
        val first = caps.firstOrNull()?.measuredHeight ?: dp(56)
        if (b != null) {
            val y = mix(base - dp(62), base - first + (first - dp(48)) / 2)
            b.layout(left, y, left + b.measuredWidth, y + b.measuredHeight)
        }
        var open = base - if (b != null) dp(62) + gap else 0
        var shut = base
        caps.forEachIndexed { i, c ->
            val x = if (i == 0 && b != null) mix(left, left + dp(48) + gap) else left
            val y = if (b != null) mix(open, shut) - c.measuredHeight else open - c.measuredHeight
            c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
            open -= c.measuredHeight + gap
            shut -= c.measuredHeight + gap
        }
    }

    /** 触っている間、そのカプセルが少し(1.04 倍)ふくらむ */
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (alpha < 0.5f) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = (0 until childCount).map { getChildAt(it) }.firstOrNull { e.x >= it.left && e.x < it.right && e.y >= it.top && e.y < it.bottom }
                if (!Glass.still) held?.animate()?.scaleX(1.04f)?.scaleY(1.04f)?.setDuration(120)?.start()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { held?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(200)?.start(); held = null }
        }
        return super.dispatchTouchEvent(e)
    }

    override fun onDetachedFromWindow() { anim?.cancel(); super.onDetachedFromWindow() }
}

/** 下部バーの中身。選んだタブに 56×48dp の泡を置き、替えると前のタブから流れる(約 300ms) */
class GlassTabs(ctx: Context, private val count: Int, from: Int, to: Int) : LinearLayout(ctx) {
    private var at = from.toFloat()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private var anim: android.animation.ValueAnimator? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setWillNotDraw(false)
        if (from == to || Glass.still) at = to.toFloat() else {
            anim = android.animation.ValueAnimator.ofFloat(at, to.toFloat()).apply {
                duration = 300
                interpolator = android.view.animation.OvershootInterpolator(0.9f)
                addUpdateListener { at = it.animatedValue as Float; invalidate() }
                start()
            }
        }
    }

    override fun onDetachedFromWindow() { anim?.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val cell = width / count.coerceAtLeast(1).toFloat()
        val w = dpf(56).coerceAtMost(cell - dpf(4))
        val h = dpf(48).coerceAtMost(height - dpf(6))
        if (w <= 0f || h <= 0f) return
        val x = ((at + 0.5f) * cell - w / 2).coerceIn(dpf(3), (width - w - dpf(3)).coerceAtLeast(dpf(3)))
        val y = (height - h) / 2
        r.set(x, y, x + w, y + h)
        p.style = Paint.Style.FILL
        // (静止の面はほとんど不透明なので、明るいガラスでは差し色を少し混ぜて泡を見分けられるようにする)
        p.color = if (Pal.dark) 0x2EFFFFFF else Pal.alpha(Pal.primary, 0.12f)
        c.drawRoundRect(r, h / 2, h / 2, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = dpf(1)
        r.inset(dpf(0.5f), dpf(0.5f))
        p.color = if (Pal.dark) 0x59FFFFFF else 0xCCFFFFFF.toInt()
        c.drawRoundRect(r, h / 2, h / 2, p)
    }
}
