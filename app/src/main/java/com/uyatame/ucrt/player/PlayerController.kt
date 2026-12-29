package com.uyatame.ucrt.player

import android.content.BroadcastReceiver
import com.uyatame.ucrt.player.cast.CastManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.uyatame.ucrt.R
import com.uyatame.ucrt.S
import com.uyatame.ucrt.errorText
import com.uyatame.ucrt.usb.TocTrack
import com.uyatame.ucrt.usb.UsbScsiDrive
import com.uyatame.ucrt.player.usb.UsbDac
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.media.AudioFormat as AFormat

data class PlayItem(
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val uri: Uri? = null,
    val cdTrack: TocTrack? = null,
    val artKey: String? = null,
    val artTrackUri: String? = null,
    val artCoverUri: String? = null,
    /** 曲が入っているフォルダ(歌詞ファイルを探すのに使う) */
    val folderId: String? = null,
    /** CUE シートで分けた曲の、元のファイルの中での始まり(ミリ秒) */
    val startMs: Long = 0,
    /** CUE シートで分けた曲の終わり(0 ならファイルの終わりまで) */
    val endMs: Long = 0,
    /** 曲ごとのジャケットを使うとき、その曲に画像が無ければ代わりに読む曲(アルバムの最初の曲) */
    val artFallbackUri: String? = null,
    /** 再生リストの中で 1 曲ずつ区別するための番号(同じ曲を 2 回入れても別物として扱う) */
    val id: Long = PlayItem.nextId(),
    /** 聴き比べで音の大きさをそろえるために掛ける量(dB。0 = そのまま) */
    val trimDb: Float = 0f,
) {
    companion object {
        private val counter = java.util.concurrent.atomic.AtomicLong()
        fun nextId(): Long = counter.incrementAndGet()
    }
}

/**
 * ファイル(OS内蔵デコーダで PCM に変換)と CD(READ CD で読んだ PCM)の両方を、
 * AudioOutput(イコライザー / ビットパーフェクト)を通して再生する。
 */
class PlayerController(private val ctx: Context, scope: CoroutineScope) {
    var queue by mutableStateOf<List<PlayItem>>(emptyList())
        private set
    var index by mutableIntStateOf(-1)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    /** 0 = リピートなし, 1 = 全曲リピート, 2 = 1曲リピート */
    var repeatMode by mutableIntStateOf(0)
        private set
    var shuffle by mutableStateOf(false)
        private set
    private var original: List<PlayItem> = emptyList()
    /** このアプリを開いてから一度でも再生したか(前回の続きを読み込んだだけでは通知を出さない) */
    var started by mutableStateOf(false)
        private set
    /** スリープタイマーの終了時刻(SystemClock.elapsedRealtime。0 ならオフ) */
    var sleepAtMs by mutableLongStateOf(0L)
        private set
    /** 今の曲が終わったら止める */
    var stopAfterTrack by mutableStateOf(false)
        private set

    /** ロック画面・通知・Bluetooth機器からの操作用 */
    val session = MediaSession(ctx, "UCRT").apply {
        setCallback(object : MediaSession.Callback() {
            override fun onPlay() { interruptedAt = 0L; this@PlayerController.resume() }
            override fun onPause() { interruptedAt = 0L; this@PlayerController.pause() }
            override fun onSkipToNext() = this@PlayerController.next()
            override fun onSkipToPrevious() = this@PlayerController.prev()
            override fun onSeekTo(pos: Long) = this@PlayerController.seek(pos)
            override fun onStop() = this@PlayerController.stop()
            // Android Auto などで一覧から選んだ曲・声で探した曲(試験的。AutoService)
            override fun onPlayFromMediaId(mediaId: String?, extras: android.os.Bundle?) { mediaId?.let { id -> onPlayMediaId?.invoke(id) } }
            override fun onPlayFromSearch(query: String?, extras: android.os.Bundle?) { onPlaySearch?.invoke(query.orEmpty()) }
        })
    }

    /** Android Auto などで一覧から選んだもの(AutoService の ID)を再生する */
    @Volatile var onPlayMediaId: ((String) -> Unit)? = null
    /** 声などで探したものを再生する(空なら何か再生する) */
    @Volatile var onPlaySearch: ((String) -> Unit)? = null
    private var art: Bitmap? = null

    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            // USB DAC を直接使うときは、Android から DAC が消えたように見えるため無視する
            if (UsbDac.active || android.os.SystemClock.elapsedRealtime() < UsbDac.ignoreNoisyUntil) return
            pause()
        }
    }
    private var noisyRegistered = false

    val current: PlayItem? get() = queue.getOrNull(index)
    val isCd: Boolean get() = current?.cdTrack != null
    /** 再生中の曲が DSD か */
    val isDsd: Boolean get() = current?.uri?.let { isDsdUri(it) } == true

    private fun isDsdUri(uri0: Uri): Boolean {
        val uri = fileOf(uri0)
        val s = Uri.decode(uri.toString())
        if (com.uyatame.ucrt.player.dsd.DsdFile.isDsd(s)) return true
        // 拡張子が分かるなら、ファイル名の問い合わせはしない
        if (s.substringAfterLast('/').contains('.')) return false
        val name = runCatching { androidx.documentfile.provider.DocumentFile.fromSingleUri(ctx, uri)?.name }.getOrNull()
        return name != null && com.uyatame.ucrt.player.dsd.DsdFile.isDsd(name)
    }

    var onStateChanged: (() -> Unit)? = null
    /** 利用者に知らせたいこと(この端末では再生できない形式など)。メインスレッドから呼ぶ */
    var onNotice: ((String) -> Unit)? = null

    /** この端末では再生できない形式(理由を利用者に知らせる) */
    private class Unsupported(msg: String) : java.io.IOException(msg)

    /** 開く音声ファイル(CUE シートで分けた曲は、印を外した元のファイル) */
    private fun fileOf(u: Uri): Uri =
        if (com.uyatame.ucrt.library.Cue.isCue(u.toString())) Uri.parse(com.uyatame.ucrt.library.Cue.fileUri(u.toString())) else u

    private val main = Handler(Looper.getMainLooper())
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()
    private val am = androidx.core.content.ContextCompat.getSystemService(ctx, AudioManager::class.java)!!
    /**
     * ほかのアプリ(カメラ・決済アプリの音・通話など)に音を取られて止めたか(戻ってきたら続きを再生する)。
     * 一時的なとき(LOSS_TRANSIENT)は返してもらったら再開し、取られたまま(LOSS。カメラなど)のときは、
     * この画面に戻ってきたとき(resumeAfterInterruption)に 30 分以内なら再開する。自分で再生・停止したら忘れる
     */
    @Volatile private var interruptedAt = 0L

    /** 音を取られたあとに自動で再開するか(設定) */
    @Volatile var autoResume = true

    /** 自動で再開した時刻(短い間に何度も取られて・返されてを繰り返すときは、自動の再開をやめる) */
    private val autoResumes = ArrayDeque<Long>()

    private val focusListener = AudioManager.OnAudioFocusChangeListener { ch ->
        main.post {
            AudioEngine.log("focus: ${focusName(ch)} (playing=$isPlaying)")
            when (ch) {
                AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    if (isPlaying) {
                        pause()
                        interruptedAt = if (autoResume) android.os.SystemClock.elapsedRealtime() else 0L
                    }
                    othersHaveFocus(true)
                }
                AudioManager.AUDIOFOCUS_GAIN -> {
                    othersHaveFocus(false)
                    if (interruptedAt != 0L) {
                        interruptedAt = 0L
                        autoResumeNow()
                    }
                }
            }
        }
    }

    private fun focusName(ch: Int) = when (ch) {
        AudioManager.AUDIOFOCUS_GAIN -> "gain"
        AudioManager.AUDIOFOCUS_LOSS -> "loss"
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> "loss (transient)"
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> "loss (can duck)"
        else -> ch.toString()
    }

    /** 自動で再開する。1 分のうちに 3 回を超えるときは、何かが音を取り合っているので再開しない */
    private fun autoResumeNow() {
        if (!autoResume) return
        val now = android.os.SystemClock.elapsedRealtime()
        while (autoResumes.isNotEmpty() && now - autoResumes.first() > 60_000L) autoResumes.removeFirst()
        if (autoResumes.size >= 3) {
            AudioEngine.log("focus: resumed too often, not resuming automatically")
            return
        }
        autoResumes.addLast(now)
        AudioEngine.log("focus: resuming after an interruption")
        resume()
    }

    /** ほかのアプリに音を取られて止めたあと、アプリの画面に戻ってきたとき(MainActivity.onResume) */
    fun resumeAfterInterruption() {
        val t = interruptedAt
        if (t == 0L || isPlaying) return
        interruptedAt = 0L
        if (android.os.SystemClock.elapsedRealtime() - t < 30 * 60_000L) autoResumeNow()
    }
    /** 音声フォーカスの要求(Android 8.0 から。それより前は古い方法で要求する) */
    private val focus: Any? = if (android.os.Build.VERSION.SDK_INT >= 26) AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attrs)
        .setOnAudioFocusChangeListener(focusListener, main)
        .build() else null

    private var file: PlayStream? = null
    private var cd: CdStream? = null
    private var drive: UsbScsiDrive? = null
    private var leadOut = 0
    private var cdSpeedX = 4

    private var volProvider: android.media.VolumeProvider? = null

    /** ほかのアプリが音を鳴らしている(音声フォーカスを取られている)か */
    private var focusLost = false

    /**
     * ほかのアプリに音を取られている間は、音量キーを DAC の音量に使わない(ほかのアプリの音量のつもりで押したキーで、
     * DAC の音量が下がって 0 になり、UCRT に戻ると無音になっていたため)。UCRT が音を取り戻したら DAC の音量に戻す
     */
    private fun othersHaveFocus(lost: Boolean) {
        if (focusLost == lost) return
        focusLost = lost
        if (!casting) setVolumeRouting(UsbDac.active)
    }

    /**
     * 音量ボタンで USB DAC の音量を変えるか(設定)。オフなら、音量ボタンはいつも端末の音量
     * (DAC へ直接出している間は、端末の音量では音の大きさは変わらない)
     */
    @Volatile var dacVolumeKeys = true
        set(v) {
            if (field == v) return
            field = v
            main.post { if (!casting) setVolumeRouting(UsbDac.active) }
        }

    /** 今、音量ボタンを DAC の音量に使っているか(アプリの画面で音量ボタンを受けて、アプリの音量表示を出すため) */
    fun dacKeysRouted(): Boolean = volProvider != null && !casting

    /** アプリの画面で受けた音量ボタン: DAC の音量を設定の幅だけ上げる・下げる */
    fun volumeKey(up: Boolean) = adjustUsbVolume(if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER)

    /** USB DAC 直接出力中は、音量キーで DAC の音量を変える(ほかのアプリに音を取られている間・設定でオフのときは除く) */
    private fun setVolumeRouting(active: Boolean) {
        // DAC を閉じている間(一時停止のあとなど)も、直接出力を使う設定で DAC がつながっていれば、音量キーは DAC の音量(100 段階)にする
        // (端末の音量(15 段階)に切り替わると、次に鳴らしたときの音量と食い違うため)
        val dac = active || (AudioEngine.wantUsbDirect && runCatching { UsbDac.findDac() != null }.getOrDefault(false))
        if (dac && !focusLost && dacVolumeKeys) {
            val vp = object : android.media.VolumeProvider(android.media.VolumeProvider.VOLUME_CONTROL_ABSOLUTE, 100, UsbDac.volume()) {
                override fun onSetVolumeTo(volume: Int) { if (!usbVolumeLocked()) setUsbVolume(volume, true) }
                override fun onAdjustVolume(direction: Int) { adjustUsbVolume(direction) }
            }
            volProvider = vp
            runCatching { session.setPlaybackToRemote(vp) }
        } else {
            volProvider = null
            runCatching { session.setPlaybackToLocal(attrs) }
        }
    }

    /** 音量を変えられない DAC で DSD を再生することを、もう知らせたか(アプリを起動している間に 1 回だけ) */
    @Volatile private var dsdVolumeWarned = false

    private fun requestFocus() {
        val r = if (android.os.Build.VERSION.SDK_INT >= 26) am.requestAudioFocus(focus as AudioFocusRequest)
        else @Suppress("DEPRECATION") am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        if (r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) othersHaveFocus(false)
    }

    private fun abandonFocus() {
        if (android.os.Build.VERSION.SDK_INT >= 26) am.abandonAudioFocusRequest(focus as AudioFocusRequest)
        else @Suppress("DEPRECATION") am.abandonAudioFocus(focusListener)
    }

    // ---------------- Chromecast ----------------

    /** Chromecast / AirPlay のどちらかへ送っているか */
    val casting: Boolean get() = CastManager.active || com.uyatame.ucrt.airplay.AirPlaySendBridge.active

    /** AirPlay へ送っているか (Chromecast と同時には使わない前提で、付いている方へ振り分ける) */
    private val airCasting: Boolean
        get() = com.uyatame.ucrt.airplay.AirPlaySendBridge.active && CastManager.connected == null

    private fun loadCast(item: PlayItem, fromMs: Long, play: Boolean) {
        if (airCasting) com.uyatame.ucrt.airplay.AirPlaySendBridge.load(item, fromMs, play)
        else CastManager.load(ctx, item, fromMs, play)
    }

    private fun stopCastMedia() {
        if (airCasting) com.uyatame.ucrt.airplay.AirPlaySendBridge.stopMedia()
        else CastManager.stopMedia()
    }

    private fun pauseCast() {
        if (airCasting) com.uyatame.ucrt.airplay.AirPlaySendBridge.pause()
        else CastManager.pause()
    }

    /** AirPlay につないだ・切れたとき: 今の曲を、つないだ先(または端末)で同じ位置から続ける */
    fun onAirPlayConnectionChanged(on: Boolean, resumeLocal: Boolean = false) {
        val pos = positionMs
        val play = isPlaying
        // 切ったときはふつう一時停止(いきなり端末から鳴らないように)。新しいイヤホンなどへ移ったときは続けて鳴らす
        if (current != null) startCurrent(pos, if (on) play else (resumeLocal && play))
    }

    private fun initCast() {
        CastManager.onFinished = { if (casting && current != null) next(auto = true) }
        CastManager.onConnectionChanged = { on -> castChanged(on) }
        CastManager.onError = { reason ->
            onNotice?.invoke(
                when (reason) {
                    "cd" -> S(R.string.cast_unsupported_cd)
                    "dsd" -> S(R.string.cast_unsupported_dsd)
                    "cue", "format" -> S(R.string.cast_unsupported_format)
                    "connect", "timeout" -> S(R.string.cast_connect_failed)
                    else -> S(R.string.cast_load_failed)
                },
            )
            if (casting && isPlaying) {
                isPlaying = false
                changed()
            }
        }
    }

    /** Chromecast につないだ・切れたとき: 今の曲を、つないだ先(または端末)で同じ位置から続ける */
    private fun castChanged(on: Boolean) {
        val pos = positionMs
        val play = isPlaying
        if (on) {
            setCastVolumeRouting(true)
            if (current != null) startCurrent(pos, play)
        } else {
            setCastVolumeRouting(false)
            // 端末に戻ったら、一時停止した状態で同じ位置に戻す
            if (current != null) startCurrent(pos, false)
        }
    }

    /** Chromecast につないでいる間は、音量キーで Chromecast の音量を変える */
    private fun setCastVolumeRouting(on: Boolean) {
        if (!on) {
            setVolumeRouting(UsbDac.active)
            return
        }
        val vp = object : android.media.VolumeProvider(
            android.media.VolumeProvider.VOLUME_CONTROL_ABSOLUTE, 100, (CastManager.volume * 100).toInt(),
        ) {
            override fun onSetVolumeTo(volume: Int) {
                CastManager.changeVolume(volume / 100f)
                currentVolume = volume.coerceIn(0, 100)
            }
            override fun onAdjustVolume(direction: Int) {
                val v = when (direction) {
                    AudioManager.ADJUST_RAISE -> currentVolume + 5
                    AudioManager.ADJUST_LOWER -> currentVolume - 5
                    AudioManager.ADJUST_MUTE -> 0
                    else -> return
                }.coerceIn(0, 100)
                CastManager.changeVolume(v / 100f)
                currentVolume = v
            }
        }
        runCatching { session.setPlaybackToRemote(vp) }
    }

    /** ミュートする前の DAC の音量(ミュート中でなければ -1) */
    private var mutedFrom = -1

    /**
     * 音量ボタン・システムの音量パネルからの合図で DAC の音量を変える。
     * 合図には上げる・下げるのほかにミュート関係の値(100 や 101)もあるので、種類ごとに扱う
     * (以前は値をそのまま 4 倍して足していたため、ミュートの切り替えで最大音量になっていた)
     */
    /** 本体の音量ボタンで USB DAC の音量を変える幅(設定。1・2・4) */
    @Volatile var usbVolumeStep = 4

    private fun adjustUsbVolume(direction: Int) {
        if (direction != AudioManager.ADJUST_SAME && usbVolumeLocked()) return
        val cur = UsbDac.volume()
        when (direction) {
            // (0〜100 に収める。下げてマイナスになると「自動」と見なされ、ソフトウェア音量の DAC では最大になっていた)
            AudioManager.ADJUST_RAISE -> { mutedFrom = -1; setUsbVolume((cur + usbVolumeStep).coerceIn(0, 100), true) }
            AudioManager.ADJUST_LOWER -> { mutedFrom = -1; setUsbVolume((cur - usbVolumeStep).coerceIn(0, 100), true) }
            AudioManager.ADJUST_MUTE -> mute(cur)
            AudioManager.ADJUST_UNMUTE -> unmute()
            AudioManager.ADJUST_TOGGLE_MUTE -> if (mutedFrom >= 0) unmute() else mute(cur)
            else -> {} // ADJUST_SAME など: 変えない
        }
    }

    private fun mute(cur: Int) {
        if (mutedFrom < 0 && cur > 0) mutedFrom = cur
        setUsbVolume(0, true)
    }

    /** ミュートする前の音量に戻す(ミュートしていなければ何もしない) */
    private fun unmute() {
        val v = mutedFrom
        mutedFrom = -1
        if (v > 0 && UsbDac.volume() == 0) setUsbVolume(v, true)
    }

    /** 最後に「DSD では音量を変えられない」と知らせた時刻(続けて押したときに何度も出さない) */
    private var volumeLockedNoticeAt = 0L

    /**
     * 今は DAC の音量を変えられない(ネイティブ DSD・DoP で、DAC が USB の音量に対応していない)なら、変えずに知らせて true。
     * 変えても DSD の音は変わらず、気づかないまま 0 まで下がって PCM の曲で無音になっていたため
     */
    fun usbVolumeLocked(): Boolean {
        if (!UsbDac.volumeFixed) return false
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - volumeLockedNoticeAt > 3000) {
            volumeLockedNoticeAt = now
            AudioEngine.log("usb dac: volume change ignored (native DSD / DoP without USB volume control)")
            main.post { onNotice?.invoke(S(R.string.usb_dsd_volume_fixed)) }
        }
        volProvider?.currentVolume = UsbDac.volume()
        return true
    }

    /** DAC の音量(0〜100)を変える。fromKeys なら設定にも保存する */
    fun setUsbVolume(v: Int, fromKeys: Boolean = false) {
        // -1 は自動(DAC に合わせた初期値)
        val x = if (v < 0) -1 else v.coerceIn(0, 100)
        UsbDac.setVolume(x)
        volProvider?.currentVolume = UsbDac.volume()
        if (fromKeys) {
            UsbDac.rememberVolume(x)
            AudioEngine.log("usb dac: volume ${UsbDac.volume()} (keys)")
            AudioEngine.onUsbVolume?.invoke(x)
        }
    }

    init {
        UsbDac.init(ctx)
        UsbDac.onChanged = { main.post { if ((AudioEngine.wantUsbDirect || com.uyatame.ucrt.player.dsd.FiioDsd.active) && current != null) reloadOutput() } }
        UsbDac.onDetached = {
            main.post {
                if (current != null) {
                    pause()
                    reloadOutput()
                }
            }
        }
        UsbDac.onActiveChanged = { a -> setVolumeRouting(a) }
        // USB の転送の取りこぼしが続いたら知らせて、周波数を下げたなら出力を作り直す
        UsbDac.onReturnTrouble = { msg -> main.post { onNotice?.invoke(msg) } }
        UsbDac.onTransferTrouble = { msg, lowered ->
            onNotice?.invoke(msg)
            if (lowered && AudioEngine.wantUsbDirect && current != null) reloadOutput()
        }
        initCast()
        scope.launch {
            while (true) {
                // 止めている間は位置が進まないので、確かめる間隔を空ける(スリープタイマーは 1 秒ごとに見れば十分)
                delay(if (isPlaying || casting) 250 else 1000)
                val c = cd
                val f = file
                if (casting) {
                    if (current != null) positionMs = (if (airCasting) com.uyatame.ucrt.airplay.AirPlaySendBridge.positionMs() else CastManager.positionMs()).coerceIn(0L, durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
                } else if (c != null) {
                    applySwitches(c, c.seg, c.head())
                    if (cd === c) positionMs = c.positionMs()
                } else if (f != null) {
                    f.seg?.let { applySwitches(f, it, f.head()) }
                    if (file === f) positionMs = f.positionMs()
                }
                // AirPlay で受けている間は、送信元が知らせる曲の長さと位置を見せる(受けた音の量では曲の区切りが分からないため)
                if (airplayRx && !casting) {
                    val ap = com.uyatame.ucrt.airplay.AirPlayBridge
                    val pos = ap.progressPositionMs(isPlaying)
                    val dur = ap.progressDurationMs
                    if (pos >= 0 && dur > 0) {
                        if (durationMs != dur) durationMs = dur
                        positionMs = pos
                    } else if (durationMs != 0L) {
                        durationMs = 0
                        positionMs = 0
                    }
                }
                val sl = sleepAtMs
                val nowMs = android.os.SystemClock.elapsedRealtime()
                // フェードアウト: 止める 1 秒前(書きためた分が鳴り終わるまで)に 0 になるように
                AudioEngine.fadeEndAt = when {
                    !sleepFade || !isPlaying || casting -> 0L
                    sl > 0 -> sl - 1000L
                    stopAfterTrack && durationMs > 0 -> nowMs + (durationMs - positionMs).coerceAtLeast(0L) - 1000L
                    else -> 0L
                }.let { if (it == 0L) 0L else it.coerceAtLeast(1L) }
                if (sl > 0 && nowMs >= sl) {
                    sleepAtMs = 0L
                    pause()
                    AudioEngine.fadeEndAt = 0L
                }
            }
        }
    }

    fun playFiles(items: List<PlayItem>, start: Int) {
        if (items.isEmpty()) return
        halt()
        drive = null
        setQueue(items, start.coerceIn(0, items.lastIndex))
        startCurrent(0, true)
    }

    private fun setQueue(items: List<PlayItem>, start: Int) {
        original = items
        if (shuffle) {
            val first = items[start]
            queue = listOf(first) + (items - first).shuffled()
            index = 0
        } else {
            queue = items
            index = start
        }
    }

    /** 再生中の曲の表示情報だけを差し替える (AirPlay のメタデータ表示などに使う) */
    fun updateCurrentMetadata(title: String, artist: String, album: String) {
        val cur = current ?: return
        if (index !in queue.indices) return
        val replaced = cur.copy(
            title = title.ifEmpty { cur.title },
            artist = artist,
            album = album,
        )
        queue = queue.toMutableList().also { it[index] = replaced }
        original = original.map { if (it.id == cur.id) replaced else it }
        changed()
    }

    /** 再生中の曲のジャケットだけを差し替える (AirPlay のカバー画像などに使う) */
    fun updateCurrentArt(artKey: String, artCoverUri: String) {
        val cur = current ?: return
        if (index !in queue.indices) return
        val replaced = cur.copy(artKey = artKey, artCoverUri = artCoverUri)
        queue = queue.toMutableList().also { it[index] = replaced }
        original = original.map { if (it.id == cur.id) replaced else it }
        changed()
    }

    /** 前回の再生状態を読み込む(再生はしない。再生ボタンで続きから始まる) */
    fun restore(items: List<PlayItem>, start: Int, posMs: Long, shuffleOn: Boolean, repeat: Int, originalOrder: List<PlayItem> = items) {
        if (items.isEmpty() || current != null) return
        halt()
        drive = null
        queue = items
        original = if (shuffleOn) originalOrder else items
        shuffle = shuffleOn
        repeatMode = repeat.coerceIn(0, 2)
        index = start.coerceIn(0, items.lastIndex)
        val d = items[index].durationMs
        durationMs = d
        positionMs = if (d > 0) posMs.coerceIn(0L, d) else posMs.coerceAtLeast(0L)
        isPlaying = false
        changed()
    }

    /** 再生リストが無いときに、保存しておいたリピート・シャッフルの設定を戻す(次に再生するときに使う) */
    fun restoreModes(repeat: Int, shuffleOn: Boolean) {
        if (current != null) return
        repeatMode = repeat.coerceIn(0, 2)
        shuffle = shuffleOn
        publish()
    }

    /** 今の曲の次に入れる */
    fun playNext(items: List<PlayItem>) {
        if (items.isEmpty()) return
        syncSwitches()
        val cur = current
        if (cur == null) { playFiles(items, 0); return }
        queue = queue.toMutableList().apply { addAll(index + 1, items) }
        original = if (shuffle) {
            val o = original.toMutableList()
            val ci = o.indexOfFirst { it.id == cur.id }.let { if (it < 0) o.lastIndex else it }
            o.addAll(ci + 1, items)
            o
        } else queue
        changed()
        rejoinIfStale()
    }

    /** 再生リストの最後に入れる */
    fun addToQueue(items: List<PlayItem>) {
        if (items.isEmpty()) return
        if (current == null) { playFiles(items, 0); return }
        syncSwitches()
        queue = queue + items
        original = if (shuffle) original + items else queue
        changed()
        rejoinIfStale()
    }

    /** 再生リストから 1 曲外す */
    fun removeAt(i: Int) {
        if (i !in queue.indices) return
        if (queue.size == 1) { stop(); return }
        syncSwitches()
        val gone = queue[i]
        val q = queue.toMutableList().apply { removeAt(i) }
        original = if (shuffle) original.filter { it.id != gone.id } else q
        when {
            i < index -> { queue = q; index-- }
            i > index -> queue = q
            else -> {
                // 再生中の曲を外したら、次の曲へ(最後の曲なら 1 つ前へ)
                val play = isPlaying
                queue = q
                index = index.coerceAtMost(q.lastIndex)
                startCurrent(0, play)
                return
            }
        }
        changed()
        rejoinIfStale()
    }

    /**
     * 外した曲を元の位置に戻す(「元に戻す」)。今の曲は変えない(ギャップレスで次の曲を先に読んでいても、rejoinIfStale で合わせる)。
     * origAt: シャッフル前の並びでの位置。同じ曲がもう入っていれば何もしない
     */
    fun insertAt(i: Int, item: PlayItem, origAt: Int) {
        if (queue.any { it.id == item.id }) return
        val cur = current ?: run { playFiles(listOf(item), 0); return }
        syncSwitches()
        val at = i.coerceIn(0, queue.size)
        val q = queue.toMutableList().apply { add(at, item) }
        queue = q
        index = q.indexOfFirst { it.id == cur.id }.coerceAtLeast(0)
        original = if (shuffle) original.toMutableList().apply { add(origAt.coerceIn(0, size), item) } else q
        changed()
        rejoinIfStale()
    }

    /** 再生リストの並べ替え */
    fun move(from: Int, to: Int) {
        if (from !in queue.indices || to !in queue.indices || from == to) return
        syncSwitches()
        val cur = current
        val q = queue.toMutableList()
        q.add(to, q.removeAt(from))
        queue = q
        if (cur != null) index = q.indexOfFirst { it.id == cur.id }.coerceAtLeast(0)
        if (!shuffle) original = q
        changed()
        rejoinIfStale()
    }

    /**
     * 今の曲を、同じ曲の別の版に差し替える(聴き比べ)。位置と、再生・一時停止はそのまま。
     * 再生リストの中の番号(id)も引き継ぐ(再生回数を 2 回数えないように)。差し替えられなければ false
     */
    fun swapCurrent(item: PlayItem): Boolean {
        val cur = current ?: return false
        if (cur.cdTrack != null || airplayRx) return false
        syncSwitches()
        val now = current ?: return false
        // (差し替えようとした間に、次の曲へ移っていたら何もしない)
        if (now.id != cur.id) return false
        val n = item.copy(id = cur.id)
        queue = queue.map { if (it.id == cur.id) n else it }
        original = original.map { if (it.id == cur.id) n else it }
        startCurrent(positionMs.coerceIn(0L, (n.durationMs - 500).coerceAtLeast(0L)), isPlaying)
        return true
    }

    /** 聴き比べで掛けた音量の補正を、今の曲以外から外す */
    fun clearTrims() {
        val id = current?.id
        fun f(l: List<PlayItem>) = if (l.none { it.trimDb != 0f && it.id != id }) l else l.map { if (it.id != id && it.trimDb != 0f) it.copy(trimDb = 0f) else it }
        queue = f(queue)
        original = f(original)
    }

    /** 再生リストの i 番目から再生する */
    fun jumpTo(i: Int) {
        if (i !in queue.indices) return
        index = i
        startCurrent(0, true)
    }

    /** 今の曲より後ろをすべて外す */
    fun clearUpcoming() {
        syncSwitches()
        if (index < 0 || index >= queue.lastIndex) return
        val keep = queue.subList(0, index + 1).toList()
        val dropped = queue.subList(index + 1, queue.size).map { it.id }.toHashSet()
        queue = keep
        original = if (shuffle) original.filter { it.id !in dropped } else keep
        changed()
        rejoinIfStale()
    }

    // ---------------- ギャップレス再生 ----------------

    /** ギャップレス再生(同じ形式の曲が続くときは、出力を閉じずにそのままつなぐ) */
    @Volatile var gapless = true
    /** クロスフェードの長さ(ミリ秒。0 = しない) */
    @Volatile var crossfadeMs = 0L
    /** スリープタイマーで止めるとき、少しずつ音を小さくする */
    @Volatile var sleepFade = true
    /** 同じアルバムの曲が続くときは、クロスフェードせずにそのままつなぐ */
    @Volatile var crossfadeKeepAlbum = true

    // 再生スレッドから読むための写し(Compose の状態はメインスレッドで書き換える)
    @Volatile private var snapQueue: List<PlayItem> = emptyList()
    @Volatile private var snapRepeat = 0
    @Volatile private var snapStopAfter = false

    private fun snapshot() {
        snapQueue = queue
        snapRepeat = repeatMode
        snapStopAfter = stopAfterTrack
    }

    /** 曲 id の次にギャップレスでつなげる曲(つなげられなければ null)。再生スレッドから呼ぶ */
    private fun gaplessAfter(id: Long, cdMode: Boolean): PlayItem? {
        if ((!gapless && crossfadeMs <= 0L) || snapStopAfter || snapRepeat == 2) return null
        val q = snapQueue
        val i = q.indexOfFirst { it.id == id }
        if (i < 0) return null
        val n = when {
            i < q.lastIndex -> q[i + 1]
            snapRepeat == 1 && q.size > 1 -> q[0]
            else -> null
        } ?: return null
        if (cdMode) return n.takeIf { it.cdTrack != null }
        val u = n.uri ?: return null
        if (n.cdTrack != null || isDsdUri(u)) return null
        return n
    }

    /**
     * 生の音(AirPlay 受信など)を出力にためる上限(ミリ秒)。受け取る側でもためているので、出力側は短くてよいが、
     * 短すぎると出力(Android の出力など)が鳴り始められず、待ってばかりになるので 0.2 秒にする(以前は 0.15 秒)
     */
    private val LIVE_AHEAD_MS = 200L
    /** 生の音で、出力が鳴り進むのを 1 回に待つ上限(ミリ秒)。これを超えたら待たずに書く(出力が止まっていても固まらないように) */
    private val LIVE_WAIT_MAX_MS = 300
    /** 生の音で、出力が鳴り進まずに待ち切った回数(ログ用) */
    @Volatile private var liveWaitTimeouts = 0

    /** 同じアルバムの曲が続くか(アルバム名とアーティストが同じ。ライブ盤などの曲間をクロスフェードで崩さないため) */
    private fun sameAlbum(a: PlayItem, b: PlayItem): Boolean =
        a.album.isNotBlank() && a.album == b.album && a.artist == b.artist

    /** 出力が切り替わり位置まで進んだら、画面の曲を次の曲にする */
    private fun applySwitches(owner: Any, seg: Segments, head: Long) {
        while (true) {
            val sw = seg.pending.peek() ?: break
            if (head < sw.frame) break
            seg.pending.poll()
            seg.startFrame = sw.frame
            seg.baseMs = sw.baseMs
            if (owner !== file && owner !== cd) continue
            val i = queue.indexOfFirst { it.id == sw.item.id }
            if (i >= 0) index = i
            durationMs = if (sw.durationMs > 0) sw.durationMs else sw.item.durationMs
            positionMs = sw.baseMs
            changed()
        }
    }

    /** 曲の切り替わりを今すぐ画面に反映する(操作の前に、今どの曲が鳴っているかを正しくするため) */
    private fun syncSwitches() {
        val c = cd
        val f = file
        if (c != null) {
            applySwitches(c, c.seg, c.head())
            positionMs = c.positionMs()
        } else if (f != null) {
            val sg = f.seg ?: return
            applySwitches(f, sg, f.head())
            positionMs = f.positionMs()
        }
    }

    /**
     * 次の曲をもうつないでしまった後で、再生リストや設定が変わり、
     * つないだ曲が「本当の次の曲」でなくなったら、今の位置から出力を作り直す。
     */
    private fun rejoinIfStale() {
        val sg = cd?.seg ?: file?.seg ?: return
        val sw = sg.pending.peek() ?: return
        val nextId = queue.getOrNull(index + 1)?.id
            ?: if (repeatMode == 1 && queue.size > 1) queue[0].id else null
        if (sw.item.id != nextId || repeatMode == 2 || stopAfterTrack || (!gapless && crossfadeMs <= 0L)) {
            startCurrent(positionMs, isPlaying)
        }
    }

    /** ほかの機能が出力を使っているか(エージングの音など)。true の間は鳴らさない */
    @Volatile var externalBusy: (() -> Boolean)? = null
    /** 鳴らせなかったときに出す文言 */
    @Volatile var externalBusyNotice: (() -> String)? = null

    /**
     * ほかの機能(エージングの音など)が鳴らす前に、出力を譲る。再生リストと位置は残すので、あとで再生ボタンを押せば続きから鳴る。
     * releaseOutput と違い、USB DAC は Android に返さない(譲った先が、そのまま USB DAC で鳴らすため)
     */
    fun yieldOutput() {
        if (casting) pauseCast()
        syncSwitches()
        halt()
        isPlaying = false
        changed()
    }

    /** 手放した出力のスレッドが終わるのを待つ(呼んだスレッドで待つ。長くても 2 秒) */
    fun awaitOutputReleased() = awaitRetired()

    /** リピート・シャッフルをこの値にする(ほかの機能から) */
    fun setModes(repeat: Int, shuffleOn: Boolean) {
        if (shuffle != shuffleOn) toggleShuffle()
        if (repeatMode != repeat) {
            syncSwitches()
            repeatMode = repeat.coerceIn(0, 2)
            snapshot()
            publish()
            rejoinIfStale()
        }
    }

    /** スリープタイマー(分。0 で解除) */
    fun setSleep(minutes: Int) {
        AudioEngine.fadeEndAt = 0L
        sleepAtMs = if (minutes > 0) android.os.SystemClock.elapsedRealtime() + minutes * 60_000L else 0L
        stopAfterTrack = false
        snapshot()
    }

    fun stopAtTrackEnd(on: Boolean) {
        AudioEngine.fadeEndAt = 0L
        syncSwitches()
        stopAfterTrack = on
        snapshot()
        if (on) sleepAtMs = 0L
        rejoinIfStale()
    }

    /** 保存用: シャッフル前の並び(シャッフルしていなければ今の並び) */
    val originalOrder: List<PlayItem> get() = original

    fun cycleRepeat() {
        syncSwitches()
        repeatMode = (repeatMode + 1) % 3
        publish()
        rejoinIfStale()
    }

    fun toggleShuffle() {
        syncSwitches()
        val cur = current
        shuffle = !shuffle
        if (cur != null && original.isNotEmpty()) {
            if (shuffle) {
                queue = listOf(cur) + (original - cur).shuffled()
                index = 0
            } else {
                queue = original
                index = original.indexOf(cur).coerceAtLeast(0)
            }
        }
        publish()
        rejoinIfStale()
    }

    /** ジャケット画像(通知・ロック画面用) */
    fun setArt(b: Bitmap?) {
        art = b
        publish()
    }

    private val stateGate = com.uyatame.ucrt.player.PlaybackStateGate()

    /** 最後にメディアセッションへ渡した曲の情報(同じなら、ジャケットの画像ごと送り直さない) */
    private var lastMeta: List<Any?>? = null

    private fun publish() {
        snapshot()
        val cur = current
        if (cur == null) {
            lastMeta = null
            stateGate.reset()
            runCatching { session.isActive = false }
            return
        }
        val actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP or
            PlaybackState.ACTION_PLAY_FROM_MEDIA_ID or PlaybackState.ACTION_PLAY_FROM_SEARCH
        // 再生・一時停止も位置も前回の続きのままなら送らない(再生リストの編集などのたびに、Bluetooth の機器や車へ同じ知らせを送らないように)
        if (stateGate.changed(cur.id, isPlaying, positionMs)) {
            session.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(actions)
                    .setState(
                        if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                        positionMs, if (isPlaying) 1f else 0f,
                    )
                    .build(),
            )
        }
        // 曲の情報(と、1 MB 近くあるジャケットの画像)は、変わったときだけ送る。再生・一時停止や再生リストの編集のたびには送らない
        val meta = listOf(cur.id, cur.title, cur.artist, cur.album, durationMs, art)
        if (meta != lastMeta) {
            lastMeta = meta
            val mb = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, cur.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, cur.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, cur.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs)
            art?.let { mb.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
            session.setMetadata(mb.build())
        }
        runCatching { session.isActive = true }
    }

    private fun changed() {
        if (isPlaying && !noisyRegistered) {
            runCatching {
                androidx.core.content.ContextCompat.registerReceiver(
                    ctx, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                    androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
                )
            }
            noisyRegistered = true
        } else if (!isPlaying && noisyRegistered) {
            runCatching { ctx.unregisterReceiver(noisy) }
            noisyRegistered = false
        }
        publish()
        onStateChanged?.invoke()
    }

    fun playCd(d: UsbScsiDrive, lo: Int, items: List<PlayItem>, start: Int, speedX: Int) {
        if (items.isEmpty()) return
        halt()
        drive = d
        leadOut = lo
        cdSpeedX = speedX.coerceIn(1, 52)
        setQueue(items, start.coerceIn(0, items.lastIndex))
        startCurrent(0, true)
    }

    /**
     * 曲を頭から鳴らし始めた回数(1 曲リピートで同じ曲を繰り返したときも増える)。
     * 再生履歴・再生回数を、繰り返した分も数えるために使う(シーク・一時停止からの再開では増えない)
     */
    var playSerial = 0L
        private set

    private fun startCurrent(fromMs: Long, play: Boolean) {
        val item = current ?: return
        if (play) interruptedAt = 0L
        if (fromMs == 0L && play) playSerial++
        // ほかの機能(エージングの音)が出力を使っている間は、出力を作らない(止めたままの開始でも。USB DAC を取り合わないように)。
        // 鳴らそうとしたときだけ知らせる。終わったあと再生ボタンを押せば、ここから作り直す
        if (externalBusy?.invoke() == true) {
            halt()
            isPlaying = false
            positionMs = fromMs
            durationMs = item.durationMs
            if (play) externalBusyNotice?.let { onNotice?.invoke(it()) }
            changed()
            return
        }
        halt()
        if (casting) {
            // Chromecast で再生中: 曲を読み込ませるだけ(この端末からは音を出さない)
            durationMs = item.durationMs
            positionMs = fromMs
            if (item.cdTrack != null) {
                onNotice?.invoke(S(R.string.cast_unsupported_cd))
                stopCastMedia()
                isPlaying = false
            } else {
                isPlaying = play
                if (play) started = true
                loadCast(item, fromMs, play)
            }
            changed()
            return
        }
        if (play) requestFocus()
        durationMs = item.durationMs
        positionMs = fromMs
        isPlaying = play
        if (play) started = true
        // USB DAC を解放している間は、止めたまま曲を移るだけなら出力を作らない(再生を始めたら解放をやめる)
        if (play) outputReleased = false
        else if (outputReleased) {
            changed()
            return
        }
        val t = item.cdTrack
        val d = drive
        if (t != null && d != null) {
            val c = CdStream(d, item, t, (fromMs * 75 / 1000).toInt(), !play)
            cd = c
            c.start()
        } else if (item.uri != null) {
            startFile(item, item.uri, fromMs)
        } else {
            isPlaying = false
        }
        changed()
    }

    private fun startFile(item: PlayItem, uri: Uri, fromMs: Long) {
        val f: PlayStream = if (isDsdUri(uri)) DsdStream(uri, fromMs, !isPlaying)
        else FileStream(item, fromMs, !isPlaying)
        file = f
        f.start()
    }

    /**
     * PCM の曲(ファイル・CD)の出力を開く。
     * DAR の DSD 変換がオンで、USB DAC へ DSD で送れるならその出力、そうでなければ通常の出力(PCM アップサンプリングを含む)。
     * 再生スレッドから呼ぶ
     */
    private fun openOutput(rate: Int, channels: Int, bits: Int, rg: RgInfo? = null): PcmOut {
        awaitRetired()
        if ((AudioEngine.wantUsbDirect || (com.uyatame.ucrt.player.dsd.FiioDsd.ready && AudioEngine.speed == 1f)) && AudioEngine.darMode == 2 && channels in 1..2) {
            com.uyatame.ucrt.player.dar.DsdConvertOutput.open(ctx, attrs, rate, channels, rg)?.let { return it }
            AudioEngine.log("dar: DSD conversion not available for ${AudioEngine.khz(rate)}, playing as PCM")
        }
        // DAR 付きで出力を作れなければ(古い Android が高い周波数を受け付けないなど)、曲を飛ばさずに DAR なしで鳴らす
        return try {
            AudioOutput(ctx, attrs, rate, channels, bits, dar = true, rg = rg)
        } catch (e: Exception) {
            if (AudioEngine.darMode != 1 || AudioEngine.wantUsbDirect) throw e
            AudioEngine.log("dar: cannot open the output (${e.javaClass.simpleName}: ${e.message}); playing without DAR")
            AudioOutput(ctx, attrs, rate, channels, bits, rg = rg)
        }
    }

    /** 曲の ReplayGain の値(使わない設定なら読まない) */
    private fun rgOf(item: PlayItem): RgInfo? {
        val base = rgTags(item)
        if (item.trimDb == 0f) return base
        return (base ?: RgInfo()).copy(trim = Math.pow(10.0, item.trimDb / 20.0).toFloat())
    }

    /** 設定の ReplayGain で、その曲に掛かる量(dB。使わない設定・値の無い曲は 0) */
    fun gainShiftDb(item: PlayItem): Float = (20.0 * Math.log10(ReplayGain.linear(rgTags(item)).toDouble().coerceAtLeast(1e-6))).toFloat()

    private fun rgTags(item: PlayItem): RgInfo? {
        if (ReplayGain.mode == 0) return null
        val u = item.uri ?: return null
        // 曲に書かれた値を優先し、無ければアプリで解析した値を使う
        return (ReplayGain.read(ctx, u) ?: RgStore.get(u.toString())?.also { AudioEngine.log("replaygain: using analyzed values") }).also { r ->
            AudioEngine.log("replaygain: ${r?.let { "track ${it.trackGain} dB (peak ${it.trackPeak}), album ${it.albumGain} dB (peak ${it.albumPeak})" } ?: "no tags (${ReplayGain.lastNote})"}")
        }
    }

    private var failAt = 0L
    private var failCount = 0

    /**
     * 出力に書き込めなくなったとき(音声サーバーの再起動など)、今の位置から出力を作り直す。
     * 短い間に何度も失敗するときは、作り直しを繰り返さずに一時停止する
     */
    private fun recoverOutput() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - failAt > 10_000) failCount = 0
        failAt = now
        if (++failCount <= 3) reloadOutput() else pause()
    }

    /** 音響設定(ビットパーフェクトの切り替えなど)を反映するため、今の位置から再生し直す */
    /**
     * USB DAC などの出力を手放した(「USB DAC を解放」)。再生を始めるまでは、設定の変更や曲の移動があっても出力を作らない
     * (作ると、また USB DAC を使い始めて、ほかのアプリの音が出なくなるため)
     */
    @Volatile var outputReleased = false
        private set

    /** 一時停止して出力を閉じ、USB DAC を Android に返す(曲・位置・再生リストはそのまま。再生を始めればまた使う) */
    fun releaseOutput() {
        if (isPlaying) pause()
        syncSwitches()
        halt()
        outputReleased = true
        runCatching { abandonFocus() }
        AudioEngine.release(am, attrs)
        changed()
    }

    fun reloadOutput() {
        if (current == null) {
            AudioEngine.releaseUnused(am, attrs)
            return
        }
        if (outputReleased && !isPlaying) return
        AudioEngine.releaseUnused(am, attrs)
        syncSwitches()
        startCurrent(positionMs, isPlaying)
    }

    fun toggle() { interruptedAt = 0L; if (isPlaying) pause() else resume() }

    /** AirPlay で受けている音を鳴らしているか(ボタンを送信元の操作にする) */
    private val airplayRx: Boolean get() = current?.uri?.scheme == "ucrt-airplay"

    fun pause() {
        // (利用者が止めたら、ほかのアプリに取られた音を取り戻しても再開しない。取られて止めたときは、呼んだ側がこのあとで覚える)
        interruptedAt = 0L
        if (!isPlaying) return
        // AirPlay 受信中: 送信元(iPhone など)も一時停止する(止めないと、送られ続けた音がたまって遅れる)
        if (airplayRx) com.uyatame.ucrt.airplay.AirPlayBridge.remote("pause")
        if (casting) {
            pauseCast()
            isPlaying = false
            changed()
            return
        }
        syncSwitches()
        file?.pauseAudio()
        cd?.pauseAudio()
        isPlaying = false
        changed()
    }

    fun resume() {
        val item = current ?: return
        if (airplayRx) com.uyatame.ucrt.airplay.AirPlayBridge.remote("play")
        if (casting) {
            if (airCasting) {
                if (com.uyatame.ucrt.airplay.AirPlaySendBridge.isLoaded(item.id)) {
                    com.uyatame.ucrt.airplay.AirPlaySendBridge.play()
                    isPlaying = true
                    changed()
                } else startCurrent(positionMs, true)
            } else if (CastManager.isLoaded(item.id)) {
                CastManager.play()
                isPlaying = true
                changed()
            } else startCurrent(positionMs, true)
            return
        }
        requestFocus()
        val f = file
        val c = cd
        when {
            f != null && f.isAlive -> f.resumeAudio()
            c != null && c.isAlive -> c.resumeAudio()
            else -> { startCurrent(positionMs, true); return }
        }
        isPlaying = true
        changed()
    }

    fun next(auto: Boolean = false) {
        if (auto && stopAfterTrack) {
            // スリープタイマー「この曲の終わりで停止」
            stopAfterTrack = false
            AudioEngine.fadeEndAt = 0L
            if (index < queue.lastIndex) {
                index++
                startCurrent(0, false)
            } else {
                halt()
                isPlaying = false
                positionMs = 0
                changed()
            }
            return
        }
        // AirPlay 受信中は、送信元の次の曲へ(こちらの並びは AirPlay の 1 曲だけ)
        if (!auto && airplayRx) {
            com.uyatame.ucrt.airplay.AirPlayBridge.remote("nextitem")
            return
        }
        if (!auto) syncSwitches()
        if (auto && repeatMode == 2) {
            startCurrent(0, true)
        } else if (index < queue.lastIndex) {
            val play = isPlaying || auto
            index++
            startCurrent(0, play)
        } else if (repeatMode == 1 && queue.isNotEmpty()) {
            val play = isPlaying || auto
            index = 0
            startCurrent(0, play)
        } else if (!auto) {
            // 最後の曲で次へを押したとき: 設定の「最後まで再生したら次のリストへ」がオンなら、次のリストの 1 曲目へ
            onQueueEnd?.invoke()
        } else {
            // 設定の「最後まで再生したら次のリストへ」: 次のリスト(次のアルバム・アーティストなど)を始めたら、止めない
            if (onQueueEnd?.invoke() == true) return
            halt()
            isPlaying = false
            positionMs = 0
            changed()
        }
    }

    /** 並びを最後まで再生し終えたとき(リピートしないとき)。次のリストを始めたら true */
    var onQueueEnd: (() -> Boolean)? = null

    /** 1 曲目で前へ(3 秒より前)を押したとき。前のリストの最後の曲を始めたら true */
    var onQueueStart: (() -> Boolean)? = null

    /** ジャケットを右へスワイプしたときは、頭出しをせずにいつも前の曲へ(設定) */
    @Volatile var swipePrevToTrack = false

    /**
     * 前の曲へ。3 秒より後なら頭出し(もう一度押すと前の曲へ)。
     * 1 曲目では、設定の「最後まで再生したら次のリストへ」がオンなら、前のリストの最後の曲へ。
     * fromSwipe: ジャケット・ミニプレーヤーのスワイプから(設定で、頭出しをせずに前の曲へ)
     */
    fun prev(fromSwipe: Boolean = false) {
        // AirPlay 受信中は、送信元の前の曲へ(頭出し・前の曲は送信元が決める)
        if (airplayRx) {
            com.uyatame.ucrt.airplay.AirPlayBridge.remote("previtem")
            return
        }
        syncSwitches()
        val direct = fromSwipe && swipePrevToTrack
        if (!direct && positionMs > 3000) { seek(0); return }
        if (index <= 0) {
            // 全曲リピート中は、最後の曲へ(次へで先頭に戻るのと対になる)
            if (repeatMode == 1 && queue.size > 1) {
                val play = isPlaying
                index = queue.lastIndex
                startCurrent(0, play)
                return
            }
            if (onQueueStart?.invoke() == true) return
            seek(0); return
        }
        val play = isPlaying
        index--
        startCurrent(0, play)
    }

    fun seek(ms: Long) {
        // AirPlay で受けている曲は送信元に位置を変えてもらう(こちらで作り直すと音が途切れるだけ)
        if (airplayRx) {
            com.uyatame.ucrt.airplay.AirPlayBridge.remote("setproperty?dacp.playingtime=${ms.coerceAtLeast(0)}")
            return
        }
        // 曲の切り替わりの直後でも、今鳴っている曲の中で動かす
        syncSwitches()
        if (current != null) startCurrent(ms.coerceAtLeast(0), isPlaying)
    }

    fun stop() {
        if (casting) stopCastMedia()
        halt()
        interruptedAt = 0L
        sleepAtMs = 0L
        stopAfterTrack = false
        queue = emptyList()
        original = emptyList()
        index = -1
        isPlaying = false
        positionMs = 0
        durationMs = 0
        runCatching { abandonFocus() }
        AudioEngine.release(am, attrs)
        changed()
    }

    fun release() {
        stop()
        runCatching { session.release() }
    }

    /** 続けて再生できなかった曲の数(3 曲続いたら、キューを次々に飛ばさずに止める) */
    private var errorRun = 0

    /** 再生できなかった: 理由を画面に出して次の曲へ。続くときは止める(メインスレッドで呼ぶ) */
    private fun skipAfterError(reason: String) {
        errorRun++
        if (errorRun >= 3) {
            errorRun = 0
            halt()
            isPlaying = false
            changed()
            onNotice?.invoke(S(R.string.stopped_after_playback_errors, reason))
            return
        }
        onNotice?.invoke(S(R.string.couldnt_play_this_track, reason))
        next(true)
    }

    /**
     * 止めた再生スレッド(出力を手放し終わるまで生きている)。
     * 新しい出力はこれが終わってから作る。古い Android では、前の出力が残っている間は新しい出力を作れないことがある
     * (アプリごとの出力用のメモリが足りなくなる。Android 7 で DAR の設定を変えたときなど)
     */
    private val retiring = java.util.concurrent.CopyOnWriteArrayList<Thread>()

    private fun halt() {
        retiring.removeAll { !it.isAlive }
        file?.let { it.halt(); retiring.add(it) }
        file = null
        cd?.let { it.halt(); retiring.add(it) }
        cd = null
    }

    /** 止めた再生スレッドが出力を手放し終わるのを待つ(再生スレッドから、出力を作る前に呼ぶ。長くても 2 秒) */
    private fun awaitRetired() {
        val me = Thread.currentThread()
        val until = android.os.SystemClock.elapsedRealtime() + 2000
        for (t in retiring) {
            if (t === me) continue
            val left = until - android.os.SystemClock.elapsedRealtime()
            if (left > 0) runCatching { t.join(left) }
            if (!t.isAlive) retiring.remove(t)
        }
    }

    /** 端末内のファイルを、OS内蔵のデコーダで PCM にして再生する */
    /** ファイル再生のスレッド(PCM と DSD で共通の操作) */
    /** ギャップレスで次の曲へ切り替わる位置(出力の何フレーム目から次の曲か) */
    private class Switch(val item: PlayItem, val frame: Long, val baseMs: Long, val durationMs: Long)

    /** 今再生している曲が、出力の何フレーム目から始まったか */
    private class Segments {
        @Volatile var startFrame = 0L
        @Volatile var baseMs = 0L
        val pending = java.util.concurrent.ConcurrentLinkedQueue<Switch>()
    }

    private abstract inner class PlayStream(name: String) : Thread(name) {
        /** ギャップレス対応の流れなら、曲の切り替わり位置 */
        open val seg: Segments? get() = null
        open fun head(): Long = 0L
        abstract fun positionMs(): Long
        abstract fun pauseAudio()
        abstract fun resumeAudio()
        abstract fun halt()
    }

    /** DSD(DSF / DFF)の再生。ネイティブ DSD → DoP → PCM 変換の順に使える方法で出力する */
    private inner class DsdStream(
        val uri: Uri,
        val fromMs: Long,
        startPaused: Boolean,
    ) : PlayStream("dsd-play") {
        @Volatile private var stopFlag = false
        @Volatile private var sink: com.uyatame.ucrt.player.dsd.DsdSink? = null
        @Volatile private var paused = startPaused
        @Volatile private var baseMs = fromMs

        override fun positionMs(): Long {
            val s = sink ?: return baseMs
            return baseMs + s.headFrames() * 1000L / s.sampleRate.coerceAtLeast(1)
        }

        override fun pauseAudio() { paused = true; sink?.pause() }
        override fun resumeAudio() { paused = false; sink?.play() }

        override fun halt() {
            stopFlag = true
            sink?.pause()
        }

        private fun openSink(info: com.uyatame.ucrt.player.dsd.DsdInfo, ch: Int): com.uyatame.ucrt.player.dsd.DsdSink {
            val mode = AudioEngine.dsdMode
            // 1) ネイティブ DSD(USB DAC 直接出力のとき)
            if (mode == 0 && AudioEngine.wantUsbDirect) {
                val f = runCatching { UsbDac.prepareDsd(info.rate, ch) }.getOrNull()
                if (f != null) return com.uyatame.ucrt.player.dsd.NativeDsdSink(f, ch, AudioEngine.dsdSwap)
            }
            // 2) DoP(加工なしで出せる出力先があるとき)
            if (mode != 2 && AudioEngine.wantUsbDirect && info.rate % 16 == 0) {
                val o = runCatching { AudioOutput(ctx, attrs, info.rate / 16, ch, 24, exact = true) }.getOrNull()
                if (o != null && o.exactOk) return com.uyatame.ucrt.player.dsd.DopSink(o, ch)
                o?.release()
                AudioEngine.log("dsd: DoP not available at ${info.rate / 16} Hz")
            }
            // 2.5) 内蔵 DAC(イヤホンジャックなど)への DoP(設定でオンにしたときだけ。ミキサーを通さずに渡せると申告している端末だけ)
            if (mode != 2 && !AudioEngine.wantUsbDirect && AudioEngine.builtinDop && info.rate % 16 == 0) {
                val rate = info.rate / 16
                if (BuiltinDop.canTry(ctx, rate)) {
                    val o = runCatching { AudioOutput(ctx, attrs, rate, ch, 24, exact = true) }.getOrNull()
                    if (o != null && o.exactOk) {
                        AudioEngine.log("dsd: DoP to the built-in DAC at $rate Hz")
                        return com.uyatame.ucrt.player.dsd.DopSink(o, ch)
                    }
                    o?.release()
                    AudioEngine.log("dsd: built-in DAC DoP not available at $rate Hz")
                } else AudioEngine.log("dsd: built-in DAC does not report direct playback at ${info.rate / 16} Hz")
            }
            // 2.7) FIIO のプレーヤーの内蔵 DAC(イコライザーなどを使っているときは、効くように PCM に変換する)
            if (mode == 0 && !UsbDac.active && !com.uyatame.ucrt.player.dsd.FiioDsd.processing) com.uyatame.ucrt.player.dsd.FiioDsd.open(ctx, attrs, info.rate, info.label(), ch)?.let { return it }
            // 3) PCM に変換
            val conv = com.uyatame.ucrt.player.dsd.DsdToPcm(info.rate, ch)
            val o = AudioOutput(ctx, attrs, conv.outRate, ch, 24)
            return com.uyatame.ucrt.player.dsd.PcmSink(o, conv, ch, info.rate)
        }

        override fun run() {
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO) }
            val rf = com.uyatame.ucrt.player.dsd.RandomFile.open(ctx, uri)
            if (rf == null) {
                AudioEngine.log("dsd: cannot open file")
                // (そのまま次へ進めると、開けない曲だけのリピートで、休みなく繰り返し続ける)
                val reason = S(R.string.cant_open_file)
                if (!stopFlag) main.post { if (file === this) skipAfterError(reason) }
                return
            }
            try {
                val info = com.uyatame.ucrt.player.dsd.DsdFile.parse(rf)
                if (info.compressed) throw java.io.IOException(S(R.string.dst_compressed_dsdiff_is_not))
                val d = info.durationMs
                main.post { if (file === this) { durationMs = d; publish() } }
                // 多チャンネルの場合は前方の左右だけを使う
                val ch = info.channels.coerceAtMost(2)
                val reader = com.uyatame.ucrt.player.dsd.DsdReader(rf, info)
                val start = (fromMs * info.rate / 8000L) and 7L.inv()
                reader.seek(start)
                baseMs = start * 8000L / info.rate
                awaitRetired()
                val s = openSink(info, ch)
                sink = s
                if (stopFlag) return
                if (!paused) s.play()
                val how = when (s.label) {
                    "Native DSD" -> S(R.string.native_dsd)
                    "DoP" -> "DoP"
                    else -> S(R.string.converted_to_pcm) + " (${AudioEngine.khz(s.sampleRate)})"
                }
                // ネイティブ DSD・DoP には音量を掛けられない(掛けると DSD のデータが壊れる)。
                // DAC にも音量の調整が無いと最大音量で鳴るので、画面に知らせる
                val noVolume = s.label != "PCM" && UsbDac.active && !UsbDac.hwVolume
                val warn = if (noVolume) S(R.string.dsd_plays_at_full_volume) else ""
                AudioEngine.report(s.bitPerfect, info.label() + " · " + how, warn = warn)
                // (PCM に変換して鳴らすときは、AudioOutput が知らせた中身のまま)
                val route = when (s) {
                    is com.uyatame.ucrt.player.dsd.NativeDsdSink -> OutRoute.USB_DSD
                    is com.uyatame.ucrt.player.dsd.FiioDsdSink -> OutRoute.FIIO_DSD
                    is com.uyatame.ucrt.player.dsd.DopSink -> if (UsbDac.active) OutRoute.USB_DOP else OutRoute.BUILTIN_DOP
                    else -> null
                }
                if (route != null) AudioEngine.setChain(OutChain(route, info.rate, info.rate, 1, dsd = SignalPath.dsdMult(info.rate)))
                if (noVolume && !dsdVolumeWarned) {
                    dsdVolumeWarned = true
                    main.post { onNotice?.invoke(warn) }
                }
                AudioEngine.log("dsd: ${info.label()} ${info.channels}ch ${if (info.dff) "DFF" else "DSF"} -> $how")
                val chunk = 8192
                val bufs = Array(info.channels) { ByteArray(chunk) }
                val use = Array(ch) { bufs[it] }
                // スペクトラムアナライザー: DSD のまま出すときは、ここで DSD を写す(PCM に変換するときは出力の側で写す)
                val tapDsd = s.label != "PCM"
                val bytesPerSec = info.rate / 8L
                val head = { s.headFrames() * bytesPerSec / s.sampleRate.coerceAtLeast(1) }
                var written = 0L
                while (!stopFlag && !s.failed) {
                    val n = reader.read(bufs, chunk)
                    if (n <= 0) break
                    if (tapDsd && SpectrumTap.enabled) SpectrumTap.submitDsd(s, head, use, n, ch, info.rate, written)
                    written += n
                    s.write(use, n) { stopFlag }
                }
                if (s.failed) {
                    if (!stopFlag) main.post { if (file === this) recoverOutput() }
                    return
                }
                s.flushTail { stopFlag }
                while (!stopFlag && !s.failed && s.headFrames() < s.framesWritten) Thread.sleep(50)
                if (!stopFlag) main.post { if (file === this) next(true) }
            } catch (e: Throwable) {
                AudioEngine.log("dsd: playback error: ${e.javaClass.simpleName}: ${e.message}")
                val reason = errorText(e)
                if (!stopFlag) main.post { if (file === this) skipAfterError(reason) }
            } finally {
                sink?.let { SpectrumTap.forget(it) }
                sink?.release()
                rf.close()
            }
        }
    }

    /** 再生する PCM の元(WAV を直接読む / OS のデコーダーで変換する) */
    private abstract class PcmSource {
        var rate = 0
        var channels = 2
        var bits = 16
        var durationMs = 0L
        /** 最初に渡した音声の時刻(マイクロ秒。まだなら -1) */
        var firstPtsUs = -1L
        /** 生の音(AirPlay 受信など)か。そのときは出力にためる量を小さくして、遅れを減らす */
        open val live: Boolean get() = false

        /** 出力が鳴り始めたか(生の音のとき、再生側が書くたびに教える) */
        open var outputRunning: Boolean = true

        /** 出力に書きためていて、まだ鳴っていない量(ミリ秒。生の音のとき、再生側が書くたびに教える) */
        open var outputAheadMs: Long = 0L

        /** outputAheadMs のうち、変換の中にあってすぐには鳴らせない量(ミリ秒) */
        open var outputHeldMs: Long = 0L

        /** 次の音声を sink に渡す。終わりに達したら false(最後の分は渡してから false を返す) */
        abstract fun read(sink: (java.nio.ByteBuffer, Int) -> Unit): Boolean
        abstract fun close()
    }

    /**
     * 元のファイルの一部(CUE シートの 1 曲)だけを出す。
     * 位置(firstPtsUs)は曲の始まりを 0 として数え、終わり(endMs)に来たら打ち切る
     */
    private class RangeSource(private val src: PcmSource, startMs: Long, endMs: Long) : PcmSource() {
        private val startUs = startMs * 1000
        private val endUs = endMs * 1000
        /** 残りのフレーム数(最初の音が来てから決まる。-1 = まだ / 終わりなし) */
        private var left = -1L
        private var done = false

        init {
            rate = src.rate
            channels = src.channels
            bits = src.bits
            val end = if (endMs > 0) endMs else src.durationMs
            durationMs = (end - startMs).coerceAtLeast(0L)
        }

        override fun read(sink: (java.nio.ByteBuffer, Int) -> Unit): Boolean {
            if (done) return false
            val more = src.read { bb, enc ->
                if (firstPtsUs < 0 && src.firstPtsUs >= 0) firstPtsUs = (src.firstPtsUs - startUs).coerceAtLeast(0L)
                if (endUs <= 0) {
                    sink(bb, enc)
                } else if (!done) {
                    val fb = (pcmBytes(enc).takeIf { it > 0 } ?: 2) * channels
                    if (left < 0) left = ((endUs - src.firstPtsUs.coerceAtLeast(0L)) * rate / 1_000_000L).coerceAtLeast(0L)
                    val maxBytes = left * fb
                    if (bb.remaining() > maxBytes) bb.limit(bb.position() + maxBytes.toInt())
                    left -= bb.remaining() / fb
                    if (bb.hasRemaining()) sink(bb, enc)
                    if (left <= 0) done = true
                }
            }
            if (firstPtsUs < 0 && src.firstPtsUs >= 0) firstPtsUs = (src.firstPtsUs - startUs).coerceAtLeast(0L)
            return more && !done
        }

        override fun close() = src.close()
    }

    /** WAV を直接読む(デコーダーを通すと 24bit が 16bit に丸められることがあるため) */
    private inner class WavSource(private val inp: java.io.InputStream, w: WavInfo, fromMs: Long) : PcmSource() {
        private val enc = w.enc
        private val align = w.align
        private val buf: ByteArray = ByteArray(w.align * (w.rate / 20).coerceAtLeast(256))
        private val bb = java.nio.ByteBuffer.wrap(buf)
        private var left: Long

        init {
            rate = w.rate
            channels = w.channels
            bits = w.bits
            val total = if (w.dataLen in 1 until 0xFFFFFFFFL) w.dataLen / w.align else Long.MAX_VALUE
            if (total != Long.MAX_VALUE) durationMs = total * 1000L / w.rate
            val start = (fromMs * w.rate / 1000).coerceIn(0L, total)
            skipFully(inp, start * w.align)
            firstPtsUs = start * 1_000_000L / w.rate
            left = if (total == Long.MAX_VALUE) Long.MAX_VALUE else (total - start) * w.align
        }

        override fun read(sink: (java.nio.ByteBuffer, Int) -> Unit): Boolean {
            if (left <= 0) return false
            val want = minOf(buf.size.toLong(), left).toInt()
            val n = readFully(inp, buf, want)
            val usable = n - n % align
            if (usable <= 0) { left = 0; return false }
            bb.clear()
            bb.limit(usable)
            sink(bb, enc)
            if (left != Long.MAX_VALUE) left -= usable
            if (n < want) { left = 0; return false }
            return left > 0
        }

        override fun close() { runCatching { inp.close() } }
    }

    /** WAV なら直接読む元を作る。WAV として扱えなければ null(理由はログに出す) */
    /** 曲を PCM にするものを開く(再生と、ReplayGain の解析で使う) */
    private fun openSource(item: PlayItem, from: Long): PcmSource {
        // AirPlay 受信はファイルではないので、ライブ受信の元を返す
        if (item.uri?.scheme == "ucrt-airplay") return AirPlaySource()
        val uri = fileOf(item.uri ?: throw java.io.IOException("no file"))
        val start = item.startMs + from
        val src = openWav(uri, start) ?: openBuiltin(uri, start) ?: CodecSource(uri, start)
        // CUE シートで分けた曲は、元のファイルの中のその曲の範囲だけを出す
        return if (item.startMs > 0 || item.endMs > 0) RangeSource(src, item.startMs, item.endMs) else src
    }

    /**
     * ReplayGain の解析用に、曲を最後まで PCM(float・チャンネル交互)にして onBlock に渡す(音は出さない)。
     * DSD の曲は解析しない(false)。stop() が true になったら途中でやめる。呼んだスレッドで動く
     */
    internal fun decodeForAnalysis(item: PlayItem, stop: () -> Boolean, onBlock: (FloatArray, Int, Int, Int) -> Unit): Boolean {
        val u = item.uri ?: return false
        if (isDsdUri(u)) return false
        val src = openSource(item, 0)
        try {
            val toFloat = PcmToFloat()
            var buf = FloatArray(0)
            while (!stop()) {
                val more = src.read { bb, enc ->
                    bb.order(java.nio.ByteOrder.LITTLE_ENDIAN)
                    val ch = src.channels.coerceAtLeast(1)
                    val bps = pcmBytes(enc).takeIf { it > 0 } ?: 2
                    val frames = bb.remaining() / (bps * ch)
                    if (frames > 0) {
                        val n = frames * ch
                        if (buf.size < n) buf = FloatArray(n)
                        if (enc == AFormat.ENCODING_PCM_FLOAT) {
                            bb.asFloatBuffer().get(buf, 0, n)
                            bb.position(bb.position() + n * 4)
                        } else toFloat.read(bb, enc, frames, ch, ch, buf)
                        onBlock(buf, frames, ch, src.rate)
                    }
                }
                if (!more) break
            }
        } finally {
            src.close()
        }
        return true
    }

    private fun openWav(uri: Uri, fromMs: Long): PcmSource? {
        val name = runCatching { androidx.documentfile.provider.DocumentFile.fromSingleUri(ctx, uri)?.name }.getOrNull()
        val looksWav = name?.lowercase()?.endsWith(".wav") == true ||
            runCatching { ctx.contentResolver.getType(uri) }.getOrNull()?.contains("wav") == true
        if (!looksWav) return null
        val raw = runCatching { ctx.contentResolver.openInputStream(uri) }.getOrNull()
        if (raw == null) { AudioEngine.log("wav: cannot open, using decoder"); return null }
        val inp = java.io.BufferedInputStream(raw, 1 shl 16)
        val w = runCatching { parseWav(inp) }.getOrNull()
        if (w == null) {
            AudioEngine.log("wav: unsupported header ($lastWavReason), using decoder")
            runCatching { inp.close() }
            return null
        }
        AudioEngine.log("wav: ${w.rate} Hz ${w.channels}ch ${AudioEngine.encName(w.enc)} (direct)")
        return runCatching { WavSource(inp, w, fromMs) }.getOrElse { runCatching { inp.close() }; null }
    }

    /**
     * アプリ内蔵のデコーダーで読める形式(FLAC・ALAC・AIFF・WavPack・APE)なら、その読む元を作る。
     * 対応していない(m4a の中身が AAC など)・読めなければ null(OS のデコーダーに任せる)
     */
    private fun openBuiltin(uri: Uri, fromMs: Long): PcmSource? {
        val name = runCatching { androidx.documentfile.provider.DocumentFile.fromSingleUri(ctx, uri)?.name }.getOrNull()
            ?: Uri.decode(uri.toString())
        // 拡張子で分からなければ、ファイルの中身で調べる(表示名に拡張子が無いファイルなど)
        val kind = BuiltinCodecs.kindOf(name)
            ?: BuiltinCodecs.openInput(ctx, uri)?.use { runCatching { BuiltinCodecs.sniff(it) }.getOrNull() }
                ?.also { AudioEngine.log("built-in: '$name' looks like $it") }
            ?: return null
        val pfd = runCatching { ctx.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
        if (pfd == null) { AudioEngine.log("$kind: cannot open, using OS decoder"); return null }
        return try {
            BuiltinSource(pfd, kind, fromMs).also {
                AudioEngine.log("$kind: ${it.rate} Hz ${it.channels}ch ${it.srcBits}bit (built-in decoder)")
            }
        } catch (e: Throwable) {
            AudioEngine.log("$kind: ${e.javaClass.simpleName}: ${e.message}, using OS decoder")
            runCatching { pfd.close() }
            null
        }
    }

    /**
     * アプリ内蔵のデコーダー(PcmDecoder)で PCM にする。
     * OS のデコーダーに頼らないので、古い Android や、デコーダーに不具合のある端末でも再生でき、
     * 可逆圧縮の形式なら元の PCM とビット単位で同じものが出る
     */
    private class BuiltinSource(private val pfd: android.os.ParcelFileDescriptor, kind: String, fromMs: Long) : PcmSource() {
        private val fis = java.io.FileInputStream(pfd.fileDescriptor)
        private val ch = fis.channel
        private val dec = BuiltinCodecs.create(kind, object : RandomInput {
            override val size: Long = runCatching { ch.size() }.getOrDefault(pfd.statSize)
            override fun read(pos: Long, b: ByteArray, off: Int, len: Int): Int =
                ch.read(java.nio.ByteBuffer.wrap(b, off, len), pos)
        })
        /** 元の 1 サンプルのビット数 */
        val srcBits: Int
        private val enc: Int
        /** 出力の 1 サンプルのバイト数 */
        private val outBytes: Int
        /** 元の値を出力の形式に合わせて左へずらす量 */
        private val shift: Int
        /** 途中から再生するとき、最初のフレームで捨てるサンプル数 */
        private var skip = 0L
        private var out = ByteArray(0)
        private val bb get() = java.nio.ByteBuffer.wrap(out)

        init {
            dec.open()
            rate = dec.sampleRate
            channels = dec.channels
            srcBits = dec.bitsPerSample
            // 出力は 16 / 24 / 32bit のどれか(元のビット数がそれ以外なら、上に詰める)
            val cont = when {
                srcBits <= 16 -> 16
                srcBits <= 24 -> 24
                else -> 32
            }
            bits = cont
            enc = when (cont) {
                16 -> AFormat.ENCODING_PCM_16BIT
                24 -> AFormat.ENCODING_PCM_24BIT_PACKED
                else -> AFormat.ENCODING_PCM_32BIT
            }
            outBytes = cont / 8
            shift = cont - srcBits
            if (dec.totalSamples > 0) durationMs = dec.totalSamples * 1000L / rate
            val target = if (fromMs > 0) fromMs * rate / 1000 else 0L
            if (target > 0) dec.seekSample(target)
            skip = target
        }

        override fun read(sink: (java.nio.ByteBuffer, Int) -> Unit): Boolean {
            if (!dec.decodeNext()) return false
            val n = dec.blockSize
            // 途中から再生するときは、目的の位置より前を捨てる
            val from = (skip - dec.frameSample).coerceIn(0L, n.toLong()).toInt()
            if (from >= n) return true
            if (firstPtsUs < 0) firstPtsUs = (dec.frameSample + from) * 1_000_000L / rate
            skip = 0
            val need = (n - from) * channels * outBytes
            if (out.size < need) out = ByteArray(need)
            val s = dec.samples
            var o = 0
            for (i in from until n) {
                for (c in 0 until channels) {
                    val v = s[c][i] shl shift
                    out[o] = v.toByte()
                    out[o + 1] = (v shr 8).toByte()
                    if (outBytes >= 3) out[o + 2] = (v shr 16).toByte()
                    if (outBytes == 4) out[o + 3] = (v shr 24).toByte()
                    o += outBytes
                }
            }
            val b = bb
            b.limit(o)
            sink(b, enc)
            return true
        }

        override fun close() {
            runCatching { ch.close() }
            runCatching { fis.close() }
            runCatching { pfd.close() }
        }
    }

    /** OS 内蔵のデコーダーで PCM にする */
    /**
     * AirPlay 受信のライブ音声。受信側 (AirPlayBridge) が用意する PcmDecoder から
     * PCM を取り、16bit のまま下流 (EQ / アップサンプリング / 出力) へ渡す。
     * デコーダーが閉じられたら (TEARDOWN など) false を返して曲を終わらせる
     */
    private class AirPlaySource : PcmSource() {
        // AirPlay 2 のバッファ再生は、送信元が先まで(約 10 秒)送ってくるので、ふつうの曲と同じように出力を満たす
        // (生の音として 0.2 秒に抑えると、USB DAC でアップサンプリングするときなどに書き込みが間に合わず、ぷつぷつ途切れる)
        override val live: Boolean get() = !dec.bufferedMode
        private val dec = com.uyatame.ucrt.airplay.AirPlayBridge.newPcmDecoder()
            ?: throw java.io.IOException("AirPlay receiver is not running")
        private var out = ByteArray(0)
        private val bb get() = java.nio.ByteBuffer.wrap(out)

        override var outputRunning: Boolean
            get() = dec.outputRunning
            set(v) { dec.outputRunning = v }

        override var outputAheadMs: Long
            get() = dec.outputAheadMs
            set(v) { dec.outputAheadMs = v }

        override var outputHeldMs: Long
            get() = dec.outputHeldMs
            set(v) { dec.outputHeldMs = v }

        init {
            // どのきっかけで開き直したかをログに残す(再開・曲送り・出力先の変更など)
            val why = com.uyatame.ucrt.airplay.AirPlayBridge.openReason
            com.uyatame.ucrt.airplay.AirPlayBridge.openReason = "player (output or settings change)"
            AudioEngine.log("airplay: output opened ($why)")
            // 出力が鳴り始めたと教わるまでは、無音で満たす
            dec.outputRunning = false
            dec.open()
            rate = dec.sampleRate
            channels = dec.channels
            bits = 16
        }

        override fun read(sink: (java.nio.ByteBuffer, Int) -> Unit): Boolean {
            if (!dec.decodeNext()) return false
            val n = dec.blockSize
            if (firstPtsUs < 0) firstPtsUs = dec.frameSample * 1_000_000L / rate
            val need = n * channels * 2
            if (out.size < need) out = ByteArray(need)
            val s = dec.samples
            var o = 0
            for (i in 0 until n) {
                for (c in 0 until channels) {
                    val v = s[c][i]
                    out[o] = v.toByte()
                    out[o + 1] = (v shr 8).toByte()
                    o += 2
                }
            }
            val b = bb
            b.limit(o)
            sink(b, AFormat.ENCODING_PCM_16BIT)
            return true
        }

        override fun close() {
            dec.close()
        }
    }

    private inner class CodecSource(uri: Uri, fromMs: Long) : PcmSource() {
        /** 途中から再生するとき、ここより前の音は捨てる(キーフレームから読み始めるため、少し前から出てくる) */
        private val trimUs = if (fromMs > 0) fromMs * 1000 else 0L
        private val ex = MediaExtractor()
        private var codec: MediaCodec? = null
        private val info = MediaCodec.BufferInfo()
        private var inEos = false
        private var outEos = false
        private var outFmt: MediaFormat? = null
        /** 準備のときに取り出した、まだ渡していない出力 */
        private var pending = -1
        /** MPEG-H 3D Audio(360 Reality Audio など) */
        private var mpegh = false

        init {
            try {
                checkMpegH(uri)
                ex.setDataSource(ctx, uri, null)
                val ti = (0 until ex.trackCount).first {
                    ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                }
                ex.selectTrack(ti)
                val fmt = ex.getTrackFormat(ti)
                val mime = fmt.getString(MediaFormat.KEY_MIME)!!
                if (fmt.containsKey(MediaFormat.KEY_DURATION)) durationMs = fmt.getLong(MediaFormat.KEY_DURATION) / 1000
                val srcBits = AudioInfo.bitsOf(ctx, uri)
                bits = srcBits
                // 24bit などの音源は、精度を落とさないよう float で受け取る
                // audio/raw(WAV など)では KEY_PCM_ENCODING は「入力データの形式」を表すので書き換えない
                val raw = mime == MediaFormat.MIMETYPE_AUDIO_RAW
                val wantFloat = !raw && srcBits != 16 && !fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                AudioEngine.log(
                    "decode: $mime ${runCatching { fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(0)} Hz" +
                        " srcBits=$srcBits" + (if (wantFloat) " (float requested)" else ""),
                )
                // 端末によっては、Android が選ぶデコーダーがうまく動かない(Walkman の OMX.google.flac.decoder など)。
                // 動くものが見つかるまで、その形式のデコーダーを順に試す(float で受け取れなければ元の形式でも試す)
                var last: Exception? = null
                val names = decoderNames(mime)
                // デコーダーが 1 つも無いと、周波数 0 のまま出力を開こうとしてしまう
                if (names.isEmpty()) throw java.io.IOException("no decoder for $mime")
                for (name in names) {
                    for (useFloat in if (wantFloat) listOf(true, false) else listOf(false)) {
                        try {
                            startDecoder(name, ti, useFloat, fromMs)
                            AudioEngine.log("decoder: $name" + if (wantFloat && !useFloat) " (no float)" else "")
                            last = null
                            break
                        } catch (e: Exception) {
                            last = e
                            AudioEngine.log("decoder $name${if (useFloat) " (float)" else ""} failed: ${describe(e)}")
                            runCatching { codec?.release() }
                            codec = null
                        }
                    }
                    if (last == null) break
                }
                last?.let { throw it }
            } catch (e: Exception) {
                close()
                throw e
            }
        }

        /**
         * MP4 の中身が MPEG-H 3D Audio(MHA1 / MHM1。360 Reality Audio など)なら、この端末で再生できるかを確かめる。
         * MPEG-H のデコーダーは Android に標準では入っておらず、メーカーが入れた端末(Sony の一部の機種など)だけで使える
         */
        private fun checkMpegH(uri: Uri) {
            val ext = Uri.decode(uri.toString()).substringAfterLast('.', "").lowercase()
            if (ext != "mp4" && ext != "m4a") return
            val entry = BuiltinCodecs.openInput(ctx, uri)?.use { Mp4Probe.audioEntry(it) } ?: return
            if (!Mp4Probe.isMpegH(entry)) return
            mpegh = true
            AudioEngine.log("mpeg-h: $entry")
            if (android.os.Build.VERSION.SDK_INT < 29) {
                throw Unsupported(
                    S(R.string.playing_mpeg_h_3d_audio),
                )
            }
            val mime = "audio/$entry"
            val has = runCatching {
                android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.any { ci ->
                    !ci.isEncoder && ci.supportedTypes.any { it.equals(mime, true) || it.equals("audio/mha1", true) || it.equals("audio/mhm1", true) }
                }
            }.getOrDefault(false)
            if (!has) {
                throw Unsupported(
                    S(R.string.this_device_has_no_mpeg),
                )
            }
        }

        /** mime を扱えるデコーダーの名前(Android が最初に選ぶもの、それ以外のもの の順) */
        private fun decoderNames(mime: String): List<String> {
            val first = runCatching { MediaCodec.createDecoderByType(mime).let { c -> c.name.also { c.release() } } }.getOrNull()
            val all = runCatching {
                android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos
                    .filter { !it.isEncoder && it.supportedTypes.any { t -> t.equals(mime, ignoreCase = true) } }
                    .map { it.name }
            }.getOrDefault(emptyList())
            return (listOfNotNull(first) + all).distinct()
        }

        /** デコーダーを開いて、最初の出力の形式が分かるところまで進める(だめなら例外) */
        private fun startDecoder(name: String, ti: Int, useFloat: Boolean, fromMs: Long) {
            // 前に試したデコーダーが読み進めた分を戻す
            ex.seekTo(if (fromMs > 0) fromMs * 1000 else 0L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            inEos = false
            outEos = false
            outFmt = null
            pending = -1
            val f = ex.getTrackFormat(ti)
            if (useFloat) f.setInteger(MediaFormat.KEY_PCM_ENCODING, AFormat.ENCODING_PCM_FLOAT)
            // MPEG-H はデコーダーに 2ch で出してもらう(ヘッドホン向けに立体音響をまとめる)。対応していないデコーダーは無視する
            if (mpegh) f.setInteger("max-output-channel-count", 2)
            val c = MediaCodec.createByCodecName(name)
            codec = c
            c.configure(f, null, null, 0)
            c.start()
            prime()
        }

        private fun describe(e: Exception): String {
            val diag = (e as? MediaCodec.CodecException)?.diagnosticInfo
            val at = e.stackTrace.firstOrNull()?.let { " at ${it.className.substringAfterLast('.')}.${it.methodName}" } ?: ""
            return "${e.javaClass.simpleName}: ${e.message ?: diag ?: ""}$at"
        }

        /**
         * 空いている入力の枠に入れられるだけ入れて(待たない)、出力を 1 回取り出す。
         * 1 回に 1 つずつ入れて出力を待つと、デコーダーの中の遅れのぶん毎回待たされ、実際の速さの数倍でしか読めない
         */
        private fun step(): Int {
            val c = codec ?: return -1
            var fed = 0
            while (!inEos && fed < 8) {
                val i = c.dequeueInputBuffer(0)
                if (i < 0) break
                val b = c.getInputBuffer(i)!!
                val n = ex.readSampleData(b, 0)
                if (n < 0) {
                    c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    inEos = true
                } else {
                    c.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                    ex.advance()
                }
                fed++
            }
            val o = c.dequeueOutputBuffer(info, 10_000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) outFmt = c.outputFormat
            return o
        }

        /** 出力の形式(周波数・チャンネル数)が分かるまで進める */
        private fun prime() {
            val c = codec ?: return
            var guard = 0
            while (outFmt == null && pending < 0) {
                val o = step()
                if (o >= 0) pending = o
                if (++guard > 1000) throw java.io.IOException("decoder did not start")
            }
            val f = outFmt ?: c.outputFormat
            rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val pe = if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) f.getInteger(MediaFormat.KEY_PCM_ENCODING) else AFormat.ENCODING_PCM_16BIT
            AudioEngine.log("decoded: $rate Hz ${channels}ch ${AudioEngine.encName(pe)}")
        }

        override fun read(sink: (java.nio.ByteBuffer, Int) -> Unit): Boolean {
            val c = codec ?: return false
            if (outEos) return false
            val o = if (pending >= 0) pending.also { pending = -1 } else step()
            // まだ出力が無い(待ち時間切れ・形式の変更)ときは、止める指示を確かめられるよう一度戻る
            if (o < 0) return true
            val f = outFmt ?: c.outputFormat
            val enc = if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) f.getInteger(MediaFormat.KEY_PCM_ENCODING) else AFormat.ENCODING_PCM_16BIT
            var off = info.offset
            var size = info.size
            val pts = info.presentationTimeUs.coerceAtLeast(0)
            if (trimUs > 0 && pts < trimUs && size > 0 && rate > 0) {
                val fb = (pcmBytes(enc).takeIf { it > 0 } ?: 2) * channels
                val skip = ((trimUs - pts) * rate / 1_000_000L * fb).coerceAtMost(size.toLong()).toInt() / fb * fb
                off += skip
                size -= skip
            }
            if (firstPtsUs < 0 && size > 0) firstPtsUs = maxOf(pts, trimUs)
            if (size > 0) {
                val bb = c.getOutputBuffer(o)!!
                bb.position(off)
                bb.limit(off + size)
                sink(bb, enc)
            }
            c.releaseOutputBuffer(o, false)
            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outEos = true
            return !outEos
        }

        override fun close() {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            codec = null
            runCatching { ex.release() }
        }
    }

    /**
     * 端末内のファイルを再生する。曲の終わりで、次の曲が同じ形式(周波数・チャンネル数・ビット数)なら、
     * 出力を閉じずにそのまま続けて書き込む(ギャップレス再生)。
     */
    private inner class FileStream(
        val first: PlayItem,
        val fromMs: Long,
        startPaused: Boolean,
    ) : PlayStream("file-play") {
        @Volatile private var stopFlag = false
        @Volatile private var out: PcmOut? = null
        @Volatile private var paused = startPaused
        private val segs = Segments().also { it.baseMs = fromMs }
        override val seg: Segments get() = segs

        override fun head(): Long = out?.headFrames() ?: 0L

        override fun positionMs(): Long {
            val o = out ?: return segs.baseMs
            return segs.baseMs + (o.headFrames() - segs.startFrame).coerceAtLeast(0L) * 1000L / o.sampleRate.coerceAtLeast(1)
        }

        override fun pauseAudio() { paused = true; out?.pause() }
        override fun resumeAudio() { paused = false; out?.play() }

        override fun halt() {
            stopFlag = true
            out?.pause()
        }

        private fun open(item: PlayItem, from: Long): PcmSource = openSource(item, from)

        override fun run() {
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO) }
            var src: PcmSource? = null
            try {
                var item = first
                var cur = open(item, fromMs)
                src = cur
                val d0 = cur.durationMs
                if (d0 > 0) main.post { if (file === this) { durationMs = d0; publish() } }
                val o = openOutput(cur.rate, cur.channels, cur.bits, rgOf(item))
                out = o
                if (stopFlag) return
                if (!paused) o.play()
                var firstData = true
                // 今の曲から書いたフレーム数と、その曲のどこから鳴らし始めたか(クロスフェードを始める時刻を決める)
                var curFrames = 0L
                var curStartMs = fromMs
                var xfTried = false
                val sink: (java.nio.ByteBuffer, Int) -> Unit = { bb, enc ->
                    val bps = pcmBytes(enc).takeIf { it > 0 } ?: 2
                    curFrames += bb.remaining() / (bps * cur.channels.coerceAtLeast(1))
                    // 生の音(AirPlay 受信など)は、出力にためすぎない(Android の出力や USB DAC の書きためは 1 秒近くあり、
                    // そのまま遅れになるため)。鳴り終えていない分が LIVE_AHEAD_MS を超えている間は待つ
                    // 出力がまだ鳴り始めていない(鳴った量が 0)ときは待たない: 出力によっては、ある程度たまるまで鳴り始めないので、
                    // 待つと、鳴り始められないまま毎回待ち切る(以前は 1 回に 2 秒まで待っていた)
                    // (AirPlay 2 のバッファ再生は live ではないが、届くのを待てる長さを決めるのに、出力の量を教える)
                    // 変換が抱え込む分は、上限に足す。足さないと、急峻な SoX(最大で約 170 ms 分をまとめて出す)では、
                    // 0.2 秒のほとんどが変換と USB の転送の中にあり、DAC へ渡す音が周期的に無くなって途切れる
                    val held = o.heldMs
                    val aheadMax = LIVE_AHEAD_MS + held
                    if (cur.live || cur is AirPlaySource) {
                        cur.outputHeldMs = held
                        val head = o.headFrames()
                        cur.outputRunning = head > 0
                        // 書く前に LIVE_AHEAD_MS まで鳴るのを待つので、ふつうはその長さ。鳴らし始めなどで出力にもっとたまっているときは、
                        // その量(2 秒まで)をそのまま使う(0.2 秒と決めつけると、届いた音を遅れていると見なして捨ててしまう)
                        val ahead = (o.framesWritten - head) * 1000 / o.sampleRate.coerceAtLeast(1)
                        cur.outputAheadMs = (if (ahead > aheadMax + 300) ahead else minOf(ahead, aheadMax)).coerceIn(0L, 2000L)
                    }
                    if (cur.live && !paused && o.headFrames() > 0) {
                        val lim = o.sampleRate.toLong() * aheadMax / 1000
                        var waited = 0
                        while (!stopFlag && !o.failed && !paused && o.framesWritten - o.headFrames() > lim && waited < LIVE_WAIT_MAX_MS) {
                            Thread.sleep(4)
                            waited += 4
                        }
                        if (waited >= LIVE_WAIT_MAX_MS) {
                            liveWaitTimeouts++
                            if (liveWaitTimeouts == 1 || liveWaitTimeouts % 50 == 0) {
                                AudioEngine.log("live: output is not draining (ahead ${(o.framesWritten - o.headFrames()) * 1000 / o.sampleRate.coerceAtLeast(1)}ms, x$liveWaitTimeouts)")
                            }
                        }
                    }
                    o.write(bb, enc) { stopFlag }
                }
                prefetch(item)
                outer@ while (!stopFlag && !o.failed) {
                    while (!stopFlag && !o.failed) {
                        val more = cur.read(sink)
                        if (firstData && cur.firstPtsUs >= 0) {
                            firstData = false
                            segs.baseMs = cur.firstPtsUs / 1000
                            main.post { errorRun = 0 }
                        }
                        if (!more) break
                        // ---- クロスフェード: 曲の終わりの手前まで来たら、次の曲を重ね始める ----
                        val xf = crossfadeMs
                        if (xf > 0 && !xfTried && cur.durationMs > 0 && cur.rate > 0) {
                            val remain = cur.durationMs - curStartMs - curFrames * 1000 / cur.rate
                            if (remain <= xf) {
                                xfTried = true
                                val nx = gaplessAfter(item.id, false)
                                if (nx != null && !(crossfadeKeepAlbum && sameAlbum(item, nx))) {
                                    val ns = takePrefetched(nx) ?: runCatching { open(nx, 0) }.getOrNull()
                                    if (ns != null && ns.rate == cur.rate && ns.channels == cur.channels) {
                                        val written = crossfadeInto(o, cur, item, ns, nx, minOf(xf, remain.coerceAtLeast(100L)))
                                        cur.close()
                                        AudioEngine.log("crossfade: next track joined (${xf} ms)")
                                        cur = ns
                                        src = ns
                                        item = nx
                                        curFrames = written
                                        curStartMs = 0L
                                        xfTried = false
                                        prefetch(item)
                                        continue@outer
                                    } else {
                                        if (ns != null) AudioEngine.log("crossfade: format differs (${ns.rate} Hz ${ns.channels}ch), joining without it")
                                        ns?.close()
                                        // (重ねられなければ、終わってから普通につなぐ。先読みは使ったので、もう一度読む)
                                        prefetch(item)
                                    }
                                }
                            }
                        }
                    }
                    if (stopFlag || o.failed) break
                    // ギャップレス: 次の曲が同じ形式なら、出力を閉じずに続ける
                    val nx = gaplessAfter(item.id, false) ?: break
                    // 先に開いておいた次の曲を使う(違う曲になっていたら開き直す)
                    val ready = takePrefetched(nx)
                    val opened: PcmSource? = ready ?: try {
                        open(nx, 0)
                    } catch (e: Throwable) {
                        AudioEngine.log("gapless: cannot open next (${e.javaClass.simpleName})")
                        null
                    }
                    val ns = opened ?: break
                    if (ns.rate != cur.rate || ns.channels != cur.channels || ns.bits != cur.bits) {
                        AudioEngine.log("gapless: format changes (${ns.rate} Hz ${ns.bits}bit), reopening output")
                        ns.close()
                        break
                    }
                    cur.close()
                    // 次の曲の ReplayGain(ここから書き込む分に掛かる)
                    o.rg = rgOf(nx)
                    segs.pending.add(Switch(nx, o.framesWritten, 0L, ns.durationMs))
                    AudioEngine.log("gapless: next track joined")
                    cur = ns
                    src = ns
                    item = nx
                    curFrames = 0L
                    curStartMs = 0L
                    xfTried = false
                    prefetch(item)
                }
                if (o.failed) {
                    if (!stopFlag) main.post { if (file === this) recoverOutput() }
                    return
                }
                o.flushTail { stopFlag }
                while (!stopFlag && !o.failed && o.headFrames() < o.framesWritten) Thread.sleep(50)
                if (!stopFlag) main.post { if (file === this) { applySwitches(this, segs, Long.MAX_VALUE); next(true) } }
            } catch (e: Throwable) {
                // Exception だけでなく、壊れたファイルで起きうる OutOfMemoryError なども受け止めて次の曲へ(アプリごと落ちないように)
                AudioEngine.log("playback error: ${e.javaClass.simpleName}: ${e.message}")
                // 画面には分かる言葉で出す(細かい中身は上でログに残した)
                val reason = if (e is Unsupported) e.message ?: "" else errorText(e)
                // 書き込み済みの分(前の曲の終わり)は鳴らし切ってから次へ
                out?.let { o -> runCatching { o.flushTail { stopFlag } }; while (!stopFlag && !o.failed && o.headFrames() < o.framesWritten) Thread.sleep(50) }
                if (!stopFlag) main.post { if (file === this) { applySwitches(this, segs, Long.MAX_VALUE); skipAfterError(reason) } }
            } finally {
                src?.close()
                discardPrefetch()
                prefetchExec.shutdown()
                out?.release()
            }
        }

        /**
         * クロスフェード: 前の曲(cur)の残りと次の曲(ns)の始まりを fadeMs かけて重ねて書く。
         * 前の曲の残りは重ね終わったところで打ち切る(そこではもう聞こえない)。次の曲から書いたフレーム数を返す
         */
        private fun crossfadeInto(o: PcmOut, cur: PcmSource, curItem: PlayItem, ns: PcmSource, nx: PlayItem, fadeMs: Long): Long {
            val ch = cur.channels.coerceAtLeast(1)
            val rate = cur.rate
            val fade = Crossfade(ch, (fadeMs * rate / 1000).toInt().coerceAtLeast(1))
            val qa = FloatQueue(ch)
            val qb = FloatQueue(ch)
            val conv = PcmToFloat()
            var tmp = FloatArray(0)
            fun push(q: FloatQueue, bb: java.nio.ByteBuffer, enc: Int) {
                bb.order(java.nio.ByteOrder.LITTLE_ENDIAN)
                val bps = pcmBytes(enc).takeIf { it > 0 } ?: 2
                val frames = bb.remaining() / (bps * ch)
                if (frames <= 0) return
                if (tmp.size < frames * ch) tmp = FloatArray(frames * ch)
                conv.read(bb, enc, frames, ch, ch, tmp)
                q.push(tmp, frames * ch)
            }
            // 2 つの曲の ReplayGain をそろえる(出力が掛けるのは次の曲の値なので、前の曲にはその差を掛ける)
            val ga = ReplayGain.linear(rgOf(curItem))
            val gb = ReplayGain.linear(rgOf(nx))
            val aScale = if (gb > 0.0) (ga / gb).toFloat() else 1f
            o.rg = rgOf(nx)
            // 画面の曲は、重ね始めたところで次の曲にする
            segs.pending.add(Switch(nx, o.framesWritten, 0L, ns.durationMs))
            val chunk = (rate / 20).coerceAtLeast(256)
            val aBuf = FloatArray(chunk * ch)
            val bBuf = FloatArray(chunk * ch)
            val outBuf = FloatArray(chunk * ch)
            var aDone = false
            var bDone = false
            var written = 0L
            while (!fade.done && !stopFlag && !o.failed) {
                while (!aDone && qa.frames < chunk) aDone = !cur.read { bb, enc -> push(qa, bb, enc) }
                while (!bDone && qb.frames < chunk) bDone = !ns.read { bb, enc -> push(qb, bb, enc) }
                val n = minOf(chunk, qb.frames)
                if (n <= 0) break
                val an = qa.take(aBuf, n)
                qb.take(bBuf, n)
                val m = fade.mix(aBuf, an, aScale, bBuf, outBuf, n)
                // (重ね終わった後の分は、次の曲だけをそのまま)
                if (m < n) System.arraycopy(bBuf, m * ch, outBuf, m * ch, (n - m) * ch)
                writeFloat(o, outBuf, n * ch)
                written += n
            }
            // 重ね終わったときに読みすぎていた次の曲の分を書く
            while (qb.frames > 0 && !stopFlag && !o.failed) {
                val n = qb.take(bBuf, chunk)
                writeFloat(o, bBuf, n * ch)
                written += n
            }
            return written
        }

        private var fbb: java.nio.ByteBuffer? = null

        /** float の音(チャンネル交互)を出力に書く */
        private fun writeFloat(o: PcmOut, data: FloatArray, samples: Int) {
            var bb = fbb
            if (bb == null || bb.capacity() < samples * 4) {
                bb = java.nio.ByteBuffer.allocateDirect(samples * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                fbb = bb
            }
            bb!!.clear()
            bb.asFloatBuffer().put(data, 0, samples)
            bb.limit(samples * 4)
            o.write(bb, android.media.AudioFormat.ENCODING_PCM_FLOAT) { stopFlag }
        }

        // ---- 次の曲の先読み(曲の境目で開く時間を待たないように) ----
        private val prefetchExec = java.util.concurrent.Executors.newSingleThreadExecutor()
        private var pre: Pair<Long, java.util.concurrent.Future<PcmSource?>>? = null

        private fun prefetch(after: PlayItem) {
            discardPrefetch()
            val nx = gaplessAfter(after.id, false) ?: return
            pre = nx.id to prefetchExec.submit(java.util.concurrent.Callable<PcmSource?> {
                if (stopFlag) null else runCatching { open(nx, 0) }.getOrNull()
            })
        }

        private fun takePrefetched(nx: PlayItem): PcmSource? {
            val p = pre ?: return null
            pre = null
            if (p.first != nx.id) {
                discard(p.second)
                return null
            }
            return runCatching { p.second.get() }.getOrNull()
        }

        private fun discardPrefetch() {
            val p = pre ?: return
            pre = null
            discard(p.second)
        }

        /** 使わない先読みは、開き終わってから閉じる */
        private fun discard(f: java.util.concurrent.Future<PcmSource?>) {
            runCatching { prefetchExec.execute { runCatching { f.get()?.close() } } }
        }
    }

    private class WavInfo(val enc: Int, val channels: Int, val rate: Int, val bits: Int, val align: Int, val dataLen: Long)

    private fun readFully(inp: java.io.InputStream, b: ByteArray, n: Int): Int {
        var off = 0
        while (off < n) {
            val r = inp.read(b, off, n - off)
            if (r < 0) break
            off += r
        }
        return off
    }

    private fun skipFully(inp: java.io.InputStream, n0: Long) {
        var n = n0
        val tmp = ByteArray(8192)
        while (n > 0) {
            val s = inp.skip(n)
            if (s > 0) { n -= s; continue }
            val r = inp.read(tmp, 0, minOf(tmp.size.toLong(), n).toInt())
            if (r < 0) return
            n -= r
        }
    }

    /** WAV のヘッダーを読み、data チャンクの先頭まで進める。扱えない形式なら null */
    /** WAV を直接読めなかった理由(ログ用) */
    @Volatile private var lastWavReason = ""

    private fun parseWav(inp: java.io.InputStream): WavInfo? {
        lastWavReason = "header"
        val iso = Charsets.ISO_8859_1
        fun le16(b: ByteArray, i: Int) = (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)
        fun le32(b: ByteArray, i: Int): Long = (le16(b, i).toLong()) or (le16(b, i + 2).toLong() shl 16)
        val h = ByteArray(12)
        if (readFully(inp, h, 12) < 12) return null
        if (String(h, 0, 4, iso) != "RIFF" || String(h, 8, 4, iso) != "WAVE") return null
        var tag = 0; var ch = 0; var sr = 0; var bits = 0; var align = 0
        var haveFmt = false
        val ck = ByteArray(8)
        while (true) {
            if (readFully(inp, ck, 8) < 8) return null
            val id = String(ck, 0, 4, iso)
            val len = le32(ck, 4)
            when (id) {
                "fmt " -> {
                    if (len < 16 || len > 4096) return null
                    val f = ByteArray(len.toInt())
                    if (readFully(inp, f, f.size) < f.size) return null
                    if (len % 2 == 1L) skipFully(inp, 1)
                    tag = le16(f, 0); ch = le16(f, 2); sr = le32(f, 4).toInt(); align = le16(f, 12); bits = le16(f, 14)
                    if (tag == 0xFFFE && len >= 26) tag = le16(f, 24)
                    haveFmt = true
                }
                "data" -> {
                    lastWavReason = "tag=$tag ch=$ch rate=$sr bits=$bits align=$align"
                    if (!haveFmt) return null
                    val enc = when {
                        tag == 1 && bits == 8 -> AFormat.ENCODING_PCM_8BIT
                        tag == 1 && bits == 16 -> AFormat.ENCODING_PCM_16BIT
                        tag == 1 && bits == 24 -> AFormat.ENCODING_PCM_24BIT_PACKED
                        tag == 1 && bits == 32 -> AFormat.ENCODING_PCM_32BIT
                        tag == 3 && bits == 32 -> AFormat.ENCODING_PCM_FLOAT
                        else -> return null
                    }
                    lastWavReason = "tag=$tag ch=$ch rate=$sr bits=$bits align=$align"
                    if (ch !in 1..2 || sr <= 0 || align != ch * bits / 8) return null
                    return WavInfo(enc, ch, sr, bits, align, len)
                }
                else -> skipFully(inp, len + (len and 1L))
            }
        }
    }

    private inner class CdStream(
        val d: UsbScsiDrive,
        val firstItem: PlayItem,
        val firstTrack: TocTrack,
        val baseSector: Int,
        val startPaused: Boolean,
    ) : Thread("cd-play") {
        @Volatile private var stopFlag = false
        // 出力はスレッドの中で作る(USB DAC の準備で画面が止まらないように)
        @Volatile private var out: PcmOut? = null
        @Volatile private var paused = startPaused
        val seg = Segments().also { it.baseMs = baseSector * 1000L / 75 }

        fun head(): Long = out?.headFrames() ?: 0L

        fun positionMs(): Long = seg.baseMs + (head() - seg.startFrame).coerceAtLeast(0L) * 1000L / 44100L

        fun pauseAudio() { paused = true; out?.pause() }
        fun resumeAudio() { paused = false; out?.play() }

        fun halt() {
            stopFlag = true
            out?.pause()
        }

        private fun readSafe(lba: Int, n: Int): ByteArray {
            for (a in 0 until 2) {
                try {
                    val r = d.readCd(lba, n, false)
                    if (r.size >= n * 2352) return r
                } catch (e: Exception) {
                    if (stopFlag) break
                }
            }
            return ByteArray(n * 2352)
        }

        private fun endOf(t: TocTrack) = if (leadOut > 0) minOf(t.endLba, leadOut) else t.endLba

        override fun run() {
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO) }
            runCatching { d.setSpeed(cdSpeedX * 176) }
            var item = firstItem
            var end = endOf(firstTrack)
            var lba = firstTrack.startLba + baseSector
            try {
                val o = openOutput(44100, 2, 16)
                out = o
                if (stopFlag) return
                if (!paused) o.play()
                while (!stopFlag && !o.failed) {
                    while (!stopFlag && !o.failed && lba < end) {
                        val n = minOf(27, end - lba)
                        val data = readSafe(lba, n)
                        o.write(java.nio.ByteBuffer.wrap(data, 0, n * 2352), AFormat.ENCODING_PCM_16BIT) { stopFlag }
                        lba += n
                    }
                    if (stopFlag || o.failed) break
                    // ギャップレス: 次の曲も CD の曲なら、そのまま読み続ける
                    val nx = gaplessAfter(item.id, true) ?: break
                    val t = nx.cdTrack ?: break
                    seg.pending.add(Switch(nx, o.framesWritten, 0L, nx.durationMs))
                    item = nx
                    lba = t.startLba
                    end = endOf(t)
                }
                if (o.failed) {
                    if (!stopFlag) main.post { if (cd === this) recoverOutput() }
                    return
                }
                o.flushTail { stopFlag }
                while (!stopFlag && !o.failed && o.headFrames() < o.framesWritten) Thread.sleep(50)
                if (!stopFlag) main.post { if (cd === this) { applySwitches(this, seg, Long.MAX_VALUE); next(true) } }
            } catch (e: Exception) {
                // 停止・切断時。出力を開けなかったときなどは、再生中の表示のまま止まらないよう一時停止にする
                if (!stopFlag) {
                    AudioEngine.log("cd: playback error: ${e.javaClass.simpleName}: ${e.message}")
                    main.post { if (cd === this) pause() }
                }
            } finally {
                out?.release()
            }
        }
    }
}
