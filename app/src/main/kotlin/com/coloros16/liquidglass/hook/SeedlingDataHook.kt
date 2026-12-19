package com.coloros16.liquidglass.hook

import android.graphics.Bitmap
import android.os.SystemClock
import com.coloros16.liquidglass.engine.SeedlingActivity
import com.coloros16.liquidglass.engine.SeedlingCodeExtractor
import com.coloros16.liquidglass.engine.SeedlingCompact
import com.coloros16.liquidglass.engine.SeedlingElement
import com.coloros16.liquidglass.engine.SeedlingExpanded
import com.coloros16.liquidglass.engine.SeedlingKind
import com.coloros16.liquidglass.engine.SeedlingTemplate
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.ExceptionMode

/**
 * 流体云内容源：hook 插件数据到达点（UIData 落进 info 的唯一入口），
 * 反射取字段（title/des/isMilestone/remindLevel/category）喂内容模型。
 * 双档探针：C16=z3.h0#e(z3.w,UIData)，C15=i4.t#f(i4.o,UIData)（均 dexdump 实证）；
 * SeedlingUIData 全限定名两档未混淆作稳锚；探不到静默降级不炸宿主。
 */
object SeedlingDataHook {

    private const val TAG = "LiquidGlass"

    private const val CLASS_UI_DATA = "com.oplus.seedling.sdk.seedling.SeedlingUIData"
    private val emptyLogAt = android.util.LruCache<String, Long>(32)

    fun iconOf(activityId: String): Bitmap? =
        SeedlingIconAssets.get(activityId)?.left?.bitmap?.takeUnless { it.isRecycled }

    fun trailingIconOf(activityId: String): Bitmap? =
        SeedlingIconAssets.get(activityId)?.right?.bitmap?.takeUnless { it.isRecycled }

    fun progressIconOf(activityId: String): Bitmap? =
        SeedlingIconAssets.get(activityId)?.progress?.bitmap?.takeUnless { it.isRecycled }

    fun progressBackgroundColorOf(activityId: String): Int? = SeedlingIconAssets.get(activityId)?.track

    fun releaseAssets(activityId: String) {
        SeedlingIconAssets.release(activityId)
        emptyLogAt.remove(activityId)
    }

    fun clearAssets() {
        SeedlingIconAssets.clear()
        emptyLogAt.evictAll()
    }

    // 按插件入口选取业务键、包名和状态栏视图提供者。
    private enum class DataPath(
        val mgr: String,
        val info: String,
        val method: String,
        val keyField: String,
        val pkgField: String?,
        val providerField: String,
    ) {
        C16("z3.h0", "z3.w", "e", "A", "G", "D"),
        C15("i4.t", "i4.o", "f", "x", null, "f"),
    }

    @Volatile
    private var mounted = false

    @Volatile
    private var activePath: DataPath? = null
    internal val connected: Boolean get() = activePath != null

    @Volatile
    var onActivity: ((SeedlingActivity?, String) -> Unit)? = null
    var onRemove: ((String) -> Unit)? = null

    @Synchronized
    fun install(api: XposedInterface, classLoader: ClassLoader) {
        if (mounted) return
        val dataCls = try {
            Class.forName(CLASS_UI_DATA, false, classLoader)
        } catch (t: Throwable) {
            Lg.w(TAG, "seedling-data: UIData anchor absent, skipped (${t.javaClass.simpleName})")
            return
        }
        for (path in DataPath.entries) {
            try {
                val mgrCls = Class.forName(path.mgr, false, classLoader)
                val infoCls = Class.forName(path.info, false, classLoader)
                val method = mgrCls.getDeclaredMethod(path.method, infoCls, dataCls)
                api.hook(method)
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val result = chain.proceed()
                        try {
                            val info = chain.getArg(0)
                            val data = chain.getArg(1)
                            if (info != null && data != null) onData(info, data, path)
                        } catch (t: Throwable) {
                            Lg.e(TAG, "seedling-data: extract failed", t)
                        }
                        result
                    }
                mounted = true
                activePath = path
                Lg.i(TAG, "seedling-data: mounted ${path.mgr}#${path.method} (UIData arrival, path=$path)")
                return
            } catch (_: Throwable) {
                // 该档不可达，试下一档
            }
        }
        Lg.w(TAG, "seedling-data: no data path reachable (C16/C15 both absent), skipped")
    }

    private fun str(obj: Any, name: String): String? = try {
        obj.javaClass.getField(name).get(obj) as? String
    } catch (_: Throwable) {
        null
    }

    private fun bool(obj: Any, name: String): Boolean = try {
        obj.javaClass.getField(name).getBoolean(obj)
    } catch (_: Throwable) {
        false
    }

    private fun int(obj: Any, name: String): Int = try {
        obj.javaClass.getField(name).getInt(obj)
    } catch (_: Throwable) {
        0
    }

    private fun readGetter(obj: Any, getter: String): Any? = try {
        obj.javaClass.getMethod(getter).invoke(obj)
    } catch (_: ReflectiveOperationException) {
        null
    }

    private fun statusProvider(info: Any, path: DataPath): Any? = runCatching {
        val status = when (path) {
            DataPath.C15 -> info.javaClass.name == "i4.x"
            DataPath.C16 -> (info.javaClass.getField("e").get(info) as? Enum<*>)?.name == "ENTRY_STATUS_BAR"
        }
        if (status) info.javaClass.getField(path.providerField).get(info) else null
    }.getOrNull()

    private fun progressCell(remote: Any?): Any? {
        if (remote == null) return null
        val map = readGetter(remote, "getProgressDataMap") as? Map<*, *> ?: return null
        return map["progress"] ?: map["t_progress"] ?: map.values.singleOrNull()
    }

    private fun progressFraction(progress: Any?): Float? {
        if (progress == null) return null
        val percent = readGetter(progress, "getProgressPercent") as? Number ?: return null
        return (percent.toFloat() / 100f).takeIf { it in 0f..1f }
    }

    private fun templateColor(cell: Any?, getter: String = "getColor"): Int? {
        val value = cell?.let { readGetter(it, getter) as? String }?.trim() ?: return null
        if (!value.startsWith('#') || (value.length != 7 && value.length != 9)) return null
        return try {
            android.graphics.Color.parseColor(value).takeIf { android.graphics.Color.alpha(it) > 0 }
        } catch (_: IllegalArgumentException) { null }
    }

    private fun templateText(map: Map<*, *>?, key: String): String? {
        val cell = map?.get(key) ?: return null
        return (readGetter(cell, "getText") as? String)?.takeIf { it.isNotBlank() }
    }

    /** 字段名漂移兜底：取第一个非空公开 String 字段当 key。 */
    private fun firstStringField(obj: Any): String? = try {
        obj.javaClass.fields.firstNotNullOfOrNull { f ->
            if (f.type == String::class.java) (f.get(obj) as? String)?.takeIf { it.isNotEmpty() } else null
        }
    } catch (_: Throwable) {
        null
    }

    private fun onData(info: Any, data: Any, path: DataPath) {
        // key/pkg 字段名两档可能漂移：先按档取，回落扫 info 的 String 字段 + UIData.dataSourcePkgName
        val key = str(info, path.keyField) ?: firstStringField(info) ?: return
        val provider = statusProvider(info, path)
        val pkg = (readGetter(data, "getDataSourcePkgName") as? String)?.takeIf { it.isNotBlank() }
            ?: str(data, "dataSourcePkgName")?.takeIf { it.isNotBlank() }
            ?: (provider?.let { readGetter(it, "getBusinessPkgName") } as? String)?.takeIf { it.isNotBlank() }
            ?: path.pkgField?.let { str(info, it) }?.takeIf { it.isNotBlank() }
            ?: "unknown"
        val remote = if (path == DataPath.C16) readGetter(data, "getRemoteViewUIData") else null
        val textMap = remote?.let { readGetter(it, "getTextDataMap") as? Map<*, *> }
        val primary = templateText(textMap, "title")
        val secondary = templateText(textMap, "content")
        val title = ((readGetter(data, "getTitle") as? String) ?: str(data, "title"))?.takeIf { it.isNotBlank() }
            ?: primary.orEmpty()
        val des = ((readGetter(data, "getDes") as? String) ?: str(data, "des"))?.takeIf { it.isNotBlank() }
            ?: secondary.orEmpty()
        val milestone = readGetter(data, "isMilestone") as? Boolean
            ?: readGetter(data, "getIsMilestone") as? Boolean ?: bool(data, "isMilestone")
        val remindLevel = (readGetter(data, "getRemindLevel") as? Number)?.toInt() ?: int(data, "remindLevel")
        val category = (readGetter(data, "getCategory") as? String) ?: str(data, "category").orEmpty()
        val shouldShow = (readGetter(data, "getShouldShow") as? Boolean) ?: try {
            data.javaClass.getField("shouldShow").getBoolean(data)
        } catch (_: ReflectiveOperationException) { true }
        if (!shouldShow) {
            Lg.i(TAG, "seedling-data: shouldShow=false key=$key")
            val id = "seedling:$key"
            releaseAssets(id)
            onRemove?.invoke(id)
            return
        }
        val kind0 = kindOf(pkg, category)
        val code = SeedlingCodeExtractor.extract(title, des)
        val kind = if (code != null) SeedlingKind.CODE else kind0
        val label = if (code != null) {
            "验证码 $code"
        } else if (des.isNotEmpty() && title.isNotEmpty()) "$title · $des" else title.ifEmpty { des }
        val id = "seedling:$key"
        val cell = progressCell(remote)
        val images = SeedlingIconPolicy.imageCells(remote?.let { readGetter(it, "getImageDataMap") as? Map<*, *> })
        val assets = SeedlingIconAssets.update(
            id, provider, readGetter(data, "getIcon") as? Bitmap,
            images.left?.let { readGetter(it, "getData") as? ByteArray },
            images.right?.let { readGetter(it, "getData") as? ByteArray },
            cell?.let { readGetter(it, "getProgressIcon") as? ByteArray },
            templateColor(cell, "getProgressBackgroundColor"),
        )
        val icon = assets.left?.bitmap
        val nativeTrailing = assets.right?.bitmap != null
        val progress = progressFraction(cell) ?: assets.fraction
        val split = primary != null && secondary != null && primary != secondary &&
            (kind == SeedlingKind.UNKNOWN || kind == SeedlingKind.LIVE_UPDATE || kind == SeedlingKind.STATUS)
        val compactLabel = if (split) "$primary · $secondary" else label
        fun populated(name: String) = (readGetter(data, name) as? Map<*, *>)?.isNotEmpty() == true
        val nativePanel = com.coloros16.liquidglass.engine.SeedlingNativeOwnership.needsPanel(
            requested = readGetter(data, "isRequestShowPanel") == true,
            provider = provider != null,
            tree = readGetter(data, "getRootNode") != null,
            panelActions = populated("getPanelActionConfigMap"),
            interactions = populated("getInteractionData") || populated("getExtensibleActionMap"),
        )
        SeedlingIslandWindow.updateOwnership { update(id, category, compactLabel, nativePanel) }
        val directOpen = label.isBlank() && progress == null &&
            com.coloros16.liquidglass.engine.SeedlingOpenSourcePolicy.launchablePackage(pkg)
        if (!nativePanel && label.isBlank() && icon == null && !nativeTrailing && progress == null) {
            SeedlingIconAssets.release(id)
            val now = SystemClock.uptimeMillis()
            val previous = emptyLogAt.get(id)
            if (previous == null || now - previous >= 5_000L) {
                emptyLogAt.put(id, now)
                Lg.i(TAG, "seedling-data: empty payload id=$id pkg=$pkg")
            }
            return
        }
        val activity = SeedlingActivity(
            id = id,
            source = pkg,
            kind = kind,
            priority = if (milestone || remindLevel >= 11) 85 else kind.defaultPriority,
            startedAtElapsedMs = if (kind == SeedlingKind.TIMER) 0L else SystemClock.elapsedRealtime(),
            updatedAtElapsedMs = SystemClock.elapsedRealtime(),
            navigation = category.contains("navigation", ignoreCase = true),
            expandable = !directOpen,
            compact = SeedlingCompact(
                leading = if (split) SeedlingElement.Text(primary.orEmpty()) else SeedlingElement.Symbol(symbolOf(kind)),
                label = compactLabel,
                trailing = when {
                    split -> SeedlingElement.Text(secondary.orEmpty())
                    nativeTrailing -> SeedlingElement.Symbol("NATIVE_ICON")
                    directOpen -> SeedlingElement.Symbol("ARROW")
                    else -> null
                },
                contentId = "seedling:$key:$title",
                leftColorArgb = if (split) templateColor(textMap?.get("title")) else null,
                rightColorArgb = templateColor(textMap?.get(if (secondary != null) "content" else "title")),
                progressColorArgb = templateColor(cell, "getProgressColor"),
            ),
            expanded = SeedlingExpanded(
                template = templateOf(kind),
                title = if (code != null) "验证码" else title,
                subtitle = if (code != null) code else des,
                progressFraction = progress,
                timerSnapshot = if (kind == SeedlingKind.TIMER) {
                    com.coloros16.liquidglass.engine.SeedlingTimerText.snapshot(des, title)
                } else "",
                milestone = milestone || remindLevel >= 11,
            ),
        )
        Lg.i(TAG, "seedling-data: kind=$kind split=$split direct=$directOpen milestone=$milestone remind=$remindLevel icon=${icon != null} rightIcon=$nativeTrailing progressIcon=${assets.progress?.bitmap != null} progress=${progress != null} code=${code != null} nativePanel=$nativePanel")
        onActivity?.invoke(activity, "data")
    }

    private fun kindOf(pkg: String, category: String): SeedlingKind {
        val p = pkg.lowercase()
        val c = category.lowercase()
        return when {
            "alarmclock" in p || "deskclock" in p || "timer" in c -> SeedlingKind.TIMER
            "soundrecorder" in p || "recorder" in p || "record" in c -> SeedlingKind.RECORDING
            "incallui" in p || "telecom" in p || "call" in c -> SeedlingKind.CALL
            "music" in p || "media" in c -> SeedlingKind.MEDIA
            "mms" in p || "message" in c || "sms" in p -> SeedlingKind.MESSAGE
            "meituan" in p || "eleme" in p || "didi" in p || "delivery" in c || "taxi" in c -> SeedlingKind.LIVE_UPDATE
            else -> SeedlingKind.UNKNOWN
        }
    }

    private fun symbolOf(kind: SeedlingKind): String = when (kind) {
        SeedlingKind.TIMER -> "TIMER"
        SeedlingKind.CALL -> "PHONE"
        SeedlingKind.MEDIA -> "MUSIC"
        SeedlingKind.MESSAGE -> "MESSAGE"
        SeedlingKind.LIVE_UPDATE -> "NAVIGATION"
        SeedlingKind.RECORDING -> "MIC"
        SeedlingKind.STATUS -> "MIC"
        else -> "INFO"
    }

    private fun templateOf(kind: SeedlingKind): SeedlingTemplate = when (kind) {
        SeedlingKind.TIMER -> SeedlingTemplate.TIMER
        SeedlingKind.CALL -> SeedlingTemplate.CALL
        SeedlingKind.MEDIA -> SeedlingTemplate.MEDIA
        SeedlingKind.MESSAGE -> SeedlingTemplate.MESSAGE
        SeedlingKind.LIVE_UPDATE -> SeedlingTemplate.PROGRESS
        else -> SeedlingTemplate.GENERIC
    }

}
