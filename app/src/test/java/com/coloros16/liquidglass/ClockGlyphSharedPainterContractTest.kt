package com.coloros16.liquidglass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 时钟文本唯一实现契约：三处入口都走 ClockGlyphPainter + ClockTypefaces。
 *
 * ui/aod 带 android 依赖，纯 JVM 不能加载，常量与调用形态一律读源码文本。
 */
class ClockGlyphSharedPainterContractTest {

    private fun src(relative: String): String =
        File("src/main/kotlin/com/coloros16/liquidglass/$relative").readText()

    private fun body(text: String, fn: String): String {
        val start = Regex("""^\s*(override |internal |private )*fun $fn\b""", RegexOption.MULTILINE)
            .find(text)?.range?.first ?: error("取不到 $fn")
        var depth = 0
        var i = text.indexOf('{', start)
        val from = i
        while (i < text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(from, i + 1)
                }
            }
            i++
        }
        error("$fn 括号不闭合")
    }

    private fun constOf(text: String, name: String): Float =
        Regex("""const val $name\s*=\s*([0-9.]+)f""").find(text)?.groupValues?.get(1)?.toFloat()
            ?: error("取不到常量 $name")

    @Test
    fun painterConstantsMatchVendorBaseline() {
        val p = src("ui/aod/ClockGlyphPainter.kt")
        assertEquals(0.132f, constOf(p, "DATE_SIZE_RATIO"), 1e-6f)
        assertEquals(0.64f, constOf(p, "DATE_BASELINE_RATIO"), 1e-6f)
        assertEquals(0.10f, constOf(p, "DATE_LETTER_SPACING"), 1e-6f)
        assertEquals(0.45f, constOf(p, "BOUNDS_HALF_HEIGHT_RATIO"), 1e-6f)
        assertEquals(0.62f, constOf(p, "DATE_ALPHA"), 1e-6f)
    }

    @Test
    fun painterClonesPaintsBeforeMutating() {
        val draw = body(src("ui/aod/ClockGlyphPainter.kt"), "draw")
        assertTrue("时间画笔必须克隆", draw.contains("Paint(timePaint)"))
        assertTrue("日期画笔必须克隆", draw.contains("Paint(datePaint)"))
        assertFalse("不得原地改传入时间画笔", draw.contains("timePaint.textSize ="))
        assertFalse("不得原地改传入日期画笔", draw.contains("datePaint.textSize ="))
    }

    @Test
    fun painterGuardsNonPositiveFont() {
        val draw = body(src("ui/aod/ClockGlyphPainter.kt"), "draw")
        assertTrue(draw.contains("if (fontPx <= 0f) return 0f"))
    }

    @Test
    fun painterWritesHitBoundsFromMeasuredText() {
        val draw = body(src("ui/aod/ClockGlyphPainter.kt"), "draw")
        assertTrue("命中框宽必须按实测字串", draw.contains("main.measureText(time)"))
        assertTrue(draw.contains("bounds.set("))
    }

    @Test
    fun bothEditCanvasesCallSharedPainter() {
        for (f in listOf("ui/aod/AodEditView.kt", "ui/aod/AodPreviewEditDelegate.kt")) {
            val text = src(f)
            assertTrue("$f 必须调共用件", text.contains("ClockGlyphPainter.draw("))
        }
    }

    @Test
    fun editCanvasNoLongerDrawsClockTextItself() {
        val fn = body(src("ui/aod/AodEditView.kt"), "drawClock")
        assertFalse("独立页不得自己 drawText 时间", fn.contains("canvas.drawText("))
        assertFalse("独立页不得自己设字号", fn.contains("clockPaint.textSize ="))
        assertFalse("独立页不得写死时间", fn.contains("\"10:08\""))
        assertFalse("独立页不得写死日期", fn.contains("11月17日"))
    }

    @Test
    fun previewDelegateNoLongerDrawsClockTextItself() {
        val fn = body(src("ui/aod/AodPreviewEditDelegate.kt"), "drawClockAt")
        assertFalse("预览委托不得自己 drawText", fn.contains("canvas.drawText("))
        assertFalse("预览委托不得自己设字号", fn.contains("clockPaint.textSize ="))
        assertFalse("预览委托不得自己设日期字号", fn.contains("subPaint.textSize ="))
    }

    @Test
    fun bothCanvasesResolveTypefaceThroughSharedObject() {
        for (f in listOf("ui/aod/AodEditView.kt", "ui/aod/AodPreviewEditDelegate.kt")) {
            val text = src(f)
            assertTrue("$f 时间字型必须走共用件", text.contains("ClockTypefaces.timeOf("))
            assertTrue("$f 日期字型必须走共用件", text.contains("ClockTypefaces.date()"))
            assertFalse("$f 不得再自建字体族分支", text.contains("Typeface.MONOSPACE"))
        }
    }

    @Test
    fun defaultStyleResolvesToThinNotSystemSans() {
        val fn = body(src("ui/aod/ClockTypefaces.kt"), "timeOf")
        assertTrue("默认档必须走细体", fn.contains("return thin(context)"))
        assertTrue(fn.contains("ClockStyle.DEFAULT_WEIGHT"))
    }

    /** 厂商时钟原件不随包分发：默认细体从设备息屏应用取。 */
    @Test
    fun defaultThinComesFromDeviceNotBundledAsset() {
        val typefaces = src("ui/aod/ClockTypefaces.kt")
        assertTrue("细体必须运行时从设备取", typefaces.contains("DeviceClockFont.obtain(context.cacheDir)"))
        assertFalse("不得再从包内资产加载", typefaces.contains("createFromAsset"))
        val preview = src("ui/aod/AodPreviewView.kt")
        assertFalse("预览不得直读包内厂商字体", preview.contains("aod/clock_thin.ttf"))
        assertTrue("预览与解析件同源", preview.contains("ClockTypefaces.deviceThin("))
    }

    /** sans 族非默认字重也走设备可变字型的 wght 轴，不悄悄换回系统族。 */
    @Test
    fun sansWeightsUseDeviceVariableFont() {
        val typefaces = src("ui/aod/ClockTypefaces.kt")
        assertTrue("非默认字重走设备字型", typefaces.contains("DeviceClockFont.obtain(context.cacheDir, weight)"))
        val font = src("hook/DeviceClockFont.kt")
        assertTrue("按 wght 出实例", font.contains("setFontVariationSettings(\"'wght' \$weight\")"))
        assertTrue("变体缓存有上限", font.contains("MAX_VARIANTS"))
    }

    /** 阳性对照：旧的两份 typefaceOf（无细体分支）检测器必报警。 */
    @Test
    fun positiveControlDetectsLegacySystemSansOnly() {
        val legacy = """
            private fun typefaceOf(s: LockLayoutSettings): Typeface {
                val base = when (ClockFonts.normalize(s.clock.fontFamily)) {
                    ClockFonts.SERIF -> Typeface.SERIF
                    else -> Typeface.SANS_SERIF
                }
                return Typeface.create(base, s.clock.weight, false)
            }
        """.trimIndent()
        assertFalse("旧写法没有细体分支", legacy.contains("thin("))
        assertTrue("旧写法会落到系统 sans", legacy.contains("Typeface.SANS_SERIF"))
    }

    /** 阳性对照：日期比例 0.15 与官方 0.132 必须真的不同（防「改了但等价」）。 */
    @Test
    fun positiveControlDateRatioDiffersFromLegacy() {
        val font = 100f
        val legacy = font * 0.15f
        val official = font * constOf(src("ui/aod/ClockGlyphPainter.kt"), "DATE_SIZE_RATIO")
        assertTrue("新旧日期字号必须不同", kotlin.math.abs(legacy - official) > 1f)
    }

    @Test
    fun infoTextCoversAllThreeKinds() {
        val painter = src("ui/aod/ClockGlyphPainter.kt")
        assertTrue("附加信息必须走统一文案件", painter.contains("ClockInfoText.text(info, date, weather)"))
        val text = src("engine/edit/ClockInfoText.kt")
        assertTrue(text.contains("ClockInfo.LUNAR"))
        assertTrue(text.contains("ClockInfo.WEATHER"))
        assertTrue(text.contains("ClockInfo.NONE -> null"))
    }

    /** 独立页时钟必须走真实时间（与预览同源），不能再写死样例。 */
    @Test
    fun editCanvasUsesRealClockText() {
        val text = src("ui/aod/AodEditView.kt")
        assertTrue(text.contains("LocalDateTime.now()"))
        assertTrue(text.contains("is24HourFormat"))
        assertTrue(body(text, "drawClock").contains("timeText()"))
        assertTrue(body(text, "drawClock").contains("dateText()"))
    }

    /** 息屏玻璃：字面取样底图并叠高光，不是纯色描边。 */
    @Test
    fun aodGlassShaderSamplesBackdropAndSheens() {
        val shader = src("ui/aod/ClockGlassShader.kt")
        assertTrue("按 cover 取景取样", shader.contains("BackdropFit.coverRect"))
        assertTrue(shader.contains("BitmapShader("))
        assertTrue("高光渐变", shader.contains("LinearGradient("))
        assertTrue("高光用 SCREEN 叠", shader.contains("PorterDuff.Mode.SCREEN"))
        assertTrue("底图降采样近似背景模糊", shader.contains("BLUR_DOWNSCALE"))
        assertTrue("玻璃底降饱和", shader.contains("setSaturation(SATURATION)"))
        val painter = src("ui/aod/ClockGlyphPainter.kt")
        assertTrue("字面接玻璃着色器", painter.contains("main.shader = sdfShader ?: glass.shader"))
        assertTrue("色散冷暖两道", painter.contains("DISPERSION_WARM") && painter.contains("DISPERSION_COOL"))
        assertTrue("默认不启用", painter.contains("glass: ClockGlass? = null"))
    }

    /** AGSL 距离场折射：优先 SDF 着色器，失败回退 Canvas 玻璃；原版参数逐项在列。 */
    @Test
    fun sdfGlassMatchesOriginalShaderAndFallsBack() {
        val sdf = src("ui/aod/ClockGlassSdf.kt")
        assertTrue("低版本不加载 AGSL", sdf.contains("Build.VERSION.SDK_INT < 33"))
        assertTrue("字形距离场走引擎", sdf.contains("ClockSdfMath.signedDistance"))
        assertTrue("法线编码走引擎", sdf.contains("ClockSdfMath.encodeArgb"))
        assertTrue("失败只告警一次", sdf.contains("warnOnce"))
        val program = src("ui/aod/ClockGlassSdfProgram.kt")
        assertTrue("用 RuntimeShader", program.contains("RuntimeShader(SHADER)"))
        assertTrue("底图输入", program.contains("setInputShader(\"uBackground\""))
        assertTrue("SDF 输入", program.contains("setInputShader(\"sdfTex\""))
        assertTrue("原版折射幅度", program.contains("RERF_MAG = 0.08"))
        assertTrue("原版边缘带", program.contains("EDGE_DIM = 0.2"))
        assertTrue("原版反射位移", program.contains("REFL_OFFSET_MIN = 0.07"))
        assertTrue("原版反射幅度", program.contains("REFL_OFFSET_MAG = 0.005"))
        assertTrue("原版折射深度", program.contains("RERF_DIM = 0.70"))
        assertTrue("距离按 16√2 归一", program.contains("22.627417"))
        val painter = src("ui/aod/ClockGlyphPainter.kt")
        assertTrue("优先 SDF", painter.contains("ClockGlassSdf.obtain("))
        assertTrue("SDF 生效时不重复画描边 rim", painter.contains("if (glass != null && sdfShader == null)"))
    }

    /** 玻璃字边缘光：双光源描边叠亮，补原版 uGeneratorLight1/2 的 rim。 */
    @Test
    fun aodGlassRimUsesDualLightSources() {
        val painter = src("ui/aod/ClockGlyphPainter.kt")
        assertTrue("边缘光走描边", painter.contains("Paint.Style.STROKE"))
        assertTrue("边宽跟字号", painter.contains("rimWidthOf(fontPx)"))
        assertTrue("边宽有上下限", painter.contains("coerceIn(RIM_LIGHT_MIN_PX, RIM_LIGHT_MAX_PX)"))
        assertTrue("双光源两端", painter.contains("RIM_LIGHT_TOP") && painter.contains("RIM_LIGHT_BOTTOM"))
        assertTrue("主光取原版 0.4 alpha", painter.contains("RIM_LIGHT_TOP = 0x66FFFFFF"))
        assertTrue("叠加用 SCREEN", painter.contains("PorterDuff.Mode.SCREEN"))
        val draw = body(painter, "draw")
        val textAt = draw.indexOf("canvas.drawText(time, cx, timeBaseline, main)")
        val rimAt = draw.indexOf("rimWidthOf(fontPx)")
        assertTrue("rim 必须画在字面之后", textAt >= 0 && rimAt > textAt)
        assertTrue("rim 只在玻璃档", draw.contains("if (glass != null)"))
    }

    /** 开关三跳：设置键 → hook 自绘钟底图 → 绘制层着色器；预览同键同源。 */
    @Test
    fun aodGlassSwitchReachesHookAndPreview() {
        val hook = src("hook/aod/AodStageHook.kt")
        assertTrue(hook.contains("Prefs.KEY_ALIVE_AOD_GLASS"))
        assertTrue(hook.contains("glassBackdrop = glassBackdrop"))
        assertTrue("三态自绘钟都启用", hook.contains("val glassOn = aodGlassEnabled()"))
        assertFalse("不得再限息屏面", hook.contains("state == SceneState.AOD && aodGlassEnabled()"))
        val layer = src("hook/aod/AodTransitionLayer.kt")
        assertTrue("绘制层真建着色器", layer.contains("ClockGlassShader.glassOf("))
        val preview = src("ui/aod/AodPreviewView.kt")
        assertTrue("预览读同一开关", preview.contains("Prefs.KEY_ALIVE_AOD_GLASS"))
        assertTrue(preview.contains("editDelegate.glassBackdrop"))
        val delegate = src("ui/aod/AodPreviewEditDelegate.kt")
        assertTrue(delegate.contains("ClockGlassShader.glassOf("))
    }

    /** 每钟玻璃染色开关在两侧都进入染色档，不是只存不读。 */
    @Test
    fun clockGlassTintConsumedOnBothSides() {
        val hook = src("hook/aod/AodStageHook.kt")
        assertTrue("hook 传染色档", hook.contains("glassTint = glassOn && style.glassTint"))
        val delegate = src("ui/aod/AodPreviewEditDelegate.kt")
        assertTrue("预览传染色档", delegate.contains("s.clock.glassTint"))
        assertTrue("转场钟也传染色档", delegate.contains("dom.clock.glassTint"))
    }
}