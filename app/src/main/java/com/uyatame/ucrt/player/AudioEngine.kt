package com.uyatame.ucrt.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioTrack
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.uyatame.ucrt.R
import com.uyatame.ucrt.S
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import android.media.AudioFormat as AFormat

/**
 * 再生の音響設定(イコライザー・ビットパーフェクト)と、その時点の状態を持つ。
 * 設定は画面から変更され、再生中の出力にすぐ反映される。
 */
object AudioEngine {
    @Volatile var eqEnabled = false
        private set
    /** イコライザーの帯域(パラメトリック EQ) */
    @Volatile var bands: List<EqBand> = emptyList()
        private set
    /** 帯域を合わせた、いちばん持ち上がっているところの dB(自動で音量を下げる分) */
    @Volatile private var maxBoost = 0f
    @Volatile var preampDb = 0f
        private set
    @Volatile var autoPreamp = true
        private set
    /** イコライザー設定が変わるたびに増える(出力側が係数を作り直す合図) */
    @Volatile var version = 0
        private set

    /**
     * アプリの中の音量(倍率。通常の出力だけ。1 = そのまま)。設定の「細かい音量」をオンにすると、再生画面の音量で
     * 端末の音量より細かく(0.5 dB ごと)変えられる
     */
    @Volatile var appVolume = 1f
    /**
     * 再生の速さ(1 = そのまま。0.5〜2)。音程は変えない。Android の出力(ミキサー)を通すときだけ効き、
     * USB DAC 直接出力・DoP・加工なしの出力では、元の速さのまま鳴らす
     */
    @Volatile var speed = 1f

    /**
     * スリープタイマーのフェードアウト: 音が 0 になる時刻(SystemClock.elapsedRealtime。0 ならフェードしない)。
     * 書き込むときに倍率を求めて掛ける(USB DAC は音に、通常の出力は出力の音量に)
     */
    @Volatile var fadeEndAt = 0L
    const val FADE_MS = 8000L

    /** 今のフェードの倍率(1 = そのまま)。聞こえ方が自然になるよう、残り時間の 2 乗で下げる */
    fun fadeGain(): Double {
        val e = fadeEndAt
        if (e == 0L) return 1.0
        val left = e - android.os.SystemClock.elapsedRealtime()
        if (left >= FADE_MS) return 1.0
        if (left <= 0) return 0.0
        val x = left.toDouble() / FADE_MS
        return x * x
    }

    /** 0〜200 の段階(200 = 0 dB、1 段 0.5 dB。0 は消音) → 倍率 */
    fun appVolumeOf(step: Int): Float = if (step <= 0) 0f else Math.pow(10.0, (step - 200) * 0.5 / 20).toFloat()

    /** 画面表示用: ビットパーフェクトで出力中か */
    var bitPerfectActive by mutableStateOf(false)
        private set
    /** 画面表示用: 出力の状態の説明 */
    var outputStatus by mutableStateOf("")
        private set
    /** 画面表示用: DAR が効いているときの中身(どう変換して、実際に何で送っているか)。効いていなければ "" */
    var darInfo by mutableStateOf("")
        private set
    /** 画面表示用: DAR が設定どおりにできなかったときの注意(赤字で出す)。なければ "" */
    var darWarn by mutableStateOf("")
        private set


    /**
     * イコライザーを調整している間か(調整の画面を開いている間)。この間は、出力に先に書きためる量を短くして、
     * 変えた音がすぐ聞こえるようにする(ふだんは途切れにくいよう、約 1.5 秒分を書きためている)
     */
    @Volatile var eqLive = false
        private set
    private var eqLiveUsers = 0

    fun eqLiveAcquire() = synchronized(this) { eqLiveUsers++; eqLive = true }
    fun eqLiveRelease() = synchronized(this) { eqLiveUsers = (eqLiveUsers - 1).coerceAtLeast(0); eqLive = eqLiveUsers > 0 }

    /** 調整している間に、先に書きためる長さ(ミリ秒) */
    const val EQ_LIVE_MS = 150

    fun setEq(enabled: Boolean, b: List<EqBand>, preamp: Float, auto: Boolean) {
        if (b != bands) maxBoost = ParamEq.maxBoostDb(b)
        eqEnabled = enabled
        bands = b.toList()
        preampDb = preamp
        autoPreamp = auto
        version++
    }

    /** USB DAC を独自ドライバーで直接動かすか */
    @Volatile var wantUsbDirect = false
        private set

    /** 出力方式: 0 = 通常, 2 = ビットパーフェクト(USB DAC 直接出力) */
    fun setOutputMode(mode: Int) {
        wantUsbDirect = mode == 2
    }

    /** DSD の出力方法: 0 = 自動(ネイティブ → DoP → PCM 変換), 1 = DoP を使う(ネイティブを使わない), 2 = 常に PCM に変換 */
    @Volatile var dsdMode = 0
    /** ネイティブ DSD のバイト順を逆にする(DAC によって必要) */
    @Volatile var dsdSwap = false
    /** 内蔵 DAC(イヤホンジャックなど)に DoP で DSD を送ってみるか(実験的。USB DAC 直接出力のときは使わない) */
    @Volatile var builtinDop = false

    /** DAR: 0 = オフ, 1 = PCM アップサンプリング, 2 = DSD に変換(USB DAC 直接出力のときだけ使う) */
    @Volatile var darMode = 0
    /** DAR の PCM アップサンプリングの上限: 0 = DAC の最大, 1 = 2 倍, 2 = 4 倍, 3 = 8 倍, 4 = 16 倍(44.1 / 48 kHz に対して) */
    @Volatile var darPcm = 0
    /** DAR の DSD 変換の周波数: 0 = DSD64, 1 = DSD128, 2 = DSD256 */
    @Volatile var darDsd = 0
    /** DAR の DSD 変換で、48 kHz 系の音源を 48 kHz 系の DSD のまま送るか(false なら 44.1 kHz 系の DSD に合わせる) */
    @Volatile var darDsd48 = false
    /** この端末で間に合う DSD 変換の上限(DSD64 なら 64。0 なら制限なし。変換が追いつかなかったときに下げる) */
    @Volatile var darDsdLimit = 0
    /** DAR の PCM アップサンプリングを整数倍だけで行うか(通常の出力) */
    @Volatile var darInteger = true

    /** 通常の出力で、その周波数の AudioTrack を作れるか(出力先の id と周波数ごとに、試した結果を覚えておく) */
    internal val rateProbe = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /** DAR の PCM アップサンプリングで目指す周波数の上限(DAR を使わないなら 0) */
    fun darMaxRate(srcRate: Int): Int {
        if (darMode != 1) return 0
        val mul = intArrayOf(0, 2, 4, 8, 16).getOrElse(darPcm) { 0 }
        if (mul == 0) return Int.MAX_VALUE
        val family = when {
            srcRate % 44100 == 0 -> 44100
            srcRate % 48000 == 0 -> 48000
            else -> srcRate
        }
        return family * mul
    }

    /** 選ばれている出力先(OutputDevices の key。空なら自動) */
    @Volatile var preferredKey = ""

    /** 画面表示用: 今の出力先 */
    var output by mutableStateOf<OutputDevice?>(null)
        private set

    internal fun setOutput(d: OutputDevice?) {
        main.post { output = d }
    }

    /** 今の通常の出力で、バッファが空になった回数(Android 7 から。USB DAC 直接出力では数えない) */
    @Volatile var underruns = 0
        internal set

    /** 画面表示用: 実際に開いた出力の中身(シグナルパスの図に使う)。出力が無ければ null */
    var chain by mutableStateOf<OutChain?>(null)
        private set

    internal fun setChain(c: OutChain?) {
        main.post { chain = c }
    }

    /** 音量キーなどで DAC の音量が変わったときに呼ばれる(設定に保存するため) */
    @Volatile var onUsbVolume: ((Int) -> Unit)? = null

    /** クリップを防ぐために自動で下げる分も含めた、全体の音量(倍率) */
    fun preampGain(): Float {
        val auto = if (autoPreamp) max(0f, maxBoost) else 0f
        return 10.0.pow((preampDb - auto) / 20.0).toFloat()
    }


    /** アプリのログへの出力先(MainViewModel が設定する) */
    @Volatile var logger: ((String) -> Unit)? = null

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    internal fun log(msg: String) {
        val l = logger ?: return
        main.post { runCatching { l("[audio] $msg") } }
    }

    internal fun report(active: Boolean, status: String, dar: String = "", warn: String = "") {
        main.post {
            bitPerfectActive = active
            outputStatus = status
            darInfo = dar
            darWarn = warn
        }
    }

    /** ビットレートの表示(1 秒あたりのビット数から。10 Mbps 以上は Mbps で) */
    fun bitrateText(bitsPerSec: Long): String =
        if (bitsPerSec >= 10_000_000) "%.1f Mbps".format(java.util.Locale.US, bitsPerSec / 1e6)
        else "${bitsPerSec / 1000} kbps"

    fun encName(enc: Int): String = when (enc) {
        AFormat.ENCODING_PCM_8BIT -> "8bit"
        AFormat.ENCODING_PCM_16BIT -> "16bit"
        AFormat.ENCODING_PCM_24BIT_PACKED -> "24bit"
        AFormat.ENCODING_PCM_32BIT -> "32bit"
        AFormat.ENCODING_PCM_FLOAT -> "float"
        254 -> "DSD (FIIO)" // FIIO のプレーヤーだけの番号(FiioDsd)
        31 -> "DSD" // AudioFormat.ENCODING_DSD(新しい Android にだけある)
        else -> "enc$enc"
    }

    /** 出力をすべて手放す(再生終了時) */
    fun release(am: AudioManager, attrs: AudioAttributes) {
        closeUsb()
        report(false, "")
        setOutput(null)
        setChain(null)
    }

    /** 今の出力方式で使わないものだけを手放す */
    fun releaseUnused(am: AudioManager, attrs: AudioAttributes) {
        if (!wantUsbDirect) closeUsb()
    }

    private fun closeUsb() {
        val dac = com.uyatame.ucrt.player.usb.UsbDac
        if (dac.active) {
            // 閉じている間に開き直された場合は閉じない
            val gen = dac.openGen
            Thread({ dac.closeIfGen(gen) }, "usb-dac-close").start()
        }
    }

    fun khz(hz: Int) = when {
        hz <= 0 -> "? kHz"
        hz % 1000 == 0 -> "${hz / 1000} kHz"
        else -> "%.1f kHz".format(java.util.Locale.US, hz / 1000.0)
    }
}

/** PCM エンコーディングごとの 1 サンプルのバイト数(扱えないものは 0) */
fun pcmBytes(enc: Int): Int = when (enc) {
    AFormat.ENCODING_PCM_8BIT -> 1
    AFormat.ENCODING_PCM_16BIT -> 2
    AFormat.ENCODING_PCM_24BIT_PACKED -> 3
    AFormat.ENCODING_PCM_32BIT, AFormat.ENCODING_PCM_FLOAT -> 4
    else -> 0
}

/** PCM の出力先(AudioOutput と、DAR の DSD 変換の出力で共通) */
interface PcmOut {
    /** 入力の周波数(再生位置の計算に使う) */
    val sampleRate: Int
    /** 書き込んだフレーム数(入力の周波数で数える) */
    val framesWritten: Long
    /** 出力に書き込めなくなったか(作り直しが必要) */
    val failed: Boolean
    /** 再生し終えたフレーム数(入力の周波数で数える) */
    fun headFrames(): Long
    fun play()
    fun pause()
    fun release()
    /** src(srcEnc の音声)を書き込む。一時停止中は書き込めるまで待つ。stop() が true を返したら途中でやめる */
    fun write(src: ByteBuffer, srcEnc0: Int, stop: () -> Boolean)

    /**
     * 書き込みの終わり(このあと鳴らし切るのを待つ前)に呼ぶ。周波数の変換の中に残っている音を出し切る
     * (SoX Resampler は少し遅れて出すので、出し切らないと再生位置が書いた分に届かない)
     */
    fun flushTail(stop: () -> Boolean) {}

    /**
     * 周波数の変換などが、まとめて計算するために抱え込む音の長さ(ミリ秒。これまでの最大)。
     * この分は書いてあってもまだ DAC へ渡っていないので、生の音ではその分だけ余分に書きためる
     */
    val heldMs: Long get() = 0L

    /** 今書き込んでいる曲の ReplayGain の値 */
    var rg: RgInfo?
}

/** 周波数の変換が抱え込んでいる音の長さを量る(入れた長さと出てきた長さの差の最大) */
internal class HoldMeter {
    private var inFrames = 0L
    private var outFrames = 0L
    @Volatile var maxMs = 0L
        private set

    fun add(inN: Int, inRate: Int, outN: Int, outRate: Int) {
        if (inRate <= 0 || outRate <= 0) return
        inFrames += inN
        outFrames += outN
        val held = inFrames * 1000 / inRate - outFrames * 1000 / outRate
        if (held > maxMs) maxMs = minOf(held, 500L)
    }

    /** 変換の中を空にした(量った最大はそのまま使う) */
    fun drained() { inFrames = 0L; outFrames = 0L }
}

/** 1 サンプルを 32bit 整数(上位詰め)で読む */
internal fun readI32(src: ByteBuffer, enc: Int): Int = when (enc) {
    AFormat.ENCODING_PCM_8BIT -> ((src.get().toInt() and 0xFF) - 128) shl 24
    AFormat.ENCODING_PCM_16BIT -> src.short.toInt() shl 16
    AFormat.ENCODING_PCM_24BIT_PACKED -> {
        val b0 = src.get().toInt() and 0xFF
        val b1 = src.get().toInt() and 0xFF
        val b2 = src.get().toInt()
        ((b2 shl 16) or (b1 shl 8) or b0) shl 8
    }
    AFormat.ENCODING_PCM_32BIT -> src.int
    else -> f2i(src.float)
}

/**
 * PCM を float にまとめて変換する(サンプルごとに形式を判定しないので速い)。
 * 結果はチャンネル交互で outCh チャンネル(入力に無いチャンネルは 1 チャンネル目を写す)。
 * 値は以前の 1 サンプルずつの変換(readI32 / 2^31)と同じになる
 */
internal class PcmToFloat {
    private var bytes = ByteArray(0)

    fun read(src: ByteBuffer, enc: Int, frames: Int, ch: Int, outCh: Int, out: FloatArray) {
        val bps = pcmBytes(enc).takeIf { it > 0 } ?: 2
        val n = frames * ch * bps
        if (bytes.size < n) bytes = ByteArray(n)
        val b = bytes
        src.get(b, 0, n)
        val samples = frames * ch
        // まず入力のチャンネル数のまま、形式ごとの専用ループで変換する
        val dst = if (ch == outCh) out else {
            if (tmp.size < samples) tmp = FloatArray(samples)
            tmp
        }
        val s = 1f / 2147483648f
        var p = 0
        when (if (bps == 2 && enc != AFormat.ENCODING_PCM_16BIT) AFormat.ENCODING_PCM_16BIT else enc) {
            AFormat.ENCODING_PCM_24BIT_PACKED -> for (i in 0 until samples) {
                dst[i] = (((b[p + 2].toInt() shl 16) or ((b[p + 1].toInt() and 0xFF) shl 8) or (b[p].toInt() and 0xFF)) shl 8) * s
                p += 3
            }
            AFormat.ENCODING_PCM_32BIT -> for (i in 0 until samples) {
                dst[i] = ((b[p + 3].toInt() shl 24) or ((b[p + 2].toInt() and 0xFF) shl 16) or
                    ((b[p + 1].toInt() and 0xFF) shl 8) or (b[p].toInt() and 0xFF)) * s
                p += 4
            }
            AFormat.ENCODING_PCM_FLOAT -> for (i in 0 until samples) {
                val x = java.lang.Float.intBitsToFloat(
                    (b[p + 3].toInt() shl 24) or ((b[p + 2].toInt() and 0xFF) shl 16) or
                        ((b[p + 1].toInt() and 0xFF) shl 8) or (b[p].toInt() and 0xFF),
                )
                dst[i] = if (x > 1f) 1f else if (x < -1f) -1f else if (x.isNaN()) 0f else x
                p += 4
            }
            AFormat.ENCODING_PCM_8BIT -> for (i in 0 until samples) {
                dst[i] = (((b[p].toInt() and 0xFF) - 128) shl 24) * s
                p += 1
            }
            else -> for (i in 0 until samples) {
                dst[i] = (((b[p + 1].toInt() shl 8) or (b[p].toInt() and 0xFF)) shl 16) * s
                p += 2
            }
        }
        if (ch == outCh) return
        // チャンネル数を合わせる(足りないチャンネルは 1 チャンネル目を写し、多い分は捨てる)
        var i = 0
        var o = 0
        for (f in 0 until frames) {
            for (c in 0 until outCh) out[o + c] = dst[i + if (c < ch) c else 0]
            i += ch
            o += outCh
        }
    }

    private var tmp = FloatArray(0)
}

/**
 * float(-1〜1)を、DAC に送るサンプル(slot バイト、リトルエンディアン、上位詰め)にまとめて書く。
 * 値は以前の 1 サンプルずつの変換(f2i → putSlot)と同じになる。書き終えた位置を返す
 */
internal fun floatToSlots(src: FloatArray, n: Int, gain: Float, slot: Int, dst: ByteArray, o0: Int, dither: Tpdf? = null, bits: Int = slot * 8): Int {
    var o = o0
    when (slot) {
        // 16 bit: 計算で細かい値になった音を丸めるので、ディザーを掛ける(丸めのひずみを、ごく小さな雑音に変える)
        2 -> for (i in 0 until n) {
            val v = quantize16(src[i], gain, dither)
            dst[o] = v.toByte(); dst[o + 1] = (v shr 8).toByte()
            o += 2
        }
        // 24 bit・32 bit: DAC のビット数(bits)のいちばん近い値に丸める(以前は 32 bit に丸めてから下の桁を捨てていたので、
        // 24 bit の DAC では切り捨てになり、値が少し下へずれてひずみが残っていた)。
        // 計算していない音(24 bit の音源をそのまま)は、丸めても元の値のままなのでビットパーフェクトは変わらない
        3 -> for (i in 0 until n) {
            val v = roundToBits(src[i].toDouble() * gain, minOf(bits, 24))
            dst[o] = (v shr 8).toByte(); dst[o + 1] = (v shr 16).toByte(); dst[o + 2] = (v shr 24).toByte()
            o += 3
        }
        else -> for (i in 0 until n) {
            val v = roundToBits(src[i].toDouble() * gain, bits)
            dst[o] = v.toByte(); dst[o + 1] = (v shr 8).toByte(); dst[o + 2] = (v shr 16).toByte(); dst[o + 3] = (v shr 24).toByte()
            o += 4
        }
    }
    return o
}

/**
 * -1〜1 の値を、bits ビット(17〜32)の最も近い値に丸めて、32 bit の上位に詰めた整数にする(下の桁は 0)。範囲の外は端に収める。
 * DAC が 24 bit なら 24 bit で丸める(32 bit で丸めてから下を捨てると、切り捨てになって値が下へずれる)
 */
internal fun roundToBits(x: Double, bits: Int): Int {
    if (x == 0.0) return 0
    val b = bits.coerceIn(17, 32)
    val scale = (1L shl (b - 1)).toDouble()
    var r = Math.round(x * scale)
    val max = (1L shl (b - 1)) - 1
    if (r > max) r = max else if (r < -max - 1) r = -max - 1
    return (r shl (32 - b)).toInt()
}

internal fun f2i(f: Float): Int = (f.toDouble() * 2147483648.0).roundToLong().coerceIn(-2147483648L, 2147483647L).toInt()

/**
 * 音声の出力先。次のどれかで出力する。
 * - USB DAC 直接出力(独自ドライバー。Android の音声機能を通さない)
 * - Android のビットパーフェクト出力(Android 14 以降)
 * - 通常の出力(イコライザーを通して float で出力)
 * 入力は 8 / 16 / 24 / 32 bit 整数と float のどれでも受け付ける。
 */
class AudioOutput(
    ctx: Context,
    private val attrs: AudioAttributes,
    override val sampleRate: Int,
    val channels: Int,
    srcBits: Int,
    /** 一切加工せずに出力できる場合だけ使う(DoP 用)。できたかは exactOk で分かる */
    private val exact: Boolean = false,
    /** DAR の PCM アップサンプリングを使ってよいか(DSD を変換した音などには使わない) */
    dar: Boolean = false,
    /** 最初の曲の ReplayGain の値(ギャップレスで次の曲に移ったら rg を差し替える) */
    rg: RgInfo? = null,
    /** イコライザーを掛けない(エージングの音など。音量は掛ける) */
    private val noEq: Boolean = false,
) : PcmOut {
    /** 今書き込んでいる曲の ReplayGain の値。掛ける倍率は設定(ReplayGain.mode など)から毎回求める(設定の変更がすぐ効くように) */
    @Volatile override var rg: RgInfo? = rg
    /** USB DAC に直接出しているか */
    val usbDirect: Boolean get() = dac != null
    /** 加工せずに出力しているか(画面表示用) */
    val bitPerfect: Boolean
    /** exact を指定したとき、加工なしの出力を確保できたか */
    val exactOk: Boolean
    private val outEnc: Int
    private val track: AudioTrack?
    private val dac: com.uyatame.ucrt.player.usb.DacFormat?
    private val dacSession: Int
    private val up: Upsampler?
    private val upFactor: Int
    /** 複数のコアでアップサンプリングするときの流れ作業(使わなければ null) */
    private val pipe: UpsamplePipeline?
    /** DAR(通常の出力): 整数倍で上げたあと、出力先の周波数に合わせる変換(44.1 kHz の系統 → 48 kHz の系統。不要なら null) */
    private val frac: RationalResampler?
    /** SoX Resampler で変換するとき(設定で選んでいて、部品があるとき)は、up・frac・pipe の代わりにこれを使う */
    private var sox: FloatResampler? = null
    private val soxLock = Any()
    /** USB DAC へ SoX で変換した音を送ったときに掛けた倍率(出し切るときに同じ倍率を使う) */
    private var soxUsbGain = 1f
    /** 通常の出力の周波数(DAR で上げていれば上げたあと。USB DAC 直接出力では 0) */
    private val trackRate: Int
    private var fracBuf = FloatArray(0)
    /** 整数倍だけの設定なのに、出力先に合わせて整数倍でない変換をしているか */
    private var forcedFrac = false
    private val eq = ParamEqualizer(sampleRate, channels)
    private val toFloat = PcmToFloat()
    /** 内蔵 DAC への DoP(24bit の整数のまま書く) */
    private var dopDirect = false
    /** 32bit 整数で書くか(FIIO の内蔵 DAC へ 192 kHz を超える PCM を送るとき) */
    private var int32 = false
    /** int32 のまま、再生の速さが変えられた時刻(0 = 変えられていない) */
    private var speedAt = 0L
    private var intBuf = ByteArray(0)
    /** USB DAC 直接出力のときのイコライザー(DAC のチャンネル数で作る) */
    private var usbEq: ParamEqualizer? = null
    private var fbuf = FloatArray(0)
    private var fbuf2 = FloatArray(0)
    private var bbuf = ByteArray(0)
    private val frameTmp = IntArray(8)
    /** 16 bit の DAC へ丸めるときのディザー(書き込むスレッド用と、流れ作業の出力のスレッド用) */
    private val dither = Tpdf()
    private val pipeDither = Tpdf(System.nanoTime() xor 0x5DEECE66DL)
    private var warned = -1
    /** 出力先が変わったときの知らせを受け取るもの(Android 7.0 から。型は AudioRouting.OnRoutingChangedListener) */
    private var routing: Any? = null
    /** 書き込んだフレーム数(再生の終わりを判定する) */
    @Volatile override var framesWritten = 0L
        private set
    /**
     * 通常の出力に書き込めなくなった(音声サーバーの再起動などで AudioTrack が使えなくなった)か。
     * 再生側はこれを見て出力を作り直す
     */
    @Volatile override var failed = false
        private set

    init {
        val usbDac = com.uyatame.ucrt.player.usb.UsbDac
        // 1) ビットパーフェクト(USB DAC 直接出力)
        val darMax = if (dar && !exact) AudioEngine.darMaxRate(sampleRate) else 0
        val d = if (AudioEngine.wantUsbDirect && channels in 1..2) {
            // 送る前に計算するか(イコライザー・ReplayGain・ソフトウェアの音量)。するなら DAC のいちばん細かい形式で送る
            val processed = !exact && ((!noEq && AudioEngine.eqEnabled) || ReplayGain.linear(rg) != 1f || (!usbDac.hwVolume && usbDac.volume() < 100))
            runCatching { usbDac.prepare(sampleRate, channels, srcBits, exact, darMax, processed) }.getOrElse { e ->
                AudioEngine.log("usb dac error: ${e.javaClass.simpleName}: ${e.message}")
                null
            }
        } else null
        if (d != null) {
            dac = d
            dacSession = usbDac.begin()
            upFactor = (d.rate / sampleRate).coerceAtLeast(1)
            frac = null
            trackRate = 0
            val sx = if (upFactor > 1 && !exact) Resamplers.create(sampleRate, d.rate, d.channels) else null
            sox = sx
            up = if (upFactor > 1 && sx == null) Upsampler(upFactor, d.channels) else null
            // 周波数を上げているか(内蔵の変換でも SoX でも)
            val conv = up != null || sx != null
            // コアが 4 つ以上あれば、ステレオのアップサンプリングを段 × 左右ごとのスレッドで同時に計算する
            // (スレッドの数はコアの数まで。UpsamplePipeline.threadsFor を参照)
            val cores = Runtime.getRuntime().availableProcessors()
            pipe = if (up != null && d.channels == 2 && cores >= 4) {
                val slot = d.subslot
                val dbits = d.bits
                val session = dacSession
                var bytes = ByteArray(0)
                UpsamplePipeline(upFactor, UpsamplePipeline.threadsFor(cores)) { buf, n, g ->
                    if (bytes.size < n * 2 * slot) bytes = ByteArray(n * 2 * slot)
                    val len = floatToSlots(buf, n * 2, g, slot, bytes, 0, pipeDither, dbits)
                    // 送れなかった(転送が止まった・DAC が外れた)ときは、曲が勝手に進まないよう、手放されるまで待つ
                    if (!usbDac.write(session, bytes, len) { released }) while (!released) Thread.sleep(50)
                }.also { AudioEngine.log("upsample: ${it.threadCount} threads on $cores cores") }
            } else null
            track = null
            outEnc = 0
            bitPerfect = !conv
            exactOk = !conv
            val softVol = !usbDac.hwVolume && usbDac.volume() < 100
            val eqOn = !exact && !noEq && AudioEngine.eqEnabled
            val perfect = !conv && !softVol && !eqOn && ReplayGain.linear(rg) == 1f
            val title = when {
                perfect -> S(R.string.bit_perfect)
                eqOn && !conv -> S(R.string.usb_dac_direct_output_equalizer)
                conv && darMax > 0 -> S(R.string.dar_pcm_upsampling)
                conv -> S(R.string.usb_dac_direct_output_upsampled)
                else -> S(R.string.usb_dac_direct_output_software)
            }
            val darText = if (conv && darMax > 0) {
                "DAR · PCM ×$upFactor" + (sx?.let { " (${it.label})" } ?: "") + " · ${khz(sampleRate)} → ${khz(d.rate)} / ${d.bits} bit · " +
                    AudioEngine.bitrateText(d.rate.toLong() * d.bits * d.channels)
            } else ""
            AudioEngine.report(
                perfect, title + " · ${khz(sampleRate)}" + (if (conv) " → ${khz(d.rate)}" else "") + " / ${d.bits} bit", darText,
                usbDac.capNotice(d.rate),
            )
            AudioEngine.log(
                "output: usb direct ${khz(d.rate)} ${d.channels}ch ${d.bits}bit" + (if (conv) " (x$upFactor" + (sx?.let { ", ${it.label}" } ?: "") + ")" else "") +
                    " vol=${usbDac.volume()}" + if (usbDac.hwVolume) "(usb)" else "(soft)",
            )
            AudioEngine.setChain(
                OutChain(
                    if (exact) OutRoute.USB_DOP else OutRoute.USB, sampleRate, d.rate, d.bits,
                    conv = if (conv) OutConv.PCM else OutConv.NONE, filter = sx?.label.orEmpty(),
                ),
            )
            // 音量を変えられない DAC で、音量が 0 のままだと PCM は無音になる(DSD は音量を掛けないので、DSD では気づけない)
            if (!exact && !usbDac.hwVolume && usbDac.volume() <= 0) AudioEngine.log("usb dac: volume is 0, PCM will be silent")
            AudioEngine.setOutput(
                OutputDevice(
                    OutputDevices.KEY_USB_DIRECT, OutputKind.UsbDirect, usbDac.deviceName() ?: "USB DAC",
                    S(R.string.usb_dac_bit_perfect), usbDac.maxSpec(),
                ),
            )
        } else {
            dac = null
            dacSession = -1
            // DAR の PCM アップサンプリング: 出力先(イヤホンジャックなど)が受け付ける周波数まで、アプリの中で上げてから渡す
            val target = OutputDevices.route(ctx, AudioEngine.preferredKey)
            val darRate = if (dar && !exact && channels in 1..2) normalDarRate(target) else sampleRate
            // 元の周波数が枠組みの上限 (192 kHz) を超えていて AudioTrack を作れないとき (352.8 / 384 kHz など) は、
            // DAR の指定がなくても、出力先が受け付ける周波数へ落として鳴らす (曲を飛ばさない)
            var directFallback = false
            // (加工なしで出すように頼まれたとき(DoP など)は変換しない。作れなければ失敗にして、呼ぶ側が別の出し方を選ぶ)
            val outRate = if (!exact && darRate == sampleRate && channels in 1..2 && !formatRateOk(sampleRate)) {
                directFallback = true
                fallbackRate(target)
            } else darRate
            // 整数倍なら 1 段(Upsampler)で。そうでなければ 2 のべき乗倍で近くまで上げてから、残りを RationalResampler で合わせる
            val nf = if (outRate % sampleRate == 0) outRate / sampleRate
            else Integer.highestOneBit((outRate / sampleRate).coerceAtLeast(1))
            upFactor = nf
            trackRate = outRate
            // SoX Resampler を選んでいれば、整数倍かどうかに関わらず 1 回で出力の周波数にする
            val sx = if (outRate != sampleRate && !exact && channels in 1..2) Resamplers.create(sampleRate, outRate, channels) else null
            sox = sx
            up = if (nf > 1 && sx == null) Upsampler(nf, channels) else null
            // 周波数を下げるとき(直接出せない 384 kHz を 48 kHz にするなど)は、下げる割合に合わせてフィルターを長くする
            // (短いままだと、出力のナイキスト周波数より上の音が折り返して聞こえる帯域に戻ってくる)
            frac = if (sx == null && outRate != sampleRate * nf) {
                val ratio = (sampleRate * nf + outRate - 1) / outRate
                RationalResampler(sampleRate * nf, outRate, channels, taps = 24 * ratio.coerceIn(1, 16))
            } else null
            val cores = Runtime.getRuntime().availableProcessors()
            pipe = if (up != null && channels == 2 && cores >= 4) {
                UpsamplePipeline(nf, UpsamplePipeline.threadsFor(cores)) { buf, n, _ -> writeFrac(buf, n) }
                    .also { AudioEngine.log("upsample: ${it.threadCount} threads on $cores cores") }
            } else null
            if (AudioEngine.wantUsbDirect && channels > 2) {
                AudioEngine.report(false, S(R.string.multichannel_source_using_standard_output))
                runCatching { usbDac.close(reattach = true) }
            }
            val stereo = if (channels == 1) AFormat.CHANNEL_OUT_MONO else AFormat.CHANNEL_OUT_STEREO
            // 1.6) FIIO のプレーヤーの内蔵 DAC へ、192 kHz を超える PCM を整数で(作れなければ、下の通常の出力)
            val high = if (exact) 0 else highEnc(outRate, target)
            val highTrack: AudioTrack? = if (high == 0) null else runCatching {
                build(rawFormat(outRate, stereo, high), high, outRate)
            }.onFailure { AudioEngine.log("fiio pcm: cannot create ${khz(outRate)} 32bit (${it.message})") }.getOrNull()
            if (outRate != sampleRate) {
                if (directFallback) {
                    AudioEngine.report(false, S(R.string.output_resampled_to_fit, khz(sampleRate), khz(outRate)))
                    AudioEngine.log(
                        "output: ${khz(sampleRate)} is not a valid track rate; resampling to ${khz(outRate)}" +
                            (frac?.let { " (${it.up}/${it.down})" } ?: "") + " (${target?.name}, type ${target?.type})",
                    )
                } else {
                    val how = (if (frac != null || (sx != null && outRate % sampleRate != 0)) "×%.3f".format(java.util.Locale.US, outRate.toDouble() / sampleRate) else "×$nf") +
                        (sx?.let { " (${it.label})" } ?: "")
                    AudioEngine.report(
                        false,
                        S(R.string.dar_pcm_upsampling) + " · ${khz(sampleRate)} → ${khz(outRate)}",
                        "DAR · PCM $how · ${khz(sampleRate)} → ${khz(outRate)} / 32 bit${if (highTrack != null) "" else " float"} · " +
                            AudioEngine.bitrateText(outRate.toLong() * 32 * channels),
                        if (forcedFrac) {
                            S(R.string.this_output_doesnt_accept_integer, khz(sampleRate), khz(outRate))
                        } else "",
                    )
                    if (sx != null) AudioEngine.log("dar: ${sx.label} ${khz(sampleRate)} -> ${khz(outRate)}")
                    else AudioEngine.log(
                        "dar: normal output x$nf ${khz(sampleRate)} -> ${khz(sampleRate * nf)}" +
                            (frac?.let { " -> ${khz(outRate)} (${it.up}/${it.down})" } ?: "") + " (${target?.name}, type ${target?.type})",
                    )
                }
            } else if (!AudioEngine.wantUsbDirect) AudioEngine.report(false, "")
            // 1.5) 内蔵 DAC への DoP(DoP の出力を頼まれていて、端末が 24bit PCM の直接再生を申告しているとき)。
            // float には変換せず、24bit の整数のまま書く(DoP の目印を壊さないため)
            val dopTrack: AudioTrack? = if (exact && !AudioEngine.wantUsbDirect && channels == 2 && BuiltinDop.canTry(ctx, sampleRate)) {
                runCatching {
                    val f = AFormat.Builder().setSampleRate(sampleRate).setChannelMask(stereo)
                        .setEncoding(AFormat.ENCODING_PCM_24BIT_PACKED).build()
                    val min = AudioTrack.getMinBufferSize(sampleRate, stereo, AFormat.ENCODING_PCM_24BIT_PACKED)
                    if (min <= 0) null else newAudioTrack(attrs, f, maxOf(min * 2, sampleRate * 6))
                }.onFailure { AudioEngine.log("dop: cannot create the 24bit track (${it.javaClass.simpleName}: ${it.message})") }.getOrNull()
            } else null
            val enc = when {
                dopTrack != null -> AFormat.ENCODING_PCM_24BIT_PACKED
                highTrack != null -> high
                else -> AFormat.ENCODING_PCM_FLOAT
            }
            // 2) 通常の出力
            val t = dopTrack ?: highTrack ?: try {
                build(AFormat.Builder().setSampleRate(outRate).setChannelMask(stereo).setEncoding(enc).build(), enc, outRate)
            } catch (e: Exception) {
                // 作れなかった出力の流れ作業のスレッドを止める(残ると動き続ける)
                pipe?.close()
                synchronized(soxLock) { sox?.close(); sox = null }
                // Android 11 以前の通常の出力は 192 kHz までしか扱えない
                if (outRate > 192000 && android.os.Build.VERSION.SDK_INT < 31) {
                    AudioEngine.report(
                        false,
                        S(R.string.this_android_version_cant_play, khz(outRate)),
                    )
                }
                throw e
            }
            // 選ばれている出力先があれば、そこへ出す
            OutputDevices.applyPreferred(ctx, AudioEngine.preferredKey, t)
            // 実際に音が出ている先を画面に出す
            // (出力先が変わったときの知らせは Android 7.0 から)
            if (android.os.Build.VERSION.SDK_INT >= 24) {
                routing = OutputDevices.onRouted(t) { d -> if (!released) AudioEngine.setOutput(d) }
            }
            AudioEngine.setOutput(OutputDevices.selected(ctx, AudioEngine.preferredKey) ?: OutputDevices.defaultDevice(ctx))
            track = t
            AudioEngine.underruns = 0
            com.uyatame.ucrt.player.dsd.FiioDsd.lastMovedAt = 0L
            outEnc = enc
            // DoP のときは、加工しないので加工なしの出力として扱う(画面にもそう出す)
            dopDirect = dopTrack != null
            int32 = highTrack != null
            bitPerfect = dopTrack != null
            exactOk = dopTrack != null
            AudioEngine.setChain(
                OutChain(
                    when { dopTrack != null -> OutRoute.BUILTIN_DOP; highTrack != null -> OutRoute.FIIO_PCM; else -> OutRoute.MIXER },
                    sampleRate, trackRate, when (enc) { AFormat.ENCODING_PCM_FLOAT -> OutChain.FLOAT; AFormat.ENCODING_PCM_24BIT_PACKED -> 24; else -> 32 },
                    conv = if (trackRate != sampleRate) OutConv.PCM else OutConv.NONE, filter = sx?.label.orEmpty(),
                    mixerRate = if (dopTrack != null || highTrack != null) 0
                    else runCatching { AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC) }.getOrDefault(0),
                ),
            )
            OutputDevices.trackText(t)?.let { AudioEngine.log("track: $it") }
            AudioEngine.log(
                "output: ${khz(trackRate)} ${channels}ch ${AudioEngine.encName(outEnc)}" +
                    " mixer",
            )
        }
        scheduleCheck()
    }

    private fun khz(hz: Int) = AudioEngine.khz(hz)

    /**
     * 通常の出力で DAR の PCM アップサンプリングをするときの、出力の周波数。
     * 出力先が受け付ける周波数のうち、設定の上限(DAR の倍率)以下のいちばん高いものにする。
     * 元の周波数の整数倍でなくてもよい(44.1 kHz → 192 kHz など)が、そのときは 2 倍以上に限る。
     * 上げられない(出力先が高い周波数を受け付けない・分からない)ときは元の周波数(上げても Android がまた下げるだけなので)
     */
    private fun normalDarRate(dev: OutputRoute?): Int {
        if (dev != null && AudioEngine.darMode == 2) {
            // DSD への変換は、いまは USB DAC だけ。出力先が DSD を受け付けるかを調べられるよう、形式を残す
            AudioEngine.log("dar: DSD to ${dev.name} (type ${dev.type}) is not supported; ${dev.formats}")
        }
        val max = AudioEngine.darMaxRate(sampleRate)
        if (max <= 0 || dev == null) return sampleRate
        val fiio = com.uyatame.ucrt.player.dsd.FiioDsd
        val listed = dev.rates.toList()
        // (FIIO のプレーヤーでは、申告より高い周波数も受け付ける)
        val rates = if (channels == 2) fiio.pcmRates(listed, dev.type) else listed
        AudioEngine.log("dar: output ${dev.name} (type ${dev.type}) ${dev.formats}")
        // Android 11 以前の通常の出力は 192 kHz まで
        val sdkCap = if (android.os.Build.VERSION.SDK_INT >= 31 || rates.size > listed.size) 768000L else 192000L
        // 倍率の上限は、44.1 kHz の系統から 48 kHz の系統へ移るときは、その分(160/147)だけ広げる(例: ×4 なら 176.4 → 192 kHz まで)
        val maxL = max.toLong()
        // Android 12 以降でも、端末によっては 192 kHz を超える周波数を受け付けないので、実際に受け付けるかも確かめる
        // (Android 7 以前は、出力先の周波数の 2 倍までしか受け付けないなど、一覧どおりには使えない。96 kHz を超えるものは試しに作って確かめる)
        val ok = rates.filter {
            it > sampleRate && it <= sdkCap && runCatching { AFormat.Builder().setSampleRate(it) }.isSuccess &&
                (it <= 96000 || trackAccepts(dev, it))
        }
        val integer = ok.filter { it % sampleRate == 0 && it <= maxL }.maxOrNull()
        val other = ok.filter { it % sampleRate != 0 && it >= sampleRate * 2L && it <= maxL * 160 / 147 }.maxOrNull()
        forcedFrac = false
        return when {
            // 整数倍だけ: 整数倍で上げられればそれ。できない出力先なら、仕方なく出力先の周波数に合わせる(画面に赤字で出す)
            AudioEngine.darInteger -> integer ?: other?.also { forcedFrac = true } ?: sampleRate
            // そうでなければ、出力先が受け付けるいちばん高い周波数
            else -> listOfNotNull(integer, other).maxOrNull() ?: sampleRate
        }
    }

    /** その周波数の AudioFormat を作れるか (枠組みの上限 192 kHz を超えると作れない) */
    private fun formatRateOk(rate: Int): Boolean =
        runCatching {
            AFormat.Builder().setSampleRate(rate).setChannelMask(AFormat.CHANNEL_OUT_STEREO)
                .setEncoding(AFormat.ENCODING_PCM_FLOAT).build()
        }.isSuccess

    /** 直接出せない周波数の代わり (出力先が受け付けるいちばん高い周波数。分からなければ 48 kHz) */
    private fun fallbackRate(dev: OutputRoute?): Int {
        val cands = dev?.rates?.filter { it in 4000..192000 && formatRateOk(it) }.orEmpty()
        return cands.maxOrNull() ?: 48000
    }

    /** FIIO のプレーヤーへ 192 kHz を超える PCM を送るときの形式(FiioDsd.pcmEncoding。当てはまらなければ 0) */
    private fun highEnc(rate: Int, dev: OutputRoute?): Int =
        // (直接の出力では再生の速さを変えられないので、変えているときは使わない)
        if (AudioEngine.speed != 1f) 0 else com.uyatame.ucrt.player.dsd.FiioDsd.pcmEncoding(rate, channels, dev?.type)

    /** 番号で指定した形式の AudioFormat */
    @android.annotation.SuppressLint("WrongConstant")
    private fun rawFormat(rate: Int, mask: Int, enc: Int): AFormat =
        AFormat.Builder().setSampleRate(rate).setChannelMask(mask).setEncoding(enc).build()

    /** 通常の出力で、その周波数の AudioTrack を本当に作れるか(作ってすぐ捨てる。結果は覚えておく) */
    private fun trackAccepts(dev: OutputRoute, rate: Int): Boolean =
        AudioEngine.rateProbe.getOrPut("${dev.id}:$rate:${highEnc(rate, dev)}") {
            val ok = runCatching {
                val mask = AFormat.CHANNEL_OUT_STEREO
                val enc = highEnc(rate, dev).takeIf { it != 0 } ?: AFormat.ENCODING_PCM_FLOAT
                val min = AudioTrack.getMinBufferSize(rate, mask, enc)
                if (min <= 0) return@runCatching false
                val t = newAudioTrack(attrs, rawFormat(rate, mask, enc), min)
                val inited = t.state == AudioTrack.STATE_INITIALIZED
                t.release()
                inited
            }.getOrDefault(false)
            if (!ok) AudioEngine.log("dar: ${khz(rate)} is not accepted by the standard output (${dev.name}, type ${dev.type})")
            ok
        }

    /** DAR(通常の出力): 整数倍で上げた音を、必要なら出力先の周波数に合わせてから書き込む */
    private fun writeFrac(buf: FloatArray, frames: Int, stop: () -> Boolean = { false }) {
        val f = frac
        if (f == null) {
            writeTrack(buf, frames * channels, stop)
            return
        }
        val need = f.maxOut(frames) * channels
        if (fracBuf.size < need) fracBuf = FloatArray(need)
        val n = f.process(buf, frames, fracBuf)
        writeTrack(fracBuf, n * channels, stop)
    }

    private fun build(f: AFormat, enc: Int, rate: Int): AudioTrack {
        val min = AudioTrack.getMinBufferSize(rate, f.channelMask.takeIf { it != 0 } ?: AFormat.CHANNEL_OUT_STEREO, enc)
            .coerceAtLeast(4096)
        val bytesPerFrame = channels * pcmBytes(enc).coerceAtLeast(2)
        // 約 1.5 秒分のバッファ(ほかの処理で読み込みが遅れても途切れないように)。
        // 古い Android では大きなバッファを作れないことがある(192 kHz の float で約 2.3 MB)ので、そのときは小さくして作り直す
        val sizes = listOf(max(min * 2, rate * bytesPerFrame * 3 / 2), max(min * 2, rate * bytesPerFrame / 2), min * 2).distinct()
        var last: Exception? = null
        for ((i, size) in sizes.withIndex()) {
            try {
                val t = newAudioTrack(attrs, f, size)
                if (i > 0) AudioEngine.log("track: created with a smaller buffer ($size bytes)")
                return t
            } catch (e: Exception) {
                last = e
                AudioEngine.log("track: cannot create with $size bytes (${e.javaClass.simpleName}: ${e.message})")
            }
        }
        throw last ?: IllegalStateException("cannot create AudioTrack")
    }

    private val usbDac get() = com.uyatame.ucrt.player.usb.UsbDac

    /** 一時停止中か(通常の出力で、書き込めるまで待つ間隔に使う) */
    @Volatile private var paused = true

    private fun applyFade(t: android.media.AudioTrack) {
        // (32bit 整数の出力では、書き込むときに掛けている。ここでも下げると 2 重になる)
        if (int32) return
        val fd = AudioEngine.fadeGain().toFloat()
        if (fd != appliedFade) {
            appliedFade = fd
            runCatching { t.setVolume(fd) }
        }
    }

    override fun play() {
        paused = false
        if (dac != null) usbDac.setPaused(dacSession, false) else {
            // フェードアウトで下げたまま止めていたら戻す(曲の終わりの、書き終えた分の再生でも聞こえるように)
            track?.let { applyFade(it) }
            runCatching { track?.play() }
        }
    }

    override fun pause() {
        paused = true
        if (dac != null) usbDac.setPaused(dacSession, true) else runCatching { track?.pause() }
    }

    override fun release() {
        released = true
        SpectrumTap.forget(this)
        pipe?.closeAndWait()
        synchronized(soxLock) { sox?.close(); sox = null }
        if (dac != null) {
            usbDac.end(dacSession)
            return
        }
        val t = track ?: return
        if (android.os.Build.VERSION.SDK_INT >= 24) {
            routing?.let { OutputDevices.removeRouted(t, it) }
        }
        runCatching { t.pause() }
        runCatching { t.flush() }
        runCatching { t.release() }
    }

    /** 再生し終えたフレーム数(音源の周波数で数える) */
    override fun headFrames(): Long {
        if (dac != null) {
            // 転送が止まってしまった(DAC が外れたなど)ときは、書いた分を再生済みとみなして先へ進める
            if (!usbDac.streaming) return framesWritten
            return usbDac.played(dacSession) / upFactor
        }
        // 書き込めなくなった出力は進まないので、書いた分を再生済みとみなす(終わりを待ち続けないように)
        if (failed) return framesWritten
        // 再生位置は 32bit で一周する(ギャップレスで長くつなぐと届く)ので、一周した分を足す
        synchronized(this) {
            val raw = runCatching { (track?.playbackHeadPosition ?: 0).toLong() and 0xFFFFFFFFL }
                .getOrElse { return wrapHi + lastRaw }
            if (raw < lastRaw && lastRaw - raw > 0x80000000L) wrapHi += 0x100000000L
            lastRaw = raw
            // DAR で上げているときは、出力の周波数で数えた位置を音源の周波数に戻す
            val pos = wrapHi + raw
            return if (trackRate == sampleRate || trackRate <= 0) pos else pos * sampleRate / trackRate
        }
    }

    private var lastRaw = 0L
    private var wrapHi = 0L
    /** 出力に伝えてある再生の速さ */
    private var appliedSpeed = 1f
    @Volatile private var appliedFade = 1f

    /** 32bit 整数(上位詰め)を DAC の 1 サンプル分のバイトに書く */
    private fun putSlot(v: Int, slot: Int, o: Int) {
        when (slot) {
            2 -> { bbuf[o] = (v shr 16).toByte(); bbuf[o + 1] = (v shr 24).toByte() }
            3 -> { bbuf[o] = (v shr 8).toByte(); bbuf[o + 1] = (v shr 16).toByte(); bbuf[o + 2] = (v shr 24).toByte() }
            else -> { bbuf[o] = v.toByte(); bbuf[o + 1] = (v shr 8).toByte(); bbuf[o + 2] = (v shr 16).toByte(); bbuf[o + 3] = (v shr 24).toByte() }
        }
    }

    /** USB DAC 直接出力への書き込み */
    private fun writeUsb(d: com.uyatame.ucrt.player.usb.DacFormat, src: ByteBuffer, srcEnc: Int, frames: Int, stop: () -> Boolean) {
        // DoP のときは音量を一切掛けない(目印のバイトが壊れるため)。ReplayGain も音量と一緒に掛ける
        // (保存してある音量をまだ受け取っていない・再生を始めた直後の無音は、DAC へ送る側(UsbDac)で掛ける)
        val gain = (if (exact) 1.0 else usbDac.softGain * ReplayGain.linear(rg)) * AudioEngine.fadeGain()
        val slot = d.subslot
        val dch = d.channels
        val up = up
        // イコライザー(ソースダイレクトがオフで、イコライザーを使うとき)。DoP には掛けない
        val useEq = !exact && !noEq && AudioEngine.eqEnabled
        if (up == null && sox == null && !useEq) {
            ensureB(frames * d.frameBytes)
            // 音量を掛けず、チャンネル数と 1 サンプルのバイト数が DAC と同じなら、バイト列はそのまま同じになるので、まとめて写す
            // (下の 1 サンプルずつの変換と結果は同じ。ビットパーフェクトで最もよく通る道を軽くする)
            if (gain == 1.0 && channels == dch && srcEnc != AFormat.ENCODING_PCM_FLOAT && srcEnc != AFormat.ENCODING_PCM_8BIT &&
                pcmBytes(srcEnc) == slot
            ) {
                val n = frames * d.frameBytes
                src.get(bbuf, 0, n)
                pushUsb(n, stop)
                return
            }
            // 16 bit の DAC へ、16 bit より細かい音(24 bit・32 bit・float の音源)や音量を掛けた音を送るときは、
            // 切り捨てずにディザーを掛けて丸める。16 bit の音源をそのまま送るとき(ビットパーフェクト)は、何も足さない
            val requantize16 = slot == 2 && !exact && (gain != 1.0 || srcEnc == AFormat.ENCODING_PCM_FLOAT || pcmBytes(srcEnc) > 2)
            var o = 0
            for (f in 0 until frames) {
                for (c in 0 until channels) frameTmp[c] = readI32(src, srcEnc)
                for (c in 0 until dch) {
                    var v = frameTmp[if (c < channels) c else 0]
                    if (requantize16) {
                        val q = quantize16(v / 2147483648f, gain.toFloat(), dither)
                        bbuf[o] = q.toByte(); bbuf[o + 1] = (q shr 8).toByte()
                        o += 2
                        continue
                    }
                    // 音量・ReplayGain を掛けたときは、DAC のビット数で丸める(以前は掛けた値を 0 の方へ切り捨てていた)
                    if (gain != 1.0) v = roundToBits(v / 2147483648.0 * gain, if (slot == 3) minOf(d.bits, 24) else d.bits)
                    putSlot(v, slot, o)
                    o += slot
                }
            }
            pushUsb(o, stop)
            return
        }
        // イコライザー・アップサンプリング: float で計算してから DAC の形式に戻す
        val inSamples = frames * dch
        if (fbuf.size < inSamples) fbuf = FloatArray(inSamples)
        toFloat.read(src, srcEnc, frames, channels, dch, fbuf)
        var g = gain.toFloat()
        if (useEq) {
            val e = usbEq ?: ParamEqualizer(sampleRate, dch).also { usbEq = it }
            // 版を先に読む(帯域より後に読むと、変更の途中で古い帯域のまま新しい版を覚えてしまう)
            val v = AudioEngine.version
            if (e.version != v) {
                e.update(AudioEngine.bands)
                e.version = v
            }
            e.process(fbuf, inSamples)
            g *= AudioEngine.preampGain()
        }
        val sx = sox
        if (sx != null) {
            soxUsbGain = g
            val n = synchronized(soxLock) { if (sox == null) 0 else sx.process(fbuf, frames) }
            hold.add(frames, sampleRate, n, d.rate)
            val outSamples = n * dch
            ensureB(outSamples * slot)
            val o = floatToSlots(sx.out, outSamples, g, slot, bbuf, 0, dither, d.bits)
            if (o > 0) pushUsb(o, stop)
            return
        }
        val p = pipe
        if (p != null) {
            // 流れ作業に渡す(DAC へ送るのは流れ作業の出力のスレッド)
            p.submit(fbuf, frames, g, stop)
            return
        }
        val outBuf: FloatArray
        val outSamples: Int
        if (up != null) {
            outSamples = inSamples * upFactor
            if (fbuf2.size < outSamples) fbuf2 = FloatArray(outSamples)
            up.process(fbuf, frames, fbuf2)
            outBuf = fbuf2
        } else {
            outSamples = inSamples
            outBuf = fbuf
        }
        ensureB(outSamples * slot)
        val o = floatToSlots(outBuf, outSamples, g, slot, bbuf, 0, dither, d.bits)
        pushUsb(o, stop)
    }

    private val hold = HoldMeter()
    override val heldMs: Long get() = hold.maxMs

    override fun flushTail(stop: () -> Boolean) {
        val sx = sox ?: return
        // 出し切ったあとも続けて書けるように、中を空にしておく(ギャップレスで同じ出力に次の曲を書くとき)
        val n = synchronized(soxLock) { if (sox == null) 0 else sx.drain().also { sx.reset(); hold.drained() } }
        if (n <= 0 || stop()) return
        val d = dac
        if (d != null) {
            val samples = n * d.channels
            ensureB(samples * d.subslot)
            val o = floatToSlots(sx.out, samples, soxUsbGain, d.subslot, bbuf, 0, dither, d.bits)
            if (o > 0) pushUsb(o, stop)
        } else {
            writeTrack(sx.out, n * channels, stop)
        }
    }

    /** DAC へ送る。送れなかった(転送が止まった)ときは、曲が勝手に進まないよう止められるまで待つ */
    private fun pushUsb(n: Int, stop: () -> Boolean) {
        if (usbDac.write(dacSession, bbuf, n, stop)) return
        while (!stop()) Thread.sleep(50)
    }

    /**
     * 音声を書き込む。src は srcEnc の音声。
     * 一時停止中は書き込めるまで待つ。stop() が true を返したら途中でやめる。
     */
    override fun write(src: ByteBuffer, srcEnc0: Int, stop: () -> Boolean) {
        src.order(ByteOrder.LITTLE_ENDIAN)
        var srcEnc = srcEnc0
        var srcBytes = pcmBytes(srcEnc)
        if (srcBytes == 0) {
            if (warned != srcEnc) { AudioEngine.log("unknown PCM encoding $srcEnc, treating as 16bit"); warned = srcEnc }
            srcEnc = AFormat.ENCODING_PCM_16BIT
            srcBytes = 2
        }
        val frameBytes = srcBytes * channels
        val frames = src.remaining() / frameBytes
        val samples = frames * channels
        if (samples <= 0) return
        // イコライザーを調整している間は、鳴っていない分が EQ_LIVE_MS を超えないよう待ってから書く
        // (イコライザーは書くときに掛けるので、書きためが短いほど、変えた音が早く聞こえる)
        // 鳴り始める前(Android は出力の書きためが一杯になるまで鳴らし始めない)や、止まっているときは待たない
        // (待つと、書きためが一杯にならず、いつまでも鳴り始めない)。再生位置が進んでいる間だけ待つ
        if (AudioEngine.eqLive && !exact && !noEq) {
            val limit = sampleRate.toLong() * AudioEngine.EQ_LIVE_MS / 1000
            var lastHead = headFrames()
            var lastMove = System.nanoTime()
            while (!paused && !failed && !stop()) {
                val h = headFrames()
                val now = System.nanoTime()
                if (h != lastHead) { lastHead = h; lastMove = now }
                if (framesWritten - h <= limit || h <= 0L || now - lastMove > 200_000_000L) break
                try { Thread.sleep(3) } catch (_: InterruptedException) { break }
            }
        }
        // スペクトラムアナライザー(表示している間だけ。音には触れない)
        // (DoP は DSD のデータなので、DSD の再生の側で写す)
        if (SpectrumTap.enabled && !exact) SpectrumTap.submit(this, src, srcEnc, frames, channels, sampleRate, framesWritten)
        framesWritten += frames
        val d = dac
        if (d != null) {
            writeUsb(d, src, srcEnc, frames, stop)
            return
        }
        val t = track ?: return
        if (dopDirect) {
            writeDopDirect(t, src, stop)
            return
        }
        // 再生の速さ(変わったときだけ出力に伝える。音程はそのまま)
        val sp = AudioEngine.speed
        if (int32 && sp != 1f) {
            // FIIO の直接の出力では速さを変えられないので、通常の出力で開き直す。ふつうは設定を変えた側(MainViewModel)がすぐに開き直す。
            // 1 秒たっても開き直されないときだけ、書き込みの失敗として開き直す(両方が同時に開き直さないように)
            val now = android.os.SystemClock.elapsedRealtime()
            if (speedAt == 0L) speedAt = now else if (now - speedAt > 1000) { failed = true; return }
        } else {
            speedAt = 0L
            if (sp != appliedSpeed) {
                appliedSpeed = sp
                if (!setTrackSpeed(t, sp)) AudioEngine.log("speed: this output cannot change speed")
            }
        }
        // スリープタイマーのフェードアウト(出力の音量で下げる。変わったときだけ)
        applyFade(t)
        // 通常の出力: float に変換し、イコライザーと音量を通す
        if (fbuf.size < samples) fbuf = FloatArray(samples)
        if (srcEnc == AFormat.ENCODING_PCM_FLOAT) {
            // まとめて読む(1 サンプルずつ読むより速い)
            src.asFloatBuffer().get(fbuf, 0, samples)
            src.position(src.position() + samples * 4)
        } else {
            // 形式ごとの専用ループでまとめて変換する(値は readI32 / 2^31 と同じ)
            toFloat.read(src, srcEnc, frames, channels, channels, fbuf)
        }
        if (AudioEngine.eqEnabled && !noEq) {
            // 版を先に読む(帯域より後に読むと、変更の途中で古い帯域のまま新しい版を覚えてしまう)
            val v = AudioEngine.version
            if (eq.version != v) {
                eq.update(AudioEngine.bands)
                eq.version = v
            }
            eq.process(fbuf, samples)
            val g = AudioEngine.preampGain()
            if (g != 1f) for (k in 0 until samples) fbuf[k] *= g
        }
        // ReplayGain と、アプリの細かい音量(設定の「細かい音量」。端末の音量の段階の間を細かく合わせる)
        val rgGain = ReplayGain.linear(rg) * AudioEngine.appVolume
        if (rgGain != 1f) for (k in 0 until samples) fbuf[k] *= rgGain
        // 3ch 以上(5.1ch など)は、通常の出力ではステレオにまとめて出す
        if (channels > 2) {
            if (mixBuf.size < frames * 2) mixBuf = FloatArray(frames * 2)
            downmix(fbuf, frames, channels, mixBuf)
            writeTrack(mixBuf, frames * 2, stop)
            checkUnderrun(t)
            return
        }
        val sx = sox
        if (sx != null) {
            val n = synchronized(soxLock) { if (sox == null) 0 else sx.process(fbuf, frames) }
            hold.add(frames, sampleRate, n, trackRate)
            if (n > 0) writeTrack(sx.out, n * channels, stop)
            checkUnderrun(t)
            return
        }
        val p = pipe
        if (p != null) {
            // DAR: 流れ作業でアップサンプリング(出力への書き込みは流れ作業の出力のスレッド)
            p.submit(fbuf, frames, 1f, stop)
            return
        }
        val u = up
        if (u != null) {
            val n = samples * upFactor
            if (fbuf2.size < n) fbuf2 = FloatArray(n)
            u.process(fbuf, frames, fbuf2)
            writeFrac(fbuf2, frames * upFactor, stop)
        } else if (frac != null) {
            // 整数倍の段は無く、周波数の変換だけがある場合 (直接出せない高い周波数を落とすときなど)
            writeFrac(fbuf, frames, stop)
        } else {
            writeTrack(fbuf, samples, stop)
        }
        checkUnderrun(t)
    }

    private var mixBuf = FloatArray(0)
    private var mixL: FloatArray? = null
    private var mixR: FloatArray? = null
    private var mixN = 0f
    private var mixNr = 0f

    /**
     * 多チャンネルをステレオにまとめる(Android の並び: 左前・右前・中央・LFE・左後・右後・左横・右横…)。
     * 中央とサラウンドは -3 dB で左右に足し、LFE は使わない。まとめたあとに大きくなりすぎないよう、左右それぞれの係数の合計で割る
     */
    private fun downmix(src: FloatArray, frames: Int, ch: Int, dst: FloatArray) {
        // 係数はチャンネル数だけで決まるので、最初の 1 回だけ作る
        val wl = mixL ?: FloatArray(ch).also { mixL = it }
        val wr = mixR ?: FloatArray(ch).also { mixR = it }
        if (mixN == 0f) {
            val k = 0.70710678f
            for (c in 0 until ch) {
                val side = ChannelLayout.side(c, ch)
                val v = if (c < 2) 1f else k
                if ((side and 1) != 0) wl[c] = v
                if ((side and 2) != 0) wr[c] = v
            }
            mixN = 1f / wl.sum()
            mixNr = 1f / wr.sum()
        }
        val nl = mixN
        val nr = mixNr
        var i = 0
        var o = 0
        for (f in 0 until frames) {
            var l = 0f
            var r = 0f
            for (c in 0 until ch) {
                val v = src[i + c]
                l += v * wl[c]
                r += v * wr[c]
            }
            dst[o] = l * nl
            dst[o + 1] = r * nr
            i += ch
            o += 2
        }
    }

    /** 通常の出力へ書き込む(音割れしないよう ±1 に収める) */
    /** 内蔵 DAC への DoP: 24bit の整数のバイト列を、何も変えずに書く(音量・イコライザー・ReplayGain は掛けない) */
    private var dopBuf = ByteArray(0)
    private fun writeDopDirect(t: AudioTrack, src: ByteBuffer, stop: () -> Boolean) {
        val n = src.remaining()
        if (n <= 0) return
        if (dopBuf.size < n) dopBuf = ByteArray(n)
        src.get(dopBuf, 0, n)
        writeBytes(t, dopBuf, n, stop)
    }

    /** 整数のバイト列を、そのまま書く */
    private fun writeBytes(t: AudioTrack, b: ByteArray, n: Int, stop: () -> Boolean) {
        var off = 0
        while (off < n && !stop() && !failed && !released) {
            // 待たずに書ける分だけ書く(止められたときに、書き込みの待ちでスレッドが残らないように)
            val w = t.write(b, off, n - off, AudioTrack.WRITE_NON_BLOCKING)
            if (w < 0) {
                AudioEngine.log("write error $w (${AudioEngine.encName(outEnc)})")
                failed = true
                return
            }
            if (w == 0) Thread.sleep(if (paused) 50 else 20) else off += w
        }
    }

    private fun writeTrack(buf: FloatArray, samples: Int, stop: () -> Boolean = { false }) {
        val t = track ?: return
        for (k in 0 until samples) {
            val v = buf[k]
            if (v > 1f) buf[k] = 1f else if (v < -1f) buf[k] = -1f else if (v.isNaN()) buf[k] = 0f
        }
        if (int32) {
            // 直接の出力では AudioTrack の音量が効かないことがあるので、フェードアウトはここで掛ける
            val need = samples * 4
            if (intBuf.size < need) intBuf = ByteArray(need)
            val n = floatToSlots(buf, samples, AudioEngine.fadeGain().toFloat(), 4, intBuf, 0, null, 32)
            writeBytes(t, intBuf, n, stop)
            return
        }
        var off = 0
        while (off < samples && !stop() && !failed && !released) {
            // 待たずに書ける分だけ書く。WRITE_BLOCKING だと、一時停止中にバッファが埋まっていると
            // 再開するまで戻らず、その間に止められても(曲の切り替え・シーク)スレッドが終われず、
            // AudioTrack とデコーダーを手放せないまま残ってしまう
            val w = t.write(buf, off, samples - off, AudioTrack.WRITE_NON_BLOCKING)
            if (w < 0) {
                AudioEngine.log("write error $w")
                failed = true
                return
            }
            if (w == 0) Thread.sleep(if (paused) 50 else 20) else off += w
        }
    }

    private var lastUnderrun = 0
    private var underrunCheckAt = 0L

    /** 音の途切れ(バッファが空になった回数)を、増えたときだけログに出す */
    private fun checkUnderrun(t: AudioTrack) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now < underrunCheckAt) return
        underrunCheckAt = now + 2000
        if (android.os.Build.VERSION.SDK_INT < 24) return
        val u = runCatching { t.underrunCount }.getOrDefault(0)
        if (u != lastUnderrun) AudioEngine.underruns = u
        if (u > lastUnderrun) {
            AudioEngine.log("underrun: +${u - lastUnderrun} (total $u)")
            lastUnderrun = u
        }
    }

    private fun ensureB(n: Int) { if (bbuf.size < n) bbuf = ByteArray(n) }

    @Volatile private var released = false

    /** 出力を開いてから 3 秒後の状態をログに出す(音が出ないときの調査用) */
    private fun scheduleCheck() {
        // (進み方は、鳴り始めてからの 1.5 秒で測る)
        var head0 = 0L
        var at0 = 0L
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (!released) { head0 = headFrames(); at0 = android.os.SystemClock.elapsedRealtime() }
        }, 1500)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (released) return@postDelayed
            // (調べている間に別のスレッドが手放すと、例外になることがある。記録のためだけなので無視する)
            runCatching {
            val t = track
            val routed = t?.let { OutputDevices.routedText(it) }
            AudioEngine.log(
                "after 3s: head=${headFrames()} written=$framesWritten" +
                    (if (t != null) " playState=${t.playState} routed=$routed" else " usb-direct streaming=${usbDac.streaming}") +
                    (if (bitPerfect) " bit-perfect" else ""),
            )
            if (t != null) com.uyatame.ucrt.player.dsd.FiioDsd.notePcm(sampleRate, trackRate, outEnc, headFrames() - head0, android.os.SystemClock.elapsedRealtime() - at0)
            }
        }, 3000)
    }
}

