package com.coloros16.liquidglass.ui.aod

import android.graphics.Bitmap
import com.coloros16.liquidglass.engine.effect.DepthSubjectMath
import com.coloros16.liquidglass.engine.effect.SubjectMask

/**
 * 主体层渲染：底图按掩码抠成「只有主体、其余透明」的一层。
 *
 * 该层叠在时钟之上，与壁纸底同取景框绘制；预览与 hook 共用。
 */
object SubjectLayerRenderer {

    /**
     * 生成主体层；尺寸非法或底图不可用返回 null。
     *
     * [source] 由调用方持有，本函数不回收它；返回的位图由调用方管理。
     */
    fun render(
        source: Bitmap,
        width: Int,
        height: Int,
        mask: SubjectMask,
        featherPx: Int = DepthSubjectMath.DEFAULT_FEATHER_PX,
    ): Bitmap? {
        if (width <= 0 || height <= 0) return null
        val base = if (source.width == width && source.height == height) {
            source
        } else {
            Bitmap.createScaledBitmap(source, width, height, true)
        }
        val w = base.width
        val h = base.height
        if (w <= 0 || h <= 0) {
            if (base !== source) base.recycle()
            return null
        }
        val pixels = IntArray(w * h)
        base.getPixels(pixels, 0, w, 0, 0, w, h)
        val feathered = DepthSubjectMath.feather(mask, featherPx)
        val out = DepthSubjectMath.extract(pixels, w, h, feathered)
        if (base !== source) base.recycle()
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }
}
