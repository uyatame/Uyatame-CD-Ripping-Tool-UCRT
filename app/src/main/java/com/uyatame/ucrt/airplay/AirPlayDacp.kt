package com.uyatame.ucrt.airplay

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * AirPlay の送信元(iPhone・Mac)を、受信側から操作する(DACP)。
 *
 * 送信元は RTSP の要求に「DACP-ID」と「Active-Remote」を付け、同じネットワークに
 * 「iTunes_Ctrl_<DACP-ID>._dacp._tcp」という操作の窓口を広告している。
 * その窓口のポートを mDNS(NsdManager)で探し、送信元のアドレスへ
 * `GET /ctrl-int/1/<命令>`(Active-Remote を付ける)を送ると、送信元で再生・一時停止・次の曲・前の曲ができる。
 */
/**
 * DACP の ID を比べられる形にする(大文字にして、先頭の 0 を取る)。送信元は、RTSP の要求では先頭の 0 を省き、
 * 窓口の名前では省かないので、そのまま比べると、0 で始まる ID の送信元を操作できない
 */
internal fun dacpKey(id: String): String = id.trim().uppercase().let { if (it.isEmpty()) it else it.trimStart('0').ifEmpty { "0" } }

/** 操作の窓口の名前 "iTunes_Ctrl_<ID>" から ID を取り出す */
internal fun dacpIdOf(serviceName: String?): String? =
    serviceName?.takeIf { it.startsWith("iTunes_Ctrl_", ignoreCase = true) }?.substring("iTunes_Ctrl_".length)?.let { dacpKey(it) }?.ifEmpty { null }

internal object AirPlayDacp {
    private const val TAG = "UCRT-AirPlay"
    private const val SERVICE_TYPE = "_dacp._tcp"
    /** 窓口が見つかる前に押された操作を、送ってよい時間 */
    private const val PENDING_MS = 4000L

    /** 送信元の操作に使う値(RTSP の要求から覚える) */
    @Volatile private var dacpId: String? = null
    @Volatile private var activeRemote: String? = null
    @Volatile private var host: String? = null
    /** 見つけた操作の窓口のポート(DACP-ID ごと) */
    private val ports = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var nsd: NsdManager? = null
    private var listener: NsdManager.DiscoveryListener? = null
    private var appContext: Context? = null
    /** 探し始めてからやめるまでの時間(見つからないままずっと探し続けないように) */
    private val stopRunnable = Runnable { stopDiscovery() }

    /** 窓口が見つかる前に押された操作と、その時刻(見つかったら送る) */
    private var pending: String? = null
    private var pendingAt = 0L

    private fun note(msg: String) = com.uyatame.ucrt.player.AudioEngine.log("airplay: [dacp] $msg")

    /** 送信元の操作に使えるか(DACP-ID と Active-Remote を受け取っている) */
    val available: Boolean get() = dacpId != null && activeRemote != null

    fun attach(ctx: Context) {
        appContext = ctx.applicationContext
    }

    /** RTSP の要求のヘッダーから、操作に使う値を覚える。新しい送信元なら、その窓口を探し始める */
    fun onRequestHeaders(headers: Map<String, String>, remoteIp: String) {
        val id = headers["dacp-id"]?.let { dacpKey(it) }?.ifEmpty { null } ?: return
        val ar = headers["active-remote"]?.trim() ?: return
        val changed = id != dacpId
        dacpId = id
        activeRemote = ar
        host = remoteIp
        if (changed || ports[id] == null) main.post { startDiscovery() }
    }

    /** 送信元が切れたとき(TEARDOWN・受信機を止めたとき) */
    fun clear() {
        dacpId = null
        activeRemote = null
        host = null
        main.post { pending = null; stopDiscovery() }
    }

    private fun startDiscovery() {
        if (listener != null) return
        val ctx = appContext ?: return
        val m = ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        nsd = m
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String?) {}
            override fun onDiscoveryStopped(serviceType: String?) {}
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {
                note("discovery failed ($errorCode)")
                // (探し直したあとに届いた、前の探索の失敗では、今の探索を消さない)
                main.post { if (listener === this) listener = null }
            }
            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {}
            override fun onServiceFound(info: NsdServiceInfo) {
                val id = idOf(info.serviceName) ?: return
                if (id != dacpId) { note("found the control service of another sender"); return }
                if (ports[id] != null) return
                main.post { resolve(info) }
            }
            override fun onServiceLost(info: NsdServiceInfo) {
                idOf(info.serviceName)?.let { ports.remove(it) }
            }
        }
        listener = l
        try {
            m.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l)
            main.removeCallbacks(stopRunnable)
            main.postDelayed(stopRunnable, 60_000)
        } catch (e: Exception) {
            note("discoverServices failed: ${e.message}")
            listener = null
        }
    }

    private fun stopDiscovery() {
        main.removeCallbacks(stopRunnable)
        val l = listener ?: return
        listener = null
        runCatching { nsd?.stopServiceDiscovery(l) }
    }

    private fun resolve(info: NsdServiceInfo) {
        val m = nsd ?: return
        try {
            @Suppress("DEPRECATION")
            m.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(si: NsdServiceInfo?, errorCode: Int) {
                    note("resolve failed ($errorCode)")
                }
                override fun onServiceResolved(si: NsdServiceInfo) {
                    val id = idOf(si.serviceName) ?: return
                    ports[id] = si.port
                    // 送信元のアドレスが分からないときは、窓口のアドレスを使う
                    if (host.isNullOrEmpty()) host = si.host?.hostAddress
                    note("remote control found on port ${si.port}")
                    main.post {
                        stopDiscovery()
                        val c = pending
                        pending = null
                        if (c != null && id == dacpId && android.os.SystemClock.elapsedRealtime() - pendingAt < PENDING_MS) send(c, retry = false)
                    }
                }
            })
        } catch (e: Exception) {
            note("resolve failed: ${e.message}")
        }
    }

    /** 窓口を始めから探し直し、すぐに見つかれば [command] を送る(前から探し続けていると、見つけ済みのものはもう知らされない) */
    private fun searchFor(command: String) = main.post {
        pending = command
        pendingAt = android.os.SystemClock.elapsedRealtime()
        stopDiscovery()
        startDiscovery()
    }

    private fun idOf(serviceName: String?): String? = dacpIdOf(serviceName)

    /**
     * 送信元へ命令を送る(playpause・play・pause・nextitem・previtem など)。
     * 窓口がまだ見つかっていなければ false(探し直し、すぐに見つかれば送る)
     */
    fun send(command: String, retry: Boolean = true): Boolean {
        val id = dacpId ?: return false
        val ar = activeRemote ?: return false
        val h = host ?: return false
        val port = ports[id]
        if (port == null) {
            note("$command: control service not found yet, searching")
            searchFor(command)
            return false
        }
        kotlin.concurrent.thread(name = "airplay-dacp") {
            // (Android は平文の http を標準で禁じるので、HttpURLConnection ではなくソケットで直接送る)
            try {
                java.net.Socket().use { sock ->
                    sock.connect(java.net.InetSocketAddress(h, port), 2000)
                    sock.soTimeout = 2000
                    // IPv6 のアドレスは [ ] で囲む(Host の決まり)
                    val hostHeader = if (h.contains(':')) "[$h]:$port" else "$h:$port"
                    val req = "GET /ctrl-int/1/$command HTTP/1.1\r\nHost: $hostHeader\r\nActive-Remote: $ar\r\nConnection: close\r\n\r\n"
                    sock.getOutputStream().apply { write(req.toByteArray(Charsets.US_ASCII)); flush() }
                    val status = sock.getInputStream().bufferedReader(Charsets.US_ASCII).readLine().orEmpty()
                    val code = status.split(' ').getOrNull(1)?.toIntOrNull() ?: 0
                    note("$command -> $code")
                    if (code == 0 || code >= 400) ports.remove(id)
                }
            } catch (e: Exception) {
                note("$command failed: ${e.message}")
                ports.remove(id)
                // (送信元が窓口のポートを変えていた: 探し直して送る)
                if (retry && e is java.net.ConnectException) searchFor(command)
            }
        }
        return true
    }
}
