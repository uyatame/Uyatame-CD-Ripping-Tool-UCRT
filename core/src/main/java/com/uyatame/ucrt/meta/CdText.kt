package com.uyatame.ucrt.meta

import java.nio.charset.Charset

/**
 * CD-TEXT(ディスクに書き込まれた曲名・アーティスト名)。READ TOC の形式 5 で読んだ中身を読み解く。
 *
 * 中身は 18 バイトの「パック」の並び: 種類(1)・トラック番号(1)・通し番号(1)・文字の位置など(1)・文字(12)・CRC(2)。
 * 文字は種類ごとにつなげて読み、0 で区切った文字列が、トラック番号から順に 1 曲ずつに当たる(0 番はアルバム)。
 * 前と同じ文字列は TAB(0x09)だけで表す。日本の CD は Shift_JIS(MS-JIS)で 2 バイトの文字のことが多い
 * (このときは区切りも TAB も 2 バイト)。言語ごとの「ブロック」が最大 8 つあり、ここでは最初のブロックを使う。
 * Android の部品に頼らない(PC 上の単体テストで確かめられるように)。
 */
class CdText(
    val albumTitle: String,
    val albumPerformer: String,
    /** トラック番号 → 曲名 */
    val titles: Map<Int, String>,
    /** トラック番号 → アーティスト */
    val performers: Map<Int, String>,
    /** トラック番号 → 作曲 */
    val composers: Map<Int, String>,
    /** トラック番号 → 作詞・作曲(Songwriter) */
    val songwriters: Map<Int, String>,
    /** UPC/EAN(0 番)と ISRC(曲ごと)。CD-TEXT に入っていることがある */
    val codes: Map<Int, String>,
) {
    val isEmpty: Boolean
        get() = albumTitle.isBlank() && albumPerformer.isBlank() && titles.values.all { it.isBlank() }

    companion object {
        private const val TITLE = 0x80
        private const val PERFORMER = 0x81
        private const val SONGWRITER = 0x82
        private const val COMPOSER = 0x83
        private const val CODES = 0x8E
        private const val SIZE_INFO = 0x8F

        /** CRC-16(CCITT、x^16+x^12+x^5+1)。CD-TEXT は結果を反転して入れる */
        internal fun crc(b: ByteArray, off: Int, len: Int): Int {
            var c = 0
            for (i in off until off + len) {
                c = c xor ((b[i].toInt() and 0xFF) shl 8)
                repeat(8) { c = if (c and 0x8000 != 0) (c shl 1) xor 0x1021 else c shl 1 }
                c = c and 0xFFFF
            }
            return c
        }

        private fun charsetOf(code: Int): Charset = when (code) {
            0x80 -> runCatching { Charset.forName("Shift_JIS") }.getOrDefault(Charsets.ISO_8859_1)
            0x81 -> runCatching { Charset.forName("EUC-KR") }.getOrDefault(Charsets.ISO_8859_1)
            0x82 -> runCatching { Charset.forName("GB2312") }.getOrDefault(Charsets.ISO_8859_1)
            0x01 -> Charsets.US_ASCII
            else -> Charsets.ISO_8859_1
        }

        /**
         * READ TOC(形式 5)の応答(先頭 4 バイトの見出しを含む)を読む。読めるものが無ければ null。
         * CRC が合わないパックは捨てる(読み取りの誤り)
         */
        fun parse(resp: ByteArray): CdText? {
            if (resp.size < 4 + 18) return null
            val len = ((resp[0].toInt() and 0xFF) shl 8) or (resp[1].toInt() and 0xFF)
            val end = minOf(resp.size, 2 + len)
            class Pack(val type: Int, val track: Int, val seq: Int, val block: Int, val dbcc: Boolean, val text: ByteArray)
            val packs = ArrayList<Pack>()
            var p = 4
            while (p + 18 <= end) {
                val stored = ((resp[p + 16].toInt() and 0xFF) shl 8) or (resp[p + 17].toInt() and 0xFF)
                val ok = crc(resp, p, 16) xor 0xFFFF == stored
                // CRC を入れていないドライブ・ディスクもあるので、0 のときは受け入れる
                if (ok || stored == 0) {
                    val b3 = resp[p + 3].toInt() and 0xFF
                    packs.add(
                        Pack(
                            resp[p].toInt() and 0xFF, resp[p + 1].toInt() and 0x7F, resp[p + 2].toInt() and 0xFF,
                            (b3 shr 4) and 0x07, b3 and 0x80 != 0, resp.copyOfRange(p + 4, p + 16),
                        ),
                    )
                }
                p += 18
            }
            if (packs.isEmpty()) return null
            val block = packs.filter { it.type in 0x80..0x8F }.minOfOrNull { it.block } ?: return null
            val mine = packs.filter { it.block == block }
            // 文字の種類: 大きさの情報(0x8F)の最初のパックの最初のバイト
            val sizeInfo = mine.filter { it.type == SIZE_INFO }.minByOrNull { it.seq }
            val dbcc = mine.any { it.type in TITLE..COMPOSER && it.dbcc }
            val cs = charsetOf(sizeInfo?.text?.get(0)?.toInt()?.and(0xFF) ?: if (dbcc) 0x80 else 0x00)

            fun strings(type: Int, charset: Charset, twoByte: Boolean): Map<Int, String> {
                val list = mine.filter { it.type == type }.sortedBy { it.seq }
                if (list.isEmpty()) return emptyMap()
                val all = java.io.ByteArrayOutputStream()
                list.forEach { all.write(it.text) }
                val bytes = all.toByteArray()
                val out = LinkedHashMap<Int, String>()
                var track = list[0].track
                var start = 0
                var i = 0
                var prev = ""
                val step = if (twoByte) 2 else 1
                while (i + step - 1 < bytes.size) {
                    val isEnd = if (twoByte) bytes[i].toInt() == 0 && bytes[i + 1].toInt() == 0 else bytes[i].toInt() == 0
                    if (isEnd) {
                        val raw = bytes.copyOfRange(start, i)
                        val tab = if (twoByte) raw.size == 2 && raw[0].toInt() == 9 && raw[1].toInt() == 9 else raw.size == 1 && raw[0].toInt() == 9
                        val s = if (tab) prev else String(raw, charset).trim()
                        if (track in 0..99 && !(raw.isEmpty() && out.containsKey(track))) out[track] = s
                        prev = s
                        track++
                        i += step
                        start = i
                        // 2 バイトの文字の区切りのあとに 0 が続く(詰め物)ときは、それも飛ばす
                        continue
                    }
                    i += if (twoByte && (bytes[i].toInt() and 0xFF) >= 0x81 && !(bytes[i].toInt() and 0xFF in 0xA1..0xDF)) 2 else 1
                }
                return out.filterValues { it.isNotEmpty() }
            }

            val two = dbcc
            val titles = strings(TITLE, cs, two)
            val performers = strings(PERFORMER, cs, two)
            val text = CdText(
                albumTitle = titles[0].orEmpty(),
                albumPerformer = performers[0].orEmpty(),
                titles = titles.filterKeys { it > 0 },
                performers = performers.filterKeys { it > 0 },
                composers = strings(COMPOSER, cs, two).filterKeys { it > 0 },
                songwriters = strings(SONGWRITER, cs, two).filterKeys { it > 0 },
                // 番号はいつも 1 バイトの文字
                codes = strings(CODES, Charsets.US_ASCII, false),
            )
            return if (text.isEmpty) null else text
        }
    }
}

/** ISRC(曲ごとの国際標準レコーディングコード)と MCN(ディスクのバーコード)の形を確かめる */
object DiscCodes {
    private val isrcRe = Regex("^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$")

    /** 正しい形の ISRC(12 文字)なら大文字にして返す。違えば null */
    fun isrc(raw: String?): String? {
        val s = raw?.trim()?.uppercase(java.util.Locale.ROOT)?.replace("-", "") ?: return null
        return if (isrcRe.matches(s) && s.substring(5) != "0000000") s else null
    }

    /** 正しい形の MCN(13 桁の数字。すべて 0 は「無い」)なら返す。違えば null */
    fun mcn(raw: String?): String? {
        val s = raw?.trim() ?: return null
        return if (s.length == 13 && s.all { it in '0'..'9' } && s.any { it != '0' }) s else null
    }
}
