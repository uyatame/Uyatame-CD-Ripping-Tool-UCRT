package com.uyatame.ucrt.airplay

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import javax.crypto.Cipher

/** AirPlay 1 の昔ながらの手順(認証なしの fp-setup → ANNOUNCE → SETUP → RECORD) */
class AirPlayClassicTest {
    private val local = InetAddress.getByName("127.0.0.1")
    private val keymsg = ByteArray(164) { (it * 5 + 1).toByte() }.also { it[4] = 3; it[12] = 1 }
    private val ekey = ByteArray(72) { (it * 7).toByte() }
    private val iv = ByteArray(16) { (it * 3).toByte() }

    private fun b64(b: ByteArray) = java.util.Base64.getEncoder().withoutPadding().encodeToString(b)

    private fun sdp(key: Boolean, fmtp: String = "96 352 0 16 40 10 14 2 255 0 0 44100") =
        "v=0\r\no=iTunes 1 0 IN IP4 127.0.0.1\r\ns=iTunes\r\ni=My iPhone\r\nc=IN IP4 127.0.0.1\r\nt=0 0\r\nm=audio 0 RTP/AVP 96\r\n" +
            "a=rtpmap:96 AppleLossless\r\na=fmtp:$fmtp\r\n" + (if (key) "a=fpaeskey:${b64(ekey)}\r\na=aesiv:${b64(iv)}\r\n" else "")

    private class Listener : AirPlayListener {
        @Volatile var streams = 0
        @Volatile var teardowns = 0
        @Volatile var records = 0
        @Volatile var volume = 0.0
        @Volatile var name: String? = null
        override fun onVolumeDb(db: Double) { volume = db }
        override fun onTeardown(session: AirPlaySession) { teardowns++ }
        override fun onStreamKeyReady(session: AirPlaySession) { name = session.senderName }
        override fun onAudioStreamConfigured(session: AirPlaySession) { streams++ }
        override fun onMetadataPlist(session: AirPlaySession, body: ByteArray) {}
        override fun onClientVerified(session: AirPlaySession) {}
        override fun onRecordRequest(session: AirPlaySession) { records++ }
    }

    private class Client(port: Int) {
        val socket = Socket("127.0.0.1", port).apply { soTimeout = 10_000 }
        private val input = BufferedInputStream(socket.getInputStream())
        private var cseq = 0

        /** 答えの状態の行と、ヘッダー */
        fun request(method: String, uri: String, body: ByteArray = ByteArray(0), vararg headers: String): Pair<String, Map<String, String>> {
            val head = "$method $uri RTSP/1.0\r\nCSeq: ${cseq++}\r\n" + headers.joinToString("") { "$it\r\n" } +
                (if (body.isNotEmpty()) "Content-Length: ${body.size}\r\n" else "") + "\r\n"
            socket.getOutputStream().write(head.toByteArray(Charsets.US_ASCII) + body)
            val status = line()
            val h = HashMap<String, String>()
            while (true) { val l = line(); if (l.isEmpty()) break; h[l.substringBefore(':').lowercase()] = l.substringAfter(':').trim() }
            java.io.DataInputStream(input).readFully(ByteArray(h["content-length"]?.toIntOrNull() ?: 0))
            return status to h
        }

        private fun line(): String {
            val sb = StringBuilder()
            while (true) { val c = input.read(); if (c < 0) error("closed"); if (c == '\n'.code) return sb.toString().trim(); sb.append(c.toChar()) }
        }
    }

    private fun play(port: Int, encrypted: Boolean) {
        val listener = Listener()
        val id = AirPlayIdentity.ephemeral()
        val receiver = AirPlayReceiver(id, "UCRT-C", AirPlayReceiver.deviceIdFor(id, null), listener, bindAddress = local)
        receiver.start(port)
        try {
            val c = Client(port)
            val uri = "rtsp://127.0.0.1/1"
            fun ok(r: Pair<String, Map<String, String>>): Map<String, String> { assertTrue(r.first, " 200 " in r.first); return r.second }
            // 実機の記録と同じ順番: OPTIONS が 2 回、そのあと認証なしで fp-setup
            ok(c.request("OPTIONS", "*")); ok(c.request("OPTIONS", "*"))
            ok(c.request("POST", "/fp-setup", ByteArray(16).also { it[4] = 3; it[14] = 2 }))
            ok(c.request("POST", "/fp-setup", keymsg))
            assertTrue(c.request("SETUP", uri, ByteArray(0), "Transport: RTP/AVP/UDP;unicast").first.contains("455"))
            ok(c.request("ANNOUNCE", uri, sdp(encrypted).toByteArray(), "Content-Type: application/sdp"))
            val setup = ok(c.request("SETUP", uri, ByteArray(0), "Transport: RTP/AVP/UDP;unicast;interleaved=0-1;mode=record;control_port=50001;timing_port=50002"))
            assertTrue(setup["transport"]!!, "server_port=$UDP_DATA_PORT" in setup["transport"]!!)
            assertNotNull(setup["session"])
            assertEquals("11025", ok(c.request("RECORD", uri, ByteArray(0), "RTP-Info: seq=0;rtptime=0"))["audio-latency"])
            ok(c.request("SET_PARAMETER", uri, "volume: -12.0\r\n".toByteArray(), "Content-Type: text/parameters"))
            assertEquals(-12.0, listener.volume, 0.001)
            assertEquals("My iPhone", listener.name)
            assertEquals(1, listener.streams)
            assertEquals(1, listener.records)

            // 音声: ALAC にして(暗号化して)送ると、元の音のまま出てくる
            val key = Playfair.decrypt(keymsg, ekey)
            val pcm = ShortArray(704) { (Math.sin(it / 20.0) * 9000).toInt().toShort() }
            val enc = AlacEncoder()
            val out = ByteArray(enc.uncompressedSize(352))
            val len = enc.encode(pcm, 352, out)
            val cipher = RaopCipher(Cipher.ENCRYPT_MODE)
            DatagramSocket().use { s ->
                for (seq in 0 until 5) {
                    val pkt = ByteArray(12 + len)
                    pkt[0] = 0x80.toByte(); pkt[1] = 0x60; pkt[3] = seq.toByte()
                    val rtp = seq * 352
                    for (k in 0..3) pkt[4 + k] = (rtp ushr (24 - 8 * k)).toByte()
                    if (encrypted) cipher.processInto(key, iv, out, 0, len, pkt, 12) else System.arraycopy(out, 0, pkt, 12, len)
                    s.send(DatagramPacket(pkt, pkt.size, local, UDP_DATA_PORT))
                    Thread.sleep(5)
                }
            }
            val frame = receiver.stream.pcmFrames.poll(3000)
            assertNotNull("no audio decoded", frame)
            assertArrayEquals(ByteArray(1408) { i -> val v = pcm[i / 2].toInt(); (if (i % 2 == 0) v else v shr 8).toByte() }, frame)

            ok(c.request("FLUSH", uri, ByteArray(0), "RTP-Info: seq=5;rtptime=1760"))
            ok(c.request("TEARDOWN", uri))
            assertEquals(1, listener.teardowns)
        } finally {
            receiver.stop()
        }
    }

    @Test fun encryptedClassicSenderPlays() = play(17240, encrypted = true)
    @Test fun plainClassicSenderPlays() = play(17241, encrypted = false)

    @Test fun airPlay2StillNeedsPairing() {
        val id = AirPlayIdentity.ephemeral()
        val r = AirPlayReceiver(id, "UCRT-C2", AirPlayReceiver.deviceIdFor(id, null), Listener(), bindAddress = local, airplay2 = true)
        r.start(17242)
        try {
            val c = Client(17242)
            assertTrue(c.request("POST", "/fp-setup", ByteArray(16).also { it[4] = 3 }).first.contains("403"))
            assertTrue(c.request("ANNOUNCE", "rtsp://127.0.0.1/1", sdp(false).toByteArray()).first.contains("403"))
        } finally { r.stop() }
    }

    @Test fun sdpIsReadStrictly() {
        val s = ClassicSdp.parse(sdp(true))!!
        assertEquals(352, s.spf)
        assertArrayEquals(ekey, s.fpKey)
        assertArrayEquals(iv, s.iv)
        assertEquals("My iPhone", s.name)
        assertNull(ClassicSdp.parse(""))
        assertNull(ClassicSdp.parse("a=rtpmap:96 mpeg4-generic/44100/2\r\na=fmtp:96 mode=AAC-eld; constantDuration=480\r\n"))
        assertNull(ClassicSdp.parse(sdp(false, "96 99999 0 16 40 10 14 2 255 0 0 44100")))
        assertNull(ClassicSdp.parse(sdp(false, "96 352 0 24 40 10 14 2 255 0 0 48000")))
        assertNull(ClassicSdp.base64("a*b"))
    }
}
