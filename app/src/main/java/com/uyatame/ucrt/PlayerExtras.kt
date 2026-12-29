package com.uyatame.ucrt

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.uyatame.ucrt.data.AppSettings
import com.uyatame.ucrt.library.LibTrack
import com.uyatame.ucrt.library.Versions
import com.uyatame.ucrt.player.AudioEngine
import com.uyatame.ucrt.player.PlayItem
import com.uyatame.ucrt.player.TrackStats
import com.uyatame.ucrt.player.TrackStatsMeter
import com.uyatame.ucrt.player.TrackStatsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * 再生画面の追加の表示: DR・ラウドネスの測定と、同じ曲の聴き比べ。
 * 測るのは表示をオンにしているときだけで、今の曲を裏で 1 曲ずつ、低い優先度で読む。結果は端末の中に控えておく
 */
class PlayerExtras(private val vm: MainViewModel) {
    private val player get() = vm.player

    /** 今の曲の測った値(まだなら null) */
    var stats by mutableStateOf<TrackStats?>(null)
        private set
    /** 今の曲を測っている(待っている)間 */
    var measuring by mutableStateOf(false)
        private set

    /** 聴き比べの組。a = 聴き比べを始めたときに鳴っていた曲 */
    class Pair2(val a: LibTrack, val b: LibTrack)

    var pair by mutableStateOf<Pair2?>(null)
        private set
    /** 聴き比べている間(始めるまでは、相手がいることだけ知らせる。音量の補正も、測るのも、始めてから) */
    var comparing by mutableStateOf(false)
        private set
    /** 今 B を鳴らしているか */
    var onB by mutableStateOf(false)
        private set
    /** 掛けている音量の補正(a と b の dB)。まだ測れていない・測れない組なら null */
    var trims by mutableStateOf<Pair<Float, Float>?>(null)
        private set
    /** 音量をそろえるために測っている間 */
    var matching by mutableStateOf(false)
        private set

    @Volatile private var wantStats = false
    @Volatile private var wantAb = false
    private var curUri: String? = null
    private var pairJob: Job? = null
    private var trimJob: Job? = null
    /** アプリを終えた(もう測らない) */
    @Volatile private var closed = false

    // ---- 測定(1 本のスレッドで順に) ----

    private class Job1(val item: PlayItem, val modified: Long)

    private val waiting = LinkedHashMap<String, Job1>()
    /** 読めなかった・測れない曲(DSD など。アプリを開き直すまで試さない) */
    private val failed = HashSet<String>()
    private var worker: Thread? = null

    private fun keyOf(item: PlayItem?): String? {
        val u = item?.uri ?: return null
        if (item.cdTrack != null || (u.scheme != "content" && u.scheme != "file")) return null
        return u.toString()
    }

    private fun modifiedOf(uri: String) = vm.trackMap[uri]?.modified ?: 0L
    private fun known(uri: String) = TrackStatsStore.get(uri, modifiedOf(uri))
    private fun known(t: LibTrack) = TrackStatsStore.get(t.uri, t.modified)
    private fun unmeasurable(uri: String) = synchronized(waiting) { uri in failed }

    /** 設定・曲が変わったときに呼ぶ(画面のスレッドから) */
    fun sync(s: AppSettings) {
        wantStats = s.trackStats
        wantAb = s.abCompare
        update(true)
    }

    fun onPlayer() = update(false)

    /** ライブラリを読み終えた・読み直したとき(起動してすぐは、相手の曲もファイルの更新日時も分からないため) */
    fun onLibrary() = update(true)

    private fun update(force: Boolean) {
        val uri = keyOf(player.current)
        if (uri == curUri && !force) return
        val changed = uri != curUri
        curUri = uri
        // ---- 聴き比べの相手 ----
        val p = pair
        val inPair = p != null && (uri == p.a.uri || uri == p.b.uri)
        if (!wantAb || uri == null || !inPair) {
            if (p != null) {
                pair = null
                trims = null
                matching = false
                onB = false
                comparing = false
                player.clearTrims()
            }
            pairJob?.cancel()
            trimJob?.cancel()
            val t = uri?.let { vm.trackMap[it] }
            if (wantAb && t != null) {
                pairJob = vm.launchExtras {
                    val all = vm.trackMap.values
                    val o = withContext(Dispatchers.Default) { Versions.other(t, all) }
                    if (o != null && curUri == t.uri && wantAb) {
                        pair = Pair2(t, o)
                        onB = false
                        refresh()
                    }
                }
            }
        } else if (changed) onB = uri == p!!.b.uri
        refresh()
    }

    /** 控えから値を出し、足りない曲を測り始める */
    private fun refresh() {
        if (closed) return
        val uri = curUri
        stats = if (wantStats && uri != null) known(uri) else null
        val need = LinkedHashMap<String, Job1>()
        // (ライブラリを読み終えるまでは測らない。更新日時が分からず、控えと合わせられないため)
        val ready = vm.trackMap.isNotEmpty()
        if (ready && uri != null && wantStats && stats == null && !unmeasurable(uri)) player.current?.let { need[uri] = Job1(it, modifiedOf(uri)) }
        val p = pair
        if (p != null && comparing) {
            for (t in listOf(p.a, p.b)) if (known(t) == null && !unmeasurable(t.uri)) need[t.uri] = Job1(vm.itemOf(t), t.modified)
            matching = need.keys.any { it == p.a.uri || it == p.b.uri }
            // (ReplayGain の値は曲のファイルから読むので、画面のスレッドの外で)
            // 前の計算が残っていれば捨てる(古い結果であとから上書きしないように)
            trimJob?.cancel()
            trimJob = vm.launchExtras {
                val v = withContext(Dispatchers.IO) { Versions.trims(loudness(p.a), loudness(p.b)) }
                if (pair === p && comparing) { trims = v; applyTrim() }
            }
        }
        measuring = uri != null && uri in need && wantStats
        synchronized(waiting) {
            waiting.clear()
            waiting.putAll(need)
            if (waiting.isEmpty() || worker?.isAlive == true) return
            worker = Thread({ run() }, "track-stats").apply { isDaemon = true; start() }
        }
    }

    /** 鳴らしたときの大きさ(ReplayGain を使っているときは、その分も入れる) */
    private fun loudness(t: LibTrack): Float? = known(t)?.lufs?.let { it + player.gainShiftDb(vm.itemOf(t)) }

    private fun run() {
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND + 4) }
        while (true) {
            val (key, job) = synchronized(waiting) {
                val e = waiting.entries.firstOrNull() ?: run { worker = null; return }
                e.key to e.value
            }
            var m: TrackStatsMeter? = null
            var form = 0 to 0
            val dropped = { synchronized(waiting) { key !in waiting } }
            val ok = runCatching {
                player.decodeForAnalysis(job.item, dropped) { buf, frames, ch, rate ->
                    // (途中でチャンネル数や周波数が変わる曲は、続けて測れない)
                    if (m == null) form = rate to ch else check(form == rate to ch) { "format changed ($form -> $rate, $ch)" }
                    (m ?: TrackStatsMeter(rate, ch).also { m = it }).feed(buf, frames)
                }
            }.getOrElse { AudioEngine.log("track stats: ${job.item.title}: ${it.javaClass.simpleName}: ${it.message}"); false }
            val gone = dropped()
            val r = if (ok && !gone) m?.result() else null
            if (r != null) {
                TrackStatsStore.put(key, job.modified, r)
                AudioEngine.log("track stats: ${job.item.title}: DR ${r.dr}, ${r.lufs} LUFS, ${r.peakDb} dBTP")
            }
            synchronized(waiting) {
                // (曲が変わって要らなくなった測定は、失敗にはしない)
                if (r == null && !gone) failed.add(key)
                if (!gone) waiting.remove(key)
            }
            vm.launchExtras { refresh() }
        }
    }

    // ---- 聴き比べ ----

    /** 聴き比べを始める(今の曲が A)。両方の大きさを測り、測れたら大きい方だけを下げてそろえる */
    fun start() {
        if (pair == null || comparing) return
        comparing = true
        refresh()
    }

    /** 聴き比べをやめる(鳴っている方のまま。音量の補正だけ外す) */
    fun stop() {
        comparing = false
        trimJob?.cancel()
        matching = false
        trims = null
        applyTrim()
    }

    private fun trimOf(b: Boolean): Float = trims?.let { if (b) it.second else it.first } ?: 0f

    /** 今鳴っている曲に掛ける補正が変わったら、同じ位置から掛け直す */
    private fun applyTrim() {
        val cur = player.current ?: return
        val db = trimOf(onB)
        if (abs(cur.trimDb - db) >= 0.05f) player.swapCurrent(cur.copy(trimDb = db))
    }

    /** A(false)・B(true)を、同じ位置で切り替える */
    fun switchTo(b: Boolean) {
        val p = pair ?: return
        if (!comparing || b == onB) return
        // (差し替えの途中で onPlayer が呼ばれ、onB はそこで決まる。差し替えられなければ、元の表示のまま)
        if (player.swapCurrent(vm.itemOf(if (b) p.b else p.a).copy(trimDb = trimOf(b)))) onB = b
    }

    /** アプリを終えるとき: 測っている途中の曲もやめる */
    fun close() {
        closed = true
        pairJob?.cancel()
        trimJob?.cancel()
        synchronized(waiting) { waiting.clear() }
    }
}
