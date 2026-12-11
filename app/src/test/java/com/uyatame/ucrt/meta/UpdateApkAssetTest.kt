package com.uyatame.ucrt.meta

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** アプリの中で更新するための APK を、リリースの情報から選ぶ */
class UpdateApkAssetTest {
    private val sha = "a".repeat(64)
    private fun rel(tag: String, vararg assets: String) = JSONObject(
        """{"tag_name":"$tag","assets":[${assets.joinToString(",")}]}""",
    )
    private fun asset(name: String, url: String = "https://github.com/x/$name", digest: String? = "sha256:$sha", size: Long = 1234) =
        """{"name":"$name","browser_download_url":"$url","size":$size""" + (digest?.let { ""","digest":"$it"""" } ?: "") + "}"

    @Test fun picksTheMainAndLegacyApks() {
        val j = rel("v0.9.1", asset("UCRT_Legacy_v0.9.1.apk"), asset("UCRT_v0.9.1.apk"), asset("notes.txt"))
        val main = UpdateCheck.apkAsset(j, legacy = false)!!
        assertEquals("UCRT_v0.9.1.apk", main.name)
        assertEquals(1234L, main.size)
        assertEquals(sha, main.sha256)
        assertEquals("UCRT_Legacy_v0.9.1.apk", UpdateCheck.apkAsset(j, legacy = true)!!.name)
    }

    @Test fun oldLegacyOnlyReleaseCountsAsLegacy() {
        val j = rel("legacy-v0.3.0", asset("app-release.apk"))
        assertEquals("app-release.apk", UpdateCheck.apkAsset(j, legacy = true)!!.name)
        assertNull(UpdateCheck.apkAsset(j, legacy = false))
    }

    @Test fun refusesNonHttpsAndKeepsMissingDigestAsNull() {
        assertNull(UpdateCheck.apkAsset(rel("v1.0.0", asset("UCRT_v1.0.0.apk", url = "http://x/UCRT_v1.0.0.apk")), legacy = false))
        assertNull(UpdateCheck.apkAsset(rel("v1.0.0", asset("UCRT_v1.0.0.apk", digest = null)), legacy = false)!!.sha256)
        assertNull(UpdateCheck.apkAsset(rel("v1.0.0", asset("UCRT_v1.0.0.apk", digest = "sha256:xyz")), legacy = false)!!.sha256)
    }
}
