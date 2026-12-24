package com.uyatame.ucrt.airplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** 受信側から送信元(iPhone)を操作する: AirPlay 2 はイベントの接続、AirPlay 1 は DACP */
class AirPlayRemoteControlTest {
    internal class Msg(val stream: Int, val plist: Map<*, *>) {
        val proto: Map<Int, Any> get() = protoFields(protoFrames((plist["params"] as Map<*, *>)["data"] as ByteArray).single())!!
    }

    /** iPhone の代わり: 届いた命令を記録し、[status] の順に答える(尽きたら 200) */
    internal class FakeSender(port: Int, secret: ByteArray, status: List<Int> = emptyList()) {
        val socket = Socket("127.0.0.1", port)
        val got = LinkedBlockingQueue<Msg>()
        private val input = BufferedInputStream(HapReader(socket.getInputStream(), HapCrypto.hkdf(secret, "Events-Salt", "Events-Write-Encryption-Key")))
        private val output = HapWriter(socket.getOutputStream(), HapCrypto.hkdf(secret, "Events-Salt", "Events-Read-Encryption-Key"))
        private val answers = java.util.ArrayDeque(status)

        init {
            safeThread("fake-sender") {
                while (true) {
                    val head = ArrayList<String>()
                    while (true) { val l = line() ?: return@safeThread; if (l.isEmpty()) break; head.add(l) }
                    assertEquals("POST /command RTSP/1.0", head[0])
                    fun h(n: String) = head.firstOrNull { it.startsWith("$n:") }?.substringAfter(':')?.trim()?.toInt() ?: 0
                    val b = ByteArray(h("Content-Length")) { input.read().toByte() }
                    val code = answers.poll() ?: 200
                    if (code == 200) got.add(Msg(h("X-Apple-StreamID"), Bplist.read(b) as Map<*, *>))
                    output.write("RTSP/1.0 $code X\r\nContent-Length: 3\r\n\r\nabc".toByteArray())
                    output.flush()
                }
            }
        }

        private fun line(): String? {
            val sb = StringBuilder()
            while (true) {
                val c = try { input.read() } catch (e: Exception) { -1 }
                if (c < 0) return null
                if (c == 10) return sb.toString().trim()
                sb.append(c.toChar())
            }
        }

        fun next(): Msg = got.poll(5, TimeUnit.SECONDS) ?: error("nothing arrived")
    }

    private val secret = ByteArray(64) { it.toByte() }
    private val failed = CopyOnWriteArrayList<MediaCommand>()

    private fun connect(status: List<Int> = emptyList(), body: (AirPlayRemoteControl, FakeSender) -> Unit) {
        ServerSocket(0).use { ss ->
            val phone = FakeSender(ss.localPort, secret, status)
            val rc = AirPlayRemoteControl(
                ss.accept(), secret, AirPlayRemoteControl.SenderInfo("電話", "iPhone17,1", "23A1", "S-1", "G-1"),
                "UCRT", "Model1,1", {}, { failed.add(it) }, startDelayMs = 30,
            )
            rc.start()
            try { body(rc, phone) } finally { rc.close(); phone.socket.close() }
        }
    }

    private fun waitReady(rc: AirPlayRemoteControl) {
        val end = System.currentTimeMillis() + 5000
        while (!rc.ready && System.currentTimeMillis() < end) Thread.sleep(5)
        assertTrue(rc.ready)
    }

    @Test fun opensSessionAndSendsCommands() = connect { rc, phone ->
        // RECORD の前には始めない・送れない
        Thread.sleep(150)
        assertTrue(phone.got.isEmpty())
        assertFalse(rc.send(MediaCommand.of("play")!!))
        rc.onRecord()
        val create = phone.next()
        assertEquals(0, create.stream)
        assertEquals("remoteConrolSessionCreate", create.plist["type"])
        assertEquals(1L, create.plist["streamID"])
        val info = phone.next()
        assertEquals(1, info.stream)
        assertEquals(15L, info.proto[1])
        val d = protoFields(info.proto[20] as ByteArray)!!
        assertEquals("電話", (d[2] as ByteArray).toString(Charsets.UTF_8))
        assertEquals("iPhone", (d[3] as ByteArray).toString(Charsets.UTF_8))
        assertEquals(38L, phone.next().proto[1])
        assertEquals(16L, phone.next().proto[1])
        waitReady(rc)
        for ((name, code) in listOf("play" to 1L, "pause" to 2L, "nextitem" to 5L, "previtem" to 6L)) {
            assertTrue(rc.send(MediaCommand.of(name)!!))
            val m = phone.next().proto
            assertEquals(1L, m[1])
            assertEquals(code, protoFields(m[6] as ByteArray)!![1])
        }
        // 位置を変える(90.5 秒)
        rc.send(MediaCommand.of("setproperty?dacp.playingtime=90500")!!)
        val seek = phone.next().proto
        val c = protoFields(seek[6] as ByteArray)!!
        assertEquals(45L, c[1])
        assertEquals(90.5, Double.fromBits(protoFields(c[2] as ByteArray)!![9] as Long), 0.0)
        // 結果がエラーなら、ほかの方法へ回す。知らない番号の結果は無視する
        fun result(id: ByteArray, error: Long) =
            ProtoWriter().uint(1, 2).bytes(2, id).bytes(7, ProtoWriter().uint(1, error).toByteArray()).toByteArray()
                .let { ProtoWriter().varint(it.size.toLong()).toByteArray() + it }
        rc.onSenderData(result("x".toByteArray(), 3))
        assertTrue(failed.isEmpty())
        rc.onSenderData(result(seek[2] as ByteArray, 3))
        assertEquals(45, failed.single().code)
    }

    @Test fun retriesWhenSessionIsRefusedAndReportsRefusedCommand() =
        connect(listOf(400, 400, 200, 200, 200, 200, 500)) { rc, _ ->
            rc.onRecord()
            waitReady(rc)
            assertTrue(rc.send(MediaCommand.of("nextitem")!!))
            val end = System.currentTimeMillis() + 5000
            while (failed.isEmpty() && System.currentTimeMillis() < end) Thread.sleep(5)
            assertEquals("nextitem", failed.single().dacp)
        }

    @Test fun commandIsNotLostWhenTheSenderDisconnected() = connect { rc, phone ->
        rc.onRecord()
        waitReady(rc)
        phone.socket.close()
        rc.send(MediaCommand.of("pause")!!)
        val end = System.currentTimeMillis() + 5000
        while (failed.isEmpty() && System.currentTimeMillis() < end) Thread.sleep(5)
        assertEquals("pause", failed.first().dacp)
    }

    @Test fun brokenProtobufIsIgnored() {
        assertNull(protoFields(byteArrayOf(0x0A, 0x7F, 1)))
        assertNull(protoFields(ByteArray(12) { -1 }))
        assertTrue(protoFrames(ByteArray(8) { -1 }).isEmpty())
        assertNull(MediaCommand.of("volumeup"))
        assertEquals("[]", (Bplist.read(Bplist.write(emptyMap<String, Any?>())) as Map<*, *>).keys.toString())
    }

    @Test fun dacpIdWithLeadingZerosMatches() {
        // RTSP では先頭の 0 が省かれ、窓口の名前では省かれない
        assertEquals(dacpKey("1B1BCD2A2D3F2B1"), dacpIdOf("iTunes_Ctrl_01b1bcd2a2d3f2b1"))
        assertEquals(dacpKey("00ABC"), dacpKey("abc"))
    }
}
