package com.uyatame.ucrt.airplay

import android.media.MediaCodec
import android.media.MediaFormat

/**
 * AAC-LC(44.1 kHz・2ch)の 1 パケットを、端末のデコーダー(MediaCodec)で PCM にする。
 * AirPlay 2 のバッファ再生は、たいてい AAC で送られてくる(ct=4)。
 * パケットは ADTS のヘッダーが無い生の AAC なので、AudioSpecificConfig(csd-0)を渡す
 */
internal class AacPacketDecoder(private val spf: Int) : PacketDecoder {
    private val codec: MediaCodec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    private val info = MediaCodec.BufferInfo()
    private var pts = 0L
    /** デコーダーが出すチャンネル数(1 なら 2 ch に広げる) */
    private var outChannels = 2

    init {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 44100, 2)
        // AAC-LC・44.1 kHz・2ch の AudioSpecificConfig(1024 サンプル/フレーム)
        fmt.setByteBuffer("csd-0", java.nio.ByteBuffer.wrap(byteArrayOf(0x12, 0x10)))
        fmt.setInteger(MediaFormat.KEY_IS_ADTS, 0)
        try {
            codec.configure(fmt, null, null, 0)
            codec.start()
        } catch (e: Exception) {
            runCatching { codec.release() }
            throw e
        }
    }

    override fun decode(payload: ByteArray): ByteArray? {
        var out: java.io.ByteArrayOutputStream? = null
        // 入れる場所が空くまで、出てきた分を取り出しながら待つ(空かないまま捨てると、音が欠け、時刻もずれる)
        var queued = false
        for (attempt in 0 until 20) {
            val inIdx = codec.dequeueInputBuffer(5_000)
            if (inIdx >= 0) {
                val buf = codec.getInputBuffer(inIdx) ?: break
                buf.clear()
                val n = minOf(payload.size, buf.remaining())
                buf.put(payload, 0, n)
                codec.queueInputBuffer(inIdx, 0, n, pts, 0)
                pts += spf * 1_000_000L / 44100
                queued = true
                break
            }
            out = drain(out)
        }
        if (!queued) throw IllegalStateException("AAC decoder did not accept input")
        return drain(out)?.toByteArray()
    }

    /** 出てきた分をまとめて取り出す(遅れて出る・2 つ同時に出ることがある) */
    private fun drain(into: java.io.ByteArrayOutputStream?): java.io.ByteArrayOutputStream? {
        var out = into
        while (true) {
            val outIdx = codec.dequeueOutputBuffer(info, 0)
            if (outIdx < 0) {
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    outChannels = runCatching { codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(2)
                    continue
                }
                if (outIdx == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) continue
                break
            }
            val ob = codec.getOutputBuffer(outIdx)
            if (ob != null && info.size > 0) {
                ob.position(info.offset)
                ob.limit(info.offset + info.size)
                var bytes = ByteArray(info.size)
                ob.get(bytes)
                if (outChannels == 1) {
                    // 1 ch: 同じ音を左右に
                    val st = ByteArray(bytes.size * 2)
                    for (i in 0 until bytes.size / 2) {
                        st[i * 4] = bytes[i * 2]; st[i * 4 + 1] = bytes[i * 2 + 1]
                        st[i * 4 + 2] = bytes[i * 2]; st[i * 4 + 3] = bytes[i * 2 + 1]
                    }
                    bytes = st
                }
                if (out == null) out = java.io.ByteArrayOutputStream(bytes.size * 2)
                out.write(bytes)
            }
            codec.releaseOutputBuffer(outIdx, false)
        }
        return out
    }

    override fun close() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
    }
}
