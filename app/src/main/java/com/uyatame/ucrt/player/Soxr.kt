package com.uyatame.ucrt.player

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.NativeLongByReference
import com.sun.jna.ptr.PointerByReference

/**
 * SoX Resampler Library(libsoxr。LGPL-2.1)による周波数の変換。
 * libsoxr.so はビルドのときにリリースから取ってきて APK に入れる(取れなかったビルドでは無いので、available が false になり内蔵の変換を使う)。
 * 呼び出しは JNA(USB DAC の直接出力でも使っている部品)で行う。
 */
object Soxr {
    /** 0 = 使わない(内蔵の変換)、1 = SoX 高品質(HQ、20 bit 相当)、2 = SoX 最高品質(VHQ、28 bit 相当)、3 = SoX 32 bit 精度 */
    @Volatile var mode: Int = 0

    /** 位相: 0 = 直線位相(前後に対称のリンギング)、1 = 中間位相、2 = 最小位相(前に出るリンギングが無い) */
    @Volatile var phase: Int = 0

    /** 急峻なフィルター(通過帯域を広く取る) */
    @Volatile var steep: Boolean = false

    /** libsoxr の recipe の位相・急峻の印(soxr.h の SOXR_INTERMEDIATE_PHASE など) */
    internal fun recipeFlags(phase: Int, steep: Boolean): Int =
        (when (phase) { 1 -> 0x10; 2 -> 0x30; else -> 0x00 }) or (if (steep) 0x40 else 0)

    @Suppress("FunctionName")
    internal interface Lib : Library {
        fun soxr_version(): String
        fun soxr_quality_spec(recipe: NativeLong, flags: NativeLong): QSpec.ByValue
        fun soxr_create(
            inRate: Double, outRate: Double, channels: Int, error: PointerByReference?,
            io: Pointer?, quality: Pointer?, runtime: Pointer?,
        ): Pointer?
        fun soxr_process(
            s: Pointer, input: Pointer?, ilen: NativeLong, idone: NativeLongByReference?,
            output: Pointer, olen: NativeLong, odone: NativeLongByReference,
        ): Pointer?
        fun soxr_clear(s: Pointer): Pointer?
        fun soxr_delete(s: Pointer)
    }

    open class QSpec : Structure() {
        companion object {
            private val FIELDS = listOf("precision", "phase_response", "passband_end", "stopband_begin", "e", "flags")
        }

        @JvmField var precision = 0.0
        @JvmField var phase_response = 0.0
        @JvmField var passband_end = 0.0
        @JvmField var stopband_begin = 0.0
        @JvmField var e: Pointer? = null
        @JvmField var flags = NativeLong(0)

        // 並びは注釈でなくここで返す(リリース版の R8 がクラスの注釈を消すと、JNA が並びを
        // 読めず「does not provide enough names」で作れなくなるため)
        override fun getFieldOrder(): List<String> = FIELDS

        class ByValue : QSpec(), Structure.ByValue
    }

    private val lib: Lib? by lazy {
        runCatching { Native.load("soxr", Lib::class.java) }
            .onSuccess { AudioEngine.log("soxr: loaded ${runCatching { it.soxr_version() }.getOrDefault("?")}") }
            .onFailure { AudioEngine.log("soxr: not available (${it.javaClass.simpleName}: ${it.message})") }
            .getOrNull()
    }

    /** libsoxr が入っていて読み込めるか */
    val available: Boolean get() = lib != null

    /** 版(読み込めなければ null) */
    val version: String? get() = lib?.let { runCatching { it.soxr_version() }.getOrNull() }

    /** 設定で使うことにしていて、部品があれば作る */
    fun create(inRate: Int, outRate: Int, channels: Int): FloatResampler? {
        val m = mode
        if (m == 0) return null
        val l = lib ?: return null
        // soxr の recipe: 4 = 20 bit(HQ)、6 = 28 bit(VHQ)、7 = 32 bit
        val recipe = when { m >= 3 -> 7; m == 2 -> 6; else -> 4 }
        val ph = phase
        val st = steep
        return runCatching {
            // ステレオは、左右を別々の変換にして 2 つのコアで同時に計算する(SoX は各チャンネルを別々に計算するので、結果は同じ。
            // 1 つのコアにかかる重さが半分になり、重い設定でも途切れにくく、コアの周波数を上げずに済む)
            if (channels == 2 && Runtime.getRuntime().availableProcessors() >= 4) {
                val left = SoxrResampler(l, inRate, outRate, 1, recipe, ph, st)
                val right = try { SoxrResampler(l, inRate, outRate, 1, recipe, ph, st) } catch (e: Throwable) { left.close(); throw e }
                StereoSplitResampler(left, right)
            } else {
                SoxrResampler(l, inRate, outRate, channels, recipe, ph, st)
            }
        }
            .onFailure { AudioEngine.log("soxr: cannot create ($inRate -> $outRate): ${it.message}") }
            .getOrNull()
    }

    /** 再生とファイルの変換で、SoX を使えるようにする(アプリの起動時に 1 回) */
    fun install() {
        Resamplers.factory = { i, o, c -> create(i, o, c) }
    }
}

/** libsoxr の 1 つの変換(1 つのスレッドから使う) */
internal class SoxrResampler(
    private val lib: Soxr.Lib,
    private val inRate: Int,
    private val outRate: Int,
    private val channels: Int,
    recipe: Int,
    phase: Int = 0,
    steep: Boolean = false,
) : FloatResampler {
    private var h: Pointer?
    private var inMem = Memory(4L * channels * 4096)
    private var outMem = Memory(4L * channels * 8192)
    private val idone = NativeLongByReference()
    private val odone = NativeLongByReference()
    override var out = FloatArray(0)
        private set
    override val label = (when { recipe >= 7 -> "SoX 32bit"; recipe >= 6 -> "SoX VHQ"; else -> "SoX HQ" }) +
        (when (phase) { 1 -> " IP"; 2 -> " MP"; else -> "" }) + (if (steep) " steep" else "")

    init {
        val q = lib.soxr_quality_spec(NativeLong((recipe or Soxr.recipeFlags(phase, steep)).toLong()), NativeLong(0))
        q.write()
        val err = PointerByReference()
        h = lib.soxr_create(inRate.toDouble(), outRate.toDouble(), channels, err, null, q.pointer, null)
        if (h == null) throw IllegalStateException(err.value?.getString(0) ?: "soxr_create failed")
    }

    private fun ensureOut(frames: Int) {
        val need = frames * channels
        if (out.size < need) out = FloatArray(maxOf(need, out.size * 2))
    }

    /** 出力の入れ物の大きさ(フレーム) */
    private val outCap: Long get() = outMem.size() / (4L * channels)

    override fun process(input: FloatArray, frames: Int): Int {
        val s = h ?: return 0
        if (frames <= 0) return 0
        val bytes = 4L * channels * frames
        if (inMem.size() < bytes) inMem = Memory(bytes)
        inMem.write(0, input, 0, frames * channels)
        // 出力は入力の割合より少し多めに(中にたまっていた分がまとめて出ることがある)
        val want = (frames.toLong() * outRate / inRate + 64).coerceAtLeast(256)
        if (outCap < want) outMem = Memory(4L * channels * want)
        var used = 0L
        var n = 0
        while (true) {
            val left = frames - used
            lib.soxr_process(
                s, inMem.share(used * 4 * channels), NativeLong(left), idone, outMem, NativeLong(outCap), odone,
            )?.let { throw IllegalStateException(it.getString(0)) }
            used += idone.value.toLong()
            n = take(n, odone.value.toInt())
            // 入力を使い切り、出力も満杯でなければ終わり
            if (used >= frames && odone.value.toLong() < outCap) break
            if (idone.value.toLong() == 0L && odone.value.toLong() == 0L) break
        }
        return n
    }

    /** 出力の入れ物から out の続き(n フレーム目から)へ写す */
    private fun take(n: Int, got: Int): Int {
        if (got <= 0) return n
        ensureOut(n + got)
        outMem.read(0, out, n * channels, got * channels)
        return n + got
    }

    override fun drain(): Int {
        val s = h ?: return 0
        var n = 0
        while (true) {
            lib.soxr_process(s, null, NativeLong(0), null, outMem, NativeLong(outCap), odone)
                ?.let { throw IllegalStateException(it.getString(0)) }
            val got = odone.value.toInt()
            n = take(n, got)
            if (got.toLong() < outCap) break
        }
        return n
    }

    override fun reset() {
        h?.let { lib.soxr_clear(it) }
    }

    override fun close() {
        h?.let { lib.soxr_delete(it) }
        h = null
    }
}

/**
 * ステレオの変換を、左右それぞれの変換(1 チャンネル)に分けて、左は助けのスレッド・右は呼んだスレッドで同時に計算する。
 * 左右の変換は同じ設定なので、同じ入力からは同じ数のフレームが出てくる(念のため少ない方に合わせる)。
 * 呼び出しは 1 つのスレッドから(SoxrResampler と同じ)
 */
internal class StereoSplitResampler(
    private val left: FloatResampler,
    private val right: FloatResampler,
) : FloatResampler {
    override val label: String = left.label + " ×2"
    override var out = FloatArray(0)
        private set

    private var inL = FloatArray(0)
    private var inR = FloatArray(0)
    private val lock = Object()
    /** 助けのスレッドにさせる仕事(null なら待つ) */
    private var job: (() -> Int)? = null
    private var jobResult = 0
    private var jobError: Throwable? = null
    private var jobDone = false
    @Volatile private var closed = false

    private val worker = Thread({
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO) }
        while (true) {
            val j = synchronized(lock) {
                while (job == null && !closed) lock.wait()
                if (closed) null else job
            } ?: break
            var r = 0
            var err: Throwable? = null
            try { r = j() } catch (t: Throwable) { err = t }
            synchronized(lock) {
                job = null
                jobResult = r
                jobError = err
                jobDone = true
                lock.notifyAll()
            }
        }
    }, "soxr-left").apply {
        isDaemon = true
        start()
    }

    /** 左を助けのスレッドで、右をこのスレッドで計算して、両方が終わるのを待つ。左右のフレーム数を返す */
    private fun both(l: () -> Int, r: () -> Int): Pair<Int, Int> {
        if (closed) return 0 to 0
        synchronized(lock) {
            jobDone = false
            jobError = null
            job = l
            lock.notifyAll()
        }
        var rn = 0
        var rErr: Throwable? = null
        try { rn = r() } catch (t: Throwable) { rErr = t }
        // (途中で割り込まれても、左の計算が終わるまで待つ。先に抜けると、計算中の SoX を片付けてしまうことがある)
        var interrupted = false
        val ln = synchronized(lock) {
            while (!jobDone && !closed) try { lock.wait() } catch (_: InterruptedException) { interrupted = true }
            if (interrupted) Thread.currentThread().interrupt()
            jobError?.let { throw it }
            jobResult
        }
        rErr?.let { throw it }
        return ln to rn
    }

    private fun interleave(ln: Int, rn: Int): Int {
        val n = minOf(ln, rn)
        if (out.size < n * 2) out = FloatArray(maxOf(n * 2, out.size * 2))
        val lo = left.out
        val ro = right.out
        var k = 0
        for (i in 0 until n) {
            out[k] = lo[i]
            out[k + 1] = ro[i]
            k += 2
        }
        return n
    }

    override fun process(input: FloatArray, frames: Int): Int {
        if (frames <= 0) return 0
        if (inL.size < frames) { inL = FloatArray(frames); inR = FloatArray(frames) }
        var k = 0
        for (i in 0 until frames) {
            inL[i] = input[k]
            inR[i] = input[k + 1]
            k += 2
        }
        val (ln, rn) = both({ left.process(inL, frames) }, { right.process(inR, frames) })
        return interleave(ln, rn)
    }

    override fun drain(): Int {
        val (ln, rn) = both({ left.drain() }, { right.drain() })
        return interleave(ln, rn)
    }

    override fun reset() {
        left.reset()
        right.reset()
    }

    override fun close() {
        synchronized(lock) {
            closed = true
            lock.notifyAll()
        }
        // 助けのスレッドが計算を終えてから片付ける(計算中に SoX を消すと、アプリごと落ちる)
        var interrupted = false
        while (worker.isAlive) try { worker.join() } catch (_: InterruptedException) { interrupted = true }
        if (interrupted) Thread.currentThread().interrupt()
        left.close()
        right.close()
    }
}
