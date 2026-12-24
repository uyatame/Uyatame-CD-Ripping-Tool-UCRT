package com.uyatame.ucrt

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.RemoteViews
import androidx.compose.ui.graphics.asImageBitmap

/**
 * ホーム画面のウィジェット(再生画面の小さな版)。縦長(2×3)・横長(4×2)・細長(4×1)の 3 種類。
 * 地はジャケットの基調色(再生画面と同じ)、文字と操作は白、ビットパーフェクトは金の 1 行。
 * 止まっているときは全体を薄くして「前回の続きから」と再生ボタンだけ。ジャケットや曲名をタップするとアプリを開く
 */
abstract class PlayerWidget : AppWidgetProvider() {
    abstract val layout: Int

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        push(ctx)
    }

    /** 大きさが変わった(狭いときは、ボタンを減らす) */
    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, options: android.os.Bundle?) = push(ctx)

    override fun onReceive(ctx: Context, intent: Intent) {
        val p = MediaBridge.player
        when (intent.action) {
            ACTION_TOGGLE, ACTION_NEXT, ACTION_PREV -> {
                if (p == null || p.current == null) {
                    // アプリが動いていない・何も再生していないときは、アプリを開く
                    openApp(ctx)
                } else {
                    when (intent.action) {
                        ACTION_TOGGLE -> p.toggle()
                        ACTION_NEXT -> p.next()
                        ACTION_PREV -> p.prev()
                    }
                }
                return
            }
        }
        super.onReceive(ctx, intent)
    }

    /** 再生中の曲の情報(ウィジェットに出すもの) */
    class State(val title: String, val artist: String, val playing: Boolean, val art: Bitmap?, val perfect: Boolean = false, val quality: String = "")

    companion object {
        private const val ACTION_TOGGLE = "com.uyatame.ucrt.widget.TOGGLE"
        private const val ACTION_NEXT = "com.uyatame.ucrt.widget.NEXT"
        private const val ACTION_PREV = "com.uyatame.ucrt.widget.PREV"

        @Volatile private var state: State? = null

        private fun openApp(ctx: Context) {
            val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            runCatching { ctx.startActivity(i) }
        }

        /** 置いた大きさ(dp。幅 to 高さ)。縦向きでは狭い方の幅と高い方の高さ、横向きではその逆を、ホームアプリが知らせてくる */
        private fun sizeOf(ctx: Context, mgr: AppWidgetManager, id: Int): Pair<Int, Int> {
            val o = runCatching { mgr.getAppWidgetOptions(id) }.getOrNull() ?: return 0 to 0
            val port = ctx.resources.configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
            return if (port) o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) to o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
            else o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH) to o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        }

        private fun views(ctx: Context, layout: Int, cls: Class<*>, size: Pair<Int, Int>): RemoteViews {
            val v = RemoteViews(ctx.packageName, layout)
            val s = state
            // ジャケットは、ウィジェットの外側に当たる角だけを丸める(縦長は上、横長・細長は左)
            val side = if (cls == PlayerWidgetTall::class.java) com.uyatame.ucrt.widget.WidgetArt.Side.TOP else com.uyatame.ucrt.widget.WidgetArt.Side.LEFT
            // Liquid Glass(設定 › 見た目): ホーム画面の部品はアプリ側で後ろを写せないので、いつも「静止」。
            // 地を 85% の半透明にして縁の線を足し、細長(4×1)はカプセルの形にする
            val glass = runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_GLASS, false) }.getOrDefault(false)
            val slim = cls == PlayerWidgetSlim::class.java
            val fit = com.uyatame.ucrt.widget.WidgetArt.fit(if (slim) com.uyatame.ucrt.widget.WidgetArt.Shape.SLIM else if (cls == PlayerWidgetTall::class.java) com.uyatame.ucrt.widget.WidgetArt.Shape.TALL else com.uyatame.ucrt.widget.WidgetArt.Shape.WIDE, size.first, size.second)
            val radius = if (slim) (if (glass) fit.artH / 2 else 22f) else 24f
            val form = "$side:${fit.artW.toInt()}x${fit.artH.toInt()}:${radius.toInt()}"
            fun artOf(b: Bitmap?): Bitmap? = b?.let { runCatching { com.uyatame.ucrt.widget.WidgetArt.rounded(it, side, fit.artW, fit.artH, radius) }.getOrNull() }
            // (止まっているときの見本の画像は、止まっているときだけ読む。丸めた画像は、同じ画像と形なら作り直さない)
            val idleArt by lazy { roundedCache("idle:$form", null) { artOf(runCatching { android.graphics.BitmapFactory.decodeResource(ctx.resources, R.drawable.widget_art_idle) }.getOrNull()) } }
            // 地の色(ジャケットの基調色。止まっているとき・ジャケットが無いときは #2A2B2D)
            v.setInt(R.id.widget_ground, "setColorFilter", ground)
            v.setInt(R.id.widget_ground, "setImageAlpha", if (glass) 217 else 255)
            if (slim) {
                v.setImageViewResource(R.id.widget_ground, if (glass) R.drawable.widget_ground_pill else R.drawable.widget_ground)
                v.setImageViewResource(R.id.widget_rim, R.drawable.widget_rim_pill)
            }
            // 金の文字は、ガラスに直接置かず暗い小片に乗せる
            v.setInt(R.id.widget_status, "setBackgroundResource", if (glass) R.drawable.widget_chip else android.R.color.transparent)
            v.setViewVisibility(R.id.widget_rim, if (glass) android.view.View.VISIBLE else android.view.View.GONE)
            if (s == null) {
                // 止まっているとき: 全体を薄くし、「前回の続きから」と白い再生ボタンだけ
                v.setTextViewText(R.id.widget_title, ctx.getString(R.string.widget_idle))
                v.setTextColor(R.id.widget_title, 0x99FFFFFF.toInt())
                v.setViewVisibility(R.id.widget_artist, android.view.View.GONE)
                v.setViewVisibility(R.id.widget_status, android.view.View.GONE)
                v.setViewVisibility(R.id.widget_quality, android.view.View.GONE)
                v.setViewVisibility(R.id.widget_prev, android.view.View.INVISIBLE)
                v.setViewVisibility(R.id.widget_next, android.view.View.INVISIBLE)
                if (idleArt != null) v.setImageViewBitmap(R.id.widget_art, idleArt) else v.setImageViewResource(R.id.widget_art, R.drawable.widget_art_idle)
                v.setInt(R.id.widget_art, "setImageAlpha", 128)
                v.setImageViewResource(R.id.widget_play, R.drawable.ic_w_play)
            } else {
                v.setTextViewText(R.id.widget_title, s.title)
                v.setTextColor(R.id.widget_title, 0xFFFFFFFF.toInt())
                v.setTextViewText(R.id.widget_artist, s.artist)
                v.setViewVisibility(R.id.widget_artist, android.view.View.VISIBLE)
                v.setViewVisibility(R.id.widget_prev, android.view.View.VISIBLE)
                v.setViewVisibility(R.id.widget_next, android.view.View.VISIBLE)
                // ビットパーフェクトのときだけ、金の 1 行
                if (s.perfect) {
                    v.setTextViewText(R.id.widget_status, ctx.getString(R.string.player_bitperfect))
                    v.setViewVisibility(R.id.widget_status, android.view.View.VISIBLE)
                } else v.setViewVisibility(R.id.widget_status, android.view.View.GONE)
                // 形式と周波数(横長だけ。出していない形では、項目が無いので何もしない)
                if (s.quality.isNotEmpty()) {
                    v.setTextViewText(R.id.widget_quality, s.quality)
                    v.setViewVisibility(R.id.widget_quality, android.view.View.VISIBLE)
                } else v.setViewVisibility(R.id.widget_quality, android.view.View.GONE)
                val art = roundedCache("art:$form", s.art) { artOf(s.art) } ?: idleArt
                if (art != null) v.setImageViewBitmap(R.id.widget_art, art) else v.setImageViewResource(R.id.widget_art, R.drawable.widget_art_idle)
                v.setInt(R.id.widget_art, "setImageAlpha", 255)
                v.setImageViewResource(R.id.widget_play, if (s.playing) R.drawable.ic_w_pause else R.drawable.ic_w_play)
            }
            // 小さく縮めて置いたときは、収まらない項目を隠して、曲名と残りのボタンが見切れないようにする
            v.setViewVisibility(R.id.widget_art, if (fit.art) android.view.View.VISIBLE else android.view.View.GONE)
            if (!fit.artist) v.setViewVisibility(R.id.widget_artist, android.view.View.GONE)
            if (!fit.quality) v.setViewVisibility(R.id.widget_quality, android.view.View.GONE)
            if (!fit.status) v.setViewVisibility(R.id.widget_status, android.view.View.GONE)
            if (!fit.prev) v.setViewVisibility(R.id.widget_prev, android.view.View.GONE)
            fun action(a: String, code: Int): PendingIntent =
                PendingIntent.getBroadcast(ctx, code, Intent(ctx, cls).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val base = when (cls) { PlayerWidgetWide::class.java -> 20; PlayerWidgetSlim::class.java -> 30; else -> 10 }
            v.setOnClickPendingIntent(R.id.widget_prev, action(ACTION_PREV, base + 1))
            v.setOnClickPendingIntent(R.id.widget_play, action(ACTION_TOGGLE, base + 2))
            v.setOnClickPendingIntent(R.id.widget_next, action(ACTION_NEXT, base + 3))
            val open = PendingIntent.getActivity(
                ctx, base, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            v.setOnClickPendingIntent(R.id.widget_art, open)
            v.setOnClickPendingIntent(R.id.widget_title, open)
            v.setOnClickPendingIntent(R.id.widget_artist, open)
            return v
        }

        /** 丸めたジャケットの覚え(形ごとに 1 枚。元の画像が同じなら作り直さない) */
        private val rounded = HashMap<String, Pair<Bitmap?, Bitmap?>>()

        @Synchronized
        private fun roundedCache(key: String, src: Bitmap?, make: () -> Bitmap?): Bitmap? {
            rounded[key]?.let { (s, r) -> if (s === src && r != null) return r }
            val r = make()
            if (rounded.size >= 12) rounded.clear() // (大きさを何度も変えたとき、古い形の画像を持ち続けない)
            rounded[key] = src to r
            return r
        }

        private var last: List<Any?>? = null

        /** 地の色(ARGB) */
        @Volatile private var ground: Int = 0xFF2A2B2D.toInt()
        /** 縮める前のジャケットと、縮めたもの */
        @Volatile private var scaledFrom: Bitmap? = null
        @Volatile private var scaled: Bitmap? = null
        /** 地の色を計算したときのジャケット */
        @Volatile private var groundFor: Bitmap? = null

        /** 再生中の曲が変わった・再生 / 一時停止が変わったら呼ぶ。null なら「再生していません」 */
        @Synchronized
        fun update(ctx: Context, s: State?) {
            val key = s?.let { listOf(it.title + "\u0000" + it.artist, it.playing, it.art, it.perfect, it.quality) }
            if (key == last) return
            last = key
            // ウィジェットに送る画像は小さくする(大きすぎると送れない)
            state = s?.let {
                val a = it.art
                // (同じジャケットなら、前に縮めたものを使う。再生・一時停止のたびに縮め直さない)
                val small = if (a != null && a === scaledFrom) scaled else if (a != null && maxOf(a.width, a.height) > 360) {
                    val k = 360f / maxOf(a.width, a.height)
                    Bitmap.createScaledBitmap(a, (a.width * k).toInt().coerceAtLeast(1), (a.height * k).toInt().coerceAtLeast(1), true)
                } else a
                scaledFrom = a
                scaled = small
                State(it.title, it.artist, it.playing, small, it.perfect, it.quality)
            }
            // 地はジャケットの基調色(再生画面のアンビエントと同じ計算。明るすぎるときだけ暗くする)
            // (地の色はジャケットが変わったときだけ計算し直す。再生・一時停止のたびには計算しない)
            val a0 = state?.art
            if (a0 !== groundFor || a0 == null) {
                groundFor = a0
                ground = state?.art?.let { a ->
                    runCatching {
                        val c = calmGround(dominantColor(a.asImageBitmap()))
                        android.graphics.Color.rgb((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt())
                    }.getOrNull()
                } ?: 0xFF2A2B2D.toInt()
            }
            push(ctx)
        }

        private const val PREFS = "widget"
        private const val KEY_GLASS = "glass"

        /** ガラスのオン・オフを覚えて、ウィジェットを描き直す(変わったときだけ) */
        fun setGlass(ctx: Context, on: Boolean) {
            val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (sp.getBoolean(KEY_GLASS, false) == on) return
            sp.edit().putBoolean(KEY_GLASS, on).apply()
            push(ctx)
        }

        @Synchronized
        internal fun push(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            for ((cls, layout) in listOf(
                PlayerWidgetTall::class.java to R.layout.widget_tall,
                PlayerWidgetWide::class.java to R.layout.widget_wide,
                PlayerWidgetSlim::class.java to R.layout.widget_slim,
            )) {
                val ids = runCatching { mgr.getAppWidgetIds(ComponentName(ctx, cls)) }.getOrNull() ?: continue
                if (ids.isEmpty()) continue
                val made = HashMap<Pair<Int, Int>, RemoteViews>()
                for (id in ids) runCatching {
                    val size = sizeOf(ctx, mgr, id)
                    mgr.updateAppWidget(id, made.getOrPut(size) { views(ctx, layout, cls, size) })
                }
            }
        }
    }
}

/** 縦長のウィジェット(上にジャケット) */
class PlayerWidgetTall : PlayerWidget() {
    override val layout = R.layout.widget_tall
}

/** 横長のウィジェット(左にジャケット) */
class PlayerWidgetWide : PlayerWidget() {
    override val layout = R.layout.widget_wide
}

/** 細長のウィジェット(4×1。左にジャケット、曲名、右に操作) */
class PlayerWidgetSlim : PlayerWidget() {
    override val layout = R.layout.widget_slim
}
