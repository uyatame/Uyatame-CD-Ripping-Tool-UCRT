package com.uyatame.ucrt.airplay

/** AirPlay 1 の ANNOUNCE で届く SDP(音声の形式と鍵) */
internal class ClassicSdp(
    /** 1 パケットのサンプル数 */
    val spf: Int,
    /** FairPlay で包まれた鍵(72 バイト)。暗号化していなければ null */
    val fpKey: ByteArray?,
    val iv: ByteArray?,
    /** RSA で包まれた鍵が付いているか(受けられない) */
    val rsaKey: Boolean,
    /** 送信元の名前(i=) */
    val name: String?,
) {
    companion object {
        /** 読めない・受けられない形式(ALAC 44.1 kHz 16 bit 2ch でない)なら null */
        fun parse(text: String): ClassicSdp? {
            var alac = false
            var spf = 0
            var fp: ByteArray? = null
            var iv: ByteArray? = null
            var rsa = false
            var name: String? = null
            for (raw in text.lineSequence()) {
                val l = raw.trim()
                when {
                    l.startsWith("i=") -> name = l.substring(2).trim().ifEmpty { null }
                    l.startsWith("a=rtpmap:", true) -> alac = l.contains("AppleLossless", true)
                    l.startsWith("a=fmtp:", true) -> {
                        // "96 352 0 16 40 10 14 2 255 0 0 44100"
                        val v = l.substring(7).trim().split(Regex("\\s+")).map { it.toIntOrNull() }
                        if (v.size < 12 || v[3] != 16 || v[7] != 2 || v[11] != 44100) return null
                        // (復号の決まった値。違うものは正しくほどけない)
                        if (v[4] != 40 || v[5] != 10 || v[6] != 14) return null
                        spf = v[1] ?: 0
                    }
                    l.startsWith("a=fpaeskey:", true) -> fp = base64(l.substringAfter(':')) ?: return null
                    l.startsWith("a=aesiv:", true) -> iv = base64(l.substringAfter(':')) ?: return null
                    l.startsWith("a=rsaaeskey:", true) -> rsa = true
                }
            }
            if (!alac || spf !in 1..AirPlayStream.MAX_SPF.toInt()) return null
            return ClassicSdp(spf, fp, iv, rsa, name)
        }

        /** base64(末尾の = は無くてもよい)。読めなければ null。android.util は単体テストで動かないので、自前で読む */
        internal fun base64(s: String): ByteArray? {
            val out = java.io.ByteArrayOutputStream()
            var acc = 0
            var bits = 0
            for (c in s.trim().trimEnd('=')) {
                val v = when (c) {
                    in 'A'..'Z' -> c - 'A'
                    in 'a'..'z' -> c - 'a' + 26
                    in '0'..'9' -> c - '0' + 52
                    '+' -> 62
                    '/' -> 63
                    else -> return null
                }
                acc = ((acc shl 6) or v) and 0xFFFFFF
                bits += 6
                if (bits >= 8) { bits -= 8; out.write((acc shr bits) and 0xFF) }
            }
            return out.toByteArray()
        }
    }
}
