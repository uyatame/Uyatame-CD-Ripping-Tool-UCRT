package com.uyatame.ucrt.airplay

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket

/** AirPlay 2 の受信(HomeKit のペアリング・暗号化した通信・バッファ再生)のテスト */
class AirPlay2Test {

    @Test
    fun srpClientAndServerAgree() {
        val server = Srp.Server(HapPairing.TRANSIENT_PIN)
        val client = Srp.Client()
        val m1 = client.proof(HapPairing.TRANSIENT_PIN, server.salt, server.publicKey())
        val m2 = server.verify(client.publicKey(), m1)
        assertNotNull(m2)
        assertTrue(client.checkServer(m2!!))
        assertArrayEquals(client.sessionKey, server.sessionKey)
        assertEquals(64, server.sessionKey!!.size)
    }

    @Test
    fun srpRejectsWrongPin() {
        val server = Srp.Server(HapPairing.TRANSIENT_PIN)
        val client = Srp.Client()
        val m1 = client.proof("0000", server.salt, server.publicKey())
        assertNull(server.verify(client.publicKey(), m1))
        assertNull(server.sessionKey)
    }

    @Test
    fun tlvSplitsAndJoinsLongValues() {
        val big = ByteArray(600) { it.toByte() }
        val enc = Tlv8.Writer().add(Tlv8.STATE, 3).add(Tlv8.PUBLIC_KEY, big).add(Tlv8.PROOF, byteArrayOf(1, 2)).bytes()
        // 255 + 255 + 90 の 3 つに分かれる
        assertEquals(3 + (2 + 255) * 2 + (2 + 90) + 4, enc.size)
        val dec = Tlv8.parse(enc)
        assertEquals(3, Tlv8.intValue(dec, Tlv8.STATE, -1))
        assertArrayEquals(big, dec[Tlv8.PUBLIC_KEY])
        assertArrayEquals(byteArrayOf(1, 2), dec[Tlv8.PROOF])
    }

    @Test
    fun encryptedChannelRoundTrip() {
        val key = ByteArray(32) { (it * 7).toByte() }
        val raw = ByteArrayOutputStream()
        val w = HapWriter(raw, key)
        val msg1 = ByteArray(2500) { (it % 251).toByte() } // 1024 を超えるので、いくつかのフレームに分かれる
        val msg2 = "GET /info RTSP/1.0\r\n\r\n".toByteArray()
        w.write(msg1); w.flush()
        w.write(msg2); w.flush()
        val r = HapReader(ByteArrayInputStream(raw.toByteArray()), key)
        val got = r.readBytes()
        assertArrayEquals(msg1 + msg2, got)
        // 鍵が違えば読めない
        val bad = HapReader(ByteArrayInputStream(raw.toByteArray()), ByteArray(32))
        assertTrue(runCatching { bad.read() }.isFailure)
    }

    @Test
    fun featuresAreWrittenLikeShairportSync() {
        assertEquals("0x401FCA00,0x1C340", AirPlayReceiver.featuresString(AirPlayReceiver.AP2_FEATURES))
        val le = ByteArray(8) { (AirPlayReceiver.AP2_FEATURES ushr (8 * it)).toByte() }
        assertEquals(
            java.util.Base64.getEncoder().withoutPadding().encodeToString(le),
            AirPlayReceiver.featuresEx(AirPlayReceiver.AP2_FEATURES),
        )
    }

    // ---------- 実ソケット越しの通し ----------

    private class Listener : AirPlayListener {
        @Volatile var verified = false
        @Volatile var configured = false
        @Volatile var paused = 0
        @Volatile var resumed = 0
        override fun onVolumeDb(db: Double) {}
        override fun onTeardown(session: AirPlaySession) {}
        override fun onStreamKeyReady(session: AirPlaySession) {}
        override fun onAudioStreamConfigured(session: AirPlaySession) { configured = true }
        override fun onMetadataPlist(session: AirPlaySession, body: ByteArray) {}
        override fun onClientVerified(session: AirPlaySession) { verified = true }
        override fun onPauseRequest(session: AirPlaySession) { paused++ }
        override fun onRecordRequest(session: AirPlaySession) { resumed++ }
    }

    private class Resp(val status: String, val headers: Map<String, String>, val body: ByteArray)

    /** iPhone の代わり(暗号化に切り替えられる) */
    private class Client(port: Int) {
        val socket = Socket("127.0.0.1", port).apply { soTimeout = 10_000 }
        private val rawIn = BufferedInputStream(socket.getInputStream())
        private val rawOut = socket.getOutputStream()
        private var input: InputStream = rawIn
        private var output: OutputStream = rawOut
        private var cseq = 0

        fun encrypt(secret: ByteArray) {
            // 送信元から見て: 書くのが Write、読むのが Read
            val writeKey = HapCrypto.hkdf(secret, "Control-Salt", "Control-Write-Encryption-Key")
            val readKey = HapCrypto.hkdf(secret, "Control-Salt", "Control-Read-Encryption-Key")
            input = BufferedInputStream(HapReader(rawIn, readKey))
            output = HapWriter(rawOut, writeKey)
        }

        fun request(method: String, uri: String, body: ByteArray = ByteArray(0), contentType: String? = null, extra: List<String> = emptyList()): Resp {
            cseq++
            val sb = StringBuilder("$method $uri RTSP/1.0\r\nCSeq: $cseq\r\n")
            for (h in extra) sb.append(h).append("\r\n")
            if (contentType != null) sb.append("Content-Type: $contentType\r\n")
            if (body.isNotEmpty()) sb.append("Content-Length: ${body.size}\r\n")
            sb.append("\r\n")
            output.write(sb.toString().toByteArray(Charsets.US_ASCII) + body)
            output.flush()
            val status = readLine() ?: error("no response")
            val headers = HashMap<String, String>()
            while (true) {
                val line = readLine() ?: error("eof in headers")
                if (line.isEmpty()) break
                val i = line.indexOf(':')
                if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
            }
            val len = headers["content-length"]?.toIntOrNull() ?: 0
            val b = ByteArray(len)
            var read = 0
            while (read < len) {
                val n = input.read(b, read, len - read)
                if (n < 0) error("eof in body")
                read += n
            }
            return Resp(status, headers, b)
        }

        private fun readLine(): String? {
            val sb = StringBuilder()
            while (true) {
                val c = input.read()
                if (c < 0) return if (sb.isEmpty()) null else sb.toString().trim()
                if (c == '\n'.code) break
                sb.append(c.toChar())
            }
            return sb.toString().trim()
        }
    }

    /** PCM をそのまま返す(テストでは送るものが PCM) */
    private val passThrough: (Int, Int) -> PacketDecoder? = { _, _ ->
        object : PacketDecoder {
            override fun decode(payload: ByteArray): ByteArray = payload
        }
    }

    /** ペアリングから、受信側のボタンで送信元を操作するところまで */
    @Test
    fun receiverButtonsReachTheAirPlay2Sender() {
        val identity = AirPlayIdentity.ephemeral()
        val receiver = AirPlayReceiver(
            identity, "UCRT-AP2", AirPlayReceiver.deviceIdFor(identity, null), Listener(),
            bindAddress = InetAddress.getByName("127.0.0.1"), airplay2 = true, packetDecoder = passThrough,
        )
        val port = 17111
        receiver.start(port)
        try {
            val c = Client(port)
            val m1 = Tlv8.Writer().add(Tlv8.METHOD, 0).add(Tlv8.STATE, 1).add(Tlv8.FLAGS, Tlv8.FLAG_TRANSIENT).bytes()
            val r2 = Tlv8.parse(c.request("POST", "/pair-setup", m1, "application/octet-stream").body)
            val srp = Srp.Client()
            val proof = srp.proof(HapPairing.TRANSIENT_PIN, r2[Tlv8.SALT]!!, r2[Tlv8.PUBLIC_KEY]!!)
            val m3 = Tlv8.Writer().add(Tlv8.STATE, 3).add(Tlv8.PUBLIC_KEY, srp.publicKey()).add(Tlv8.PROOF, proof).bytes()
            c.request("POST", "/pair-setup", m3, "application/octet-stream")
            c.encrypt(srp.sessionKey)
            fun setup(m: Map<String, Any?>) =
                Bplist.read(c.request("SETUP", "rtsp://x/1", Bplist.write(m), "application/x-apple-binary-plist").body) as Map<*, *>
            val s1 = setup(mapOf("timingProtocol" to "PTP", "name" to "iPhone", "model" to "iPhone17,1", "senderSupportsRelay" to true))
            val phone = AirPlayRemoteControlTest.FakeSender((s1["eventPort"] as Long).toInt(), srp.sessionKey)
            assertTrue(c.request("RECORD", "rtsp://x/1").status.contains("200"))
            setup(mapOf("streams" to listOf(mapOf("type" to 103L, "ct" to 2L, "spf" to 352L, "shk" to ByteArray(32)))))
            // つないだ直後はまだ送れない(DACP に任せる)
            assertFalse(receiver.sendRemote(MediaCommand.of("pause")!!))
            val end = System.currentTimeMillis() + 10_000
            while (!receiver.sendRemote(MediaCommand.of("nextitem")!!) && System.currentTimeMillis() < end) Thread.sleep(20)
            repeat(4) { phone.next() }
            val m = phone.next()
            assertEquals(5L, protoFields(m.proto[6] as ByteArray)!![1])
            // 送信元からの返事には、空の plist で答える
            val reply = Bplist.write(mapOf("params" to mapOf("data" to byteArrayOf(2, 8, 4))))
            val r = c.request("POST", "/command", reply, "application/x-apple-binary-plist", listOf("X-Apple-StreamID: 1"))
            assertTrue((Bplist.read(r.body) as Map<*, *>).isEmpty())
            phone.socket.close()
            c.socket.close()
        } finally {
            receiver.stop()
        }
    }

    @Test
    fun transientPairingEncryptedSessionAndBufferedAudio() {
        val identity = AirPlayIdentity.ephemeral()
        val listener = Listener()
        val receiver = AirPlayReceiver(
            identity, "UCRT-AP2", AirPlayReceiver.deviceIdFor(identity, null), listener,
            bindAddress = InetAddress.getByName("127.0.0.1"), airplay2 = true, packetDecoder = passThrough,
        )
        assertTrue(receiver.airplayTxt().any { it.startsWith("features=0x401FCA00,0x1C340") })
        val port = 17110
        receiver.start(port)
        try {
            val c = Client(port)
            // 暗号化の前は、ペアリングしていなければ断られる
            assertTrue(c.request("SETUP", "rtsp://x/1", Bplist.write(mapOf("timingProtocol" to "PTP"))).status.contains("403"))

            // ---- 一時的なペアリング(M1〜M4) ----
            val hkp = listOf("X-Apple-HKP: 4")
            val m1 = Tlv8.Writer().add(Tlv8.METHOD, 0).add(Tlv8.STATE, 1).add(Tlv8.FLAGS, Tlv8.FLAG_TRANSIENT).bytes()
            val r2 = Tlv8.parse(c.request("POST", "/pair-setup", m1, "application/octet-stream", hkp).body)
            assertEquals(2, Tlv8.intValue(r2, Tlv8.STATE, -1))
            val srp = Srp.Client()
            val proof = srp.proof(HapPairing.TRANSIENT_PIN, r2[Tlv8.SALT]!!, r2[Tlv8.PUBLIC_KEY]!!)
            val m3 = Tlv8.Writer().add(Tlv8.STATE, 3).add(Tlv8.PUBLIC_KEY, srp.publicKey()).add(Tlv8.PROOF, proof).bytes()
            val r4 = Tlv8.parse(c.request("POST", "/pair-setup", m3, "application/octet-stream", hkp).body)
            assertEquals(4, Tlv8.intValue(r4, Tlv8.STATE, -1))
            assertTrue(srp.checkServer(r4[Tlv8.PROOF]!!))
            assertTrue(listener.verified)
            c.encrypt(srp.sessionKey)

            // ---- ここから暗号化 ----
            val info = Bplist.read(c.request("GET", "/info").body) as Map<*, *>
            assertEquals(AirPlayReceiver.AP2_FEATURES, info["features"])
            assertEquals("UCRT-AP2", info["name"])

            val s1 = Bplist.read(
                c.request(
                    "SETUP", "rtsp://x/1",
                    Bplist.write(mapOf("timingProtocol" to "PTP", "timingPeerInfo" to mapOf("Addresses" to listOf("127.0.0.1")))),
                    "application/x-apple-binary-plist",
                ).body,
            ) as Map<*, *>
            assertTrue((s1["eventPort"] as Long) > 0)
            assertEquals(0L, s1["timingPort"])
            assertNotNull(s1["timingPeerInfo"])

            val shk = ByteArray(32) { (it + 1).toByte() }
            val s2 = Bplist.read(
                c.request(
                    "SETUP", "rtsp://x/1",
                    Bplist.write(mapOf("streams" to listOf(mapOf("type" to 103L, "ct" to 2L, "spf" to 352L, "shk" to shk)))),
                    "application/x-apple-binary-plist",
                ).body,
            ) as Map<*, *>
            val st = (s2["streams"] as List<*>)[0] as Map<*, *>
            assertEquals(103L, st["type"])
            val dataPort = (st["dataPort"] as Long).toInt()
            assertTrue(listener.configured)
            val q = receiver.stream.pcmFrames
            assertTrue(q.buffered)
            assertTrue(q.paused)

            // ---- 音声を TCP で送る(1 パケット 352 サンプル) ----
            Socket("127.0.0.1", dataPort).use { d ->
                val out = d.getOutputStream()
                for (i in 0 until 20) {
                    val pcm = ByteArray(352 * 4) { i.toByte() }
                    out.write(AirPlayBuffered.sealPacket(shk, 100 + i, 5000L + 352L * i, pcm, i.toLong()))
                }
                // 鍵の違うパケットは捨てる
                out.write(AirPlayBuffered.sealPacket(ByteArray(32), 120, 5000L + 352L * 20, ByteArray(1408), 99))
                out.flush()
                waitUntil { q.size() == 20 }
                assertEquals(20, q.size())
                assertEquals(5000L, q.peekRtp())

                // 再生の指示: rtp 5000 を 0.25 秒後に鳴らす
                c.request(
                    "SETRATEANCHORTIME", "rtsp://x/1",
                    Bplist.write(mapOf("rtpTime" to 5000L, "rate" to 1.0, "networkTimeSecs" to 1L, "networkTimeFrac" to 0L)),
                    "application/x-apple-binary-plist",
                )
                assertFalse(q.paused)
                assertEquals(1, listener.resumed)
                assertEquals(5000L, q.startRtp)

                // 範囲を捨てる(103〜105 の手前まで、2 パケット。終わりの番号は残す)
                c.request(
                    "FLUSHBUFFERED", "rtsp://x/1",
                    Bplist.write(mapOf("flushFromSeq" to 103L, "flushUntilSeq" to 105L)),
                    "application/x-apple-binary-plist",
                )
                assertEquals(18, q.size())
                // すべて捨てる
                c.request("FLUSHBUFFERED", "rtsp://x/1", Bplist.write(mapOf("flushUntilSeq" to 120L)), "application/x-apple-binary-plist")
                assertEquals(0, q.size())
                assertTrue(q.paused)
            }

            // 一時停止
            c.request("SETRATEANCHORTIME", "rtsp://x/1", Bplist.write(mapOf("rate" to 0.0)), "application/x-apple-binary-plist")
            assertEquals(1, listener.paused)

            // 音量を聞かれたら答える
            val vol = c.request("GET_PARAMETER", "rtsp://x/1", "volume\r\n".toByteArray(), "text/parameters")
            assertTrue(String(vol.body).startsWith("volume: "))

            // 音声だけ終える(つなぎは残る)→ 全部終える
            // (曲の切り替わり: 再生は止めず、無音で次の音声を待つ)
            c.request("TEARDOWN", "rtsp://x/1", Bplist.write(mapOf("streams" to listOf(mapOf("type" to 103L)))), "application/x-apple-binary-plist")
            assertTrue(q.buffered)
            assertTrue(q.paused)
            assertTrue(c.request("TEARDOWN", "rtsp://x/1").status.contains("200"))
            assertFalse(q.buffered)
            c.socket.close()
        } finally {
            receiver.stop()
        }
    }

    @Test
    fun bufferedAudioHoldsTheSenderBackInsteadOfDropping() {
        val q = AirPlayStream.FrameQueue(500)
        val key = ByteArray(32) { 3 }
        val b = AirPlayBuffered(key, 2, 352, q, InetAddress.getByName("127.0.0.1"), passThrough, {})
        try {
            val writer = Thread {
                runCatching {
                    Socket("127.0.0.1", b.dataPort).use { d ->
                        val out = java.io.BufferedOutputStream(d.getOutputStream())
                        for (i in 0 until 1400) out.write(AirPlayBuffered.sealPacket(key, i, 352L * i, ByteArray(1408), i.toLong()))
                        out.flush()
                        Thread.sleep(3000)
                    }
                }
            }.apply { isDaemon = true; start() }
            waitUntil { q.size() >= AirPlayBuffered.MAX_QUEUED_FRAMES }
            Thread.sleep(200)
            // 上限で止まる(古いものを捨てない)
            assertEquals(AirPlayBuffered.MAX_QUEUED_FRAMES, q.size())
            assertEquals(0L, q.peekRtp())
            // 取り出すと、続きを読む
            repeat(100) { q.poll(0) }
            waitUntil { q.size() >= AirPlayBuffered.MAX_QUEUED_FRAMES }
            assertEquals(AirPlayBuffered.MAX_QUEUED_FRAMES, q.size())
            assertEquals(352L * 100, q.peekRtp())
            writer.interrupt()
        } finally {
            b.close()
        }
    }

    @Test
    fun legacyPairingIsNotMistakenForHomeKit() {
        val hkp = mapOf("x-apple-hkp" to "3")
        // 以前の形(生の 32 バイト・68 バイト)は、X-Apple-HKP が付いていても以前の形として扱う
        assertFalse(HapPairing.isHap(hkp, ByteArray(32), 32))
        assertFalse(HapPairing.isHap(hkp, ByteArray(68), 68))
        // HomeKit の形
        val m1 = Tlv8.Writer().add(Tlv8.METHOD, 0).add(Tlv8.STATE, 1).add(Tlv8.FLAGS, Tlv8.FLAG_TRANSIENT).bytes()
        assertTrue(HapPairing.isHap(emptyMap(), m1, 32))
        val v1 = Tlv8.Writer().add(Tlv8.STATE, 1).add(Tlv8.PUBLIC_KEY, ByteArray(32)).bytes()
        assertTrue(HapPairing.isHap(emptyMap(), v1, 68))
    }

    @Test
    fun bufferedPlaybackStartsAtTheAnchorAndPlaysEveryFrameInOrder() {
        val q = AirPlayStream.FrameQueue(500)
        q.buffered = true
        q.paused = true
        val dec = AirPlayPcmDecoder(q)
        dec.outputRunning = true
        // フレーム i の中身はすべて i
        for (i in 0 until 60) {
            val pcm = ByteArray(352 * 4)
            for (k in 0 until 352 * 2) { pcm[k * 2] = i.toByte(); pcm[k * 2 + 1] = 0 }
            q.offer(pcm, 1000L + 352L * i)
        }
        // 指示が来るまでは無音(ためた音は使わない)
        assertTrue(dec.decodeNext())
        assertEquals(0, dec.samples[0][0])
        assertEquals(60, q.size())
        // フレーム 5 から鳴らす
        q.startAt(1000L + 352L * 5)
        q.paused = false
        for (i in 5 until 60) {
            assertTrue(dec.decodeNext())
            assertEquals("frame $i", i, dec.samples[0][0])
            assertEquals(352, dec.blockSize)
        }
        assertEquals(0, q.size())
        assertEquals(0L, dec.trimmed)
    }

    private fun waitUntil(timeoutMs: Long = 5000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond() && System.currentTimeMillis() < end) Thread.sleep(10)
    }
}
