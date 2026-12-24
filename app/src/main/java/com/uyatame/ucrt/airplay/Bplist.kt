package com.uyatame.ucrt.airplay

import java.io.ByteArrayOutputStream

/**
 * 最小限のバイナリ plist (bplist00) 読み書き。
 * AirPlay の /info 応答と SETUP のやり取りに必要な型だけを扱う:
 * Map<String, Any?> / List<Any?> / ByteArray / String / Boolean / Long / Double / null。
 * 書き出しは GoAirPlay で使った howett.net/plist の出力と等価な構造にする。
 */
internal object Bplist {

    // ---------- 書き出し ----------

    fun write(root: Any?): ByteArray {
        val objects = ArrayList<Any?>()
        val ids = HashMap<Any, Int>()
        fun intern(o: Any?): Int {
            val key = keyOf(o)
            ids[key]?.let { return it }
            val id = objects.size
            objects.add(o)
            ids[key] = id
            when (o) {
                is Map<*, *> -> {
                    for ((k, v) in o) {
                        intern(k as String)
                        intern(v)
                    }
                }
                is List<*> -> for (v in o) intern(v)
            }
            return id
        }
        val topId = intern(root)

        val refSize = bytesNeeded(objects.size - 1)
        val body = ByteArrayOutputStream()
        body.write("bplist00".toByteArray(Charsets.US_ASCII))
        val offsets = IntArray(objects.size)
        for ((i, o) in objects.withIndex()) {
            offsets[i] = body.size()
            writeObject(body, o, refSize, ids)
        }
        val offsetTablePos = body.size()
        val offsetSize = bytesNeeded(offsetTablePos)
        for (off in offsets) writeSizedInt(body, off.toLong(), offsetSize)

        val trailer = ByteArray(32)
        trailer[6] = offsetSize.toByte()
        trailer[7] = refSize.toByte()
        putBe64(trailer, 8, objects.size.toLong())
        putBe64(trailer, 16, topId.toLong())
        putBe64(trailer, 24, offsetTablePos.toLong())
        body.write(trailer)
        return body.toByteArray()
    }

    private class ByteKey(val b: ByteArray) {
        override fun equals(other: Any?): Boolean = other is ByteKey && b.contentEquals(other.b)
        override fun hashCode(): Int = b.contentHashCode()
    }

    private fun bytesNeeded(v: Int): Int = when {
        v < 0x100 -> 1
        v < 0x10000 -> 2
        v < 0x1000000 -> 3
        else -> 4
    }

    private fun intWidth(v: Long): Int = when {
        v in 0..0xFF -> 1
        v in 0..0xFFFF -> 2
        v in 0..0xFFFF_FFFFL -> 4
        else -> 8
    }

    private fun writeSizedInt(out: ByteArrayOutputStream, v: Long, size: Int) {
        for (i in size - 1 downTo 0) out.write((v ushr (8 * i)).toInt() and 0xFF)
    }

    private fun writeLength(out: ByteArrayOutputStream, markerBase: Int, len: Int) {
        if (len < 15) {
            out.write(markerBase or len)
        } else {
            out.write(markerBase or 0x0F)
            val w = intWidth(len.toLong())
            out.write(0x10 or (when (w) {
                1 -> 0
                2 -> 1
                4 -> 2
                else -> 3
            }))
            writeSizedInt(out, len.toLong(), w)
        }
    }

    private fun keyOf(o: Any?): Any = when (o) {
        null -> NullKey
        is ByteArray -> ByteKey(o)
        is Int -> o.toLong()
        else -> o
    }

    private fun writeObject(out: ByteArrayOutputStream, o: Any?, refSize: Int, ids: Map<Any, Int>) {
        when (o) {
            null -> out.write(0x00)
            is Boolean -> out.write(if (o) 0x09 else 0x08)
            is Long -> {
                val w = intWidth(o)
                out.write(0x10 or (when (w) {
                    1 -> 0
                    2 -> 1
                    4 -> 2
                    else -> 3
                }))
                writeSizedInt(out, o, w)
            }
            is Int -> writeObject(out, o.toLong(), refSize, ids)
            is Double -> {
                out.write(0x23)
                val bits = o.toRawBits()
                for (i in 7 downTo 0) out.write((bits ushr (8 * i)).toInt() and 0xFF)
            }
            is ByteArray -> {
                writeLength(out, 0x40, o.size)
                out.write(o)
            }
            is String -> {
                if (o.all { it.code < 0x80 }) {
                    writeLength(out, 0x50, o.length)
                    out.write(o.toByteArray(Charsets.US_ASCII))
                } else {
                    writeLength(out, 0x60, o.length)
                    for (c in o) {
                        out.write((c.code ushr 8) and 0xFF)
                        out.write(c.code and 0xFF)
                    }
                }
            }
            is List<*> -> {
                writeLength(out, 0xA0, o.size)
                for (v in o) writeSizedInt(out, (ids[keyOf(v)] ?: error("not interned: $v")).toLong(), refSize)
            }
            is Map<*, *> -> {
                writeLength(out, 0xD0, o.size)
                for (k in o.keys) writeSizedInt(out, (ids[keyOf(k as String)] ?: error("not interned: $k")).toLong(), refSize)
                for (v in o.values) writeSizedInt(out, (ids[keyOf(v)] ?: error("not interned: $v")).toLong(), refSize)
            }
            else -> throw IllegalArgumentException("unsupported plist type: ${o.javaClass}")
        }
    }

    private object NullKey

    // ---------- 読み込み ----------

    /** 入れ子の深さの上限(これより深いものは壊れている・悪意があるとみなす) */
    private const val MAX_DEPTH = 32
    /** 読み取る要素の数の上限(同じ要素を何度も指して、展開すると巨大になるものを防ぐ) */
    private const val MAX_VISITS = 100_000

    /**
     * バイナリ plist(bplist00)を読む。同じネットワークのほかの機器から届くデータなので、
     * 長さ・位置・参照の番号はすべて範囲を確かめ、入れ子の深さと要素の数に上限を設ける
     * (壊れた・悪意のあるデータで、メモリを使い切ったり、スタックがあふれたりしないように)。
     * おかしなところがあれば IllegalArgumentException
     */
    fun read(data: ByteArray): Any? {
        require(data.size > 40 && data.copyOfRange(0, 8).contentEquals("bplist00".toByteArray(Charsets.US_ASCII))) {
            "not a bplist00"
        }
        val trailerPos = data.size - 32
        val offsetSize = data[trailerPos + 6].toInt() and 0xFF
        val refSize = data[trailerPos + 7].toInt() and 0xFF
        val numObjects = be64(data, trailerPos + 8)
        val topId = be64(data, trailerPos + 16)
        val offsetTablePos = be64(data, trailerPos + 24)
        require(offsetSize in 1..4 && refSize in 1..4) { "bad plist sizes" }
        require(numObjects in 1..trailerPos.toLong()) { "bad plist object count" }
        require(topId in 0 until numObjects) { "bad plist top object" }
        require(offsetTablePos in 8..trailerPos.toLong() && offsetTablePos + numObjects * offsetSize <= trailerPos) { "bad plist offset table" }
        val tablePos = offsetTablePos.toInt()
        val offsets = IntArray(numObjects.toInt()) { i ->
            var v = 0L
            for (j in 0 until offsetSize) v = (v shl 8) or (data[tablePos + i * offsetSize + j].toLong() and 0xFF)
            // 要素は見出しの後ろ、位置の表より前にある
            require(v in 8 until offsetTablePos) { "bad plist object offset" }
            v.toInt()
        }
        return Reader(data, offsets, refSize, tablePos).parse(topId.toInt(), 0)
    }

    private class Reader(val data: ByteArray, val offsets: IntArray, val refSize: Int, val limit: Int) {
        private var visits = 0

        fun parse(id: Int, depth: Int): Any? {
            require(id in offsets.indices) { "bad plist reference" }
            require(depth <= MAX_DEPTH) { "plist nested too deeply" }
            require(++visits <= MAX_VISITS) { "plist has too many elements" }
            var pos = offsets[id]
            fun byte(): Int {
                require(pos < limit) { "plist object runs past its end" }
                return data[pos++].toInt() and 0xFF
            }
            fun need(n: Long) = require(n >= 0 && pos + n <= limit) { "plist object runs past its end" }
            val marker = byte()
            val type = marker and 0xF0
            val info = marker and 0x0F
            fun length(): Int {
                if (info < 15) return info
                val m2 = byte()
                require(m2 and 0xF0 == 0x10) { "bad plist length" }
                val n = 1 shl (m2 and 0x0F)
                require(n <= 4) { "plist length too large" }
                var v = 0L
                repeat(n) { v = (v shl 8) or byte().toLong() }
                require(v <= Int.MAX_VALUE) { "plist length too large" }
                return v.toInt()
            }
            fun readRef(): Int {
                var v = 0
                repeat(refSize) { v = (v shl 8) or byte() }
                return v
            }
            return when (type) {
                0x00 -> when (info) {
                    0x08 -> false
                    0x09 -> true
                    else -> null
                }
                0x10 -> {
                    val n = 1 shl info
                    require(n <= 8) { "plist integer too large" }
                    var v = 0L
                    repeat(n) { v = (v shl 8) or byte().toLong() }
                    v
                }
                0x20 -> {
                    val n = 1 shl info
                    require(n == 4 || n == 8) { "bad plist real" }
                    var bits = 0L
                    repeat(n) { bits = (bits shl 8) or byte().toLong() }
                    if (n == 8) Double.fromBits(bits) else Float.fromBits(bits.toInt()).toDouble()
                }
                0x40 -> {
                    val len = length()
                    need(len.toLong())
                    data.copyOfRange(pos, pos + len)
                }
                0x50 -> {
                    val len = length()
                    need(len.toLong())
                    String(data, pos, len, Charsets.US_ASCII)
                }
                0x60 -> {
                    val len = length()
                    need(len * 2L)
                    val chars = CharArray(len)
                    for (j in 0 until len) {
                        chars[j] = (((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)).toChar()
                        pos += 2
                    }
                    String(chars)
                }
                0xA0 -> {
                    val len = length()
                    need(len.toLong() * refSize)
                    val refs = IntArray(len) { readRef() }
                    refs.map { parse(it, depth + 1) }
                }
                0xD0 -> {
                    val len = length()
                    need(len.toLong() * refSize * 2)
                    val keyRefs = IntArray(len) { readRef() }
                    val valRefs = IntArray(len) { readRef() }
                    val map = LinkedHashMap<String, Any?>()
                    for (j in 0 until len) {
                        val k = parse(keyRefs[j], depth + 1) as? String ?: throw IllegalArgumentException("plist key is not a string")
                        map[k] = parse(valRefs[j], depth + 1)
                    }
                    map
                }
                else -> throw IllegalArgumentException("unsupported plist object type 0x${type.toString(16)}")
            }
        }
    }

    private fun be64(b: ByteArray, off: Int): Long {
        var v = 0L
        for (j in 0 until 8) v = (v shl 8) or (b[off + j].toLong() and 0xFF)
        return v
    }

    private fun putBe64(b: ByteArray, off: Int, v: Long) {
        for (j in 0 until 8) b[off + j] = (v ushr (8 * (7 - j))).toByte()
    }
}
