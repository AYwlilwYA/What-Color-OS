package com.coloros16.liquidglass.config

import android.content.Context
import android.content.SharedPreferences
import com.coloros16.liquidglass.engine.edit.EditSurface
import com.coloros16.liquidglass.engine.edit.ElementLayout
import com.coloros16.liquidglass.engine.edit.ElementOffset
import io.github.libxposed.api.XposedInterface

/**
 * 局部编辑器元素偏移读写。
 *
 * 键空间由 [ElementLayout.key] 生成（`aod|lock.<styleId>.elem.<elementId>.dx|dy`），
 * 值只存归一化偏移，缺省 0；读取时按注册表夹取，脏数据不会把元素甩出画面。
 */
object ElementOffsetStore {

    fun read(context: Context, surface: EditSurface, styleId: String, elementId: String): ElementOffset =
        read(Prefs.read(context), surface, styleId, elementId)

    fun read(api: XposedInterface, surface: EditSurface, styleId: String, elementId: String): ElementOffset =
        read(Prefs.read(api), surface, styleId, elementId)

    fun read(prefs: SharedPreferences, surface: EditSurface, styleId: String, elementId: String): ElementOffset {
        val raw = ElementOffset(
            prefs.getFloat(ElementLayout.key(surface, styleId, elementId, 'x'), 0f),
            prefs.getFloat(ElementLayout.key(surface, styleId, elementId, 'y'), 0f),
        )
        val spec = ElementLayout.spec(surface, styleId, elementId) ?: return raw.sanitized()
        return ElementLayout.clampOffset(spec, raw)
    }

    fun write(
        context: Context,
        surface: EditSurface,
        styleId: String,
        elementId: String,
        offset: ElementOffset,
    ) = write(Prefs.read(context), surface, styleId, elementId, offset)

    fun write(
        api: XposedInterface,
        surface: EditSurface,
        styleId: String,
        elementId: String,
        offset: ElementOffset,
    ) = write(Prefs.read(api), surface, styleId, elementId, offset)

    fun write(
        prefs: SharedPreferences,
        surface: EditSurface,
        styleId: String,
        elementId: String,
        offset: ElementOffset,
    ) {
        val spec = ElementLayout.spec(surface, styleId, elementId) ?: return
        val fixed = ElementLayout.clampOffset(spec, offset)
        prefs.edit()
            .putFloat(ElementLayout.key(surface, styleId, elementId, 'x'), fixed.dx)
            .putFloat(ElementLayout.key(surface, styleId, elementId, 'y'), fixed.dy)
            .apply()
    }

    fun reset(prefs: SharedPreferences, surface: EditSurface, styleId: String, elementId: String) {
        prefs.edit()
            .remove(ElementLayout.key(surface, styleId, elementId, 'x'))
            .remove(ElementLayout.key(surface, styleId, elementId, 'y'))
            .apply()
    }

    fun reset(context: Context, surface: EditSurface, styleId: String, elementId: String) =
        reset(Prefs.read(context), surface, styleId, elementId)

    /** 某样式下所有元素的当前偏移；UI 刷新「重置」态用。 */
    fun all(prefs: SharedPreferences, surface: EditSurface, styleId: String): Map<String, ElementOffset> =
        ElementLayout.elements(surface, styleId).associate { it.id to read(prefs, surface, styleId, it.id) }
}
