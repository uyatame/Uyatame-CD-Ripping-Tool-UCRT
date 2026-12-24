package com.uyatame.ucrt.airplay

/**
 * AirPlay で送る音を ALAC で圧縮する(音は 1 サンプルも変わらない。量はおよそ半分〜6 割)。
 *
 * 16 bit・2 チャンネルの 1 フレーム(ふつう 352 サンプル)を、ALAC の圧縮したフレームにする。
 * 受信機が使う ALAC の設定(fmtp)は AirPlay で決まっている値: pb = 40, mb = 10, kb = 14。
 *
 * 作り(Apple の ALAC のデコーダー(ag_dec.c / dp_dec.c)と逆の手順。UCRT の AlacDecoder と同じ計算で確かめる):
 * - ステレオ: 左右そのまま と 和・差(mixBits = 1, mixRes = 1)の小さくなる方
 * - 予測: 4 次の線形予測(係数は自己相関から求め、2^9 倍して整数に。デコーダーと同じ手順で係数を少しずつ動かす)・
 *   1 次の予測(係数 1 つ)・予測なし(無音など)のうち、いちばん小さくなるもの
 *   (1 次の差分の印 numActive = 31 は、決まりで係数を 31 個書くことになり大きくなるので使わない)
 * - 残り: 適応ゴロム符号(dyn_comp と同じ。0 が続くところは数でまとめる)
 * - 圧縮しても無圧縮より大きくなるフレーム(雑音など)は、無圧縮のフレームにする
 */
internal class AlacEncoder(
    private val frameLength: Int = 352,
    private val pb: Int = 40,
    private val mb0: Int = 10,
    private val kb: Int = 14,
) {
    private val chanBits = 17 // 16 bit + ステレオの 1 ビット(デコーダーと同じ)
    private val left = IntArray(frameLength)
    private val right = IntArray(frameLength)
    private val u = IntArray(frameLength)
    private val v = IntArray(frameLength)
    private val resA = Array(2) { IntArray(frameLength) }
    private val resB = Array(2) { IntArray(frameLength) }
    private var buf = ByteArray(frameLength * 4 + 64)

    /** 圧縮したフレームの数・無圧縮にしたフレームの数(ログ用) */
    var compressedFrames = 0L
        private set
    var rawFrames = 0L
        private set

    /** 1 チャンネル分の予測の結果 */
    private class Pred(val numActive: Int, val coefs: IntArray, val res: IntArray, val cost: Long)

    /**
     * 左右交互の 16 bit の音(n サンプル × 2)を 1 フレームにして out に書き、バイト数を返す。
     * out は uncompressedSize(n) 以上の大きさにする(それより大きくなるときは無圧縮にするので、超えない)
     */
    fun encode(pcm: ShortArray, n: Int, out: ByteArray): Int {
        require(n in 1..frameLength)
        for (i in 0 until n) {
            left[i] = pcm[i * 2].toInt()
            right[i] = pcm[i * 2 + 1].toInt()
        }
        // 和・差: v = L - R、u = R + (v >> 1)(デコーダーは a = u + v - (v >> 1) で L、a - v で R に戻す)
        for (i in 0 until n) {
            v[i] = left[i] - right[i]
            u[i] = right[i] + (v[i] shr 1)
        }
        val lr = arrayOf(best(left, n, resA[0]), best(right, n, resA[1]))
        val ms = arrayOf(best(u, n, resB[0]), best(v, n, resB[1]))
        val useMs = ms[0].cost + ms[1].cost < lr[0].cost + lr[1].cost
        val ch = if (useMs) ms else lr
        val raw = uncompressedSize(n)
        if (buf.size < raw + 64) buf = ByteArray(raw + 64)
        val bits = writeCompressed(ch, n, if (useMs) 1 else 0, if (useMs) 1 else 0, buf, raw * 8)
        return if (bits in 1..(raw * 8)) {
            val bytes = (bits + 7) / 8
            System.arraycopy(buf, 0, out, 0, bytes)
            compressedFrames++
            bytes
        } else {
            rawFrames++
            writeUncompressed(pcm, n, out)
        }
    }

    // ---------- 予測 ----------

    /** 4 次の線形予測・1 次の予測・予測なしのうち、残りがいちばん小さくなるもの */
    private fun best(x: IntArray, n: Int, res: IntArray): Pred {
        var bestP: Pred? = null
        fun consider(numActive: Int, coefs: IntArray) {
            val r = IntArray(n)
            residuals(x, n, coefs, numActive, if (numActive == 0) 0 else DEN_SHIFT, r)
            // 係数を書く分(1 つ 16 ビット)も少しだけ見込む
            val c = cost(r, n) + numActive * 4L
            if (bestP == null || c < bestP!!.cost) bestP = Pred(numActive, coefs, r, c)
        }
        consider(0, IntArray(0))
        consider(1, intArrayOf(1 shl DEN_SHIFT)) // 直前のサンプルをそのまま予測にする
        lpc(x, n, ORDER)?.let { consider(ORDER, it) }
        val b = bestP!!
        System.arraycopy(b.res, 0, res, 0, n)
        return Pred(b.numActive, b.coefs, res, b.cost)
    }

    private fun cost(r: IntArray, n: Int): Long {
        var s = 0L
        for (i in 0 until n) s += Math.abs(r[i].toLong())
        return s
    }

    /** 自己相関とレビンソン・ダービンで予測の係数を求め、2^DEN_SHIFT 倍して整数にする(求められなければ null) */
    private fun lpc(x: IntArray, n: Int, order: Int): IntArray? {
        if (n <= order * 2) return null
        val r = DoubleArray(order + 1)
        for (lag in 0..order) {
            var s = 0.0
            for (i in lag until n) s += x[i].toDouble() * x[i - lag]
            r[lag] = s
        }
        if (r[0] <= 0.0) return null
        r[0] *= 1.0 + 1e-9 // 少しだけ持ち上げて安定させる
        val a = DoubleArray(order + 1)
        val tmp = DoubleArray(order + 1)
        var err = r[0]
        for (i in 1..order) {
            var acc = r[i]
            for (j in 1 until i) acc -= a[j] * r[i - j]
            val k = acc / err
            if (k.isNaN() || Math.abs(k) >= 1.0) return null
            for (j in 1 until i) tmp[j] = a[j] - k * a[i - j]
            for (j in 1 until i) a[j] = tmp[j]
            a[i] = k
            err *= 1.0 - k * k
            if (err <= 0.0) return null
        }
        // ALAC の予測: pred = top + Σ c[k] * (x[j-1-k] - top) / 2^den(top = x[j-order-1])。c[k] = a[k+1] * 2^den
        val out = IntArray(order)
        for (k in 0 until order) {
            val q = Math.round(a[k + 1] * (1 shl DEN_SHIFT))
            if (q < Short.MIN_VALUE || q > Short.MAX_VALUE) return null
            out[k] = q.toInt()
        }
        return out
    }

    /**
     * 予測の残りを求める。デコーダーの unpc(dp_dec.c の unpc_block)と同じ計算で、係数も同じように動かす
     * (デコーダーは res から x を寸分違わず戻せる)
     */
    private fun residuals(x: IntArray, n: Int, coefs0: IntArray, numActive: Int, denShift: Int, res: IntArray) {
        val cs = 32 - chanBits
        res[0] = x[0]
        if (numActive == 0) {
            for (j in 1 until n) res[j] = x[j]
            return
        }
        val lim0 = minOf(numActive + 1, n)
        for (j in 1 until lim0) res[j] = ((x[j] - x[j - 1]) shl cs) shr cs
        val coefs = coefs0.copyOf()
        val lim = numActive + 1
        val denHalf = if (denShift == 0) 0 else 1 shl (denShift - 1)
        for (j in lim until n) {
            val top = x[j - lim]
            val base = j - 1
            var sum = 0
            for (k in 0 until numActive) sum += coefs[k] * (x[base - k] - top)
            val pred = top + ((sum + denHalf) shr denShift)
            val r = ((x[j] - pred) shl cs) shr cs
            res[j] = r
            var del0 = r
            if (r > 0) {
                var k = numActive - 1
                while (k >= 0) {
                    val dd = top - x[base - k]
                    val sgn = Integer.signum(dd)
                    coefs[k] = (coefs[k] - sgn).toShort().toInt()
                    del0 -= (numActive - k) * ((sgn * dd) shr denShift)
                    if (del0 <= 0) break
                    k--
                }
            } else if (r < 0) {
                var k = numActive - 1
                while (k >= 0) {
                    val dd = top - x[base - k]
                    val sgn = Integer.signum(dd)
                    coefs[k] = (coefs[k] + sgn).toShort().toInt()
                    del0 -= (numActive - k) * ((-sgn * dd) shr denShift)
                    if (del0 >= 0) break
                    k--
                }
            }
        }
    }

    // ---------- ビットの書き出し ----------

    private var out = ByteArray(0)
    private var bp = 0
    private var limit = 0

    /** 1 ビットずつ書くと遅いので、まとめて書く(n は 32 以下) */
    private fun put(value: Int, n: Int) {
        if (n == 0) return
        if (bp + n > limit) { bp = limit + 1; return } // 無圧縮より大きくなる: 打ち切る
        var left = n
        while (left > 0) {
            val byte = bp ushr 3
            val bit = bp and 7
            val take = minOf(8 - bit, left)
            val shift = left - take
            val part = (value ushr shift) and ((1 shl take) - 1)
            out[byte] = (out[byte].toInt() or (part shl (8 - bit - take))).toByte()
            bp += take
            left -= take
        }
    }

    /** 圧縮したフレームを書き、ビット数を返す(limitBits を超えたら -1) */
    private fun writeCompressed(ch: Array<Pred>, n: Int, mixBits: Int, mixRes: Int, dst: ByteArray, limitBits: Int): Int {
        out = dst
        java.util.Arrays.fill(dst, 0, minOf(dst.size, (limitBits + 7) / 8 + 8), 0)
        bp = 0
        limit = minOf(limitBits, dst.size * 8 - 8)
        put(1, 3) // ID_CPE
        put(0, 4) // instance tag
        put(0, 12) // 使われていない
        val partial = if (n != frameLength) 1 else 0
        put((partial shl 3) or 0, 4) // partial(1) bytesShifted(2) = 0 escape(1) = 0
        if (partial != 0) put(n, 32)
        put(mixBits, 8)
        put(mixRes and 0xFF, 8)
        for (c in 0 until 2) {
            val p = ch[c]
            // denShift はいつも 9(予測なしでも。0 だと受け付けない受信機がある。Apple のエンコーダーも 9)
            put((0 shl 4) or DEN_SHIFT, 8) // mode = 0, denShift
            put((PB_FACTOR shl 5) or p.numActive, 8)
            for (k in 0 until p.numActive) put(p.coefs[k] and 0xFFFF, 16)
        }
        for (c in 0 until 2) {
            agEncode(ch[c].res, n, chanBits, (pb * PB_FACTOR) / 4)
            if (bp > limit) return -1
        }
        put(7, 3) // ID_END
        if (bp > limit) return -1
        return bp
    }

    /** 値を 1 つ書く(デコーダーの agGet の逆)。m = 2^k - 1(0 が続く数のときは kb のマスク付き) */
    private fun agPut(value: Int, m: Int, k: Int, escBits: Int) {
        val q = if (m == 0) 0 else value / m
        if (m == 0 && value != 0 || q >= MAX_PREFIX) {
            // 先頭の 1 を 9 個並べてから、生の値
            put((1 shl MAX_PREFIX) - 1, MAX_PREFIX)
            put(value, escBits)
            return
        }
        // q 個の 1 と 0
        var left = q
        while (left > 0) { val t = minOf(left, 24); put((1 shl t) - 1, t); left -= t }
        put(0, 1)
        if (k <= 1) return
        val r = value - q * m
        if (r == 0) put(0, k - 1) // 読む側は k ビット読んで 2 未満なら k - 1 ビットだけ進める
        else put(r + 1, k)
    }

    /** 残りを適応ゴロム符号で書く(デコーダーの agDecode の逆。平均の動かし方も同じ) */
    private fun agEncode(res: IntArray, n: Int, maxBits: Int, pbv: Int) {
        var mb = mb0
        val wb = (1 shl kb) - 1
        var zmode = 0
        var c = 0
        while (c < n) {
            var k = 31 - Integer.numberOfLeadingZeros((mb ushr QBSHIFT) + 3)
            if (k > kb) k = kb
            val s = res[c++]
            val nd = (s shl 1) xor (s shr 31) // 最下位のビットが符号
            val value = nd - zmode
            agPut(value, (1 shl k) - 1, k, maxBits)
            mb = pbv * nd + mb - ((pbv * mb) ushr QBSHIFT)
            if (Integer.compareUnsigned(value, N_MAX_MEAN_CLAMP) > 0) mb = N_MAX_MEAN_CLAMP
            zmode = 0
            if (Integer.compareUnsigned(mb shl MMULSHIFT, QB) < 0 && c < n) {
                zmode = 1
                var run = 0
                while (c < n && res[c] == 0 && run < 65535) { run++; c++ }
                if (run >= 65535) zmode = 0
                val k2 = Integer.numberOfLeadingZeros(mb) - BITOFF + ((mb + MOFF) ushr MDENSHIFT)
                agPut(run, ((1 shl k2) - 1) and wb, k2, 16)
                mb = 0
            }
            if (bp > limit) return
        }
    }

    /** 無圧縮のフレーム(今までと同じ形) */
    private fun writeUncompressed(pcm: ShortArray, n: Int, dst: ByteArray): Int {
        val size = uncompressedSize(n)
        java.util.Arrays.fill(dst, 0, size, 0)
        out = dst
        bp = 0
        limit = size * 8
        put(1, 3); put(0, 4); put(0, 12)
        val partial = if (n != frameLength) 1 else 0
        put((partial shl 3) or 1, 4)
        if (partial != 0) put(n, 32)
        for (i in 0 until n * 2) put(pcm[i].toInt() and 0xFFFF, 16)
        put(7, 3) // ID_END(付けないと、読めない受信機がある)
        return size
    }

    /** 無圧縮のフレームの大きさ(これを超えるときは無圧縮にする) */
    fun uncompressedSize(n: Int): Int = (23 + (if (n != frameLength) 32 else 0) + n * 32 + 3 + 7) / 8

    companion object {
        private const val ORDER = 4
        private const val DEN_SHIFT = 9
        private const val PB_FACTOR = 4
        private const val QBSHIFT = 9
        private const val QB = 1 shl QBSHIFT
        private const val MMULSHIFT = 2
        private const val MDENSHIFT = QBSHIFT - MMULSHIFT - 1
        private const val MOFF = 1 shl (MDENSHIFT - 2)
        private const val BITOFF = 24
        private const val MAX_PREFIX = 9
        private const val N_MAX_MEAN_CLAMP = 0xFFFF
    }
}
