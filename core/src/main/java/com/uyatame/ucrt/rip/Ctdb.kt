package com.uyatame.ucrt.rip

/**
 * CUETools DB(CTDB)による照合と修復。
 *
 * CTDB は、ディスク全体の音(1 曲目の頭からリードアウトまで。16 bit の語の並び)を 11760 語(10 セクター)ごとの列に分け、
 * 列ごとに Reed-Solomon 符号(GF(2^16)、多項式 0x1100B)の「シンドローム」を持っている。
 * 列 p の k 番目の語 d_k(ディスクの語 stride·(k+1)+p)から、S_x = Σ d_k·α^(x·(n−1−k))(x = 0..npar−1)。
 * 取り込んだ音で同じ値を求めて差をとれば、誤りの位置と値がわかり、列ごとに npar/2 語まで直せる。
 * 最初の 1 列(stride 語)と最後の laststride 語は符号に含まれない(読み取りオフセットのずれを吸収するため)。
 *
 * 仕様は CUETools(GPL-2.0 以降。gchudov/cuetools.net)の CDRepair・ParityToSyndrome・CUEToolsDB を読んで、
 * このアプリで書き起こした。Android 4.0 でも動くように、標準の部品だけを使う
 */
object Gf16 {
    private const val POLY = 0x1100B
    const val MAX = 0xFFFF

    /** α^i(i は 0..2·MAX。足し算の折り返しを省くため 2 周分) */
    val EXP = IntArray(MAX * 2 + 2)

    /** log_α(a)(a は 1..MAX) */
    val LOG = IntArray(MAX + 1)

    init {
        var d = 1
        for (i in 0 until MAX) {
            EXP[i] = d
            EXP[i + MAX] = d
            LOG[d] = i
            d = d shl 1
            if (d and 0x10000 != 0) d = (d xor POLY) and MAX
        }
        EXP[MAX * 2] = EXP[0]
        EXP[MAX * 2 + 1] = EXP[1]
    }

    fun mul(a: Int, b: Int): Int = if (a == 0 || b == 0) 0 else EXP[LOG[a] + LOG[b]]

    /** a·α^e(e は 0..MAX) */
    fun mulExp(a: Int, e: Int): Int = if (a == 0) 0 else EXP[LOG[a] + e]

    /** a/α^e(e は 0..MAX) */
    fun divExp(a: Int, e: Int): Int = if (a == 0) 0 else EXP[LOG[a] - e + MAX]

    fun div(a: Int, b: Int): Int = if (a == 0) 0 else EXP[LOG[a] - LOG[b] + MAX]

    fun inv(a: Int): Int = EXP[MAX - LOG[a]]
}

/**
 * Reed-Solomon の復号(シンドロームから、誤りの位置と値を求める)。
 * シンドロームは S_x = E(α^x)(x = 0..npar−1)、E は誤りの多項式(位置 k の語は次数 n−1−k)
 */
object CtdbRs {
    /** 1 つの誤り: 位置(列の中の何番目の語か。0 = いちばん前)と、正しい値にするために xor する値 */
    class Fix(val row: Int, val value: Int)

    /**
     * @param syn シンドローム(npar 個)
     * @param n 列の語の数(stridecount)
     * @param maxErrors これより多い誤りは探さない(ずれの探索で、位置の探索の重い計算を省くため)
     * @return 誤りの一覧(誤りが無ければ空)。直せないときは null
     */
    fun decode(syn: IntArray, n: Int, maxErrors: Int = syn.size / 2): List<Fix>? {
        val npar = syn.size
        if (syn.all { it == 0 }) return emptyList()
        // Berlekamp-Massey: 誤り位置多項式 Λ(z)(Λ0 = 1)
        var lambda = IntArray(npar + 1).also { it[0] = 1 }
        var prev = IntArray(npar + 1).also { it[0] = 1 }
        var l = 0
        var m = 1
        var b = 1
        for (r in 0 until npar) {
            var d = syn[r]
            for (i in 1..l) d = d xor Gf16.mul(lambda[i], syn[r - i])
            if (d == 0) {
                m++
                continue
            }
            val coef = Gf16.div(d, b)
            val t = lambda.copyOf()
            for (i in 0..npar - m) if (prev[i] != 0) t[i + m] = t[i + m] xor Gf16.mul(coef, prev[i])
            if (2 * l <= r) {
                l = r + 1 - l
                prev = lambda
                b = d
                m = 1
            } else m++
            lambda = t
        }
        if (l == 0 || l > npar / 2 || l > maxErrors) return null
        if (lambda[l] == 0) return null
        // Chien: Λ(X⁻¹) = 0 となる X = α^(n−1−k) を探す(k = 0..n−1)
        val locs = ArrayList<Int>(l)
        for (k in 0 until n) {
            val e = n - 1 - k
            // X⁻¹ = α^(−e)
            var v = 0
            for (i in 0..l) {
                val c = lambda[i]
                if (c == 0) continue
                v = v xor Gf16.EXP[(Gf16.LOG[c] + ((Gf16.MAX - e) % Gf16.MAX) * i % Gf16.MAX) % Gf16.MAX]
            }
            if (v == 0) {
                locs.add(k)
                if (locs.size == l) break
            }
        }
        if (locs.size != l) return null
        // Ω(z) = S(z)·Λ(z) mod z^npar
        val omega = IntArray(npar)
        for (i in 0 until npar) {
            var v = 0
            for (j in 0..minOf(i, l)) v = v xor Gf16.mul(lambda[j], syn[i - j])
            omega[i] = v
        }
        // Forney(最初の根が α^0): e = X·Ω(X⁻¹) / Λ'(X⁻¹)
        val out = ArrayList<Fix>(l)
        for (k in locs) {
            val e = n - 1 - k
            val xinvLog = (Gf16.MAX - e) % Gf16.MAX
            var ov = 0
            for (i in 0 until npar) if (omega[i] != 0) ov = ov xor Gf16.mulExp(omega[i], (xinvLog.toLong() * i % Gf16.MAX).toInt())
            var dv = 0
            var i = 1
            while (i <= l) {
                if (lambda[i] != 0) dv = dv xor Gf16.mulExp(lambda[i], (xinvLog.toLong() * (i - 1) % Gf16.MAX).toInt())
                i += 2
            }
            if (dv == 0) return null
            val value = Gf16.mulExp(Gf16.div(ov, dv), e % Gf16.MAX)
            if (value == 0) return null
            out.add(Fix(k, value))
        }
        return out
    }
}

/** CRC32(java.util.zip.CRC32 と同じもの)をつなげる・ずらす(zlib の crc32_combine と同じ方法) */
object Crc32Util {
    private fun times(mat: LongArray, vec0: Long): Long {
        var vec = vec0
        var sum = 0L
        var i = 0
        while (vec != 0L) {
            if (vec and 1L != 0L) sum = sum xor mat[i]
            vec = vec ushr 1
            i++
        }
        return sum
    }

    private fun square(sq: LongArray, mat: LongArray) {
        for (n in 0 until 32) sq[n] = times(mat, mat[n])
    }

    /** A と B をつなげたものの CRC(crc1 = A の CRC、crc2 = B の CRC、len2 = B のバイト数) */
    fun combine(crc1: Long, crc2: Long, len2: Long): Long {
        if (len2 <= 0) return crc1
        val even = LongArray(32)
        val odd = LongArray(32)
        odd[0] = 0xEDB88320L
        var row = 1L
        for (n in 1 until 32) {
            odd[n] = row
            row = row shl 1
        }
        square(even, odd)
        square(odd, even)
        var c1 = crc1
        var len = len2
        do {
            square(even, odd)
            if (len and 1L != 0L) c1 = times(even, c1)
            len = len shr 1
            if (len == 0L) break
            square(odd, even)
            if (len and 1L != 0L) c1 = times(odd, c1)
            len = len shr 1
        } while (len != 0L)
        return (c1 xor crc2) and 0xFFFFFFFFL
    }

    /** バイト列の CRC32 */
    fun of(b: ByteArray, off: Int = 0, len: Int = b.size - off): Long {
        val c = java.util.zip.CRC32()
        c.update(b, off, len)
        return c.value
    }
}

/**
 * ディスク全体の音から、CTDB の照合と修復に使う値を求める(取り込みながら、1 曲目から順に音を渡す)。
 * totalWords: ディスク全体の語の数(1 曲目の頭から最後の音楽のトラックの終わりまで。サンプル数 × 2)
 */
class CtdbCalc(val totalWords: Long, val npar: Int = 16, val stride: Int = STRIDE) {
    companion object {
        /** CTDB の列の幅(10 セクター = 5880 サンプル = 11760 語) */
        const val STRIDE = 10 * 588 * 2
    }

    val laststride: Int = (stride + totalWords % stride).toInt()
    val stridecount: Int = (totalWords / stride - 2).toInt()

    /** 照合できる長さか(CTDB の列の長さの上限と、オフセットの探索に要る長さ) */
    val usable: Boolean = stridecount >= 4 && stridecount + npar < Gf16.MAX

    /** 列ごとのシンドローム(列 p の x 番目は syn[p·npar + x]) */
    val syn = IntArray(stride * npar)

    /** 頭の 2·stride 語 */
    private val head = IntArray(2 * stride)
    /** 終わりの laststride + 2·stride 語 */
    private val tailLen = laststride + 2 * stride
    private val tail = IntArray(tailLen)
    private val tailStart = totalWords - tailLen

    /** 真ん中(2·stride 〜 終わりから laststride + stride の手前)の CRC */
    private val core = java.util.zip.CRC32()
    private val coreStart = 2L * stride
    private val coreEnd = totalWords - laststride - stride

    /** 受け取った語の数 */
    var words = 0L
        private set
    private var odd = -1

    /** 曲の音(16 bit・2 チャンネル・リトルエンディアン)を順に渡す */
    fun feed(b: ByteArray, off: Int, len: Int) {
        if (!usable) return
        var i = off
        val end = off + len
        // 真ん中の CRC(バイトの範囲でまとめて)
        val byte0 = words * 2 + (if (odd >= 0) 1 else 0)
        val from = maxOf(byte0, coreStart * 2)
        val to = minOf(byte0 + len, coreEnd * 2)
        if (to > from) core.update(b, off + (from - byte0).toInt(), (to - from).toInt())
        if (odd >= 0 && i < end) {
            word(odd or ((b[i].toInt() and 0xFF) shl 8))
            i++
            odd = -1
        }
        while (i + 1 < end) {
            word((b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8))
            i += 2
        }
        if (i < end) odd = b[i].toInt() and 0xFF
    }

    private var col = 0
    private var row = 0L

    private fun word(d: Int) {
        val w = words
        if (w < head.size) head[w.toInt()] = d
        if (w >= tailStart && w < totalWords) tail[(w - tailStart).toInt()] = d
        if (row >= 1 && row <= stridecount) {
            val base = col * npar
            val s = syn
            val exp = Gf16.EXP
            val log = Gf16.LOG
            s[base] = s[base] xor d
            for (x in 1 until npar) {
                val v = s[base + x]
                s[base + x] = (if (v == 0) 0 else exp[log[v] + x]) xor d
            }
        }
        words = w + 1
        if (++col == stride) {
            col = 0
            row++
        }
    }

    /** 全部受け取ったか */
    val complete: Boolean get() = usable && words == totalWords

    private fun at(i: Long): Int = when {
        i < head.size -> head[i.toInt()]
        i >= tailStart -> tail[(i - tailStart).toInt()]
        else -> throw IllegalArgumentException("word $i is not kept")
    }

    /**
     * 基準(データベース)の音が、こちらの音より shift 語ずれているときの、列 q のシンドローム。
     * 基準の語 j = こちらの語 j + shift(|shift| < stride、偶数)
     */
    fun shiftedSyndrome(q: Int, shift: Int, n: Int = npar): IntArray {
        val out = IntArray(n)
        val p = q + shift
        val sc = stridecount
        when {
            p in 0 until stride -> for (x in 0 until n) out[x] = syn[p * npar + x]
            p >= stride -> {
                // 1 行ずれる: 先頭の語を除き、最後に符号の後ろの語を足す
                val c = p - stride
                val first = at(stride.toLong() + c)
                val last = at(stride.toLong() * (sc + 1) + c)
                for (x in 0 until n) {
                    var v = syn[c * npar + x] xor Gf16.mulExp(first, (x.toLong() * (sc - 1) % Gf16.MAX).toInt())
                    v = Gf16.mulExp(v, x)
                    out[x] = v xor last
                }
            }
            else -> {
                // 1 行戻る: 最後の語を除き、先頭に符号の前の語を足す
                val c = p + stride
                val newFirst = at(c.toLong())
                val dropLast = at(stride.toLong() * sc + c)
                for (x in 0 until n) {
                    val v = Gf16.divExp(syn[c * npar + x] xor dropLast, x)
                    out[x] = v xor Gf16.mulExp(newFirst, (x.toLong() * (sc - 1) % Gf16.MAX).toInt())
                }
            }
        }
        return out
    }

    /** 語の範囲 [a, b) の CRC(頭・終わりの、取っておいた語だけ) */
    private fun keptCrc(a: Long, b: Long): Long {
        if (b <= a) return 0L
        val buf = ByteArray(((b - a) * 2).toInt())
        var o = 0
        var i = a
        while (i < b) {
            val v = at(i)
            buf[o++] = v.toByte()
            buf[o++] = (v shr 8).toByte()
            i++
        }
        return Crc32Util.of(buf)
    }

    /** 基準が shift 語ずれているときの、CTDB の CRC(基準の語 [stride, total − laststride) の CRC32) */
    fun crc(shift: Int = 0): Long {
        val a = stride.toLong() + shift
        val b = totalWords - laststride + shift
        val pre = keptCrc(a, coreStart)
        val post = keptCrc(coreEnd, b)
        var c = Crc32Util.combine(pre, core.value, (coreEnd - coreStart) * 2)
        c = Crc32Util.combine(c, post, (b - coreEnd) * 2)
        return c
    }

    /** 照合の結果 */
    class Match(
        /** 基準とのずれ(語) */
        val shift: Int,
        /** 誤りがある(CRC が合わない、または最初の列のシンドロームが合わない) */
        val hasErrors: Boolean,
    )

    /**
     * データベースの最初の列のシンドロームから、ずれを探す。合う(誤りの無い)ずれがあればそれ、
     * 無ければ、最初の列の誤りがいちばん少ないずれ。どれも直せないほど違えば null
     */
    fun findOffset(dbSyn0: IntArray, dbCrc: Long): Match? {
        val n = minOf(npar, dbSyn0.size)
        val tmp = IntArray(n)
        var best: Int? = null
        var bestErr = n / 2
        // 0 から近い順に探す(同じ数のときは、ずれの小さいほうを使う)
        for (k in 0 until stride) {
            val shift = if (k % 2 == 0) k else -(k + 1)
            if (shift % 2 != 0 || shift <= -stride || shift >= stride) continue
            val s1 = shiftedSyndrome(0, shift, n)
            var err = 0
            for (x in 0 until n) {
                tmp[x] = s1[x] xor dbSyn0[x]
                err = err or tmp[x]
            }
            if (err == 0) return Match(shift, crc(shift) != dbCrc)
            val fixes = if (bestErr > 1) CtdbRs.decode(tmp, stridecount, bestErr - 1) else null
            if (fixes != null && fixes.size < bestErr) {
                best = shift
                bestErr = fixes.size
            }
        }
        return best?.let { Match(it, true) }
    }

    /** 修復の計画: 直す語の位置(ディスクの頭からの語の番号)と、xor する値 */
    class Repair(val positions: LongArray, val values: IntArray) {
        val count: Int get() = positions.size
    }

    /**
     * データベースのシンドローム(列 q の x 番目は dbSyn[q·n + x]、n = dbNpar)で直す。
     * 直したあとの CRC がデータベースと合うときだけ返す。直せないときは null
     */
    fun repair(dbSyn: IntArray, dbNpar: Int, shift: Int, dbCrc: Long): Repair? {
        val n = minOf(npar, dbNpar)
        val pos = ArrayList<Long>()
        val vals = ArrayList<Int>()
        val tmp = IntArray(n)
        for (q in 0 until stride) {
            val s1 = shiftedSyndrome(q, shift, n)
            var err = 0
            for (x in 0 until n) {
                tmp[x] = s1[x] xor dbSyn[q * dbNpar + x]
                err = err or tmp[x]
            }
            if (err == 0) continue
            val fixes = CtdbRs.decode(tmp, stridecount) ?: return null
            for (f in fixes) {
                // 基準の語 j = stride·(row+1) + q → こちらの語 j + shift
                val w = stride.toLong() * (f.row + 1) + q + shift
                if (w < 0 || w >= totalWords) return null
                pos.add(w)
                vals.add(f.value)
            }
        }
        // 直したあとの CRC(CRC は xor について線形なので、直す分の寄与を足す)
        val regionStart = stride.toLong() + shift
        val regionEnd = totalWords - laststride + shift
        var c = crc(shift)
        val two = ByteArray(2)
        for (i in pos.indices) {
            val w = pos[i]
            if (w < regionStart || w >= regionEnd) continue
            two[0] = vals[i].toByte()
            two[1] = (vals[i] shr 8).toByte()
            // 生の CRC(初期値・最後の反転なし)を、後ろの長さだけずらす
            val raw = rawCrc(two)
            c = c xor shiftRaw(raw, (regionEnd - w - 1) * 2)
        }
        if (c != dbCrc) return null
        val order = pos.indices.sortedBy { pos[it] }
        return Repair(LongArray(order.size) { pos[order[it]] }, IntArray(order.size) { vals[order[it]] })
    }

    /** 初期値 0・最後の反転なしの CRC32 */
    private fun rawCrc(b: ByteArray): Long {
        var c = 0L
        for (x in b) {
            c = c xor (x.toLong() and 0xFF)
            for (k in 0 until 8) c = if (c and 1L != 0L) (c ushr 1) xor 0xEDB88320L else c ushr 1
        }
        return c
    }

    /** 生の CRC に、0 のバイトを len 個続けたもの */
    private fun shiftRaw(raw: Long, len: Long): Long = Crc32Util.combine(raw, 0L, len)
}
