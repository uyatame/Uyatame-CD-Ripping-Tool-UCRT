package com.uyatame.ucrt

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.uyatame.ucrt.meta.ListenBrainz
import com.uyatame.ucrt.meta.ListenTracker
import com.uyatame.ucrt.player.PlayItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File

/**
 * 聴いた曲を ListenBrainz に記録する(スクロブル)。
 * 曲を聴き始めたら「今聴いている曲」を、決まった長さまで聴いたら 1 回分を送る。
 * つながらないときは端末の中にためておき、次に送れたときにまとめて送る
 */
class Scrobbler(ctx: Context, private val scope: CoroutineScope) {
    @Volatile var enabled = false
    @Volatile var token = ""

    /** 送れずにためている曲の数(設定の画面に出す) */
    var pending by mutableIntStateOf(0)
        private set
    /** 最後に送った結果(設定の画面に出す。null = まだ送っていない) */
    var lastResult by mutableStateOf<ListenBrainz.Result?>(null)
        private set

    private val tracker = ListenTracker()
    private var nowSentFor = Long.MIN_VALUE
    private val file = File(ctx.filesDir, "listenbrainz-queue.jsonl")
    private val lock = Mutex()

    init {
        scope.launch(Dispatchers.IO) { lock.withLock { pending = readQueue().size } }
    }

    /** 再生の様子を受け取る(1 秒ごと)。playing は実際に鳴っているか、dtMs は前に呼ばれてからの時間 */
    fun tick(item: PlayItem?, playing: Boolean, durationMs: Long, dtMs: Long, positionMs: Long = 0L) {
        if (!enabled || token.isBlank() || item == null) return
        if (item.title.isBlank() || item.artist.isBlank()) return
        // 1 曲リピートで頭に戻ったら、もう 1 回聴き始めたものとして数える
        if (tracker.onPosition(positionMs)) nowSentFor = Long.MIN_VALUE
        tracker.onTrack(item.id, System.currentTimeMillis())
        if (!playing) return
        if (nowSentFor != item.id) {
            nowSentFor = item.id
            val l = listenOf(item, durationMs, tracker.startedAt)
            val t = token
            scope.launch(Dispatchers.IO) { ListenBrainz.submit(t, "playing_now", listOf(l)) }
        }
        if (tracker.add(dtMs, durationMs)) submit(listenOf(item, durationMs, tracker.startedAt))
    }

    private fun listenOf(item: PlayItem, durationMs: Long, startedAt: Long) = ListenBrainz.Listen(
        item.title, item.artist, item.album, if (durationMs > 0) durationMs else item.durationMs, startedAt / 1000,
    )

    /** 1 曲を送る(ためている分があれば一緒に) */
    private fun submit(l: ListenBrainz.Listen) {
        val t = token
        scope.launch(Dispatchers.IO) {
            lock.withLock {
                val all = readQueue() + l
                send(t, all)
            }
        }
    }

    /** ためている分を送り直す(アプリを開いたとき・トークンを入れ直したとき) */
    fun flush() {
        val t = token
        if (!enabled || t.isBlank()) return
        scope.launch(Dispatchers.IO) {
            lock.withLock {
                val all = readQueue()
                if (all.isNotEmpty()) send(t, all)
            }
        }
    }

    /** まとめて送る(1 回に 100 曲まで)。送れなかった分は残す */
    private fun send(t: String, all: List<ListenBrainz.Listen>) {
        var rest = all
        while (rest.isNotEmpty()) {
            val batch = rest.take(100)
            val r = ListenBrainz.submit(t, if (batch.size == 1) "single" else "import", batch)
            lastResult = r
            when (r) {
                ListenBrainz.Result.OK, ListenBrainz.Result.REJECTED -> rest = rest.drop(batch.size)
                // トークンが違う・つながらない: 残して、あとで送り直す
                else -> break
            }
        }
        writeQueue(rest)
    }

    private fun readQueue(): List<ListenBrainz.Listen> = runCatching {
        if (!file.exists()) return emptyList()
        file.readLines().mapNotNull { ln -> runCatching { ListenBrainz.Listen.fromJson(JSONObject(ln)) }.getOrNull() }
    }.getOrDefault(emptyList())

    private fun writeQueue(list: List<ListenBrainz.Listen>) {
        // (ためすぎない: 古いものから捨てる)
        val keep = list.takeLast(2000)
        runCatching {
            if (keep.isEmpty()) file.delete()
            else file.writeText(keep.joinToString("\n") { it.toJson(withTime = true).toString() } + "\n")
        }
        pending = keep.size
    }
}
