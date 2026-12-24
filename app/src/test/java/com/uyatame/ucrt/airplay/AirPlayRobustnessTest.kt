package com.uyatame.ucrt.airplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.Socket

/** AirPlay 受信の、つなぎ替え・送り直し・ためる量・時計のずれの直し方 */
class AirPlayRobustnessTest {
    private val local = InetAddress.getByName("127.0.0.1")

    // ---------- 送り直し ----------

    @Test
    fun keepsAskingWhileThereIsTimeAndGivesUpWhenDue() {
        val out = ArrayList<Int>()
        val asks = ArrayList<Pair<Int, Int>>()
        var due = false
        val r = RtpReorder(240, { out += RtpReorderTest.seqOf(it) }, { out += -1 }, { f, c -> asks += f to c }, urgent = { due })
        r.onPacket(0, RtpReorderTest.pkt(0))
        for (s in 2..60) r.onPacket(s, RtpReorderTest.pkt(s)) // 1 が抜けたまま
        assertEquals(listOf(0), out)
        assertTrue("asked ${asks.size} times", asks.size >= 3)
        assertTrue(asks.all { it == 1 to 1 })
        // 約 0.5 秒後でも、送り直しが届けば欠けない
        r.onPacket(1, RtpReorderTest.pkt(1))
        assertEquals((0..60).toList(), out)
        assertEquals(0L, r.lost)
        // 鳴らす時刻が来たら、待たずに進む
        r.onPacket(62, RtpReorderTest.pkt(62))
        due = true
        r.onPacket(63, RtpReorderTest.pkt(63))
        assertEquals(listOf(-1, 62, 63), out.takeLast(3))
        assertEquals(1L, r.lost)
    }

    @Test
    fun audioIsAcceptedFromTheSameDeviceOnly() {
        fun ip(s: String) = InetAddress.getByName(s)
        assertTrue(AirPlayStream.samePeer(null, ip("192.168.1.5")))
        assertTrue(AirPlayStream.samePeer(ip("192.168.1.5"), ip("192.168.1.5")))
        assertFalse(AirPlayStream.samePeer(ip("192.168.1.5"), ip("192.168.1.6")))
        // IPv6 の一時アドレス・IPv4 と IPv6 の違い
        assertTrue(AirPlayStream.samePeer(ip("2001:db8::1"), ip("2001:db8::2")))
        assertFalse(AirPlayStream.samePeer(ip("2001:db8::1"), ip("2001:db8:0:1::1")))
        assertTrue(AirPlayStream.samePeer(ip("fe80::1"), ip("192.168.1.5")))
    }

    // ---------- 時計のずれ・音量 ----------

    private fun ramp(k: Int) = ByteArray(352 * 4).also { b ->
        for (i in 0 until 352 * 2) { val v = k * 31 + i * 7 - 9000; b[i * 2] = v.toByte(); b[i * 2 + 1] = (v shr 8).toByte() }
    }

    private fun drift(offset: Long): List<Int> {
        val q = AirPlayStream.FrameQueue(64)
        val dec = AirPlayPcmDecoder(q)
        dec.outputAheadMs = 0
        q.setSync(100_000L)
        val sizes = ArrayList<Int>()
        for (k in 0 until 400) {
            q.offer(ramp(k), (q.targetRtp(0) + if (k == 0) 0 else offset) and 0xFFFFFFFFL)
            assertTrue(dec.decodeNext())
            sizes += dec.blockSize
        }
        assertEquals("no whole frame is dropped", 0L, dec.trimmed)
        return sizes
    }

    @Test
    fun smallDriftIsCorrectedOneSampleAtATime() {
        val late = drift(-2000L)
        assertTrue(late.all { it == 352 || it == 351 })
        assertTrue(late.count { it == 351 } > 10)
        val early = drift(2000L)
        assertTrue(early.all { it == 352 || it == 353 })
        assertTrue(early.count { it == 353 } > 10)
        assertTrue(drift(0L).all { it == 352 })
    }

    @Test
    fun fullVolumeIsBitExactAndVolumeChangeIsGradual() {
        val q = AirPlayStream.FrameQueue(64)
        val dec = AirPlayPcmDecoder(q, prebufferFrames = 0)
        val f = ramp(3)
        q.offer(f)
        dec.decodeNext()
        for (i in 0 until 352) for (c in 0..1) {
            val o = (i * 2 + c) * 2
            assertEquals((f[o].toInt() and 0xFF) or (f[o + 1].toInt() shl 8), dec.samples[c][i])
        }
        val loud = ByteArray(352 * 4) { if (it % 2 == 0) 0 else 0x40 } // 16384
        dec.gain = 0.5
        q.offer(loud)
        dec.decodeNext()
        assertTrue(dec.samples[0][0] > 16300)
        assertTrue(Math.abs(dec.samples[0][351] - 8192) <= 2)
        for (i in 1 until 352) assertTrue(Math.abs(dec.samples[0][i] - dec.samples[0][i - 1]) < 40)
    }

    // ---------- AirPlay 2 のバッファ ----------

    private val passThrough: (Int, Int) -> PacketDecoder? = { _, _ ->
        object : PacketDecoder { override fun decode(payload: ByteArray): ByteArray = payload }
    }

    @Test
    fun storesCompressedAudioFarBeyondThePcmQueueAndKeepsTheFlushTarget() {
        val q = AirPlayStream.FrameQueue(500)
        val key = ByteArray(32) { 3 }
        val b = AirPlayBuffered(key, 2, 352, q, local, passThrough, {})
        try {
            Socket("127.0.0.1", b.dataPort).use { d ->
                val out = d.getOutputStream()
                fun send(i: Int) = out.write(AirPlayBuffered.sealPacket(key, i, 352L * i, ByteArray(1408) { i.toByte() }, i.toLong()))
                for (i in 0 until 1400) send(i)
                out.flush()
                // デコードした音は上限まで、残りは圧縮されたまま端末にためる(送信元を待たせない)
                waitUntil { b.packets == 1400L && q.size() == AirPlayBuffered.MAX_QUEUED_FRAMES }
                assertEquals(1400L, b.packets)
                assertTrue(b.storedBytes > 700 * 1408L)
                // 早送り: 1300 番から。1300 番は次に鳴らす音の頭なので残る
                b.flush(-1, 1300)
                waitUntil { q.size() == 100 }
                assertEquals(100, q.size())
                assertEquals(352L * 1300, q.peekRtp())
                assertTrue(q.paused)
                assertEquals(0L, b.storedBytes)
                // 番号の指定なし(0): 今ある分だけを捨て、続きは受け取る
                b.flush(-1, 0)
                assertEquals(0, q.size())
                send(1400); out.flush()
                waitUntil { q.size() == 1 }
                assertEquals(352L * 1400, q.peekRtp())
            }
        } finally {
            b.close()
        }
    }

    @Test
    fun bufferedPlaybackWaitsForSomeAudioBeforeStarting() {
        val q = AirPlayStream.FrameQueue(500)
        q.buffered = true
        val dec = AirPlayPcmDecoder(q)
        q.startAt(0L)
        fun put(i: Int) = q.offer(ByteArray(1408) { if (it % 2 == 0) 9 else 0 }, 352L * i)
        put(0)
        dec.decodeNext()
        assertEquals(0, dec.samples[0][0])
        assertEquals(1, q.size())
        for (i in 1 until 40) put(i)
        dec.decodeNext()
        assertEquals(9, dec.samples[0][0])
    }

    // ---------- つなぎ替え(AirPlay 1) ----------

    private class Listener : AirPlayListener {
        @Volatile var teardowns = 0
        @Volatile var volume: Double? = null
        @Volatile var streams = 0
        override fun onVolumeDb(db: Double) { volume = db }
        override fun onTeardown(session: AirPlaySession) { teardowns++ }
        override fun onStreamKeyReady(session: AirPlaySession) {}
        override fun onAudioStreamConfigured(session: AirPlaySession) { streams++ }
        override fun onMetadataPlist(session: AirPlaySession, body: ByteArray) {}
        override fun onClientVerified(session: AirPlaySession) {}
    }

    private class Resp(val status: String, val headers: Map<String, String>, val body: ByteArray)

    private class Client(port: Int) {
        val socket = Socket("127.0.0.1", port).apply { soTimeout = 10_000 }
        private val input = BufferedInputStream(socket.getInputStream())
        private var cseq = 0

        fun request(method: String, uri: String, body: ByteArray = ByteArray(0), type: String? = null): Resp {
            val head = "$method $uri RTSP/1.0\r\nCSeq: ${++cseq}\r\n" + (type?.let { "Content-Type: $it\r\n" } ?: "") +
                (if (body.isNotEmpty()) "Content-Length: ${body.size}\r\n" else "") + "\r\n"
            socket.getOutputStream().write(head.toByteArray(Charsets.US_ASCII) + body)
            val status = line() ?: error("closed")
            val headers = HashMap<String, String>()
            while (true) {
                val l = line() ?: error("eof")
                if (l.isEmpty()) break
                headers[l.substringBefore(':').trim().lowercase()] = l.substringAfter(':').trim()
            }
            val b = ByteArray(headers["content-length"]?.toIntOrNull() ?: 0)
            java.io.DataInputStream(input).readFully(b)
            return Resp(status, headers, b)
        }

        /** 1 行(閉じていたら null) */
        fun line(): String? {
            val sb = StringBuilder()
            while (true) {
                val c = input.read()
                if (c < 0) return null
                if (c == '\n'.code) return sb.toString().trim()
                sb.append(c.toChar())
            }
        }

        fun pair(id: AirPlayIdentity) {
            request("POST", "/pair-setup", id.edPublicBytes, "application/octet-stream")
            val x = PairCrypto.generateX25519()
            val r = request("POST", "/pair-verify", byteArrayOf(1, 0, 0, 0) + x.pubBytes + id.edPublicBytes, "application/octet-stream")
            val pub = r.body.copyOfRange(0, 32)
            val (k, iv) = PairCrypto.deriveKeyIV(PairCrypto.x25519Secret(x.priv, pub))
            val enc = PairCrypto.aesCtr(k, iv, ByteArray(64) + id.sign(x.pubBytes + pub)).copyOfRange(64, 128)
            ok(request("POST", "/pair-verify", byteArrayOf(0, 0, 0, 0) + enc, "application/octet-stream"))
        }

        private fun setup(m: Map<String, Any?>) = ok(request("SETUP", URI, Bplist.write(m), "application/x-apple-binary-plist"))
        fun setupSession() {
            ok(request("POST", "/fp-setup", ByteArray(16).also { it[4] = 3; it[14] = 2 }, "application/octet-stream"))
            ok(request("POST", "/fp-setup", ByteArray(164) { (it * 5 + 1).toByte() }.also { it[4] = 3; it[12] = 1 }, "application/octet-stream"))
            setup(mapOf("ekey" to ByteArray(72) { (it * 7).toByte() }, "eiv" to ByteArray(16) { it.toByte() }))
        }
        fun setupStream() = setup(mapOf("streams" to listOf(mapOf<String, Any?>("type" to 96L, "ct" to 2L, "spf" to 352L))))
        fun volume(db: String) = request("SET_PARAMETER", URI, "volume: $db\r\n".toByteArray(), "text/parameters")

        companion object {
            const val URI = "rtsp://127.0.0.1/1"
            fun ok(r: Resp): Resp { assertTrue(r.status, r.status.contains("200")); return r }
        }
    }

    @Test
    fun newSenderTakesOverAndADroppedConnectionEndsPlayback() {
        val listener = Listener()
        val identity = AirPlayIdentity.ephemeral()
        val receiver = AirPlayReceiver(identity, "UCRT-T", AirPlayReceiver.deviceIdFor(identity, null), listener, bindAddress = local)
        val port = 17230
        receiver.start(port)
        try {
            val a = Client(port)
            // iOS は、つなぐ前にこの形で聞いてくる(以前は 403 で断っていた)
            val info = Bplist.read(Client.ok(a.request("GET", "/info?txtAirPlay?txtRAOP")).body) as Map<*, *>
            assertNotNull(info["txtAirPlay"])
            assertNotNull(info["txtRAOP"])
            assertEquals("UCRT-T", info["name"])
            a.pair(AirPlayIdentity.ephemeral())
            a.setupSession()
            a.setupStream()
            Client.ok(a.volume("-20.0"))
            assertEquals(-20.0, listener.volume!!, 0.001)

            // 前のつなぎが残ったまま、次の送信元: 音声の SETUP より先に RECORD と音量が来ても断らない
            val b = Client(port)
            b.pair(AirPlayIdentity.ephemeral())
            assertTrue(b.request("RECORD", Client.URI).status.contains("403")) // (SETUP もしていない相手は断る)
            b.setupSession()
            assertEquals("11025", Client.ok(b.request("RECORD", Client.URI)).headers["audio-latency"])
            Client.ok(b.volume("-5.0"))
            assertEquals("まだ前の送信元の音量のまま", -20.0, listener.volume!!, 0.001)
            b.setupStream()
            assertEquals(-5.0, listener.volume!!, 0.001)
            assertEquals(2, listener.streams)
            // 前の送信元のつなぎは閉じる。次の送信元の再生は止めない
            assertEquals(null, runCatching { a.line() }.getOrNull())
            Thread.sleep(100)
            assertEquals(0, listener.teardowns)
            Client.ok(b.request("POST", "/feedback"))

            // TEARDOWN を送らずに切れた: 再生を終える
            b.socket.close()
            waitUntil { listener.teardowns == 1 }
            assertEquals(1, listener.teardowns)
        } finally {
            receiver.stop()
        }
    }

    private fun waitUntil(timeoutMs: Long = 5000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond() && System.currentTimeMillis() < end) Thread.sleep(10)
    }
}
