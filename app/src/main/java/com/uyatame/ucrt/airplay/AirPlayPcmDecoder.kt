package com.uyatame.ucrt.airplay

import com.uyatame.ucrt.player.PcmDecoder

/**
 * AirPlay 受信を UCRT の再生パイプラインへ渡すための PcmDecoder (Phase 3)。
 * ネットワーク側がデコードした PCM フレームをキューから 1 つずつ取り、
 * チャンネル別の IntArray に直して返す。データが来ていない間は無音の
 * ブロックを返して再生を止めない (ライブ受信なので「終わり」は無い)。
 * PlayerController への実際の接続は Phase 4 で行う。
 */
internal class AirPlayPcmDecoder(
    private val frames: AirPlayStream.FrameQueue,
    private val frameSamples: Int = 352,
    /** 鳴らし始める(鳴らし直す)までにためるフレーム数 */
    private val prebufferFrames: Int = PREBUFFER_FRAMES,
) : PcmDecoder {

    override val sampleRate: Int = 44100
    override val channels: Int = 2
    override val bitsPerSample: Int = 16

    /** ライブ受信なので全体の長さは不明 (0 = 不明)。 */
    override val totalSamples: Long = 0

    override var samples: Array<IntArray> = Array(channels) { IntArray(frameSamples) }
        private set

    override var blockSize: Int = 0
        private set

    override var frameSample: Long = 0
        private set

    @Volatile
    private var closed = false

    /** 送信側の音量 (SET_PARAMETER volume:) を反映する倍率。1.0 が等倍。 */
    @Volatile
    var gain: Double = 1.0

    private var delivered = 0L
    /** ためている途中か(始めたとき・音が途切れたあと)。少したまるまで無音を出す */
    private var buffering = true
    private var underruns = 0L
    private var trimming = false
    private var trimmed = 0L

    override fun open() {
        // キューはネットワーク側が既に流しているので、ここでは何もしない。
    }

    /** 受信の終了 (TEARDOWN や画面を閉じたとき) に呼ぶ。次から false を返す。 */
    fun close() {
        closed = true
    }

    /** 1 フレームの長さ(ミリ秒。352 サンプルなら約 8ms) */
    private val frameMs = (frameSamples * 1000L / sampleRate).coerceAtLeast(1)

    /** 無音を 1 フレーム出す */
    private fun silence(): Boolean {
        for (chArr in samples) chArr.fill(0)
        blockSize = frameSamples
        frameSample = delivered
        delivered += frameSamples
        return true
    }

    override fun decodeNext(): Boolean {
        if (closed) return false
        // ためている途中: 少したまる(PREBUFFER_FRAMES)まで、1 フレームの時間ずつ待ちながら無音でつなぐ
        // (少しずつ届くたびに鳴らすと、すぐまた足りなくなって、ブツブツ途切れるため)
        if (buffering) {
            if (frames.size() < prebufferFrames) {
                try { Thread.sleep(frameMs) } catch (e: InterruptedException) { return false }
                if (closed) return false
                if (frames.size() < prebufferFrames) return silence()
            }
            buffering = false
        }
        // 遅延を小さく保つ: たまりすぎていたら(TRIM_ABOVE より多い)、目安(TRIM_TO)まで 1 回に 1 フレームずつ捨てる
        // (送信側と出力の時計のずれや、無音でつないだ分で、遅延が少しずつ増えていくのを戻す)
        if (frames.size() > TRIM_ABOVE) trimming = true
        if (trimming) {
            if (frames.size() > TRIM_TO) { frames.poll(0); trimmed++ } else trimming = false
        }
        val frame = frames.poll(frameMs * 4)
        if (frame == null) {
            if (closed) return false
            // 音が途切れた(届くのが遅れている): 無音でつなぎ、またためてから鳴らす
            underruns++
            buffering = true
            return silence()
        }
        val n = minOf(frameSamples, frame.size / (channels * 2))
        val g = gain
        for (i in 0 until n) {
            for (c in 0 until channels) {
                val o = (i * channels + c) * 2
                var v = (frame[o].toInt() and 0xFF) or (frame[o + 1].toInt() shl 8)
                if (g != 1.0) v = (v * g).toInt().coerceIn(-32768, 32767)
                samples[c][i] = v
            }
        }
        blockSize = n
        frameSample = delivered
        delivered += n
        return true
    }

    companion object {
        /** 鳴らし始める(鳴らし直す)までにためるフレーム数(約 0.1 秒) */
        const val PREBUFFER_FRAMES = 12
        /** これより多くたまったら、遅延を戻し始める(約 0.4 秒) */
        const val TRIM_ABOVE = 50
        /** 遅延を戻すときの目安(約 0.2 秒) */
        const val TRIM_TO = 25
    }

    override fun seekSample(target: Long) {
        // ライブ受信ではシークできないので何もしない。
    }
}
