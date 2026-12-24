package com.uyatame.ucrt

import android.content.Context
import android.content.Intent
import com.uyatame.ucrt.meta.ApkAsset
import com.uyatame.ucrt.update.ApkUpdate
import com.uyatame.ucrt.update.UpdateInstallReceiver
import java.io.File

/** アプリの中での更新(本家)。中身は Legacy と共通の ApkUpdate */
object AppUpdater {
    fun cleanup(ctx: Context) = ApkUpdate.cleanup(ctx)
    fun metered(ctx: Context) = ApkUpdate.metered(ctx)
    fun download(ctx: Context, a: ApkAsset, progress: (Float) -> Unit, cancelled: () -> Boolean): File =
        ApkUpdate.download(ctx, a, "UCRT/" + BuildConfigVersion.name(ctx), progress, cancelled)
    fun verify(ctx: Context, f: File) = ApkUpdate.verify(ctx, f)
    fun canInstall(ctx: Context) = ApkUpdate.canInstall(ctx)
    fun permissionIntent(ctx: Context): Intent = ApkUpdate.permissionIntent(ctx)
    fun install(ctx: Context, f: File) = ApkUpdate.install(ctx, f, UpdateInstallReceiver::class.java) { ctx.startActivity(it) }
}
