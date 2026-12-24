package com.uyatame.ucrt.airplay

/**
 * AirPlay 受信の RTP パケットを番号順に並べ直す(ネットワークの部分から切り離して、単体テストで確かめられるようにしたもの)。
 *
 * - 番号が飛んだら、抜けた番号の送り直しを頼む(抜けに気づくたび。以前は待っている分が無いときだけ頼んでいたので、
 *   続けて抜けると 2 つ目からは頼んでいなかった)
 * - 待っている間も届かなければ、約 0.1 秒後にもう一度、そのあとは約 0.2 秒ごとに頼む(送り直し自体も落ちることがあるため)
 * - urgent: 抜けたところを鳴らす時刻が迫っているか。迫っていれば、window に届いていなくてもあきらめて進む
 *   (送信側が 2 秒先の音を送ってくるときは、window を大きくしておき、鳴らす直前まで送り直しを待てる)
 * - window より先まで届いたら、抜けた分は無音で埋めて進む(時間をずらさないため)
 * - 番号は 16 bit で一周するので、比べるときはいつも差で比べる(以前は並べた表の最後の番号で比べていて、
 *   65535 から 0 に戻るところで待ちすぎることがあった)
 *
 * 呼び出し側でロックしてから呼ぶこと(このクラスはスレッドをまたいで守らない)
 */
internal class RtpReorder(
    /** 並べ直しで待つパケットの数(届いた一番先の番号が、次に出す番号よりこれだけ先なら、抜けた分をあきらめる) */
    @Volatile var window: Int,
    private val emit: (ByteArray) -> Unit,
    private val emitSilence: () -> Unit,
    private val requestResend: (first: Int, count: Int) -> Unit,
    private val urgent: () -> Boolean = { false },
) {
    /** 次に出す番号(-1 = まだ分からない) */
    private var nextSeq = -1
    /** 届いた中でいちばん先の番号(-1 = まだ無い) */
    private var highest = -1
    /** 先に届いた分(番号 → パケット) */
    private val early = HashMap<Int, ByteArray>()
    /** 頼み直した抜けの番号と、そのとき届いていた一番先の番号(間をあけて頼み直すため) */
    private var retriedAt = -1
    private var retriedHighest = 0

    var lost = 0L
        private set
    var late = 0L
        private set
    var requests = 0L
        private set
    var retries = 0L
        private set
    var resyncs = 0L
        private set

    /** これより大きく番号が飛んだら、始め直す */
    private fun resyncGap() = maxOf(256, minOf(window * 8, 512))

    /** 待っているパケットの数 */
    val waiting: Int get() = early.size

    fun reset() {
        nextSeq = -1
        highest = -1
        early.clear()
        retriedAt = -1
    }

    fun onPacket(seq: Int, pkt: ByteArray) {
        if (nextSeq < 0) { nextSeq = seq; highest = seq }
        var d = diff(seq, nextSeq)
        // 番号が大きく飛んだ(送信側が番号を振り直した): 待っている分を捨てて、ここから始め直す
        // (抜けを無音で埋めていくと、何分もの無音を作ってしまうため)
        if (d > resyncGap() || d < -resyncGap()) {
            resyncs++
            early.clear()
            nextSeq = seq
            highest = seq
            retriedAt = -1
            d = 0
        }
        if (d < 0) { late++; return }
        if (d == 0) {
            emit(pkt)
            nextSeq = inc(nextSeq)
        } else if (!early.containsKey(seq)) {
            // 先に届いた: とっておく。これまでで一番先なら、間の抜けた番号の送り直しを頼む
            val far = diff(highest, nextSeq).coerceAtLeast(-1)
            if (d > far + 1) {
                val from = (nextSeq + far + 1) and 0xFFFF
                val count = d - far - 1
                if (count > 0) {
                    requests++
                    requestResend(from, count.coerceAtMost(window.coerceAtLeast(1)))
                }
            }
            early[seq] = pkt
        }
        if (diff(seq, highest) > 0) highest = seq
        drain()
        // しばらく待っても届かなければ、頼み直す(送り直しのパケット自体が落ちることがあるため)
        val ahead = diff(highest, nextSeq)
        if (early.isNotEmpty() && ahead >= minOf(window / 2, RETRY_FIRST) &&
            (retriedAt != nextSeq || diff(highest, retriedHighest) >= RETRY_EVERY)
        ) {
            retriedAt = nextSeq
            retriedHighest = highest
            retryMissing(ahead)
        }
        // 待ちすぎ・もう鳴らす時刻: 抜けた分は無音で埋めて進む
        while (early.isNotEmpty() && (diff(highest, nextSeq) > window || urgent())) {
            emitSilence()
            lost++
            nextSeq = inc(nextSeq)
            drain()
        }
        if (diff(highest, nextSeq) < 0) highest = (nextSeq - 1) and 0xFFFF
    }

    /** いま抜けている番号のかたまりを、手前から順に頼み直す(1 回に RETRY_RUNS まで) */
    private fun retryMissing(ahead: Int) {
        var i = 0
        var runs = 0
        while (i < ahead && runs < RETRY_RUNS) {
            val first = (nextSeq + i) and 0xFFFF
            var n = 0
            while (i < ahead && !early.containsKey((nextSeq + i) and 0xFFFF)) { n++; i++ }
            if (n > 0) {
                runs++
                retries++
                requestResend(first, n)
            } else {
                i++
            }
        }
    }

    private fun drain() {
        while (true) {
            val p = early.remove(nextSeq) ?: break
            emit(p)
            nextSeq = inc(nextSeq)
        }
    }

    companion object {
        /** 頼み直すまでに待つパケット数(約 0.1 秒)と、そのあとの間隔(約 0.2 秒) */
        const val RETRY_FIRST = 12
        const val RETRY_EVERY = 24
        /** 1 回に頼み直す、抜けのかたまりの数 */
        const val RETRY_RUNS = 8

        /** 番号の差(16 bit で一周するのを考える) */
        fun diff(a: Int, b: Int): Int {
            var d = (a - b) and 0xFFFF
            if (d >= 0x8000) d -= 0x10000
            return d
        }

        private fun inc(s: Int) = (s + 1) and 0xFFFF
    }
}
