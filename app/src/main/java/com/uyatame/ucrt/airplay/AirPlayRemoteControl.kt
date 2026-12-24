package com.uyatame.ucrt.airplay

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.net.Socket
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** protobuf を書く最小限のもの(MediaRemote の、こちらから送る数種類の文だけ) */
internal class ProtoWriter {
    private val out = ByteArrayOutputStream()

    fun varint(v: Long): ProtoWriter {
        var x = v
        while (x and 0x7FL.inv() != 0L) {
            out.write(((x and 0x7F) or 0x80).toInt())
            x = x ushr 7
        }
        out.write(x.toInt())
        return this
    }

    fun uint(field: Int, v: Long): ProtoWriter { varint((field.toLong() shl 3)); return varint(v) }

    fun bytes(field: Int, b: ByteArray): ProtoWriter {
        varint((field.toLong() shl 3) or 2)
        varint(b.size.toLong())
        out.write(b, 0, b.size)
        return this
    }

    /** null なら書かない */
    fun string(field: Int, s: String?): ProtoWriter = if (s == null) this else bytes(field, s.toByteArray(Charsets.UTF_8))

    fun double(field: Int, v: Double): ProtoWriter {
        varint((field.toLong() shl 3) or 1)
        val bits = v.toRawBits()
        for (i in 0..7) out.write((bits ushr (8 * i)).toInt() and 0xFF)
        return this
    }

    fun toByteArray(): ByteArray = out.toByteArray()
}

/** protobuf の 1 つの文を、番号ごとの値(数は Long、かたまりは ByteArray)にする。形がおかしければ null */
internal fun protoFields(b: ByteArray, from: Int = 0, to: Int = b.size): Map<Int, Any>? {
    val m = HashMap<Int, Any>()
    var p = from
    fun varint(): Long? {
        var v = 0L
        var shift = 0
        while (p < to && shift < 64) {
            val c = b[p++].toInt()
            v = v or ((c and 0x7F).toLong() shl shift)
            if (c and 0x80 == 0) return v
            shift += 7
        }
        return null
    }
    while (p < to) {
        val key = varint() ?: return null
        val field = (key ushr 3).toInt()
        when ((key and 7).toInt()) {
            0 -> m[field] = varint() ?: return null
            1 -> {
                if (to - p < 8) return null
                var v = 0L
                for (i in 0..7) v = v or ((b[p + i].toLong() and 0xFF) shl (8 * i))
                m[field] = v
                p += 8
            }
            2 -> {
                val n = varint() ?: return null
                if (n < 0 || n > to - p) return null
                m[field] = b.copyOfRange(p, p + n.toInt())
                p += n.toInt()
            }
            5 -> { if (to - p < 4) return null; p += 4 }
            else -> return null
        }
    }
    return m
}

/** 長さ(varint)付きで並んだ文を、1 つずつに分ける */
internal fun protoFrames(b: ByteArray): List<ByteArray> {
    val r = ArrayList<ByteArray>()
    var p = 0
    while (p < b.size) {
        var n = 0L
        var shift = 0
        while (true) {
            if (p >= b.size || shift > 28) return r
            val c = b[p++].toInt()
            n = n or ((c and 0x7F).toLong() shl shift)
            if (c and 0x80 == 0) break
            shift += 7
        }
        if (n > b.size - p) return r
        r.add(b.copyOfRange(p, p + n.toInt()))
        p += n.toInt()
    }
    return r
}

/** MediaRemote の命令。[dacp] は同じ操作の DACP での名前、[position] は再生位置(秒。位置を変えるときだけ) */
internal data class MediaCommand(val code: Int, val dacp: String, val position: Double? = null) {
    companion object {
        /** DACP の命令の名前から。対応するものが無ければ null */
        fun of(dacp: String): MediaCommand? = when (dacp) {
            "play" -> MediaCommand(1, dacp)
            "pause" -> MediaCommand(2, dacp)
            "playpause" -> MediaCommand(3, dacp)
            "nextitem" -> MediaCommand(5, dacp)
            "previtem" -> MediaCommand(6, dacp)
            else -> dacp.removePrefix("setproperty?dacp.playingtime=").takeIf { it != dacp }?.toLongOrNull()
                ?.let { MediaCommand(45, dacp, it / 1000.0) }
        }
    }
}

/**
 * AirPlay 2 の送信元(iPhone など)を、受信側から操作する。
 *
 * AirPlay 2 では、送信元が受信機のイベントの窓口へつないできて、受信機はそこへ `POST /command` を送る。
 * まず MediaRemote のやり取りを始めてもらい(名前などを知らせる 3 つの文を送る)、そのあと再生・一時停止・次の曲などの命令を送る。
 * 手順と文の中身は shairport-sync(mrp_relay.c・ap2_event_receiver.c)、命令の形は pyatv の定義を読んで書いた。
 *
 * 送るのも答えを読むのも、専用の 1 つのスレッドだけで行う(答えは送った順に返るため)。
 */
internal class AirPlayRemoteControl(
    private val socket: Socket,
    /** ペアリングで決まった共有の秘密 */
    secret: ByteArray,
    private val sender: SenderInfo,
    private val receiverName: String,
    private val receiverModel: String,
    private val log: (String) -> Unit,
    /** 送信元が受け付けなかった命令(ほかの方法で送り直すため) */
    private val onFailed: (MediaCommand) -> Unit = {},
    /** RECORD のあと、やり取りを始めてもらうまでの時間(早すぎると断られる。AirPort Express は約 4 秒) */
    private val startDelayMs: Long = 4000L,
) {
    /** 送信元が SETUP で知らせた、送信元自身のこと */
    data class SenderInfo(val name: String?, val model: String?, val osBuild: String?, val sessionUuid: String?, val groupUuid: String?)

    // (イベントの接続は向きが逆。受信機が書くのが Write)
    private val input: InputStream =
        BufferedInputStream(HapReader(socket.getInputStream(), HapCrypto.hkdf(secret, "Events-Salt", "Events-Read-Encryption-Key")))
    private val output = HapWriter(socket.getOutputStream(), HapCrypto.hkdf(secret, "Events-Salt", "Events-Write-Encryption-Key"))

    private val queue = LinkedBlockingQueue<MediaCommand>()
    @Volatile private var recorded = false
    @Volatile private var closed = false

    /** 命令を送れるか */
    @Volatile var ready = false
        private set

    /** 答えを待っている命令(identifier ごと) */
    private val sent = java.util.concurrent.ConcurrentHashMap<String, MediaCommand>()

    @Volatile private var thread: Thread? = null

    fun start() { thread = safeThread("airplay-remote", log) { run() } }

    /** RECORD が来た(これより前に始めようとすると断られる) */
    fun onRecord() { recorded = true }

    /** 命令を送る。まだ送れなければ false */
    fun send(c: MediaCommand): Boolean {
        // (終わるところと重なって、並べた命令がどこへも送られずに消えることがないように、同じ鍵で守る)
        synchronized(queue) {
            if (!ready || closed) return false
            return queue.offer(c)
        }
    }

    fun close() {
        synchronized(queue) {
            closed = true
            ready = false
        }
        runCatching { socket.close() }
        // (始めるまでの待ち時間の途中でも、すぐに終わらせる)
        thread?.interrupt()
    }

    private fun run() {
        try {
            socket.soTimeout = 8000
            runCatching { socket.tcpNoDelay = true }
            while (!recorded) { if (closed) return; Thread.sleep(50) }
            var ok = false
            for (attempt in 1..ATTEMPTS) {
                Thread.sleep(startDelayMs)
                if (closed) return
                // (CSeq は、手本の shairport-sync は付けない。断られたら、付けた形も交互に試し、効いたほうを使い続ける)
                withCseq = attempt % 2 == 0
                val code = createSession()
                ok = code in 200..299
                log("[ap2] remote control: session ${if (ok) "accepted" else "refused ($code)"}, try $attempt${if (withCseq) " with CSeq" else ""}" + if (ok) "" else lastReply)
                if (ok) break
            }
            if (!ok) return
            for (m in listOf(deviceInfo(), connectionState(), updatesConfig())) {
                val code = post(STREAM, dataPlist(m))
                if (code !in 200..299) {
                    log("[ap2] remote control: greeting refused ($code)")
                    return
                }
            }
            ready = true
            log("[ap2] remote control: ready")
            while (!closed) {
                val c = queue.poll(1, TimeUnit.SECONDS) ?: continue
                val id = newId()
                if (sent.size > 20) sent.clear()
                sent[id] = c
                val code = try {
                    post(STREAM, dataPlist(command(c, id)))
                } catch (e: Exception) {
                    sent.remove(id)
                    if (!closed) onFailed(c)
                    throw e
                }
                log("[ap2] remote control: sent command ${c.code} -> $code")
                if (code !in 200..299) {
                    sent.remove(id)
                    onFailed(c)
                }
            }
        } catch (e: Exception) {
            if (!closed) log("[ap2] remote control ended: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            synchronized(queue) { ready = false }
            // (相手が切ったときも、断られたときも、接続を残さない)
            runCatching { socket.close() }
            // (送れずに残った命令は、ほかの方法へ)
            if (!closed) while (true) onFailed(queue.poll() ?: break)
        }
    }

    private fun createSession(): Int = post(
        0,
        linkedMapOf(
            "type" to "remoteConrolSessionCreate", // (つづりはこのとおり)
            "streamID" to STREAM.toLong(),
            "clientTypeUUID" to CLIENT_TYPE,
            "clientUUID" to newId(),
        ),
    )

    private fun dataPlist(message: ByteArray): Map<String, Any?> = mapOf(
        "params" to mapOf("data" to ProtoWriter().varint(message.size.toLong()).toByteArray() + message),
    )

    private var withCseq = false
    private var cseq = 0
    /** 断られたときの答えの中身(調べるため) */
    private var lastReply = ""

    /** POST /command を送って、答えの番号を返す */
    private fun post(stream: Int, plist: Map<String, Any?>): Int {
        val body = Bplist.write(plist)
        val head = "POST /command RTSP/1.0\r\nContent-Length: ${body.size}\r\n" +
            (if (withCseq) "CSeq: ${++cseq}\r\n" else "") +
            (if (stream != 0) "X-Apple-StreamID: $stream\r\n" else "") +
            "Content-Type: application/x-apple-binary-plist\r\n\r\n"
        output.write(head.toByteArray(Charsets.US_ASCII))
        output.write(body)
        output.flush()
        val status = readLine()
        var len = 0
        while (true) {
            val l = readLine()
            if (l.isEmpty()) break
            if (l.startsWith("content-length:", ignoreCase = true)) len = l.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        if (len !in 0..MAX_REPLY) throw java.io.IOException("reply too long: $len")
        val reply = ByteArrayOutputStream()
        repeat(len) {
            val c = input.read()
            if (c < 0) throw EOFException("event channel closed")
            if (reply.size() < 512) reply.write(c)
        }
        val code = status.split(' ').getOrNull(1)?.toIntOrNull() ?: 0
        lastReply = if (code in 200..299) "" else ": $status" + describe(reply.toByteArray())
        return code
    }

    private fun describe(b: ByteArray): String {
        if (b.isEmpty()) return ""
        val p = runCatching { Bplist.read(b) }.getOrNull()
        return " " + (p?.toString() ?: String(b, Charsets.ISO_8859_1).map { if (it in ' '..'~') it else '.' }.joinToString("")).take(200)
    }

    private fun readLine(): String {
        val sb = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) throw EOFException("event channel closed")
            if (c == '\n'.code) return sb.toString().trim()
            if (sb.length > 4096) throw java.io.IOException("reply line too long")
            sb.append(c.toChar())
        }
    }

    /** 送信元が、やり取りの番号を付けて送ってきたもの(命令の結果など) */
    fun onSenderData(data: ByteArray) {
        for (frame in protoFrames(data)) {
            val m = protoFields(frame) ?: continue
            if (m[1] != 2L) continue // SEND_COMMAND_RESULT だけを見る
            val id = (m[2] as? ByteArray)?.toString(Charsets.UTF_8)
            val c = (if (id != null) sent.remove(id) else null) ?: continue
            val r = (m[7] as? ByteArray)?.let { protoFields(it) } ?: emptyMap()
            val error = r[1] as? Long ?: 0L
            val status = r[2] as? Long ?: 0L
            log("[ap2] remote control: command ${c.code} result: error=$error status=$status")
            if (error != 0L) onFailed(c)
        }
    }

    private fun message(type: Int, ext: Int, body: ByteArray, identifier: String? = newId()): ByteArray =
        ProtoWriter().uint(1, type.toLong()).string(2, identifier).bytes(ext, body).string(85, newId()).toByteArray()

    private fun command(c: MediaCommand, id: String): ByteArray {
        val b = ProtoWriter().uint(1, c.code.toLong())
        if (c.position != null) b.bytes(2, ProtoWriter().double(9, c.position).toByteArray())
        return message(1, 6, b.toByteArray(), id)
    }

    private fun connectionState() = message(38, 42, ProtoWriter().uint(1, 2).toByteArray(), identifier = null)

    private fun updatesConfig() = message(16, 21, ProtoWriter().apply { for (i in 1..6) uint(i, (i % 2).toLong()) }.toByteArray())

    /** DEVICE_INFO: 送信元自身のことと、受信機のこと。値は AirPort Express が送るものに合わせる(shairport-sync の調べによる) */
    private fun deviceInfo(): ByteArray {
        val model = sender.model.orEmpty()
        val mac = model.startsWith("Mac")
        val ipad = model.startsWith("iPad")
        val group = sender.groupUuid
        val rx = ProtoWriter().string(2, receiverName).string(3, receiverModel).uint(21, -1L)
            .string(26, group).string(39, receiverModel).string(42, group).toByteArray()
        val d = ProtoWriter()
            .string(1, newId()).string(2, sender.name ?: "iPhone").string(3, if (mac) "Mac" else if (ipad) "iPad" else "iPhone")
            .string(4, sender.osBuild).string(5, "com.apple.mediaremoted").uint(7, 1).uint(8, 139).uint(9, 1)
        if (!mac) d.uint(10, 1)
        d.string(12, "com.apple.Music").uint(13, 1).uint(14, 1).uint(17, 3).uint(21, if (mac) 9 else if (ipad) 3 else 1)
            .uint(22, if (mac) 0 else 1).uint(24, 1).string(26, group).bytes(28, rx).uint(29, 1).uint(30, 0)
            .string(31, "com.apple.podcasts").string(32, sender.sessionUuid).uint(37, 0).uint(38, 1)
        if (!mac) d.string(39, sender.model)
        d.uint(40, 0).string(42, group).string(43, if (mac) "com.apple.iBooksX" else "com.apple.iBooks")
            .uint(45, 1).uint(46, 1).uint(47, 2).uint(49, 1).uint(51, 0).uint(55, 1).uint(58, 1)
        return message(15, 20, d.toByteArray())
    }

    private fun newId(): String = UUID.randomUUID().toString().uppercase()

    companion object {
        /** やり取りの番号(この接続の中で決める。1 つしか使わない) */
        const val STREAM = 1
        /** やり取りを始めてもらうのを、何回まで頼むか */
        const val ATTEMPTS = 6
        private const val CLIENT_TYPE = "1910A70F-DBC0-4242-AF95-115DB30604E1"
        private const val MAX_REPLY = 1024 * 1024
    }
}
