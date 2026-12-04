package com.coloros16.liquidglass.ui.aod

import android.graphics.Bitmap
import com.coloros16.liquidglass.engine.effect.SubjectMask

/**
 * 主体掩码来源注册表：抠图能力由外部注入，未注入时景深按「无掩码」降级。
 *
 * 预览与 hook 共用同一份来源，注入一次两边同时生效。
 */
object SubjectMaskProvider {

    interface Source {
        /**
         * 对底图 [source] 抠主体，返回与 [width]x[height] 同尺寸掩码；不可用返回 null。
         *
         * 在后台构建线程调用，允许阻塞（本地推理耗时数百毫秒）。
         */
        fun maskFor(source: Bitmap, width: Int, height: Int): SubjectMask?
    }

    @Volatile
    private var source: Source? = null

    fun install(next: Source?) {
        source = next
    }

    fun installed(): Boolean = source != null

    fun maskFor(source: Bitmap, width: Int, height: Int): SubjectMask? =
        this.source?.maskFor(source, width, height)
}
