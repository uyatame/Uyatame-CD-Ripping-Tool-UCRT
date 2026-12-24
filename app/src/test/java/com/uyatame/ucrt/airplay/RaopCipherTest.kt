package com.uyatame.ucrt.airplay

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * RAOP の暗号の部品を使い回しても、パケットごとに Cipher を作っていたときと同じ結果になることを確かめる。
 */
class RaopCipherTest {

    /** 以前のやり方(パケットごとに Cipher を作る)。比べる基準 */
    private fun fresh(mode: Int, key: ByteArray, iv: ByteArray, payload: ByteArray): ByteArray {
        val out = payload.copyOf()
        val blocks = payload.size / 16
        if (blocks == 0) return out
        val c = Cipher.getInstance("AES/CBC/NoPadding")
        c.init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        c.doFinal(payload, 0, blocks * 16).copyInto(out, 0)
        return out
    }

    private val key = ByteArray(16) { (it * 7 + 1).toByte() }
    private val iv = ByteArray(16) { (it * 11 + 3).toByte() }

    @Test
    fun reusedCipherMatchesFreshCipherForEveryPacket() {
        val enc = RaopCipher(Cipher.ENCRYPT_MODE)
        val dec = RaopCipher(Cipher.DECRYPT_MODE)
        for (p in 0 until 50) {
            // 毎回同じ IV から始めること(前のパケットの続きにならないこと)を、中身の違うパケットで確かめる
            val payload = ByteArray(1411) { ((it * 31 + p * 17) % 251).toByte() }
            val e = enc.process(key, iv, payload)
            assertArrayEquals("packet $p", fresh(Cipher.ENCRYPT_MODE, key, iv, payload), e)
            assertArrayEquals("packet $p", payload, dec.process(key, iv, e))
        }
        // Cipher は 1 回しか作っていない
        assertEquals(1, enc.instances)
        assertEquals(1, dec.instances)
    }

    @Test
    fun keyAndIvChangeIsPickedUp() {
        val c = RaopCipher(Cipher.ENCRYPT_MODE)
        val payload = ByteArray(64) { it.toByte() }
        c.process(key, iv, payload)
        val key2 = ByteArray(16) { (it * 5 + 9).toByte() }
        val iv2 = ByteArray(16) { (it * 3 + 2).toByte() }
        assertArrayEquals(fresh(Cipher.ENCRYPT_MODE, key2, iv2, payload), c.process(key2, iv2, payload))
        // 呼ぶ側が同じ配列の中身を書き換えても、新しい鍵として使う
        val k = key.copyOf()
        c.process(k, iv, payload)
        k[0] = (k[0] + 1).toByte()
        assertArrayEquals(fresh(Cipher.ENCRYPT_MODE, k, iv, payload), c.process(k, iv, payload))
    }

    @Test
    fun processIntoWritesAtOffsetsAndKeepsTail() {
        val c = RaopCipher(Cipher.ENCRYPT_MODE)
        val payload = ByteArray(1411) { (it * 13).toByte() }
        val src = ByteArray(12 + payload.size + 5)
        payload.copyInto(src, 12)
        val dst = ByteArray(12 + payload.size)
        c.processInto(key, iv, src, 12, payload.size, dst, 12)
        val expect = fresh(Cipher.ENCRYPT_MODE, key, iv, payload)
        assertArrayEquals(expect, dst.copyOfRange(12, dst.size))
        // ヘッダーの場所には書かない
        assertArrayEquals(ByteArray(12), dst.copyOfRange(0, 12))
        // 端数(3 バイト)は平文のまま
        assertArrayEquals(payload.copyOfRange(1408, 1411), dst.copyOfRange(12 + 1408, dst.size))
    }

    @Test
    fun shortPayloadIsCopiedAsIs() {
        val c = RaopCipher(Cipher.DECRYPT_MODE)
        val payload = ByteArray(10) { it.toByte() }
        assertArrayEquals(payload, c.process(key, iv, payload))
        assertEquals(0, c.instances)
    }
}
