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
            fx.setFloatUniform("lens", density * 26f, 2f)
            paint.style = Paint.Style.FILL
            paint.shader = fx
            paint.alpha = (frame.glass * 255f).toInt()
            canvas.drawRect(box, paint)
            paint.shader = null
        }
        val save = canvas.save()
        canvas.translate(0f, frame.offset * height)
        val y = layout.buttonTop.toFloat()
        val edge = density * 32f
        val d = density * 54f
        box.set(edge, y, edge + d, y + d)
        drawLens(d / 2f, frame.buttons, 0f)
        box.offsetTo(width - edge - d, y)
        drawLens(d / 2f, frame.buttons, 0f)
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
                float2 unit = p / size;
                float front = size.y + movement.x;
                float curve = (unit.x - .5) * (unit.x - .5);
                float delta = (p.y - front) / dp + curve * 35.0;
                float crest = 1.0 - smoothstep(0.0, 26.0, abs(delta));
                float wake = 1.0 - smoothstep(0.0, 96.0, abs(delta + 20.0));
                float2 q = abs(p - box.xy) - box.zw + lens.x;
                float2 outside = max(q, float2(0.0));
                float depth = (lens.x - length(outside) - min(max(q.x,q.y), 0.0)) / dp;
                float edge = 1.0 - smoothstep(.0, 16.0, max(depth, .0));
                float2 normal = sign(p - box.xy) * outside / max(length(outside), .001);
                float2 travel = float2((unit.x - .5) * .36, 1.0);
                float2 bend = normal * edge + travel * crest;
                float2 drift = (unit - .5) * (1.6 + wake * 3.0);
                float2 uv = p - dp * (drift + bend * 9.0 + travel * wake * 1.7);
                float3 rgb = screenSample(uv);
                float shine = max(crest, edge);
                if (shine > .01) {
                    float2 split = bend * dp * 3.2;
                    rgb.r = screenSample(uv - split).r;
                    rgb.b = screenSample(uv + split).b;
                }
                float line = 1.0 - smoothstep(0.0, 1.3, abs(delta));
                float glint = .045 * shine + .11 * line + .06 * edge;
                float alpha = min(.98, .155 + .16 * wake + .68 * shine);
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
