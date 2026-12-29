package com.uyatame.ucrt.player.dsd

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock
import com.uyatame.ucrt.player.AudioEngine
import com.uyatame.ucrt.player.OutputDevices
import com.uyatame.ucrt.player.newAudioTrack
import java.nio.ByteBuffer

/**
 * FIIO のプレーヤーの内蔵 DAC へ、DSD と 192 kHz を超える PCM をそのまま送る。設定は無く、FIIO のプレーヤーだと分かれば自動で使う。
 * FIIO の「HiFi Player Third-Party App DSD Native Adaptation Guide」に沿った作り。M17(Android 10)と M21 で正しく鳴ることを利用者が確認した。
 * 送れなければ PCM に変換して鳴らす(FiioDsdSink.failed)。「DSD の再生」で「自動」以外を選ぶと使わない
 */
object FiioDsd {
    /** FIIO が端末のプロパティで申告している内容 */
    class Info(
        val named: Boolean, val config: String, val dsdNative: String, val maxDsd: String, val maxPcm: String,
        val model: String = "",
    ) {
        /** 内蔵 DAC の上限(機種の表。載っていない機種は null) */
        val spec: Spec? = specOf(model)
        /**
         * FIIO のプレーヤーか(プロパティを読めない機種でも、メーカー名か機種名に FIIO とあればそうみなす)。
         * 資料では config は "FiiODPA" だが、"sdm660q.fiio.dpa" の機種(M17)もあるというので、fiio を含むかで見る
         */
        val fiio: Boolean get() = named || config.contains("fiio", ignoreCase = true)
        /**
         * DSD をそのまま送るか。自動で使うので、表にある機種か、対応していると申告している機種だけ
         * (分からない機種へ送ると、大きな雑音になることがある)。対応しないと申告しているときは送らない
         */
        val usable: Boolean get() = fiio && (dsdNative == "true" || (dsdNative.isEmpty() && spec != null))
        /** DSD の上限(DSD64 なら 64)。申告が無い機種(M17 など)は DSD256 まで試す(通らなければ PCM に変換する) */
        val max: Int get() = spec?.dsd ?: maxDsd.trim().toIntOrNull() ?: 256
        /**
         * 内蔵 DAC へ送る PCM の上限。申告の 768 kHz は USB 出力も含めた値なので、機種の表を先に使う
         * (M21 で確認: 768 kHz で送ると 192 kHz に下げられ、352.8 / 384 kHz はそのまま出る)。表に無い機種は 384 kHz まで試す
         */
        val pcmMax: Int get() = spec?.pcm ?: maxPcm.trim().toIntOrNull()?.coerceIn(192000, 384000) ?: 384000
        override fun toString() = "config=$config dsd.native=$dsdNative max=$maxDsd pcm=$maxPcm limit=${pcmMax / 1000}k/DSD$max${if (spec == null) " (model not listed)" else ""}"
    }

    /** 内蔵 DAC で鳴らせる上限(PCM は Hz、DSD は倍率) */
    class Spec(val pcm: Int, val dsd: Int)

    private val LOW = Spec(192000, 128)
    private val MID = Spec(384000, 256)
    private val HIGH = Spec(768000, 512)

    /** FIIO の仕様ページの「本体での再生(Local decoding)」の上限。USB 出力の上限(768 kHz / DSD512)とは別 */
    private val SPECS = mapOf(
        "M6" to LOW, "M7" to LOW, "M9" to LOW,
        "M11" to MID, "M11PRO" to MID, "M11PLUS" to MID, "M11PLUSLTD" to MID, "M11PLUSESS" to MID, "M11S" to MID,
        "M15" to MID, "M15S" to MID, "M17" to MID, "M21" to MID, "JM21" to MID, "M23" to MID, "M33" to MID, "M33R2R" to MID,
        "R7" to MID, "R9" to MID, "S15" to MID,
        "M25" to HIGH, "M27" to HIGH,
    )

    /** 機種名("FiiO M17"、"FIIO M11 Plus" など)から上限を探す。知らない名前は null(似た名前の別の機種と取り違えない) */
    fun specOf(model: String): Spec? =
        SPECS[model.uppercase(java.util.Locale.ROOT).replace("FIIO", "").filter { it.isLetterOrDigit() }.removeSuffix("MKII")]

    val info: Info by lazy {
        // (M17 はメーカー名が QUALCOMM で、機種名だけが "FiiO M17")
        val named = listOf(Build.MANUFACTURER, Build.BRAND, Build.MODEL).any { it.orEmpty().contains("fiio", ignoreCase = true) }
        // (ほかのメーカーの機種では、1 つ調べるだけで済ませ、getprop も起動しない)
        val config = prop("persist.sys.fiio.config", named)
        val more = named || config.contains("fiio", ignoreCase = true)
        fun detail(name: String) = if (more) prop(name, true) else ""
        Info(
            named,
            config,
            detail("persist.sys.fiio.dpa.dsd.native"),
            detail("persist.sys.fiio.config.dsd.native"),
            detail("persist.sys.fiio.config.pcm.sample"),
            Build.MODEL.orEmpty(),
        )
    }

    /** 端末が対応しているか(出力先が内蔵 DAC かは open で確かめる) */
    val ready: Boolean get() = info.usable

    /**
     * DSD のデータには、イコライザー・再生の速さ・アプリの細かい音量を掛けられない。どれかを使っているときは、
     * PCM に変換して、これまでどおり効くようにする
     */
    val processing: Boolean get() = AudioEngine.eqEnabled || AudioEngine.speed != 1f || AudioEngine.appVolume != 1f

    /** DSD の再生位置が最後に進んだ時刻(PCM を鳴らしたら 0 に戻す) */
    @Volatile internal var lastMovedAt = 0L

    /**
     * 曲の前に流す無音の長さ。DAC が休んでいたあとや PCM からの切り替えでは、DAC が DSD に切り替わる間に曲が始まると
     * 「ぶつっ」と鳴る(M17 で報告)ので長くする。DSD の曲が続くときは、曲間が空かないように短くする
     */
    fun leadMs(sinceLastMs: Long): Int = if (sinceLastMs < 2500) 100 else 1000
    /** 続けて失敗した回数(MAX_FAILS に達したら、アプリを開き直すまで PCM に変換する) */
    @Volatile private var fails = 0
    /** 今、内蔵 DAC へ DSD を送っているか(DAC のスリープ防止の無音と、出力を取り合わないように) */
    val active: Boolean get() = user != null
    @Volatile private var user: FiioDsdSink? = null
    @Synchronized internal fun claim(s: FiioDsdSink) { user = s }
    /** 使い終えた(次の曲の出力がもう使い始めていれば、そのままにする) */
    @Synchronized internal fun drop(s: FiioDsdSink) { if (user === s) user = null }

    private const val MAX_FAILS = 2

    internal fun note(msg: String) = AudioEngine.log("fiio dsd: $msg")

    /** 通常の出力を開いて数秒後の状態を残す。mixer は、Android が今実際に出している周波数(これが低ければ、途中で下げられている) */
    internal fun notePcm(srcRate: Int, trackRate: Int, enc: Int, head: Long, ms: Long) {
        if (!info.fiio) return
        val mixer = runCatching { AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC) }.getOrDefault(0)
        val msg = "source $srcRate Hz, track $trackRate Hz ${AudioEngine.encName(enc)}, mixer $mixer Hz, head ${if (ms > 0) head * 1000 / ms else 0}/s"
        AudioEngine.log("fiio pcm: $msg ($info)")
    }

    /**
     * 192 kHz を超える PCM を送るときの形式。FIIO の直接の出力(direct_pcm)が受け付けるのは整数だけで、
     * float だと通常の経路に回されて 192 kHz 以下に下げられる(M21 で 705.6 kHz が 176.4 kHz になっていた)ので、32bit 整数にする。
     * (22 = AudioFormat.ENCODING_PCM_32BIT。名前があるのは Android 12 から)。当てはまらなければ 0
     */
    fun pcmEncoding(rate: Int, channels: Int, type: Int?, i: Info = info): Int =
        if (i.fiio && rate > 192000 && rate <= i.pcmMax && channels == 2 && type != null && routeOk(type)) 22 else 0

    /** 端末の申告(listed)に、FIIO の内蔵 DAC で試す高い周波数を足す。ほかの機種・出力先ではそのまま */
    fun pcmRates(listed: List<Int>, type: Int, i: Info = info): List<Int> =
        if (!i.fiio || !routeOk(type)) listed
        else (listed + listOf(88200, 96000, 176400, 192000, 352800, 384000, 705600, 768000).filter { it <= i.pcmMax }).distinct()

    /**
     * 画面に出す内蔵 DAC の上限(「32bit / 384kHz / DSD256」)。Android への申告は 16bit / 48kHz のことがある(M21)ので、機種の表で表す。
     * 32bit で送るのは 192 kHz を超えるときだけなので、上限が 192 kHz の機種ではビット数を書かない。
     * DSD は、そのまま送れる機種だけ。表に無い機種・内蔵 DAC 以外は null(Android の申告を出す)
     */
    fun maxSpec(type: Int, i: Info = info): String? {
        val s = i.spec
        if (!i.fiio || s == null || !routeOk(type)) return null
        return (if (s.pcm > 192000) "32bit / " else "") + OutputDevices.khz(s.pcm) + if (i.usable) " / DSD${s.dsd}" else ""
    }

    /**
     * PCM の曲の出力を作り直すか(内蔵 DAC のとき)。
     * 速さ: 192 kHz を超える PCM は、速さを変えると通常の出力に移り、元の速さに戻すと、また高い周波数で送る。
     * DSD の再生方法: DAR で DSD に変換しているときは、変えたらすぐ反映する
     */
    fun reloadPcm(speedChanged: Boolean, dsdModeChanged: Boolean, dar: Int, srcRate: Int, i: Info = info): Boolean =
        i.fiio && ((speedChanged && (dar != 0 || srcRate > 192000)) || (dsdModeChanged && dar == 2 && i.usable))

    /** played = 一度は再生位置が進んだか。一度も進まなかったなら、試し直さずに PCM へ移る */
    internal fun failed(played: Boolean) { fails = if (played) fails + 1 else MAX_FAILS }

    /** AudioTrack の周波数(DSD64 = 88200)。FIIO の資料にある 44.1 kHz 系の DSD64〜512 だけ。ほかは 0 */
    fun trackRate(dsdRate: Int, max: Int): Int {
        val m = if (dsdRate % 44100 == 0) dsdRate / 44100 else 0
        return if (m in intArrayOf(64, 128, 256, 512) && m <= max) dsdRate / 32 else 0
    }

    /** AudioTrack の形式の番号(Android 12 からは 21 が 24bit PCM に使われているので、254) */
    fun encoding(sdk: Int): Int = if (sdk >= 31) 254 else 21

    /** DSD を送ってよい出力先か(Bluetooth・USB・HDMI・デジタル出力などへは送らない。分からない Android 5.x は送ってみる) */
    fun routeOk(type: Int?): Boolean = type == null || type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ||
        type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
        type == AudioDeviceInfo.TYPE_LINE_ANALOG || type == AudioDeviceInfo.TYPE_AUX_LINE

    /** 1 フレームのバイト数(左右それぞれ 4 バイト) */
    const val FRAME = 8
    /** DSD の無音 */
    const val SILENCE: Byte = 0x69

    /**
     * input[c] の先頭 n バイト(時間順・MSB 先頭)を、16bit ずつ(上位と下位のバイトを入れ替えて)左右交互に並べて out に書く。書いたバイト数を返す。
     * n が 4 の倍数でなければ(曲の終わりだけ)、無音で埋める。モノラルは左右に同じ音を出す
     */
    fun pack(input: Array<ByteArray>, channels: Int, n: Int, out: ByteArray): Int {
        val frames = (n + 3) / 4
        val l = input[0]
        val r = if (channels > 1) input[1] else l
        var o = 0
        for (w in 0 until frames * 2) {
            val b = w * 2
            val low = b < n
            val high = b + 1 < n
            out[o] = if (high) l[b + 1] else SILENCE
            out[o + 1] = if (low) l[b] else SILENCE
            out[o + 2] = if (high) r[b + 1] else SILENCE
            out[o + 3] = if (low) r[b] else SILENCE
            o += 4
        }
        return o
    }

    /**
     * 再生位置の数え方の補正。進み方が 1 秒あたり rate からずれているとき(1 フレームを 4 バイトと数える機種など)に、
     * 位置に掛ける 2 の累乗を返す。測れないほどずれていれば 1
     */
    fun headScale(advanced: Long, ms: Long, rate: Int): Double {
        if (advanced <= 0 || ms <= 0) return 1.0
        val e = Math.round(Math.log(advanced * 1000.0 / ms / rate) / Math.log(2.0)).toInt()
        return if (e in -3..3) Math.pow(2.0, -e.toDouble()) else 1.0
    }

    /** 送れるなら出力を作る。送れなければ null(PCM に変換して鳴らす) */
    internal fun open(ctx: Context, attrs: AudioAttributes, dsdRate: Int, label: String, channels: Int): DsdSink? {
        if (!ready) return null
        val rate = trackRate(dsdRate, info.max)
        val type = OutputDevices.route(ctx, AudioEngine.preferredKey)?.type
        when {
            fails >= MAX_FAILS -> { AudioEngine.log("fiio dsd: failed before, using PCM"); return null }
            rate == 0 -> { note("$label is not supported (max DSD${info.max})"); return null }
            !routeOk(type) -> { note("output type $type is not the built-in DAC"); return null }
        }
        val t = track(attrs, rate) ?: run { failed(false); return null }
        OutputDevices.applyPreferred(ctx, AudioEngine.preferredKey, t)
        AudioEngine.setOutput(OutputDevices.selected(ctx, AudioEngine.preferredKey) ?: OutputDevices.defaultDevice(ctx))
        note("opened $label at $rate Hz, encoding ${encoding(Build.VERSION.SDK_INT)}, type $type (${OutputDevices.trackText(t)}; $info)")
        return FiioDsdSink(t, rate, channels)
    }

    @SuppressLint("WrongConstant")
    @Suppress("DEPRECATION")
    private fun track(attrs: AudioAttributes, rate: Int): AudioTrack? {
        val enc = encoding(Build.VERSION.SDK_INT)
        val mask = AudioFormat.CHANNEL_OUT_STEREO
        val min = runCatching { AudioTrack.getMinBufferSize(rate, mask, enc) }.getOrDefault(-1)
        // 約 0.5 秒分(フレームの倍数にそろえる)
        val size = (maxOf(min * 2, rate * FRAME / 2) + 63) / 64 * 64
        val a = runCatching {
            newAudioTrack(attrs, AudioFormat.Builder().setSampleRate(rate).setChannelMask(mask).setEncoding(enc).build(), size)
        }
        a.getOrNull()?.let { if (it.state == AudioTrack.STATE_INITIALIZED) return it else it.release() }
        // 新しい作り方が番号を断る機種のために、古い作り方でも試す
        val b = runCatching { AudioTrack(AudioManager.STREAM_MUSIC, rate, mask, enc, size, AudioTrack.MODE_STREAM) }
        b.getOrNull()?.let { if (it.state == AudioTrack.STATE_INITIALIZED) return it else it.release() }
        note("cannot create the track at $rate Hz, encoding $enc (min $min; ${a.exceptionOrNull()?.message}; ${b.exceptionOrNull()?.message})")
        return null
    }

    @SuppressLint("PrivateApi")
    private fun prop(name: String, exec: Boolean): String = runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, name) as String
    }.recoverCatching {
        if (!exec) return@recoverCatching ""
        val p = Runtime.getRuntime().exec(arrayOf("getprop", name))
        try { p.inputStream.bufferedReader().use { it.readLine().orEmpty() } } finally { p.destroy() }
    }.getOrDefault("").trim()
}

/** FIIO の内蔵 DAC への DSD の出力 */
internal class FiioDsdSink(private val t: AudioTrack, private val rate: Int, private val channels: Int) : DsdSink {
    override val sampleRate: Int get() = rate
    override val bytesPerFrame: Double = 4.0
    override val label = "Native DSD"
    override val bitPerfect = true
    @Volatile override var framesWritten = 0L
        private set
    @Volatile override var failed = false
        private set
    @Volatile private var released = false
    @Volatile private var paused = true
    /** 書き込んでいる途中か・最後に書き終えた時刻(書くものが無いまま位置が進まなくなったら、鳴らし切ったとみなす) */
    @Volatile private var writing = false
    @Volatile private var wroteAt = 0L
    private var buf = ByteArray(0)
    /** 出力が落ち着くまでの間に流す無音のフレーム数。再生位置からは引く */
    private val lead = (rate.toLong() * FiioDsd.leadMs(SystemClock.elapsedRealtime() - FiioDsd.lastMovedAt) / 1000).toInt()
    private var leadDone = false

    // 出力(t)を使うのは、いつも synchronized(this) の中で、released を確かめてから(手放したあとの AudioTrack に触ると、アプリごと落ちることがある)。
    // ここから下も synchronized(this) の中で使う
    private var raw = 0L
    private var wrap = 0L
    /** 位置が最後に進んだ時刻 */
    private var movedAt = 0L
    private var scale = 1.0
    private var measured = false
    private var fromRaw = -1L
    private var fromAt = 0L
    private var underruns = 0

    init {
        FiioDsd.claim(this)
        com.uyatame.ucrt.player.DacKeepAliveService.current?.refresh()
    }

    /** 再生位置を読んで、数え方の補正を測る。AudioTrack の数え方のままの位置を返す */
    private fun poll(): Long = synchronized(this) {
        if (released) return raw
        val now = SystemClock.elapsedRealtime()
        val r = runCatching { t.playbackHeadPosition.toLong() and 0xFFFFFFFFL }.getOrElse { return raw }
        // 32bit で一周した分を足す
        if (r + wrap < raw && raw - wrap - r > 0x80000000L) wrap += 0x100000000L
        val p = wrap + r
        if (p > raw) { raw = p; movedAt = now; FiioDsd.lastMovedAt = now }
        // バッファが満ちている間だけ測る(読み込みや変換が追いつかないとき・曲の終わりは、途切れて正しく測れない)
        if (now - lastFullAt > 400) fromRaw = -1
        else if (!measured && !paused && raw > 0) {
            // 途中で音が途切れたら、測り直す
            val u = if (Build.VERSION.SDK_INT >= 24) runCatching { t.underrunCount }.getOrDefault(0) else 0
            if (fromRaw < 0 || u != underruns) { fromRaw = raw; fromAt = now; underruns = u }
            else if (now - fromAt >= 2000) {
                measured = true
                scale = FiioDsd.headScale(raw - fromRaw, now - fromAt, rate)
                FiioDsd.note("playing at $rate Hz: head ${(raw - fromRaw) * 1000 / (now - fromAt)}/s, scale $scale, ${OutputDevices.routedText(t)}")
            }
        }
        raw
    }

    override fun headFrames(): Long {
        val p = poll()
        if (failed) return framesWritten
        synchronized(this) {
            // 鳴らし切ったあとの端数で、いつまでも曲が終わらないことがないように
            if (!writing && !paused && SystemClock.elapsedRealtime() - maxOf(movedAt, wroteAt) > 1500) return framesWritten
            return ((p * scale).toLong() - lead).coerceIn(0L, framesWritten)
        }
    }

    override fun play() {
        synchronized(this) {
            paused = false; movedAt = SystemClock.elapsedRealtime(); fromRaw = -1
            if (!released) runCatching { t.play() }
        }
    }

    override fun pause() {
        synchronized(this) {
            paused = true; fromRaw = -1
            if (!released) runCatching { t.pause() }
        }
    }

    override fun release() {
        synchronized(this) {
            if (released) return
            released = true
            runCatching { t.pause() }
            runCatching { t.flush() }
            runCatching { t.release() }
        }
        // (スリープ防止の無音は、次の見回りで戻る。ここですぐ戻すと、DSD の曲が続くときに、次の曲の出力と取り合う)
        FiioDsd.drop(this)
    }

    override fun write(input: Array<ByteArray>, n: Int, stop: () -> Boolean) {
        if (n <= 0) return
        writing = true
        try { writeAll(input, n, stop) } finally { wroteAt = SystemClock.elapsedRealtime(); writing = false }
    }

    private fun writeAll(input: Array<ByteArray>, n: Int, stop: () -> Boolean) {
        if (!leadDone) {
            leadDone = true
            val chunk = ByteArray(8192 * FiioDsd.FRAME) { FiioDsd.SILENCE }
            var left = lead
            while (left > 0) {
                val k = minOf(left, 8192)
                if (!push(chunk, k * FiioDsd.FRAME, stop)) break
                left -= k
            }
        }
        val need = (n + 3) / 4 * FiioDsd.FRAME
        if (buf.size < need) buf = ByteArray(need)
        val len = FiioDsd.pack(input, channels, n, buf)
        if (push(buf, len, stop)) framesWritten += len / FiioDsd.FRAME
    }

    private var routeAt = 0L
    /** バッファが一杯になった時刻(一杯でなければ 0) */
    private var fullAt = 0L
    /** 最後にバッファが一杯だった時刻 */
    @Volatile private var lastFullAt = 0L

    /** 全部書けたら true */
    private fun push(b: ByteArray, len: Int, stop: () -> Boolean): Boolean {
        val bb = ByteBuffer.wrap(b, 0, len)
        while (bb.hasRemaining()) {
            if (stop() || failed || released) return false
            poll()
            val now = SystemClock.elapsedRealtime()
            // 途中で Bluetooth などへ切り替わったら、DSD のデータを送り続けない(雑音になる)
            if (Build.VERSION.SDK_INT >= 24 && now - routeAt > 500) {
                routeAt = now
                val type = synchronized(this) { if (released) return false; runCatching { t.routedDevice?.type }.getOrNull() }
                if (!FiioDsd.routeOk(type)) { fail("moved to output type $type", count = false); return false }
            }
            // 待たずに書ける分だけ書く(待つと、一時停止中に止められなくなる)
            // (DSD への変換が長引くと、書いている途中で出力が閉じられることがある。それは失敗に数えない)
            val w = synchronized(this) {
                if (released) return false
                runCatching { t.write(bb, bb.remaining(), AudioTrack.WRITE_NON_BLOCKING) }.getOrDefault(AudioTrack.ERROR_INVALID_OPERATION)
            }
            if (w < 0) { fail("write error $w"); return false }
            if (w > 0) fullAt = 0L else {
                // バッファが一杯のまま位置が進まない(読み込みが遅れて途切れただけのときは、一杯になっていないので数えない)
                if (fullAt == 0L) fullAt = now
                lastFullAt = now
                val stuck = synchronized(this) { !paused && now - maxOf(movedAt, fullAt) > 4000 }
                if (stuck) { fail("the playback position does not move"); return false }
                Thread.sleep(if (paused) 50 else 10)
            }
        }
        return true
    }

    private fun fail(why: String, count: Boolean = true): Unit = synchronized(this) {
        if (released) return
        runCatching { t.pause() }
        FiioDsd.note("$why (head $raw, written $framesWritten)")
        if (count) FiioDsd.failed(raw > 0)
        failed = true
    }
}
