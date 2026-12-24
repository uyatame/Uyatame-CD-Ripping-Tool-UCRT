package com.uyatame.ucrt.legacy

import android.content.Intent
import android.net.Uri
import com.uyatame.ucrt.R
import com.uyatame.ucrt.S
import com.uyatame.ucrt.legacy.ui.Btn
import com.uyatame.ucrt.legacy.ui.Pal
import com.uyatame.ucrt.legacy.ui.UDialog
import com.uyatame.ucrt.legacy.ui.button
import com.uyatame.ucrt.meta.UpdateCheck
import com.uyatame.ucrt.update.ApkUpdate
import com.uyatame.ucrt.update.UpdateInstallReceiver

/** 新しい版が出ていないか確かめる(本家の checkUpdate・UpdateDialog) */
object Update {
    @Volatile var checking = false; private set
    private var checked = false

    fun check(act: LegacyActivity, manual: Boolean) {
        val p = LegacyApp.app.prefs
        if (checking || (!manual && (checked || !p.updateCheck))) return
        checked = true
        checking = true
        Bus.emit(Bus.SETTINGS)
        val cur = SettingsPages.version(act)
        Thread({
            // UCRT Legacy のリリース(legacy-v…)だけを見る(本家のリリースは Android 6.0 から)
            val r = runCatching { UpdateCheck.latestLegacy(cur) }.getOrNull()
            act.runOnUiThread {
                checking = false
                Bus.emit(Bus.SETTINGS)
                // (確かめている間に画面が閉じていたら、何も出さない)
                if (act.isFinishing) return@runOnUiThread
                val newer = r != null && UpdateCheck.isNewer(r.version, cur)
                when {
                    newer && (manual || r!!.version != p.updateSkip) -> dialog(act, r!!, cur)
                    manual && r == null -> act.snack(S(R.string.couldnt_check_for_updates_check))
                    manual -> act.snack(S(R.string.youre_up_to_date_v, cur))
                }
            }
        }, "ucrt-update").start()
    }

    /** 確かめ終えて、入れる許可を待っている APK */
    private var ready: java.io.File? = null

    private fun dialog(act: LegacyActivity, r: com.uyatame.ucrt.meta.ReleaseInfo, cur: String) {
        val d = UDialog(act).title(S(R.string.update_available))
        // ダウンロードを止める合図(ボタンのほか、戻る・外側のタップで閉じたときも)
        val cancel = java.util.concurrent.atomic.AtomicBoolean()
        d.setOnDismissListener { cancel.set(true) }
        d.message(S(R.string.version_is_available_current_version, r.version, cur), Pal.onSurface)
        val a = r.apk
        // アプリの中での更新: 進み具合と、状態の文
        val bar = android.widget.ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            visibility = android.view.View.GONE
        }
        val status = android.widget.TextView(act).apply {
            setTextColor(Pal.onSurfaceVariant)
            textSize = 13f
            visibility = android.view.View.GONE
        }
        if (a != null) {
            val mb = "%.1f".format(java.util.Locale.US, a.size / 1048576.0)
            d.message(S(R.string.update_size, mb) + if (ApkUpdate.metered(act)) S(R.string.update_metered) else "")
            d.view(bar)
            d.view(status)
        } else {
            d.view(button(act, r.pageUrl, Btn.Text) { open(act, r.pageUrl) })
        }
        if (r.notes.isNotEmpty()) {
            d.message(S(R.string.whats_new), Pal.onSurface)
            d.message(notesText(r.notes))
        }
        fun say(text: String, error: Boolean = false) {
            status.text = text
            status.setTextColor(if (error) Pal.error else Pal.onSurfaceVariant)
            status.visibility = android.view.View.VISIBLE
        }
        d.button(S(R.string.skip_this_version)) { LegacyApp.app.prefs.set("updateSkip", r.version); d.dismiss() }
        d.button(S(R.string.later)) { d.dismiss() }
        if (a == null) {
            d.button(S(R.string.open_download_page)) { open(act, r.pageUrl); d.dismiss() }
        } else {
            d.button(S(R.string.update_open_page)) { open(act, r.pageUrl); d.dismiss() }
            var go: android.widget.TextView? = null
            go = d.button(S(R.string.update_download_install)) {
                // 許可を待っていた APK があれば、許可されていれば入れる
                ready?.let { f ->
                    if (ApkUpdate.canInstall(act)) {
                        ready = null
                        installNow(act, f) { say(it, error = true) }
                        d.dismiss()
                    } else {
                        runCatching { act.startActivity(ApkUpdate.permissionIntent(act)) }
                    }
                    return@button
                }
                go?.isEnabled = false
                bar.progress = 0
                bar.visibility = android.view.View.VISIBLE
                say(S(R.string.update_downloading, 0))
                Thread({
                    val res = runCatching {
                        val f = ApkUpdate.download(act, a, "UCRT-Legacy/$cur", { p ->
                            act.runOnUiThread {
                                bar.progress = (p * 1000).toInt()
                                say(S(R.string.update_downloading, (p * 100).toInt()))
                            }
                        }, { cancel.get() })
                        ApkUpdate.verify(act, f)
                        f
                    }
                    act.runOnUiThread {
                        if (act.isFinishing) return@runOnUiThread
                        bar.visibility = android.view.View.GONE
                        go?.isEnabled = true
                        val f = res.getOrNull()
                        val e = res.exceptionOrNull()
                        when {
                            f != null && ApkUpdate.canInstall(act) -> {
                                installNow(act, f) { say(it, error = true) }
                                d.dismiss()
                            }
                            f != null -> {
                                // 許可が要る(Android 8.0 から): 許可の画面を開き、戻ったらもう一度押してもらう
                                ready = f
                                say(S(R.string.update_need_permission_legacy))
                                runCatching { act.startActivity(ApkUpdate.permissionIntent(act)) }
                            }
                            e is java.util.concurrent.CancellationException || cancel.get() -> {}
                            e is ApkUpdate.Rejected -> say(S(e.reason), error = true)
                            e != null -> {
                                AppLog.log("update: failed: ${e.javaClass.simpleName}: ${e.message}")
                                say(S(R.string.update_install_failed, e.javaClass.simpleName), error = true)
                            }
                        }
                    }
                }, "ucrt-update-download").start()
            }
        }
        d.show()
    }

    private fun installNow(act: LegacyActivity, f: java.io.File, onError: (String) -> Unit) {
        runCatching { ApkUpdate.install(act, f, UpdateInstallReceiver::class.java) { act.startActivity(it) } }
            .onFailure { e ->
                AppLog.log("update: install failed: ${e.javaClass.simpleName}: ${e.message}")
                act.snack(S(R.string.update_install_failed, e.javaClass.simpleName))
                onError(S(R.string.update_install_failed, e.javaClass.simpleName))
            }
    }

    private fun open(act: LegacyActivity, url: String) {
        runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    private fun notesText(md: String): String =
        md.lines().map { it.trimEnd() }.filter { !it.startsWith("#") }.map { l ->
            val t = l.trimStart()
            val indent = l.length - t.length
            val body = t.replace("**", "").replace(Regex("""\[([^\]]+)]\([^)]+\)"""), "$1")
            if (t.startsWith("- ") || t.startsWith("* ")) (if (indent > 0) "　・" else "・") + body.drop(2) else body
        }.joinToString("\n").trim().take(3000)
}
