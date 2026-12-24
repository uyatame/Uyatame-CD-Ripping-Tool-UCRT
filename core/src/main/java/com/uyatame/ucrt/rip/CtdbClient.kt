package com.uyatame.ucrt.rip

import com.uyatame.ucrt.usb.TocTrack
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * CUETools DB(db.cuetools.net)とのやり取り。ディスクの TOC で照合の値を取り、修復の値(シンドローム)を取る。
 * 送るのは TOC だけ(このアプリから取り込みの結果を登録することはしない)
 */
object CtdbClient {
    const val BASE = "http://db.cuetools.net"

    /** データベースの 1 件(同じディスクの、ある取り込み・プレス) */
    class Entry(
        val id: Long,
        val crc: Long,
        val confidence: Int,
        val npar: Int,
        /** 列の幅(語) */
        val stride: Int,
        /** 修復の値の場所(空なら修復できない) */
        val parityUrl: String,
        /** 最初の列のシンドローム */
        val syn0: IntArray,
        val toc: String,
        /** 曲ごとの CRC(無ければ空) */
        val trackCrcs: List<Long>,
    )

    /** TOC の文字列(トラックの開始セクター、データトラックは頭に -。最後にリードアウト) */
    fun tocString(tracks: List<TocTrack>, leadOut: Int): String =
        tracks.joinToString(":") { (if (it.isAudio) "" else "-") + it.startLba } + ":" + leadOut

    /** TOC の文字列から、音楽の部分の長さ(セクター)。データトラックの手前は 11400 セクター引く */
    fun audioSpan(toc: String): Int? {
        val parts = toc.split(':')
        if (parts.size < 2) return null
        val starts = parts.dropLast(1).map { (it.removePrefix("-").toIntOrNull() ?: return null) to !it.startsWith("-") }
        val leadOut = parts.last().toIntOrNull() ?: return null
        val firstAudio = starts.indexOfFirst { it.second }
        if (firstAudio < 0) return null
        var lastAudio = firstAudio
        while (lastAudio + 1 < starts.size && starts[lastAudio + 1].second) lastAudio++
        val end = if (lastAudio + 1 < starts.size) starts[lastAudio + 1].first - 11400 else leadOut
        return end - starts[firstAudio].first
    }

    /** 照合の一覧を取る。見つからなければ空、つながらなければ IOException */
    fun lookup(toc: String, userAgent: String): List<Entry> {
        val url = "$BASE/lookup2.php?version=3&ctdb=1&fuzzy=1&metadata=none&toc=" + java.net.URLEncoder.encode(toc, "UTF-8")
        val xml = get(url, userAgent, null)?.toString(Charsets.UTF_8) ?: return emptyList()
        return parse(xml)
    }

    /** 応答(XML)から一覧を読む(entry の属性だけを使う) */
    fun parse(xml: String): List<Entry> {
        val out = ArrayList<Entry>()
        for (m in Regex("<entry\\s([^>]*?)/?>").findAll(xml)) {
            val a = HashMap<String, String>()
            for (p in Regex("(\\w+)=\"([^\"]*)\"").findAll(m.groupValues[1])) a[p.groupValues[1]] = unescape(p.groupValues[2])
            runCatching {
                val npar = a["npar"]?.toIntOrNull() ?: 8
                val syn0 = a["syndrome"]?.let { synFromBytes(b64(it), minOf(npar, 16)) }
                    ?: a["parity"]?.let { synFromParity(b64(it)) }
                    ?: return@runCatching
                out.add(
                    Entry(
                        a["id"]?.toLongOrNull() ?: 0L,
                        java.lang.Long.parseLong(a["crc32"] ?: return@runCatching, 16),
                        a["confidence"]?.toIntOrNull() ?: 0,
                        npar,
                        (a["stride"]?.toIntOrNull() ?: return@runCatching) * 2,
                        a["hasparity"].orEmpty(),
                        syn0,
                        a["toc"] ?: return@runCatching,
                        a["trackcrcs"]?.split(' ')?.mapNotNull { s -> s.toLongOrNull(16) }.orEmpty(),
                    ),
                )
            }
        }
        return out
    }

    /** Base64 を読む(Android 4.0 と PC の単体テストの両方で動くように、自前で) */
    fun b64(s: String): ByteArray {
        val out = java.io.ByteArrayOutputStream(s.length * 3 / 4)
        var acc = 0
        var bits = 0
        for (ch in s) {
            val v = when (ch) {
                in 'A'..'Z' -> ch - 'A'
                in 'a'..'z' -> ch - 'a' + 26
                in '0'..'9' -> ch - '0' + 52
                '+', '-' -> 62
                '/', '_' -> 63
                else -> continue
            }
            acc = (acc shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((acc shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }

    private fun unescape(s: String) = s.replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

    /** シンドロームのバイト列(npar 個、リトルエンディアン)から */
    private fun synFromBytes(b: ByteArray, n: Int): IntArray =
        IntArray(minOf(n, b.size / 2)) { (b[it * 2].toInt() and 0xFF) or ((b[it * 2 + 1].toInt() and 0xFF) shl 8) }

    /** 古い形式(最初の列のパリティ 8 語)から、シンドロームを求める: S_x = Σ par_j·α^(−(j+1)·x) */
    private fun synFromParity(b: ByteArray): IntArray {
        val par = IntArray(b.size / 2) { (b[it * 2].toInt() and 0xFF) or ((b[it * 2 + 1].toInt() and 0xFF) shl 8) }
        return IntArray(par.size) { x ->
            var s = 0
            for (j in par.indices) if (par[j] != 0) s = s xor Gf16.divExp(par[j], ((j + 1).toLong() * x % Gf16.MAX).toInt())
            s
        }
    }

    /**
     * 修復の値(全部の列のシンドローム)を npar 個分取る。列 q の x 番目は戻り値の [q·npar + x]。
     * 最初の列が照合の値と合わなければ null
     */
    fun fetchSyndromes(e: Entry, npar: Int, userAgent: String): IntArray? {
        if (e.parityUrl.isEmpty()) return null
        val n = minOf(npar, e.npar)
        if (n <= 0 || e.stride <= 0 || n.toLong() * e.stride * 2 > 64L * 1024 * 1024) return null
        val need = n * e.stride * 2
        val url = if (e.parityUrl.startsWith("/")) BASE + e.parityUrl else e.parityUrl
        val b = get(url, userAgent, "bytes=0-${need - 1}") ?: return null
        if (b.size < need) return null
        // 並びは x ごとに全部の列(x 番目の値が stride 語続く)
        val out = IntArray(e.stride * n)
        for (x in 0 until n) for (q in 0 until e.stride) {
            val o = (q + x * e.stride) * 2
            out[q * n + x] = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
        }
        for (x in 0 until minOf(n, e.syn0.size)) if (out[x] != e.syn0[x]) return null
        return out
    }

    /** 取る(404 は null)。range を付けたときは、206 でも 200 でもよい */
    private fun get(url: String, userAgent: String, range: String?): ByteArray? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", userAgent)
        if (range != null) c.setRequestProperty("Range", range)
        c.connectTimeout = 10000
        c.readTimeout = 30000
        try {
            val code = c.responseCode
            if (code == 404) return null
            if (code !in 200..299) throw IOException("HTTP $code")
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }
}
