package com.coloros16.liquidglass.ui.aod

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import com.coloros16.liquidglass.engine.AodSuperGeometry
import com.coloros16.liquidglass.engine.AodSuperMesh
import com.coloros16.liquidglass.engine.AodSuperProjection
import com.coloros16.liquidglass.engine.AodSuperSnow
import com.coloros16.liquidglass.engine.Scene3DKind
import com.coloros16.liquidglass.log.Lg

// 预览和息屏共用投影网格，球面由调用方画在两次环带之间
class AodSuperArt(context: Context) {
    private val camera = AodSuperProjection()
    private val meshPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val ringPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val ring by lazy(LazyThreadSafetyMode.NONE) { loadRing(context) }
    private val ringXY by lazy(LazyThreadSafetyMode.NONE) { Array(2) { FloatArray(AodSuperProjection.RING_FLOATS) } }
    private val ringRevision = LongArray(2)
    private val geometry by lazy(LazyThreadSafetyMode.NONE) { AodSuperGeometry() }
    private val snow by lazy(LazyThreadSafetyMode.NONE) { AodSuperSnow() }
    private val glow by lazy(LazyThreadSafetyMode.NONE) {
        Paint(Paint.DITHER_FLAG).apply {
            shader = RadialGradient(0f, 0f, 1f, intArrayOf(0xff6482a1.toInt(), 0x9944638a.toInt(), 0x00102040),
                floatArrayOf(0f, .46f, 1f), Shader.TileMode.CLAMP)
        }
    }

    fun draw(
        canvas: Canvas, kind: Scene3DKind, w: Float, h: Float, center: FloatArray,
        fov: Float, alpha: Float, front: Boolean,
    ) {
        if (front && kind != Scene3DKind.SATURN) return
        if (!alpha.isFinite() || alpha <= .002f || !w.isFinite() || !h.isFinite() || w <= 0f || h <= 0f) return
        val a = alpha.coerceAtMost(1f)
        val state = AodSuperProjection.progress(center, fov)
        when (kind) {
            Scene3DKind.SATURN -> {
                if (!camera.set(w, h, center, fov)) return
                val side = if (front) 1 else 0
                if (ringRevision[side] != camera.revision) {
                    camera.ring(front, ringXY[side])
                    ringRevision[side] = camera.revision
                }
                ringPaint.alpha = (a * .92f * 255f).toInt()
                canvas.drawBitmapMesh(ring, AodSuperProjection.BANDS, AodSuperProjection.ARCS,
                    ringXY[side], 0, null, 0, ringPaint)
            }
            Scene3DKind.GEOMETRY -> {
                if (!camera.set(w, h, center, fov)) return
                drawMesh(canvas, geometry.sample(camera, state), a)
            }
            Scene3DKind.SNOW_MOUNTAIN -> {
                val save = canvas.save()
                canvas.translate(w * .5f, h * .5f)
                canvas.scale(w * 1.3f, h * .36f)
                glow.alpha = (a * (36f + 150f * (state * 2f).coerceAtMost(1f))).toInt()
                canvas.drawCircle(0f, 0f, 1f, glow)
                canvas.restoreToCount(save)
                drawMesh(canvas, snow.sample(w, h, state), a)
            }
            else -> Unit
        }
    }

    private fun drawMesh(canvas: Canvas, mesh: AodSuperMesh, alpha: Float) {
        if (mesh.count == 0) return
        meshPaint.alpha = (alpha * 255f).toInt()
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, mesh.xy.size, mesh.xy, 0, null, 0,
            mesh.colors, 0, mesh.indices, 0, mesh.count, meshPaint)
    }

    // 采样贴图中线作为径向剖面并保留环缝透明度
    private fun loadRing(context: Context): Bitmap {
        return runCatching {
            val texture = context.assets.open("wallpaper/saturn_ring.webp").use {
                requireNotNull(BitmapFactory.decodeStream(it))
            }
            Bitmap.createBitmap(texture, 0, texture.height / 2, texture.width, 1)
        }.getOrElse {
            Lg.i("LgAodMoon", "saturn ring fallback ${it.javaClass.simpleName}")
            val bands = intArrayOf(0, 0x38878579, 0x75949385, 0x618f8575, 0xbeb2a994.toInt(),
                0xe1c4b59a.toInt(), 0xcbbba98e.toInt(), 0x43a39b87, 0x05998a70, 0x96c3b59d.toInt(),
                0x9eaaa28b.toInt(), 0x64848078, 0)
            Bitmap.createBitmap(bands, bands.size, 1, Bitmap.Config.ARGB_8888)
        }
    }
}
