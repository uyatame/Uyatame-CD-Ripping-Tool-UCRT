package com.uyatame.ucrt.rip

import com.uyatame.ucrt.R
import com.uyatame.ucrt.S

import com.uyatame.ucrt.usb.ScsiException
import com.uyatame.ucrt.usb.UsbScsiDrive
import java.io.IOException

class RipOptions(
    val speedX: Int,
    val sectorsPerRead: Int,
    val retries: Int,
    val useC2: Boolean,
    val abortOnError: Boolean,
    val offsetSamples: Int,
    /**
     * 確実に読むモード: 同じところを 2 回読んで(2 回目はドライブのキャッシュを使わないようにして)一致を確かめ、
     * 合わなければ、同じ内容が 2 回そろうまで 1 セクターずつ読み直す
     */
    val secure: Boolean = false,
)

/**
 * @param errorSectors 読めなかった・C2 エラーが残った・読み直しても一致しなかったセクターの数
 * @param suspicious そのセクターの LBA(記録用。多すぎるときは先頭から 200 件まで)
 * @param rereads 確実に読むモードで、1 回目と 2 回目が合わずに読み直したセクターの数
 * @param gaps 読めなかった音のある範囲(曲の先頭からのフレーム)。C2 の印があればその位置だけ、無ければセクター全体
 */
class RipResult(
    val errorSectors: Int,
    val c2Disabled: Boolean,
    val suspicious: List<Int> = emptyList(),
    val rereads: Int = 0,
    val gaps: List<GapFill.Span> = emptyList(),
)

/** READ CD(0xBE)でCD-DAをデジタル抽出する。リトライ・C2エラー検出・読み取りオフセット補正・確実に読むモードに対応。 */
class CdRipper(private val drive: UsbScsiDrive, private val opt: RipOptions) {
    private val sector = 2352
    private val c2Sector = 2646
    private var c2 = opt.useC2
    private var errors = 0
    private val suspicious = ArrayList<Int>()
    /** 読めなかったセクターと、その C2 の印(欠けの位置を求めるため。多すぎるときは 2000 件まで) */
    private val badSectors = ArrayList<Pair<Int, ByteArray?>>()
    private var rereads = 0
    private var leadOutLba = 0
    /** 中止の確認(1 セクターずつ読み直すあいだも中止できるように) */
    private var check: () -> Unit = {}

    /** mask: data の C2 の印(1 セクター 294 バイト。読めたときと C2 を使わないときは null) */
    private class Out(val data: ByteArray?, val clean: Boolean, val mask: ByteArray? = null)

    fun rip(
        startLba: Int,
        endLba: Int,
        leadOut: Int,
        sink: AudioSink,
        onProgress: (Float) -> Unit,
        check: () -> Unit,
    ): RipResult {
        this.check = check
        leadOutLba = leadOut
        runCatching { drive.setSpeed(if (opt.speedX <= 0) 0 else opt.speedX * 176) }
        val offBytes = opt.offsetSamples.toLong() * 4
        val startByte = startLba.toLong() * sector + offBytes
        val endByte = endLba.toLong() * sector + offBytes
        val firstSector = floorDiv(startByte, sector.toLong())
        val lastSector = floorDiv(endByte + sector - 1, sector.toLong())
        val skipFirst = (startByte - firstSector * sector).toInt()
        val total = endByte - startByte
        if (total <= 0) return RipResult(0, false)

        var remaining = total
        var cur = firstSector
        var first = true
        while (cur < lastSector && remaining > 0) {
            check()
            val n = minOf(opt.sectorsPerRead.toLong(), lastSector - cur).toInt()
            val data = readSectors(cur, n, leadOut)
            val skip = if (first) skipFirst else 0
            first = false
            val len = minOf(remaining, (n * sector - skip).toLong()).toInt()
            sink.write(data, skip, len)
            remaining -= len
            cur += n
            onProgress(1f - remaining.toFloat() / total)
        }
        val gaps = runCatching { GapFill.spansFromSectors(badSectors, startByte, total) }.getOrDefault(emptyList())
        return RipResult(errors, opt.useC2 && !c2, suspicious.toList(), rereads, gaps)
    }

    /** ディスク範囲外(リードイン/アウト)は無音で埋める */
    private fun readSectors(lba: Long, n: Int, leadOut: Int): ByteArray {
        val out = ByteArray(n * sector)
        val lo = maxOf(lba, 0L)
        val hi = minOf(lba + n, leadOut.toLong())
        if (hi <= lo) return out
        val cnt = (hi - lo).toInt()
        val d = readChunk(lo.toInt(), cnt)
        System.arraycopy(d, 0, out, ((lo - lba) * sector).toInt(), cnt * sector)
        return out
    }

    private fun readChunk(lba: Int, cnt: Int): ByteArray {
        if (opt.secure) return secureChunk(lba, cnt)
        val r = tryRead(lba, cnt)
        if (r.clean && r.data != null) return r.data
        if (cnt > 1) {
            val out = ByteArray(cnt * sector)
            for (i in 0 until cnt) {
                check()
                System.arraycopy(readChunk(lba + i, 1), 0, out, i * sector, sector)
            }
            return out
        }
        markBad(lba, if (r.data != null) r.mask else null)
        return r.data ?: ByteArray(sector)
    }

    private fun markBad(lba: Int, mask: ByteArray? = null) {
        errors++
        if (suspicious.size < 200) suspicious.add(lba)
        if (badSectors.size < 2000) badSectors.add(lba to mask)
        if (opt.abortOnError) throw IOException(S(R.string.read_error_at_lba, lba))
    }

    /**
     * ドライブのキャッシュ(読み込み済みの内容)を追い出す: 離れた場所を少し読むと、多くのドライブはキャッシュをそこへ移す。
     * 読めなくても構わない
     */
    private fun flushCache(lba: Int) {
        // (短いディスクでは、始まりと終わりのうち遠いほう)
        val far = when {
            lba + 12000 < leadOutLba - 2 -> lba + 12000
            lba >= 12000 -> lba - 12000
            lba >= leadOutLba / 2 -> 0
            else -> maxOf(0, leadOutLba - 3)
        }
        if (far == lba) return
        runCatching { drive.readCd(far, 1, false) }.onFailure { if (it is ScsiException && it.senseKey == -1) throw it }
    }

    /** 確実に読むモードの 1 まとまり */
    private fun secureChunk(lba: Int, cnt: Int): ByteArray {
        val a = tryRead(lba, cnt)
        if (a.clean && a.data != null) {
            flushCache(lba)
            val b = tryRead(lba, cnt)
            if (b.clean && b.data != null && a.data.contentEquals(b.data)) return a.data
        }
        // 合わない(または読めない・C2 エラー)ので、1 セクターずつ同じ内容が 2 回そろうまで読み直す
        val out = ByteArray(cnt * sector)
        for (i in 0 until cnt) {
            check()
            System.arraycopy(secureSector(lba + i), 0, out, i * sector, sector)
        }
        return out
    }

    private fun secureSector(lba: Int): ByteArray {
        rereads++
        val seen = ArrayList<ByteArray>()
        val counts = ArrayList<Int>()
        val tries = maxOf(opt.retries, 1) * 2 + 2
        var dirty: ByteArray? = null
        var dirtyMask: ByteArray? = null
        for (t in 0 until tries) {
            check()
            if (t > 0) flushCache(lba)
            val r = tryRead(lba, 1)
            val d = r.data ?: continue
            if (!r.clean) { dirty = d; dirtyMask = r.mask; continue }
            val k = seen.indexOfFirst { it.contentEquals(d) }
            if (k >= 0) {
                counts[k] = counts[k] + 1
                if (counts[k] >= 2) return d
            } else {
                seen.add(d)
                counts.add(1)
            }
        }
        // 2 回そろわなかった: いちばん多く読めた内容を使い、エラーとして数える
        // (C2 の印があった内容を使うときだけ、欠けの位置が分かる。そろわなかった内容はセクター全体を欠けとする)
        if (seen.isEmpty()) {
            markBad(lba, if (dirty != null) dirtyMask else null)
            return dirty ?: ByteArray(sector)
        }
        markBad(lba)
        return seen[counts.indices.maxByOrNull { counts[it] } ?: 0]
    }

    private fun tryRead(lba: Int, cnt: Int): Out {
        var last: ByteArray? = null
        var lastMask: ByteArray? = null
        for (attempt in 0..opt.retries) {
            try {
                val raw = drive.readCd(lba, cnt, c2)
                val expect = cnt * (if (c2) c2Sector else sector)
                if (raw.size < expect) continue
                if (!c2) return Out(raw, true)
                val audio = ByteArray(cnt * sector)
                val mask = ByteArray(cnt * 294)
                var bad = false
                for (i in 0 until cnt) {
                    System.arraycopy(raw, i * c2Sector, audio, i * sector, sector)
                    System.arraycopy(raw, i * c2Sector + sector, mask, i * 294, 294)
                    if (!bad) {
                        for (j in 0 until 294) {
                            if (raw[i * c2Sector + sector + j].toInt() != 0) { bad = true; break }
                        }
                    }
                }
                last = audio
                lastMask = mask
                if (!bad) return Out(audio, true)
            } catch (e: ScsiException) {
                if (e.senseKey == -1) throw e
                if (c2 && e.senseKey == 5) { c2 = false; return tryRead(lba, cnt) }
            }
        }
        return Out(last, false, lastMask)
    }

    /** Math.floorDiv は Android 7.0(API 24)からのため自前で計算する */
    private fun floorDiv(a: Long, b: Long): Long {
        var q = a / b
        if ((a xor b) < 0 && q * b != a) q--
        return q
    }
}
