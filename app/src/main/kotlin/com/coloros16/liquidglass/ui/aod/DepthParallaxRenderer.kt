package com.coloros16.liquidglass.ui.aod

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.coloros16.liquidglass.engine.effect.DepthParallaxMotion

/**
 * 景深视差层绘制：按姿态位移与缩放把主体层画进取景框，预览与 hook 共用。
 */
object DepthParallaxRenderer {

    private val rect = RectF()

    fun draw(
        canvas: Canvas,
        bitmap: Bitmap,
        box: FloatArray,
        pose: DepthParallaxMotion.Pose,
        widthPx: Float,
        heightPx: Float,
        paint: Paint,
    ) {
        val save = canvas.save()
        if (pose.dx != 0f || pose.dy != 0f) {
            canvas.translate(pose.dx * widthPx, pose.dy * heightPx)
        }
        if (pose.scale != 1f) {
            canvas.scale(pose.scale, pose.scale, widthPx / 2f, heightPx / 2f)
        }
        rect.set(box[0], box[1], box[2], box[3])
        canvas.drawBitmap(bitmap, null, rect, paint)
        canvas.restoreToCount(save)
    }
}
