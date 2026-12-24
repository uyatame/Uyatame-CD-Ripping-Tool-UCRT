package com.uyatame.ucrt

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // カメラの切り欠きの横・タスクバーの場所まで中身を描く(バーを隠したときに、端に余白が残らないように)
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
        } else if (android.os.Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        }
        // 通知の許可は、起動するたびには求めない(最初の設定の案内で、何に使うかを説明してから求める)
        // 画面のいちばん上で戻るボタンを押したときは、いつも終了せずに裏へ回す(ホームボタンと同じ。Android 12 以降の標準と同じ動き)。
        // 再生しているかどうかで動きを変えない(押す前に結果が分かるように)。止めるのは、通知の × か 設定 > アプリを終了。
        // 画面の中の戻る操作は、あとから登録される画面側の処理が先に受け取る
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // ホーム画面として使っているときは、戻るボタンでは何もしない(ホームは、いちばん下の画面。閉じたり裏に回したりしない)
                if (HomeApps.isDefaultHome(this@MainActivity)) return
                // 初めてのときだけ、裏へ回したことと、止め方を知らせる
                val hints = getSharedPreferences("ui_hints", MODE_PRIVATE)
                if (!hints.getBoolean("backToBackground", false)) {
                    hints.edit().putBoolean("backToBackground", true).apply()
                    android.widget.Toast.makeText(this@MainActivity, S(R.string.back_hint), android.widget.Toast.LENGTH_LONG).show()
                }
                moveTaskToBack(true)
            }
        })
        // ホームボタンで起動された(UCRT がホーム画面のとき)ら、前の画面を戻さず、最初の画面(ライブラリのトップ)から
        // (記録: 起動の速さ。初期化にかかった時間と、最初の画面が出るまでの時間をログに残す)
        val created = android.os.SystemClock.elapsedRealtime()
        val model = vm
        val vmMs = android.os.SystemClock.elapsedRealtime() - created
        if (intent?.hasCategory(Intent.CATEGORY_HOME) == true) model.goHome()
        if (savedInstanceState == null) {
            android.view.Choreographer.getInstance().postFrameCallback {
                window.decorView.post {
                    val now = android.os.SystemClock.elapsedRealtime()
                    val proc = if (android.os.Build.VERSION.SDK_INT >= 24) now - android.os.Process.getStartElapsedRealtime() else -1L
                    model.log("startup: first frame ${now - created} ms after the screen was created (process ${proc} ms, init ${vmMs} ms)")
                }
            }
        }
        // 声の検索(「UCRT で ○○ を再生して」)で開かれたとき(画面を作り直したときは、もう再生しない)
        if (savedInstanceState == null) playFromSearch(intent)
        // 画面の状態を持つ object は、画面を作る前にここ(画面のスレッド)で作っておく。
        // 画面を組み立てている最中に、裏のスレッド(ジャケットの読み込みなど)で初めて作られると、
        // 組み立て中の画面からは「あとから作られた状態」になって読めず、アプリが落ちる(画面を操作する試験で見つかった)
        listOf<Any>(
            com.uyatame.ucrt.library.ArtLoader, RgCount, UpsampleJobs, com.uyatame.ucrt.aging.Aging,
            com.uyatame.ucrt.airplay.AirPlayBridge, com.uyatame.ucrt.airplay.AirPlaySendBridge,
            com.uyatame.ucrt.player.AudioEngine, com.uyatame.ucrt.player.DacKeepAlive, com.uyatame.ucrt.player.ExternalMedia,
            com.uyatame.ucrt.player.cast.CastManager, com.uyatame.ucrt.player.usb.UsbDac,
            LockScreen, LyricsIO, SettingsUi, MeterShow, SpectrumStyle, HomeDock, CalmInk,
        ).size
        setContent {
            // 解像度の低い端末(短い辺が 360dp 未満)では、画面全体を同じ割合で縮めて、並びが崩れないようにする(0.75 倍まで)。
            // 文字の大きさの設定は 1.3 倍までにする(大きすぎると、ボタンや曲名が収まらなくなるため)
            val d = androidx.compose.ui.platform.LocalDensity.current
            val conf = androidx.compose.ui.platform.LocalConfiguration.current
            val shortDp = minOf(conf.screenWidthDp, conf.screenHeightDp).coerceAtLeast(1)
            val scale = (shortDp / 360f).coerceIn(0.75f, 1f)
            val fixed = androidx.compose.ui.unit.Density(d.density * scale, d.fontScale.coerceIn(0.85f, 1.3f))
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides fixed,
                androidx.compose.ui.platform.LocalConfiguration provides scaledConfiguration(conf, scale),
            ) { App(vm) }
        }
    }

    /**
     * USB DAC の音量を音量ボタンで変えている間は、アプリの画面が出ていればアプリで受けて、アプリの音量表示を出す
     * (Android の音量パネルに任せると、キャストの音量の見た目になるため)。画面を消している間などは、今までどおり Android が受ける
     */
    // (lint が AndroidX の ComponentActivity の内部向けの印を、ふつうの onKeyDown/onKeyUp にも当ててしまうため。使っているのは Android の一般の仕組み)
    @android.annotation.SuppressLint("RestrictedApi")
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
        if (dacVolumeKey(keyCode)) {
            vm.player.volumeKey(keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP)
            vm.volumeHudAt = android.os.SystemClock.uptimeMillis()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    @android.annotation.SuppressLint("RestrictedApi")
    override fun onKeyUp(keyCode: Int, event: android.view.KeyEvent?): Boolean {
        if (dacVolumeKey(keyCode)) return true
        return super.onKeyUp(keyCode, event)
    }

    /** 音量ボタンで、今 USB DAC の音量を変えているか */
    private fun dacVolumeKey(keyCode: Int): Boolean =
        (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP || keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN) && vm.player.dacKeysRouted()

    /** 隠したナビゲーションバーは、ほかのアプリやダイアログから戻ると出てしまうことがあるので、かけ直す */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        val st = vm.settings.value
        if (hasFocus && (st.hideNavBar || st.hideStatusBar)) applyNavBar(this, window.decorView, st.hideNavBar, st.hideStatusBar)
    }

    override fun onResume() {
        super.onResume()
        vm.scan()
        vm.resumeTick++
        // ホーム画面にした・やめたときに、サイレントモードを合わせる
        vm.syncSilent()
        // カメラ・決済アプリなどに音を取られて止まっていたら、戻ってきたときに続きを再生する
        vm.player.resumeAfterInterruption()
        // 設定画面で「通知へのアクセス」を変えて戻ってきたときに反映する
        com.uyatame.ucrt.player.ExternalMedia.setEnabled(this, vm.settings.value.externalMedia)
    }

    override fun onStop() {
        super.onStop()
        // 選んだホーム画面のアイコンは、画面が裏に回ってから切り替える(表に出ている間だと閉じられることがある)
        if (!isChangingConfigurations) LauncherIcons.applyPending(this)
    }

    /** 声の検索(「UCRT で ○○ を再生して」)で開かれたとき */
    private fun playFromSearch(i: Intent?) {
        if (i?.action != android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) return
        vm.playFromSearch(i.getStringExtra(android.app.SearchManager.QUERY).orEmpty())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        vm.scan()
        // ホームボタンで開かれた(UCRT がホーム画面のとき)ら、最初の画面に戻る
        if (intent.hasCategory(Intent.CATEGORY_HOME)) vm.goHome()
        playFromSearch(intent)
    }
}

/** 画面全体を scale 倍に縮めているときの、画面の大きさ(dp)。縮めた分だけ、広く使える(元の値のままだと、二重に狭いとみなしてしまう) */
@androidx.compose.runtime.Composable
internal fun scaledConfiguration(conf: android.content.res.Configuration, scale: Float): android.content.res.Configuration =
    if (scale >= 1f) conf else androidx.compose.runtime.remember(conf, scale) {
        android.content.res.Configuration(conf).apply {
            screenWidthDp = (conf.screenWidthDp / scale).toInt()
            screenHeightDp = (conf.screenHeightDp / scale).toInt()
            smallestScreenWidthDp = (conf.smallestScreenWidthDp / scale).toInt()
        }
    }
