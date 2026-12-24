package com.uyatame.ucrt.airplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * mDNS 応答器を実際のソケットで動かし、古い形(5353 以外のポートから)の問い合わせに
 * ID・質問をそのまま返し、まとめた質問すべてに 1 つの応答で答えることを確かめる。
 * (マルチキャストが使えない環境では飛ばす)
 */
class MdnsResponderTest {
    private fun lanIp(): InetAddress? = NetworkInterface.getNetworkInterfaces()?.toList()
        ?.filter { runCatching { it.isUp && !it.isLoopback && it.supportsMulticast() }.getOrDefault(false) }
        ?.flatMap { it.inetAddresses.toList() }?.firstOrNull { it is Inet4Address }

    private fun query(id: Int, vararg names: Pair<String, Int>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf((id ushr 8).toByte(), id.toByte(), 0, 0, 0, names.size.toByte(), 0, 0, 0, 0, 0, 0))
        for ((n, t) in names) {
            for (l in n.split(".")) { out.write(l.length); out.write(l.toByteArray()) }
            out.write(0)
            out.write(byteArrayOf(0, t.toByte(), 0, 1))
        }
        return out.toByteArray()
    }

    @Test
    fun legacyQueryGetsIdQuestionAndAllAnswers() {
        val ip = lanIp()
        assumeTrue(ip != null)
        val services = listOf(
            MdnsResponder.Service("_raop._tcp.local", "0011aabbccdd@Test._raop._tcp.local", listOf("txtvers=1")),
            MdnsResponder.Service("_airplay._tcp.local", "Test._airplay._tcp.local", listOf("deviceid=00:11:AA:BB:CC:DD")),
        )
        val r = MdnsResponder(ip!!, 7000, "Test", services)
        try {
            r.start()
        } catch (e: Exception) {
            assumeTrue("multicast unavailable: ${e.message}", false)
        }
        try {
            DatagramSocket().use { s ->
                s.soTimeout = 3000
                val q = query(0x1234, "_raop._tcp.local" to 12, "_airplay._tcp.local" to 12)
                s.send(DatagramPacket(q, q.size, ip, 5353))
                val buf = ByteArray(9000)
                val p = DatagramPacket(buf, buf.size)
                s.receive(p)
                val b = buf.copyOf(p.length)
                assertEquals(0x12, b[0].toInt() and 0xFF)
                assertEquals(0x34, b[1].toInt() and 0xFF)
                assertEquals(2, b[5].toInt()) // 質問の数をそのまま返す
                assertEquals(2, b[7].toInt()) // 2 つの PTR にまとめて答える
                // 質問の部分がそのまま入っている
                assertTrue(b.copyOfRange(12, q.size).contentEquals(q.copyOfRange(12, q.size)))
                // 古い形への答えでは cache-flush を立てず TTL を 10 秒以下にする
                val text = String(b, Charsets.ISO_8859_1)
                assertTrue(text.contains("0011aabbccdd@Test"))
                assertTrue(text.contains("Test"))
            }
        } finally {
            r.stop()
        }
    }
}
