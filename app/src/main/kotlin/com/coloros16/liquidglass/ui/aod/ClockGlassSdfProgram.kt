package com.coloros16.liquidglass.ui.aod

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RuntimeShader
import android.graphics.Shader

/**
 * API 33+ 的 AGSL 玻璃折射：按字形 SDF 法线做边缘位移与双光源 rim。
 *
 * 距离按 16√2 px 归一；折射带 0.70、边缘带 0.2、反射位移 0.07/0.005，
 * 折射幅度 0.08（画布 UV）。
 */
internal object ClockGlassSdfProgram {

    private const val CACHE_MAX = 4

    private class Key(
        val sdf: Bitmap,
        val backdrop: Bitmap,
        val width: Int,
        val height: Int,
        val tint: Int,
    ) {
        override fun equals(other: Any?): Boolean =
            other is Key && sdf === other.sdf && backdrop === other.backdrop &&
                width == other.width && height == other.height && tint == other.tint

        override fun hashCode(): Int {
            var h = System.identityHashCode(sdf)
            h = h * 31 + System.identityHashCode(backdrop)
            h = h * 31 + width
            h = h * 31 + height
            return h * 31 + tint
        }
    }

    private class Entry(val shader: RuntimeShader, val sdfShader: BitmapShader)

    private val cache = LinkedHashMap<Key, Entry>(CACHE_MAX, 0.75f, true)

    fun obtain(
        source: ClockGlassSdf.Source,
        glyph: ClockGlassSdf.Glyph,
        fontPx: Float,
        centerX: Float,
        baseline: Float,
    ): Shader? {
        val backdrop = ClockGlassShader.backdropShader(
            source.backdrop, source.width, source.height, fine = true,
        ) ?: return null
        val key = Key(
            glyph.bitmap, source.backdrop,
            source.width.toInt(), source.height.toInt(), source.tint,
        )
        var entry = synchronized(cache) { cache[key] }
        if (entry == null) {
            entry = build(key, backdrop) ?: return null
            synchronized(cache) {
                while (cache.size >= CACHE_MAX) {
                    val eldest = cache.keys.firstOrNull() ?: break
                    cache.remove(eldest)
                }
                cache[key] = entry
            }
        }
        val scale = fontPx / ClockGlassSdf.CANONICAL_FONT_PX
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(
                centerX - glyph.textWidth * scale / 2f - glyph.pad * scale,
                baseline + glyph.ascent * scale - glyph.pad * scale,
            )
        }
        entry.sdfShader.setLocalMatrix(matrix)
        entry.shader.setFloatUniform("uSdfScale", scale)
        entry.shader.setFloatUniform("uCanvasSize", source.width, source.height)
        return entry.shader
    }

    private fun build(key: Key, backdrop: Shader): Entry? {
        val shader = RuntimeShader(SHADER)
        shader.setInputShader("uBackground", backdrop)
        val sdfShader = BitmapShader(key.sdf, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setInputShader("sdfTex", sdfShader)
        shader.setFloatUniform("uSdfPad", ClockGlassSdf.PAD_PX)
        shader.setFloatUniform("uLight1", -0.50f, 0.87f, 0f)
        shader.setFloatUniform("uLight2", 0.50f, -0.87f, 0f)
        shader.setFloatUniform("uLightIntensity", 0.5f)
        shader.setFloatUniform("uGlobalIntensity", 1f)
        shader.setFloatUniform(
            "uTintColor",
            Color.red(key.tint) / 255f,
            Color.green(key.tint) / 255f,
            Color.blue(key.tint) / 255f,
        )
        shader.setFloatUniform("uTintAlpha", Color.alpha(key.tint) / 255f)
        android.util.Log.i(
            "LgClockSdf",
            "sdf-program-ready out=${key.width}x${key.height} tint=${Integer.toHexString(key.tint)}",
        )
        return Entry(shader, sdfShader)
    }

    fun reset() {
        synchronized(cache) { cache.clear() }
    }

    private const val SHADER = """
        uniform shader uBackground;
        uniform shader sdfTex;

        uniform float2 uCanvasSize;
        uniform float uSdfScale;
        uniform float uSdfPad;
        uniform float3 uTintColor;
        uniform float uTintAlpha;
        uniform float3 uLight1;
        uniform float3 uLight2;
        uniform float uLightIntensity;
        uniform float uGlobalIntensity;

        const float PI = 3.1415926;
        const float EDGE_DIM = 0.2;
        const float REFL_OFFSET_MIN = 0.07;
        const float REFL_OFFSET_MAG = 0.005;
        const float RERF_DIM = 0.70;
        const float RERF_MAG = 0.08;

        float saturate1(float v) { return clamp(v, 0.0, 1.0); }

        float3 saturate3(float3 v) { return clamp(v, 0.0, 1.0); }

        float3 blendScreen(float3 a, float3 b) { return 1.0 - (1.0 - a) * (1.0 - b); }

        float smoothstepRev(float e0, float e1, float x) {
            float t = clamp((x - e0) / (e1 - e0), 0.0, 1.0);
            return t * t * (3.0 - 2.0 * t);
        }

        half4 main(float2 coord) {
            half4 sdfH = sdfTex.eval(coord);
            float4 sdf = float4(sdfH);
            float dPx = (sdf.r - 0.5) * 2.0 * uSdfPad * uSdfScale;
            float2 n2 = float2(sdf.g - 0.5, sdf.b - 0.5);
            float nlen = length(n2);
            float2 norm = float2(0.0, -1.0);
            if (nlen > 1e-6) { norm = n2 / nlen; }

            float EPS = 2.0 / uCanvasSize.y;
            float d = dPx / 22.627417;
            float interior = smoothstepRev(EPS, 0.0, d);

            float boundary = saturate1((d + RERF_DIM) / (RERF_DIM + EPS));
            float cosBoundary = 1.0 - cos(boundary * PI * 0.5);
            float2 refracted = coord + (-norm * RERF_MAG * interior * cosBoundary) * uCanvasSize;
            float4 bg = uBackground.eval(refracted);
            if (bg.a < 0.5) { bg = uBackground.eval(coord); }
            float3 col = bg.rgb;

            col = mix(col, uTintColor, uTintAlpha * interior);

            float edge = saturate1((d + EDGE_DIM) / EDGE_DIM);
            float3 grad = normalize(float3(norm.x, -norm.y, 0.0));
            float lighting1 = max(0.0, dot(grad, normalize(uLight1)));
            float lighting2 = max(0.0, dot(grad, normalize(uLight2)));
            float light = smoothstep(0.0, 1.0, (lighting1 + lighting2 + 0.4) / 1.8);
            light = max(mix(-1.0, 2.0, light), 0.0);
            float rimIntensity = light * uLightIntensity;

            float cosEdge = 1.0 - cos(edge * PI * 0.5);
            float2 reflOffset = (REFL_OFFSET_MIN + REFL_OFFSET_MAG * cosEdge) * norm;
            float3 reflection = saturate3(uBackground.eval(coord + reflOffset * uCanvasSize).rgb);
            float3 merged = blendScreen(float3(1.0) * 0.4, reflection) * rimIntensity;
            float3 edgeColor = max(col, merged);
            col = mix(col, edgeColor, cosEdge);

            col = saturate3(col);
            float3 base = uBackground.eval(coord).rgb;
            col = mix(base, col, uGlobalIntensity);
            return half4(col, 1.0);
        }
    """
}
