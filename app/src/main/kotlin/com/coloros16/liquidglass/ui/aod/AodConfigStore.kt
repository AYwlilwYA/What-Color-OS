package com.coloros16.liquidglass.ui.aod

import android.content.SharedPreferences
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.config.EffectConfigStore
import com.coloros16.liquidglass.engine.AodWallpaperImages
import com.coloros16.liquidglass.engine.PresetBackdrop
import com.coloros16.liquidglass.engine.WallpaperProfile
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** 一份保存过的息屏配置：名称 + 基于哪个默认样式。 */
data class AodConfig(
    val id: String,
    val name: String,
    val styleId: String,
    val sketch: String = "",
    val greeting: String = "",
)

/** 配置列表的本地存储（只进模块 XML，不写框架侧）。 */
class AodConfigStore(private val prefs: SharedPreferences) {

    private fun key(id: String) = "aod.profile.$id"

    internal fun current(): WallpaperProfile {
        val s = EffectConfigStore.read(prefs)
        return WallpaperProfile(
            AodWallpaperImages.parse(prefs.getString(AodWallpaperImages.KEY, "").orEmpty()),
            s.aodPhoto, s.aodFramePhoto, s.homeFollowLock,
            prefs.getString(Prefs.KEY_AOD_WALLPAPER_SOURCE, Prefs.DEFAULT_AOD_WALLPAPER_SOURCE)
                ?: Prefs.DEFAULT_AOD_WALLPAPER_SOURCE,
        )
    }

    internal fun profile(id: String?): WallpaperProfile {
        val raw = id?.let { prefs.getString(key(it), null) } ?: return current()
        return runCatching {
            val o = JSONObject(raw)
            WallpaperProfile(AodWallpaperImages.parse(o.optString("images")), o.optString("photo"),
                o.optString("frame"), o.optBoolean("follow", true),
                o.optString("source", Prefs.DEFAULT_AOD_WALLPAPER_SOURCE))
        }.getOrElse { current() }
    }

    internal fun seed(id: String, initial: WallpaperProfile) {
        if (!prefs.contains(key(id))) remember(id, initial)
    }

    internal fun remember(id: String?, profile: WallpaperProfile) {
        if (id.isNullOrBlank()) return
        val raw = JSONObject().put("images", profile.images.text()).put("photo", profile.photo)
            .put("frame", profile.frame).put("follow", profile.follow).put("source", profile.source)
        prefs.edit().putString(key(id), raw.toString()).apply()
    }

    fun list(): List<AodConfig> {
        val raw = prefs.getString(Prefs.KEY_ALIVE_AOD_CONFIGS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val name = item.optString("name").takeIf { it.isNotBlank() } ?: continue
                    val styleId = item.optString("style").takeIf { AodStyleCatalog.find(it).id == it } ?: continue
                    add(AodConfig(id, name, styleId, item.optString("sketch", ""), item.optString("greeting", "")))
                }
            }
        } catch (t: Throwable) {
            emptyList()
        }
    }

    internal fun forStyle(style: String, base: WallpaperProfile, fresh: Boolean = false) =
        PresetBackdrop.resolve(style, base, com.coloros16.liquidglass.BuildConfig.APPLICATION_ID + ".aodphoto", fresh)

    fun add(styleId: String, name: String, sketch: String = "", greeting: String = "", template: Boolean = false): AodConfig {
        val config = AodConfig(UUID.randomUUID().toString().substring(0, 8), name, styleId, sketch, greeting)
        save(list() + config)
        remember(config.id, forStyle(styleId, current(), template))
        return config
    }

    fun setGreeting(id: String, value: String) {
        save(list().map { if (it.id == id && it.styleId == AodStyleCatalog.ID_TEXT) it.copy(greeting = value) else it })
    }

    fun rename(id: String, name: String) {
        save(list().map { if (it.id == id) it.copy(name = name) else it })
    }

    fun remove(id: String) {
        save(list().filterNot { it.id == id })
        prefs.edit().remove(key(id)).apply()
    }

    fun find(id: String?): AodConfig? = id?.let { target -> list().firstOrNull { it.id == target } }

    private fun save(configs: List<AodConfig>) {
        val array = JSONArray()
        configs.forEach { config ->
            array.put(
                JSONObject()
                    .put("id", config.id)
                    .put("name", config.name)
                    .put("style", config.styleId)
                    .put("sketch", config.sketch)
                    .put("greeting", config.greeting),
            )
        }
        prefs.edit().putString(Prefs.KEY_ALIVE_AOD_CONFIGS, array.toString()).apply()
    }
}
