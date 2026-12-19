package com.coloros16.liquidglass.hook

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import com.coloros16.liquidglass.engine.IosNotificationMotion
import com.coloros16.liquidglass.log.Lg

// 全屏采样固定在屏幕坐标，卡片和按钮沿下拉方向移动。
internal class IosShadeGlass(private val density: Float) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    var corner = 34f * density
    private val app = Source()
    private val wall = Source()
    private var shader: RuntimeShader? = null
    private var unsupported = false

    private class Source {
        private var previous: Bitmap? = null
        fun bind(shader: RuntimeShader, name: String, image: Bitmap, width: Float, height: Float) {
            if (image !== previous) {
                shader.setInputShader(name, BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
                })
                previous = image
            }
            val scale = minOf(image.width / width, image.height / height)
            shader.setFloatUniform(name + "Map", scale, (image.width - width * scale) / 2f, (image.height - height * scale) / 2f)
        }
    }

    fun draw(canvas: Canvas, width: Float, height: Float, frame: IosNotificationMotion.Frame,
             layout: IosNotificationMotion.Layout, background: Bitmap?, wallpaper: Bitmap?) {
        if (width <= 0f || height <= 0f || !frame.visible) return
        val first = background ?: wallpaper?.takeIf { frame.wallpaper >= .98f }
        val fx = if (unsupported || !canvas.isHardwareAccelerated || first == null) null else runCatching {
            val s = shader ?: RuntimeShader(SOURCE).also { shader = it }
            app.bind(s, "appImage", first, width, height)
            wall.bind(s, "wallImage", wallpaper ?: first, width, height)
            s.setFloatUniform("movement", frame.offset * height, frame.wallpaper, density)
            s
        }.getOrElse {
            unsupported = true
            Lg.w(IosNotificationCenterHook.TAG, "lens unavailable ${it.message}")
            null
        }
        fun drawLens(radius: Float, opacity: Float, kind: Float) {
            if (opacity <= 0f) return
            val a = (opacity * 255).toInt()
            paint.style = Paint.Style.FILL
            if (fx != null) {
                fx.setFloatUniform("box", box.centerX(), box.centerY(), box.width() / 2f, box.height() / 2f)
                fx.setFloatUniform("lens", radius, kind)
                paint.shader = fx
                paint.alpha = a
                canvas.drawRoundRect(box, radius, radius, paint)
                paint.shader = null
            } else {
                paint.color = 0xFF536074.toInt()
                paint.alpha = a / 3
                canvas.drawRoundRect(box, radius, radius, paint)
                paint.color = 0xFFFFFFFF.toInt()
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = density * .85f
                paint.alpha = a / 2
                canvas.drawRoundRect(box, radius, radius, paint)
            }
        }
        if (frame.glass > 0f && fx != null && background != null) {
            box.set(0f, 0f, width, height)
            fx.setFloatUniform("box", box.centerX(), box.centerY(), width / 2f, height / 2f)
            fx.setFloatUniform("lens", corner.coerceAtMost(width * .5f), 2f)
            paint.style = Paint.Style.FILL
            paint.shader = fx
            paint.alpha = (frame.glass * 255f).toInt()
            val front = height * (1f + frame.offset)
            canvas.drawRect(0f, maxOf(0f, front - corner - 24f * density), width, front, paint)
            paint.shader = null
        }
        val save = canvas.save()
        canvas.translate(0f, frame.offset * height)
        if (layout.mediaHeight > 0) {
            box.set(width * .05f, layout.mediaTop.toFloat(), width * .95f, (layout.mediaTop + layout.mediaHeight).toFloat())
            drawLens(density * 29f, frame.notifications, 1f)
        }
        canvas.restoreToCount(save)
    }

    companion object {
        private const val SOURCE = """
            uniform shader appImage;
            uniform shader wallImage;
            uniform float3 appImageMap;
            uniform float3 wallImageMap;
            uniform float3 movement;
            uniform float4 box;
            uniform float2 lens;

            float3 sampleAt(float2 p) {
                float2 screen = p + float2(0.0, movement.x);
                float3 base = appImage.eval(screen * appImageMap.x + appImageMap.yz).rgb;
                if (movement.y <= 0.0) return base;
                return mix(base, float3(wallImage.eval(screen * wallImageMap.x + wallImageMap.yz).rgb), movement.y);
            }

            float3 screenSample(float2 p) {
                return float3(appImage.eval(p * appImageMap.x + appImageMap.yz).rgb);
            }

            half4 screenGlass(float2 p) {
                float dp = movement.z;
                float2 size = box.zw * 2.0;
                float front = size.y + movement.x;
                float r = lens.x;
                float x = max(0.0, abs(p.x - box.x) - box.z + r);
                float y = sqrt(max(0.0, r * r - x * x));
                float depth = (front - r + y - p.y) / dp;
                if (depth < 0.0 || depth >= 24.0) return half4(0.0);
                float2 n = float2(sign(p.x - box.x) * x, y) / max(r, .001);
                float bevel = 1.0 - smoothstep(.0, 18.0, depth);
                float2 uv = p - n * (dp * 8.5 * bevel);
                float2 spread = float2(dp * (.65 + 1.6 * bevel), 0.0);
                float3 rgb = .44 * screenSample(uv) + .14 * (
                    screenSample(uv + spread) + screenSample(uv - spread) +
                    screenSample(uv + spread.yx) + screenSample(uv - spread.yx));
                float rim = 1.0 - smoothstep(.0, 1.35, depth);
                float glint = rim * (.21 + .18 * abs(dot(n, float2(-.53,.848)))) + .045 * bevel;
                float alpha = .91 * (1.0 - smoothstep(.0, 24.0, depth));
                return half4(clamp(rgb + glint, 0.0, 1.0) * alpha, alpha);
            }

            half4 main(float2 p) {
                if (lens.y > 1.5) return screenGlass(p);
                float2 v = p - box.xy;
                float2 q = abs(v) - box.zw + lens.x;
                float2 r = max(q, float2(0.0));
                float depth = (lens.x - length(r) - min(max(q.x, q.y), 0.0)) / movement.z;
                float2 n = sign(v) * r / max(length(r), .001);
                float bevel = 1.0 - smoothstep(0.0, 11.0, depth);
                float2 bend = n * movement.z * bevel;
                float2 uv = p - bend * 8.5;
                float2 blur = float2(movement.z * mix(2.8, .35, bevel), 0.0);
                float3 rgb = sampleAt(uv) * .32 +
                    (sampleAt(uv + blur) + sampleAt(uv - blur) +
                     sampleAt(uv + blur.yx) + sampleAt(uv - blur.yx)) * .17;
                rgb.r = mix(rgb.r, sampleAt(uv - bend * 1.35).r, bevel);
                rgb.b = mix(rgb.b, sampleAt(uv + bend * 1.35).b, bevel);
                float shine = abs(dot(n, float2(.53, .848)));
                float edge = 1.0 - smoothstep(.18, 1.18, depth);
                rgb = rgb * (lens.y == 1.0 ? .74 : .88) + .048 + .105 * shine * bevel;
                rgb = mix(rgb, float3(1.0), edge * (.16 + .66 * shine));
                float a = .84 + .16 * bevel;
                return half4(clamp(rgb, 0.0, 1.0) * a, a);
            }
        """
    }
}
