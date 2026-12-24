package com.uyatame.ucrt.rip

import java.util.Locale

/**
 * 取り込みの記録(ログ)と CUE シートを作る。どちらも UTF-8 のテキスト。
 * 文言は呼び出し側で決めず、ログは英語の決まった書式にする(ほかの取り込みソフトのログと見比べやすく、言語の設定で変わらないように)。
 * Android の部品に頼らない(PC 上の単体テストで確かめられるように)。
 */
object RipLog {
    class Track(
        val number: Int,
        val fileName: String,
        val title: String,
        val artist: String,
        /** 曲の始まり(LBA) */
        val startLba: Int,
        val endLba: Int,
        /** 取り込んだ音(オフセット補正後)の CRC32 */
        val crc32: Long,
        /** いちばん大きい音(0〜1) */
        val peak: Double,
        val arV1: Long?,
        val arV2: Long?,
        /** AccurateRip の照合結果(null = 照合していない・データベースに無い) */
        val ar: AccurateRip.Match?,
        val errorSectors: Int,
        val suspicious: List<Int>,
        val rereads: Int,
        val skipped: Boolean = false,
        /** ISRC(読めたとき) */
        val isrc: String? = null,
        /** 前後の波形から補った欠け(補った曲は元の音と同じではない) */
        val interpolated: List<GapFill.Span> = emptyList(),
        /** 長すぎて補わなかった欠けの数 */
        val notInterpolated: Int = 0,
    ) {
        /**
         * 補って書き直した曲の記録: 書き直した音の値(CRC・AccurateRip)はこの記録から、
         * 読み取りのエラーは元の記録 [orig] から取る(補っても、読めなかったことは変わらないため)
         */
        fun interpolatedFrom(orig: Track, gaps: List<GapFill.Span>, notFilled: Int): Track = Track(
            number, fileName, title, artist, startLba, endLba, crc32, peak, arV1, arV2, ar,
            orig.errorSectors, orig.suspicious, orig.rereads, skipped, isrc, gaps, notFilled,
        )

        /** 補えなかった欠けの数だけを足した記録 */
        fun withNotInterpolated(n: Int): Track = Track(
            number, fileName, title, artist, startLba, endLba, crc32, peak, arV1, arV2, ar,
            errorSectors, suspicious, rereads, skipped, isrc, interpolated, n,
        )
    }

    class Disc(
        val appVersion: String,
        val date: String,
        val drive: String,
        val offsetSamples: Int,
        /** オフセットをどう決めたか(例: "AccurateRip drive list", "manual") */
        val offsetSource: String,
        val speed: String,
        val secure: Boolean,
        val c2: Boolean,
        val retries: Int,
        val format: String,
        val album: String,
        val artist: String,
        val tracks: List<Track>,
        val discId: AccurateRip.DiscId?,
        /** AccurateRip の状態: 0 = 照合した、1 = データベースに無い、2 = つながらなかった、3 = 照合しない設定 */
        val arState: Int,
        val leadOut: Int,
        /** ディスクの MCN(バーコード。読めたとき) */
        val mcn: String? = null,
        /** CD-TEXT があったか */
        val cdText: Boolean = false,
        /** CUETools DB の結果(ログの行。照合しなかったときは null) */
        val ctdb: String? = null,
    )

    private fun msf(sectors: Int): String {
        val s = maxOf(sectors, 0)
        return String.format(Locale.ROOT, "%02d:%02d:%02d", s / 75 / 60, s / 75 % 60, s % 75)
    }

    private fun time(sectors: Int): String {
        val s = maxOf(sectors, 0)
        return String.format(Locale.ROOT, "%d:%02d.%02d", s / 75 / 60, s / 75 % 60, s % 75 * 100 / 75)
    }

    private fun hex(v: Long?): String = if (v == null) "--------" else AccurateRip.hex8(v).uppercase(Locale.ROOT)

    fun log(d: Disc): String {
        val sb = StringBuilder()
        fun line(s: String = "") { sb.append(s).append("\r\n") }
        line("UCRT ${d.appVersion} rip log")
        line(d.date)
        line()
        line("${d.artist} / ${d.album}")
        line()
        line("Drive              : ${d.drive}")
        line("Read offset        : ${if (d.offsetSamples > 0) "+" else ""}${d.offsetSamples} (${d.offsetSource})")
        line("Read mode          : ${if (d.secure) "Secure (read twice, cache flushed, re-read until two reads match)" else "Burst"}")
        line("C2 error pointers  : ${if (d.c2) "Yes" else "No"}")
        line("Retries            : ${d.retries}")
        line("Read speed         : ${d.speed}")
        line("Output format      : ${d.format}")
        line()
        line("TOC")
        line("  Track |  Start   |  Length  | Start LBA | End LBA")
        for (t in d.tracks) {
            line(
                String.format(
                    Locale.ROOT, "  %5d | %s | %s | %9d | %7d",
                    t.number, msf(t.startLba), msf(t.endLba - t.startLba), t.startLba, t.endLba - 1,
                ),
            )
        }
        line("  Lead-out LBA: ${d.leadOut}")
        d.discId?.let { line("  AccurateRip ID: $it") }
        line("  MCN (barcode): ${d.mcn ?: "none"}")
        line("  CD-TEXT: ${if (d.cdText) "yes" else "no"}")
        line()
        var bad = 0
        var interpolated = 0
        var accurate = 0
        var checked = 0
        for (t in d.tracks) {
            line("Track ${String.format(Locale.ROOT, "%2d", t.number)}")
            line("  File            : ${t.fileName}")
            t.isrc?.let { line("  ISRC            : $it") }
            if (t.skipped) { line("  Skipped (file already exists)"); line(); continue }
            line("  Peak level      : ${String.format(Locale.ROOT, "%.1f %%", t.peak * 100)}")
            line("  Copy CRC        : ${hex(t.crc32)}")
            if (d.secure) line("  Re-read sectors : ${t.rereads}")
            if (t.errorSectors > 0) {
                bad++
                line("  Errors          : ${t.errorSectors} sector(s)")
                val shown = t.suspicious.take(20).joinToString(", ") { time(it - t.startLba) }
                if (shown.isNotEmpty()) line("  Suspicious at   : $shown" + if (t.suspicious.size > 20) ", ..." else "")
            } else {
                line("  Errors          : none")
            }
            if (t.interpolated.isNotEmpty()) {
                interpolated++
                val totalMs = t.interpolated.sumOf { it.length } * 1000.0 / GapFill.RATE
                line("  Interpolated    : ${t.interpolated.size} gap(s), ${String.format(Locale.ROOT, "%.2f", totalMs)} ms in total (not a bit-exact copy)")
                val shown = t.interpolated.take(20).joinToString(", ") { GapFill.describe(it) }
                line("  Interpolated at : $shown" + if (t.interpolated.size > 20) ", ..." else "")
            }
            if (t.notInterpolated > 0) line("  Not interpolated: ${t.notInterpolated} gap(s) longer than ${GapFill.MAX_MS} ms or without C2 positions")
            line("  AccurateRip v1  : ${hex(t.arV1)}")
            line("  AccurateRip v2  : ${hex(t.arV2)}")
            val m = t.ar
            when {
                d.arState != 0 -> {}
                m == null -> line("  AccurateRip     : not checked")
                m.matched -> {
                    checked++; accurate++
                    line("  AccurateRip     : Accurately ripped (v${m.version}, confidence ${m.confidence}/${m.totalConfidence})")
                }
                m.totalConfidence > 0 -> {
                    checked++
                    line("  AccurateRip     : NOT matched (database confidence ${m.confidence}/${m.totalConfidence})")
                }
                else -> line("  AccurateRip     : track not in database")
            }
            line()
        }
        when (d.arState) {
            0 -> line("AccurateRip summary: $accurate of $checked track(s) accurately ripped")
            1 -> line("AccurateRip summary: disc not present in database")
            2 -> line("AccurateRip summary: could not connect to database")
            else -> line("AccurateRip summary: not checked")
        }
        d.ctdb?.let { line("CTDB: $it") }
        if (interpolated > 0) line("Interpolation: short gaps were filled in $interpolated track(s); those tracks are not accurate copies")
        line(if (bad == 0) "No errors occurred" else "There were errors in $bad track(s)")
        line()
        line("End of status report")
        return sb.toString()
    }

    /**
     * 曲ごとのファイルを並べた CUE シート(曲の間の無音は前の曲の終わりに入っている形)。
     * 曲名などに「"」があれば「'」にする
     */
    fun cue(d: Disc, cddbId: Long?): String {
        fun q(s: String) = "\"" + s.replace('"', '\'') + "\""
        val sb = StringBuilder()
        fun line(s: String) { sb.append(s).append("\r\n") }
        line("REM COMMENT \"UCRT ${d.appVersion}\"")
        if (cddbId != null) line("REM DISCID ${AccurateRip.hex8(cddbId).uppercase(Locale.ROOT)}")
        d.mcn?.let { line("CATALOG $it") }
        line("PERFORMER ${q(d.artist)}")
        line("TITLE ${q(d.album)}")
        for (t in d.tracks) {
            line("FILE ${q(t.fileName)} WAVE")
            line(String.format(Locale.ROOT, "  TRACK %02d AUDIO", t.number))
            line("    TITLE ${q(t.title)}")
            line("    PERFORMER ${q(t.artist)}")
            t.isrc?.let { line("    ISRC $it") }
            // 補った欠けの位置(補った曲は元の音と同じではない)
            if (t.interpolated.isNotEmpty()) {
                line("    REM UCRT_INTERPOLATED ${q(t.interpolated.take(50).joinToString("; ") { GapFill.describe(it) })}")
            }
            line("    INDEX 01 00:00:00")
        }
        return sb.toString()
    }
}
