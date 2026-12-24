package com.uyatame.ucrt.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi

/*
 * レンズ(完全の段だけ。Android 13 から)。角丸の縁から内側に向けて、後ろの光を曲げる。色のにじみ(色収差)は付けない。
 *
 * 角丸の距離の計算と曲げ方は、Kyant の Backdrop(https://github.com/Kyant0/AndroidLiquidGlass)のシェーダーを移植したもの:
 *   Copyright 2025 Kyant
 *   Licensed under the Apache License, Version 2.0 (http://www.apache.org/licenses/LICENSE-2.0)
 * 変えたところ: 角丸を 1 つの値にし、拡大(つまみのレンズ用)を足し、色収差の版は入れていない。
 */
private const val LENS_AGSL = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float zoom;

float sdRoundedRect(float2 coord, float2 halfSize, float r) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(r));
    float outside = length(max(cornerCoord, 0.0)) - r;
    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
    return outside + inside;
}

float2 gradSdRoundedRect(float2 coord, float2 halfSize, float r) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(r));
    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {
        return sign(coord) * normalize(max(cornerCoord, 0.0001));
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}

float circleMap(float x) {
    return 1.0 - sqrt(max(0.0, 1.0 - x * x));
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centered = coord - halfSize;
    float2 base = halfSize + centered / zoom;
    float sd = sdRoundedRect(centered, halfSize, radius);
    if (-sd >= refractionHeight) {
        return content.eval(base);
    }
    sd = min(sd, 0.0);
    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = gradSdRoundedRect(centered, halfSize, gradRadius);
    return content.eval(base + d * grad);
}
"""

@RequiresApi(33)
object LensShader {
    /** シェーダー(作れない端末では null。レンズなしで描く) */
    private val shader: RuntimeShader? by lazy { runCatching { RuntimeShader(LENS_AGSL) }.getOrNull() }

    /**
     * w×h・角丸 radius のレンズ。band: 縁から内側へ曲げる幅(角丸の半径以下)、amount: 曲げる強さ、zoom: 中の拡大(1 = そのまま)。
     * inner: 先に掛ける効果(ぼかしなど)。使えなければ inner をそのまま返す
     */
    fun effect(w: Float, h: Float, radius: Float, band: Float, amount: Float, zoom: Float = 1f, inner: RenderEffect? = null): RenderEffect? {
        val sh = shader ?: return inner
        if (w <= 0f || h <= 0f || band < 1f || amount <= 0f) return inner
        return runCatching {
            val r = radius.coerceAtMost(minOf(w, h) / 2f)
            sh.setFloatUniform("size", w, h)
            sh.setFloatUniform("radius", r)
            sh.setFloatUniform("refractionHeight", band.coerceAtMost(r.coerceAtLeast(1f)))
            sh.setFloatUniform("refractionAmount", -amount)
            sh.setFloatUniform("zoom", zoom)
            val lens = RenderEffect.createRuntimeShaderEffect(sh, "content")
            if (inner == null) lens else RenderEffect.createChainEffect(lens, inner)
        }.getOrDefault(inner)
    }
}

/** ぼかし(r は px)。0 なら inner のまま */
@RequiresApi(31)
internal fun blurEffect(r: Float, inner: RenderEffect? = null): RenderEffect? = when {
    r < 0.5f -> inner
    inner == null -> RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP)
    else -> RenderEffect.createBlurEffect(r, r, inner, Shader.TileMode.CLAMP)
}

/** 彩度を s 倍にする */
@RequiresApi(31)
internal fun saturationEffect(s: Float): RenderEffect = RenderEffect.createColorFilterEffect(
    android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(s) }),
)
