package com.uyatame.ucrt.update

import android.annotation.TargetApi
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.uyatame.ucrt.R
import com.uyatame.ucrt.S
import java.io.File

/** Android 5.0 から: PackageInstaller で入れる(このあと Android の確認の画面が出る) */
@TargetApi(21)
internal object ApkInstall21 {
    @TargetApi(26)
    fun canRequest(ctx: Context): Boolean = ctx.packageManager.canRequestPackageInstalls()

    fun install(ctx: Context, f: File, receiver: Class<*>) {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(ctx.packageName)
        params.setSize(f.length())
        val id = pi.createSession(params)
        val session = pi.openSession(id)
        var committed = false
        try {
            f.inputStream().use { inp ->
                session.openWrite("base.apk", 0, f.length()).use { out ->
                    inp.copyTo(out, 64 * 1024)
                    session.fsync(out)
                }
            }
            // 結果(確認の画面を出す・終わった)を受け取る。Android 12 からは、システムが中身を書き足せるように「変えられる」にする
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val p = PendingIntent.getBroadcast(ctx, id, Intent(ctx, receiver), flags)
            session.commit(p.intentSender)
            committed = true
        } finally {
            if (!committed) runCatching { session.abandon() }
            session.close()
        }
    }

    /** インストーラーからの知らせ: 確認の画面を出す・結果を知らせる */
    @Suppress("DEPRECATION")
    fun onResult(ctx: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                confirm?.let { runCatching { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            }
            PackageInstaller.STATUS_SUCCESS -> ApkUpdate.cleanup(ctx)
            PackageInstaller.STATUS_FAILURE_ABORTED -> {}
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                android.widget.Toast.makeText(ctx, S(R.string.update_install_failed, msg), android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
}

/** インストーラーからの知らせを受ける口(本家・Legacy のマニフェストに書く。外のアプリからは受けない) */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT >= 21) ApkInstall21.onResult(ctx, intent)
    }
}
