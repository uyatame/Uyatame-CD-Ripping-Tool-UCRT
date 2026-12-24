package com.uyatame.ucrt.airplay

import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** RTSP の待ち受けポート (7000 が AirPlay の発見に必須だった、という GoAirPlay の実証)。 */
internal const val RTSP_PORT = 7000
private const val MAX_CONNS = 8
private const val MAX_HEADERS = 64
private const val MAX_LINE = 8 * 1024
private const val MAX_BODY = 8 shl 20
/** 受信機の名前の上限(バイト)。mDNS の名前は 63 バイトまでで、RAOP は "MACアドレス12桁@" を付けるので 50 まで */
internal const val NAME_MAX_BYTES = 50

/** UTF-8 で maxBytes バイトに収まるよう、文字の途中で切らずに縮める */
internal fun truncateUtf8(s: String, maxBytes: Int): String {
    if (s.toByteArray(Charsets.UTF_8).size <= maxBytes) return s
    val sb = StringBuilder()
    var n = 0
    var i = 0
    while (i < s.length) {
        val cp = s.codePointAt(i)
        val len = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8).size
        if (n + len > maxBytes) break
        sb.appendCodePoint(cp)
        n += len
        i += Character.charCount(cp)
    }
    return sb.toString().trimEnd()
}

/** UDP ポート (GoAirPlay と同じ割り当て)。 */
internal const val UDP_TIMING_PORT = 6002
internal const val UDP_CONTROL_PORT = 6001
internal const val UDP_DATA_PORT = 6000

/** 接続 1 本分のセッション状態 (GoAirPlay の session + ストリーム状態)。 */
internal class AirPlaySession {
    var remoteAddress: String = ""
    /** この送信元の RTSP のつなぎ(ほかの送信元に代わったときに閉じる) */
    @Volatile var socket: Socket? = null
    /** SETUP を受けた(音声の形式が決まる前でも、これから流す送信元と分かる) */
    var setupSeen = false
    /** ANNOUNCE で音声の形式が届いている(AirPlay 1 の昔ながらの手順) */
    var announced = false
    /** 今の音声の種類(96 = すぐ鳴らす・103 = バッファ再生・0 = 無し) */
    @Volatile var streamType = 0L
    /** 流し始める前に知らせてきた音量 */
    var pendingVolume: Double? = null
    /** 送信側の IP(送り直しを頼む先を作るのに使う) */
    @Volatile var peerInet: java.net.InetAddress? = null
    var clientEdPub: ByteArray? = null
    var ecdhPriv: X25519PrivateKeyParameters? = null
    var ourEcdhPub: ByteArray? = null
    var ecdhSecret: ByteArray? = null
    var peerEcdh: ByteArray? = null
    var handshake = false
    var verified = false
    var fpVersion = 0
    var fpKeymsg: ByteArray? = null

    // SETUP で決まるストリームの鍵と形式 (Phase 3 の受信サーバーが使う)。
    var aesKey: ByteArray? = null
    var aesIV: ByteArray? = null
    var streamCt: Long = 0
    var streamSpf: Long = 0

    /** 送信元の名前(SETUP の name。iPhone の名前など) */
    var senderName: String? = null

    // ---- AirPlay 2 ----
    /** こちらの IP(timingPeerInfo で知らせる) */
    @Volatile var localInet: java.net.InetAddress? = null
    /** HomeKit の形のペアリング(AirPlay 2) */
    var hap: HapPairing? = null
    /** この応答を送ったあとで、通信の暗号化に切り替える(その鍵の元) */
    var pendingSecret: ByteArray? = null
    /** 通信を暗号化しているか */
    var encrypted = false
    /** バッファ再生の音声(type 103) */
    @Volatile var buffered: AirPlayBuffered? = null
    /** 送信元がつないでくるイベントの窓口(つないだままにして、届いたものは読み捨てる) */
    var eventServer: ServerSocket? = null
    /** 通信の鍵の元(イベントの接続の暗号にも使う) */
    var sharedSecret: ByteArray? = null
    /** 送信元自身のこと(SETUP で知らせてくる)。リモコンのやり取りに対応していなければ null */
    @Volatile var remoteInfo: AirPlayRemoteControl.SenderInfo? = null
    /** 送信元のグループに親がいるか(SETUP の groupContainsGroupLeader) */
    @Volatile var groupHasLeader = false
    /** 送信元の操作(AirPlay 2) */
    @Volatile var remote: AirPlayRemoteControl? = null
    /** RECORD が来たか */
    @Volatile var recorded = false
    /** イベントの接続(eventLock で守る) */
    val eventSockets = ArrayList<java.net.Socket>()
    /** イベントの窓口の開け閉めと、つながってきた接続の登録を、同時に行わないための鍵 */
    val eventLock = Any()
}

/** 受信側の出来事をアプリへ伝える窓口。 */
internal interface AirPlayListener {
    /** SET_PARAMETER の volume: (dB、0 が最大、-144 以下はミュート相当)。 */
    fun onVolumeDb(db: Double)
    /** TEARDOWN が来た。 */
    fun onTeardown(session: AirPlaySession)
    /** SETUP 1 でストリーム鍵が決まった (タイミングサーバーの起動どき)。 */
    fun onStreamKeyReady(session: AirPlaySession)
    /** SETUP 2 で音声ストリームの形式が決まった (データ/コントロール受信の起動どき)。 */
    fun onAudioStreamConfigured(session: AirPlaySession)
    /** DACP メタデータなどの plist が SET_PARAMETER で届いた (Phase 4 で解釈する)。 */
    fun onMetadataPlist(session: AirPlaySession, body: ByteArray)
    /** pair-verify が完了した。 */
    fun onClientVerified(session: AirPlaySession)
    /** クライアントが PAUSE を送ってきた。 */
    fun onPauseRequest(session: AirPlaySession) {}
    /** クライアントが RECORD (再生開始/再開) を送ってきた。 */
    fun onRecordRequest(session: AirPlaySession) {}
    /** すぐ鳴らす音声(UDP)が、始まった・途切れたあとまた届き始めた。 */
    fun onAudioStart(session: AirPlaySession) {}
    /** クライアントが FLUSH を送ってきた (溜まった音は stream 側で捨て済み)。 */
    fun onFlushRequest(session: AirPlaySession) {}
    /** 音量でもメタデータでもない SET_PARAMETER (progress など)。 */
    fun onSetParameterOther(session: AirPlaySession, contentType: String?, body: ByteArray) {}
    /** カバー画像が SET_PARAMETER で届いた (image/jpeg など)。 */
    fun onArtwork(session: AirPlaySession, contentType: String, body: ByteArray) {}
}

/**
 * AirPlay 受信機の RTSP サーバーとプロトコル処理。GoAirPlay の main.go / setup.go の
 * ハンドラ部分の移植。発見 (mDNS) は Phase 2、UDP 受信と再生は Phase 3/4 が担い、
 * ここでは TXT レコードの定義と SETUP までの状態遷移を提供する。
 */
internal class AirPlayReceiver(
    val identity: AirPlayIdentity,
    receiverName: String,
    val deviceId: String,
    private val listener: AirPlayListener,
    private val log: (String) -> Unit = {},
    /** 待ち受けるアドレス(LAN の IPv4。null ならすべて。アプリからは LAN だけにする) */
    private val bindAddress: java.net.InetAddress? = null,
    /** この受信機の識別子(/info の pi。端末ごと・入れたときごとに違う値) */
    private val pairingId: String = "2f1a4d2c-0000-4000-8000-000000000000",
    /**
     * AirPlay 2 として広告するか(HomeKit のペアリング・暗号化した通信・バッファ再生)。
     * false なら以前と同じ AirPlay 1 の受信機(FairPlay・UDP だけ)
     */
    val airplay2: Boolean = false,
    /** バッファ再生の音声のデコーダーを作る(ct 2 = ALAC、4 = AAC。作れなければ null) */
    private val packetDecoder: (ct: Int, spf: Int) -> PacketDecoder? = { ct, spf -> if (ct == 2) AlacPacketDecoder(spf) else null },
) {
    /** 受信機の名前(mDNS の名前は 63 バイトまでなので、"MAC@" を付けても収まるよう 50 バイトまでに切る) */
    @Volatile var receiverName: String = truncateUtf8(receiverName, NAME_MAX_BYTES)

    /** 今音を流している送信元(ここからの操作だけ受け付ける。SETUP で決まり、TEARDOWN で外れる) */
    @Volatile private var active: AirPlaySession? = null
    @Volatile
    var running: Boolean = false
        private set

    private var serverSocket: ServerSocket? = null
    private var responder: MdnsResponder? = null
    private var rtspPort: Int = RTSP_PORT

    /** UDP 受信 (タイミング / データ / 制御) と ALAC デコード (Phase 3)。 */
    internal val stream = AirPlayStream(log, bindAddress).also { s ->
        s.onAudioStart = { active?.let { listener.onAudioStart(it) } }
    }

    /** バッファ再生でためる量(バイト)。メモリーの少ない端末では減らす */
    private val bufferSize: Long = minOf(AUDIO_BUFFER_SIZE, Runtime.getRuntime().maxMemory() / 16).coerceAtLeast(1L shl 20)

    /**
     * リモコンのやり取り(MediaRemote)に対応している送信元。いる間は、状態の旗の 11 番(DeviceSupportsRelay)を立て、
     * グループの番号も送信元のものにして、知らせ直す(shairport-sync・AirPort Express と同じ)。
     * 旗が無いと、送信元はやり取りの開始を 400 で断り、AirPlay 2 では曲送りなどが効かない
     */
    @Volatile private var relaySession: AirPlaySession? = null
    private val statusFlags: Long get() = if (relaySession != null) 0x4L or (1L shl 11) else 0x4L

    private fun setRelay(session: AirPlaySession?) {
        if (relaySession === session) return
        relaySession = session
        // (広告が失敗しても、受信は続ける)
        runCatching { responder?.update(services()) }
        log("[ap2] remote control: status flags 0x%x".format(statusFlags))
    }

    /** つながっている送信元の接続(止めるときに閉じる) */
    private val conns = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Socket, Boolean>())

    /** AirPlay 2 の識別子(psi)と、公開鍵(16 進) */
    private val psi: String = java.util.UUID.nameUUIDFromBytes(("psi:" + pairingId).toByteArray()).toString().uppercase()
    private val pkHex: String = identity.edPublicBytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    fun raopTxt(): List<String> = if (airplay2) listOf(
        "txtvers=1", "ch=2", "cn=0,1,2,3", "da=true", "et=0,3,5", "md=0,1,2",
        "pw=false", "sr=44100", "ss=16", "tp=UDP", "vn=65537", "vs=$AP2_SOURCE_VERSION",
        "am=$AP2_MODEL", "sf=0x4", "ft=${featuresString(AP2_FEATURES)}", "pk=$pkHex",
    ) else listOf(
        "txtvers=1", "ch=2", "cn=0,1,2,3", "da=true", "et=0,3,5", "md=0,1,2",
        "pw=false", "sr=44100", "ss=16", "tp=UDP", "vn=65537", "vs=220.68",
        "am=AppleTV3,2", "sf=0x4",
    )

    fun airplayTxt(): List<String> = if (airplay2) listOf(
        "acl=0", "deviceid=${deviceId.uppercase()}", "fex=${featuresEx(AP2_FEATURES)}",
        "features=${featuresString(AP2_FEATURES)}", "flags=0x%x".format(statusFlags),
        "gid=${relaySession?.remoteInfo?.groupUuid ?: pairingId}", "igl=0", "gcgl=${if (relaySession?.groupHasLeader == true) 1 else 0}",
        "model=$AP2_MODEL", "protovers=1.1", "pi=$pairingId", "psi=$psi", "pk=$pkHex",
        "srcvers=$AP2_SOURCE_VERSION", "vv=1",
    ) else listOf(
        "deviceid=$deviceId", "features=0x5A7FFFF7,0x1E", "flags=0x4",
        "model=AppleTV3,2", "pw=false", "srcvers=220.68", "vv=2",
    )

    /** 送信元が最後に決めた音量(dB。GET_PARAMETER で答える) */
    @Volatile private var volumeDb: Double = -15.0

    /** RAOP の mDNS インスタンス名: "<MAC (コロンなし小文字)>@<受信機名>"。 */
    fun raopInstance(): String = deviceId.replace(":", "") + "@" + receiverName

    /**
     * mDNS で受信機を広告する (Phase 2)。RTSP の start() とは独立に呼び、
     * 止めるときは stop() が両方を止める。
     */
    fun startAdvertising(localIp: java.net.InetAddress) {
        if (responder != null) return
        val r = MdnsResponder(localIp, rtspPort, MdnsResponder.sanitizeHostName(receiverName), services(), log)
        responder = r
        r.start()
    }

    private fun services() = listOf(
        MdnsResponder.Service("_raop._tcp.local", raopInstance() + "._raop._tcp.local", raopTxt()),
        MdnsResponder.Service("_airplay._tcp.local", receiverName + "._airplay._tcp.local", airplayTxt()),
    )

    /**
     * mDNS の広告だけをやり直す(Wi-Fi のつなぎ直しでマルチキャストの参加が外れたときなど)。
     * 再生中の接続(RTSP)はそのまま。
     */
    fun restartAdvertising(localIp: java.net.InetAddress) {
        responder?.stop(goodbye = false)
        responder = null
        startAdvertising(localIp)
    }

    fun start(port: Int = RTSP_PORT) {
        if (running) return
        rtspPort = port
        // LAN のアドレスだけで待ち受ける(モバイル回線など、ほかの回線からはつながらないように)
        val ss = if (bindAddress != null) ServerSocket(port, 50, bindAddress) else ServerSocket(port)
        serverSocket = ss
        running = true
        safeThread("airplay-rtsp-accept") {
            while (running) {
                val conn = try {
                    ss.accept()
                } catch (e: Exception) {
                    break
                }
                if (activeConns.incrementAndGet() > MAX_CONNS) {
                    activeConns.decrementAndGet()
                    log("[conn] too many connections, rejecting")
                    runCatching { conn.close() }
                    continue
                }
                safeThread("airplay-rtsp-conn") {
                    try { handleConn(conn) } finally { activeConns.decrementAndGet() }
                }
            }
        }
        log("[rtsp] listening on :$port")
    }

    fun stop() {
        running = false
        currentBuffered?.let { runCatching { it.close() } }
        currentBuffered = null
        stream.stopAll()
        responder?.stop()
        responder = null
        try {
            serverSocket?.close()
        } catch (e: Exception) {
            // 終了時の例外は無視する。
        }
        serverSocket = null
        // つながったままの送信元も切る(残すと、起動し直したあとの新しい再生を、前の接続の後始末が止めてしまう)
        for (c in conns) runCatching { c.close() }
        relaySession = null
    }

    // ---------- 接続処理 ----------

    private class Response(
        val status: String,
        val extraHeaders: List<String> = emptyList(),
        val body: ByteArray? = null,
        val contentType: String = "",
    )

    private val activeConns = java.util.concurrent.atomic.AtomicInteger(0)

    private fun handleConn(conn: Socket) {
        val session = AirPlaySession()
        try {
            handleConn(conn, session)
        } finally {
            conns.remove(conn)
            closed(session)
        }
    }

    private fun handleConn(conn: Socket, session: AirPlaySession) {
        conn.use {
            val remote = conn.remoteSocketAddress?.toString() ?: "?"
            session.remoteAddress = remote
            session.peerInet = conn.inetAddress
            session.socket = conn
            conns.add(conn)
            // (止めるのと重なって、閉じる相手の一覧に入りそこねた接続)
            if (!running) return
            session.localInet = conn.localAddress
            log("[conn] from $remote")
            val rawIn = BufferedInputStream(conn.getInputStream())
            val rawOut = BufferedOutputStream(conn.getOutputStream())
            var input: java.io.InputStream = rawIn
            var output: java.io.OutputStream = rawOut
            runCatching { conn.tcpNoDelay = true }
            conn.soTimeout = 120_000
            while (running) {
                val reqLine = readLine(input) ?: return
                if (reqLine.isEmpty()) continue
                val parts = reqLine.split(" ", limit = 3)
                if (parts.size < 3) {
                    log("[conn] malformed request line: $reqLine")
                    return
                }
                val method = parts[0]
                val uri = parts[1]

                val headers = HashMap<String, String>()
                var headerCount = 0
                while (true) {
                    val line = readLine(input) ?: return
                    if (line.isEmpty()) break
                    if (++headerCount > MAX_HEADERS) {
                        log("[conn] too many headers, closing")
                        return
                    }
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                    }
                }
                var body = ByteArray(0)
                val clRaw = headers["content-length"]
                val cl = clRaw?.toIntOrNull()
                if (clRaw != null && (cl == null || cl < 0 || cl > MAX_BODY)) {
                    log("[conn] bad content-length: $clRaw, closing")
                    return
                }
                if (cl != null && cl > 0) {
                    body = ByteArray(cl)
                    var read = 0
                    while (read < cl) {
                        val n = input.read(body, read, cl - read)
                        if (n < 0) return
                        read += n
                    }
                }

                log("[conn] $method $uri CSeq=${headers["cseq"]} len=${body.size}")
                // 音を流し始める送信元(SETUP・RECORD)からは、送信元を操作するための値(DACP-ID・Active-Remote)を覚える
                if (method == "SETUP" || method == "RECORD") {
                    // (操作の窓口を探せなくても、受信は続ける)
                    runCatching { conn.inetAddress?.hostAddress?.let { AirPlayDacp.onRequestHeaders(headers, it) } }
                }
                if (method == "RECORD") {
                    session.recorded = true
                    session.remote?.onRecord()
                }
                val resp = dispatch(session, method, uri, headers, body)

                val sb = StringBuilder()
                sb.append("RTSP/1.0 ").append(resp.status).append("\r\n")
                headers["cseq"]?.let { sb.append("CSeq: ").append(it).append("\r\n") }
                sb.append("Server: UCRT-AirPlay/1.0\r\n")
                for (h in resp.extraHeaders) sb.append(h).append("\r\n")
                if (resp.contentType.isNotEmpty()) sb.append("Content-Type: ").append(resp.contentType).append("\r\n")
                if (resp.body != null) sb.append("Content-Length: ").append(resp.body.size).append("\r\n")
                sb.append("\r\n")
                output.write(sb.toString().toByteArray(Charsets.US_ASCII))
                if (resp.body != null) output.write(resp.body)
                output.flush()
                // ペアリングがこの応答で済んだ: ここから先は暗号化して読み書きする(AirPlay 2)
                val secret = session.pendingSecret
                if (secret != null) {
                    session.pendingSecret = null
                    session.encrypted = true
                    val (readKey, writeKey) = HapPairing.controlKeys(secret)
                    input = BufferedInputStream(HapReader(rawIn, readKey))
                    output = HapWriter(rawOut, writeKey)
                    log("[hap] control channel encrypted")
                }
            }
        }
    }

    /** CRLF / LF どちらでも 1 行読む。EOF または長すぎる行では null(接続を閉じる)。 */
    private fun readLine(input: java.io.InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) return if (sb.isEmpty()) null else sb.toString().trim()
            if (c == '\n'.code) break
            if (sb.length >= MAX_LINE) {
                log("[conn] line too long, closing")
                return null
            }
            if (c != '\r'.code) sb.append(c.toChar())
        }
        return sb.toString().trim()
    }

    private fun dispatch(
        session: AirPlaySession,
        method: String,
        uri: String,
        headers: Map<String, String>,
        body: ByteArray,
    ): Response {
        // 認証(pair-verify)の前に受け付けるのは、情報・認証そのもの・OPTIONS だけ
        // (iOS は "/info?txtAirPlay?txtRAOP" の形でも聞いてくる。CSeq も付かない)
        val isInfo = method == "GET" && (uri == "/info" || uri.startsWith("/info?"))
        val open = isInfo || method == "OPTIONS" ||
            (method == "POST" && (uri == "/pair-setup" || uri == "/pair-verify"))
        // AirPlay 1 のときは、認証をせずに昔ながらの手順(fp-setup → ANNOUNCE → SETUP → RECORD)でつないでくる送信元がある。
        // 公開鍵を広告していないので、認証は送信元が選ぶ(断ると、つながらない)
        if (airplay2 && !open && !session.verified) {
            log("[conn] $method $uri before pair-verify - refused")
            return Response("403 Forbidden")
        }
        // 再生の操作は、今音を流している送信元からだけ(ほかの端末が勝手に止めたり、音量を変えたりできないように)
        val control = method == "SET_PARAMETER" || method == "RECORD" || method == "PAUSE" || method == "FLUSH" || method == "TEARDOWN" ||
            method == "SETRATEANCHORTIME" || method == "FLUSHBUFFERED"
        val cur = active
        if (control && cur != null && cur !== session) {
            // 流していない送り元が終わる(TEARDOWN)のは受け付ける(断ると、送り元によってはこの受信機を使えなくなったと見なすため)。
            // 流している音には触らない
            if (method == "TEARDOWN") {
                log("[conn] TEARDOWN from a sender that is not playing - accepted without touching the current stream")
                return Response("200 OK")
            }
            // これから流す送信元(SETUP の途中): 命令の順番は送信元によって違い、iPhone(AirPlay 1)は音声の SETUP の前に
            // RECORD や音量を送ってくる。断ると、前のつなぎが残っているときにつながらなくなるので、受け付けて音量だけ覚えておく
            if (session.setupSeen) {
                if (method == "SET_PARAMETER") volumeOf(body)?.let { session.pendingVolume = it }
                log("[conn] $method from a sender that is about to play - accepted")
                return if (method == "RECORD") recordResponse(session) else Response("200 OK")
            }
            log("[conn] $method from a sender that is not playing - refused")
            return Response("403 Forbidden")
        }
        return when {
            isInfo -> {
                val b = buildInfoResponse(body, uri.substringAfter('?', ""))
                log("[info] responding ${b.size} bytes")
                Response("200 OK", body = b, contentType = "application/x-apple-binary-plist")
            }
            method == "POST" && uri == "/pair-setup" && HapPairing.isHap(headers, body, 32) -> {
                // AirPlay 2(HomeKit の形。一時的なペアリングなら、この応答のあとで暗号化に切り替える)
                val hap = session.hap ?: HapPairing(deviceId.uppercase(), identity).also { session.hap = it }
                val out = try { hap.setup(body) } catch (e: Exception) {
                    log("[hap] pair-setup failed: ${e.message}")
                    return Response("500 Internal Server Error")
                }
                hapPaired(session, hap, "pair-setup")
                Response("200 OK", body = out, contentType = "application/octet-stream")
            }
            method == "POST" && uri == "/pair-verify" && HapPairing.isHap(headers, body, 68) -> {
                val hap = session.hap ?: HapPairing(deviceId.uppercase(), identity).also { session.hap = it }
                val out = try { hap.verify(body) } catch (e: Exception) {
                    log("[hap] pair-verify failed: ${e.message}")
                    return Response("500 Internal Server Error")
                }
                hapPaired(session, hap, "pair-verify")
                Response("200 OK", body = out, contentType = "application/octet-stream")
            }
            method == "POST" && uri == "/pair-setup" -> {
                if (body.size != 32) {
                    log("[pair-setup] unexpected body length ${body.size}")
                    Response("400 Bad Request")
                } else {
                    session.clientEdPub = body.copyOf()
                    log("[pair-setup] got client Ed25519 pk, returning ours")
                    Response("200 OK", body = identity.edPublicBytes, contentType = "application/octet-stream")
                }
            }
            method == "POST" && uri == "/pair-verify" -> {
                val b = pairVerify(session, body)
                if (b == null) Response("400 Bad Request")
                else Response("200 OK", body = b, contentType = "application/octet-stream")
            }
            method == "POST" && uri == "/fp-setup" -> {
                val b = FairPlay.handle(session, body)
                if (b == null) Response("400 Bad Request")
                else Response("200 OK", body = b, contentType = "application/octet-stream")
            }
            method == "ANNOUNCE" -> Response(handleAnnounce(session, body))
            method == "SETUP" && headers["transport"] != null -> handleClassicSetup(session, headers["transport"]!!)
            method == "SETUP" -> {
                val (b, status) = handleSetup(session, body)
                if (b == null) Response(status)
                else Response(status, body = b, contentType = "application/x-apple-binary-plist")
            }
            method == "OPTIONS" -> Response(
                "200 OK",
                extraHeaders = listOf(
                    "Public: ANNOUNCE, SETUP, RECORD, PAUSE, FLUSH, TEARDOWN, OPTIONS, GET_PARAMETER, SET_PARAMETER" +
                        if (airplay2) ", FLUSHBUFFERED, SETRATEANCHORTIME, SETPEERS, SETPEERSX, POST, GET" else "",
                ),
            )
            method == "SET_PARAMETER" && body.size < 256 && body.toString(Charsets.US_ASCII).startsWith("volume:") -> {
                volumeOf(body)?.let { applyVolume(it) }
                Response("200 OK")
            }
            method == "GET_PARAMETER" -> {
                if (body.toString(Charsets.US_ASCII).contains("volume")) {
                    Response(
                        "200 OK",
                        body = String.format(java.util.Locale.ROOT, "volume: %.6f\r\n", volumeDb).toByteArray(Charsets.US_ASCII),
                        contentType = "text/parameters",
                    )
                } else {
                    Response("200 OK")
                }
            }
            method == "SETRATEANCHORTIME" -> {
                val p = plist(body)
                val rtp = if (p.containsKey("rtpTime")) (p["rtpTime"] as? Number)?.toLong() else null
                val rate = (p["rate"] as? Number)?.toDouble()?.let { if (it > 0.0) 1 else 0 }
                val b = session.buffered
                if (b != null) b.setAnchor(rtp, rate) else log("[ap2] SETRATEANCHORTIME without a buffered stream")
                when (rate) {
                    0 -> listener.onPauseRequest(session)
                    1 -> listener.onRecordRequest(session)
                }
                Response("200 OK")
            }
            method == "FLUSHBUFFERED" -> {
                val p = plist(body)
                val from = (p["flushFromSeq"] as? Number)?.toInt() ?: -1
                val until = (p["flushUntilSeq"] as? Number)?.toInt() ?: 0
                session.buffered?.flush(from, until)
                if (from < 0) listener.onFlushRequest(session)
                Response("200 OK")
            }
            method == "POST" && uri == "/feedback" && active === session && session.streamType != 0L -> {
                session.buffered?.noteFeedback()
                // 鳴らしている音声の種類と周波数を答える(shairport-sync と同じ)
                val b = Bplist.write(mapOf("streams" to listOf(linkedMapOf<String, Any?>("type" to session.streamType, "sr" to 44100.0))))
                Response("200 OK", body = b, contentType = "application/x-apple-binary-plist")
            }
            method == "POST" && uri == "/command" && headers["x-apple-streamid"] != null -> {
                // リモコンのやり取りの返事や知らせ。空の plist を返す(shairport-sync と同じ)
                val data = (plist(body)["params"] as? Map<*, *>)?.get("data") as? ByteArray
                if (data != null) runCatching { session.remote?.onSenderData(data) }
                Response("200 OK", body = Bplist.write(emptyMap<String, Any?>()), contentType = "application/x-apple-binary-plist")
            }
            method == "POST" && (uri == "/feedback" || uri == "/command" || uri == "/audioMode" || uri == "/configure" ||
                uri == "/pair-add" || uri == "/pair-remove" || uri == "/pair-list") -> {
                // (AirPlay 2 の送信元が 2 秒ごとに送る生存確認など。答えるだけ)
                Response("200 OK")
            }
            method == "SETPEERS" || method == "SETPEERSX" -> {
                // (複数の部屋で鳴らすときの相手。PTP の時計を使えないので、聞くだけ)
                log("[ap2] $method (${body.size} bytes)")
                Response("200 OK")
            }
            method == "SET_PARAMETER" && headers["content-type"] == "application/x-dmap-tagged" -> {
                listener.onMetadataPlist(session, body)
                Response("200 OK")
            }
            method == "SET_PARAMETER" && headers["content-type"]?.startsWith("image/") == true -> {
                listener.onArtwork(session, headers["content-type"]!!, body)
                Response("200 OK")
            }
            method == "SET_PARAMETER" -> {
                listener.onSetParameterOther(session, headers["content-type"], body)
                Response("200 OK")
            }
            method == "PAUSE" -> {
                log("[conn] PAUSE")
                listener.onPauseRequest(session)
                Response("200 OK")
            }
            method == "RECORD" -> {
                log("[conn] RECORD (play/resume from sender)")
                listener.onRecordRequest(session)
                recordResponse(session)
            }
            method == "FLUSH" -> {
                // RTP-Info: seq=...;rtptime=... (この時刻より前の音は捨てる。曲送り・一時停止のとき)
                val rtptime = headers["rtp-info"]?.split(';')?.firstOrNull { it.trim().startsWith("rtptime=") }
                    ?.substringAfter('=')?.trim()?.toLongOrNull()
                log("[conn] FLUSH (pause/skip on sender)" + if (rtptime != null) " rtptime=$rtptime" else "")
                stream.reset(rtptime ?: -1L)
                listener.onFlushRequest(session)
                Response("200 OK")
            }
            method == "TEARDOWN" -> {
                // AirPlay 2: streams があれば、その音声だけを終える(つなぎは残す)。無ければつなぎごと
                val streams = plist(body)["streams"] as? List<*>
                if (!streams.isNullOrEmpty() && session.buffered != null) {
                    // iPhone は曲ごとに音声だけを終えて、すぐ次の音声を SETUP する。
                    // 再生(出力)は止めずに無音で待つ(止めると、曲ごとに出力を作り直して、頭が途切れる)
                    closeBuffered(session, keepWaiting = true)
                    session.streamType = 0L
                    stream.reset()
                    log("[conn] TEARDOWN (streams only; output kept for the next stream)")
                    return Response("200 OK")
                }
                closeBuffered(session)
                if (streams.isNullOrEmpty()) {
                    closeEvents(session)
                    if (relaySession === session) setRelay(null)
                }
                session.streamType = 0L
                if (active === session) {
                    active = null
                    stream.audioPeer = null
                    endBufferedMode()
                }
                stream.reset()
                if (streams.isNullOrEmpty()) stopQueryTime(session)
                listener.onTeardown(session)
                log("[conn] TEARDOWN" + if (!streams.isNullOrEmpty()) " (streams only)" else "")
                Response("200 OK")
            }
            else -> {
                log("[conn] unhandled $method $uri - answering 200 empty")
                Response("200 OK")
            }
        }
    }

    /** 接続が切れた: その送信元が流していたなら、流している相手を外す */
    private fun closed(session: AirPlaySession) {
        closeBuffered(session)
        closeEvents(session)
        if (relaySession === session) setRelay(null)
        stopQueryTime(session)
        if (active === session) {
            active = null
            stream.audioPeer = null
            endBufferedMode()
            // 送信元が TEARDOWN を送らずに切った(アプリの終了・Wi-Fi が切れたなど): 再生を終える
            // (以前は AirPlay 1 では無音のまま再生中になり続け、次の送信元がつながらないこともあった)
            log("[conn] sender disconnected; ending playback")
            stream.reset()
            // (受信機を止めたときは、止めた側が再生も終えている)
            if (running) listener.onTeardown(session)
        }
    }

    /**
     * この送信元を、今流している相手にする。前の送信元がいたら、そのつなぎを閉じて終わったことを知らせる
     * (Apple の受信機と同じ。閉じないと、前の送信元は鳴っているつもりで音を送り続ける)
     */
    private fun takeOver(session: AirPlaySession) {
        val prev = active
        active = session
        stream.audioPeer = session.peerInet
        if (prev != null && prev !== session) {
            log("[conn] taking over from ${prev.remoteAddress}")
            closeBuffered(prev)
            prev.streamType = 0L
            runCatching { prev.socket?.close() }
        }
        session.pendingVolume?.let { applyVolume(it) }
        session.pendingVolume = null
    }

    private fun volumeOf(body: ByteArray): Double? {
        if (body.size > 256) return null
        val s = body.toString(Charsets.US_ASCII)
        if (!s.startsWith("volume:")) return null
        return s.removePrefix("volume:").trim().lineSequence().first().trim().toDoubleOrNull()?.takeIf { !it.isNaN() }
    }

    private fun applyVolume(db: Double) {
        volumeDb = db
        listener.onVolumeDb(db)
        log("[conn] volume set to $db dB")
    }

    /** RECORD への答え。受信機の遅れ(サンプル)を知らせる(shairport-sync・UxPlay と同じ値) */
    private fun recordResponse(session: AirPlaySession): Response = Response(
        "200 OK",
        extraHeaders = if (session.encrypted) listOf("Audio-Latency: 0")
        else listOf("Audio-Latency: 11025", "Audio-Jack-Status: connected; type=analog"),
    )

    /** ペアリング(AirPlay 2)が済んだら、この送信元を受け入れ、応答のあとで暗号化に切り替える */
    private fun hapPaired(session: AirPlaySession, hap: HapPairing, what: String) {
        if (!hap.paired || session.encrypted || session.verified) return
        session.pendingSecret = hap.sharedSecret
        session.sharedSecret = hap.sharedSecret
        session.verified = true
        log("[hap] $what done")
        listener.onClientVerified(session)
    }

    /** 時刻を問い合わせている送信元(その接続が終わったら問い合わせをやめる) */
    @Volatile private var timingOwner: AirPlaySession? = null

    /** SETUP で送信元が知らせた timingPort へ、時刻を問い合わせ始める */
    private fun queryTime(session: AirPlaySession, req: Map<*, *>) {
        val port = (req["timingPort"] as? Number)?.toInt()?.takeIf { it in 1..65535 } ?: return
        val peer = session.peerInet ?: return
        timingOwner = session
        stream.startTimingQueries(peer, port)
    }

    private fun stopQueryTime(session: AirPlaySession) {
        if (timingOwner !== session) return
        timingOwner = null
        stream.stopTimingQueries()
    }

    private fun plist(body: ByteArray): Map<*, *> =
        if (body.isEmpty()) emptyMap<Any, Any>() else runCatching { Bplist.read(body) as? Map<*, *> }.getOrNull() ?: emptyMap<Any, Any>()

    /** バッファ再生の待ち(曲の切り替わり)をやめる(ほかのバッファ再生が動いていなければ) */
    private fun endBufferedMode() {
        if (currentBuffered == null) {
            stream.pcmFrames.buffered = false
            stream.pcmFrames.paused = false
        }
    }

    /** keepWaiting: 次の音声を待つ(再生側は無音のまま。AirPlay 2 の曲の切り替わり) */
    private fun closeBuffered(session: AirPlaySession, keepWaiting: Boolean = false) {
        val b = session.buffered ?: return
        session.buffered = null
        b.close()
        if (currentBuffered === b) {
            currentBuffered = null
            if (keepWaiting) {
                stream.pcmFrames.paused = true
            } else {
                stream.pcmFrames.buffered = false
                stream.pcmFrames.paused = false
            }
        }
    }

    /** 受信機全体で、いま鳴らしているバッファ再生(新しい送信元が来たら、前のものは終える) */
    @Volatile private var currentBuffered: AirPlayBuffered? = null

    /** 送信元が受け付けなかった操作(ほかの方法で送るため) */
    @Volatile var onRemoteFailed: (MediaCommand) -> Unit = {}

    /** 今流している送信元へ、AirPlay 2 の形で操作を送る。送れなければ false */
    fun sendRemote(c: MediaCommand): Boolean = active?.remote?.send(c) == true

    /** イベントの接続を、送信元の操作に使う。使えない送信元(ペアリングが以前の形など)なら false */
    private fun startRemote(session: AirPlaySession, c: java.net.Socket): Boolean {
        val secret = session.sharedSecret ?: return false
        val info = session.remoteInfo ?: return false
        val rc = AirPlayRemoteControl(c, secret, info, receiverName, AP2_MODEL, log, { onRemoteFailed(it) })
        session.remote?.close()
        session.remote = rc
        if (session.recorded) rc.onRecord()
        rc.start()
        return true
    }

    /** イベントの窓口を開く(送信元がつないでくる。送信元の操作に使う。使えなければ、届いたものを読み捨てる) */
    private fun openEvents(session: AirPlaySession): Int = synchronized(session.eventLock) {
        session.eventServer?.let { return@synchronized it.localPort }
        val ss = if (bindAddress != null) ServerSocket(0, 4, bindAddress) else ServerSocket(0)
        session.eventServer = ss
        safeThread("airplay-event-accept") {
            while (!ss.isClosed) {
                val c = try { ss.accept() } catch (e: Exception) { break }
                val remote = synchronized(session.eventLock) {
                    // つながってきたところで窓口が閉じられた: 閉じる側はこの接続を知らないので、ここで閉じる
                    if (session.eventServer !== ss) { runCatching { c.close() }; return@safeThread }
                    session.eventSockets.removeAll { it.isClosed }
                    session.eventSockets.add(c)
                    runCatching { startRemote(session, c) }.getOrDefault(false)
                }
                if (remote) continue
                safeThread("airplay-events") {
                    try {
                        val buf = ByteArray(1024)
                        val i = c.getInputStream()
                        while (!ss.isClosed && i.read(buf) >= 0) { /* 読み捨てる */ }
                    } catch (e: Exception) {
                        // 切れた
                    } finally {
                        runCatching { c.close() }
                    }
                }
            }
        }
        ss.localPort
    }

    private fun closeEvents(session: AirPlaySession): Unit = synchronized(session.eventLock) {
        session.remote?.close()
        session.remote = null
        for (c in session.eventSockets) runCatching { c.close() }
        session.eventSockets.clear()
        val ss = session.eventServer ?: return@synchronized
        session.eventServer = null
        runCatching { ss.close() }
        Unit
    }

    // ---------- pair-verify (GoAirPlay の pairVerify の移植) ----------

    private fun pairVerify(session: AirPlaySession, body: ByteArray): ByteArray? {
        if (body.size < 4) {
            log("[pair-verify] body too short: ${body.size}")
            return null
        }
        when (body[0].toInt()) {
            1 -> {
                if (body.size != 4 + 32 + 32) {
                    log("[pair-verify] step1 bad length ${body.size}")
                    return null
                }
                val theirEcdh = body.copyOfRange(4, 4 + 32)
                val theirEd = body.copyOfRange(4 + 32, 4 + 64)
                session.peerEcdh = theirEcdh
                if (session.clientEdPub == null) session.clientEdPub = theirEd
                val keys = PairCrypto.generateX25519()
                session.ecdhPriv = keys.priv
                session.ourEcdhPub = keys.pubBytes
                val secret = try {
                    PairCrypto.x25519Secret(keys.priv, theirEcdh)
                } catch (e: Exception) {
                    log("[pair-verify] ECDH failed: ${e.message}")
                    return null
                }
                session.ecdhSecret = secret
                session.handshake = true

                // 署名 = Ed25519(自 ECDH 公開鍵 || 相手 ECDH 公開鍵)、AES-CTR で暗号化。
                val sig = identity.sign(keys.pubBytes + theirEcdh)
                val enc = PairCrypto.aesCtrWithSecret(secret, sig)
                log("[pair-verify] step1 OK")
                return keys.pubBytes + enc
            }
            0 -> {
                if (body.size != 4 + 64) {
                    log("[pair-verify] step2 bad length ${body.size}")
                    return null
                }
                if (!session.handshake) {
                    log("[pair-verify] step2 without step1")
                    return null
                }
                val secret = session.ecdhSecret ?: return null
                val priv = session.ecdhPriv ?: return null
                val ourPub = session.ourEcdhPub ?: return null
                val clientEd = session.clientEdPub ?: return null
                val theirEcdh = session.peerEcdh ?: return null
                // クライアントは CTR ブロックを 1 つ (64 バイト) 消費済み。
                // CTR のキーストリームは位置で決まるので、先行 64 バイトとまとめて
                // 処理して後半を取ることで、進んだ位置からの復号を再現する。
                val (key, iv) = PairCrypto.deriveKeyIV(secret)
                val combined = PairCrypto.aesCtr(key, iv, ByteArray(64) + body.copyOfRange(4, 4 + 64))
                val sig = combined.copyOfRange(64, 128)
                val msg = theirEcdh + ourPub
                if (!AirPlayIdentity.verify(clientEd, msg, sig)) {
                    log("[pair-verify] step2 signature INVALID")
                    return null
                }
                session.verified = true
                listener.onClientVerified(session)
                log("[pair-verify] step2 OK - client verified")
                return ByteArray(0)
            }
            else -> {
                log("[pair-verify] unknown step byte ${body[0]}")
                return null
            }
        }
    }

    // ---------- /info ----------

    private fun txtWire(txt: List<String>): ByteArray {
        var out = ByteArray(0)
        for (e in txt) {
            val b = e.toByteArray(Charsets.US_ASCII)
            out += byteArrayOf(b.size.toByte()) + b
        }
        return out
    }

    private fun buildInfoResponse(reqBody: ByteArray, query: String = ""): ByteArray {
        // "/info?txtAirPlay?txtRAOP" の形: 聞かれた TXT も、ふつうの答えに付ける
        val extra = LinkedHashMap<String, Any?>()
        if (query.contains("txtAirPlay")) extra["txtAirPlay"] = txtWire(airplayTxt())
        if (query.contains("txtRAOP")) extra["txtRAOP"] = txtWire(raopTxt())
        // qualifier 要求か {"qualifier": ["txtAirPlay"|"txtRAOP"]}
        if (reqBody.isNotEmpty()) {
            try {
                val req = Bplist.read(reqBody) as? Map<*, *>
                val q = (req?.get("qualifier") as? List<*>)?.firstOrNull() as? String
                when (q) {
                    "txtAirPlay" -> return Bplist.write(mapOf("txtAirPlay" to txtWire(airplayTxt())))
                    "txtRAOP" -> return Bplist.write(mapOf("txtRAOP" to txtWire(raopTxt())))
                }
            } catch (e: Exception) {
                // qualifier でなければ通常の /info 応答に落ちる。
            }
        }
        if (airplay2) return Bplist.write(ap2Info() + extra)
        val features = 0x5A7FFFF7L or (0x1EL shl 32)
        val info = linkedMapOf<String, Any?>(
            "deviceID" to deviceId,
            "macAddress" to deviceId,
            "pk" to identity.edPublicBytes,
            "features" to features,
            "name" to receiverName,
            "pi" to pairingId,
            "vv" to 2L,
            "statusFlags" to 68L,
            "keepAliveLowPower" to true,
            "sourceVersion" to "220.68",
            "keepAliveSendStatsAsBody" to true,
            "model" to "AppleTV3,2",
            "initialVolume" to 0.0,
            "audioLatencies" to listOf(
                linkedMapOf<String, Any?>("type" to 100L, "audioType" to "default", "inputLatencyMicros" to 0L, "outputLatencyMicros" to false),
                linkedMapOf<String, Any?>("type" to 101L, "audioType" to "default", "inputLatencyMicros" to 0L, "outputLatencyMicros" to false),
            ),
            "audioFormats" to listOf(
                linkedMapOf<String, Any?>("type" to 100L, "audioInputFormats" to 0x3fffffcL, "audioOutputFormats" to 0x3fffffcL),
                linkedMapOf<String, Any?>("type" to 101L, "audioInputFormats" to 0x3fffffcL, "audioOutputFormats" to 0x3fffffcL),
            ),
            "displays" to listOf(
                linkedMapOf<String, Any?>(
                    "uuid" to "e0ff8a27-6738-3d56-8a16-cc53aacee925",
                    "width" to 1920L, "height" to 1080L,
                    "widthPixels" to 1920L, "heightPixels" to 1080L,
                    "widthPhysical" to 0L, "heightPhysical" to 0L,
                    "rotation" to false,
                    "refreshRate" to 1.0 / 60.0,
                    "maxFPS" to 30L,
                    "overscanned" to false,
                    "features" to 14L,
                ),
            ),
        )
        return Bplist.write(info + extra)
    }

    /** AirPlay 2 の /info(shairport-sync・ks-airplay-receiver と同じ項目) */
    private fun ap2Info(): Map<String, Any?> = linkedMapOf(
        "playbackCapabilities" to linkedMapOf<String, Any?>(
            "supportsInterstitials" to false, "supportsFPSSecureStop" to false, "supportsUIForAudioOnlyContent" to false,
        ),
        "canRecordScreenStream" to false,
        "keepAliveSendStatsAsBody" to false,
        "protocolVersion" to "1.1",
        "psi" to psi,
        "featuresEx" to featuresEx(AP2_FEATURES),
        "features" to AP2_FEATURES,
        "statusFlags" to statusFlags,
        "deviceID" to deviceId.uppercase(),
        "pi" to pairingId,
        "name" to receiverName,
        "model" to AP2_MODEL,
        "pk" to identity.edPublicBytes,
        "initialVolume" to volumeDb,
        "vv" to 1L,
        "volumeControlType" to 3L,
        "sourceVersion" to AP2_SOURCE_VERSION,
        "supportedFormats" to linkedMapOf<String, Any?>("audioStream" to 262144L, "bufferStream" to BUFFER_FORMATS),
    )

    // ---------- SETUP (GoAirPlay の handleSETUP の移植。UDP 受信は Phase 3) ----------

    /** FairPlay で包まれた音声の鍵を取り出す */
    private fun streamKey(session: AirPlaySession, keymsg: ByteArray, ekey: ByteArray): ByteArray {
        val pfKey = Playfair.decrypt(keymsg, ekey)
        val secret = session.ecdhSecret
        // pair-verify を済ませた送信元: 実際の鍵は SHA-512(playfair 鍵 || ECDH 秘密) の先頭 16 バイト。
        return if (secret != null && secret.size == 32) PairCrypto.sha512(pfKey + secret).copyOfRange(0, 16) else pfKey
    }

    /**
     * 昔ながらの手順の ANNOUNCE: 音声の形式と鍵が SDP で届く(shairport-sync と同じ読み方)。
     * 受けられるのは ALAC 44.1 kHz 16 bit 2ch(iPhone・iTunes の音楽はこれ)。返すのは RTSP の答え
     */
    private fun handleAnnounce(session: AirPlaySession, body: ByteArray): String {
        val sdp = ClassicSdp.parse(body.toString(Charsets.UTF_8))
        if (sdp == null) {
            log("[announce] refused: only ALAC 44.1 kHz 16-bit stereo is supported")
            return "415 Unsupported Media Type"
        }
        if (sdp.rsaKey) {
            // (et で RSA を広告していないので、ふつうは来ない)
            log("[announce] refused: RSA key")
            return "406 Not Acceptable"
        }
        val ekey = sdp.fpKey
        if (ekey != null) {
            val keymsg = session.fpKeymsg
            val iv = sdp.iv
            if (ekey.size != 72 || iv == null || iv.size != 16 || keymsg == null || keymsg.size != 164) {
                log("[announce] bad key: ${ekey.size}/${iv?.size} keymsg=${keymsg?.size}")
                return "400 Bad Request"
            }
            session.aesKey = streamKey(session, keymsg, ekey)
            session.aesIV = iv
        } else {
            session.aesKey = null
            session.aesIV = null
        }
        session.setupSeen = true
        session.announced = true
        session.streamCt = 2L
        session.streamSpf = sdp.spf.toLong()
        sdp.name?.let { session.senderName = it.take(64) }
        log("[announce] ALAC spf=${sdp.spf} encrypted=${ekey != null}")
        listener.onStreamKeyReady(session)
        return "200 OK"
    }

    /** 昔ながらの手順の SETUP: 送信元のポートが Transport ヘッダーで届き、こちらのポートを同じ形で答える */
    private fun handleClassicSetup(session: AirPlaySession, transport: String): Response {
        if (!session.announced) {
            log("[setup] Transport without ANNOUNCE - refused")
            return Response("455 Method Not Valid in This State")
        }
        fun port(k: String) = transport.split(';').map { it.trim() }.firstOrNull { it.startsWith("$k=", true) }
            ?.substringAfter('=')?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 }
        closeBuffered(session)
        takeOver(session)
        session.streamType = 96L
        val aes = session.aesKey
        val iv = session.aesIV
        if (aes != null && iv != null) stream.setKey(aes, iv) else stream.clearKey()
        stream.reset()
        stream.configure(session.streamCt.toInt(), session.streamSpf.toInt())
        listener.onAudioStreamConfigured(session)
        val peer = session.peerInet
        port("control_port")?.let { if (peer != null) stream.presetSenderControl(peer, it) }
        try {
            stream.startTiming()
            port("timing_port")?.let { queryTime(session, mapOf("timingPort" to it)) }
        } catch (e: Exception) {
            log("[ntp] start failed: ${e.message}")
        }
        try {
            stream.startDataControl()
        } catch (e: Exception) {
            log("[rtp] start failed: ${e.message}")
        }
        log("[setup] classic RTSP stream ready")
        return Response(
            "200 OK",
            extraHeaders = listOf(
                "Session: 1",
                "Transport: RTP/AVP/UDP;unicast;interleaved=0-1;mode=record;" +
                    "server_port=$UDP_DATA_PORT;control_port=$UDP_CONTROL_PORT;timing_port=$UDP_TIMING_PORT",
                "Audio-Jack-Status: connected; type=analog",
            ),
        )
    }

    private fun handleSetup(session: AirPlaySession, body: ByteArray): Pair<ByteArray?, String> {
        val req = try {
            Bplist.read(body) as? Map<*, *>
        } catch (e: Exception) {
            log("[setup] plist parse failed: ${e.message}")
            return null to "400 Bad Request"
        } ?: return null to "400 Bad Request"

        val resp = LinkedHashMap<String, Any?>()
        session.setupSeen = true

        // 送信元の名前(再生画面に「AirPlay "名前"」と出すため)
        (req["name"] as? String)?.takeIf { it.isNotBlank() }?.let { session.senderName = it.take(64) }

        // ---- SETUP 1: 鍵とタイミング ----
        val ekeyRaw = req["ekey"] as? ByteArray
        if (ekeyRaw != null) {
            val eivRaw = req["eiv"] as? ByteArray
            if (ekeyRaw.size != 72 || eivRaw == null || eivRaw.size != 16) {
                log("[setup] bad ekey/eiv lengths ${ekeyRaw.size}/${eivRaw?.size}")
                return null to "400 Bad Request"
            }
            val keymsg = session.fpKeymsg
            if (keymsg == null || keymsg.size != 164) {
                log("[setup] no FairPlay key message stored")
                return null to "400 Bad Request"
            }
            session.aesKey = streamKey(session, keymsg, ekeyRaw)
            log("[setup] stream key ready")
            session.aesIV = eivRaw.copyOf()
            resp["timingPort"] = UDP_TIMING_PORT.toLong()
            resp["eventPort"] = 0L
            listener.onStreamKeyReady(session)
            // (鍵を使い始めるのは、音声の SETUP で相手が決まったとき。ここで替えると、ほかの送信元の再生中の音が壊れる)
            try {
                stream.startTiming()
                queryTime(session, req)
            } catch (e: Exception) {
                log("[ntp] start failed: ${e.message}")
            }
        }

        // ---- AirPlay 2 の SETUP 1: 時計の方式とイベントの窓口(鍵は pair-setup で決まっている) ----
        val timing = req["timingProtocol"] as? String
        if (ekeyRaw == null && req["streams"] == null && (timing != null || req["isRemoteControlOnly"] == true)) {
            val relay = req["senderSupportsRelay"]
            if (req["isRemoteControlOnly"] == true) {
                // (リモコンだけの接続は、音を送ってくる相手ではないので、こちらからは操作しない)
                session.remoteInfo = null
            } else if (relay == true || (relay as? Number)?.toInt() == 1) {
                fun s(k: String) = (req[k] as? String)?.takeIf { it.isNotBlank() }?.take(128)
                session.remoteInfo = AirPlayRemoteControl.SenderInfo(s("name"), s("model"), s("osBuildVersion"), s("sessionCorrelationUUID"), s("groupUUID"))
                session.groupHasLeader = req["groupContainsGroupLeader"].let { it == true || (it as? Number)?.toInt() == 1 }
                // (SETUP に答える前に知らせる)
                setRelay(session)
            } else {
                setRelay(null)
                log("[ap2] remote control: not offered by the sender")
            }
            try {
                resp["eventPort"] = openEvents(session).toLong()
            } catch (e: Exception) {
                log("[ap2] event port failed: ${e.message}")
                return null to "500 Internal Server Error"
            }
            when (timing) {
                "PTP" -> {
                    // PTP の時計(319・320)は Android のアプリでは使えない。0 と答え、届いた指示の時刻で鳴らす
                    resp["timingPort"] = 0L
                    if (req.containsKey("timingPeerInfo")) {
                        val ip = session.localInet?.hostAddress ?: bindAddress?.hostAddress ?: ""
                        resp["timingPeerInfo"] = linkedMapOf<String, Any?>("Addresses" to listOf(ip), "ID" to ip)
                    }
                }
                "NTP" -> {
                    resp["timingPort"] = UDP_TIMING_PORT.toLong()
                    try {
                        stream.startTiming()
                        queryTime(session, req)
                    } catch (e: Exception) { log("[ntp] start failed: ${e.message}") }
                }
            }
            log("[ap2] session SETUP timing=$timing" + if (req["isRemoteControlOnly"] == true) " (remote control only)" else "")
            session.senderName?.let { listener.onStreamKeyReady(session) }
        }

        // ---- SETUP 2: ストリーム ----
        val streamsRaw = req["streams"] as? List<*>
        if (streamsRaw != null) {
            val resStreams = ArrayList<Any?>()
            for (si in streamsRaw) {
                val sm = si as? Map<*, *> ?: continue
                val typ = (sm["type"] as? Long) ?: 0L
                log("[setup] stream type=$typ ct=${sm["ct"]} spf=${sm["spf"]} audioFormat=${sm["audioFormat"]}")
                when (typ) {
                    96L -> { // 音声
                        session.streamCt = (sm["ct"] as? Long) ?: 0L
                        session.streamSpf = (sm["spf"] as? Long) ?: 0L
                        if (session.streamSpf !in 0L..AirPlayStream.MAX_SPF) {
                            log("[setup] refused: spf=${session.streamSpf}")
                            return null to "400 Bad Request"
                        }
                        // AirPlay 2 のすぐ鳴らす音声: 鍵は shk(ChaCha20-Poly1305)
                        val shk = sm["shk"] as? ByteArray
                        closeBuffered(session)
                        if (shk != null && shk.size == 32) {
                            if (session.streamCt == 0L) session.streamCt = 2L
                            log("[ap2] realtime audio (ChaCha)")
                        }
                        resStreams.add(
                            linkedMapOf<String, Any?>(
                                "type" to 96L,
                                "dataPort" to UDP_DATA_PORT.toLong(),
                                "controlPort" to UDP_CONTROL_PORT.toLong(),
                            ),
                        )
                        // この送信元を、今流している相手にする(あとから来た送信元が引き継ぐ)
                        // (前の送信元の音・位置・FLUSH の時刻が残っていると、始めの音を捨ててしまうので、始めからにする)
                        takeOver(session)
                        session.streamType = 96L
                        val aes = session.aesKey
                        val iv = session.aesIV
                        if (shk != null && shk.size == 32) stream.setChaChaKey(shk)
                        else if (aes != null && iv != null) stream.setKey(aes, iv)
                        stream.reset()
                        stream.configure(session.streamCt.toInt(), session.streamSpf.toInt())
                        listener.onAudioStreamConfigured(session)
                        // 送信側の制御ポート(送り直しを頼む先)。iPhone も UCRT も SETUP で知らせてくる
                        val cport = (sm["controlPort"] as? Long)?.toInt() ?: 0
                        val peer = session.peerInet
                        if (cport > 0 && peer != null) stream.presetSenderControl(peer, cport)
                        try {
                            stream.startDataControl()
                        } catch (e: Exception) {
                            log("[rtp] start failed: ${e.message}")
                        }
                    }
                    103L -> { // AirPlay 2 のバッファ再生(TCP で先まで送ってくる)
                        val shk = sm["shk"] as? ByteArray
                        val ct = ((sm["ct"] as? Long) ?: 4L).toInt()
                        val spf = ((sm["spf"] as? Long) ?: if (ct == 2) 352L else 1024L).toInt()
                        if (shk == null || shk.size != 32 || spf !in 1..AirPlayBuffered.MAX_SPF) {
                            log("[ap2] buffered stream refused: shk=${shk?.size} spf=$spf")
                            return null to "400 Bad Request"
                        }
                        if (ct != 2 && ct != 4) {
                            log("[ap2] buffered stream with unsupported ct=$ct")
                            return null to "501 Not Implemented"
                        }
                        // 受信機全体で 1 つだけ(あとから来た送信元が引き継ぐ)
                        closeBuffered(session)
                        currentBuffered?.let { runCatching { it.close() } }
                        stream.reset()
                        val b = try {
                            AirPlayBuffered(shk, ct, spf, stream.pcmFrames, bindAddress, packetDecoder, log, bufferSize)
                        } catch (e: Exception) {
                            log("[ap2] buffered stream failed: ${e.message}")
                            return null to "500 Internal Server Error"
                        }
                        session.buffered = b
                        currentBuffered = b
                        session.streamCt = ct.toLong()
                        session.streamSpf = spf.toLong()
                        resStreams.add(
                            linkedMapOf<String, Any?>(
                                "type" to 103L,
                                "dataPort" to b.dataPort.toLong(),
                                "audioBufferSize" to bufferSize,
                                "controlPort" to 0L,
                            ),
                        )
                        takeOver(session)
                        session.streamType = 103L
                        listener.onAudioStreamConfigured(session)
                    }
                    130L -> { // AirPlay 2 のリモコン(受け付けるだけ)
                        resStreams.add(linkedMapOf<String, Any?>("streamID" to 1L, "type" to 130L))
                    }
                    110L -> { // ミラーリング (受け付けるが復号はしない)
                        resStreams.add(
                            linkedMapOf<String, Any?>(
                                "type" to 110L,
                                "dataPort" to (UDP_DATA_PORT + 10).toLong(),
                            ),
                        )
                    }
                }
            }
            if (resStreams.isNotEmpty()) resp["streams"] = resStreams
        }

        val out = try {
            Bplist.write(resp)
        } catch (e: Exception) {
            log("[setup] response marshal failed: ${e.message}")
            return null to "500 Internal Server Error"
        }
        return out to "200 OK"
    }

    companion object {
        /**
         * AirPlay 2 の機能(shairport-sync・ks-airplay-receiver と同じ): 音声、バッファ再生(40)、PTP(41)、
         * HomeKit のペアリング(46・47・48)、メディアの操作(38)、以前のメタデータ(15〜17: ジャケット・進み具合・曲名)
         */
        const val AP2_FEATURES = 0x0001C340401FCA00L
        const val AP2_MODEL = "UCRT1,1"
        const val AP2_SOURCE_VERSION = "366.0"
        /** バッファ再生で、送信元に先まで送ってよいと知らせる量(バイト) */
        const val AUDIO_BUFFER_SIZE = 8L * 1024 * 1024
        /** バッファ再生で受けられる形式: AAC-LC 44.1 kHz と ALAC 44.1 kHz 16 bit(ともに 2ch) */
        const val BUFFER_FORMATS = 0x400000L or 0x40000L

        /** "0xLOW,0xHIGH"(mDNS の features の書き方) */
        fun featuresString(f: Long): String = "0x%X,0x%X".format(f and 0xFFFFFFFFL, f ushr 32)

        /** 8 バイトのリトルエンディアンを、= を付けない base64 にしたもの(fex) */
        fun featuresEx(f: Long): String {
            val b = ByteArray(8) { (f ushr (8 * it)).toByte() }
            val abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
            val sb = StringBuilder()
            var i = 0
            while (i < b.size) {
                val n = ((b[i].toInt() and 0xFF) shl 16) or
                    (if (i + 1 < b.size) (b[i + 1].toInt() and 0xFF) shl 8 else 0) or
                    (if (i + 2 < b.size) b[i + 2].toInt() and 0xFF else 0)
                val chars = if (i + 2 < b.size) 4 else if (i + 1 < b.size) 3 else 2
                for (k in 0 until chars) sb.append(abc[(n shr (18 - 6 * k)) and 63])
                i += 3
            }
            return sb.toString()
        }

        /**
         * デバイス ID を決める。使える MAC があればそれを、なければ Ed25519 の
         * 公開鍵から安定したローカル管理アドレスを導く (GoAirPlay と同じ規則)。
         */
        fun deviceIdFor(identity: AirPlayIdentity, mac: String?): String {
            if (!mac.isNullOrEmpty() && mac != "02:00:00:00:00:00" && mac != "00:00:00:00:00:00") {
                return mac.lowercase()
            }
            val b = identity.edPublicBytes.copyOfRange(0, 6)
            b[0] = ((b[0].toInt() and 0xFE) or 0x02).toByte()
            return b.joinToString(":") { "%02x".format(it.toInt() and 0xFF) }
        }
    }
}
