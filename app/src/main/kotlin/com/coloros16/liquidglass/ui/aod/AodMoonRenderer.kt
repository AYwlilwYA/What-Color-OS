package com.coloros16.liquidglass.ui.aod

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import com.coloros16.liquidglass.log.Lg
import kotlin.math.tan

/**
 * 息屏月球渲染：用与壁纸同一张月面贴图，按 AOD 机位画实时球体。
 *
 * 相机在 (0,0,cameraZ) 朝 +Z，垂直视场角 fovDeg；球心与半径由调用方给。
 * 只负责绘制，位姿/光照由引擎求值后传入。
 */
class AodMoonRenderer(
    context: Context,
    albedoAsset: String = ALBEDO_ASSET,
    normalAsset: String? = NORMAL_ASSET,
    private val sample: Int = 2,
) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fallback = Paint(Paint.ANTI_ALIAS_FLAG)

    private val albedo: Bitmap? = load(context, albedoAsset)
    private val normal: Bitmap? = normalAsset?.let { load(context, it) }

    private val night = if (albedoAsset == "wallpaper/earth_day.webp") load(context, "wallpaper/earth_night.jpg") else null
    private val nightShader = night?.let { BitmapShader(it, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP) }

    private val albedoShader: BitmapShader? = albedo?.let {
        BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }
    private val normalShader: BitmapShader? = normal?.let {
        BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }

    private val program: RuntimeShader? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(SHADER) }.getOrNull()
        } else {
            null
        }

    private var loggedMiss = false
    private val software by lazy {
        com.coloros16.liquidglass.engine.AodSphereMesh(requireNotNull(albedo).width, albedo.height)
    }

    /** 贴图是否就绪；未就绪时调用方可跳过并记诊断。 */
    fun hasTexture(): Boolean = albedo != null

    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        center: FloatArray,
        radius: Float,
        fovDeg: Float,
        rot: FloatArray,
        light: FloatArray,
        ambient: Float,
        alpha: Float,
    ) {
        if (width <= 0f || height <= 0f) return
        val a = alpha.coerceIn(0f, 1f)
        if (a <= 0.002f) return
        val shader = program
        val albedoInput = albedoShader
        if (!canvas.isHardwareAccelerated && albedoInput != null) {
            val sphere = software
            sphere.project(width, height, center, radius, fovDeg, rot, light, ambient, a)
            val mesh = sphere.mesh
            paint.shader = albedoInput
            paint.isFilterBitmap = true
            try {
                canvas.drawVertices(Canvas.VertexMode.TRIANGLES, mesh.xy.size, mesh.xy, 0, sphere.uv, 0,
                    mesh.colors, 0, mesh.indices, 0, mesh.count, paint)
            } finally {
                paint.shader = null
            }
            return
        }
        if (shader == null || albedoInput == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            if (!loggedMiss) {
                loggedMiss = true
                Lg.i(TAG, "moon-draw fallback shader=${shader != null} albedo=${albedo != null} sdk=${Build.VERSION.SDK_INT}")
            }
            drawFallback(canvas, width, height, center, radius, fovDeg, a)
            return
        }
        var step = "albedo"
        runCatching {
            shader.setInputBuffer("uAlbedo", albedoInput)
            step = "normal"
            shader.setInputBuffer("uNormal", normalShader ?: albedoInput)
            step = "night"
            shader.setInputBuffer("uNight", nightShader ?: albedoInput)
            shader.setFloatUniform("uNightSize", night?.width?.toFloat() ?: 0f, night?.height?.toFloat() ?: 0f)
            step = "uSize"
            shader.setFloatUniform("uSize", width, height)
            step = "uCenter"
            shader.setFloatUniform("uCenter", center[0], center[1], center[2])
            step = "uRadius"
            shader.setFloatUniform("uRadius", radius)
            step = "uFov"
            shader.setFloatUniform("uFov", fovDeg)
            step = "uCameraZ"
            shader.setFloatUniform("uCameraZ", CAMERA_Z)
            step = "uRot0"
            shader.setFloatUniform("uRot0", rot[0], rot[1], rot[2])
            step = "uRot1"
            shader.setFloatUniform("uRot1", rot[3], rot[4], rot[5])
            step = "uRot2"
            shader.setFloatUniform("uRot2", rot[6], rot[7], rot[8])
            step = "uLight"
            shader.setFloatUniform("uLight", light[0], light[1], light[2])
            step = "uAmbient"
            shader.setFloatUniform("uAmbient", ambient)
            step = "uAlpha"
            shader.setFloatUniform("uAlpha", a)
            step = "uAlbedoSize"
            shader.setFloatUniform("uAlbedoSize", albedo!!.width.toFloat(), albedo.height.toFloat())
            step = "uNormalSize"
            shader.setFloatUniform(
                "uNormalSize",
                normal?.width?.toFloat() ?: 1f,
                normal?.height?.toFloat() ?: 1f,
            )
            step = "uHasNormal"
            shader.setFloatUniform("uHasNormal", if (normalShader != null) 1f else 0f)
            step = "uLonOffset"
            shader.setFloatUniform("uLonOffset", LON_OFFSET)
            step = "draw"
            paint.shader = shader
            canvas.drawRect(0f, 0f, width, height, paint)
            paint.shader = null
        }.onFailure {
            paint.shader = null
            Lg.i(
                TAG,
                "moon-draw shader failed step=$step ${it.javaClass.simpleName} msg=${it.message} " +
                    "hw=${canvas.isHardwareAccelerated} size=${width}x${height}",
            )
            drawFallback(canvas, width, height, center, radius, fovDeg, a)
        }
    }

    private fun drawFallback(
        canvas: Canvas,
        width: Float,
        height: Float,
        center: FloatArray,
        radius: Float,
        fovDeg: Float,
        alpha: Float,
    ) {
        val dx = center[0]
        val dy = center[1]
        val dz = center[2] - CAMERA_Z
        val dist = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-3f)
        val tanHalf = tan(Math.toRadians(fovDeg.toDouble() * 0.5)).toFloat()
        val screenRadius = radius / (dist * tanHalf) * height * 0.5f
        val cx = width * 0.5f - center[0] / (dist * tanHalf) * height * 0.5f
        val cy = height * 0.5f - center[1] / (dist * tanHalf) * height * 0.5f
        fallback.style = Paint.Style.FILL
        fallback.shader = RadialGradient(
            cx,
            cy,
            screenRadius.coerceAtLeast(1f),
            intArrayOf(0xFFB9B6AE.toInt(), 0xFF6E6B64.toInt(), 0x00303030),
            floatArrayOf(0f, 0.82f, 1f),
            Shader.TileMode.CLAMP,
        )
        fallback.alpha = (alpha * 255f).toInt()
        canvas.drawCircle(cx, cy, screenRadius.coerceAtLeast(1f), fallback)
        fallback.shader = null
        fallback.alpha = 255
    }

    private fun load(context: Context, name: String): Bitmap? = runCatching {
        val opts = BitmapFactory.Options()
        opts.inSampleSize = sample
        context.assets.open(name).use { BitmapFactory.decodeStream(it, null, opts) }
    }.getOrNull()

    private companion object {
        const val TAG = "LgAodMoon"
        const val ALBEDO_ASSET = "wallpaper/moon_albedo.webp"
        const val NORMAL_ASSET = "wallpaper/moon_normal.webp"

        /** 与壁纸相机同源：机位在 -22，注视 +Z。 */
        const val CAMERA_Z = -22f

        /** 近月面在贴图中央，局部经度直接采样。 */
        const val LON_OFFSET = 0f

        val SHADER = """
uniform shader uAlbedo;
uniform shader uNormal;
uniform shader uNight;
uniform vec2 uNightSize;
uniform vec2 uSize;
uniform vec3 uCenter;
uniform float uRadius;
uniform float uFov;
uniform float uCameraZ;
uniform vec3 uRot0;
uniform vec3 uRot1;
uniform vec3 uRot2;
uniform vec3 uLight;
uniform float uAmbient;
uniform float uAlpha;
uniform vec2 uAlbedoSize;
uniform vec2 uNormalSize;
uniform float uHasNormal;
uniform float uLonOffset;

const float PI = 3.14159265359;

vec3 rayDir(vec2 coord) {
    vec2 ndc = (coord / uSize) * 2.0 - 1.0;
    float tanHalf = tan(radians(uFov) * 0.5);
    float aspect = uSize.x / uSize.y;
    return normalize(vec3(-ndc.x * tanHalf * aspect, -ndc.y * tanHalf, 1.0));
}

vec4 main(vec2 coord) {
    vec3 ro = vec3(0.0, 0.0, uCameraZ);
    vec3 rd = rayDir(coord);
    vec3 oc = ro - uCenter;
    float b = dot(oc, rd);
    float c = dot(oc, oc) - uRadius * uRadius;
    float disc = b * b - c;
    if (disc <= 0.0) {
        return vec4(0.0);
    }
    float t = -b - sqrt(disc);
    if (t <= 0.0) {
        return vec4(0.0);
    }
    vec3 hit = ro + t * rd;
    vec3 world = normalize(hit - uCenter);
    vec3 p = normalize(world.x * uRot0 + world.y * uRot1 + world.z * uRot2);

    float u = atan(p.z, p.x) / (2.0 * PI) + 0.5;
    float v = asin(clamp(p.y, -1.0, 1.0)) / PI + 0.5;
    u = fract(u + uLonOffset);
    vec2 uv = vec2(u, 1.0 - v);

    vec3 albedo = uAlbedo.eval(vec2(uv.x * uAlbedoSize.x, uv.y * uAlbedoSize.y)).rgb;
    vec3 n = p;
    if (uHasNormal > 0.5) {
        vec3 t = normalize(vec3(-p.z, 0.0, p.x) + vec3(1e-6));
        vec3 bt = -cross(p, t);
        vec3 nt = uNormal.eval(vec2(uv.x * uNormalSize.x, uv.y * uNormalSize.y)).xyz * 2.0 - 1.0;
        n = normalize(t * nt.x + bt * nt.y + p * nt.z);
    }

    vec3 nw = normalize(vec3(dot(uRot0, n), dot(uRot1, n), dot(uRot2, n)));
    float ndl = max(dot(nw, normalize(uLight)), 0.0);
    vec3 col = albedo * (uAmbient + (1.0 - uAmbient) * ndl);

    if (uNightSize.x > 0.0) {
        float night = 1.0 - smoothstep(-0.12, 0.18, dot(nw, normalize(uLight)));
        col += uNight.eval(uv * uNightSize).rgb * (night * 0.62);
    }
    float rim = pow(1.0 - max(dot(nw, -rd), 0.0), 3.0) * 0.04;
    col += vec3(0.55, 0.62, 0.78) * rim * ndl;

    return vec4(col, uAlpha);
}
"""
    }
}
