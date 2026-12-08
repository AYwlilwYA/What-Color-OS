package com.coloros16.liquidglass.hook.aod

import android.os.SystemClock
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.effect.SubjectMask
import com.coloros16.liquidglass.ui.aod.SpecialAssetLoader
import io.github.libxposed.api.XposedInterface

/**
 * 特殊效果素材（蒙版 / 图案）跨进程读取。
 *
 * App 侧写 prefs（base64 PNG），hook 在 SystemUI 按 TTL 惰性读文本；文本变化 `version++`，
 * 供效果重建键判断，不轮询。解码缓存由 [SpecialAssetLoader] 负责。
 */
internal object SpecialAssetStore {

    private const val TTL_MS = 2000L

    private val lock = Any()
    private var maskText: String? = null
    private var patternText: String? = null
    private var lastReadAt = 0L

    /** 素材版次：蒙版或图案文本任一变化即自增。 */
    @Volatile
    var version: Int = 0
        private set

    fun read(api: XposedInterface?): Unit {
        if (api == null) return
        val now = SystemClock.uptimeMillis()
        synchronized(lock) {
            if (now - lastReadAt < TTL_MS) return
            lastReadAt = now
        }
        val prefs = try {
            Prefs.read(api)
        } catch (t: Throwable) {
            return
        }
        val nextMask = try {
            prefs.getString(Prefs.KEY_EFFECT_SPECIAL_MASK, null)
        } catch (t: Throwable) {
            maskText
        }
        val nextPattern = try {
            prefs.getString(Prefs.KEY_EFFECT_SPECIAL_PATTERN, null)
        } catch (t: Throwable) {
            patternText
        }
        synchronized(lock) {
            if (nextMask != maskText || nextPattern != patternText) {
                maskText = nextMask
                patternText = nextPattern
                version++
            }
        }
    }

    fun mask(api: XposedInterface?, width: Int, height: Int): SubjectMask? {
        read(api)
        val text = synchronized(lock) { maskText }
        return SpecialAssetLoader.mask(text, width, height)
    }

    fun pattern(api: XposedInterface?): SpecialAssetLoader.Pattern? {
        read(api)
        val text = synchronized(lock) { patternText }
        return SpecialAssetLoader.pattern(text)
    }
}
