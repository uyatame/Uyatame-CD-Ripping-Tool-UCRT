package com.uyatame.ucrt.airplay

import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * RAOP(AirPlay 1)の音声の暗号。16 バイトのかたまりだけを AES-CBC にし、末尾の端数はそのまま。
 *
 * パケットごとに Cipher.getInstance を呼ぶと、そのたびに暗号の実装を探して作り直すので重い
 * (送受信とも 1 秒に約 125 パケット)。ここでは Cipher と鍵・IV の部品を 1 つ持って使い回す。
 * RAOP は毎回同じ IV から CBC を始めるので、init だけはパケットごとにやり直す(Cipher を作り直すより軽い)。
 * 鍵か IV が変わったとき(新しい接続)は、部品を作り直す。
 * 送受信の別のスレッドから呼ばれても混ざらないように、1 回分ずつ順番に処理する。
 */
internal class RaopCipher(private val mode: Int) {
    private var cipher: Cipher? = null
    private var key: ByteArray? = null
    private var iv: ByteArray? = null
    private var keySpec: SecretKeySpec? = null
    private var ivSpec: IvParameterSpec? = null

    /** Cipher を作り直した回数(テスト用) */
    @Volatile var instances = 0
        private set

    /**
     * src[srcOff, srcOff + len) を暗号化(復号)して dst[dstOff..] に書く。端数のバイトはそのまま写す。
     * src と dst は別の配列にすること(同じ配列の重なる場所に書くと、実装によっては壊れる)
     */
    @Synchronized
    fun processInto(k: ByteArray, v: ByteArray, src: ByteArray, srcOff: Int, len: Int, dst: ByteArray, dstOff: Int) {
        val blocks = len / 16
        val whole = blocks * 16
        // 端数(16 バイトに満たない残り)は平文のまま
        if (len > whole) System.arraycopy(src, srcOff + whole, dst, dstOff + whole, len - whole)
        if (blocks == 0) return
        val c = prepare(k, v)
        val n = c.doFinal(src, srcOff, whole, dst, dstOff)
        check(n == whole) { "RAOP cipher wrote $n bytes (expected $whole)" }
    }

    /** src[off, off + len) を暗号化(復号)した新しい配列を返す */
    fun process(k: ByteArray, v: ByteArray, src: ByteArray, off: Int = 0, len: Int = src.size - off): ByteArray {
        val out = ByteArray(len)
        processInto(k, v, src, off, len, out, 0)
        return out
    }

    private fun prepare(k: ByteArray, v: ByteArray): Cipher {
        if (keySpec == null || key?.contentEquals(k) != true) {
            key = k.copyOf()
            keySpec = SecretKeySpec(k, "AES")
        }
        if (ivSpec == null || iv?.contentEquals(v) != true) {
            iv = v.copyOf()
            ivSpec = IvParameterSpec(v)
        }
        val c = cipher ?: Cipher.getInstance("AES/CBC/NoPadding").also {
            cipher = it
            instances++
        }
        // CBC は毎回、決まった IV から始める(前のパケットの続きにしない)
        c.init(mode, keySpec, ivSpec)
        return c
    }
}
