package com.uyatame.ucrt.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.uyatame.ucrt.R
import com.uyatame.ucrt.meta.ApkAsset
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * アプリの中での更新(本家と UCRT Legacy で共通): リリースの APK をダウンロードし、確かめてからインストーラーに渡す。
 * 確かめること: 大きさ・SHA-256(リリースの情報と同じか)、パッケージ名が同じか、版が新しいか、署名の証明書が今のアプリと同じか。
 * どれかが違えば入れずに消す。最後は Android の確認の画面で更新してもらう(アプリだけでは入れられない)。
 * Android 4.0 から動くように、新しい Android だけの部品は別のファイル(ApkInstall21・ApkSign28)に分けてある
 */
object ApkUpdate {
    /** 確かめたときに見つかった問題(reason は画面に出す文言) */
    class Rejected(val reason: Int) : Exception()

    private fun dir(ctx: Context) = File(ctx.cacheDir, "updates")

    /** 前にダウンロードした APK を消す(起動したとき・入れ終わったとき) */
    fun cleanup(ctx: Context) {
        runCatching { dir(ctx).deleteRecursively() }
        // Android 4.x で入れるために置いた分(Legacy)
        runCatching { File(ctx.filesDir, OLD_NAME).delete() }
    }

    /** Android 4.x で、インストーラーに読ませるために置くファイルの名前 */
    const val OLD_NAME = "update.apk"

    /** モバイル通信など、使った量で料金がかかるつながり方か(分からなければ false) */
    fun metered(ctx: Context): Boolean = Build.VERSION.SDK_INT >= 16 && runCatching {
        (ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).isActiveNetworkMetered
    }.getOrDefault(false)

    /**
     * APK をダウンロードする(途中で切れていれば続きから)。大きさと SHA-256 を確かめて、ファイルを返す。
     * progress は 0〜1(ダウンロードのスレッドから呼ぶ)。cancelled が true になったら止める(CancellationException)
     */
    fun download(ctx: Context, a: ApkAsset, userAgent: String, progress: (Float) -> Unit, cancelled: () -> Boolean): File {
        val d = dir(ctx).apply { mkdirs() }
        // (名前にフォルダの区切りが入っていても、保存先の外へ出ないように)
        val safe = File(a.name.replace('\\', '/')).name.takeIf { it.isNotEmpty() && it != "." && it != ".." } ?: "update.apk"
        val part = File(d, safe + ".part")
        val done = File(d, safe)
        if (done.isFile && done.length() == a.size) {
            checkSha(done, a)
            return done
        }
        var have = if (part.isFile) part.length() else 0L
        if (a.size in 1..have) { part.delete(); have = 0L }
        val c = URL(a.url).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = true
        c.connectTimeout = 15000
        c.readTimeout = 30000
        c.setRequestProperty("User-Agent", userAgent)
        if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
        try {
            val code = c.responseCode
            // 途中までのファイルが合わない: 消して、次は最初から取り直す(消さないと、何度やっても同じ所で失敗する)
            if (code == 416) part.delete()
            if (code != 200 && code != 206) throw IOException("HTTP $code")
            val append = code == 206 && have > 0
            if (!append) have = 0L
            val total = if (a.size > 0) a.size else have + c.contentLength.coerceAtLeast(0)
            FileOutputStream(part, append).use { out ->
                c.inputStream.use { inp ->
                    val buf = ByteArray(64 * 1024)
                    var got = have
                    var last = 0L
                    while (true) {
                        if (cancelled()) throw java.util.concurrent.CancellationException()
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        got += n
                        if (total > 0 && got - last > 256 * 1024) {
                            last = got
                            progress((got.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
            }
        } finally {
            c.disconnect()
        }
        if (a.size > 0 && part.length() != a.size) {
            part.delete()
            throw Rejected(R.string.update_bad_size)
        }
        done.delete()
        if (!part.renameTo(done)) throw IOException("rename")
        checkSha(done, a)
        progress(1f)
        return done
    }

    private fun checkSha(f: File, a: ApkAsset) {
        val want = a.sha256 ?: return
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { inp ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = inp.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        val got = md.digest().joinToString("") { "%02x".format(it) }
        if (got != want) {
            f.delete()
            throw Rejected(R.string.update_bad_hash)
        }
    }

    /**
     * APK が、このアプリの新しい版で、同じ署名か確かめる(違えば消して例外)。
     * 古い Android では APK の署名を読めないことがある。そのときは Android のインストーラーに任せる
     * (インストーラーは、署名の違う APK での更新を必ず断る)
     */
    @Suppress("DEPRECATION")
    fun verify(ctx: Context, f: File) {
        val pm = ctx.packageManager
        fun reject(reason: Int): Nothing {
            f.delete()
            throw Rejected(reason)
        }
        val apk = (if (Build.VERSION.SDK_INT >= 28) ApkSign28.archive(pm, f) else pm.getPackageArchiveInfo(f.path, PackageManager.GET_SIGNATURES))
            ?: reject(R.string.update_bad_apk)
        if (apk.packageName != ctx.packageName) reject(R.string.update_bad_package)
        val mine = pm.getPackageInfo(ctx.packageName, 0)
        if (versionCode(apk) <= versionCode(mine)) reject(R.string.update_not_newer)
        val same: Boolean? = if (Build.VERSION.SDK_INT >= 28) {
            ApkSign28.sameSigner(pm, ctx.packageName, apk)
        } else {
            val certs = apk.signatures.orEmpty().map { it.toByteArray() }
            if (certs.isEmpty()) null else {
                val installed = pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES).signatures.orEmpty().map { it.toByteArray() }
                certs.size == installed.size && certs.all { c -> installed.any { it.contentEquals(c) } }
            }
        }
        if (same == false) reject(R.string.update_bad_signature)
    }

    @Suppress("DEPRECATION")
    private fun versionCode(p: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) ApkSign28.versionCode(p) else p.versionCode.toLong()

    /** このアプリが、ほかのアプリ(更新の APK)を入れてよいと許可されているか(Android 8.0 から。それより前は聞かない) */
    fun canInstall(ctx: Context): Boolean = Build.VERSION.SDK_INT < 26 || ApkInstall21.canRequest(ctx)

    /** 「不明なアプリのインストール」の許可の画面(Android 8.0 から) */
    fun permissionIntent(ctx: Context): Intent =
        Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES", Uri.parse("package:" + ctx.packageName))

    /**
     * インストーラーに渡す。Android 5.0 からは PackageInstaller(結果は UpdateInstallReceiver へ)。
     * それより前は、ほかのアプリも読める場所に置いて、インストールの画面を開く
     */
    @Suppress("DEPRECATION")
    fun install(ctx: Context, f: File, receiver: Class<*>, startActivity: (Intent) -> Unit) {
        if (Build.VERSION.SDK_INT >= 21) {
            ApkInstall21.install(ctx, f, receiver)
            return
        }
        // Android 4.x: インストーラー(別のアプリ)が読めるように、アプリのファイルの場所に「だれでも読める」で置く(Android 7.0 からは使えない置き方)
        val name = OLD_NAME
        ctx.openFileOutput(name, Context.MODE_WORLD_READABLE).use { out -> f.inputStream().use { it.copyTo(out, 64 * 1024) } }
        f.delete()
        val target = File(ctx.filesDir, name)
        startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(Uri.fromFile(target), "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
