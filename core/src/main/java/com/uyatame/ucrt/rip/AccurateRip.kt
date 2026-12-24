package com.uyatame.ucrt.rip

import com.uyatame.ucrt.usb.TocTrack
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * AccurateRip(世界中の取り込み結果を集めたデータベース)で、取り込んだ曲が正しく読めたかを確かめる。
 *
 * - ディスクの ID(id1・id2・CDDB の ID)は、トラックの位置とリードアウトから計算する
 * - 曲ごとのチェックサム(v1・v2)は、取り込んだ音(オフセット補正後の 16bit ステレオ)から計算する
 *   (ディスクの最初の曲の頭 5 セクター弱と、最後の曲の終わり 5 セクターは、ドライブによって読めないことがあるので数えない)
 * - データベースの返事(dBAR)には、プレスごとに、曲ごとの「チェックサム」と「同じ結果を送った人数(信頼度)」が入っている
 *
 * Android の部品に頼らない(Legacy と PC 上の単体テストでも使えるように)。
 */
object AccurateRip {
    /** ディスクの ID。audioCount は音楽トラックの数 */
    class DiscId(val id1: Long, val id2: Long, val cddb: Long, val audioCount: Int) {
        /** データベースの場所(http://www.accuraterip.com/accuraterip/ からの相対) */
        val path: String
            get() {
                val h = hex8(id1)
                return "${h[7]}/${h[6]}/${h[5]}/dBAR-" + String.format(java.util.Locale.ROOT, "%03d", audioCount) +
                    "-$h-${hex8(id2)}-${hex8(cddb)}.bin"
            }

        override fun toString(): String = "${hex8(id1)}-${hex8(id2)}-${hex8(cddb)}"
    }

    /** データベースの 1 件(1 つのプレス)。曲の並びは音楽トラックの順 */
    class Entry(val trackCount: Int, val crcs: LongArray, val confidences: IntArray)

    /** 1 曲の照合結果。matched が false なら、confidence は一致しなかったときの参考(データベースの最大の信頼度) */
    class Match(val matched: Boolean, val version: Int, val confidence: Int, val totalConfidence: Int)

    const val BASE_URL = "http://www.accuraterip.com/accuraterip/"
    const val DRIVE_OFFSETS_URL = "https://www.accuraterip.com/accuraterip/DriveOffsets.bin"

    fun hex8(v: Long): String = String.format(java.util.Locale.ROOT, "%08x", v and 0xFFFFFFFFL)

    /** CD の数字の和(CDDB の ID の計算に使う) */
    private fun digitSum(n0: Int): Int {
        var n = n0
        var s = 0
        while (n > 0) { s += n % 10; n /= 10 }
        return s
    }

    /**
     * ディスクの ID を計算する。
     * @param tracks TOC のトラック(データトラックも含む)。エンハンスド CD の音楽トラックの終わりはデータトラックの手前
     * @param leadOut 本当のリードアウトの LBA
     * @param byPosition true なら、id2 の掛け算に音楽トラックの並び順(1, 2, …)を使う(データトラックが先頭にある CD 向けの別の数え方)。
     *   false ならトラック番号を使う。音楽だけの CD ではどちらも同じ
     */
    fun discId(tracks: List<TocTrack>, leadOut: Int, byPosition: Boolean = false): DiscId? {
        val audio = tracks.filter { it.isAudio }
        if (audio.isEmpty() || tracks.isEmpty()) return null
        var id1 = 0L
        var id2 = 0L
        audio.forEachIndexed { i, t ->
            val off = t.startLba.toLong()
            val mul = if (byPosition) (i + 1).toLong() else t.number.toLong()
            id1 += off
            id2 += maxOf(off, 1L) * mul
        }
        id1 += leadOut.toLong()
        id2 += maxOf(leadOut.toLong(), 1L) * (audio.size + 1)
        return DiscId(id1 and 0xFFFFFFFFL, id2 and 0xFFFFFFFFL, cddbId(tracks, leadOut), audio.size)
    }

    /** CDDB(freedb)のディスク ID。データトラックも数える */
    fun cddbId(tracks: List<TocTrack>, leadOut: Int): Long {
        var n = 0
        for (t in tracks) n += digitSum(t.startLba / 75 + 2)
        val len = leadOut / 75 - tracks.first().startLba / 75
        return (((n % 255).toLong() shl 24) or (len.toLong() shl 8) or tracks.size.toLong()) and 0xFFFFFFFFL
    }

    /** データベースの返事(dBAR)を読む。形が崩れていたら、読めたところまで */
    fun parse(b: ByteArray): List<Entry> {
        val out = ArrayList<Entry>()
        var p = 0
        while (p + 13 <= b.size) {
            val n = b[p].toInt() and 0xFF
            if (n == 0 || p + 13 + n * 9 > b.size) break
            p += 13
            val crcs = LongArray(n)
            val conf = IntArray(n)
            for (i in 0 until n) {
                conf[i] = b[p].toInt() and 0xFF
                crcs[i] = le32(b, p + 1)
                p += 9
            }
            out.add(Entry(n, crcs, conf))
        }
        return out
    }

    private fun le32(b: ByteArray, o: Int): Long =
        ((b[o].toLong() and 0xFF) or ((b[o + 1].toLong() and 0xFF) shl 8) or
            ((b[o + 2].toLong() and 0xFF) shl 16) or ((b[o + 3].toLong() and 0xFF) shl 24))

    /**
     * 1 曲を照合する。
     * @param index 音楽トラックの中での並び(0 から)
     */
    fun match(entries: List<Entry>, index: Int, v1: Long, v2: Long): Match {
        var best: Match? = null
        var total = 0
        var maxConf = 0
        for (e in entries) {
            if (index >= e.trackCount) continue
            val c = e.confidences[index]
            total += c
            if (c > maxConf) maxConf = c
            val ver = when (e.crcs[index]) { v2 -> 2; v1 -> 1; else -> 0 }
            if (ver != 0 && (best == null || c > best.confidence)) best = Match(true, ver, c, 0)
        }
        return if (best != null) Match(true, best.version, best.confidence, total) else Match(false, 0, maxConf, total)
    }

    /**
     * データベースから取る。見つからない(404)ときは空の一覧、つながらないときは IOException。
     * データトラックが先頭にある CD では、2 通りの数え方を試す
     */
    fun fetch(tracks: List<TocTrack>, leadOut: Int, userAgent: String): Pair<DiscId, List<Entry>>? {
        val first = discId(tracks, leadOut) ?: return null
        val found = download(BASE_URL + first.path, userAgent)
        if (found != null) return first to parse(found)
        val alt = discId(tracks, leadOut, byPosition = true)
        if (alt != null && alt.path != first.path) {
            val f2 = download(BASE_URL + alt.path, userAgent)
            if (f2 != null) return alt to parse(f2)
        }
        return first to emptyList()
    }

    /** 404 は null */
    fun download(url: String, userAgent: String): ByteArray? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", userAgent)
        c.connectTimeout = 10000
        c.readTimeout = 20000
        try {
            val code = c.responseCode
            if (code == 404) return null
            if (code !in 200..299) throw IOException("HTTP $code")
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    /**
     * ドライブの読み取りオフセットの一覧(DriveOffsets.bin)から、このドライブの値を探す。
     * 1 件は 69 バイト(オフセット 2 バイト・名前 33 バイト・そのほか 34 バイト)。名前は「メーカー - 型番」
     * @return サンプル数。見つからなければ null
     */
    fun findDriveOffset(table: ByteArray, vendor: String, product: String): Int? {
        val want = normName("$vendor - $product")
        val wantProduct = normName(product)
        var p = 0
        var byProduct: Int? = null
        var productHits = 0
        while (p + 69 <= table.size) {
            val off = ((table[p].toInt() and 0xFF) or (table[p + 1].toInt() shl 8)).toShort().toInt()
            var len = 33
            while (len > 0 && table[p + 2 + len - 1].toInt() == 0) len--
            val name = String(table, p + 2, len, Charsets.US_ASCII)
            if (normName(name) == want) return off
            // メーカー名の書き方が違うときのために、型番だけが一致するものも覚えておく(1 件だけのときに使う)
            if (wantProduct.length >= 4 && normName(name.substringAfter(" - ", "")) == wantProduct) {
                productHits++
                byProduct = off
            }
            p += 69
        }
        return if (productHits == 1) byProduct else null
    }

    private fun normName(s: String): String = s.trim().replace(Regex("\\s+"), " ").uppercase(java.util.Locale.ROOT)

    /**
     * 1 曲のチェックサム(v1・v2)を、取り込みながら計算する。
     * @param frames 曲の長さ(フレーム = 4 バイト)
     * @param first ディスクの最初の音楽トラック
     * @param last ディスクの最後の音楽トラック
     */
    class Checksum(private val frames: Long, first: Boolean, last: Boolean) {
        private val from = if (first) 2940L else 0L
        private val to = if (last) frames - 2940L else frames
        private var pos = 1L
        private var v1 = 0L
        private var v2 = 0L
        private var carry = 0
        private val part = ByteArray(4)

        fun update(b: ByteArray, off: Int, len: Int) {
            var i = off
            val end = off + len
            // 前の書き込みで残った半端なバイト
            while (carry in 1..3 && i < end) {
                part[carry++] = b[i++]
                if (carry == 4) { add(le32(part, 0)); carry = 0 }
            }
            while (i + 4 <= end) {
                add(le32(b, i))
                i += 4
            }
            while (i < end) part[carry++] = b[i++]
        }

        private fun add(v: Long) {
            if (pos in from..to) {
                val m = v * pos
                v1 = (v1 + m) and 0xFFFFFFFFL
                // v2: 64 bit の積の上位と下位を足す
                val prod = v * pos
                v2 = (v2 + (prod and 0xFFFFFFFFL) + ((prod ushr 32) and 0xFFFFFFFFL)) and 0xFFFFFFFFL
            }
            pos++
        }

        val v1Sum: Long get() = v1
        val v2Sum: Long get() = v2
    }
}

/**
 * 書き出し先(inner)へ渡す音から、AccurateRip のチェックサム・CRC32・いちばん大きい音を同時に求める。
 * @param frames 曲の長さ(フレーム)。first・last はディスクの最初・最後の音楽トラックか
 */
class VerifySink(private val inner: AudioSink, frames: Long, first: Boolean, last: Boolean) : AudioSink {
    val ar = AccurateRip.Checksum(frames, first, last)
    private val crc = java.util.zip.CRC32()
    private var peakAbs = 0
    private var odd = -1

    override fun write(buf: ByteArray, off: Int, len: Int) {
        ar.update(buf, off, len)
        crc.update(buf, off, len)
        var i = off
        val end = off + len
        // 16 bit のリトルエンディアン(書き込みの切れ目が奇数バイトでも合うように)
        if (odd >= 0 && i < end) { peak((odd or (buf[i].toInt() shl 8)).toShort().toInt()); i++; odd = -1 }
        while (i + 1 < end) {
            peak(((buf[i].toInt() and 0xFF) or (buf[i + 1].toInt() shl 8)).toShort().toInt())
            i += 2
        }
        if (i < end) odd = buf[i].toInt() and 0xFF
        inner.write(buf, off, len)
    }

    private fun peak(v: Int) {
        val a = if (v < 0) -v else v
        if (a > peakAbs) peakAbs = a
    }

    val crc32: Long get() = crc.value
    val peak: Double get() = minOf(peakAbs, 32767) / 32767.0

    override fun finish() = inner.finish()
    override fun abort() = inner.abort()
}
