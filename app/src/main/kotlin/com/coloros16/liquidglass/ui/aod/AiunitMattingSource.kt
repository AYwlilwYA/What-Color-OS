package com.coloros16.liquidglass.ui.aod

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import com.coloros16.liquidglass.engine.effect.SubjectMask
import com.coloros16.liquidglass.log.Lg
import dalvik.system.DexClassLoader
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile

/**
 * 掩码来源：借用设备上 Wallpapers 自带的本地抠图客户端（aiunit wallpaper_matting）。
 *
 * 不内置厂商代码：运行时从系统 Wallpapers APK 取 dex 建类加载器，再反射调用它的
 * `WallPaperMattingClient`。初始化与推理都在后台线程，只在景深/液态效果选中时才发生。
 * 任一环节不可用即返回 null，由调用方按「无掩码」降级，不做任何近似顶替。
 */
object AiunitMattingSource : SubjectMaskProvider.Source {

    private const val TAG = "LgAodSubject"
    private const val CLIENT_CLASS = "com.oplus.aiuint.open.wallpaper.WallPaperMattingClient"
    private const val HOST_PACKAGE = "com.oplus.wallpapers"
    private const val SERVICE_PACKAGE = "com.oplus.aiunit"
    private const val DETECT_NAME = "wallpaper_matting"
    private const val DEX_DIR = "lg-aiunit-dex"
    private const val MARKER = "host.info"
    private const val THROTTLE_MS = 5000L

    /** 未打分哨兵：插件按美学评分门槛过滤，系统侧在异步评分前也传这个值。 */
    private const val UNSCORED = 10f

    /** 服务端只认这四项之一作为调用方授权凭据（签名级，普通应用无法被授予）。 */
    private val AUTH_PERMISSIONS = arrayOf(
        "com.oplus.permission.safe.AUTHENTICATE",
        "com.oppo.permission.safe.AUTHENTICATE",
        "oplus.permission.OPLUS_COMPONENT_SAFE",
        "oppo.permission.OPPO_COMPONENT_SAFE",
    )

    private val lock = Any()

    @Volatile
    private var installed = false

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var client: Any? = null

    private var lastFailKey: String? = null
    private var lastFailAt = 0L

    /** 幂等注册；重复调用不重建。 */
    fun ensureInstalled(context: Context?) {
        if (installed || context == null) return
        synchronized(lock) {
            if (installed) return
            installed = true
            appContext = context.applicationContext ?: context
            SubjectMaskProvider.install(this)
            Lg.i(TAG, "aiunit-source installed")
        }
    }

    override fun maskFor(source: Bitmap, width: Int, height: Int): SubjectMask? {
        val ctx = appContext ?: return null
        val bmp = matting(ctx, source) ?: return null
        val mask = toMask(bmp)
        if (bmp !== source) bmp.recycle()
        if (mask == null) return null
        return mask.resampled(width, height)
    }

    private fun matting(ctx: Context, source: Bitmap): Bitmap? {
        val instance = client(ctx) ?: return null
        val result = call(instance, source) ?: return null
        val code = codeOf(result)
        val bitmap = resultBitmap(result)
        if (bitmap == null) {
            failOnce("empty|$code", "matting 无结果 code=$code msg=${msgOf(result)}")
            return null
        }
        Lg.i(TAG, "aiunit-mask code=$code out=${bitmap.width}x${bitmap.height}")
        return hardCopy(bitmap)
    }

    /**
     * 调抠图：评分按「未打分」哨兵值传入。
     *
     * 插件先做美学门槛，低于 2.5 的图片直接拒绝；系统壁纸侧在异步评分回来前
     * 也传同一个哨兵值，因此这里保持同一条路径。
     */
    private fun call(instance: Any, source: Bitmap): Any? = try {
        val method = instance.javaClass.getMethod(
            "matting",
            java.lang.Boolean.TYPE,
            Bitmap::class.java,
            java.lang.Float.TYPE,
            IntArray::class.java,
        )
        method.invoke(instance, false, source, UNSCORED, IntArray(0))
    } catch (t: Throwable) {
        failOnce("call|${rootOf(t).javaClass.simpleName}", "matting 调用失败 ${describe(t)}")
        null
    }

    private fun codeOf(result: Any): Int =
        runCatching { result.javaClass.getMethod("getCode").invoke(result) as Int }.getOrDefault(-1)

    private fun msgOf(result: Any): Any? =
        runCatching { result.javaClass.getMethod("getErrorMsg").invoke(result) }.getOrNull()

    private fun resultBitmap(result: Any): Bitmap? =
        runCatching { result.javaClass.getMethod("getResultBitmap").invoke(result) as? Bitmap }.getOrNull()

    private fun client(ctx: Context): Any? {
        client?.let { return it }
        synchronized(lock) {
            client?.let { return it }
            val ai = runCatching {
                ctx.packageManager.getPackageInfo(SERVICE_PACKAGE, 0)
            }.getOrNull()
            Lg.i(
                TAG,
                "aiunit-service visible=${ai != null} ver=${ai?.versionName} code=${ai?.longVersionCode}",
            )
            if (ai == null) {
                failOnce("novisible", "aiunit 服务包不可见，客户端连接必然失败")
                return null
            }
            if (!authorized(ctx)) {
                failOnce("unauth", "当前进程未持 aiunit 授权权限，抠图仅在系统进程内可用")
                return null
            }
            return try {
                val loader = dexLoader(ctx) ?: return null
                enableSdkDebug(loader, ctx)
                forceAuthStyle(loader)
                val cls = Class.forName(CLIENT_CLASS, true, loader)
                val instance = cls.getConstructor(Context::class.java).newInstance(ctx)
                val version = cls.getMethod("init").invoke(instance)
                Lg.i(TAG, "aiunit-client ready version=$version")
                logSdkState(loader, ctx)
                logSupportState(instance, ctx)
                client = instance
                instance
            } catch (t: Throwable) {
                failOnce("init|${rootOf(t).javaClass.simpleName}", "客户端初始化失败 ${describe(t)}")
                null
            }
        }
    }

    /** 打开 SDK 自身日志：连接/授权失败原因只在它的 d 级日志里。 */
    private fun enableSdkDebug(loader: ClassLoader, ctx: Context) {
        runCatching {
            val cls = Class.forName("com.oplus.aiunit.core.utils.AILog", true, loader)
            val instance = cls.getField("INSTANCE").get(null)
            cls.getMethod("init", Context::class.java, java.lang.Boolean.TYPE)
                .invoke(instance, ctx, true)
            Lg.i(TAG, "aiunit-debug on")
        }.onFailure {
            Lg.w(TAG, "aiunit-debug fail ${it.javaClass.simpleName}: ${it.message}")
        }
    }

    /** 检查当前进程是否持有服务端认可的授权权限；不持有则连接必被拒。 */
    private fun authorized(ctx: Context): Boolean {
        for (perm in AUTH_PERMISSIONS) {
            val ok = ctx.checkPermission(perm, android.os.Process.myPid(), android.os.Process.myUid()) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            if (ok) {
                Lg.i(TAG, "aiunit-auth perm=$perm")
                return true
            }
        }
        return false
    }

    /**
     * 让 SDK 的请求带内部授权样式。
     *
     * SDK 从调用方清单读 `com.oplus.aiunit.auth_style`，系统进程没有该元数据时为空，
     * 服务端会走应用白名单而非权限校验；此处直接把它的缓存值置为内部样式 `0`。
     */
    private fun forceAuthStyle(loader: ClassLoader) {
        runCatching {
            val cls = Class.forName("com.oplus.aiunit.vision.m9", true, loader)
            val field = cls.getDeclaredField("a").apply { isAccessible = true }
            field.set(null, "0")
            Lg.i(TAG, "aiunit-auth style=0")
        }.onFailure {
            Lg.w(TAG, "aiunit-auth style patch fail ${it.javaClass.simpleName}: ${it.message}")
        }
    }

    /** 记录 SDK 自检状态：连不上服务时区分「设备不支持」与「服务未连上」。 */
    private fun logSdkState(loader: ClassLoader, ctx: Context) {
        runCatching {
            val cls = Class.forName("com.oplus.aiunit.core.AIUnit", true, loader)
            val instance = cls.getField("INSTANCE").get(null)
            val connected = cls.getMethod("isConnected").invoke(instance)
            val supported = cls.getMethod(
                "isDetectSupported",
                Context::class.java,
                String::class.java,
            ).invoke(instance, ctx, DETECT_NAME)
            Lg.i(TAG, "aiunit-state connected=$connected detect=$DETECT_NAME supported=$supported")
        }.onFailure {
            Lg.i(TAG, "aiunit-state n/a ${it.javaClass.simpleName}: ${it.message}")
        }
    }

    /**
     * 记录客户端自身的支持/连接状态。
     *
     * 客户端基类持 `isSupported`（抠图数据是否就绪）与 `isConnected`，两者任一为 false
     * 都会让调用直接返回失败；报文里的篇目与本地查询结果一并打出，便于区分环境问题。
     */
    private fun logSupportState(instance: Any, ctx: Context) {
        val base = instance.javaClass.superclass ?: return
        val supported = runCatching { base.getMethod("isSupported").invoke(instance) }.getOrNull()
        val detect = runCatching { base.getMethod("getDetectName").invoke(instance) }.getOrNull()
        val connected = runCatching {
            val field = base.getDeclaredField("isConnected").apply { isAccessible = true }
            (field.get(instance) as? java.util.concurrent.atomic.AtomicBoolean)?.get()
        }.getOrNull()
        Lg.i(TAG, "aiunit-client state supported=$supported connected=$connected detect=$detect")

        val settings = runCatching {
            Class.forName("com.oplus.aiunit.toolkits.AISettings", true, base.classLoader)
        }.getOrNull() ?: return
        val available = runCatching {
            settings.getMethod(
                "e",
                Context::class.java,
                String::class.java,
                android.os.Bundle::class.java,
            ).invoke(null, ctx, DETECT_NAME, null)
        }.getOrNull()
        val detail = runCatching {
            val dz = settings.getMethod(
                "c",
                Context::class.java,
                String::class.java,
                android.os.Bundle::class.java,
            ).invoke(null, ctx, DETECT_NAME, null)
            val bundle = dz.javaClass.getMethod("b").invoke(dz) as? android.os.Bundle
            val state = dz.javaClass.getMethod("c").invoke(dz)
            val unitSupported = dz.javaClass.getMethod("d").invoke(dz)
            val dataAvailable = dz.javaClass.getMethod("e").invoke(dz)
            "state=$state supported=$unitSupported available=$dataAvailable keys=${bundle?.keySet()?.joinToString(",")}"
        }.getOrNull()
        Lg.i(TAG, "aiunit-detect available=$available $detail")
    }

    private fun dexLoader(ctx: Context): ClassLoader? {
        val info = try {
            ctx.packageManager.getApplicationInfo(HOST_PACKAGE, 0)
        } catch (t: Throwable) {
            failOnce("pkg|${t.javaClass.simpleName}", "取不到宿主 APK 信息: ${t.message}")
            return null
        }
        val apk = File(info.sourceDir)
        val dir = File(ctx.codeCacheDir, DEX_DIR)
        val stamp = "${apk.absolutePath}|${apk.length()}|${apk.lastModified()}"
        val dexFiles = extractDex(apk, dir, stamp) ?: return null
        val path = dexFiles.joinToString(File.pathSeparator) { it.absolutePath }
        val libDir = runCatching {
            ctx.packageManager.getApplicationInfo(SERVICE_PACKAGE, 0).nativeLibraryDir
        }.getOrNull()?.let { primary ->
            // 原生库在 aiunit 名下；data 目录可能受 SELinux 限制，系统只读副本一并作为候选。
            (listOf(primary, "/product/app/AIUnit/lib/arm64", "/product/app/AIMemory/lib/arm64"))
                .filter { File(it).isDirectory }
                .joinToString(File.pathSeparator)
        }
        // 只用引导类加载器作父级：宿主 dex 自带整套 Kotlin，走父级会命中宿主进程里的旧版本。
        val parent = ClassLoader.getSystemClassLoader().parent ?: ClassLoader.getSystemClassLoader()
        return try {
            DexClassLoader(path, null, libDir, parent).also {
                Lg.i(TAG, "aiunit-loader lib=$libDir parent=${parent.javaClass.simpleName}")
            }
        } catch (t: Throwable) {
            failOnce("loader|${t.javaClass.simpleName}", "建类加载器失败: ${t.message}")
            null
        }
    }

    private fun extractDex(apk: File, dir: File, stamp: String): List<File>? {
        if (!dir.isDirectory && !dir.mkdirs()) {
            failOnce("mkdir", "无法建缓存目录 $dir")
            return null
        }
        val marker = File(dir, MARKER)
        val reuse = marker.isFile && runCatching { marker.readText() }.getOrNull() == stamp &&
            dir.listFiles()?.any { it.name.startsWith("classes") && it.name.endsWith(".dex") } == true
        if (reuse) {
            return dir.listFiles()
                ?.filter { it.name.startsWith("classes") && it.name.endsWith(".dex") }
                ?.onEach { if (it.canWrite()) it.setReadOnly() }
                ?.sortedBy { it.name }
        }
        return try {
            val written = mutableListOf<File>()
            ZipFile(apk).use { zip ->
                for (entry in zip.entries()) {
                    if (!entry.name.matches(Regex("^classes(\\d*)\\.dex$"))) continue
                    val target = File(dir, entry.name)
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(target).use { output -> input.copyTo(output) }
                    }
                    target.setReadOnly()
                    written += target
                }
            }
            if (written.isEmpty()) {
                failOnce("dex-empty", "宿主 APK 内没有 dex")
                return null
            }
            marker.writeText(stamp)
            Lg.i(TAG, "aiunit-dex ready n=${written.size} bytes=${written.sumOf { it.length() }}")
            written.sortedBy { it.name }
        } catch (t: Throwable) {
            failOnce("dex|${t.javaClass.simpleName}", "解出 dex 失败: ${t.message}")
            null
        }
    }

    /**
     * 结果可能是「抠好的 RGBA 主体图」，也可能是「不透明灰度掩码」。
     *
     * 有透明像素就取 alpha 通道；否则取亮度（主体为白）。
     */
    private fun toMask(bitmap: Bitmap): SubjectMask? {
        val copy = hardCopy(bitmap) ?: return null
        try {
            val w = copy.width
            val h = copy.height
            if (w < 2 || h < 2) return null
            val pixels = IntArray(w * h)
            copy.getPixels(pixels, 0, w, 0, 0, w, h)
            var alphaUsed = false
            for (p in pixels) {
                if ((p ushr 24) != 0xFF) {
                    alphaUsed = true
                    break
                }
            }
            val alpha = ByteArray(w * h) { i ->
                val p = pixels[i]
                val value = if (alphaUsed) {
                    p ushr 24
                } else {
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    (r * 77 + g * 151 + b * 28) shr 8
                }
                value.toByte()
            }
            val mask = SubjectMask(w, h, alpha)
            Lg.i(
                TAG,
                "aiunit-mask fmt=${copy.config} alpha=$alphaUsed coverage=${"%.3f".format(mask.coverage())}",
            )
            return mask
        } finally {
            if (copy !== bitmap) copy.recycle()
        }
    }

    private fun hardCopy(bitmap: Bitmap): Bitmap? = try {
        if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            bitmap
        }
    } catch (t: Throwable) {
        failOnce("copy|${t.javaClass.simpleName}", "读位图失败: ${t.message}")
        null
    }

    /** 剥掉反射包装，取真正的异常。 */
    private fun rootOf(t: Throwable): Throwable {
        var cur = t
        while (cur is java.lang.reflect.InvocationTargetException && cur.targetException != null) {
            cur = cur.targetException
        }
        return cur
    }

    /** 异常描述：根因类型、消息与首个栈帧，反射调用链下只打包装类型没有诊断价值。 */
    private fun describe(t: Throwable): String {
        val root = rootOf(t)
        val frame = root.stackTrace.firstOrNull()?.let { "${it.className}.${it.methodName}:${it.lineNumber}" }
        return "${root.javaClass.simpleName}: ${root.message} @$frame"
    }

    private fun failOnce(key: String, msg: String) {
        val now = SystemClock.uptimeMillis()
        if (key == lastFailKey && now - lastFailAt < THROTTLE_MS) return
        lastFailKey = key
        lastFailAt = now
        Lg.w(TAG, "aiunit-$key: $msg")
    }
}
