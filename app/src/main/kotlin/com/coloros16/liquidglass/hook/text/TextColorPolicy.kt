package com.coloros16.liquidglass.hook.text

import android.widget.TextView
import com.coloros16.liquidglass.engine.FlipGuard
import com.coloros16.liquidglass.hook.BlurDrawHook
import com.coloros16.liquidglass.hook.spec.EngineLog
import com.coloros16.liquidglass.log.Lg
import java.lang.reflect.Method
import java.util.WeakHashMap

/**
 * 文字可读性颜色注入优先级链：反转取色 > 面板头部时钟 > 文字强制白 > heads-up 跟随系统取色。
 * 单一入口，杜绝各路径独立判定造成「一个白一个黑」。
 */
object TextColorPolicy {

    private const val TAG = "LiquidGlass"

    /** `QsColorUtil.getQsColorState()` 反射（挂载期由 BlurDrawHook 解析写入）。 */
    @Volatile
    internal var mQsColorUtilGetState: Method? = null

    private var lastLoggedQsColorState = Int.MIN_VALUE

    /** 给定 TextView + 原色 + 屏幕坐标，按优先级返回注入色；返回 null = 不注入（保持系统色）。
     *  调用方负责前置排除（状态栏 / 展开按钮 / app 彩色 / 未 attach）与缓存 / 防自循环注入尾。 */
    fun resolveReadableTextColor(
        textView: TextView,
        originalColor: Int,
        screenX: Int,
        screenY: Int,
        previousInjected: Int = 0,
    ): Int? {
        // 灭屏 / doze 期间抓到的背景亮度不可信（整屏黑帧会判成白字），此期间一律不改颜色；
        // 刚亮屏、首帧实测还没回来时同样不改，避免拿睡前那份旧数据翻转一次。
        // 面板运动期由调用方在触碰缓存之前拦掉（见 textDecisionSettled）。
        if (!BlurDrawHook.colorDecisionReady()) return null
        val tvTag = textView.javaClass.name.substringAfterLast('.')
        // 预设覆盖：文字所在玻璃区域的宿主类绑定预设时，反色/强制白按预设值（未设键回落全局开关）
        val hostCls = TextScopeMatcher.glassRegionHostAt(screenX, screenY, textView)
        val ov = com.coloros16.liquidglass.glass.GlassRegistry.overridesForClass(hostCls)
        val forceWhite = ov?.get(com.coloros16.liquidglass.config.Prefs.KEY_TEXT_FORCE_WHITE_ENABLE)
            ?.let { it > 0.5f } ?: BlurDrawHook.textForceWhiteEnabled
        val contrast = ov?.get(com.coloros16.liquidglass.config.Prefs.KEY_TEXT_CONTRAST_ENABLE)
            ?.let { it > 0.5f } ?: BlurDrawHook.textContrastEnabled
        // 面板文字按结构判定（rootView 是 shade 窗口），不吃会抖的可见性事件布尔
        val panelText = BlurDrawHook.shadeActiveNow() || TextScopeMatcher.isInShadeWindow(textView)
        // 文字自身矩形内的背景亮度，不是整块网格均值
        val rectBrightness = backgroundBrightnessFor(textView, screenX, screenY, panelText)
        // 1. 反转取色优先：开了反转就按背景亮度判黑白，避免强制白把浅底文字也刷白
        if (contrast && hostCls != null) {
            val injected = systemQsColorInjected(
                originalColor, rectBrightness, screenX, screenY, previousInjected,
                guard = guardFor(textView), tvTag = tvTag, panelText = panelText,
            )
            if (EngineLog.fullLogEnabled()) EngineLog.log("TextColor", "decide rule=contrast tv=$tvTag x=$screenX y=$screenY color=0x${injected.toString(16)}")
            return injected
        }
        // 2. 面板头部时钟/日期：随面板整体背景亮度取色（头部无元素级玻璃区域，按压暗后的可见亮度判）
        if (contrast && TextScopeMatcher.isQsPanelHeaderText(textView)) {
            val injected = systemQsColorInjected(
                originalColor, rectBrightness, screenX, screenY, previousInjected, panelLevel = true,
                guard = guardFor(textView), tvTag = tvTag, panelText = panelText,
            )
            if (EngineLog.fullLogEnabled()) EngineLog.log("TextColor", "decide rule=panelHeader tv=$tvTag x=$screenX y=$screenY color=0x${injected.toString(16)}")
            return injected
        }
        // 3. 文字强制白：未开反转时，玻璃区域内 / heads-up 窗口内中性色文字恒白/灰
        if (forceWhite) {
            if (hostCls != null || TextScopeMatcher.isInHeadsUpWindow(textView)) {
                val a = (originalColor ushr 24) and 0xFF
                val injected = (a shl 24) or (BlurDrawHook.maskTextColor and 0x00FFFFFF)
                if (EngineLog.fullLogEnabled()) EngineLog.log("TextColor", "decide rule=forceWhite tv=$tvTag x=$screenX y=$screenY color=0x${injected.toString(16)}")
                return injected
            }
        }
        // 4. heads-up 跟随系统取色：heads-up 窗口内中性色文字按系统黑白通道（深底白字 / 浅底黑字）
        if (TextScopeMatcher.isHeadsUpTextFollowArea(textView)) {
            val injected = systemQsColorInjected(originalColor, previous = previousInjected, tvTag = tvTag)
            if (EngineLog.fullLogEnabled()) EngineLog.log("TextColor", "decide rule=headsupFollow tv=$tvTag x=$screenX y=$screenY color=0x${injected.toString(16)}")
            return injected
        }
        if (EngineLog.fullLogEnabled()) EngineLog.log("TextColor", "decide rule=none tv=$tvTag x=$screenX y=$screenY")
        return null
    }

    /** 每个文字控件一份翻转守卫：单帧转场 / 抓屏抓到上一屏时不翻色。 */
    private val flipGuards =
        java.util.Collections.synchronizedMap(WeakHashMap<TextView, FlipGuard>())

    private fun guardFor(textView: TextView): FlipGuard =
        flipGuards.getOrPut(textView) { FlipGuard(TEXT_FLIP_HOLD_MS) }

    /** 场景已变（面板开合 / 灭屏）：历史判定作废，停稳后按首帧实测直接定色，不再拖一次翻转。 */
    fun resetFlipGuards() {
        flipGuards.clear()
    }

    /**
     * 文字自身矩形（屏幕坐标）内的背景亮度。
     *
     * 同一状态只认一个数据源：面板活跃 = 含 shade / scrim 的可见抓图；收起态 = 渲染快照
     *（量的是应用内容，不是壁纸格）。两路互相顶替会让同一面板里的文字一半按面板、一半按
     * 未压暗壁纸判色，实测同一批文字 1s 内黑白对翻。
     */
    private fun backgroundBrightnessFor(
        textView: TextView,
        screenX: Int,
        screenY: Int,
        panelText: Boolean,
    ): Int {
        val w = textView.width
        val h = textView.height
        if (w <= 0 || h <= 0) return -1
        val l = screenX - w / 2
        val t = screenY - h / 2
        if (panelText) {
            val wallpaper = com.coloros16.liquidglass.hook.IosNotificationCenterHook.notificationWallpaper()
            if (wallpaper != null && wallpaper.config != android.graphics.Bitmap.Config.HARDWARE) {
                val root = textView.rootView
                val rw = root.width
                val rh = root.height
                if (rw > 0 && rh > rw && screenX in 0 until rw && screenY in 0 until rh) {
                    val scale = maxOf(rw.toFloat() / wallpaper.width, rh.toFloat() / wallpaper.height)
                    val luma = runCatching {
                        var sum = 0
                        // 在文字框内取九点，按下拉壁纸的压暗比例估算亮度。
                        for (j in -1..1) for (i in -1..1) {
                            val x = (wallpaper.width * .5f + (screenX + i * w / 3f - rw * .5f) / scale).toInt()
                            val y = (wallpaper.height * .5f + (screenY + j * h / 3f - rh * .5f) / scale).toInt()
                            val c = wallpaper.getPixel(x.coerceIn(0, wallpaper.width - 1), y.coerceIn(0, wallpaper.height - 1))
                            sum += (c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29
                        }
                        sum * 215 / (9 * 256 * 255)
                    }.getOrNull()
                    if (luma != null) return luma
                }
            }
            val v = BlurDrawHook.visibleBrightnessInRect(l, t, l + w, t + h)
            if (v >= 0) return v
            // 面板刚打开、含 shade 的可见图还没回来：先按面板底下那层内容判。
            // 这里交还系统旧色，首帧整片文字就是黑的，要等重新抓图才翻白。
            return BlurDrawHook.screenBrightnessInRect(l, t, l + w, t + h)
        }
        if (BlurDrawHook.headsUpActiveNow() && BlurDrawHook.visibleBrightnessAvailable()) {
            val v = BlurDrawHook.visibleBrightnessInRect(l, t, l + w, t + h)
            if (v >= 0) return v
        }
        return BlurDrawHook.screenBrightnessInRect(l, t, l + w, t + h)
    }

    /** 读取系统黑白通道决定注入色：0 → 深色字（保留原 alpha）；1 → 白色字（保留原 alpha）；
     *  2（null/无数据）/ 反射失败 → 返回 [original]（保持原样，不注入）。
     *  实测面板亮度可用时优先按亮度判，避免系统状态与实际背景不一致。 */
    private fun systemQsColorInjected(
        original: Int,
        rectBrightness: Int = -1,
        screenX: Int = -1,
        screenY: Int = -1,
        previous: Int = 0,
        panelLevel: Boolean = false,
        guard: FlipGuard? = null,
        tvTag: String = "-",
        panelText: Boolean = false,
    ): Int {
        val a = (original ushr 24) and 0xFF
        val aPrefix = a shl 24
        // 面板文字只认可见矩形：不再回退壁纸快照 / 亮度网格（两源混用会让同一批文字来回翻）
        val panelActive = panelText || BlurDrawHook.shadeActiveNow()
        val local = when {
            panelActive -> -1
            screenX < 0 || screenY < 0 -> -1
            else -> BlurDrawHook.localBrightnessAt(screenX, screenY)
        }
        val b = when {
            rectBrightness >= 0 -> rectBrightness
            panelActive -> -1
            local >= 0 -> local
            panelLevel -> if (BlurDrawHook.visiblePanelBrightness >= 0) BlurDrawHook.visiblePanelBrightness else BlurDrawHook.qsPanelBrightness
            else -> BlurDrawHook.qsPanelBrightness
        }
        if (b >= 0) {
            val rawLight = com.coloros16.liquidglass.engine.TextTintHysteresis.wantDarkText(
                b, BlurDrawHook.TEXT_CONTRAST_BRIGHTNESS_THRESHOLD, previous,
            )
            // 明显远离阈值时直接定色：边界滞回只在阈值附近有意义，远离阈值还沿用旧判定
            // 会把错误颜色多留几百毫秒（实测同一文字同亮度值先后判成白字与黑字，来回闪）
            val farFromThreshold = kotlin.math.abs(b - BlurDrawHook.TEXT_CONTRAST_BRIGHTNESS_THRESHOLD) >
                FLIP_GUARD_MARGIN
            val light = if (farFromThreshold) {
                guard?.force(rawLight)
                rawLight
            } else {
                guard?.decide(
                    rawLight,
                    android.os.SystemClock.uptimeMillis(),
                    seed = when (previous) {
                        0xFF000000.toInt() -> true
                        0xFFFFFFFF.toInt() -> false
                        else -> null
                    },
                ) ?: rawLight
            }
            val src = when {
                rectBrightness >= 0 ->
                    if (BlurDrawHook.shadeActiveNow() || BlurDrawHook.headsUpActiveNow()) "visibleRect" else "screenRect"
                local >= 0 -> "local@$screenX,$screenY"
                else -> "panelAvg"
            }
            logBrightnessDecision(b, light, src, tvTag, screenX, screenY)
            return if (light) aPrefix or 0x000000 else aPrefix or 0xFFFFFF
        }
        // 面板活跃却没有亮度数据：默认白字（浅底实测回来再改深色）。
        // 只在「确实有面板可见证据」时补抓，避免锁屏文字把整屏抓图拖成常驻负载。
        if (panelActive) {
            if (BlurDrawHook.shadeActiveNow() || panelLevel) BlurDrawHook.requestVisibleBrightnessRefresh()
            return aPrefix or 0xFFFFFF
        }
        return when (readQsColorState()) {
            0 -> aPrefix or 0x000000   // 亮背景 → 深色字
            1 -> aPrefix or 0xFFFFFF   // 暗背景 → 白色字
            else -> aPrefix or 0xFFFFFF // 未知（2/null/反射失败）→ 默认白字
        }
    }

    private var lastBrightnessLogged = Int.MIN_VALUE
    private var lastBrightnessLocalLogged = false
    private var lastBrightnessLogAtMs = 0L

    /** 取色判据的最小打印间隔：每个 TextView 各自取值，逐条打印会到百级条/秒。 */
    private const val BRIGHTNESS_LOG_GAP_MS = 1000L

    /** 距离阈值超过这个带宽才跳过翻转守卫（只放过黑帧 / 纯亮底这类离谱值，边界附近一律滞回）。 */
    private const val FLIP_GUARD_MARGIN = 80

    /** 文字取色的翻转最短保持时间：抓屏源抖动时不允许比这更快地改色。 */
    private const val TEXT_FLIP_HOLD_MS = 1200L

    /** 亮度取色判据（值变才打，且全局限频）。带控件与坐标，日志可定位到具体是哪块文字在变。 */
    private fun logBrightnessDecision(
        brightness: Int,
        lightBackground: Boolean,
        src: String,
        tvTag: String,
        screenX: Int,
        screenY: Int,
    ) {
        val isLocal = src != "panelAvg"
        if (brightness == lastBrightnessLogged && isLocal == lastBrightnessLocalLogged) return
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastBrightnessLogAtMs < BRIGHTNESS_LOG_GAP_MS) return
        lastBrightnessLogAtMs = now
        lastBrightnessLogged = brightness
        lastBrightnessLocalLogged = isLocal
        Lg.i(
            TAG,
            "text-contrast pick by brightness=$brightness src=$src tv=$tvTag@$screenX,$screenY " +
                "thr=${BlurDrawHook.TEXT_CONTRAST_BRIGHTNESS_THRESHOLD} " +
                "light=$lightBackground → ${if (lightBackground) "dark text" else "white text"}",
        )
    }

    /** 反射读取 `QsColorUtil.getQsColorState()`。失败/未解析返回 -1。 */
    private fun readQsColorState(): Int {
        val m = mQsColorUtilGetState ?: return -1
        val v = try {
            (m.invoke(null) as? Number)?.toInt() ?: -1
        } catch (t: Throwable) {
            -1
        }
        // 系统黑白通道值跳变才打一次（0 亮背景→深色字 / 1 暗背景→白字 / 2 null→原样 / -1 反射失败）
        if (v != lastLoggedQsColorState) {
            lastLoggedQsColorState = v
            Lg.i(TAG, "text-contrast: QsColorUtil.getQsColorState()=$v (0 light→dark text / 1 dark→white text / 2 null / -1 reflect fail)")
        }
        return v
    }
}
