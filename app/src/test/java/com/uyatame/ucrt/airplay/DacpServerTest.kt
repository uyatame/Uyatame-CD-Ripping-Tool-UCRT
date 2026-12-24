package com.uyatame.ucrt.airplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.Socket

/** 受信機のボタンで UCRT の送信を操作する(DACP)窓口のテスト */
class DacpServerTest {

    @Test
    fun parsesReceiverCommands() {
        assertTrue(DacpServer.parse("/ctrl-int/1/playpause") is DacpServer.Command.PlayPause)
        assertTrue(DacpServer.parse("/ctrl-int/1/nextitem") is DacpServer.Command.Next)
        assertTrue(DacpServer.parse("/ctrl-int/1/previtem") is DacpServer.Command.Previous)
        assertTrue(DacpServer.parse("/ctrl-int/1/volumeup") is DacpServer.Command.VolumeUp)
        assertEquals(0.5f, (DacpServer.parse("/ctrl-int/1/setproperty?dmcp.volume=50") as DacpServer.Command.Volume).value, 0.001f)
        assertEquals(0f, (DacpServer.parse("/ctrl-int/1/setproperty?dmcp.device-volume=-144.0") as DacpServer.Command.Volume).value, 0.001f)
        assertEquals(0.5f, (DacpServer.parse("/ctrl-int/1/setproperty?dmcp.device-volume=-15") as DacpServer.Command.Volume).value, 0.001f)
        assertNull(DacpServer.parse("/ctrl-int/1/unknown"))
        assertNull(DacpServer.parse("/server-info"))
    }

    @Test
    fun acceptsOnlyTheRightActiveRemote() {
        val got = java.util.concurrent.LinkedBlockingQueue<DacpServer.Command>()
        val d = DacpServer(InetAddress.getByName("127.0.0.1"), { got.add(it) }, advertise = false)
        d.start()
        try {
            assertTrue(d.headers.any { it == "DACP-ID: ${d.dacpId}" })
            assertTrue(d.headers.any { it == "Active-Remote: ${d.activeRemote}" })
            Socket("127.0.0.1", d.port).use { s ->
                s.soTimeout = 5000
                val out = s.getOutputStream()
                val inp = s.getInputStream().bufferedReader()
                // 合言葉が違う: 断る
                out.write("GET /ctrl-int/1/pause HTTP/1.1\r\nActive-Remote: 1\r\n\r\n".toByteArray())
                out.flush()
                assertTrue(inp.readLine().contains("403"))
                while (inp.readLine().isNotEmpty()) { /* 見出しを読み飛ばす */ }
                // 正しい合言葉: 受ける(同じつなぎで続けて)
                out.write("GET /ctrl-int/1/nextitem HTTP/1.1\r\nActive-Remote: ${d.activeRemote}\r\n\r\n".toByteArray())
                out.flush()
                assertTrue(inp.readLine().contains("204"))
            }
            val c = got.poll(2, java.util.concurrent.TimeUnit.SECONDS)
            assertTrue(c is DacpServer.Command.Next)
            assertNull(got.poll(100, java.util.concurrent.TimeUnit.MILLISECONDS))
        } finally {
            d.stop()
        }
    }
}
