package com.uyatame.ucrt.airplay

import java.io.BufferedInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom

/**
 * UCRT から AirPlay で送っているとき、受信機(AirPlay のスピーカー・shairport-sync など)のボタンや
 * リモコンで、UCRT の再生を操作できるようにする(DACP。iPhone・iTunes と同じ仕組み)。
 *
 * ・送るときの RTSP の要求すべてに「DACP-ID」「Active-Remote」を付ける(AirPlaySender)
 * ・同じネットワークに「iTunes_Ctrl_<DACP-ID>._dacp._tcp」を広告し、その窓口(HTTP)で
 *   `GET /ctrl-int/1/<命令>`(Active-Remote を付ける)を受ける
 * ・命令(再生・一時停止・次の曲・前の曲・音量)を onCommand へ渡す
 */
internal class DacpServer(
    private val localIp: InetAddress,
    private val onCommand: (Command) -> Unit,
    private val log: (String) -> Unit = {},
    /** mDNS で広告するか(テストでは広告しない) */
    private val advertise: Boolean = true,
    random: SecureRandom = SecureRandom(),
) {
    /** 受信機から届く命令 */
    sealed class Command {
        object Play : Command()
        object Pause : Command()
        object PlayPause : Command()
        object Stop : Command()
        object Next : Command()
        object Previous : Command()
        object VolumeUp : Command()
        object VolumeDown : Command()
        object MuteToggle : Command()
        /** 音量(0〜1) */
        class Volume(val value: Float) : Command()
    }

    /** 16 桁の 16 進(大文字) */
    val dacpId: String = ByteArray(8).also { random.nextBytes(it) }.joinToString("") { "%02X".format(it.toInt() and 0xFF) }
    /** 受信機が命令に付けてくる合言葉(32 ビットの正の数) */
    val activeRemote: String = ((random.nextInt() and 0x7FFFFFFF).coerceAtLeast(1)).toString()

    private val server = ServerSocket(0, 4, localIp)
    @Volatile private var running = false
    private var mdns: MdnsResponder? = null
    private val active = java.util.concurrent.atomic.AtomicInteger()

    /** つながっている受信機(止めるときに閉じる) */
    private val clients = java.util.Collections.synchronizedSet(HashSet<Socket>())

    val port: Int get() = server.localPort

    /** RTSP の要求に付ける見出し */
    val headers: List<String> get() = listOf("DACP-ID: $dacpId", "Active-Remote: $activeRemote", "Client-Instance: $dacpId")

    fun start() {
        if (running) return
        running = true
        safeThread("airplay-dacp-accept", log) {
            while (running) {
                val c = try { server.accept() } catch (e: Exception) { break }
                // (同時につなげるのは 8 つまで)
                if (active.incrementAndGet() > 8) { active.decrementAndGet(); runCatching { c.close() }; continue }
                safeThread("airplay-dacp", log) {
                    clients.add(c)
                    try { if (running) serve(c) } finally { clients.remove(c); runCatching { c.close() }; active.decrementAndGet() }
                }
            }
        }
        if (advertise) {
            try {
                val r = MdnsResponder(
                    localIp, port, MdnsResponder.sanitizeHostName("UCRT-Remote-" + dacpId.take(6)),
                    listOf(
                        MdnsResponder.Service(
                            "_dacp._tcp.local", "iTunes_Ctrl_$dacpId._dacp._tcp.local",
                            listOf("txtvers=1", "Ver=131073", "DbId=$dacpId", "OSsi=0x1F5"),
                        ),
                    ),
                    log,
                )
                r.start()
                mdns = r
            } catch (e: Exception) {
                log("[dacp] could not advertise: ${e.message}")
            }
        }
        log("[dacp] remote control on :$port (id $dacpId)")
    }

    fun stop() {
        running = false
        mdns?.let { runCatching { it.stop() } }
        mdns = null
        runCatching { server.close() }
        synchronized(clients) { clients.toList() }.forEach { runCatching { it.close() } }
    }

    private fun serve(c: Socket) {
        c.use {
            c.soTimeout = 30_000
            val input = BufferedInputStream(c.getInputStream())
            val out = c.getOutputStream()
            // (同じつなぎで続けて送ってくることがある)
            while (running) {
                val line = readLine(input) ?: return
                if (line.isEmpty()) continue
                val headers = HashMap<String, String>()
                var count = 0
                while (true) {
                    val h = readLine(input) ?: return
                    if (h.isEmpty()) break
                    if (++count > 64) return
                    val i = h.indexOf(':')
                    if (i > 0) headers[h.substring(0, i).trim().lowercase()] = h.substring(i + 1).trim()
                }
                // (本文は来ない決まりだが、来たら読み捨てる)
                val cl = headers["content-length"]?.toIntOrNull() ?: 0
                if (cl !in 0..65536) return
                for (i in 0 until cl) if (input.read() < 0) return
                val parts = line.split(' ')
                val path = parts.getOrNull(1) ?: ""
                val status = handle(path, headers["active-remote"])
                val resp = "HTTP/1.1 $status\r\nDAAP-Server: UCRT\r\nContent-Length: 0\r\n\r\n"
                out.write(resp.toByteArray(Charsets.US_ASCII))
                out.flush()
                if (headers["connection"].equals("close", ignoreCase = true)) return
            }
        }
    }

    /** 1 つの要求を処理して、応答の状態を返す */
    internal fun handle(path: String, activeRemoteHeader: String?): String {
        if (activeRemoteHeader != activeRemote) {
            log("[dacp] request with a wrong Active-Remote refused: $path")
            return "403 Forbidden"
        }
        val cmd = parse(path) ?: run {
            log("[dacp] unknown request: $path")
            return "204 No Content"
        }
        log("[dacp] command from receiver: ${path.substringAfter("/ctrl-int/1/")}")
        runCatching { onCommand(cmd) }
        return "204 No Content"
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (sb.length > 8192) return null
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }

    companion object {
        /** "/ctrl-int/1/playpause" などを命令にする(知らないものは null) */
        fun parse(path: String): Command? {
            if (!path.startsWith("/ctrl-int/1/")) return null
            val rest = path.removePrefix("/ctrl-int/1/")
            val name = rest.substringBefore('?')
            val query = rest.substringAfter('?', "")
            return when (name) {
                "play" -> Command.Play
                "pause" -> Command.Pause
                "playpause" -> Command.PlayPause
                "stop" -> Command.Stop
                "nextitem", "nextcontainer" -> Command.Next
                "previtem", "prevcontainer" -> Command.Previous
                "volumeup" -> Command.VolumeUp
                "volumedown" -> Command.VolumeDown
                "mutetoggle" -> Command.MuteToggle
                "setproperty" -> {
                    // dmcp.volume=0〜100、dmcp.device-volume=-30〜0 dB(-144 は消音)
                    val kv = query.split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
                    kv["dmcp.volume"]?.toFloatOrNull()?.let { Command.Volume((it / 100f).coerceIn(0f, 1f)) }
                        ?: kv["dmcp.device-volume"]?.toFloatOrNull()?.let {
                            Command.Volume(if (it <= -30f) 0f else ((it + 30f) / 30f).coerceIn(0f, 1f))
                        }
                }
                else -> null
            }
        }
    }
}
