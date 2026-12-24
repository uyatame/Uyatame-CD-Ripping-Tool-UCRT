package com.uyatame.ucrt

/** 上限(max バイト)までを読む。上限を超えるなら null(巨大なファイルで、メモリを使い切らないため) */
internal fun readAtMost(input: java.io.InputStream, max: Int): ByteArray? {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var total = 0
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        total += n
        if (total > max) return null
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}
