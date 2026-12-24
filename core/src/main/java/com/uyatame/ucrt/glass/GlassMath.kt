package com.uyatame.ucrt.glass

import kotlin.math.pow

/**
 * ガラス(Liquid Glass)の計算(Android の部品に頼らない。単体テストあり)。
 * 段: 0 = 静止(背景を写さない)、1 = 軽量(彩度と少しのぼかし)、2 = 完全(レンズ・動く縁の光)。
 * 段は本人が選ぶものではなく、端末と状況で自動で決める
 */
object GlassMath {
    const val STATIC = 0
    const val LIGHT = 1
    const val FULL = 2

    /** 端末と今の状況 */
    data class Env(
        val api: Int,
        /** Legacy 版(Android 4〜) */
        val legacy: Boolean = false,
        val powerSave: Boolean = false,
        /** 設定「省電力と取り込み中は軽くする」 */
        val saveOpt: Boolean = true,
        /** OS が画面のぼかしを止めている(isCrossWindowBlurEnabled が false) */
        val blurDisabled: Boolean = false,
        val lowRam: Boolean = false,
        /** 熱の状態が「深刻」以上 */
        val hot: Boolean = false,
        /** 取り込み・変換・書き込み・エージングの最中 */
        val busy: Boolean = false,
        /** 動きが重い(10 秒の間に遅れたフレームが 10% を超えた) */
        val janky: Boolean = false,
    )

    /** 端末で出せる上限(Android 11 以下・メモリの少ない端末・Legacy は静止、Android 12 は軽量、13 からは完全) */
    fun ceiling(api: Int, legacy: Boolean, lowRam: Boolean = false): Int = when {
        legacy || lowRam || api < 31 -> STATIC
        api < 33 -> LIGHT
        else -> FULL
    }

    /** 今の段 */
    fun tier(e: Env): Int {
        var t = ceiling(e.api, e.legacy, e.lowRam)
        if (((e.powerSave || e.busy) && e.saveOpt) || e.blurDisabled || e.hot) t = minOf(t, LIGHT)
        if (e.janky) t = maxOf(STATIC, t - 1)
        return t
    }

    /**
     * 前の版の 4 段(0 = オフ、1 = 控えめ、2 = 標準、3 = 強め)からの引き継ぎ。
     * 返り値: Liquid Glass にするか to 色付きにするか
     */
    fun fromOldLevel(level: Int): Pair<Boolean, Boolean> = (level > 0) to (level == 1)

    // ---------------- 面の色の濃さ ----------------

    /** 部品の種類: アイコンだけ(下部バー・丸ボタン)、文字が多い(ミニプレーヤー・シート・メニュー)、clear(再生画面など。面の色なし) */
    enum class Part { ICON, TEXT, CLEAR }

    /** 本人が選んだ見え方 */
    data class Look(
        val tier: Int = FULL,
        /** ガラスの濃さ: 色付き(標準はクリア) */
        val tinted: Boolean = false,
        /** 透明度を下げる(面の色 85% 以上) */
        val reduce: Boolean = false,
        /** コントラストを上げる(白か黒の面と、はっきりした縁) */
        val contrast: Boolean = false,
    )

    // 後ろの灰色(#000・#333・#666・#999・#CCC・#FFF)ごとの面の色の濃さ(文字 7:1・副文字 4.5:1 に 8% の余裕、下限 40%)
    private val LIGHT_T = floatArrayOf(0.80f, 0.73f, 0.61f, 0.40f, 0.40f, 0.40f)
    private val DARK_T = floatArrayOf(0.40f, 0.40f, 0.43f, 0.71f, 0.82f, 0.88f)

    /** 表を直線でつなぐ(gray は sRGB の灰色 0..1) */
    private fun table(t: FloatArray, gray: Float): Float {
        val x = gray.coerceIn(0f, 1f) * 5f
        val i = x.toInt().coerceAtMost(4)
        val f = x - i
        return t[i] + (t[i + 1] - t[i]) * f
    }

    /** ガラスの面の色の明るさ(#1F2023・#FAF9F7 の灰色) */
    private fun tintGray(dark: Boolean) = if (dark) 0.125f else 0.978f

    /** ガラスの上の主文字・アイコンの色の相対輝度(#F3F2EF・#1E1F22) */
    private fun inkLum(dark: Boolean) = if (dark) 0.885f else 0.0137f

    /** コントラスト比 */
    fun contrast(l1: Float, l2: Float): Float = (maxOf(l1, l2) + 0.05f) / (minOf(l1, l2) + 0.05f)

    /** 面の色を a だけ重ねたときの、主文字とのコントラスト比 */
    fun inkContrast(dark: Boolean, gray: Float, a: Float): Float =
        contrast(inkLum(dark), linear(tintGray(dark) * a + gray.coerceIn(0f, 1f) * (1f - a)))

    /**
     * 面の色の濃さ。dark: 暗いガラス(#1F2023)か明るいガラス(#FAF9F7)か、gray: 後ろの明るさ(sRGB の灰色)。
     * - アイコンだけ: 25〜45%(アイコンが 4.5:1 になる濃さ)
     * - 文字が多い: 後ろの明るさの表(40〜88%)
     * - clear: 面の色は置かない(0。白のうすい膜は描く側で足す)
     * 静止の段は 85〜92%(clear は地がもとから作り置きのぼかしなので、置かないまま)
     */
    fun surface(part: Part, dark: Boolean, gray: Float, o: Look): Float {
        if (o.contrast) return 1f
        val t = table(if (dark) DARK_T else LIGHT_T, gray)
        var a = when {
            part == Part.CLEAR -> 0f
            // (静止はぼかせないので、文字の多い部品は後ろの文字が読めてしまわないよう、いちばん濃くする)
            o.tier <= STATIC && part == Part.TEXT -> 0.92f
            o.tier <= STATIC -> 0.85f + (t - 0.40f) / (0.88f - 0.40f) * 0.07f
            part == Part.TEXT -> t
            else -> {
                var x = 0.25f
                while (x < 0.45f && inkContrast(dark, gray, x) < 4.5f) x += 0.02f
                x.coerceAtMost(0.45f)
            }
        }
        if (o.tinted) a = maxOf(a, when (part) { Part.ICON -> 0.70f; Part.TEXT -> 0.80f; Part.CLEAR -> 0.86f })
        if (o.reduce) a = maxOf(a, 0.85f)
        return a.coerceIn(0f, 0.92f)
    }

    /** clear の下に敷く暗い幕(後ろが明るいときだけ 35%) */
    fun clearVeil(gray: Float): Float = ((gray - 0.35f) / 0.20f).coerceIn(0f, 1f) * 0.35f

    /**
     * 小さい部品の明暗の切り替え: 後ろが暗いと暗いガラス、明るいと明るいガラス。
     * 境目でちらつかないよう、今の明暗から離れるまで変えない
     */
    fun adaptDark(now: Boolean, gray: Float): Boolean = if (now) gray < 0.58f else gray < 0.42f

    /** 影の濃さ(12〜24%): 後ろが文字など細かいほど濃く、無地なら薄く。detail は明るさのばらつき(標準偏差) */
    fun shadowAlpha(detail: Float): Float = 0.12f + 0.12f * (detail / 0.18f).coerceIn(0f, 1f)

    /** 同心の角丸: 内側 = 外側 − 余白(0 より小さくしない) */
    fun innerRadius(outer: Float, gap: Float): Float = (outer - gap).coerceAtLeast(0f)

    /**
     * 縁の光の向き(ラジアン。標準は左上)。x・y は端末の傾き(重力の向き。左右 −1..1、前後 −1..1)。
     * 動くのは ±35 度まで
     */
    fun rimAngle(x: Float, y: Float): Float {
        val base = -135.0
        val d = ((x * 60f) + ((y - 0.6f) * 25f)).coerceIn(-35f, 35f)
        return Math.toRadians(base + d).toFloat()
    }

    /** 青いガラスの青: 面 92% と白い文字で 4.5:1 以上になるまで暗くする */
    fun blueForWhite(argb: Int): Int {
        var c = argb
        var n = 0
        while (n < 40) {
            // 後ろが真っ白のとき(いちばん不利)の見え方で確かめる
            fun ch(sh: Int) = ((c shr sh) and 0xFF) / 255f * 0.92f + 0.08f
            val l = 0.2126f * linear(ch(16)) + 0.7152f * linear(ch(8)) + 0.0722f * linear(ch(0))
            if (contrast(1f, l) >= 4.5f) return c
            fun dim(sh: Int) = ((((c shr sh) and 0xFF) * 0.95f).toInt()) shl sh
            c = (0xFF shl 24) or dim(16) or dim(8) or dim(0)
            n++
        }
        return c
    }

    /** 画素(w×h の一部)の明るさの平均とばらつき(sRGB の灰色で)。範囲は画素の単位で、はみ出しは詰める */
    fun regionStats(px: IntArray, w: Int, h: Int, x0: Float, y0: Float, rw: Float, rh: Float): Pair<Float, Float> {
        if (w <= 0 || h <= 0 || px.size < w * h) return 0.5f to 0f
        val ax = x0.toInt().coerceIn(0, w - 1)
        val ay = y0.toInt().coerceIn(0, h - 1)
        val bx = (x0 + rw).toInt().coerceIn(ax, w - 1)
        val by = (y0 + rh).toInt().coerceIn(ay, h - 1)
        var lum = 0.0; var g1 = 0.0; var g2 = 0.0; var n = 0
        for (y in ay..by) for (x in ax..bx) {
            val l = luminance(px[y * w + x])
            val g = grayOfLuminance(l).toDouble()
            lum += l; g1 += g; g2 += g * g; n++
        }
        val m = g1 / n
        return grayOfLuminance((lum / n).toFloat()) to kotlin.math.sqrt((g2 / n - m * m).coerceAtLeast(0.0)).toFloat()
    }

    /** 相対輝度 → sRGB の灰色(後ろの明るさを表の軸にそろえる) */
    fun grayOfLuminance(l: Float): Float {
        val y = l.coerceIn(0f, 1f).toDouble()
        val v = if (y <= 0.0031308) 12.92 * y else 1.055 * y.pow(1.0 / 2.4) - 0.055
        return v.toFloat().coerceIn(0f, 1f)
    }

    /** sRGB の 1 色(0..1) → 直線の値 */
    fun linear(c: Float): Float {
        val v = c.toDouble()
        return (if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)).toFloat()
    }

    /** ARGB の色の相対輝度 */
    fun luminance(argb: Int): Float {
        val r = linear(((argb shr 16) and 0xFF) / 255f)
        val g = linear(((argb shr 8) and 0xFF) / 255f)
        val b = linear((argb and 0xFF) / 255f)
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    /** 画素(ARGB)の平均の相対輝度 */
    fun averageLuminance(px: IntArray, from: Int = 0, to: Int = px.size): Float {
        if (to <= from) return 0f
        var sum = 0.0
        for (i in from until to) sum += luminance(px[i])
        return (sum / (to - from)).toFloat()
    }

    /**
     * 白い文字を直接乗せられるよう、平均の明るさが limit 以下になる暗さ(黒を重ねる割合 0..1)。
     * sRGB で c×(1−a) にすると、輝度はおよそ (1−a)^2.2 倍になる
     */
    fun dimFor(avgLum: Float, limit: Float = 0.09f): Float {
        if (avgLum <= limit) return 0f
        return (1f - (limit / avgLum).toDouble().pow(1.0 / 2.2).toFloat()).coerceIn(0f, 0.9f)
    }

    /** 遅れたフレームの見張り(10 秒の間の割合)。ずっと止まっている間は数えない */
    class JankMeter(private val windowMs: Long = 10_000, private val limit: Float = 0.10f, private val minFrames: Int = 120) {
        private var last = -1L
        private var start = -1L
        private var frames = 0
        private var late = 0

        /** 数え直す(測らない描画のあと、間隔をつなげて数えないように) */
        fun reset() { last = -1; start = -1; frames = 0; late = 0 }

        /**
         * 描いた時刻(ms)と 1 フレームの長さ(ms)を渡す。重いと分かったら true(1 回出したら数え直す)
         */
        fun frame(nowMs: Long, frameMs: Float): Boolean {
            val prev = last
            last = nowMs
            if (prev < 0) return false
            val gap = nowMs - prev
            // 100ms 以上あいたら、動いていなかった(止まっている画面は数えない)
            if (gap > 100) return false
            if (start < 0) start = nowMs
            frames++
            if (gap > frameMs * 1.5f) late++
            if (nowMs - start >= windowMs) {
                val bad = frames >= minFrames && late.toFloat() / frames > limit
                start = nowMs; frames = 0; late = 0
                return bad
            }
            return false
        }
    }

    /** 画素(ARGB、w×h)をぼかす(箱ぼかしを 3 回。ガウスのぼかしに近くなる)。不透明として扱う */
    fun blur(px: IntArray, w: Int, h: Int, r: Int): IntArray {
        if (r <= 0 || w <= 0 || h <= 0) return px.copyOf()
        var a = px.copyOf()
        var b = IntArray(px.size)
        repeat(3) {
            boxH(a, b, w, h, r)
            boxV(b, a, w, h, r)
        }
        return a
    }

    private fun boxH(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val n = 2 * r + 1
        for (y in 0 until h) {
            var sr = 0; var sg = 0; var sb = 0
            val row = y * w
            for (k in -r..r) {
                val c = src[row + k.coerceIn(0, w - 1)]
                sr += (c shr 16) and 0xFF; sg += (c shr 8) and 0xFF; sb += c and 0xFF
            }
            for (x in 0 until w) {
                dst[row + x] = (0xFF shl 24) or ((sr / n) shl 16) or ((sg / n) shl 8) or (sb / n)
                val out = src[row + (x - r).coerceIn(0, w - 1)]
                val inn = src[row + (x + r + 1).coerceIn(0, w - 1)]
                sr += ((inn shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                sg += ((inn shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                sb += (inn and 0xFF) - (out and 0xFF)
            }
        }
    }

    private fun boxV(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val n = 2 * r + 1
        for (x in 0 until w) {
            var sr = 0; var sg = 0; var sb = 0
            for (k in -r..r) {
                val c = src[k.coerceIn(0, h - 1) * w + x]
                sr += (c shr 16) and 0xFF; sg += (c shr 8) and 0xFF; sb += c and 0xFF
            }
            for (y in 0 until h) {
                dst[y * w + x] = (0xFF shl 24) or ((sr / n) shl 16) or ((sg / n) shl 8) or (sb / n)
                val out = src[(y - r).coerceIn(0, h - 1) * w + x]
                val inn = src[(y + r + 1).coerceIn(0, h - 1) * w + x]
                sr += ((inn shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                sg += ((inn shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                sb += (inn and 0xFF) - (out and 0xFF)
            }
        }
    }

    /** 黒を a の割合で重ねる(sRGB で c×(1−a)) */
    fun darken(px: IntArray, a: Float): IntArray {
        if (a <= 0f) return px
        val k = (1f - a).coerceIn(0f, 1f)
        return IntArray(px.size) { i ->
            val c = px[i]
            (0xFF shl 24) or (((((c shr 16) and 0xFF) * k).toInt()) shl 16) or (((((c shr 8) and 0xFF) * k).toInt()) shl 8) or (((c and 0xFF) * k).toInt())
        }
    }

    /** 画素(w×h)の一部(x,y,幅,高さ。画素の単位、はみ出しは詰める)の平均の相対輝度 */
    fun regionLuminance(px: IntArray, w: Int, h: Int, x0: Float, y0: Float, rw: Float, rh: Float): Float {
        if (w <= 0 || h <= 0 || px.size < w * h) return 0f
        val ax = x0.toInt().coerceIn(0, w - 1)
        val ay = y0.toInt().coerceIn(0, h - 1)
        val bx = (x0 + rw).toInt().coerceIn(ax, w - 1)
        val by = (y0 + rh).toInt().coerceIn(ay, h - 1)
        var sum = 0.0; var n = 0
        for (y in ay..by) for (x in ax..bx) { sum += luminance(px[y * w + x]); n++ }
        return if (n == 0) 0f else (sum / n).toFloat()
    }

    /** 透けた画素(ARGB)を地の色に重ねたときの、平均の相対輝度 */
    fun luminanceOver(px: IntArray, ground: Int): Float {
        if (px.isEmpty()) return luminance(ground)
        var sum = 0.0
        for (c in px) {
            val a = (c ushr 24) and 0xFF
            fun mix(sh: Int): Int = (((c shr sh) and 0xFF) * a + ((ground shr sh) and 0xFF) * (255 - a)) / 255
            sum += luminance((mix(16) shl 16) or (mix(8) shl 8) or mix(0))
        }
        return (sum / px.size).toFloat()
    }

    /** 測った明るさへ寄せる(差が大きいときは半分ずつ。幕が急に変わって見えないように) */
    fun follow(old: Float, new: Float): Float = if (kotlin.math.abs(new - old) < 0.10f) new else old + (new - old) * 0.5f
}
