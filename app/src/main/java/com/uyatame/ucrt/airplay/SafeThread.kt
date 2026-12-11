package com.uyatame.ucrt.airplay

import kotlin.concurrent.thread

/**
 * AirPlay の裏のスレッド。ネットワークから受け取ったデータで思わぬ例外が起きても、アプリごと落ちないように受け止めて記録する
 * (Android では、スレッドで受け止めなかった例外はアプリを終わらせるため)
 */
internal fun safeThread(name: String, log: (String) -> Unit = {}, body: () -> Unit): Thread =
    thread(isDaemon = true, name = name) {
        try {
            body()
        } catch (t: Throwable) {
            runCatching { log("[$name] stopped: ${t.javaClass.simpleName}: ${t.message}") }
        }
    }

/** 例外を受け止める処理(Thread に渡す)。思わぬ例外でアプリごと落ちないように */
internal fun guarded(body: () -> Unit): Runnable = Runnable {
    try {
        body()
    } catch (t: Throwable) {
        runCatching { android.util.Log.w("UCRT-AirPlay", "thread stopped", t) }
    }
}
