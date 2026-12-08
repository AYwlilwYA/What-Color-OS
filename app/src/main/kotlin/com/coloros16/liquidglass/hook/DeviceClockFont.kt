package com.coloros16.liquidglass.hook

import android.graphics.Typeface
import com.coloros16.liquidglass.engine.ClockFontCandidate
import com.coloros16.liquidglass.engine.ClockFontCandidates
import com.coloros16.liquidglass.log.Lg
import java.io.File
import java.util.zip.ZipFile

/**
 * 时钟字型运行时从设备取：厂商原件不随包分发。
 *
 * 先试息屏应用 APK 内的时钟专用字型（解出缓存文件再 createFromFile），
 * 再试设备细体字库；全失败返回 null 交调用方退系统族。
 * 结果缓存，失败只降级字型不影响其它功能。
 */
object DeviceClockFont {

    private const val TAG = "LgClockFont"

    /** 解压缓存文件名（落在调用方给的缓存目录）。 */
    private const val CACHE_PREFIX = "lg-clock-"

    /** 字重变体缓存上限；超出清空重建，避免滑杆连拖时无限堆积。 */
    private const val MAX_VARIANTS = 8

    @Volatile private var cached: Typeface? = null

    @Volatile private var source: File? = null

    @Volatile private var resolved = false

    private val variants = HashMap<Int, Typeface>()

    /** 指定 asset 的字重实例，键为 `asset#wght`。 */
    private val named = HashMap<String, Typeface>()

    /**
     * 取设备时钟字型；[cacheDir] 用于存放从 APK 解出的字体文件。
     *
     * 只解析一次（成功或失败都记账），后续直接返回缓存。
     */
    fun obtain(cacheDir: File?): Typeface? {
        if (resolved) return cached
        synchronized(this) {
            if (resolved) return cached
            cached = resolve(cacheDir)
            resolved = true
            return cached
        }
    }

    /**
     * 取指定字重的设备时钟字型：可变字型按 wght 轴出实例。
     *
     * 非可变字型或建实例失败时退回默认实例，不阻断绘制。
     */
    fun obtain(cacheDir: File?, weight: Int): Typeface? {
        if (weight <= 0) return obtain(cacheDir)
        val file = resolveSource(cacheDir) ?: return obtain(cacheDir)
        synchronized(this) {
            variants[weight]?.let { return it }
            val face = runCatching {
                Typeface.Builder(file)
                    .setFontVariationSettings("'wght' $weight")
                    .build()
            }.getOrNull()
            if (face == null) return obtain(cacheDir)
            if (variants.size >= MAX_VARIANTS) variants.clear()
            variants[weight] = face
            Lg.i(TAG, "device-font-variant wght=$weight")
            return face
        }
    }

    /**
     * 按 asset 名取指定字重的设备字型。
     *
     * 官方息屏各视图各自指定字体（时间走 ClockPGX/GX，正文走 SysSans），
     * 故不能只认首个候选；[asset] 是 APK 内 asset 名（可带目录前缀）。
     */
    fun obtain(cacheDir: File?, asset: String, weight: Int): Typeface? {
        if (asset.isBlank()) return obtain(cacheDir)
        val key = "$asset#$weight"
        synchronized(this) { named[key]?.let { return it } }
        for (candidate in ClockFontCandidates.all()) {
            if (!candidate.path.endsWith(asset)) continue
            val file = runCatching { locate(candidate, cacheDir) }.getOrNull() ?: continue
            val face = buildVariant(file, weight) ?: continue
            synchronized(this) {
                if (named.size >= MAX_VARIANTS) named.clear()
                named[key] = face
            }
            Lg.i(TAG, "device-font-named asset=${asset.substringAfterLast('/')} wght=$weight")
            return face
        }
        Lg.i(TAG, "device-font-named-miss asset=$asset")
        return obtain(cacheDir)
    }

    /** 可变字型按 wght 轴出实例；建实例失败返回 null。 */
    private fun buildVariant(file: File, weight: Int): Typeface? = runCatching {
        if (weight > 0) {
            Typeface.Builder(file).setFontVariationSettings("'wght' $weight").build()
        } else {
            Typeface.createFromFile(file)
        }
    }.getOrNull()

    /** 已解析的字体文件；首次调用会触发候选解析。 */
    private fun resolveSource(cacheDir: File?): File? {
        obtain(cacheDir)
        return source
    }

    private fun resolve(cacheDir: File?): Typeface? {
        for (candidate in ClockFontCandidates.all()) {
            if (!ClockFontCandidates.usable(candidate)) continue
            val file = runCatching { locate(candidate, cacheDir) }.getOrNull() ?: continue
            // 原版布局默认 textWidget=330；可变字型的默认实例是 550，必须按 330 出实例。
            val face = buildVariant(file, ClockFontCandidates.DEFAULT_WEIGHT)
                ?: runCatching { Typeface.createFromFile(file) }.getOrNull() ?: continue
            source = file
            Lg.i(TAG, "device-font-ready src=${candidate.path} wght=${ClockFontCandidates.DEFAULT_WEIGHT}")
            return face
        }
        Lg.i(TAG, "device-font-miss: 设备无可用时钟字型，退系统族")
        return null
    }

    /** 定位候选对应的可读字体文件：APK 内 asset 先解到缓存。 */
    private fun locate(candidate: ClockFontCandidate, cacheDir: File?): File? {
        if (!candidate.fromApk) {
            val file = File(candidate.path)
            return file.takeIf { it.isFile && it.canRead() }
        }
        val apk = File(candidate.apkPath!!)
        if (!apk.isFile || !apk.canRead()) return null
        val dir = cacheDir ?: return null
        val out = File(dir, CACHE_PREFIX + candidate.path.substringAfterLast('/'))
        if (!out.isFile || out.length() <= 0L) {
            if (!extract(apk, candidate.path, out)) return null
        }
        return out
    }

    /** 从 APK 解出单个 asset；失败清掉半成品避免下次误用。 */
    private fun extract(apk: File, entryName: String, out: File): Boolean {
        return try {
            ZipFile(apk).use { zip ->
                val entry = zip.getEntry(entryName) ?: return false
                out.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input ->
                    out.outputStream().use { input.copyTo(it) }
                }
            }
            out.isFile && out.length() > 0L
        } catch (t: Throwable) {
            runCatching { out.delete() }
            Lg.i(TAG, "device-font-extract-fail entry=$entryName ${t.javaClass.simpleName}")
            false
        }
    }

    /** 热重载或换包后清账重解析。 */
    fun reset() {
        synchronized(this) {
            cached = null
            source = null
            resolved = false
            variants.clear()
            named.clear()
        }
    }
}
