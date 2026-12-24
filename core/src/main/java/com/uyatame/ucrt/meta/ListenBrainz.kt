package com.uyatame.ucrt.meta

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * ListenBrainz(https://listenbrainz.org。MetaBrainz が運営する、聴いた曲の記録のサービス)へ、聴いた曲を送る(スクロブル)。
 * 送るのに要るのは、ユーザーが ListenBrainz の設定の画面でコピーする「ユーザートークン」だけ(アプリの秘密の鍵は要らない)
 */
object ListenBrainz {
    private const val BASE = "https://api.listenbrainz.org/1"

    /** 送る 1 曲。listenedAt は聴き始めた時刻(UNIX 秒) */
    class Listen(
        val track: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
        val listenedAt: Long,
    ) {
        fun toJson(withTime: Boolean): JSONObject {
            val info = JSONObject()
                .put("media_player", "UCRT")
                .put("submission_client", "UCRT")
                .put("submission_client_version", MusicBrainz.version)
            if (durationMs > 0) info.put("duration_ms", durationMs)
            val meta = JSONObject()
                .put("artist_name", artist)
                .put("track_name", track)
                .put("additional_info", info)
            if (album.isNotBlank()) meta.put("release_name", album)
            val o = JSONObject().put("track_metadata", meta)
            if (withTime) o.put("listened_at", listenedAt)
            return o
        }

        companion object {
            fun fromJson(o: JSONObject): Listen? {
                val m = o.optJSONObject("track_metadata") ?: return null
                val info = m.optJSONObject("additional_info")
                return Listen(
                    m.optString("track_name"), m.optString("artist_name"), m.optString("release_name", ""),
                    info?.optLong("duration_ms", 0L) ?: 0L, o.optLong("listened_at", 0L),
                ).takeIf { it.track.isNotBlank() && it.artist.isNotBlank() && it.listenedAt > 0 }
            }
        }
    }

    /** 送る中身(JSON)。type は single(聴き終えた 1 曲)/ import(まとめて)/ playing_now(今聴いている曲) */
    fun body(type: String, listens: List<Listen>): String {
        val arr = JSONArray()
        for (l in listens) arr.put(l.toJson(withTime = type != "playing_now"))
        return JSONObject().put("listen_type", type).put("payload", arr).toString()
    }

    private fun ua() = "UCRT/${MusicBrainz.version} (${MusicBrainz.PROJECT_URL})"

    private fun open(path: String, token: String, method: String): HttpURLConnection =
        (URL("$BASE$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("User-Agent", ua())
            setRequestProperty("Authorization", "Token ${token.trim()}")
        }

    /** トークンが使えるか確かめる。使えればユーザー名、使えなければ null(つながらなければ IOException) */
    fun validate(token: String): String? {
        val c = open("/validate-token", token, "GET")
        try {
            val code = c.responseCode
            if (code == 401) return null
            if (code != 200) throw IOException("HTTP $code")
            val o = JSONObject(c.inputStream.use { String(it.readBytes(), Charsets.UTF_8) })
            return if (o.optBoolean("valid")) o.optString("user_name").ifEmpty { "?" } else null
        } finally {
            c.disconnect()
        }
    }

    /** 送った結果 */
    enum class Result { OK, BAD_TOKEN, REJECTED, NETWORK }

    /** 送る。つながらない・サーバーの不調は NETWORK(あとで送り直す)、トークンが違うのは BAD_TOKEN、中身が受け付けられないのは REJECTED */
    fun submit(token: String, type: String, listens: List<Listen>): Result {
        if (listens.isEmpty()) return Result.OK
        return try {
            val c = open("/submit-listens", token, "POST")
            try {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.outputStream.use { it.write(body(type, listens).toByteArray(Charsets.UTF_8)) }
                when (val code = c.responseCode) {
                    200 -> Result.OK
                    401 -> Result.BAD_TOKEN
                    400 -> Result.REJECTED
                    else -> if (code == 429 || code >= 500) Result.NETWORK else Result.REJECTED
                }
            } finally {
                c.disconnect()
            }
        } catch (e: IOException) {
            Result.NETWORK
        }
    }
}

/**
 * 1 曲をどれだけ聴いたかを数え、記録してよい長さに達したかを決める(ListenBrainz・Last.fm と同じ決まり:
 * 30 秒以上の曲を、長さの半分か 4 分の、短い方まで聴いたら 1 回)。止めている間・早送りした分は数えない
 */
class ListenTracker {
    private var id = Long.MIN_VALUE
    private var playedMs = 0L
    private var done = false
    /** 聴き始めた時刻(UNIX ミリ秒) */
    var startedAt = 0L
        private set

    /** 曲が変わったら true(「今聴いている曲」を送る合図) */
    fun onTrack(trackId: Long, nowMs: Long): Boolean {
        if (trackId == id) return false
        id = trackId
        playedMs = 0L
        done = false
        startedAt = nowMs
        return true
    }

    private var lastPos = 0L

    /** 再生の位置を知らせる。記録し終えた曲が頭に戻ったら(1 曲リピートなど)、次の onTrack で数え直す。戻ったら true */
    fun onPosition(ms: Long): Boolean {
        val back = done && ms < 10_000 && ms + 10_000 < lastPos
        lastPos = ms
        if (back) id = Long.MIN_VALUE
        return back
    }

    /** 再生している間、dtMs ずつ足す。記録してよい長さに初めて達したら true */
    fun add(dtMs: Long, durationMs: Long): Boolean {
        if (done || dtMs <= 0) return false
        playedMs += dtMs
        if (!eligible(durationMs)) return false
        if (playedMs >= threshold(durationMs)) {
            done = true
            return true
        }
        return false
    }

    companion object {
        fun eligible(durationMs: Long) = durationMs <= 0 || durationMs >= 30_000
        /** 記録してよい長さ(長さが分からない曲(ライブなど)は 4 分) */
        fun threshold(durationMs: Long): Long = if (durationMs <= 0) 240_000 else minOf(durationMs / 2, 240_000)
    }
}
