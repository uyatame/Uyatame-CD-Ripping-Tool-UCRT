package com.uyatame.ucrt

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.player.LyricRow
import com.uyatame.ucrt.player.LyricRows
import com.uyatame.ucrt.player.LyricsLoader
import com.uyatame.ucrt.player.PlayItem
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 浮かぶ歌詞: ほかのアプリを使っている間、今の行と次の行を小さな窓で出す(時間つきの歌詞だけ)。
 * 「他のアプリの上に重ねて表示」の許可が要る。ドラッグで動かし、長押しで閉じる(次に UCRT を開くまで出さない)。
 * 出すのは、再生中で UCRT の画面が見えていないときだけ
 */
object FloatingLyrics {
    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var vm: MainViewModel? = null
    private var on = false
    private var lock = false
    private var size = 1
    private var subs = 1
    /** 長押しを待っている間の予約(窓を消すときに取り消す) */
    private var pressing: Runnable? = null
    /** 見えている UCRT の画面の数 */
    private var visible = 0
    /** 長押しで閉じた(UCRT を開くと戻す) */
    private var dismissed = false

    private var root: LinearLayout? = null
    private var nowText: TextView? = null
    private var subText: TextView? = null
    private var nextText: TextView? = null

    private var item: PlayItem? = null
    private var gen = -1
    private var rows: List<LyricRow> = emptyList()
    private var shown = -2
    private var ticking = false

    /** アプリの起動時に 1 度だけ(画面が見えているかを数える) */
    fun install(a: Application) {
        app = a
        a.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(x: Activity) { visible++; dismissed = false; refresh() }
            override fun onActivityStopped(x: Activity) { visible = (visible - 1).coerceAtLeast(0); refresh() }
            override fun onActivityCreated(x: Activity, b: Bundle?) {}
            override fun onActivityResumed(x: Activity) {}
            override fun onActivityPaused(x: Activity) {}
            override fun onActivitySaveInstanceState(x: Activity, b: Bundle) {}
            override fun onActivityDestroyed(x: Activity) {}
        })
        // 出している間に画面の向きや大きさが変わったら、今の画面に収まる所へ出し直す(覚えている位置は変えないので、向きを戻せば元の所に戻る)
        a.registerComponentCallbacks(object : android.content.ComponentCallbacks {
            override fun onConfigurationChanged(c: android.content.res.Configuration) {
                main.post { if (root != null) { hide(); refresh() } }
            }
            @Deprecated("Deprecated in Java")
            override fun onLowMemory() {}
        })
    }

    fun allowed(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 23 || runCatching { Settings.canDrawOverlays(ctx) }.getOrDefault(false)

    /** 設定が変わったとき(画面のスレッドから) */
    fun sync(v: MainViewModel, s: AppSettings) {
        vm = v
        if (subs != s.lyricSubs) { subs = s.lyricSubs; shown = -2 }
        if (on == s.floatLyrics && lock == s.floatLyricsLock && size == s.floatLyricsSize) return
        val rebuild = lock != s.floatLyricsLock || size != s.floatLyricsSize
        on = s.floatLyrics
        lock = s.floatLyricsLock
        size = s.floatLyricsSize
        if (rebuild) hide()
        refresh()
    }

    /** 曲・再生の状態が変わったとき */
    fun onPlayer() { if (on) refresh() }

    /** アプリが終わるとき */
    fun close(v: MainViewModel) {
        if (vm !== v) return
        on = false
        vm = null
        ticking = false
        main.removeCallbacks(tick)
        main.post { if (vm == null) hide() }
    }

    private fun refresh() {
        main.removeCallbacks(tick)
        ticking = false
        val v = vm
        val c = app
        val cur = v?.player?.current
        if (!on || v == null || c == null || cur == null || visible > 0 || dismissed || !v.player.isPlaying || !allowed(c)) { hide(); return }
        if (item?.uri != cur.uri || item?.id != cur.id || gen != v.lyricsGen) {
            item = cur
            gen = v.lyricsGen
            rows = emptyList()
            shown = -2
            hide()
            Thread({
                val l = runCatching { LyricsLoader.load(c, cur) }.getOrNull()
                val r = if (l?.synced == true) LyricRows.of(l) else emptyList()
                main.post { if (item === cur) { rows = r; refresh() } }
            }, "float-lyrics").start()
            return
        }
        if (rows.isEmpty()) { hide(); return }
        ticking = true
        tick.run()
    }

    private val tick = object : Runnable {
        override fun run() {
            val v = vm ?: return
            if (!ticking) return
            // 画面が消えている間は、描き替えない(電池のため)
            val pm = app?.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            if (pm?.isInteractive == false) { main.postDelayed(this, 1500); return }
            val i = LyricRows.indexAt(rows, v.player.positionMs)
            if (root == null) { if (!show()) { ticking = false; return }; shown = -2 }
            if (i != shown) { shown = i; put(i, subs) }
            main.postDelayed(this, 250)
        }
    }

    private fun put(i: Int, subs: Int) {
        val r = rows.getOrNull(i)
        nowText?.text = r?.text?.ifEmpty { "♪" } ?: "♪"
        val sub = if (subs == 0) "" else r?.subs?.joinToString(" / ").orEmpty()
        subText?.apply { text = sub; visibility = if (sub.isEmpty()) View.GONE else View.VISIBLE }
        nextText?.text = rows.getOrNull(i + 1)?.text.orEmpty()
    }

    private fun wm(c: Context) = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    @SuppressLint("ClickableViewAccessibility")
    private fun show(): Boolean {
        val c = app ?: return false
        val d = c.resources.displayMetrics
        fun dp(x: Int) = (x * d.density).roundToInt()
        fun text(sp: Float, color: Int, bold: Boolean) = TextView(c).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(color)
            if (bold) typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val base = when (size) { 0 -> 13f; 2 -> 19f; else -> 15f }
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = GradientDrawable().apply { setColor(Color.argb(184, 20, 18, 16)); cornerRadius = dp(14).toFloat() }
            contentDescription = c.getString(R.string.float_lyrics)
        }
        nowText = text(base, Color.WHITE, true).also { box.addView(it, LinearLayout.LayoutParams(-1, -2)) }
        subText = text(base * 0.8f, Color.rgb(0xC4, 0xC2, 0xBE), false).also { box.addView(it, LinearLayout.LayoutParams(-1, -2)) }
        nextText = text(base * 0.8f, Color.argb(170, 0xC4, 0xC2, 0xBE), false).also {
            it.maxLines = 1
            box.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
        }
        val sp = c.getSharedPreferences("float_lyrics", Context.MODE_PRIVATE)
        @Suppress("DEPRECATION")
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        if (lock) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val w = minOf((minOf(d.widthPixels, d.heightPixels) * 0.88f).toInt(), dp(420))
        val lp = WindowManager.LayoutParams(w, WindowManager.LayoutParams.WRAP_CONTENT, type, flags, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            // (画面の向きが変わっていても、はみ出さない所に出す)
            x = sp.getInt("x", 0).let { val m = ((d.widthPixels - w) / 2).coerceAtLeast(0); it.coerceIn(-m, m) }
            y = sp.getInt("y", (d.heightPixels * 0.7f).toInt()).coerceIn(0, (d.heightPixels - dp(80)).coerceAtLeast(0))
            // Android 12 からは、触れない窓の濃さが 0.8 までなら、下のアプリへ指が通る
            if (lock) alpha = 0.8f
        }
        if (!lock) {
            val slop = ViewConfiguration.get(c).scaledTouchSlop
            var dx = 0f; var dy = 0f; var sx = 0; var sy = 0; var moved = false
            val long = Runnable {
                box.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                dismissed = true
                refresh()
            }
            pressing = long
            box.setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        dx = e.rawX; dy = e.rawY; sx = lp.x; sy = lp.y; moved = false
                        main.postDelayed(long, ViewConfiguration.getLongPressTimeout() + 200L)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val mx = e.rawX - dx
                        val my = e.rawY - dy
                        if (!moved && (abs(mx) > slop || abs(my) > slop)) { moved = true; main.removeCallbacks(long) }
                        if (moved) {
                            // 画面の外へは出さない(今の画面の大きさで見る。向きが変わることがあるため)
                            val now = c.resources.displayMetrics
                            val m = ((now.widthPixels - box.width) / 2).coerceAtLeast(0)
                            lp.x = (sx + mx.toInt()).coerceIn(-m, m)
                            lp.y = (sy + my.toInt()).coerceIn(0, (now.heightPixels - box.height).coerceAtLeast(0))
                            runCatching { wm(c).updateViewLayout(box, lp) }
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        main.removeCallbacks(long)
                        if (moved) sp.edit().putInt("x", lp.x).putInt("y", lp.y).apply()
                    }
                }
                true
            }
        }
        val ok = runCatching { wm(c).addView(box, lp) }
            .onFailure { com.uyatame.ucrt.player.AudioEngine.log("floating lyrics: ${it.javaClass.simpleName}: ${it.message}") }.isSuccess
        if (ok) { root = box }
        return ok
    }

    private fun hide() {
        val r = root ?: return
        root = null
        pressing?.let { main.removeCallbacks(it) }
        pressing = null
        app?.let { c -> runCatching { wm(c).removeView(r) } }
        nowText = null; subText = null; nextText = null
    }
}
