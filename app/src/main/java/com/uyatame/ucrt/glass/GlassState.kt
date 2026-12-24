package com.uyatame.ucrt.glass

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.PowerManager
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.uyatame.ucrt.data.AppSettings

/*
 * Liquid Glass(設定 › 表示 › 見た目)。
 * ガラスは中身の上に浮かぶ操作とナビだけ(下部バー、ミニプレーヤー、上の丸ボタン、シート、メニュー、サイドメニュー、再生画面の操作)。
 * ジャケット・曲名・行・カード・入力欄・ダイアログ・お知らせ・メーターは面のまま。
 * 重い「背景を写して曲げる」部分だけを、端末と状況で自動の 3 段(完全・軽量・静止)に落とす
 */

/** 今のガラスの状態 */
@Immutable
data class GlassState(
    /** 見た目が Liquid Glass か(false = Calm) */
    val on: Boolean = false,
    /** 自動の段(GlassMath.STATIC・LIGHT・FULL) */
    val tier: Int = GlassMath.STATIC,
    /** 色付き */
    val tinted: Boolean = false,
    /** 透明度を下げる */
    val reduce: Boolean = false,
    /** コントラストを上げる */
    val contrast: Boolean = false,
    /** 動きを減らす(OS の「アニメーションを削除」でも true)。形の変化は切り替えだけにする */
    val still: Boolean = false,
    /** 傾きで縁の光を動かす */
    val tilt: Boolean = false,
    /** 軽くしている理由: 0 = なし、1 = 省電力、2 = 作業中、3 = 端末の状態、4 = 動きが重い */
    val why: Int = 0,
) {
    /** 背景を写す(軽量から。面で隠れるときは写さない) */
    val blur: Boolean get() = on && tier >= GlassMath.LIGHT && !contrast && Build.VERSION.SDK_INT >= 31
    /** レンズ(完全だけ) */
    val lens: Boolean get() = on && tier >= GlassMath.FULL && !contrast && !reduce && Build.VERSION.SDK_INT >= 33
    val look: GlassMath.Look get() = GlassMath.Look(tier, tinted, reduce, contrast)

    /** 形の変わる動き(動きを減らすときは切り替えだけ) */
    fun <T> motion(ms: Int): FiniteAnimationSpec<T> = if (still) snap() else tween(ms)

    /** ばねの動き(約 300ms) */
    fun <T> bouncy(): FiniteAnimationSpec<T> = if (still) snap() else spring(dampingRatio = 0.78f, stiffness = 380f)
}

val LocalGlass = staticCompositionLocalOf { GlassState() }

/**
 * 設定と、端末・状況から、今の状態を決める。
 * busy: 取り込み・変換・書き込み・エージングの最中、janky: 動きが重いと分かった
 */
@Composable
fun rememberGlassState(s: AppSettings, busy: Boolean, janky: Boolean, resumeKey: Int = 0): GlassState {
    val ctx = LocalContext.current
    val view = LocalView.current
    if (s.look != 1) return remember { GlassState() }
    val pm = remember { ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager }
    var powerSave by remember { mutableStateOf(pm?.isPowerSaveMode == true) }
    DisposableEffect(pm) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { powerSave = pm?.isPowerSaveMode == true }
        }
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(
                ctx, r, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        onDispose { runCatching { ctx.unregisterReceiver(r) } }
    }
    var hot by remember { mutableStateOf(false) }
    if (Build.VERSION.SDK_INT >= 29) {
        DisposableEffect(pm) {
            val l = PowerManager.OnThermalStatusChangedListener { st -> hot = st >= PowerManager.THERMAL_STATUS_SEVERE }
            runCatching { pm?.addThermalStatusListener(l) }
            hot = (pm?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_SEVERE
            onDispose { runCatching { pm?.removeThermalStatusListener(l) } }
        }
    }
    var blurOff by remember { mutableStateOf(false) }
    if (Build.VERSION.SDK_INT >= 31) {
        DisposableEffect(view) {
            val wm = ctx.getSystemService(android.view.WindowManager::class.java)
            val l = java.util.function.Consumer<Boolean> { on -> blurOff = !on }
            runCatching {
                blurOff = wm?.isCrossWindowBlurEnabled == false
                wm?.addCrossWindowBlurEnabledListener(ctx.mainExecutor, l)
            }
            onDispose { runCatching { wm?.removeCrossWindowBlurEnabledListener(l) } }
        }
    }
    val lowRam = remember { lowMemory(ctx) }
    // アニメーションの削除(ユーザー補助): 画面に戻るたびに読み直す
    var animOff by remember { mutableStateOf(animationsOff(ctx)) }
    LaunchedEffect(resumeKey) { animOff = animationsOff(ctx) }
    val env = GlassMath.Env(
        api = Build.VERSION.SDK_INT, powerSave = powerSave, saveOpt = s.glassSave, blurDisabled = blurOff,
        lowRam = lowRam, hot = hot, busy = busy, janky = janky,
    )
    val tier = GlassMath.tier(env)
    val why = when {
        tier >= GlassMath.ceiling(env.api, false, lowRam) -> 0
        powerSave && s.glassSave -> 1
        busy && s.glassSave -> 2
        blurOff || hot -> 3
        else -> 4
    }
    val still = s.glassStill || animOff
    return remember(tier, s.glassTinted, s.glassReduce, s.glassContrast, still, s.glassTilt, why) {
        GlassState(true, tier, s.glassTinted, s.glassReduce, s.glassContrast, still, s.glassTilt, why)
    }
}

/** メモリの少ない端末(OS の印か、全体で 2.5GB に満たない)。背景を写す画像を持たない */
internal fun lowMemory(ctx: Context): Boolean = runCatching {
    val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
    am.isLowRamDevice || android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.totalMem < 2_500_000_000L
}.getOrDefault(false)

private fun animationsOff(ctx: Context): Boolean = runCatching {
    android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}.getOrDefault(false)

/**
 * 動きの重さの見張り(背景を写す段のときだけ)。画面を描くたびに間隔を測り、10 秒の間に遅れたフレームが 10% を超えたら onJank を呼ぶ。
 * 止まっている画面では何もしない(描かれないので数えない)
 */
@Composable
fun GlassJankWatch(active: Boolean, onJank: () -> Unit) {
    if (!active) return
    val view = LocalView.current
    DisposableEffect(view) {
        val meter = GlassMath.JankMeter()
        val hz = runCatching {
            @Suppress("DEPRECATION")
            (if (Build.VERSION.SDK_INT >= 30) view.display?.refreshRate else (view.context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.refreshRate)
        }.getOrNull()?.takeIf { it >= 30f } ?: 60f
        val frameMs = 1000f / hz
        val l = android.view.ViewTreeObserver.OnDrawListener {
            // 傾きの光だけで描いているとき(1 秒に 30 回まで)は、遅れたフレームと数え間違えないよう測らない
            if (GlassLight.onlyLight()) meter.reset()
            else if (meter.frame(android.os.SystemClock.uptimeMillis(), frameMs)) view.post(onJank)
        }
        view.viewTreeObserver.addOnDrawListener(l)
        onDispose { runCatching { view.viewTreeObserver.removeOnDrawListener(l) } }
    }
}

// ---------------- 縁の光の向き(端末の傾き) ----------------

/** 縁の光の向き。描くときに読む(変わると、ガラスの縁だけが描き直される) */
object GlassLight {
    private val BASE = GlassMath.rimAngle(0f, 0.6f)
    var angle by mutableFloatStateOf(BASE)
        private set
    private var at = 0L
    private var scrolledAt = 0L

    /** 直前(50ms 以内)に光が動き、中身の動き(スクロール・形の変化)は無かったか */
    fun onlyLight(): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        return now - at < 50 && now - scrolledAt > 200
    }

    /** 中身が動いた印(スクロール・押した・形が変わった) */
    fun moved() { scrolledAt = android.os.SystemClock.uptimeMillis() }

    internal fun set(v: Float) {
        // わずかな揺れでは描き直さない(約 1.5 度)
        if (kotlin.math.abs(v - angle) < 0.026f) return
        at = android.os.SystemClock.uptimeMillis()
        angle = v
    }

    internal fun rest() { angle = BASE }
}

/**
 * 端末の傾きで縁の光を動かす。画面が前に出ている(点いている)間だけ、1 秒に 30 回まで。
 * 完全の段だけ(省電力・取り込み中は段が下がるので止まる)
 */
@Composable
fun GlassTilt(g: GlassState) {
    val active = g.lens && g.tilt && !g.still
    val ctx = LocalContext.current
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(active, owner) {
        if (!active) { GlassLight.rest(); return@DisposableEffect onDispose {} }
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val l = object : SensorEventListener {
            private var x = 0f
            private var y = 0.6f
            private var last = 0L
            override fun onSensorChanged(e: SensorEvent) {
                val now = android.os.SystemClock.uptimeMillis()
                if (now - last < 33) return
                last = now
                val g0 = SensorManager.GRAVITY_EARTH
                x += (e.values[0] / g0 - x) * 0.25f
                y += (e.values[1] / g0 - y) * 0.25f
                GlassLight.set(GlassMath.rimAngle(x, y))
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        fun start() { if (sensor != null) runCatching { sm?.registerListener(l, sensor, 33_333) } }
        fun stop() { runCatching { sm?.unregisterListener(l) } }
        val o = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_RESUME) start() else if (ev == Lifecycle.Event.ON_PAUSE) stop()
        }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o); stop() }
    }
}
