package com.coloros16.liquidglass.hook.aod

import android.graphics.Bitmap
import android.os.SystemClock
import com.coloros16.liquidglass.engine.EffectOverlayPolicy
import com.coloros16.liquidglass.engine.effect.SubjectMask
import com.coloros16.liquidglass.engine.OverlaySlot
import com.coloros16.liquidglass.hook.RuntimeWorkPolicy
import com.coloros16.liquidglass.log.Lg
import com.coloros16.liquidglass.ui.aod.SubjectLayerRenderer
import com.coloros16.liquidglass.ui.aod.SubjectMaskProvider
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 景深主体层构建：抠图 → 羽化 → 抠层，事件驱动按需构建。
 *
 * 与壁纸效果层分开：主体层要压在时钟之上，绘制序位不同，构建键也不同。
 * 掩码来源未接入时按未实现降级（不画、不冒充），只用日志说明原因。
 */
object AodSubjectOverlay {

    private const val TAG = "LgAodSubject"
    private const val THROTTLE_MS = 2000L
    private const val RETRY_MS = 60_000L

    private val throttleAt = ConcurrentHashMap<String, Long>()
    private val worker = RuntimeWorkPolicy.executor("lg-aod-subject")
    private val loading = AtomicBoolean(false)

    /** 失败退避：同一张底图失败后一分钟内不再重试，避免每帧重新提交。 */
    @Volatile
    private var failKey: String? = null

    @Volatile
    private var failAt = 0L

    @Volatile
    private var overlay: Bitmap? = null

    @Volatile
    private var overlayKey: String = ""

    private fun logThrottled(key: String, msg: String) {
        val now = SystemClock.uptimeMillis()
        val last = throttleAt[key]
        if (last != null && now - last < THROTTLE_MS) return
        throttleAt[key] = now
        if (throttleAt.size > 64) throttleAt.clear()
        Lg.i(TAG, "$key: $msg")
    }

    /** 当前可用主体层；键不匹配返回 null（构建中先不画，不用旧层顶）。 */
    fun peek(wall: Bitmap?, widthPx: Int, heightPx: Int): Bitmap? {
        val want = keyOf(wall, widthPx, heightPx)
        val current = overlay
        val key = overlayKey
        if (!OverlaySlot.usable(key, want, current != null, current?.isRecycled == true)) return null
        return current
    }

    /**
     * 请求构建；键相同直接返回，构建中不重复排队。
     *
     * 返回 true 表示已排队（调用方可在新层就绪后重绘）。
     */
    fun request(wall: Bitmap?, widthPx: Int, heightPx: Int, onReady: () -> Unit): Boolean {
        if (widthPx <= 0 || heightPx <= 0) return false
        if (wall == null) {
            logThrottled("subject-nowall", "无底图，主体层无法构建")
            clear()
            return false
        }
        if (!SubjectMaskProvider.installed()) {
            logThrottled("subject-nomask", "掩码来源未接入，景深按未实现处理（不画）")
            clear()
            return false
        }
        val key = keyOf(wall, widthPx, heightPx)
        if (key == failKey && SystemClock.uptimeMillis() - failAt < RETRY_MS) return false
        val slot = overlay
        if (OverlaySlot.skipRebuild(overlayKey, key, slot != null, slot?.isRecycled == true)) return false
        if (!loading.compareAndSet(false, true)) return false
        val size = EffectOverlayPolicy.targetSize(widthPx, heightPx)
        Lg.i(TAG, "subject-build wall=${wall.width}x${wall.height} out=${size[0]}x${size[1]}")
        val accepted = RuntimeWorkPolicy.guarded({ error ->
            loading.set(false)
            Lg.w(TAG, "subject-submit-fail ${error.javaClass.simpleName}: ${error.message}")
        }) {
            worker.execute {
                var mask: SubjectMask? = null
                val built = try {
                    mask = SubjectMaskProvider.maskFor(wall, size[0], size[1])
                    if (mask == null) {
                        logThrottled("subject-mask-null", "抠图未产出掩码")
                        null
                    } else {
                        SubjectLayerRenderer.render(wall, size[0], size[1], mask)
                    }
                } catch (t: Throwable) {
                    Lg.w(TAG, "subject-render-fail ${t.javaClass.simpleName}: ${t.message}")
                    null
                }
                loading.set(false)
                if (built != null) {
                    failKey = null
                    publish(key, built)
                    Lg.i(TAG, "subject-ready out=${built.width}x${built.height}")
                    logSample(wall, built, mask)
                    onReady()
                } else {
                    failKey = key
                    failAt = SystemClock.uptimeMillis()
                }
            }
        }
        if (!accepted) loading.set(false)
        return accepted
    }

    /** 换层只摘引用不回收：绘制线程可能正拿着旧层画。 */
    private fun publish(key: String, bitmap: Bitmap) {
        overlayKey = key
        overlay = bitmap
    }

    /** 取样九点，区分「主体层颜色不对」与「绘制侧染色」。 */
    private fun logSample(source: Bitmap, out: Bitmap, mask: SubjectMask?) {
        try {
            val m = mask?.let { gridMask(it) } ?: "-"
            Lg.i(TAG, "subject-sample wall=${grid(source)} out=${grid(out)} mask=$m")
        } catch (t: Throwable) {
            Lg.w(TAG, "subject-sample-fail ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun gridMask(mask: SubjectMask): String {
        val xs = intArrayOf(mask.width / 2, mask.width / 4, mask.width * 3 / 4)
        val ys = intArrayOf(mask.height / 2, mask.height / 4, mask.height * 3 / 4)
        val sb = StringBuilder()
        for (y in ys) {
            for (x in xs) {
                if (sb.isNotEmpty()) sb.append(' ')
                sb.append(String.format("%02X", mask.alpha[y * mask.width + x].toInt() and 0xFF))
            }
        }
        return sb.toString()
    }

    private fun grid(bmp: Bitmap): String {
        val xs = intArrayOf(bmp.width / 2, bmp.width / 4, bmp.width * 3 / 4)
        val ys = intArrayOf(bmp.height / 2, bmp.height / 4, bmp.height * 3 / 4)
        val sb = StringBuilder()
        for (y in ys) {
            for (x in xs) {
                if (sb.isNotEmpty()) sb.append(' ')
                sb.append(String.format("%08X", bmp.getPixel(x, y)))
            }
        }
        return sb.toString()
    }

    fun clear() {
        overlayKey = ""
        overlay = null
    }

    fun release() {
        clear()
    }

    /** 键含壁纸身份与目标尺寸：换壁纸或换分辨率都要重抠。 */
    private fun keyOf(wall: Bitmap?, widthPx: Int, heightPx: Int): String {
        val size = EffectOverlayPolicy.targetSize(widthPx, heightPx)
        val wallId = if (wall == null) 0 else System.identityHashCode(wall)
        val wallSize = if (wall == null) "-" else "${wall.width}x${wall.height}"
        return "subject|${size[0]}x${size[1]}|$wallId|$wallSize"
    }
}
