package com.uyatame.ucrt.airplay

import android.content.Context
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.uyatame.ucrt.player.Decoders
import com.uyatame.ucrt.player.PcmDecoder
import com.uyatame.ucrt.player.PlayItem
import com.uyatame.ucrt.player.PlayerController
import java.net.Inet4Address
import java.net.NetworkInterface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors

/**
 * アプリ側と core の AirPlay 送信 (AirPlaySender / LiveAirPlayStreamer) の配線。
 * キャストシートから _raop._tcp を NSD で探し、選ばれた受信機へ再生中の曲を
 * デコードして送る。発見の作法は CastManager (Chromecast) と揃えてある。
 */
object AirPlaySendBridge {

    private const val TAG = "UCRT-AirPlaySend"
    private const val SERVICE_TYPE = "_raop._tcp"

    class Device(val id: String, val name: String, val model: String, val host: String, val port: Int)

    var devices by mutableStateOf<List<Device>>(emptyList())
        private set

    var connected by mutableStateOf<Device?>(null)
        private set

    var connecting by mutableStateOf<Device?>(null)
        private set

    /** 送信音量 (0..1)。dB へは -30..0 に線形変換する (0.7 で -9 dB)。 */
    var volume by mutableStateOf(0.7f)
        private set

    var lastError by mutableStateOf<String?>(null)
        private set

    val active: Boolean get() = connected != null

    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "airplay-send").apply { isDaemon = true }
    }

    @Volatile
    private var player: PlayerController? = null

    @Volatile
    private var sender: AirPlaySender? = null

    @Volatile
    private var streamer: LiveAirPlayStreamer? = null
    private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null
    /** 画面が消えても送り続けるために CPU を眠らせない(端末で鳴らしていない送信中は、音の出力が CPU を起こしてくれない) */
    private var wakeLock: android.os.PowerManager.WakeLock? = null
    private var multicastLock: android.net.wifi.WifiManager.MulticastLock? = null
    /** 曲を最後まで送り切って次の曲へ進むところ(このときは FLUSH しない。受信機に溜まった前の曲の終わりを捨てないように) */
    @Volatile private var seamlessNext = false

    /** 送信中は Wi-Fi を眠らせない (省電力で UDP が止まるのを防ぐ)。 */
    private fun acquireWifiLock(ctx: Context) {
        runCatching {
            val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
            @Suppress("DEPRECATION")
            val mode = if (android.os.Build.VERSION.SDK_INT >= 29) {
                android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            val lock = wm.createWifiLock(mode, "ucrt-airplay-send")
            lock.setReferenceCounted(false)
            lock.acquire()
            wifiLock = lock
        }
        // 受信機が操作の窓口(DACP)を mDNS で探す問い合わせを受けるため
        runCatching {
            if (multicastLock?.isHeld != true) {
                val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
                multicastLock = wm.createMulticastLock("ucrt-airplay-send-dacp").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
        runCatching {
            if (wakeLock?.isHeld != true) {
                val pm = ctx.applicationContext.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
                wakeLock = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "ucrt:airplay-send").apply {
                    setReferenceCounted(false)
                    acquire(12 * 60 * 60 * 1000L)
                }
            }
        }
    }

    private fun releaseWifiLock() {
        runCatching { wifiLock?.release() }
        wifiLock = null
        runCatching { multicastLock?.let { if (it.isHeld) it.release() } }
        multicastLock = null
        runCatching { wakeLock?.let { if (it.isHeld) it.release() } }
        wakeLock = null
    }

    fun attachPlayer(p: PlayerController) {
        player = p
    }

    // ---------- 発見 (NSD) ----------

    private var nsd: NsdManager? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private val resolveQueue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    /** この端末自身の IPv4 アドレス (自分の受信機を候補から外すため)。 */
    @Volatile
    private var ownAddrs: Set<String> = emptySet()

    private fun computeOwnAddrs(): Set<String> {
        val out = HashSet<String>()
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces.hasMoreElements()) {
                val addrs = ifaces.nextElement().inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address) addr.hostAddress?.let { out.add(it) }
                }
            }
        } catch (e: Exception) {
            // 取れなければフィルタなしで続ける。
        }
        return out
    }

    fun startDiscovery(ctx: Context) {
        if (discoveryListener != null) return
        ownAddrs = computeOwnAddrs()
        val manager = ctx.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        nsd = manager
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String?) {}
            override fun onDiscoveryStopped(serviceType: String?) {}
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {
                Log.w(TAG, "discovery failed ($errorCode)")
                // (始められなかった: 次に開いたとき、また探し始められるように)
                main.post { if (discoveryListener === this) discoveryListener = null }
            }

            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {}
            override fun onServiceFound(info: NsdServiceInfo) {
                main.post { resolveQueue.addLast(info); resolveNext() }
            }

            override fun onServiceLost(info: NsdServiceInfo) {
                main.post { devices = devices.filter { it.id != info.serviceName } }
            }
        }
        discoveryListener = listener
        try {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.w(TAG, "discoverServices failed: ${e.message}")
            discoveryListener = null
        }
    }

    fun stopDiscovery() {
        val listener = discoveryListener ?: return
        discoveryListener = null
        try {
            nsd?.stopServiceDiscovery(listener)
        } catch (e: Exception) {
            // 停止時の例外は無視する。
        }
        resolveQueue.clear()
        resolving = false
    }

    private fun resolveNext() {
        val manager = nsd ?: return
        if (resolving) return
        val info = resolveQueue.removeFirstOrNull() ?: return
        resolving = true
        try {
            @Suppress("DEPRECATION")
            manager.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(si: NsdServiceInfo?, errorCode: Int) {
                    main.post { resolving = false; resolveNext() }
                }

                override fun onServiceResolved(si: NsdServiceInfo) {
                    val host = si.host?.hostAddress
                    // 自分自身の受信機は送信先にしない (ループになるため)。
                    if (host != null && host in ownAddrs) {
                        main.post { resolving = false; resolveNext() }
                        return
                    }
                    if (host != null) {
                        val fullName = si.serviceName ?: host
                        val display = fullName.substringAfter('@', fullName)
                        val model = si.attributes["am"]?.let { String(it, Charsets.UTF_8) } ?: ""
                        val d = Device(fullName, display, model, host, si.port)
                        main.post {
                            devices = (devices.filter { it.id != d.id } + d).sortedBy { it.name }
                        }
                    }
                    main.post { resolving = false; resolveNext() }
                }
            })
        } catch (e: Exception) {
            resolving = false
            resolveNext()
        }
    }

    // ---------- 送信セッション ----------

    @Volatile
    private var sessionOn = false
    @Volatile
    private var streamThread: Thread? = null

    @Volatile
    private var feedThread: Thread? = null
    private val loadGen = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile
    private var loadedId: Long = Long.MIN_VALUE
    @Volatile
    private var loadedFromMs: Long = 0L
    @Volatile
    private var appCtx: Context? = null

    /** つないでいる途中の送信(やめるときに閉じる)と、やめたか */
    @Volatile private var connectingSender: AirPlaySender? = null
    @Volatile private var cancelled = false
    /** 「つないでいる途中」から「つないだ」へ移るところと、やめる操作を、同時に行わないための鍵 */
    private val stateLock = Any()
    /** プレイヤーに「つないだ」と知らせたか(知らせる前にやめたときは、「切れた」も知らせない)。メインスレッドだけで使う */
    private var announced = false

    fun connect(ctx: Context, device: Device) {
        if (connecting != null || connected != null) return
        connecting = device
        cancelled = false
        lastError = null
        val app = ctx.applicationContext
        appCtx = app
        executor.execute {
            var snd: AirPlaySender? = null
            val step = "connect ${device.host}:${device.port}"
            try {
                snd = AirPlaySender(device.host, device.port) { Log.d(TAG, it) }
                // 受信機のボタン・リモコンで、こちらの再生を操作してもらう(DACP)。受信機へ向かう LAN のアドレスで待つ
                startDacp(device.host)?.let { snd.commonHeaders = it.headers }
                connectingSender = snd
                if (cancelled) throw java.io.IOException("cancelled")
                snd.connect()
                if (cancelled) throw java.io.IOException("cancelled")
                // 送信の様子(送り始め・同期・無音で埋めた回数・送り直しの頼み)は、アプリのログにも出す(実機で調べるため)
                val strm = LiveAirPlayStreamer(snd, device.host) {
                    Log.d(TAG, it)
                    com.uyatame.ucrt.player.AudioEngine.log("airplay send: $it")
                }
                // 送り先が見つからなくなったら、送信をやめて端末で鳴らす
                strm.onLost = { why ->
                    Log.w(TAG, "receiver lost: $why")
                    main.post {
                        if (streamer === strm && sessionOn) {
                            val msg = com.uyatame.ucrt.S(com.uyatame.ucrt.R.string.airplay_send_lost)
                            lastError = msg
                            player?.onNotice?.invoke(msg)
                            disconnect()
                        }
                    }
                }
                synchronized(stateLock) {
                    connectingSender = null
                    // (ここまでの間にやめられていたら、つながない)
                    if (cancelled) throw java.io.IOException("cancelled")
                    sender = snd
                    streamer = strm
                    sessionOn = true
                }
                acquireWifiLock(app)
                main.post { watchOutputs(app) }
                snd.setVolume(airplayDb(volume))
                main.post {
                    // (知らせる前に切られていたら、もう無い送信へ切り替えない)
                    if (!sessionOn || streamer !== strm) return@post
                    announced = true
                    connected = device
                    connecting = null
                    // プレイヤーの出力先を AirPlay に切り替え、今の曲を同じ位置から送らせる。
                    player?.onAirPlayConnectionChanged(true)
                }
            } catch (e: Throwable) {
                Log.w(TAG, "connect failed at step $step", e)
                try {
                    snd?.teardown()
                } catch (ignored: Exception) {
                    // 後片付けの失敗は無視する。
                }
                val quiet = cancelled
                releaseWifiLock()
                stopDacp()
                synchronized(stateLock) {
                    connectingSender = null
                    sender = null
                    streamer = null
                    sessionOn = false
                }
                main.post {
                    unwatchOutputs()
                    connecting = null
                    if (!quiet) lastError = com.uyatame.ucrt.S(com.uyatame.ucrt.R.string.airplay_connect_failed, com.uyatame.ucrt.errorText(e))
                }
            }
        }
    }

    /**
     * PlayerController の startCurrent から呼ばれる: この曲を fromMs から送る。
     * デコードは供給スレッドが送信と並行して行う (ライブ方式) ので、
     * ここではデコーダーを開いて頭出しまでで、待ち時間はほぼ無い。
     * 実際の送信は executor / 送信スレッドで行う (ここは予約だけ)。
     */
    fun load(item: PlayItem, fromMs: Long, play: Boolean) {
        val snd = sender ?: return
        val strm = streamer ?: return
        val app = appCtx ?: return
        val gen = loadGen.incrementAndGet()
        executor.execute {
            var step = "open"
            var opened: Decoders.Opened? = null
            var handoff = false
            try {
                if (!sessionOn) return@execute
                val uri = item.uri ?: throw IllegalStateException("no uri")
                // 先にデコーダーを開いて頭出しする (その間、前の曲は流れ続ける)。
                // デコード自体は供給スレッドがやるので、ここは一瞬で終わる。
                step = "open (${uri.scheme})"
                val o = Decoders.open(app, uri, uri.lastPathSegment ?: "")
                opened = o
                val dec = o.decoder
                // CUE シートで分けた曲は、元のファイルの startMs から endMs まで(endMs が 0 なら終わりまで)
                val cueStart = item.startMs.coerceAtLeast(0)
                val cueEnd = item.endMs
                val fromFrames = fromMs * 44100L / 1000L
                val totalFrames = when {
                    cueEnd > cueStart -> (cueEnd - cueStart) * 44100L / 1000L
                    dec.totalSamples > 0 -> (dec.totalSamples * 44100L / dec.sampleRate - cueStart * 44100L / 1000L).coerceAtLeast(0)
                    else -> fromFrames
                }
                val targetSample = (cueStart + fromMs) * dec.sampleRate / 1000L
                // 鳴らす分(元のファイルのフレーム数。-1 = 終わりまで)
                val limit = if (cueEnd > cueStart) ((cueEnd - cueStart - fromMs).coerceAtLeast(0)) * dec.sampleRate / 1000L else -1L
                if (targetSample > 0) dec.seekSample(targetSample)
                stopStreamRun()
                if (gen != loadGen.get() || !sessionOn) {
                    runCatching { o.close() }
                    opened = null
                    return@execute
                }
                step = "send"
                // 前の曲を最後まで送り切って続けて鳴らすときは FLUSH しない(受信機には前の曲の終わりがまだ溜まっている。
                // FLUSH すると、その分(待ち時間ぶん)が捨てられて曲の終わりが切れる)。番号と時刻は続いているので、そのまま続けて送る
                val seamless = seamlessNext && play && fromMs == 0L
                seamlessNext = false
                if (!seamless) runCatching { snd.flush(strm.nextSeq(), strm.nextTimestamp()) }
                // progress は「曲の頭の時刻/今の時刻/曲の終わりの時刻」(shairport-sync・iPhone と同じ)。
                // 次に送るパケットが曲の fromFrames の位置なので、曲の頭はそれより fromFrames 前(32 ビットで回る)
                val now = strm.nextTimestamp()
                val head = (now - fromFrames) and 0xFFFF_FFFFL
                snd.sendProgress(head, now, (head + maxOf(totalFrames, fromFrames)) and 0xFFFF_FFFFL)
                snd.sendMetadata(item.title, item.artist, item.album, "")
                artworkOf(app, item)?.let { (bytes, mime) -> snd.sendArtwork(bytes, mime) }
                snd.setVolume(airplayDb(volume))
                runCatching { AirPlaySendService.start(app, item.title, connected?.name ?: "") }
                loadedFromMs = fromMs
                loadedId = item.id
                strm.paused = !play
                val feedGen = strm.beginInput()
                val feed = Thread(guarded { feedLoop(o, dec, targetSample, limit, feedGen, gen) })
                feed.isDaemon = true
                feed.name = "airplay-send-feed"
                feedThread = feed
                handoff = true
                feed.start()
                val th = Thread {
                    try {
                        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO) }
                        strm.streamLive()
                        if (strm.finishedNaturally && gen == loadGen.get() && sessionOn) {
                            // 送り切ったらプレイヤーに次の曲へ進んでもらう(続けて送るので FLUSH しない)。
                            seamlessNext = true
                            main.post { player?.next(auto = true) }
                        }
                    } catch (e: Throwable) {
                        Log.w(TAG, "stream failed", e)
                        com.uyatame.ucrt.player.AudioEngine.log("airplay send: stream failed (${e.message}), back to this device")
                        main.post {
                            val msg = com.uyatame.ucrt.S(com.uyatame.ucrt.R.string.airplay_send_failed, com.uyatame.ucrt.errorText(e))
                            lastError = msg
                            // 送れなくなった(Wi-Fi が切れたなど): 出力が AirPlay のまま無音にならないよう、端末に戻す
                            if (gen == loadGen.get() && sessionOn && streamer === strm) {
                                player?.onNotice?.invoke(msg)
                                disconnect()
                            }
                        }
                    }
                }
                th.isDaemon = true
                th.name = "airplay-send-stream"
                streamThread = th
                th.start()
            } catch (e: Throwable) {
                if (!handoff) runCatching { opened?.close() }
                Log.w(TAG, "load failed at step $step", e)
                main.post { lastError = com.uyatame.ucrt.S(com.uyatame.ucrt.R.string.airplay_send_failed, com.uyatame.ucrt.errorText(e)) }
            }
        }
    }

    /**
     * 供給スレッド本体: デコーダー → リサンプラ → ストリーマのリングへ
     * PCM を流し込む。リングが一杯の間は offer が待つので、デコードは
     * 送信の少し先を行く程度に自然と律速される。
     */
    private fun feedLoop(opened: Decoders.Opened, dec: PcmDecoder, targetSample: Long, limit: Long, feedGen: Int, gen: Int) {
        try {
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO) }
            val strm = streamer ?: return
            val resampler = StreamingResampler()
            resampler.configure(dec.sampleRate, dec.channels, dec.bitsPerSample)
            resampler.limitFrames = limit
            resampler.sink = { buf, n -> strm.offer(buf, n, feedGen) }
            var first = true
            while (dec.decodeNext()) {
                if (gen != loadGen.get() || !sessionOn) break
                if (first) {
                    // seekSample は対象を含むブロックの手前に移るので、
                    // ブロック先頭から対象までの分はリサンプラ側で捨てる。
                    val skip = (targetSample - dec.frameSample).coerceAtLeast(0)
                    if (skip > 0) resampler.skipSourceFrames(skip)
                    first = false
                }
                resampler.feedBlock(dec)
                if (resampler.reachedLimit) break
            }
            resampler.finish()
        } catch (e: FeedCancelled) {
            // 世代が終わった供給は静かに捨てる。
        } catch (e: Throwable) {
            Log.w(TAG, "feed failed", e)
        } finally {
            runCatching { opened.close() }
            // 供給が終わったことを送出側へ伝える (異常時も、送出を
            // 永遠に待たせないため必ず呼ぶ)。
            runCatching { streamer?.finishInput(feedGen) }
        }
    }

    /** 供給が世代交代で打ち切られたことを示す (リサンプラの sink から投げる)。 */
    private class FeedCancelled : Exception()

    private fun stopStreamRun() {
        streamer?.stop()
        val th = streamThread
        streamThread = null
        if (th != null && th !== Thread.currentThread()) {
            try {
                th.join(2000)
            } catch (ie: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        val fd = feedThread
        feedThread = null
        if (fd != null && fd !== Thread.currentThread()) {
            try {
                fd.join(1000)
            } catch (ie: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    /** PlayerController の pause から: 送出を止める。 */
    fun pause() {
        seamlessNext = false
        streamer?.paused = true
        val snd = sender ?: return
        executor.execute { runCatching { snd.pause() } }
    }

    /** PlayerController の resume から: 送出を再開する。 */
    fun play() {
        streamer?.paused = false
        val snd = sender ?: return
        executor.execute { runCatching { snd.resume() } }
    }

    /** PlayerController の stop から: 今の曲だけ止めてセッションは残す。 */
    fun stopMedia() {
        loadGen.incrementAndGet()
        executor.execute { stopStreamRun() }
    }

    fun isLoaded(id: Long): Boolean = sessionOn && loadedId == id

    /** プレイヤーの位置表示用: 今の曲の送出位置。 */
    /**
     * いま受信機で鳴っている位置。送った量から、受信機に知らせた待ち時間(同期パケットの 1 秒)を引く
     * (送った量そのままだと 1 秒先を指し、表示・歌詞・端末へ戻したときの位置がずれていた)
     */
    fun positionMs(): Long {
        val strm = streamer ?: return loadedFromMs
        val heard = (strm.sentFrames.toLong() - 44100L * AirPlayStreamer.SYNC_LATENCY_SEC).coerceAtLeast(0L)
        return loadedFromMs + heard * 1000L / 44100L
    }

    // ---------- 新しくつながった出力先(イヤホン・USB・Bluetooth)へ切り替える ----------

    private var deviceCallback: android.media.AudioDeviceCallback? = null

    /** 送っている間に、イヤホン・USB・Bluetooth の出力先が新しくつながったら、送信をやめて端末(その出力先)で鳴らす */
    private fun watchOutputs(ctx: Context) {
        if (deviceCallback != null) return
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return
        // 登録したときに、今ある出力先も知らされるので、それは除く
        val existing = am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).map { it.id }.toHashSet()
        val cb = object : android.media.AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out android.media.AudioDeviceInfo>) {
                val fresh = added.filter { it.isSink && it.id !in existing && isPersonalOutput(it.type) }
                added.forEach { existing.add(it.id) }
                val d = fresh.firstOrNull() ?: return
                if (!sessionOn) return
                Log.i(TAG, "new output ${d.productName} (type ${d.type}); stopping AirPlay sending")
                com.uyatame.ucrt.player.AudioEngine.log("airplay send: new output ${d.productName} (type ${d.type}) connected, playing on this device")
                val msg = com.uyatame.ucrt.S(com.uyatame.ucrt.R.string.airplay_send_new_output, d.productName?.toString().orEmpty())
                lastError = msg
                player?.onNotice?.invoke(msg)
                disconnect(resumeLocal = true)
            }
        }
        am.registerAudioDeviceCallback(cb, main)
        deviceCallback = cb
    }

    private fun unwatchOutputs() {
        val cb = deviceCallback ?: return
        deviceCallback = null
        val am = appCtx?.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return
        runCatching { am.unregisterAudioDeviceCallback(cb) }
    }

    /** イヤホン・ヘッドホン・USB・Bluetooth など、自分で聞くための出力先か(端末のスピーカーなどは含めない) */
    private fun isPersonalOutput(type: Int): Boolean = when (type) {
        android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET,
        android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        android.media.AudioDeviceInfo.TYPE_USB_DEVICE,
        android.media.AudioDeviceInfo.TYPE_USB_HEADSET,
        android.media.AudioDeviceInfo.TYPE_USB_ACCESSORY,
        android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        android.media.AudioDeviceInfo.TYPE_LINE_ANALOG,
        android.media.AudioDeviceInfo.TYPE_LINE_DIGITAL,
        26, // TYPE_BLE_HEADSET(Android 12)
        27, // TYPE_BLE_SPEAKER(Android 12)
        -> true
        else -> false
    }

    /**
     * 送信セッションを終える (シートの「この端末」などから)。
     * resumeLocal: 端末で続けて鳴らす(新しいイヤホンなどがつながったとき)。ふつうは同じ位置で一時停止
     */
    fun disconnect(resumeLocal: Boolean = false) {
        synchronized(stateLock) {
            if (!sessionOn && connected == null) {
                // つないでいる途中: 待たずにやめる(接続を閉じると、つなぐ手順がその場で失敗して終わる)
                if (connecting != null) {
                    cancelled = true
                    val c = connectingSender
                    Thread({ c?.close() }, "airplay-cancel").start()
                }
                return
            }
            sessionOn = false
        }
        main.post { unwatchOutputs() }
        loadGen.incrementAndGet()
        val snd = sender
        val app = appCtx
        executor.execute {
            stopStreamRun()
            try {
                snd?.teardown()
            } catch (ignored: Exception) {
                // 後片付けの失敗は無視する。
            }
            sender = null
            streamer = null
            stopDacp()
            loadedId = Long.MIN_VALUE
            if (app != null) runCatching { AirPlaySendService.stop(app) }
            releaseWifiLock()
            main.post {
                connected = null
                connecting = null
                // 出力先を端末に戻す (ふつうは同じ位置で一時停止した状態。新しいイヤホンなどへ移ったときは続けて鳴らす)。
                val told = announced
                announced = false
                if (told) player?.onAirPlayConnectionChanged(false, resumeLocal)
            }
        }
    }

    /**
     * 音量(0〜1)を AirPlay の dB(-30〜0)へ。0 は消音の -144(AirPlay の決まり。-30 dB では小さく鳴り続ける。libraop・iPhone と同じ)
     */
    private fun airplayDb(v: Float): Double = if (v <= 0f) -144.0 else v * 30.0 - 30.0

    // ---- 受信機からの操作(DACP) ----
    @Volatile private var dacp: DacpServer? = null
    /** 消音の前の音量(消音を切り替えたときに戻す) */
    private var unmuteVolume = 0.7f

    /** 受信機へ向かう LAN のアドレスで、操作の窓口を開く(開けなくても送信は続ける) */
    private fun startDacp(host: String): DacpServer? {
        stopDacp()
        return try {
            val local = java.net.DatagramSocket().use { s ->
                s.connect(java.net.InetAddress.getByName(host), 9)
                s.localAddress
            }
            val d = DacpServer(local, { cmd -> main.post { onDacp(cmd) } }, {
                Log.d(TAG, it)
                if (it.startsWith("[dacp] command")) com.uyatame.ucrt.player.AudioEngine.log("airplay send: $it")
            })
            d.start()
            dacp = d
            d
        } catch (e: Exception) {
            Log.w(TAG, "DACP not available: ${e.message}")
            null
        }
    }

    private fun stopDacp() {
        dacp?.stop()
        dacp = null
    }

    /** 受信機のボタンからの命令(メインスレッド) */
    private fun onDacp(cmd: DacpServer.Command) {
        val p = player ?: return
        if (!sessionOn) return
        when (cmd) {
            DacpServer.Command.Play -> if (!p.isPlaying) p.resume()
            DacpServer.Command.Pause, DacpServer.Command.Stop -> if (p.isPlaying) p.pause()
            DacpServer.Command.PlayPause -> if (p.isPlaying) p.pause() else p.resume()
            DacpServer.Command.Next -> p.next()
            DacpServer.Command.Previous -> p.prev()
            DacpServer.Command.VolumeUp -> changeVolume((volume + 0.05f).coerceAtMost(1f))
            DacpServer.Command.VolumeDown -> changeVolume((volume - 0.05f).coerceAtLeast(0f))
            DacpServer.Command.MuteToggle -> if (volume > 0f) {
                unmuteVolume = volume
                changeVolume(0f)
            } else {
                changeVolume(unmuteVolume.takeIf { it > 0f } ?: 0.7f)
            }
            is DacpServer.Command.Volume -> changeVolume(cmd.value)
        }
    }

    fun changeVolume(v: Float) {
        volume = v
        val snd = sender ?: return
        executor.execute {
            try {
                snd.setVolume(airplayDb(v))
            } catch (e: Exception) {
                Log.w(TAG, "setVolume failed: ${e.message}")
            }
        }
    }

    private fun artworkOf(ctx: Context, item: com.uyatame.ucrt.player.PlayItem): Pair<ByteArray, String>? {
        // 表示と同じ経路 (埋め込みアート・フォルダカバー・明示カバー) で取る
        return try {
            val bytes = com.uyatame.ucrt.library.ArtSource.bytes(ctx, item.artTrackUri, item.artCoverUri) ?: return null
            if (bytes.size < 4) return null
            val mime = if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte()) "image/png" else "image/jpeg"
            bytes to mime
        } catch (e: Exception) {
            null
        }
    }

    // ---------- デコード (44.1kHz / 16bit / ステレオへ) ----------

    /**
     * デコード済み PCM を 44.1kHz・16bit・ステレオへ逐次変換する。
     * - 3 チャンネル以上は、決まった係数でステレオにまとめる(AirPlayDownmix)
     * - 周波数は多相 FIR(RationalResampler)で変換する(高い音が折り返して雑音にならないよう、44.1kHz の帯域の外を削る)
     * - 16bit へはディザーを掛けて丸める。元が 44.1kHz・16bit・ステレオなら、何も加工せずそのまま渡す
     * sink を設定すると、変換できた分から逐次そちらへ渡す (ライブ供給用)。
     */
    private class StreamingResampler {
        private var srcRate = 44100
        private var channels = 2
        private var bits = 16
        private var rs: com.uyatame.ucrt.player.RationalResampler? = null
        private val dither = com.uyatame.ucrt.player.Tpdf()
        private var fin = FloatArray(0)
        private var fout = FloatArray(0)
        private var shorts = ShortArray(0)

        /** ライブ供給先。溜まった出力を逐次渡す (戻り値 false で中止)。 */
        var sink: ((ShortArray, Int) -> Boolean)? = null

        private var skipFrames = 0L
        /** これだけ入力のフレームを渡したら終わる(CUE シートで分けた曲の終わり。-1 = 終わりまで) */
        var limitFrames = -1L
        private var taken = 0L
        val reachedLimit: Boolean get() = limitFrames >= 0 && taken >= limitFrames

        /** 先頭から捨てる入力フレーム数 (シーク位置合わせ)。 */
        fun skipSourceFrames(n: Long) {
            skipFrames = n.coerceAtLeast(0)
        }

        fun configure(sampleRate: Int, ch: Int, bitsPerSample: Int = 16) {
            srcRate = sampleRate
            channels = ch.coerceIn(1, 8)
            bits = bitsPerSample
            rs = if (sampleRate == 44100) null else {
                val ratio = ((sampleRate + 44099) / 44100).coerceIn(1, 16)
                com.uyatame.ucrt.player.RationalResampler(sampleRate, 44100, 2, taps = 24 * ratio)
            }
        }

        private fun send(n: Int) {
            val s = sink ?: return
            if (n <= 0) return
            if (!s(shorts.copyOf(n), n)) throw FeedCancelled()
        }

        /** デコーダーの 1 ブロック (チャンネル別 Int サンプル) を取り込む。 */
        fun feedBlock(dec: PcmDecoder) {
            var frames = dec.blockSize
            if (frames == 0) return
            var start = 0
            if (skipFrames > 0) {
                val drop = minOf(skipFrames, frames.toLong()).toInt()
                skipFrames -= drop
                start = drop
                frames -= drop
                if (frames == 0) return
            }
            if (limitFrames >= 0) {
                frames = minOf(frames.toLong(), limitFrames - taken).coerceAtLeast(0).toInt()
                if (frames == 0) return
            }
            taken += frames
            // 加工しなくてよい(44.1kHz・16bit・ステレオ)なら、そのまま並べ替えるだけ
            if (rs == null && bits == 16 && channels == 2) {
                if (shorts.size < frames * 2) shorts = ShortArray(frames * 2)
                for (i in 0 until frames) {
                    shorts[i * 2] = dec.samples[0][start + i].coerceIn(-32768, 32767).toShort()
                    shorts[i * 2 + 1] = dec.samples[1][start + i].coerceIn(-32768, 32767).toShort()
                }
                send(frames * 2)
                return
            }
            // float(-1〜1)のステレオにする
            if (fin.size < frames * 2) fin = FloatArray(frames * 2)
            val scale = 1f / (1L shl (bits - 1)).toFloat()
            AirPlayDownmix.toStereo(dec.samples, start, frames, channels, scale, fin)
            convert(fin, frames)
        }

        /** 周波数を変換し、16bit に丸めて渡す */
        private fun convert(input: FloatArray, frames: Int) {
            val r = rs
            val data: FloatArray
            val n: Int
            if (r != null) {
                val need = r.maxOut(frames) * 2
                if (fout.size < need) fout = FloatArray(need)
                n = r.process(input, frames, fout)
                data = fout
            } else {
                n = frames
                data = input
            }
            if (shorts.size < n * 2) shorts = ShortArray(n * 2)
            for (i in 0 until n * 2) shorts[i] = com.uyatame.ucrt.player.quantize16(data[i], 1f, dither).toShort()
            send(n * 2)
        }

        fun finish() {
            // 変換のフィルターに残っている分を、無音を足して押し出す
            val r = rs ?: return
            val pad = r.delayFrames
            convert(FloatArray(pad * 2), pad)
        }
    }
}

/**
 * 3 チャンネル以上の音をステレオにまとめる(ITU-R BS.775 の係数。重低音(LFE)は入れない)。
 * チャンネルの並びは Android・FLAC・WAV の標準(FL FR FC LFE BL BR SL SR の順で、数に応じて)。
 * 合計で音が割れないよう、まとめたあとの大きさは係数の合計で割る
 */
internal object AirPlayDownmix {
    private const val C = 0.70710677f

    /** チャンネル数ごとの、左・右への係数(チャンネル順) */
    fun coefficients(ch: Int): Pair<FloatArray, FloatArray> = when (ch) {
        1 -> floatArrayOf(1f) to floatArrayOf(1f)
        2 -> floatArrayOf(1f, 0f) to floatArrayOf(0f, 1f)
        3 -> floatArrayOf(1f, 0f, C) to floatArrayOf(0f, 1f, C) // FL FR FC
        4 -> floatArrayOf(1f, 0f, C, 0f) to floatArrayOf(0f, 1f, 0f, C) // FL FR BL BR
        5 -> floatArrayOf(1f, 0f, C, C, 0f) to floatArrayOf(0f, 1f, C, 0f, C) // FL FR FC BL BR
        6 -> floatArrayOf(1f, 0f, C, 0f, C, 0f) to floatArrayOf(0f, 1f, C, 0f, 0f, C) // FL FR FC LFE BL BR
        7 -> floatArrayOf(1f, 0f, C, 0f, 0.5f, C, 0f) to floatArrayOf(0f, 1f, C, 0f, 0.5f, 0f, C) // FL FR FC LFE BC SL SR
        else -> floatArrayOf(1f, 0f, C, 0f, C, 0f, C, 0f) to floatArrayOf(0f, 1f, C, 0f, 0f, C, 0f, C) // FL FR FC LFE BL BR SL SR
    }

    /** チャンネル別の整数サンプル(src[c][start + i])を、scale 倍した float のステレオ(チャンネル交互)にする */
    fun toStereo(src: Array<IntArray>, start: Int, frames: Int, ch: Int, scale: Float, out: FloatArray) {
        val (l, r) = coefficients(ch)
        val n = minOf(ch, l.size)
        val norm = 1f / maxOf(l.sum(), r.sum())
        val gl = FloatArray(n) { l[it] * norm * scale }
        val gr = FloatArray(n) { r[it] * norm * scale }
        for (i in 0 until frames) {
            var a = 0f
            var b = 0f
            for (c in 0 until n) {
                val v = src[c][start + i].toFloat()
                a += v * gl[c]
                b += v * gr[c]
            }
            out[i * 2] = a
            out[i * 2 + 1] = b
        }
    }
}
