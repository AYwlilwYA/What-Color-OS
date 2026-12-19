package com.coloros16.liquidglass.ui.aod

import android.content.Context
import android.graphics.Canvas
import com.coloros16.liquidglass.engine.AodBodyScene
import com.coloros16.liquidglass.engine.Scene3DKind

internal class SuperScenePainter(private val context: Context, private val previewSample: Int = 2) {
    private val art by lazy { AodSuperArt(context) }
    private val framed = FloatArray(4)
    private var lastKind: Scene3DKind? = null
    private var renderer: AodMoonRenderer? = null

    fun draw(
        canvas: Canvas, kind: Scene3DKind, w: Float, h: Float, center: FloatArray, fov: Float,
        rotation: FloatArray, light: FloatArray, progress: Float,
    ): Boolean {
        AodBodyScene.frame(kind, center, fov, w / h, progress, framed)
        if (kind != lastKind) {
            renderer = AodBodyAssets.albedoOf(kind)?.let {
                AodMoonRenderer(context, it, AodBodyAssets.normalOf(kind), previewSample)
            }
            lastKind = kind
        }
        if (!kind.isTextured || kind == Scene3DKind.SATURN) {
            art.draw(canvas, kind, w, h, framed, fov, 1f, false)
        }
        renderer?.draw(canvas, w, h, framed, AodBodyScene.radiusOf(kind), fov, rotation, light, kind.ambient, 1f)
        if (kind == Scene3DKind.SATURN) art.draw(canvas, kind, w, h, framed, fov, 1f, true)
        return renderer?.hasTexture() ?: !kind.isTextured
    }
}
