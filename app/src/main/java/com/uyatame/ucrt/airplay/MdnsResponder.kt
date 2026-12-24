package com.uyatame.ucrt.airplay

import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import kotlin.concurrent.thread

/**
 * 最小限の mDNS 公開/応答器。GoAirPlay の mdns.go の移植で、実機の iPhone /
 * Mac から発見できることを確認済みの手順をそのまま再現する。
 * LAN の IP アドレスだけを必要とし、そのアドレスでマルチキャストグループに
 * 参加して、送信 TTL を 255 にする (RFC 6762。iOS は TTL 255 でない
 * パケットを黙って捨てる)。
 */
internal class MdnsResponder(
    private val localIp: InetAddress,
    private val port: Int,
    hostName: String,
    @Volatile private var services: List<Service>,
    private val log: (String) -> Unit = {},
) {
    /** service: "_raop._tcp.local"、instance: "<id>@<名前>._raop._tcp.local" の形。 */
    class Service(val service: String, val instance: String, val txt: List<String>)

    private val host: String = "$hostName.local"

    @Volatile
    private var running = false
    private var socket: MulticastSocket? = null
    private var announceThread: Thread? = null
    private var queryThread: Thread? = null

    fun start() {
        if (running) return
        val group = InetAddress.getByName(GROUP_IP)
        val sock = MulticastSocket(null)
        try {
            sock.reuseAddress = true
            sock.bind(InetSocketAddress(5353))
            val nif = NetworkInterface.getByInetAddress(localIp)
            if (nif != null) {
                sock.networkInterface = nif
                sock.joinGroup(InetSocketAddress(group, 5353), nif)
            } else {
                @Suppress("DEPRECATION")
                sock.joinGroup(group)
            }
            sock.timeToLive = 255
        } catch (e: Throwable) {
            runCatching { sock.close() }
            throw e
        }
        socket = sock
        running = true
        announceThread = safeThread("airplay-mdns-announce") { announceLoop() }
        queryThread = safeThread("airplay-mdns-query") { queryLoop() }
        log("[mdns] publishing $host via ${localIp.hostAddress}")
    }

    /** 中身(TXT)が変わった: 入れ替えて、すぐに知らせ直す(取りこぼしに備えて、少しあけてもう一度)。通信をするので、メインスレッドからは呼ばない */
    fun update(s: List<Service>) {
        services = s
        if (!running) return
        announce()
        safeThread("airplay-mdns-update") {
            Thread.sleep(1000)
            if (running) announce()
        }
    }

    private fun announce() {
        try {
            val pkt = buildPacket(allRecords(), emptyList())
            socket?.send(DatagramPacket(pkt, pkt.size, InetAddress.getByName(GROUP_IP), 5353))
        } catch (e: Exception) {
            if (running) log("[mdns] announce failed: ${e.message}")
        }
    }

    /**
     * 止める。[goodbye] なら、先に TTL 0 の告知(さようならパケット)を流して、iPhone などに
     * すぐ一覧から消してもらう(名前やアドレスを変えて作り直したとき、古いものが残らないように)。
     */
    fun stop(goodbye: Boolean = true) {
        if (goodbye && running) {
            // (メインスレッドからの通信は Android が断るので、別のスレッドで送る。すぐ作り直したときに順番が入れ替わらないよう、少し待つ)
            val s = socket
            val t = Thread({
                try {
                    val pkt = buildPacket(allRecords(), emptyList(), ttl = 0)
                    s?.send(DatagramPacket(pkt, pkt.size, InetAddress.getByName(GROUP_IP), 5353))
                } catch (e: Exception) {
                    // 送れなくても止める。
                }
            }, "airplay-mdns-goodbye").apply { isDaemon = true; start() }
            try { t.join(300) } catch (e: InterruptedException) { Thread.currentThread().interrupt() }
        }
        running = false
        try {
            socket?.close()
        } catch (e: Exception) {
            // 終了時の例外は無視する。
        }
        socket = null
        announceThread?.interrupt()
        announceThread = null
        queryThread = null
    }

    // ---------- DNS ワイヤ形式 ----------

    private class RR(val name: String, val rtype: Int, val rdata: ByteArray)

    private fun writeName(out: ByteArrayOutputStream, name: String) {
        for (label in name.removeSuffix(".").split(".")) {
            // (1 区切りは 63 バイトまで。超えると、パケット全体が読めなくなる)
            val b = truncateUtf8(label, 63).toByteArray(Charsets.UTF_8)
            out.write(b.size)
            out.write(b)
        }
        out.write(0)
    }

    private fun nameBytes(name: String): ByteArray {
        val out = ByteArrayOutputStream()
        writeName(out, name)
        return out.toByteArray()
    }

    private fun writeRR(out: ByteArrayOutputStream, name: String, rtype: Int, ttl: Int, rdata: ByteArray, flush: Boolean) {
        writeName(out, name)
        // SRV / TXT / A はユニークレコードなので cache-flush ビットを立てる(古い形の問い合わせへの答えでは立てない)。
        val clazz = if (flush && (rtype == 33 || rtype == 16 || rtype == 1)) 0x8001 else 1
        out.write((rtype ushr 8) and 0xFF)
        out.write(rtype and 0xFF)
        out.write((clazz ushr 8) and 0xFF)
        out.write(clazz and 0xFF)
        out.write((ttl ushr 24) and 0xFF)
        out.write((ttl ushr 16) and 0xFF)
        out.write((ttl ushr 8) and 0xFF)
        out.write(ttl and 0xFF)
        out.write((rdata.size ushr 8) and 0xFF)
        out.write(rdata.size and 0xFF)
        out.write(rdata)
    }

    private fun allRecords(): List<RR> {
        val rrs = ArrayList<RR>()
        for (s in services) {
            rrs.add(RR(s.service, 12, nameBytes(s.instance))) // PTR
            val srv = ByteArrayOutputStream()
            srv.write(0); srv.write(0) // priority
            srv.write(0); srv.write(0) // weight
            srv.write((port ushr 8) and 0xFF)
            srv.write(port and 0xFF)
            writeName(srv, host)
            rrs.add(RR(s.instance, 33, srv.toByteArray())) // SRV
            val txt = ByteArrayOutputStream()
            for (t in s.txt) {
                val b = truncateUtf8(t, 255).toByteArray(Charsets.UTF_8)
                txt.write(b.size)
                txt.write(b)
            }
            rrs.add(RR(s.instance, 16, if (txt.size() == 0) byteArrayOf(0) else txt.toByteArray())) // TXT
        }
        rrs.add(RR(host, 1, localIp.address)) // A
        for (s in services) {
            rrs.add(RR("_services._dns-sd._udp.local", 12, nameBytes(s.service)))
        }
        return rrs
    }

    /**
     * 応答パケットを作る。古い形の問い合わせ(5353 以外のポートから)には、問い合わせの ID と
     * 質問をそのまま返し、TTL を短くして cache-flush を立てない(RFC 6762 6.7)。
     */
    private fun buildPacket(
        an: List<RR>,
        ar: List<RR>,
        ttl: Int = 120,
        legacyId: Int = -1,
        question: ByteArray? = null,
        questionCount: Int = 0,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val hdr = ByteArray(12)
        val legacy = legacyId >= 0
        if (legacy) {
            hdr[0] = (legacyId ushr 8).toByte()
            hdr[1] = legacyId.toByte()
            hdr[4] = (questionCount ushr 8).toByte()
            hdr[5] = questionCount.toByte()
        }
        hdr[2] = 0x84.toByte() // 応答 + authoritative
        hdr[3] = 0x00
        hdr[6] = (an.size ushr 8).toByte()
        hdr[7] = an.size.toByte()
        hdr[10] = (ar.size ushr 8).toByte()
        hdr[11] = ar.size.toByte()
        out.write(hdr)
        if (legacy && question != null) out.write(question)
        val t = if (legacy) minOf(ttl, 10) else ttl
        for (rr in an) writeRR(out, rr.name, rr.rtype, t, rr.rdata, !legacy)
        for (rr in ar) writeRR(out, rr.name, rr.rtype, t, rr.rdata, !legacy)
        return out.toByteArray()
    }

    // ---------- ループ ----------

    private fun announceLoop() {
        announce()
        var count = 0
        while (running) {
            try {
                // 起動直後は 1 秒・2 秒・4 秒あけて告知し(取りこぼし対策)、そのあとは 1 分ごと
                Thread.sleep(if (count < 3) 1000L shl count else 60_000L)
            } catch (e: InterruptedException) {
                return
            }
            if (!running) return
            announce()
            count++
        }
    }

    /** 圧縮ポインタ対応の QNAME 読み取り。(名前, 次のオフセット) を返し、失敗時は null。 */
    private fun readQName(pkt: ByteArray, start: Int): Pair<String, Int>? {
        val labels = ArrayList<String>()
        var off = start
        var end = -1
        var jumped = false
        var jumps = 0
        while (true) {
            if (off >= pkt.size) return null
            val l = pkt[off].toInt() and 0xFF
            if (l == 0) {
                off++
                if (!jumped) end = off
                break
            }
            if (l and 0xC0 == 0xC0) {
                if (off + 1 >= pkt.size) return null
                val ptr = ((l and 0x3F) shl 8) or (pkt[off + 1].toInt() and 0xFF)
                if (!jumped) end = off + 2
                off = ptr
                jumped = true
                if (++jumps > 10) return null
                continue
            }
            off++
            if (off + l > pkt.size) return null
            labels.add(String(pkt, off, l, Charsets.UTF_8))
            off += l
        }
        return labels.joinToString(".") to end
    }

    private fun queryLoop() {
        val buf = ByteArray(9000)
        val group = InetAddress.getByName(GROUP_IP)
        while (running) {
            val sock = socket ?: return
            val packet = DatagramPacket(buf, buf.size)
            try {
                sock.receive(packet)
            } catch (e: Exception) {
                if (!running || sock.isClosed) return // ソケットを閉じた (stop)
                // Wi-Fi の切り替わりなどの一時的な失敗: 少し待って続ける(以前はここで終わり、iPhone の一覧に出なくなることがあった)
                try { Thread.sleep(500) } catch (ie: InterruptedException) { return }
                continue
            }
            val pkt = buf.copyOf(packet.length)
            if (pkt.size < 12) continue
            val flags = ((pkt[2].toInt() and 0xFF) shl 8) or (pkt[3].toInt() and 0xFF)
            if (flags and 0x8000 != 0) continue // 応答は無視する
            val qd = ((pkt[4].toInt() and 0xFF) shl 8) or (pkt[5].toInt() and 0xFF)
            var off = 12
            val queries = ArrayList<Pair<String, Int>>()
            var ok = true
            for (i in 0 until qd) {
                val parsed = readQName(pkt, off)
                if (parsed == null || parsed.second + 4 > pkt.size) {
                    ok = false
                    break
                }
                val p = parsed.second
                val rtype = ((pkt[p].toInt() and 0xFF) shl 8) or (pkt[p + 1].toInt() and 0xFF)
                queries.add(parsed.first to rtype)
                off = p + 4
            }
            if (!ok || queries.isEmpty()) continue
            val all = allRecords()
            // 1 つのパケットの質問すべてへの答えを、1 つの応答にまとめる(iPhone は複数の種類をまとめて聞く)
            val an = ArrayList<RR>()
            for ((qname, qtype) in queries) {
                for (rr in all) {
                    if (rr !in an && rr.name.equals(qname, ignoreCase = true) && (qtype == 255 || rr.rtype == qtype)) an.add(rr)
                }
            }
            if (an.isEmpty()) continue
            val ar = all.filter { it !in an }
            // 5353 以外のポートからの問い合わせは古い形(単発の DNS 問い合わせ)。その相手にだけ返す
            val legacy = packet.port != 5353
            try {
                if (legacy) {
                    val id = ((pkt[0].toInt() and 0xFF) shl 8) or (pkt[1].toInt() and 0xFF)
                    val resp = buildPacket(an, ar, legacyId = id, question = pkt.copyOfRange(12, off), questionCount = queries.size)
                    sock.send(DatagramPacket(resp, resp.size, packet.address, packet.port))
                } else {
                    val resp = buildPacket(an, ar)
                    // 相手へ直接も返す(QU=個別の返事を望む問い合わせのため。マルチキャストが届きにくい Wi-Fi の保険にもなる)
                    sock.send(DatagramPacket(resp, resp.size, packet.address, packet.port))
                    // 他の問い合わせ者も拾えるよう、マルチキャストでも流す。
                    sock.send(DatagramPacket(resp, resp.size, group, 5353))
                }
            } catch (e: Exception) {
                if (running) log("[mdns] query reply failed: ${e.message}")
            }
        }
    }

    companion object {
        private const val GROUP_IP = "224.0.0.251"

        /** mDNS のホスト名に使える形に整える (英数とハイフン以外はハイフンへ)。 */
        fun sanitizeHostName(name: String): String {
            // ホスト名は英数字とハイフンだけ、63 バイトまで(DNS の 1 つの名前の上限)
            val cleaned = name.map { c -> if ((c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9') || c == '-') c else '-' }
                .joinToString("").take(63).trim('-')
            return cleaned.ifEmpty { "UCRT" }
        }
    }
}
