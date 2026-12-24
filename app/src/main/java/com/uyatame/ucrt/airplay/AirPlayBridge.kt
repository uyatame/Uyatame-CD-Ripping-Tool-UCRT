package com.uyatame.ucrt.airplay

import android.content.Context
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.uyatame.ucrt.player.PlayItem
import com.uyatame.ucrt.player.PlayerController
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * アプリ側と core の AirPlay 受信機をつなぐ配線。
 * UcrtApp.onCreate から受信機 (RTSP + mDNS) を起動し、MainViewModel が
 * PlayerController を教えてくれたら、受信した音声を通常の再生として流す。
 * 音量 (SET_PARAMETER volume:) はデコーダーのゲインへ、DACP メタデータは
 * 再生中の曲の表示へ反映する。
 */
object AirPlayBridge {

    private const val TAG = "UCRT-AirPlay"

    /** 受信機名の初期値 (設定で変更できる)。 */
    const val DEFAULT_NAME = "UCRT"

    /** 設定で決まった受信機名。 */
    @Volatile
    private var desiredName = DEFAULT_NAME

    /** 受信の状態 (詳細画面の表示用)。 */
    enum class Status { OFF, WAITING, CONNECTED, PLAYING, NO_PERMISSION, NO_NETWORK }

    var status by mutableStateOf(Status.OFF)
        private set

    /** この受信機が待ち受けている LAN のアドレス (詳細画面の表示用。iPhone と同じネットワークか確かめるため)。 */
    var lanAddress by mutableStateOf("")
        private set

    /** 設定で「使う」になっているか (ネットワークが変わったときに起動し直すかを決める)。 */
    @Volatile
    private var wanted = false

    /** 今の受信機が使っているアドレス。 */
    @Volatile
    private var currentIp: InetAddress? = null

    private var netCallback: android.net.ConnectivityManager.NetworkCallback? = null
    private val recheckRunnable = Runnable { kotlin.concurrent.thread(name = "airplay-recheck") { recheck() } }

    /** 送信元の名前(iPhone の名前など。分からなければ空)。再生画面の音質の表示に使う */
    @Volatile var senderName: String = ""
        private set

    /** 再生画面の音質の表示: AirPlay "送信元の名前" */
    fun qualityLabel(): String = if (senderName.isNotEmpty()) "AirPlay \"$senderName\"" else "AirPlay"

    /**
     * 受信を自動でオフにするとき(接続の無いまま 10 分たった)に呼ぶ。設定をオフにするのは呼び出し側(MainViewModel)。
     * 引数は理由(画面に出す文)
     */
    @Volatile var onAutoOff: ((String) -> Unit)? = null

    /** 接続の無い待機が続いたら受信をオフにするまでの時間(ミリ秒) */
    const val IDLE_OFF_MS = 10L * 60 * 1000

    /** 待機(接続が無い)になった時刻(0 なら待機していない) */
    @Volatile private var waitingSince = 0L

    /** 待機が続いているかを 30 秒ごとに見る */
    private val idleCheck = object : Runnable {
        override fun run() {
            if (receiver == null) { waitingSince = 0L; return }
            val now = android.os.SystemClock.elapsedRealtime()
            if (status == Status.WAITING) {
                if (waitingSince == 0L) waitingSince = now
                else if (now - waitingSince >= IDLE_OFF_MS) {
                    waitingSince = 0L
                    Log.i(TAG, "no AirPlay connection for 10 minutes; turning the receiver off")
                    onAutoOff?.invoke(com.uyatame.ucrt.S(com.uyatame.ucrt.R.string.airplay_auto_off_idle))
                    return
                }
            } else {
                waitingSince = 0L
            }
            mainHandler.postDelayed(this, 30_000)
        }
    }

    /** 出力を開き直すきっかけ(ログ用。次に PlayerController が AirPlay の音を開いたときに出す) */
    @Volatile var openReason: String = "start"

    /** 接続元の表示 (IP アドレス)。 */
    var clientLabel by mutableStateOf("")
        private set

    /** 受信中の曲の表示 (詳細画面用)。 */
    var nowTitle by mutableStateOf("")
        private set

    var nowArtist by mutableStateOf("")
        private set

    /** AirPlay の PlayItem を見分けるための URI。 */
    private val AIRPLAY_URI: Uri = Uri.parse("ucrt-airplay://live")

    private val mainHandler = Handler(Looper.getMainLooper())

    private var receiver: AirPlayReceiver? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    /** 受信して鳴らしている間だけ、Wi-Fi の省電力を抑える(省電力で音がまとめて届き、途切れの元になるため) */
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: android.os.PowerManager.WakeLock? = null

    @Volatile
    private var appContext: Context? = null

    // 最後に受けたカバー画像 (ArtLoader のキーと、保存先ファイルの URI)。
    @Volatile
    private var artKey: String? = null

    @Volatile
    private var artUri: String? = null

    @Volatile
    private var player: PlayerController? = null

    @Volatile
    private var activeDecoder: AirPlayPcmDecoder? = null

    @Volatile
    private var playbackActive = false

    /** 最後に受けた音量の倍率 (デコーダーがまだ無いときのために覚えておく)。 */
    @Volatile
    private var lastGain = 1.0

    // 最後に受けたメタデータ (再生開始前でも届くことがある)。
    @Volatile
    private var metaTitle: String? = null

    // 送信元が知らせる再生位置 (progress: 始まり/いま/終わり の RTP 時刻)。経過時間と曲の長さの表示に使う
    private val progressLock = Any()
    private var progressPosMs = 0L
    private var progressTickAt = 0L
    @Volatile
    private var progressDurMs = 0L

    @Volatile
    private var metaArtist: String? = null

    @Volatile
    private var metaAlbum: String? = null

    /** MainViewModel が PlayerController を作ったら呼ぶ。 */
    fun attachPlayer(p: PlayerController) {
        player = p
    }

    /** AirPlay 2 として受ける(HomeKit のペアリング・バッファ再生)。false なら以前と同じ AirPlay 1 だけ */
    @Volatile private var airplay2Wanted: Boolean = true

    /** 受信の様子(途切れ・捨てた回数・パケットの抜け)を、アプリのログにも出す(実機で調べるため) */
    private fun appLog(msg: String) {
        Log.d(TAG, msg)
        com.uyatame.ucrt.player.AudioEngine.log("airplay: $msg")
    }

    /**
     * PlayerController の AirPlaySource が再生を始めるときに呼ぶ。
     * 受信中の PCM キューにつながる新しいデコーダーを返す。
     */
    @Synchronized
    internal fun newPcmDecoder(): AirPlayPcmDecoder? {
        val r = receiver ?: return null
        val dec = AirPlayPcmDecoder(r.stream.pcmFrames, log = { appLog(it) })
        dec.gain = lastGain
        activeDecoder = dec
        mainHandler.post { if (playbackActive) holdWifi(true) }
        return dec
    }

    @Synchronized
    fun start(context: Context) {
        if (receiver != null) return
        try {
            val app = context.applicationContext
            appContext = app
            AirPlayDacp.attach(app)
            // Android 17 から(このアプリは 17 向け)、同じネットワークの機器とのやり取りには許可が要る。
            // 許可が無いと待ち受けはできても iPhone からの問い合わせが届かず、一覧に出ない
            if (!com.uyatame.ucrt.player.cast.CastManager.hasLocalNetwork(app)) {
                status = Status.NO_PERMISSION
                Log.w(TAG, "local network permission not granted; AirPlay receiver not started")
                return
            }
            val identity = AirPlayIdentity.loadOrCreate(File(app.filesDir, "airplay_key.bin"))
            // Android は本当の MAC を隠すので、GoAirPlay (Termux) と同じく
            // identity から安定したデバイス ID を導く。
            val deviceId = AirPlayReceiver.deviceIdFor(identity, null)
            val listener = object : AirPlayListener {
                override fun onVolumeDb(db: Double) {
                    val g = if (db <= -144.0) 0.0 else Math.pow(10.0, db / 20.0)
                    lastGain = g
                    activeDecoder?.gain = g
                    Log.d(TAG, "volume $db dB -> gain $g")
                }

                override fun onTeardown(session: AirPlaySession) {
                    Log.d(TAG, "TEARDOWN from ${session.remoteAddress}")
                    AirPlayDacp.clear()
                    if (receiver != null) status = Status.WAITING
                    clientLabel = ""
                    nowTitle = ""
                    nowArtist = ""
                    mainHandler.post { stopPlayback() }
                }

                override fun onStreamKeyReady(session: AirPlaySession) {
                    Log.d(TAG, "stream key ready")
                    session.senderName?.let { senderName = it }
                }

                override fun onAudioStreamConfigured(session: AirPlaySession) {
                    Log.d(TAG, "audio stream ct=${session.streamCt} spf=${session.streamSpf}")
                    status = Status.PLAYING
                    mainHandler.post { startPlayback() }
                }

                override fun onMetadataPlist(session: AirPlaySession, body: ByteArray) {
                    val tags = DmapParser.parse(body)
                    val t = DmapParser.title(tags)
                    if (t != null) {
                        metaTitle = t
                        metaArtist = DmapParser.artist(tags) ?: metaArtist
                        metaAlbum = DmapParser.album(tags) ?: metaAlbum
                        nowTitle = t
                        nowArtist = metaArtist ?: ""
                    } else {
                        Log.d(TAG, "metadata without title: ${body.size}B tags=${tags.keys}")
                    }
                    Log.d(TAG, "metadata: $metaTitle / $metaArtist / $metaAlbum")
                    mainHandler.post { applyMetadata() }
                }

                override fun onArtwork(session: AirPlaySession, contentType: String, body: ByteArray) {
                    val app = appContext ?: return
                    if (body.isEmpty()) return
                    try {
                        val key = "airplay-" + java.security.MessageDigest.getInstance("SHA-1")
                            .digest(body).joinToString("") { "%02x".format(it) }.substring(0, 16)
                        val dir = File(app.cacheDir, "airplay").also { it.mkdirs() }
                        val f = File(dir, "$key.jpg")
                        if (!f.exists()) f.writeBytes(body)
                        // 前の曲のジャケットは消す(たまり続けないように。今のものだけ残す)
                        dir.listFiles()?.forEach { if (it.name != f.name) runCatching { it.delete() } }
                        artKey = key
                        // (下でメインスレッドが動く前に、停止で消されることがあるので、手元の値を使う)
                        val uri = Uri.fromFile(f).toString()
                        artUri = uri
                        Log.d(TAG, "artwork: $contentType ${body.size}B key=$key")
                        mainHandler.post {
                            val p = player
                            if (p != null && isAirPlayCurrent(p)) p.updateCurrentArt(key, uri)
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "artwork save failed: ${e.message}")
                    }
                }

                override fun onSetParameterOther(session: AirPlaySession, contentType: String?, body: ByteArray) {
                    if (body.isEmpty()) return
                    if (contentType == "text/parameters") {
                        // progress は曲の始めや位置が変わったときに届く(頻繁なのでログには残さない)
                        Progress.parse(String(body, Charsets.US_ASCII))?.let { setProgress(it) }
                        return
                    }
                    Log.d(TAG, "other SET_PARAMETER: ct=$contentType size=${body.size}")
                }

                override fun onClientVerified(session: AirPlaySession) {
                    Log.i(TAG, "client verified: ${session.remoteAddress}")
                    status = Status.CONNECTED
                    clientLabel = session.remoteAddress.substringAfterLast('/').substringBefore(':')
                }

                override fun onPauseRequest(session: AirPlaySession) {
                    openReason = "resume after pause"
                    mainHandler.post {
                        val p = player
                        // (送信元からの指示なので、送信元へは送り返さない)
                        if (p != null && isAirPlayCurrent(p)) fromSender { p.pause() }
                    }
                }

                override fun onRecordRequest(session: AirPlaySession) {
                    openReason = "resume from sender (RECORD)"
                    mainHandler.post {
                        val p = player
                        if (p != null && isAirPlayCurrent(p)) fromSender { p.resume() }
                    }
                }

                override fun onAudioStart(session: AirPlaySession) {
                    // AirPlay 1 の送信元は、一時停止から戻るときに RECORD を送らず、音声だけを送り始めることがある。
                    // UCRT のボタンで一時停止したあと iPhone で再生すると、以前は無音のままだった
                    mainHandler.post {
                        val p = player ?: return@post
                        if (!isAirPlayCurrent(p) || p.isPlaying) return@post
                        // (一時停止した直後に届くのは、送信元が止まる前に送った残り)
                        if (android.os.SystemClock.elapsedRealtime() - localPauseAt < LOCAL_PAUSE_GUARD_MS) return@post
                        openReason = "audio from sender started again"
                        fromSender { p.resume() }
                    }
                }

                override fun onFlushRequest(session: AirPlaySession) {
                    Log.d(TAG, "FLUSH (queue cleared by receiver)")
                }
            }
            // LAN(Wi-Fi・有線)の IPv4 だけで待ち受ける。LAN につながっていなければ起動しない
            val ip = pickLanIp()
            if (ip == null) {
                status = Status.NO_NETWORK
                Log.w(TAG, "no LAN IPv4 found; AirPlay receiver not started")
                return
            }
            // 識別子(pi)は、この端末の鍵から作る(端末ごとに違い、入れ直すまで変わらない)
            val pi = java.util.UUID.nameUUIDFromBytes(identity.edPublicBytes).toString()
            // 受信の統計([rtp] で始まる行)はアプリのログにも出す。ほかの行は logcat だけ
            val r = AirPlayReceiver(
                identity, desiredName, deviceId, listener,
                // (再開・曲送り・位置合わせ([sync]・FLUSH など)も、どの開き直しが何のきっかけか分かるように出す)
                {
                    if ((it.startsWith("[rtp] ") && it.contains(" packets, ")) || it.startsWith("[sync]") ||
                        it.startsWith("[ap2]") || it.startsWith("[hap]") || it.startsWith("[pair-") || it.startsWith("[setup]") ||
                        it.startsWith("[fp") || it.startsWith("[conn] from") || it.contains("refused") ||
                        it.startsWith("[conn] FLUSH") || it.startsWith("[conn] RECORD") || it.startsWith("[conn] PAUSE") ||
                        it.startsWith("[conn] TEARDOWN") || it.startsWith("[ntp]") || it.startsWith("[rtp] data server") ||
                        // (つながらないときに調べられるよう、送信元からの命令も出す。毎秒届くものは除く)
                        (it.startsWith("[conn] ") && !it.contains("SET_PARAMETER") && !it.contains("GET_PARAMETER") && !it.contains("/feedback") && !it.contains("POST /command"))
                    ) appLog(it) else Log.d(TAG, it)
                },
                ip, pi,
                airplay2 = airplay2Wanted,
                packetDecoder = { ct, spf ->
                    when (ct) {
                        2 -> AlacPacketDecoder(spf)
                        4 -> try { AacPacketDecoder(spf) } catch (e: Exception) {
                            appLog("[ap2] AAC decoder unavailable: ${e.message}")
                            null
                        }
                        else -> null
                    }
                },
            )
            var startedReceiver: AirPlayReceiver? = null
            try {
                val wifi = app.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                if (wifi != null) {
                    multicastLock = wifi.createMulticastLock("ucrt-airplay").apply {
                        setReferenceCounted(false)
                        acquire()
                    }
                }

                r.onRemoteFailed = { AirPlayDacp.send(it.dacp) }
                r.start()
                startedReceiver = r
                r.startAdvertising(ip)
            } catch (e: Exception) {
                runCatching { startedReceiver?.stop() }
                runCatching { multicastLock?.let { if (it.isHeld) it.release() } }
                multicastLock = null
                throw e
            }
            // 前回のジャケットの一時ファイルを片付ける
            clearArtCache(app)
            receiver = r
            currentIp = ip
            lanAddress = ip.hostAddress ?: ""
            status = Status.WAITING
            // 接続の無い待機が 10 分続いたら、受信をオフにする
            waitingSince = 0L
            mainHandler.removeCallbacks(idleCheck)
            mainHandler.post(idleCheck)
            Log.i(TAG, "AirPlay receiver started (name=$desiredName, deviceId=$deviceId, ip=${ip?.hostAddress})")
        } catch (e: Exception) {
            status = Status.OFF
            Log.w(TAG, "AirPlay receiver failed to start: ${e.message}")
        }
    }

    /** 受信機を止める (再生中なら再生も止める)。 */
    @Synchronized
    fun stop() {
        mainHandler.removeCallbacks(idleCheck)
        waitingSince = 0L
        val r = receiver
        receiver = null
        if (r != null) {
            try {
                r.stop()
            } catch (e: Exception) {
                Log.w(TAG, "receiver stop failed: ${e.message}")
            }
        }
        multicastLock?.let { lock ->
            try {
                if (lock.isHeld) lock.release()
            } catch (e: Exception) {
                Log.w(TAG, "multicast lock release failed: ${e.message}")
            }
        }
        multicastLock = null
        AirPlayDacp.clear()
        appContext?.let { clearArtCache(it) }
        currentIp = null
        lanAddress = ""
        status = Status.OFF
        clientLabel = ""
        nowTitle = ""
        nowArtist = ""
        mainHandler.post { stopPlayback() }
        Log.i(TAG, "AirPlay receiver stopped")
    }

    /**
     * 設定 (使うか・受信機名) を受信機へ反映する。設定が流れてくるたびに呼ばれるので、
     * 変わったときだけ起動・停止・再起動する。
     */
    @Synchronized
    fun applySettings(context: Context, enabled: Boolean, name: String, airplay2: Boolean = true) {
        // (mDNS の名前の上限に収める。受信機の側でも同じに切るので、比べても毎回作り直さない)
        desiredName = truncateUtf8(name.trim().ifEmpty { DEFAULT_NAME }, NAME_MAX_BYTES)
        airplay2Wanted = airplay2
        wanted = enabled
        if (!enabled) {
            unwatchNetwork(context)
            if (receiver != null) stop()
            status = Status.OFF
            return
        }
        watchNetwork(context)
        val r = receiver
        if (r == null) {
            start(context)
        } else if (r.receiverName != desiredName || r.airplay2 != airplay2Wanted) {
            appLog("receiver settings changed; restarting as AirPlay ${if (airplay2Wanted) 2 else 1}")
            stop()
            start(context)
        }
    }

    /**
     * 許可やネットワークが変わったら呼ぶ。止まっていれば起動し、アドレスが変わっていれば
     * 起動し直し、同じなら mDNS の広告だけやり直す(Wi-Fi のつなぎ直しでマルチキャストの参加が外れるため)。
     */
    @Synchronized
    fun recheck() {
        val ctx = appContext ?: return
        if (!wanted) return
        val r = receiver
        if (r == null) {
            start(ctx)
            return
        }
        val ip = pickLanIp()
        when {
            ip == null -> {
                stop()
                status = Status.NO_NETWORK
            }
            ip != currentIp -> {
                Log.i(TAG, "LAN address changed ${currentIp?.hostAddress} -> ${ip.hostAddress}; restarting receiver")
                stop()
                start(ctx)
            }
            else -> runCatching { r.restartAdvertising(ip) }.onFailure { Log.w(TAG, "re-advertise failed: ${it.message}") }
        }
    }

    /** 手動で受信機を起動し直す(詳細画面のボタン)。 */
    fun restart(context: Context) {
        appContext = context.applicationContext
        kotlin.concurrent.thread(name = "airplay-restart") {
            synchronized(this) {
                if (!wanted) return@synchronized
                if (receiver != null) stop()
                start(context)
            }
        }
    }

    /** Wi-Fi・有線のつながり方が変わったら、少し待ってから [recheck] する(続けて届く通知をまとめる)。 */
    private fun watchNetwork(context: Context) {
        if (netCallback != null) return
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return
        appContext = context.applicationContext
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) = schedule()
            override fun onLost(network: android.net.Network) = schedule()
            override fun onLinkPropertiesChanged(network: android.net.Network, lp: android.net.LinkProperties) = schedule()
            private fun schedule() {
                mainHandler.removeCallbacks(recheckRunnable)
                mainHandler.postDelayed(recheckRunnable, 2000)
            }
        }
        val req = android.net.NetworkRequest.Builder()
            .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
            .build()
        try {
            cm.registerNetworkCallback(req, cb)
            netCallback = cb
        } catch (e: Exception) {
            Log.w(TAG, "network callback failed: ${e.message}")
        }
    }

    private fun unwatchNetwork(context: Context) {
        val cb = netCallback ?: return
        netCallback = null
        mainHandler.removeCallbacks(recheckRunnable)
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
    }

    private fun isAirPlayCurrent(p: PlayerController): Boolean =
        p.current?.uri?.scheme == "ucrt-airplay"

    /** 受けたまま、端末のほかの曲へ移ったとき、端末を起こし続けない(1 分ごとに確かめる。AirPlay の曲に戻ったら、また抑える) */
    private val lockCheck = object : Runnable {
        override fun run() {
            if (!playbackActive) return
            val p = player ?: return
            holdWifi(isAirPlayCurrent(p))
            mainHandler.postDelayed(this, 60_000)
        }
    }

    /** SETUP が済んだら、AirPlay を 1 曲の再生として始める (メインスレッドで呼ぶ)。 */
    private fun startPlayback() {
        val p = player ?: run {
            Log.w(TAG, "player not attached yet; cannot start playback")
            return
        }
        if (playbackActive && isAirPlayCurrent(p)) return
        playbackActive = true
        val item = PlayItem(
            title = metaTitle ?: "AirPlay",
            artist = metaArtist ?: "",
            album = metaAlbum ?: "",
            durationMs = 0,
            uri = AIRPLAY_URI,
            artKey = artKey,
            artCoverUri = artUri,
        )
        openReason = "new stream (SETUP)"
        p.playFiles(listOf(item), 0)
        holdWifi(true)
        mainHandler.removeCallbacks(lockCheck)
        mainHandler.postDelayed(lockCheck, 60_000)
        Log.i(TAG, "AirPlay playback started")
    }

    /** TEARDOWN が来たら再生を止める (メインスレッドで呼ぶ)。 */
    private fun stopPlayback() {
        playbackActive = false
        holdWifi(false)
        val p = player
        if (p != null && isAirPlayCurrent(p)) {
            p.stop()
        }
        activeDecoder?.close()
        activeDecoder = null
        metaTitle = null
        metaArtist = null
        metaAlbum = null
        artKey = null
        artUri = null
        clearProgress()
    }

    /** progress: の 3 つの RTP 時刻(44.1kHz)。曲の長さと経過時間にする */
    data class Progress(val positionMs: Long, val durationMs: Long) {
        companion object {
            fun parse(text: String): Progress? {
                val line = text.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("progress:", ignoreCase = true) } ?: return null
                val v = line.substringAfter(':').trim().split('/').mapNotNull { it.trim().toLongOrNull() }
                if (v.size != 3) return null
                // RTP 時刻は 32 ビットで一周するので、差で求める
                fun diff(a: Long, b: Long): Long = ((b - a) and 0xFFFFFFFFL)
                val dur = diff(v[0], v[2])
                if (dur <= 0 || dur > 44100L * 60 * 60 * 24) return null
                val pos = diff(v[0], v[1]).let { if (it > dur) 0L else it }
                return Progress(pos * 1000L / 44100L, dur * 1000L / 44100L)
            }
        }
    }

    private fun setProgress(p: Progress) {
        synchronized(progressLock) {
            progressPosMs = p.positionMs
            progressTickAt = android.os.SystemClock.elapsedRealtime()
            progressDurMs = p.durationMs
        }
    }

    private fun clearProgress() {
        synchronized(progressLock) {
            progressPosMs = 0L
            progressDurMs = 0L
        }
    }

    /** 送信元が知らせた曲の長さ(知らせが無ければ 0) */
    val progressDurationMs: Long get() = progressDurMs

    /**
     * いまの経過時間(送信元が最後に知らせた位置から、鳴らしている間だけ進める)。知らせが無ければ -1。
     * 定期的に呼ぶ前提(止めている間は進めない)。
     */
    fun progressPositionMs(playing: Boolean): Long = synchronized(progressLock) {
        if (progressDurMs <= 0) return -1L
        val now = android.os.SystemClock.elapsedRealtime()
        if (playing) progressPosMs += now - progressTickAt
        progressTickAt = now
        progressPosMs.coerceIn(0L, progressDurMs)
    }

    /** こちらで一時停止した時刻(elapsedRealtime) */
    @Volatile private var localPauseAt = 0L
    private const val LOCAL_PAUSE_GUARD_MS = 1500L

    /** 送信元からの指示でこちらを動かしている間(送信元へ同じ命令を送り返さないため。メインスレッドだけで使う) */
    private var senderDriven = false

    private inline fun fromSender(block: () -> Unit) {
        senderDriven = true
        try { block() } finally { senderDriven = false }
    }

    /**
     * 再生画面・通知・イヤホンのボタンを、送信元(iPhone など)の操作として送る(PlayerController から呼ぶ)。
     * [command] は play・pause・nextitem・previtem。送れたら true
     */
    fun remote(command: String): Boolean {
        if (command == "pause") localPauseAt = android.os.SystemClock.elapsedRealtime()
        if (senderDriven) return false
        // AirPlay 2 の送信元には、イベントの接続で送る。使えなければ AirPlay 1 と同じ方法(DACP)で
        val c = MediaCommand.of(command)
        if (c != null && receiver?.sendRemote(c) == true) return true
        return AirPlayDacp.send(command)
    }

    /** AirPlay で受けている音を、いま鳴らしているか */
    val receiving: Boolean get() = playbackActive

    /** Wi-Fi の省電力を抑える・戻す(Android 10 からは低遅延のモード。画面が点いている間に効く) */
    private fun holdWifi(on: Boolean) {
        try {
            if (on) {
                if (wifiLock?.isHeld == true) return
                val wm = appContext?.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
                @Suppress("DEPRECATION")
                val mode = if (android.os.Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
                wifiLock = wm.createWifiLock(mode, "ucrt-airplay-rx").apply {
                    setReferenceCounted(false)
                    acquire()
                }
                // 受けている間は CPU も眠らせない(画面を消しても、届いた音を取りこぼさないように)
                if (wakeLock?.isHeld != true) {
                    val pm = appContext?.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
                    wakeLock = pm?.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "ucrt:airplay-rx")?.apply {
                        setReferenceCounted(false)
                        acquire(12 * 60 * 60 * 1000L)
                    }
                }
            } else {
                wifiLock?.let { if (it.isHeld) it.release() }
                wifiLock = null
                wakeLock?.let { if (it.isHeld) it.release() }
                wakeLock = null
            }
        } catch (e: Exception) {
            Log.w(TAG, "wifi lock failed: ${e.message}")
        }
    }

    /** メタデータを再生中の曲の表示へ反映する (メインスレッドで呼ぶ)。 */
    private fun applyMetadata() {
        val p = player ?: return
        if (!isAirPlayCurrent(p)) return
        p.updateCurrentMetadata(metaTitle ?: "AirPlay", metaArtist ?: "", metaAlbum ?: "")
    }

    /** GoAirPlay の pickLANInterface と同じ優先度で LAN の IPv4 を選ぶ。 */
    /** ジャケットの一時ファイル(cacheDir/airplay)を消す */
    private fun clearArtCache(ctx: Context) {
        runCatching { File(ctx.cacheDir, "airplay").deleteRecursively() }
    }

    /**
     * 待ち受ける LAN の IPv4(Wi-Fi・有線・テザリングの、家庭や会社の中のアドレスだけ)。
     * モバイル回線(rmnet など)や VPN のアドレスは使わない。見つからなければ null
     */
    private fun pickLanIp(): InetAddress? {
        var best: InetAddress? = null
        var bestScore = -1
        val ifaces = NetworkInterface.getNetworkInterfaces() ?: return null
        for (nif in ifaces) {
            if (!nif.isUp || nif.isLoopback || nif.isVirtual || nif.isPointToPoint) continue
            val n = nif.name.lowercase()
            // モバイル回線・VPN のインターフェースは使わない
            if (n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("tun") || n.startsWith("ppp") || n.startsWith("ipsec")) continue
            // Wi-Fi・有線を一番に、テザリング(自分が親機)はその次にする(テザリングを入れたまま
            // Wi-Fi にもつないでいると、iPhone のいない側で待ってしまうため)
            val lan = when {
                n.startsWith("wlan") || n.startsWith("eth") -> 20
                n.startsWith("ap") || n.startsWith("swlan") || n.startsWith("rndis") -> 10
                else -> 0
            }
            for (addr in nif.inetAddresses) {
                if (addr !is Inet4Address || addr.isLoopbackAddress) continue
                val b = addr.address
                val priv = when {
                    (b[0].toInt() and 0xFF) == 192 && (b[1].toInt() and 0xFF) == 168 -> 3
                    (b[0].toInt() and 0xFF) == 10 -> 2
                    (b[0].toInt() and 0xFF) == 172 && (b[1].toInt() and 0xFF) in 16..31 -> 1
                    else -> -1
                }
                // 家庭や会社の中のアドレス(プライベートアドレス)だけ
                if (priv < 0) continue
                val score = priv + lan
                if (score > bestScore) {
                    bestScore = score
                    best = addr
                }
            }
        }
        return best
    }
}
