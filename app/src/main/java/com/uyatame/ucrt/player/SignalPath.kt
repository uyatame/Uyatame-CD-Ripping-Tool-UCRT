package com.uyatame.ucrt.player

import java.util.Locale

/** 出力の経路 */
enum class OutRoute {
    /** USB DAC 直接出力(PCM / ネイティブ DSD / DoP) */
    USB, USB_DSD, USB_DOP,
    /** FIIO のプレーヤーの内蔵 DAC へ直接(DSD / 192 kHz を超える PCM) */
    FIIO_DSD, FIIO_PCM,
    /** 内蔵 DAC への DoP */
    BUILTIN_DOP,
    /** Android のミキサーを通す通常の出力 */
    MIXER,
    /** キャスト・AirPlay での送信(この端末では鳴らさない) */
    CAST,
}

/** 出力の前にアプリが行った変換 */
enum class OutConv { NONE, PCM, DSD }

/**
 * 実際に開いた出力の中身。inRate = 出力に渡した音の周波数、outRate・outBits = 送り出している形式(DSD なら 1 bit の周波数)、
 * dsd = DSD で送っているときの倍率(DSD128 なら 128。PCM は 0)、filter = 周波数の変換の方式(空なら内蔵)、
 * mixerRate = Android のミキサーの周波数(分からなければ 0)
 */
data class OutChain(
    val route: OutRoute, val inRate: Int, val outRate: Int, val outBits: Int,
    val conv: OutConv = OutConv.NONE, val dsd: Int = 0, val filter: String = "", val mixerRate: Int = 0,
) {
    companion object {
        /** outBits: 32bit float */
        const val FLOAT = 33
    }
}

/**
 * シグナルパス: 再生中の音が、ソースから機器までどう通っているかを組み立てる。
 * 分かっていることだけを入れ、分からない区間は fmt = null(画面では「端末依存」)にする。Android の部品に頼らない
 */
object SignalPath {
    enum class Stage { SOURCE, DECODE, READ, DSD_TO_PCM, REPLAY_GAIN, EQ, SPEED, VOLUME, DAR, OUTPUT, MIXER, CAST, DEVICE }

    /** 音質(線の色) */
    enum class Tone { LOSSY, CD, HIRES, DSD, UNKNOWN }

    /** 区間を流れる音の形式。bits = 0 は不明、OutChain.FLOAT は 32bit float */
    data class Fmt(val rate: Int, val bits: Int, val dsd: Int = 0, val lossy: Boolean = false) {
        val tone: Tone get() = when {
            dsd > 0 -> Tone.DSD
            lossy -> Tone.LOSSY
            rate <= 0 -> Tone.UNKNOWN
            rate > 48000 || bits > 16 -> Tone.HIRES
            else -> Tone.CD
        }

        /** 線の横の札(「16 / 44.1」「DSD128」) */
        val pill: String get() = when {
            dsd > 0 -> "DSD$dsd"
            rate <= 0 -> ""
            bits > 0 -> "${bitsText(bits)} / ${k(rate)}"
            else -> "${k(rate)}kHz"
        }

        /** 詳しい表記(「PCM 24bit / 192kHz」「DSD128 / 5.6448MHz」) */
        val full: String get() = when {
            dsd > 0 -> "DSD$dsd / ${mhz(rate)}"
            rate <= 0 -> ""
            else -> "PCM " + (if (bits > 0) bitsLong(bits) + " / " else "") + "${k(rate)}kHz"
        }
    }

    /** dsp = アプリが音を変える段(青い縁) */
    class Node(val stage: Stage, val dsp: Boolean)

    /** nodes[i] と nodes[i + 1] の間。converted = 途中で形式を変えたあと(点線) */
    class Link(val fmt: Fmt?, val converted: Boolean)

    class Path(
        val nodes: List<Node>, val links: List<Link>, val bypassed: List<Stage>,
        val source: Fmt?, val chain: OutChain?,
    ) {
        val active: Int get() = nodes.size
        val dsp: List<Stage> get() = nodes.filter { it.dsp }.map { it.stage }
        /** Android のミキサーで周波数を変えられているか(ミキサーより高い音は、そのまま出る機種もあるので決めつけない) */
        val resampled: Boolean get() = chain != null && chain.route == OutRoute.MIXER && chain.mixerRate > chain.outRate
    }

    class Input(
        val codec: String, val rate: Int, val bits: Int,
        val chain: OutChain?,
        /** キャスト・AirPlay で送っている */
        val cast: Boolean = false,
        /** 音の大きさを ReplayGain で変えている */
        val replayGain: Boolean = false,
        val eq: Boolean = false,
        val speed: Boolean = false,
        /** アプリの中で音量を掛けている */
        val volume: Boolean = false,
    )

    private val LOSSLESS = setOf("FLAC", "WAV", "ALAC", "AIFF", "WavPack", "APE", "CD-DA", "DSD", "AirPlay")

    /** DSD の周波数から倍率(分からなければ 0) */
    fun dsdMult(rate: Int): Int = when {
        rate <= 0 -> 0
        rate % 44100 == 0 -> rate / 44100
        rate % 48000 == 0 -> rate / 48000
        else -> 0
    }

    fun build(i: Input): Path {
        val dsdSrc = i.codec == "DSD"
        val src = when {
            dsdSrc -> Fmt(i.rate, 1, dsdMult(i.rate).takeIf { it > 0 } ?: return Path(listOf(Node(Stage.SOURCE, false), Node(Stage.DEVICE, false)), listOf(Link(null, false)), emptyList(), null, i.chain))
            i.rate <= 0 -> null
            else -> Fmt(i.rate, i.bits, 0, i.codec !in LOSSLESS)
        }
        val nodes = arrayListOf(Node(Stage.SOURCE, false))
        val links = ArrayList<Link>()
        if (i.cast) {
            links += Link(src, false); nodes += Node(Stage.CAST, false)
            links += Link(null, false); nodes += Node(Stage.DEVICE, false)
            return Path(nodes, links, emptyList(), src, null)
        }
        val c = i.chain
        var cur = src
        var converted = false
        fun add(st: Stage, dsp: Boolean) { links += Link(cur, converted); nodes += Node(st, dsp) }

        val bypassed = ArrayList<Stage>()
        // DSD をそのまま送るときは、音を変える段は通らない
        val dsdOut = c != null && c.dsd > 0 && dsdSrc
        when {
            dsdOut -> add(Stage.READ, false)
            dsdSrc && c != null -> {
                add(Stage.DSD_TO_PCM, true)
                cur = Fmt(c.inRate, 24)
                converted = true
            }
            else -> add(Stage.DECODE, false)
        }
        if (dsdOut) {
            bypassed += listOf(Stage.EQ, Stage.DAR, Stage.VOLUME)
        } else {
            // 音量と ReplayGain を掛ける所は、実際の処理の順に合わせる。USB DAC へ PCM で送るときは、周波数の変換のあとで一緒に掛ける。
            // DSD への変換と、Android・FIIO への PCM では、変換の前に掛ける
            val gainLast = c?.route == OutRoute.USB && c.conv == OutConv.PCM
            fun gains() {
                if (i.replayGain) add(Stage.REPLAY_GAIN, true)
                if (i.volume) add(Stage.VOLUME, true)
            }
            if (i.eq) add(Stage.EQ, true) else bypassed += Stage.EQ
            if (!gainLast) gains()
            val conv = c?.conv ?: OutConv.NONE
            if (conv != OutConv.NONE) {
                add(Stage.DAR, true)
                cur = if (conv == OutConv.DSD) Fmt(c!!.outRate, 1, c.dsd) else Fmt(c!!.outRate, c.outBits, 0, cur?.lossy == true)
                converted = true
            } else bypassed += Stage.DAR
            if (gainLast) gains()
            // 再生の速さは、Android のミキサーを通すときだけ、出力(AudioTrack)の所で効く
            if (i.speed && c?.route == OutRoute.MIXER) add(Stage.SPEED, true)
            if (!i.volume) bypassed += Stage.VOLUME
        }
        if (c == null) {
            links += Link(null, false); nodes += Node(Stage.DEVICE, false)
            return Path(nodes, links, bypassed, src, null)
        }
        if (c.route == OutRoute.MIXER) {
            add(Stage.MIXER, false)
            val m = c.mixerRate
            // ミキサーの周波数が分かっていて、渡した音がそれより低いときは、そこへ変えられる。
            // 高い音は、機種によって高い周波数のまま出る通り道があるので、決めつけない
            val known = m > 0 && c.outRate <= m
            links += if (!known) Link(null, converted)
            else if (m == c.outRate) Link(cur?.let { f -> if (f.bits == OutChain.FLOAT) f.copy(bits = 0) else f }, converted)
            else Link(Fmt(m, 0, 0, cur?.lossy == true), true)
        } else {
            add(Stage.OUTPUT, false)
            links += Link(cur, converted)
        }
        nodes += Node(Stage.DEVICE, false)
        return Path(nodes, links, bypassed, src, c)
    }

    fun k(hz: Int): String = if (hz % 1000 == 0) "${hz / 1000}" else String.format(Locale.US, "%.1f", hz / 1000.0)
    private fun mhz(hz: Int): String = String.format(Locale.US, "%.4f", hz / 1e6) + "MHz"
    private fun bitsText(b: Int) = if (b == OutChain.FLOAT) "32" else "$b"
    private fun bitsLong(b: Int) = if (b == OutChain.FLOAT) "32bit float" else "${b}bit"

    /** 変換の倍率(「×4」「×4.35」) */
    fun ratio(from: Int, to: Int): String =
        if (from <= 0) "" else "×" + if (to % from == 0) "${to / from}" else String.format(Locale.US, "%.2f", to.toDouble() / from)
}
