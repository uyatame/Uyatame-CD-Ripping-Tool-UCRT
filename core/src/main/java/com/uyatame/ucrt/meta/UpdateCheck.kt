package com.uyatame.ucrt.meta

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** GitHub で公開されている最新のリリース */
data class ReleaseInfo(
    /** "0.5.1" のような版(先頭の v は除く) */
    val version: String,
    val title: String,
    /** 変更点(リリースの説明文) */
    val notes: String,
    /** リリースのページ(APK と変更点が載っている) */
    val pageUrl: String,
    /** アプリの中で更新するための APK(リリースに置いてあれば) */
    val apk: ApkAsset? = null,
)

/** リリースに置いてある APK */
data class ApkAsset(
    val name: String,
    val url: String,
    /** バイト数 */
    val size: Long,
    /** SHA-256(16 進の小文字)。GitHub が出していなければ null */
    val sha256: String?,
)

/**
 * 新しい版が出ていないかを、GitHub のリリースで確かめる。
 * 送るのはアプリの名前と版だけ(GitHub の API の決まりで User-Agent が必要なため)
 */
object UpdateCheck {
    private const val REPO = "uyatame/Uyatame-CD-Ripping-Tool-UCRT"

    /**
     * リリースを探すリポジトリ(上から順に見て、無ければ次)。アプリの名前を変えたのに合わせてリポジトリの名前も変えるので、
     * 新しい名前と、変える前の名前のどちらでも見つかるようにしておく(GitHub の転送だけに頼らない)
     */
    internal val REPOS = listOf("uyatame/USB-CD-Ripping-Tool-UCRT", REPO)

    /** REPOS を順に見て、最初に読めたもの。fetch はリポジトリの名前から中身(無ければ null)。つながらない・断られたとき(例外)は次を試さない */
    internal fun firstFound(fetch: (String) -> String?): String? = REPOS.firstNotNullOfOrNull(fetch)

    /** GitHub の API を読む。path はリポジトリより後ろ。どの名前でも見つからなければ null */
    @Throws(java.io.IOException::class)
    private fun api(path: String, userAgent: String): String? = firstFound { repo ->
        val c = URL("https://api.github.com/repos/$repo/$path").openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", userAgent)
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.connectTimeout = 10000
        c.readTimeout = 15000
        try {
            if (!found(c.responseCode)) null else c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** 応答の番号: 200 は読める、404 はその名前では見つからない(次の名前を試す)。回数の制限(403・429)や障害なら、次も同じなので例外にする */
    internal fun found(code: Int): Boolean = when (code) {
        200 -> true
        404 -> false
        else -> throw java.io.IOException("GitHub API: HTTP $code")
    }

    /** リリースのページ。名前を変える前から開けるように、今の名前のまま(変えたあとは GitHub が新しい名前へ転送する) */
    const val RELEASES_PAGE = "https://github.com/$REPO/releases/latest"

    /** 最新のリリース。リリースが無ければ null。つながらない・断られたときは例外 */
    fun latest(appVersion: String): ReleaseInfo? {
        val j = JSONObject(api("releases/latest", "UCRT/$appVersion") ?: return null)
        if (j.optBoolean("draft") || j.optBoolean("prerelease")) return null
        val tag = j.optString("tag_name").trim()
        // UCRT Legacy(legacy-v)・FFmpeg などのリリースが「最新」になっていても、本家の版として扱わない
        if (tag.isEmpty() || !(tag.startsWith("v") || tag.startsWith("V"))) return null
        return ReleaseInfo(
            version = tag.removePrefix("v").removePrefix("V"),
            title = j.optString("name").ifBlank { tag },
            notes = j.optString("body").trim(),
            pageUrl = j.optString("html_url").ifBlank { RELEASES_PAGE },
            apk = apkAsset(j, legacy = false),
        )
    }

    /**
     * UCRT Legacy の最新のリリース。v0.9.0 からは、本家と同じリリース(タグ v<版>)に Legacy の APK(名前が UCRT_Legacy_ で始まる)も置く。
     * それより前の Legacy だけのリリース(タグ legacy-v<版>。α版などのプレリリースも含む)も見て、いちばん新しい版を返す。
     * 無ければ null。つながらない・断られたときは例外
     */
    fun latestLegacy(appVersion: String): ReleaseInfo? {
        return pickLegacy(api("releases?per_page=30", "UCRT-Legacy/$appVersion") ?: return null)
    }

    /** リリースの一覧(GitHub の API の JSON)から、UCRT Legacy の最新のリリースを選ぶ(下書きは除く) */
    fun pickLegacy(json: String): ReleaseInfo? {
        val arr = org.json.JSONArray(json)
        var best: ReleaseInfo? = null
        for (k in 0 until arr.length()) {
            val j = arr.optJSONObject(k) ?: continue
            if (j.optBoolean("draft")) continue
            val tag = j.optString("tag_name").trim()
            val version = when {
                tag.startsWith("legacy-v") -> tag.removePrefix("legacy-v")
                // 本家と一緒のリリース: Legacy の APK が置いてあるものだけ(プレリリースは除く)
                (tag.startsWith("v") || tag.startsWith("V")) && !j.optBoolean("prerelease") && hasLegacyApk(j) ->
                    tag.removePrefix("v").removePrefix("V")
                else -> continue
            }
            if (best == null || compare(version, best.version) > 0) {
                best = ReleaseInfo(
                    version = version,
                    title = j.optString("name").ifBlank { tag },
                    notes = j.optString("body").trim(),
                    pageUrl = j.optString("html_url").ifBlank { "https://github.com/$REPO/releases" },
                    apk = apkAsset(j, legacy = true),
                )
            }
        }
        return best
    }

    /**
     * リリース(GitHub の API の JSON)に置いてある APK のうち、本家(UCRT_v….apk)か Legacy(UCRT_Legacy_….apk)のもの。
     * 古い Legacy だけのリリース(legacy-v)の APK は、名前が UCRT_Legacy_ で始まらなくても Legacy として扱う
     */
    fun apkAsset(j: JSONObject, legacy: Boolean): ApkAsset? {
        val assets = j.optJSONArray("assets") ?: return null
        val legacyOnly = j.optString("tag_name").startsWith("legacy-v")
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val n = a.optString("name")
            if (!n.endsWith(".apk", ignoreCase = true)) continue
            val isLegacy = n.startsWith("UCRT_Legacy_", ignoreCase = true) || legacyOnly
            if (isLegacy != legacy) continue
            if (!legacy && !n.startsWith("UCRT_v", ignoreCase = true)) continue
            val url = a.optString("browser_download_url")
            // https 以外のアドレスは使わない
            if (!url.startsWith("https://")) continue
            val digest = a.optString("digest", "")
            val sha = if (digest.startsWith("sha256:")) digest.removePrefix("sha256:").lowercase()
                .takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } } else null
            return ApkAsset(n, url, a.optLong("size", -1L), sha)
        }
        return null
    }

    private fun hasLegacyApk(j: JSONObject): Boolean {
        val assets = j.optJSONArray("assets") ?: return false
        for (i in 0 until assets.length()) {
            val n = assets.optJSONObject(i)?.optString("name").orEmpty()
            if (n.startsWith("UCRT_Legacy_", ignoreCase = true) && n.endsWith(".apk", ignoreCase = true)) return true
        }
        return false
    }

    /**
     * release が、いま使っている版 current より新しいか。
     * テスト用のビルド("0.9.0.test0.10.75")は、リリースした "0.9.0" のあとに作ったもの(次のリリースの前)として扱う。
     * 同じ番号のリリースは新しくない(以前は古いと見なして、テスト版で毎回「更新があります」と出し、入れると前の版に戻っていた)
     */
    fun isNewer(release: String, current: String): Boolean {
        val i = current.indexOf(".test")
        val base = if (i >= 0) current.substring(0, i) else current
        return compare(release, base) > 0
    }

    /** "1.2.3" どうしを数字で比べる(足りない桁は 0) */
    fun compare(a: String, b: String): Int {
        val x = a.split('.', '-').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val y = b.split('.', '-').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        for (k in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(k) { 0 }.compareTo(y.getOrElse(k) { 0 })
            if (d != 0) return d
        }
        return 0
    }
}
