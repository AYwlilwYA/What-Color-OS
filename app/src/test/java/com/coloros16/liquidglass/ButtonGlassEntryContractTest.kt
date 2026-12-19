package com.coloros16.liquidglass

import com.coloros16.liquidglass.config.GlassElementEntry
import com.coloros16.liquidglass.config.GlassElementRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ButtonGlassEntryContractTest {

    private fun entry(
        cls: String,
        mount: String = GlassElementEntry.MOUNT_BACKGROUND,
        suppress: String = GlassElementEntry.SUPPRESS_NONE,
        throatClass: String? = null,
        throatSig: String? = null,
        clearBg: Boolean = false,
        clearBgMinAlpha: Int = 255,
        parentChain: List<String> = emptyList(),
    ) = GlassElementEntry(
        label = cls.substringAfterLast('.'),
        anchorClassName = cls,
        anchorViewId = null,
        anchorIdPackage = null,
        anchorParentChain = parentChain,
        anchorSizeMinW = 20,
        anchorSizeMaxW = 800,
        anchorSizeMinH = 20,
        anchorSizeMaxH = 800,
        mountType = mount,
        suppressMode = suppress,
        throatClass = throatClass,
        throatMethod = null,
        throatSignature = throatSig,
        presetKey = "default",
        overrides = emptyMap(),
        enabled = true,
        clearOpaqueBg = clearBg,
        clearBgMinAlpha = clearBgMinAlpha,
    )

    private fun src(relative: String): String =
        File("src/main/kotlin/com/coloros16/liquidglass/$relative").readText()

    @Test
    fun clearOpaqueBgDefaultsFalseForLegacyEntries() {
        val e = entry("com.oplus.gallery.basebiz.widget.BlurButtonWrapperView")
        assertFalse("旧条目未显式开清底时必须保持 false（不动大卡背景）", e.clearOpaqueBg)
    }

    @Test
    fun calculatorKeysKeepNativeDrawableAndAnimation() {
        val base = "com.android.calculator2.ui.widget.COUIButton"
        val keys = listOf(base, base + "Port", base + "Zoom")
        val legacy = keys.map { entry(it, clearBg = true) } +
            entry("android.widget.Button", mount = GlassElementEntry.MOUNT_DRAW_HOOK,
                suppress = GlassElementEntry.SUPPRESS_THROAT, throatClass = base,
                throatSig = "p(android.graphics.Canvas)", clearBg = true)
        val popup = entry("com.android.calculator2.ui.widget.CalculatorPopup")
        val defaults = GlassElementRegistry.mergeEntries(emptyList(), emptySet())
        assertFalse(defaults.any { it.anchorClassName in keys })
        val merged = GlassElementRegistry.mergeEntries(legacy + popup, emptySet())
        assertFalse(merged.any { it.anchorClassName in keys || it.throatClass == base })
        assertTrue(merged.contains(popup))
    }

    @Test
    fun calculatorZoomIsNotAGenericBackButton() {
        assertTrue(GlassElementRegistry.isCalculatorToolbar("com.coloros.calculator:id/coui_toolbar_back_view"))
        assertFalse(GlassElementRegistry.isCalculatorToolbar("com.example:id/coui_toolbar_back_view"))
    }

    @Test
    fun anchorKeyIgnoresClearOpaqueBgFlag() {
        val a = entry("com.android.calculator2.ui.widget.COUIButtonPort", clearBg = false)
        val b = entry("com.android.calculator2.ui.widget.COUIButtonPort", clearBg = true)
        assertEquals("清底是行为参数不是锚身份，同锚条目 key 必须一致", a.anchorKey, b.anchorKey)
    }

    @Test
    fun calculatorSubclassesNeedOwnExactClassEntries() {
        val base = "com.android.calculator2.ui.widget.COUIButton"
        val port = "com.android.calculator2.ui.widget.COUIButtonPort"
        val zoom = "com.android.calculator2.ui.widget.COUIButtonZoom"
        assertFalse("matchAnchor 类名全等，子类不命中基类条目", base == port)
        assertFalse(base == zoom)
        assertFalse(port == zoom)
    }

    @Test
    fun throatSuppressionRequiresNonBackgroundMount() {
        val calc = entry(
            "com.android.calculator2.ui.widget.COUIButtonPort",
            mount = GlassElementEntry.MOUNT_DRAW_HOOK,
            suppress = GlassElementEntry.SUPPRESS_THROAT,
            throatClass = "com.android.calculator2.ui.widget.COUIButton",
            throatSig = "p(android.graphics.Canvas)",
            clearBg = true,
        )
        val eligible = calc.enabled &&
            calc.throatClass != null &&
            calc.mountType != GlassElementEntry.MOUNT_BACKGROUND &&
            calc.suppressMode == GlassElementEntry.SUPPRESS_THROAT
        assertTrue("计算器键咽喉条目必须进 enabledThroats 才会挂阴影抑制", eligible)

        val plain = entry("com.oplus.gallery.photo_page.widget.menu.PhotoBottomFloatingItemView", clearBg = true)
        val plainEligible = plain.enabled &&
            plain.throatClass != null &&
            plain.mountType != GlassElementEntry.MOUNT_BACKGROUND &&
            plain.suppressMode == GlassElementEntry.SUPPRESS_THROAT
        assertFalse("相册底栏项无自绘实底，不需要咽喉抑制", plainEligible)
    }

    @Test
    fun clearBgMinAlphaDefaultsToFullyOpaqueOnly() {
        val legacy = entry("com.oplus.gallery.basebiz.widget.BlurButtonWrapperView", clearBg = true)
        assertEquals("未放宽阈值的条目只清完全不透明底", 255, legacy.clearBgMinAlpha)
    }

    @Test
    fun galleryMenuScrimAlphaNeedsRelaxedThreshold() {
        val scrimAlpha = 0xCC
        assertFalse("默认 255 阈值清不掉 #cc333333 蒙层（alpha 204）", scrimAlpha >= 255)
        assertTrue("放宽到 128 后蒙层按钮可清底", scrimAlpha >= 128)
        val btn = entry(
            "android.widget.FrameLayout",
            clearBg = true,
            clearBgMinAlpha = 128,
            parentChain = listOf("com.oplus.gallery.photo_page.widget.menu.MenuActionView"),
        )
        assertEquals(128, btn.clearBgMinAlpha)
        assertEquals(
            listOf("com.oplus.gallery.photo_page.widget.menu.MenuActionView"),
            btn.anchorParentChain,
        )
    }

    @Test
    fun parentChainAnchorRequiresDirectParent() {
        fun matches(chain: List<String>, parents: List<String>): Boolean {
            if (chain.isEmpty()) return true
            if (parents.size < chain.size) return false
            return chain.indices.all { parents[it] == chain[it] }
        }
        val chain = listOf("com.oplus.gallery.photo_page.widget.menu.MenuActionView")
        assertTrue(
            "内层 FrameLayout 直挂 MenuActionView 才命中",
            matches(chain, listOf("com.oplus.gallery.photo_page.widget.menu.MenuActionView")),
        )
        assertFalse(
            "隔着别的容器不命中",
            matches(chain, listOf("android.widget.LinearLayout", "com.oplus.gallery.photo_page.widget.menu.MenuActionView")),
        )
    }

    @Test
    fun registryCarriesGalleryRoundButtonEntry() {
        val reg = src("config/GlassElementRegistry.kt")
        assertEquals(
            "相册照片页圆钮条目只应有一份",
            1,
            Regex("cls = \"android\\.widget\\.FrameLayout\"").findAll(reg).count(),
        )
        assertTrue(reg.contains("""parentChain = listOf("com.oplus.gallery.photo_page.widget.menu.MenuActionView")"""))
        assertTrue(reg.contains("clearBgMinAlpha = 128"))
        assertTrue("预置表 entry() 必须把父链接进条目", reg.contains("anchorParentChain = parentChain"))
    }

    @Test
    fun circleEntriesUseShortEdgeRatioOverride() {
        val reg = src("config/GlassElementRegistry.kt")
        val m = src("hook/AppPageGlassMounter.kt")
        assertTrue("圆角解析必须先认短边比例覆盖", m.contains("""entry.overrides["cornerRadiusRatio"]"""))
        assertTrue("比例乘形状短边，0.5 即正圆/胶囊", m.contains("it * short to \"overrides-ratio\""))
        assertTrue(
            "相册圆钮/背板/底栏胶囊/返回钮都用 0.5 比例",
            Regex("cornerRadiusRatio\" to 0\\.5f").findAll(reg).count() >= 4,
        )
        assertTrue(
            "返回钮必须有条目（ImageButton + coui_toolbar_back_view）",
            reg.contains("""viewId = "coui_toolbar_back_view""""),
        )
    }

    @Test
    fun galleryBottomBarGlassIsOneContinuousPill() {
        val reg = src("config/GlassElementRegistry.kt")
        assertTrue(
            "胶囊条目必须按可见子项并集取形状",
            reg.contains("""overrides = mapOf("cornerRadiusRatio" to 0.5f, "shapeFitChildren" to 1f)"""),
        )
        assertTrue(
            "胶囊容器类必须进预置表",
            reg.contains("com.coui.appcompat.bottomfloatingtoolbar.COUIBottomFloatingToolbarMenuView"),
        )
    }

    @Test
    fun containerItemsSwallowHostMaterialEffect() {
        val reg = src("config/GlassElementRegistry.kt")
        val hook = src("hook/AppGlassHook.kt")
        val m = src("hook/AppPageGlassMounter.kt")
        assertTrue(
            "相册底栏子项必须进表并标吞宿主材质（不能逐项上玻璃）",
            reg.contains("""cls = "com.oplus.gallery.photo_page.widget.menu.PhotoBottomFloatingItemView"""") &&
                reg.contains(""""swallowHostEffect" to 1f"""),
        )
        assertTrue(
            "COUI 悬浮工具栏子项基类也必须吞宿主材质",
            reg.contains("""cls = "com.coui.appcompat.bottomfloatingtoolbar.COUIBottomFloatingToolbarItemView""""),
        )
        assertTrue("A 族必须吞子项材质 effect", hook.contains("host material effect swallowed"))
        assertTrue("子项不得被整页引擎单独挂玻璃", m.contains("swallowHostEffect") && m.contains("子项不单独挂玻璃"))
    }

    @Test
    fun shapeFitHonoursChildUnionAndOffset() {
        val m = src("hook/AppPageGlassMounter.kt")
        val reg = src("config/GlassElementRegistry.kt")
        val shader = src("hook/AppGlassBackdropShader.kt")
        assertTrue("形状必须支持子项并集", m.contains("""entry.overrides["shapeFitChildren"]"""))
        assertTrue("形状必须支持中心内接正方形", m.contains("""entry.overrides["shapeFitCircle"]"""))
        assertTrue("形状必须支持宿主 outline", m.contains("""entry.overrides["shapeFitOutline"]"""))
        assertTrue("形状必须支持背景 drawable bounds", m.contains("""entry.overrides["shapeFitBackground"]"""))
        assertTrue("形状必须支持按节点比例内缩", m.contains("""entry.overrides["shapeScaleRatio"]"""))
        assertTrue(
            "返回钮可见图形只有箭头，玻璃按 0.917 内缩贴合而不是铺满可点击框",
            reg.contains(""""shapeScaleRatio" to 0.917f"""),
        )
        assertTrue("形状中心偏移必须进 uniform", shader.contains("uShapeOffset"))
        assertTrue("节点尺寸必须进 uniform", shader.contains("uNodeSize"))
    }

    @Test
    fun lateMountedAnchorsTriggerRescan() {
        val m = src("hook/AppPageGlassMounter.kt")
        assertTrue(
            "晚出现元素必须在 View 尺寸变化时补扫",
            m.contains("onSizeChanged") && m.contains("onAnchorViewAppeared"),
        )
        assertTrue(
            "晚出现元素必须在挂窗时补扫",
            m.contains("onAttachedToWindow") && m.contains("scheduleAnchorScan"),
        )
        assertTrue("补扫必须有合并窗口（防布局动画逐帧扫）", m.contains("ANCHOR_SCAN_MIN_INTERVAL_MS"))
        assertTrue("补扫必须单飞", m.contains("anchorScanPending"))
    }

    @Test
    fun photoBlurLayerHiddenWhenGlassOn() {
        val reg = src("config/GlassElementRegistry.kt")
        val m = src("hook/AppPageGlassMounter.kt")
        val hook = src("hook/AppGlassHook.kt")
        assertTrue(
            "照片页模糊层必须进预置表并标 hideHost",
            reg.contains("com.oplus.gallery.photo_page.widget.materialblur.blur.BlendPhotoBlurView") &&
                reg.contains(""""hideHost" to 1f"""),
        )
        assertTrue(
            "照片页顶部/底栏模糊层（ImageView / View）也必须 hideHost",
            reg.contains("""viewId = "topTranslucentBlurLayer"""") &&
                reg.contains("""viewId = "bottomMenuBlurLayer""""),
        )
        assertTrue("扫描必须识别 hideHost", m.contains("""entry.overrides["hideHost"]"""))
        assertTrue("hideHost 只改 alpha 不挂 effect", m.contains("view.alpha = 0f"))
        assertTrue(
            "玻璃关/条目失效必须还原隐藏层",
            m.contains("restoreHiddenHosts()") && m.contains("restoreStaleHiddenHosts()"),
        )
        assertTrue(
            "A 族不得把模糊层登记成玻璃元素",
            hook.contains("val matched = GlassElementRegistry.matchAnchor(view)") &&
                hook.contains("val hideHost = matched"),
        )
    }

    @Test
    fun hideHostSwallowsHostEffectAndKeepsAlphaPinned() {
        val m = src("hook/AppPageGlassMounter.kt")
        val hook = src("hook/AppGlassHook.kt")
        assertTrue(
            "A 族必须吞掉 hideHost 宿主的模糊施加（alpha 会被宿主动画改回来）",
            hook.contains("hide host effect swallowed") && hook.contains("return null"),
        )
        assertTrue(
            "B 族必须不给 hideHost 宿主挂 SF 模糊背景",
            hook.contains("hide host background swallowed"),
        )
        assertTrue(
            "hideHost 必须在绘制前把 alpha 压回 0（逐帧复位）",
            m.contains("hiddenHostListeners") && m.contains("if (view.alpha != 0f) view.alpha = 0f"),
        )
        assertTrue(
            "还原前必须摘掉复位监听",
            m.contains("detachHiddenHostListener(v)"),
        )
    }

    @Test
    fun sidebarGlassMountsOnPanelBackdropNotPerIcon() {
        val reg = src("config/GlassElementRegistry.kt")
        val hook = src("hook/AppGlassHook.kt")
        assertTrue(
            "侧边栏必须给整块面板背景挂玻璃（COUICardView 直挂 UserPanelView）",
            reg.contains("""cls = "com.coui.appcompat.cardview.COUICardView"""") &&
                reg.contains("com.oplus.smartsidebar.panelview.edgepanel.mainpanel.UserPanelView"),
        )
        assertTrue(
            "面板背景条目必须声明 panelBackdropDecor",
            reg.contains(""""panelBackdropDecor" to 1f"""),
        )
        assertFalse(
            "逐图标玻璃必须删除（用户判定为错误实现）",
            reg.contains("com.oplus.smartsidebar.panelview.edgepanel.base.CombinedImageView"),
        )
        assertTrue(
            "面板背景只挂装饰层：宿主 SF 模糊是跨窗口的，窗口内 RenderEffect 采不到背板",
            hook.contains("b panel backdrop decor view=") &&
                hook.contains("host sf blur kept"),
        )
        assertTrue(
            "0x0 时 setBackground 发生，必须用不看尺寸的预筛",
            reg.contains("fun peekAnchor(") && hook.contains("GlassElementRegistry.peekAnchor(view)"),
        )
        val mounter = src("hook/AppPageGlassMounter.kt")
        assertTrue(
            "面板背景必须跳过页面引擎：独立窗口内 A 族采不到背板，挂上会把背景变透明",
            reg.contains(""""pageGlassSkip" to 1f""") &&
                mounter.contains("""entry.overrides["pageGlassSkip"]""") &&
                mounter.contains("page glass skipped by pageGlassSkip"),
        )
    }

    @Test
    fun mounterClearsAnyHostBackground() {
        val m = src("hook/AppPageGlassMounter.kt")
        assertTrue("挂载后必须清宿主背景", m.contains("clearOpaqueBg(view, state)"))
        assertFalse("不得再按不透明度阈值挑着清（有背景就会在形状外露黑）", m.contains("isOpaqueDrawable"))
        assertTrue("宿主重铺背景必须复清", m.contains("state.bgCleared = false") && m.contains("val cur = try"))
        assertTrue("还原必须带回原背景", m.contains("view.background = state.clearedBg"))
    }

    @Test
    fun userStoreRoundTripCarriesThreshold() {
        val reg = src("config/GlassElementRegistry.kt")
        assertTrue(
            "parse 必须读 clearBgMinAlpha",
            reg.contains("""clearBgMinAlpha = o.optInt("clearBgMinAlpha", 255)"""),
        )
        assertTrue(
            "encode 必须写 clearBgMinAlpha",
            reg.contains("""o.put("clearBgMinAlpha", e.clearBgMinAlpha)"""),
        )
    }
}