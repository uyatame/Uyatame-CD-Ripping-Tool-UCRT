package com.uyatame.ucrt.library

import kotlin.math.abs

/** 同じ曲の、別の音質・別の版を探す(聴き比べ用)。見分け方は Duplicates と同じ(曲名・アーティスト・長さ) */
object Versions {
    /** 長さの差の許す範囲。盤によって前後の無音が違うので、重複探し(2 秒)より少し広くする */
    private const val TOLERANCE_MS = 4000L

    /** t と聴き比べる相手。形式が違うものを先に、その中で音質のよいもの。無ければ null */
    fun other(t: LibTrack, all: Collection<LibTrack>): LibTrack? {
        val title = Duplicates.norm(t.title)
        if (title.isEmpty() || t.durationMs <= 0) return null
        val artist = Duplicates.norm(t.artist.ifEmpty { t.albumArtist })
        return all.filter {
            !it.hidden && it.uri != t.uri && it.durationMs > 0 && abs(it.durationMs - t.durationMs) <= TOLERANCE_MS &&
                Duplicates.norm(it.title) == title && Duplicates.norm(it.artist.ifEmpty { it.albumArtist }) == artist
        }.maxWithOrNull(
            compareBy<LibTrack>(
                { label(it) != label(t) }, { it.bits == 1 }, { it.bits }, { it.rate }, { it.uri },
            ),
        )
    }

    /** ボタンに出す名前(「FLAC 16bit / 44.1kHz」「DSD128」) */
    fun label(t: LibTrack): String {
        val c = Quality.codec(t)
        if (c == "DSD") return Quality.badge(t)
        val q = listOfNotNull(t.bits.takeIf { it > 1 }?.let { "${it}bit" }, t.rate.takeIf { it > 0 }?.let { "${Quality.khz(it)}kHz" }).joinToString(" / ")
        return if (q.isEmpty()) c else "$c $q"
    }

    /**
     * 2 つの曲の音の大きさをそろえるために、それぞれに掛ける量(dB)。大きい方だけを下げる(上げると音が割れることがあるため)。
     * どちらかが測れていなければ null
     */
    fun trims(lufsA: Float?, lufsB: Float?): Pair<Float, Float>? {
        if (lufsA == null || lufsB == null) return null
        if (abs(lufsA) > 200f || abs(lufsB) > 200f || lufsA.isNaN() || lufsB.isNaN()) return null
        val low = minOf(lufsA, lufsB)
        return (low - lufsA) to (low - lufsB)
    }
}
