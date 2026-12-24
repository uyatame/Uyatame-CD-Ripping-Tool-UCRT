package com.uyatame.ucrt.airplay

import kotlin.concurrent.thread

/**
 * AirPlay の裏のスレッド。ネットワークから受け取ったデータで思わぬ例外が起きても、アプリごと落ちないように受け止めて記録する
 * (Android では、スレッドで受け止めなかった例外はアプリを終わらせるため)
 */
internal fun safeThread(name: String, log: (String) -> Unit = {}, audio: Boolean = false, body: () -> Unit): Thread =
    // audio: 音を受け取る・デコードするスレッド。画面の描画などに順番を取られて、音が遅れないように優先する
    thread(isDaemon = true, name = name, priority = if (audio) Thread.MAX_PRIORITY else -1) {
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
