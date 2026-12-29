package com.uyatame.ucrt.rip

/**
 * UCRT が書いた取り込みログ(RipLog.log)から、曲ごとの照合の結果を読む。
 * UCRT のログでなければ null。Android の部品に頼らない
 */
object RipLogReader {
    enum class Ar { MATCH, MISMATCH, NOT_FOUND, NOT_CHECKED }
    enum class Ctdb { VERIFIED, REPAIRED, MISMATCH, NOT_FOUND, NOT_CHECKED }

    /** 印の色: GOOD = 照合できた、UNKNOWN = 確かめられていない、BAD = 合わない・補った音がある */
    enum class Verdict { GOOD, UNKNOWN, BAD }

    class Result(val ar: Ar, val ctdb: Ctdb, val interpolated: Boolean, val errors: Boolean) {
        val verdict: Verdict get() = when {
            interpolated -> Verdict.BAD
            ar == Ar.MATCH || ctdb == Ctdb.VERIFIED || ctdb == Ctdb.REPAIRED -> Verdict.GOOD
            ar == Ar.MISMATCH || ctdb == Ctdb.MISMATCH || errors -> Verdict.BAD
            else -> Verdict.UNKNOWN
        }
    }

    private const val HEAD = "UCRT "
    private val FIELD = Regex("^  ([A-Za-z0-9][^:]*?)\\s*: (.*)$")

    fun isUcrtLog(text: String): Boolean = text.trimStart('\uFEFF').lineSequence().firstOrNull()?.let { it.startsWith(HEAD) && it.trimEnd().endsWith("rip log") } == true

    /**
     * fileName の曲の結果。ログに無い・飛ばした(前からあった)曲なら null。
     * ログをつなげたファイルでは、その曲が出てくる最後のログだけを見る(ディスク全体の結果(CTDB など)を、ほかのログと混ぜない)
     */
    fun find(text: String, fileName: String): Result? {
        if (!isUcrtLog(text)) return null
        val logs = ArrayList<ArrayList<String>>()
        for (raw in text.trimStart('\uFEFF').lineSequence()) {
            val line = raw.trimEnd('\r')
            if (logs.isEmpty() || isUcrtLog(line)) logs.add(ArrayList())
            logs.last().add(line)
        }
        for (l in logs.asReversed()) { val (found, r) = findIn(l, fileName); if (found) return r }
        return null
    }

    /** 1 つのログの中から探す。戻り値は、曲があったかと、その結果 */
    private fun findIn(lines: List<String>, fileName: String): Pair<Boolean, Result?> {
        var here = false
        var found = false
        var skipped = false
        var ar = Ar.NOT_CHECKED
        var inter = false
        var errors = false
        var ctdb = Ctdb.NOT_CHECKED
        for (line in lines) {
            if (line.startsWith("Track ")) { here = false; continue }
            if (line.startsWith("CTDB: ")) { ctdb = ctdbOf(line.substring(6)); continue }
            // ディスク全体で照合できなかったとき、曲の所には何も書かれない
            if (line == "AccurateRip summary: disc not present in database" && ar == Ar.NOT_CHECKED) { ar = Ar.NOT_FOUND; continue }
            if (line.startsWith("  Skipped")) { if (here) skipped = true; continue }
            val m = FIELD.find(line) ?: continue
            val (k, v) = m.destructured
            if (k == "File") {
                here = v == fileName
                // 同じ名前がもう一度出てきたら(ログをつなげたときなど)、あとの方だけを見る
                if (here) { found = true; skipped = false; ar = Ar.NOT_CHECKED; inter = false; errors = false }
                continue
            }
            if (!here) continue
            when (k) {
                "Errors" -> errors = v != "none"
                "Interpolated" -> inter = true
                "AccurateRip" -> ar = when {
                    v.startsWith("Accurately ripped") -> Ar.MATCH
                    v.startsWith("NOT matched") -> Ar.MISMATCH
                    v.startsWith("track not in database") -> Ar.NOT_FOUND
                    else -> Ar.NOT_CHECKED
                }
            }
        }
        return found to if (!found || skipped) null else Result(ar, ctdb, inter, errors)
    }

    private fun ctdbOf(s: String): Ctdb = when {
        s.startsWith("verified") -> Ctdb.VERIFIED
        // 直した曲だけでなく、直さなくてよかった曲も、CTDB の音と同じになっている
        s.contains(", repaired ") -> Ctdb.REPAIRED
        s.startsWith("differs") -> Ctdb.MISMATCH
        s.startsWith("disc not present") -> Ctdb.NOT_FOUND
        else -> Ctdb.NOT_CHECKED
    }
}
