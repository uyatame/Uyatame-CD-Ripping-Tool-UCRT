package com.uyatame.ucrt.network

import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** WebDAV(HTTP / HTTPS)。一覧は PROPFIND、読み込みは Range つきの GET。認証は Basic。HTTPS の証明書はふつうに検証する */
class WebDavFs(private val src: NetSource) : NetFs {
    private val https = src.protocol == NetProtocol.WEBDAVS
    /** サーバー上の、つなぎ先の最初のフォルダ("" か "/a/b") */
    private val base = NetPaths.norm(src.path).let { if (it == "/") "" else it }
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private fun enc(path: String): String =
        path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    private fun url(path: String): String {
        val full = NetPaths.norm(base + NetPaths.norm(path))
        val host = if (src.host.contains(':') && !src.host.startsWith("[")) "[${src.host}]" else src.host
        return (if (https) "https" else "http") + "://" + host + ":" + src.effectivePort + enc(full)
    }

    private fun req(path: String): Request.Builder {
        val b = Request.Builder().url(url(path))
        if (src.user.isNotEmpty()) b.header("Authorization", Credentials.basic(src.user, src.password, Charsets.UTF_8))
        return b
    }

    private fun propfind(path: String, depth: String): List<NetEntry>? {
        val body = PROPFIND_BODY.toRequestBody("application/xml".toMediaType())
        val r = req(path).method("PROPFIND", body).header("Depth", depth).build()
        client.newCall(r).execute().use { resp ->
            if (resp.code == 404) return null
            if (resp.code == 401) throw IOException(com.uyatame.ucrt.S(com.uyatame.ucrt.R.string.net_auth_failed))
            if (resp.code != 207 && !resp.isSuccessful) throw IOException(com.uyatame.ucrt.S(com.uyatame.ucrt.R.string.net_webdav_error, resp.code.toString()))
            val b = resp.body ?: return parseMultistatus("", base)
            // (全体を文字列にせず、読みながら解く。壊れたサーバーの終わらない答えは途中でやめる)
            val limited = object : java.io.FilterReader(b.charStream()) {
                var total = 0L
                override fun read(buf: CharArray, off: Int, len: Int): Int = super.read(buf, off, len).also {
                    if (it > 0) total += it
                    if (total > MAX_LIST) throw IOException(com.uyatame.ucrt.S(com.uyatame.ucrt.R.string.net_webdav_error, "too large"))
                }
            }
            return parseMultistatus(limited, base)
        }
    }

    override fun list(path: String): List<NetEntry> {
        val p = NetPaths.norm(path)
        return (propfind(p, "1") ?: throw IOException(com.uyatame.ucrt.S(com.uyatame.ucrt.R.string.net_not_found_404))).filter { it.path != p }
    }

    override fun stat(path: String): NetEntry? {
        val p = NetPaths.norm(path)
        val e = propfind(p, "0")?.firstOrNull() ?: return null
        return NetEntry(p, NetPaths.nameOf(p), e.isDir, e.size, e.modified)
    }

    override fun open(path: String): NetFile {
        val p = NetPaths.norm(path)
        val size = stat(p)?.size ?: throw IOException(com.uyatame.ucrt.S(com.uyatame.ucrt.R.string.net_not_found))
        val raw = object : NetFile {
            override val size: Long = size
            @Synchronized
            override fun read(pos: Long, buf: ByteArray, off: Int, len: Int): Int {
                if (pos >= size) return -1
                whole?.let { w ->
                    if (wholeAt == pos) return fill(w.body?.byteStream() ?: return -1, buf, off, len).also { if (it > 0) wholeAt += it else dropWhole() }
                    dropWhole()
                }
                val end = minOf(size - 1, pos + len - 1)
                val r = req(p).get().header("Range", "bytes=$pos-$end").build()
                val resp = client.newCall(r).execute()
                var keep = false
                try {
                    if (resp.code == 416) return -1
                    if (!resp.isSuccessful) throw IOException(com.uyatame.ucrt.S(com.uyatame.ucrt.R.string.net_read_error, resp.code.toString()))
                    val ins = resp.body?.byteStream() ?: return -1
                    // Range に対応しないサーバーは 200 で全体を返す。先頭を読み飛ばす
                    if (resp.code == 200 && pos > 0) {
                        var skip = pos
                        while (skip > 0) {
                            val s = ins.skip(skip)
                            // (skip は、まだ続きがあっても 0 を返すことがある)
                            if (s > 0) skip -= s else if (ins.read() < 0) return -1 else skip--
                        }
                    }
                    val n = fill(ins, buf, off, len)
                    if (resp.code == 200 && n > 0) { keep = true; whole = resp; wholeAt = pos + n }
                    return n
                } finally { if (!keep) resp.close() }
            }
            /** Range に対応しないサーバーからの、全体の答え(続きを読むたびに、先頭から取り直さないように、開いたまま使う) */
            private var whole: okhttp3.Response? = null
            private var wholeAt = 0L

            private fun dropWhole() { runCatching { whole?.close() }; whole = null }

            private fun fill(ins: java.io.InputStream, buf: ByteArray, off: Int, len: Int): Int {
                var total = 0
                while (total < len) {
                    val n = try { ins.read(buf, off + total, len - total) } catch (e: IOException) { dropWhole(); throw e }
                    if (n < 0) break
                    total += n
                }
                return if (total == 0) -1 else total
            }

            @Synchronized
            override fun close() = dropWhole()
        }
        return ReadAheadFile(raw)
    }

    override fun close() {
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    companion object {
        /** 一覧の答えの大きさの上限 */
        private const val MAX_LIST = 64L * 1024 * 1024
        private const val PROPFIND_BODY = "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>"

        /** PROPFIND の応答(multistatus)を読む。href(サーバー上の絶対パス)から base を除いたものを path にする */
        fun parseMultistatus(xml: String, base: String): List<NetEntry> = parseMultistatus(java.io.StringReader(xml), base)

        private fun parseMultistatus(xml: java.io.Reader, base: String): List<NetEntry> {
            val out = ArrayList<NetEntry>()
            val p = android.util.Xml.newPullParser()
            p.setInput(xml)
            var href = ""; var isDir = false; var len = 0L; var mod = 0L
            var inResp = false
            var ev = p.eventType
            while (ev != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (ev == org.xmlpull.v1.XmlPullParser.START_TAG) {
                    when (p.name.lowercase()) {
                        "response" -> { inResp = true; href = ""; isDir = false; len = 0; mod = 0 }
                        "href" -> if (inResp) href = p.nextText()
                        "collection" -> isDir = true
                        "getcontentlength" -> len = p.nextText().trim().toLongOrNull() ?: 0L
                        "getlastmodified" -> mod = parseDate(p.nextText().trim())
                    }
                } else if (ev == org.xmlpull.v1.XmlPullParser.END_TAG && p.name.lowercase() == "response" && inResp) {
                    inResp = false
                    // href は "/dav/a%20b/" か "http://host/dav/a%20b/"
                    var path = if (href.contains("://")) "/" + href.substringAfter("://").substringAfter('/', "") else href
                    path = runCatching { URLDecoder.decode(path.replace("+", "%2B"), "UTF-8") }.getOrDefault(path)
                    path = NetPaths.norm(path)
                    if (base.isNotEmpty() && (path == base || path.startsWith("$base/"))) path = NetPaths.norm(path.removePrefix(base))
                    out.add(NetEntry(path, NetPaths.nameOf(path), isDir, len, mod))
                }
                ev = p.next()
            }
            return out
        }

        private fun parseDate(s: String): Long = runCatching {
            java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US).parse(s)?.time ?: 0L
        }.getOrDefault(0L)
    }
}
