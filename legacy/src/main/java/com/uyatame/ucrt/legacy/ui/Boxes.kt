package com.uyatame.ucrt.legacy.ui

import android.content.Context
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.uyatame.ucrt.legacy.compat.Api21

// =====================================================================
// 幅や高さが足りないときに、並び方を変える入れ物
// =====================================================================

/**
 * 横に並べ、入りきらなければ次の行へ送る入れ物。end: 右に寄せる。
 * spread: 1 行に収まるときは最後の部品を右端に置く(送ったときは、最後の行を右に寄せる)
 */
class Flow(ctx: Context, private val gapDp: Int = 0, private val end: Boolean = false, private val spread: Boolean = false) : ViewGroup(ctx) {
    override fun generateDefaultLayoutParams(): LayoutParams = MarginLayoutParams(WRAP, WRAP)
    override fun generateLayoutParams(p: LayoutParams): LayoutParams = MarginLayoutParams(p)
    override fun checkLayoutParams(p: LayoutParams?) = p is MarginLayoutParams

    /** 見えている最後の部品の番号 */
    private fun lastShown(): Int = (childCount - 1 downTo 0).firstOrNull { getChildAt(it).visibility != GONE } ?: -1

    /** 行ごとに、並べる部品の番号の範囲を渡す */
    private fun lines(room: Int, f: (from: Int, to: Int, w: Int, h: Int) -> Unit) {
        val gap = dp(gapDp)
        var from = 0
        var w = 0
        var h = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            val m = c.layoutParams as MarginLayoutParams
            val cw = c.measuredWidth + m.leftMargin + m.rightMargin
            if (w > 0 && w + gap + cw > room) { f(from, i, w, h); from = i; w = 0; h = 0 }
            w += (if (w > 0) gap else 0) + cw
            h = maxOf(h, c.measuredHeight + m.topMargin + m.bottomMargin)
        }
        if (w > 0) f(from, childCount, w, h)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(widthMeasureSpec)
        val room = (if (mode == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE / 2 else MeasureSpec.getSize(widthMeasureSpec)) - paddingLeft - paddingRight
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility != GONE) measureChildWithMargins(c, if (mode == MeasureSpec.UNSPECIFIED) widthMeasureSpec else MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.AT_MOST), 0, free, 0)
        }
        var w = 0
        var h = 0
        lines(room) { _, _, lw, lh -> w = maxOf(w, lw); h += lh }
        setMeasuredDimension(if (mode == MeasureSpec.EXACTLY) MeasureSpec.getSize(widthMeasureSpec) else minOf(w, room) + paddingLeft + paddingRight, resolveSize(h + paddingTop + paddingBottom, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val room = r - l - paddingLeft - paddingRight
        val gap = dp(gapDp)
        var y = paddingTop
        var line = 0
        val end1 = lastShown()
        lines(room) { from, to, lw, lh ->
            val last = to == childCount
            var x = paddingLeft + if (end || (spread && last && line > 0)) (room - lw).coerceAtLeast(0) else 0
            for (i in from until to) {
                val c = getChildAt(i)
                if (c.visibility == GONE) continue
                val m = c.layoutParams as MarginLayoutParams
                if (spread && line == 0 && last && i == end1 && i > from) x = maxOf(x, paddingLeft + room - c.measuredWidth - m.rightMargin - m.leftMargin)
                x += m.leftMargin
                val top = y + m.topMargin + (lh - m.topMargin - m.bottomMargin - c.measuredHeight) / 2
                c.layout(x, top, x + c.measuredWidth, top + c.measuredHeight)
                x += c.measuredWidth + m.rightMargin + gap
            }
            y += lh
            line++
        }
    }
}

/** 高さの上限を守る入れ物(中身があとから増えても、上限を超えたら中のスクロールに任せる) */
class CapBox(ctx: Context, private val cap: () -> Int) : FrameLayout(ctx) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val max = cap()
        val size = MeasureSpec.getSize(heightMeasureSpec)
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) max else minOf(size, max)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(h, if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) MeasureSpec.EXACTLY else MeasureSpec.AT_MOST))
    }
}

/** 文字のあとに札を続ける行。文字が長くても、札は切らずに文字のほうを省略する */
class HeadTail(ctx: Context, private val head: TextView, private val tail: View, gapDp: Int) : LinearLayout(ctx) {
    private var roomNow = -1

    init {
        gravity = Gravity.CENTER_VERTICAL
        add(head, w = WRAP, r = gapDp)
        add(tail, w = WRAP)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            var room = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
            if (tail.visibility != GONE) { tail.measure(free, free); room -= tail.measuredWidth }
            val m = head.layoutParams as MarginLayoutParams
            room = (room - m.leftMargin - m.rightMargin).coerceAtLeast(0)
            // (TextView の幅の上限を読むのは Android 4.1 からなので、自分で覚える)
            if (roomNow != room) { roomNow = room; head.maxWidth = room }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

/** 中身が収まっているときは、触った操作を横取りしない(後ろの画面のスワイプに任せる)スクロール */
class LooseScroll(ctx: Context) : ScrollView(ctx) {
    private fun over() = childCount > 0 && getChildAt(0).height > height - paddingTop - paddingBottom
    override fun onInterceptTouchEvent(ev: MotionEvent) = over() && super.onInterceptTouchEvent(ev)
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent) = over() && super.onTouchEvent(ev)
}

/** 横に並んだ選択肢の枠。文字が入りきらなければ 2 段にする(角の丸みは、外側の角だけ) */
class Segments(ctx: Context, private val cells: List<View>, private val shape: (View, Int, FloatArray) -> Unit) : ViewGroup(ctx) {
    private var per = 0

    init { cells.forEach { addView(it, LayoutParams(WRAP, WRAP)) } }

    private fun rows() = (cells.size + per - 1) / per.coerceAtLeast(1)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        cells.forEach { it.measure(free, free) }
        val need = cells.maxOfOrNull { it.measuredWidth } ?: 0
        val w = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) need * cells.size else MeasureSpec.getSize(widthMeasureSpec)
        val n = cells.size.coerceAtLeast(1)
        val now = when { n < 4 || need * n <= w -> n; else -> (n + 1) / 2 }
        if (now != per) {
            per = now
            val r = dpf(20)
            cells.forEachIndexed { i, c ->
                val row = i / per
                val top = row == 0
                val bottom = row == rows() - 1
                val left = i % per == 0
                val right = i % per == per - 1 || i == cells.lastIndex
                // (2 段目が少ないときも、2 段目は幅いっぱいに広げるので、外側の角はいつも 4 つ)
                val tl = if (top && left) r else 0f
                val tr = if (top && right) r else 0f
                val br = if (bottom && right) r else 0f
                val bl = if (bottom && left) r else 0f
                shape(c, i, floatArrayOf(tl, tl, tr, tr, br, br, bl, bl))
            }
        }
        var h = 0
        for (row in 0 until rows()) {
            val line = cells.subList(row * per, minOf(cells.size, (row + 1) * per))
            line.forEachIndexed { k, c -> c.measure(MeasureSpec.makeMeasureSpec(cellW(w, k, line.size), MeasureSpec.EXACTLY), free) }
            val lh = line.maxOf { it.measuredHeight }
            line.forEachIndexed { k, c -> c.measure(MeasureSpec.makeMeasureSpec(cellW(w, k, line.size), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(lh, MeasureSpec.EXACTLY)) }
            h += lh
        }
        setMeasuredDimension(w, h - (rows() - 1) * dp(1))
    }

    /** となりの枠と線を 1 本重ねる */
    private fun cellW(w: Int, k: Int, n: Int) = (k + 1) * w / n - k * w / n + if (k < n - 1) dp(1) else 0

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        var y = 0
        cells.forEachIndexed { i, c ->
            val k = i % per
            val x = k * w / minOf(per, cells.size - i / per * per)
            c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
            if (k == per - 1) y += c.measuredHeight - dp(1)
        }
    }
}

/** 角の丸い面の中に並べる行の、押したときの角の丸み(Android 5.0 からは面の形で切り抜くので 0) */
fun rowRadius(outerDp: Float): Float = if (Build.VERSION.SDK_INT >= 21) 0f else outerDp

/** 中身を、背景の角丸の形で切り抜く(Android 5.0 から) */
fun <T : View> T.clipRound(): T { if (Build.VERSION.SDK_INT >= 21) Api21.clipRound(this); return this }
