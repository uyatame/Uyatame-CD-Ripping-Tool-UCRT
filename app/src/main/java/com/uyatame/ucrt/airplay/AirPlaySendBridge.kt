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

    /** 接続中の受信機 (マルチキャスト: 複数台へ同時送信できる)。 */
    var connectedDevices by mutableStateOf<List<Device>>(emptyList())
        private set

    /** 先頭の接続先 (従来の単体表示用)。 */
    val connected: Device? get() = connectedDevices.firstOrNull()

    /** 接続処理中の受信機 id。 */
    var connectingIds by mutableStateOf<Set<String>>(emptySet())
        private set

    /** 送信音量 (0..1)。dB へは -30..0 に線形変換する (0.7 で -9 dB)。 */
    var volume by mutableStateOf(0.7f)
        private set

    var lastError by mutableStateOf<String?>(null)
        private set

    val active: Boolean get() = connectedDevices.isNotEmpty()

    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "airplay-send").apply { isDaemon = true }
    }

    @Volatile
    private var player: PlayerController? = null

    /** 受信機ごとの独立セッション (接続・送出・再接続は台ごとに分離する)。 */
    private class Session(val device: Device, val sender: AirPlaySender, val streamer: LiveAirPlayStreamer) {
        @Volatile var streamThread: Thread? = null
        @Volatile var feedGen: Int = -1
    }

    private val sessions = java.util.concurrent.CopyOnWriteArrayList<Session>()

    /** ユーザーが選び続けている送信先 (脱落したら自動再接続の対象)。 */
    private val desired = java.util.concurrent.ConcurrentHashMap<String, Device>()
    private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null

    /** 送信中は Wi-Fi を眠らせない (省電力で UDP が止まるのを防ぐ)。 */
    private fun acquireWifiLock(ctx: Context) {
        runCatching {
            val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
            @Suppress("DEPRECATION")
            val lock = wm.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "ucrt-airplay-send")
            lock.setReferenceCounted(false)
            lock.acquire()
            wifiLock = lock
        }
    }

    private fun releaseWifiLock() {
        runCatching { wifiLock?.release() }
        wifiLock = null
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
                    if (addr is Inet4Address) out.add(addr.hostAddress)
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
    private var feedThread: Thread? = null
    private val loadGen = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile
    private var loadedId: Long = Long.MIN_VALUE
    @Volatile
    private var loadedFromMs: Long = 0L
    @Volatile
    private var appCtx: Context? = null

    /**
     * 受信機を送信先に加える (既に接続中なら外すトグル)。
     * 複数台選ぶと全台へ同時送信する (マルチキャスト)。
     */
    fun connect(ctx: Context, device: Device) {
        if (desired.containsKey(device.id)) {
            disconnectDevice(device)
            return
        }
        desired[device.id] = device
        lastError = null
        val app = ctx.applicationContext
        appCtx = app
        main.post { connectingIds = connectingIds + device.id }
        executor.execute { connectSession(app, device, reconnect = false) }
    }

    /** 1 台分の接続。失敗時は desired に残っていれば少し待って再接続を試みる。 */
    private fun connectSession(app: Context, device: Device, reconnect: Boolean) {
        var snd: AirPlaySender? = null
        try {
            snd = AirPlaySender(device.host, device.port) { Log.d(TAG, "[${device.name}] $it") }
            snd.connect()
            val strm = LiveAirPlayStreamer(snd, device.host) { Log.d(TAG, "[${device.name}] $it") }
            val session = Session(device, snd, strm)
            sessions.add(session)
            val first = sessions.size == 1
            sessionOn = true
            acquireWifiLock(app)
            snd.setVolume(volume * 30.0 - 30.0)
            main.post {
                connectingIds = connectingIds - device.id
                connectedDevices = sessions.map { it.device }
                // 出力先を AirPlay に切り替え、今の曲を同じ位置から全台へ送らせる。
                // 追加接続のときも位置をそろえるため同じ経路で再ロードする。
                player?.onAirPlayConnectionChanged(true)
                if (!first) Log.d(TAG, "multicast: added ${device.name} (${sessions.size} receivers)")
            }
        } catch (e: Throwable) {
            Log.w(TAG, "connect failed (${device.host}:${device.port})", e)
            runCatching { snd?.teardown() }
            main.post {
                connectingIds = connectingIds - device.id
                if (!reconnect) lastError = "接続 (${device.name}): ${e.javaClass.simpleName}: ${e.message}"
            }
            scheduleReconnect(app, device)
        }
    }

    /** 脱落した受信機への自動再接続 (ユーザーが外すまで 5 秒おき)。 */
    private fun scheduleReconnect(app: Context, device: Device) {
        if (!desired.containsKey(device.id)) return
        executor.execute {
            Thread.sleep(5000)
            if (desired.containsKey(device.id) && sessions.none { it.device.id == device.id }) {
                connectSession(app, device, reconnect = true)
            }
        }
    }

    /** 1 台だけ送信先から外す。最後の 1 台なら全体を終了する。 */
    fun disconnectDevice(device: Device) {
        desired.remove(device.id)
        val session = sessions.firstOrNull { it.device.id == device.id }
        if (desired.isEmpty()) {
            disconnect()
            return
        }
        if (session == null) {
            main.post { connectingIds = connectingIds - device.id }
            return
        }
        sessions.remove(session)
        executor.execute {
            session.streamer.stop()
            runCatching { session.sender.teardown() }
            main.post { connectedDevices = sessions.map { it.device } }
        }
    }

    /**
     * PlayerController の startCurrent から呼ばれる: この曲を fromMs から送る。
     * デコードは供給スレッドが送信と並行して行う (ライブ方式) ので、
     * ここではデコーダーを開いて頭出しまでで、待ち時間はほぼ無い。
     * 実際の送信は executor / 送信スレッドで行う (ここは予約だけ)。
     */
    fun load(item: PlayItem, fromMs: Long, play: Boolean) {
        if (sessions.isEmpty()) return
        val app = appCtx ?: return
        val gen = loadGen.incrementAndGet()
        executor.execute {
            var step = "デコード準備"
            try {
                if (!sessionOn) return@execute
                val uri = item.uri ?: throw IllegalStateException("この曲はAirPlay送信できません")
                // 先にデコーダーを開いて頭出しする (その間、前の曲は流れ続ける)。
                // デコード自体は供給スレッドがやるので、ここは一瞬で終わる。
                step = "デコード準備 (${uri.scheme})"
                val opened = Decoders.open(app, uri, uri.lastPathSegment ?: "")
                val dec = opened.decoder
                val fromFrames = fromMs * 44100L / 1000L
                val totalFrames = if (dec.totalSamples > 0) {
                    dec.totalSamples * 44100L / dec.sampleRate
                } else {
                    fromFrames
                }
                val targetSample = fromMs * dec.sampleRate / 1000L
                if (targetSample > 0) dec.seekSample(targetSample)
                stopStreamRun()
                if (gen != loadGen.get() || !sessionOn) {
                    runCatching { opened.close() }
                    return@execute
                }
                step = "送信"
                val art = artworkOf(app, item)
                val targets = sessions.toList()
                for (session in targets) {
                    val snd = session.sender
                    val strm = session.streamer
                    runCatching { snd.flush() }
                    val base = strm.currentTimestamp()
                    runCatching {
                        snd.sendProgress(base, base + fromFrames, base + maxOf(totalFrames, fromFrames))
                        snd.sendMetadata(item.title, item.artist, item.album, "")
                        art?.let { (bytes, mime) -> snd.sendArtwork(bytes, mime) }
                        snd.setVolume(volume * 30.0 - 30.0)
                    }
                    strm.paused = !play
                    session.feedGen = strm.beginInput()
                }
                runCatching {
                    AirPlaySendService.start(app, item.title, targets.joinToString(", ") { it.device.name })
                }
                loadedFromMs = fromMs
                loadedId = item.id
                val feed = Thread { feedLoop(opened, dec, targetSample, targets, gen) }
                feed.isDaemon = true
                feed.name = "airplay-send-feed"
                feedThread = feed
                feed.start()
                for (session in targets) {
                    val strm = session.streamer
                    val th = Thread {
                        try {
                            strm.streamLive()
                            if (strm.finishedNaturally && gen == loadGen.get() && sessionOn &&
                                targets.all { it.streamer.finishedNaturally }
                            ) {
                                // 全台送り切ったらプレイヤーに次の曲へ進んでもらう。
                                main.post { player?.next(auto = true) }
                            }
                        } catch (e: Throwable) {
                            // 1 台の脱落は他へ波及させない。外して自動再接続へ回す。
                            Log.w(TAG, "stream failed (${session.device.name})", e)
                            sessions.remove(session)
                            runCatching { session.sender.teardown() }
                            main.post {
                                connectedDevices = sessions.map { it.device }
                                if (sessions.isEmpty() && desired.isNotEmpty()) {
                                    lastError = "送信 (${session.device.name}): ${e.javaClass.simpleName}: ${e.message}"
                                }
                            }
                            appCtx?.let { scheduleReconnect(it, session.device) }
                        }
                    }
                    th.isDaemon = true
                    th.name = "airplay-send-stream-${session.device.name}"
                    session.streamThread = th
                    th.start()
                }
            } catch (e: Throwable) {
                Log.w(TAG, "load failed at step $step", e)
                main.post { lastError = "$step: ${e.javaClass.simpleName}: ${e.message}" }
            }
        }
    }

    /**
     * 供給スレッド本体: デコーダー → リサンプラ → ストリーマのリングへ
     * PCM を流し込む。リングが一杯の間は offer が待つので、デコードは
     * 送信の少し先を行く程度に自然と律速される。
     */
    private fun feedLoop(opened: Decoders.Opened, dec: PcmDecoder, targetSample: Long, targets: List<Session>, gen: Int) {
        try {
            val resampler = StreamingResampler()
            resampler.configure(dec.sampleRate, dec.channels)
            // デコードは 1 回だけ行い、全セッションのリングへ同じ PCM を配る。
            // 1 台が脱落しても残りへ配り続ける (全滅したときだけ中止)。
            resampler.sink = { buf, n ->
                var any = false
                for (session in targets) {
                    if (session in sessions && session.streamer.offer(buf, n, session.feedGen)) any = true
                }
                any
            }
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
            for (session in targets) runCatching { session.streamer.finishInput(session.feedGen) }
        }
    }

    /** 供給が世代交代で打ち切られたことを示す (リサンプラの sink から投げる)。 */
    private class FeedCancelled : Exception()

    private fun stopStreamRun() {
        for (session in sessions) session.streamer.stop()
        for (session in sessions) {
            val th = session.streamThread
            session.streamThread = null
            if (th != null && th !== Thread.currentThread()) {
                try {
                    th.join(2000)
                } catch (ie: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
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
        for (session in sessions) session.streamer.paused = true
        executor.execute { for (session in sessions) runCatching { session.sender.pause() } }
    }

    /** PlayerController の resume から: 送出を再開する。 */
    fun play() {
        for (session in sessions) session.streamer.paused = false
        executor.execute { for (session in sessions) runCatching { session.sender.resume() } }
    }

    /** PlayerController の stop から: 今の曲だけ止めてセッションは残す。 */
    fun stopMedia() {
        loadGen.incrementAndGet()
        executor.execute { stopStreamRun() }
    }

    fun isLoaded(id: Long): Boolean = sessionOn && loadedId == id

    /** プレイヤーの位置表示用: 今の曲の送出位置。 */
    fun positionMs(): Long {
        val sent = sessions.maxOfOrNull { it.streamer.sentFrames } ?: return loadedFromMs
        return loadedFromMs + sent * 1000L / 44100L
    }

    /** 送信セッションを終える (シートの「この端末」などから)。 */
    fun disconnect() {
        if (!sessionOn && connectedDevices.isEmpty() && desired.isEmpty()) return
        sessionOn = false
        desired.clear()
        loadGen.incrementAndGet()
        val targets = sessions.toList()
        sessions.clear()
        val app = appCtx
        executor.execute {
            for (session in targets) session.streamer.stop()
            stopStreamRun()
            for (session in targets) {
                try {
                    session.sender.teardown()
                } catch (ignored: Exception) {
                    // 後片付けの失敗は無視する。
                }
            }
            loadedId = Long.MIN_VALUE
            if (app != null) runCatching { AirPlaySendService.stop(app) }
            releaseWifiLock()
            main.post {
                connectedDevices = emptyList()
                connectingIds = emptySet()
                // 出力先を端末に戻す (同じ位置で一時停止した状態)。
                player?.onAirPlayConnectionChanged(false)
            }
        }
    }

    fun changeVolume(v: Float) {
        volume = v
        executor.execute {
            for (session in sessions) {
                try {
                    session.sender.setVolume(v * 30.0 - 30.0)
                } catch (e: Exception) {
                    Log.w(TAG, "setVolume failed (${session.device.name}): ${e.message}")
                }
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
     * デコード済み PCM を 44.1kHz ステレオへ逐次変換する線形リサンプラ。
     * チャンク境界をまたぐ補間のため、消費済みサンプルは少し残して捨てる。
     * sink を設定すると、変換できた分から逐次そちらへ渡す (ライブ供給用)。
     * 設定しない場合は finish() で全量を返す (従来通り)。
     */
    private class StreamingResampler {
        private var srcRate = 44100
        private var channels = 2
        private var pending = ShortArray(0)
        private var pendingFrames = 0
        private var pos = 0.0 // pending 内の読み位置 (フレーム単位)

        /** ライブ供給先。溜まった出力を逐次渡す (戻り値 false で中止)。 */
        var sink: ((ShortArray, Int) -> Boolean)? = null

        private var skipFrames = 0L

        /** 先頭から捨てる入力フレーム数 (シーク位置合わせ)。 */
        fun skipSourceFrames(n: Long) {
            skipFrames = n.coerceAtLeast(0)
        }

        private fun flushSink() {
            val s = sink ?: return
            if (outSize == 0) return
            val chunk = outBuf.copyOf(outSize)
            outSize = 0
            if (!s(chunk, chunk.size)) throw FeedCancelled()
        }
        // 出力はボクシングなしの素の配列で貯める (ArrayList<Short> は
        // 1 サンプルごとにオブジェクト化して数百 MB 食い、OOM で落ちる)。
        private var outBuf = ShortArray(1 shl 20)
        private var outSize = 0

        private fun addOut(v: Short) {
            if (outSize == outBuf.size) outBuf = outBuf.copyOf(outBuf.size * 2)
            outBuf[outSize++] = v
        }

        fun configure(sampleRate: Int, ch: Int) {
            srcRate = sampleRate
            channels = ch.coerceIn(1, 8)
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
            val shift = dec.bitsPerSample - 16
            val shorts = ShortArray(frames * channels)
            for (i in 0 until frames) {
                for (c in 0 until channels) {
                    var v = dec.samples[c][start + i]
                    v = if (shift > 0) v shr shift else if (shift < 0) v shl -shift else v
                    shorts[i * channels + c] = v.coerceIn(-32768, 32767).toShort()
                }
            }
            val merged = ShortArray(pendingFrames * channels + shorts.size)
            pending.copyInto(merged, 0, 0, pendingFrames * channels)
            shorts.copyInto(merged, pendingFrames * channels)
            pending = merged
            pendingFrames += frames
            emit(final = false)
            flushSink()
        }

        private fun frameAt(frame: Int, ch: Int): Double {
            val c = if (channels == 1) 0 else minOf(ch, channels - 1)
            return pending[frame * channels + c].toDouble()
        }

        private fun emit(final: Boolean) {
            val step = srcRate.toDouble() / 44100.0
            while (true) {
                val i0 = pos.toInt()
                val lastNeeded = if (final) i0 else i0 + 1
                if (lastNeeded > pendingFrames - 1) break
                val frac = pos - i0
                val i1 = minOf(i0 + 1, pendingFrames - 1)
                for (ch in 0 until 2) {
                    val s = frameAt(i0, ch) * (1 - frac) + frameAt(i1, ch) * frac
                    addOut(s.toInt().coerceIn(-32768, 32767).toShort())
                }
                pos += step
            }
            // 消費済みの先頭を捨てる (pos はずらして追随)。
            // pos は補間の進みでバッファ末尾を超えることがある (ハイレゾの
            // step > 1 のとき) ので、捨てる量はバッファ内までに丸める。
            val consumed = (pos.toInt() - 1).coerceIn(0, pendingFrames)
            if (consumed > 8192) {
                val keepFrom = consumed * channels
                val keep = pendingFrames * channels - keepFrom
                val next = ShortArray(keep)
                pending.copyInto(next, 0, keepFrom, keepFrom + keep)
                pending = next
                pendingFrames -= consumed
                pos -= consumed
            }
        }

        fun finish(): ShortArray {
            emit(final = true)
            flushSink()
            return outBuf.copyOf(outSize)
        }
    }
}
