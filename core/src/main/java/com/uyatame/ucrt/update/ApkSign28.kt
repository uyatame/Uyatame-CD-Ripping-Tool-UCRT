package com.uyatame.ucrt.update

import android.annotation.TargetApi
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import java.io.File

/** Android 9 から: APK の署名の証明書を読み、入っているアプリと同じかを確かめる */
@TargetApi(28)
internal object ApkSign28 {
    fun archive(pm: PackageManager, f: File): PackageInfo? = pm.getPackageArchiveInfo(f.path, PackageManager.GET_SIGNING_CERTIFICATES)

    fun versionCode(p: PackageInfo): Long = p.longVersionCode

    /** 同じ署名か(APK の署名を読めなければ null = インストーラーに任せる) */
    fun sameSigner(pm: PackageManager, pkg: String, apk: PackageInfo): Boolean? {
        val si = apk.signingInfo ?: return null
        // 今の署名(鍵を替えていれば、いちばん新しいもの)
        val certs = (if (si.hasMultipleSigners()) si.apkContentsSigners?.toList() else si.signingCertificateHistory?.takeLast(1)).orEmpty()
        if (certs.isEmpty()) return null
        return certs.all { pm.hasSigningCertificate(pkg, it.toByteArray(), PackageManager.CERT_INPUT_RAW_X509) }
    }
}
