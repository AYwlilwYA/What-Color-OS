package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 2026-12-02 审查修复契约：双壁纸、引擎级缓存隔离、V2 落位缩放、特殊强度、备份与液态手势。
 *
 * 全部按源码意图断言，防止后续把修复改回「单图/单缓存/单强度」。
 */
class ReviewFixContractTest {

    private fun src(path: String): String =
        File("src/main/kotlin/com/coloros16/liquidglass/$path").readText()

    @Test
    fun wallpaperCacheIsPerEngine() {
        val s = src("hook/WallpaperEffectHook.kt")
        assertTrue("按引擎分帧缓存", s.contains("WeakHashMap<Any, Frame>"))
        assertFalse("不得再有全局单帧位图", s.contains("private var effectBitmap"))
        assertTrue("拦截用本引擎缓存", s.contains("val frame = frameOf(engine)"))
        assertTrue("逐帧派生图回写构建引擎", s.contains("publishOwnerFrame("))
    }

    @Test
    fun worldLayerCarriesLockAndHomeWallpapers() {
        val s = src("hook/aod/AodWorldLayer.kt")
        assertTrue("桌面壁纸独立缓存", s.contains("homeWallpaper") && s.contains("homeWallpaperId"))
        assertTrue("底图按边起点取态", s.contains("val home = frameEdge?.from == SceneState.HOME") &&
            s.contains("if (home) AodImageCache.images.home else AodImageCache.images.lock"))
        assertTrue("目标态壁纸按可见度叠", s.contains("private fun drawTargetWallpaper("))
        assertTrue("目标透明度取目标内容层", s.contains("crossfadeLayers.homeAlpha"))
        assertTrue("动态桌面不挡独立锁屏图", s.contains("(info == null || lockId > 0)"))
    }

    @Test
    fun v2SettlesWallpaperZoomAtEdgeEnds() {
        val s = src("hook/aod/v2/AodStageV2Controller.kt")
        assertTrue("V2 走共用落位补间", s.contains("WallpaperZoomSettle.edgeZoom(edge, t, layers.wallpaperScale)"))
        assertTrue(
            "落位缩放进快照",
            s.contains("StageOverlayFadePolicy.alpha(edge, t, layers.homeAlpha), wallpaperZoom,"),
        )
        assertTrue("世界层从快照收缩放", src("hook/aod/AodStageHook.kt").contains("wallpaperScale = snapshot.wallpaperScale"))
        assertTrue("效果层同缩放", s.contains("applyV2Effect(layer, edge, t, wallpaperZoom)"))
    }

    @Test
    fun transitionEffectUsesBothIntensities() {
        val s = src("hook/aod/AodStageHook.kt")
        assertTrue("槽位带特殊强度", s.contains("val spIntensity: Float"))
        assertFalse("不得把双强度折叠成一个值", s.contains("val intensity = if (special != null) slot.spIntensity else slot.intensity"))
        assertTrue("特殊槽用特殊强度", s.contains("specialIntensity = spIntensity"))
        assertTrue("壁纸槽用壁纸强度", s.contains("wallIntensity = slot.intensity"))
        assertTrue("有 A 图时不叠普通壁纸效果", s.contains("val drawId = if (mediaA != null) null else id"))
        val overlay = src("hook/aod/AodEffectOverlay.kt")
        assertTrue("普通层用壁纸强度", overlay.contains("renderMeizu(kind, intensity,"))
        assertTrue(
            "液态用特殊强度",
            Regex("""renderLiquid\(\s*source, specialIntensity,""").containsMatchIn(overlay),
        )
        assertTrue("光栅用特殊强度", overlay.contains("source, specialIntensity, widthPx, heightPx,"))
        assertTrue("闪卡用特殊强度", overlay.contains("flashStyle, specialIntensity, widthPx, heightPx,"))
        assertTrue("键含双强度", overlay.contains("|\$specialIntensity|"))
    }

    @Test
    fun followLockBacksUpBothSidesBeforeWrite() {
        val s = src("ui/SettingsActivity.kt")
        assertTrue("备份返回成功与否", s.contains("private fun backupWallpaper(flag: Int, label: String): Boolean"))
        assertTrue("跟随锁屏先备份桌面", s.contains("backupWallpaper(WallpaperManager.FLAG_SYSTEM, \"home\")"))
        assertTrue("备份失败不写", s.contains("if (!backedUp) {"))
    }

    @Test
    fun liquidSupportsDragPinchAndSpeed() {
        val lattice = src("engine/effect/SpringLattice.kt")
        assertTrue("拖动冲量", lattice.contains("fun drag("))
        assertTrue("捏合冲量", lattice.contains("fun pinch("))
        val hook = src("hook/WallpaperEffectHook.kt")
        assertTrue("按事件分派手势", hook.contains("MotionEvent.ACTION_POINTER_DOWN"))
        assertTrue("拖动进格子", hook.contains("lattice.drag("))
        assertTrue("捏合进格子", hook.contains("lattice.pinch("))
        assertTrue("速度滑杆被消费", hook.contains("EffectParams.LOCK_SP_SPEED"))
        val preview = src("ui/aod/AodPreviewView.kt")
        assertTrue("预览也接拖动", preview.contains("lattice.drag("))
        assertTrue("预览也接捏合", preview.contains("lattice.pinch("))
        assertTrue("预览消费速度滑杆", preview.contains("EffectConfigStore.read(context).param(EffectParams.LOCK_SP_SPEED)"))
    }

    @Test
    fun worldLayerDropsStaleSlotsAndKeepsHandPaintProgress() {
        val s = src("hook/aod/AodWorldLayer.kt")
        assertTrue("跟随桌面的旧锁屏图在换动态壁纸后作废", s.contains("if (liveWallpaper && wallpaperFlag == WallpaperManager.FLAG_SYSTEM) return null"))
        assertTrue("桌面动态壁纸不暴露静态桌面图", s.contains("if (liveWallpaper) return null"))
        assertTrue("释放清桌面槽", Regex("fun release\\(\\)[\\s\\S]*?homeWallpaper = null").containsMatchIn(s))
        assertTrue("换壁纸事件清桌面槽", Regex("fun noteWallpaperChanged\\(\\)[\\s\\S]*?homeWallpaperId = -1").containsMatchIn(s))
        assertTrue("手绘带转场进度", s.contains("frameT = t") && s.contains("fun drawHandPaint("))
    }

    @Test
    fun stageReadsRasterPairAndComposesSpecialOverWallpaperEffect() {
        val stage = src("hook/aod/AodStageHook.kt")
        assertTrue("幕布读光栅 A/B", stage.contains("RasterMediaStore.read(api)"))
        assertTrue("A 图作底 B 图交给渲染", stage.contains("rasterB = mediaB"))
        val overlay = src("hook/aod/AodEffectOverlay.kt")
        assertTrue("双槽选中仍算特殊效果", overlay.contains("val specialActive = liquid || raster || flashStyle != 0"))
        assertTrue("壁纸效果先出底再叠特殊", overlay.contains("if (!specialActive) return wallBase"))
        assertTrue("请求带 B 图", overlay.contains("rasterSourceB: Bitmap? = null,"))
        val preview = src("ui/aod/AodPreviewView.kt")
        assertTrue("预览同样先壁纸效果后特殊效果", preview.contains("val wallBase = when {"))
    }

    @Test
    fun rasterAndFlashBasesArePerEngine() {
        val s = src("hook/WallpaperEffectHook.kt")
        assertFalse("不得再有全局光栅底图", s.contains("private var rasterBase: Bitmap?"))
        assertFalse("不得再有全局 d5 底图", s.contains("private var flashBase: Bitmap?"))
        assertTrue("光栅底图按引擎", s.contains("rasterBases[engine]"))
        assertTrue("d5 底图按引擎", s.contains("flashBases[engine]"))
        assertTrue("底图条目自带代号", s.contains("private class BaseEntry(val bitmap: Bitmap, val frameKey: String)"))
        assertTrue("同尺寸换图也重建光栅底", s.contains("existing.frameKey != frameKey"))
        assertTrue("派生帧取捕获引擎的底图", s.contains("val owner = frameOwner?.get()"))
        assertTrue("派生帧回写捕获引擎", s.contains("publishOwnerFrame(owner,"))
    }

    @Test
    fun backupFailsOnCompressAndLiveHome() {
        val s = src("ui/SettingsActivity.kt")
        val separator = src("ui/aod/LockWallpaperSeparator.kt")
        assertTrue("PNG 写失败判失败", separator.contains("val written = FileOutputStream(out).use { bmp.compress("))
        assertTrue("失败删残件并记因", separator.contains("reason=compress"))
        assertTrue("动态桌面不跟随覆盖", s.contains("reason=live-home"))
    }

    @Test
    fun derivedFrameOwnerAndKeyStayOnRequestGeneration() {
        val s = src("hook/WallpaperEffectHook.kt")
        assertTrue(
            "缓存命中也要把派生目标切到当前引擎",
            Regex("""isFlashFrameCurrent\(slot, frame.key, cached\)\)[\s\S]{0,240}frameOwner = WeakReference\(engine\)""")
                .containsMatchIn(s),
        )
        assertTrue("构建发布用请求时捕获的键", s.contains("publishFrame(engine, key, built)"))
        assertFalse("构建发布不得现算新键", s.contains("publishFrame(engine, keyOf(slot, width, height), built)"))
        assertTrue("光栅发布用底图代号", s.contains("publishOwnerFrame(owner, entry.frameKey, built)"))
        assertTrue("液态发布键取条目身份", s.contains("val publishedKey = liquidFrameKey(entry.identity, w, h, entry.wallpaperId)"))
    }

    @Test
    fun derivedFramesValidateBaseGenerationBeforePublish() {
        val s = src("hook/WallpaperEffectHook.kt")
        assertTrue("光栅底图代不匹配不出帧", s.contains("if (entry.frameKey != rasterFrameKey(slot, base.width, base.height))"))
        assertTrue("d5 底图代不匹配不出帧", s.contains("if (entry.frameKey != flashFrameKey(slot, base.width, base.height))"))
        assertTrue("光栅发布前校验条目未换代", s.contains("synchronized(rasterBases) { rasterBases[owner] } === entry"))
        assertTrue("d5 发布前校验条目未换代", s.contains("synchronized(flashBases) { flashBases[owner] } === entry"))
        assertTrue("液态条目同代", s.contains("private class LiquidEntry(") && s.contains("val identity: String,") && s.contains("val owner: Any?,"))
        assertTrue("液态发布前校验条目未换代", s.contains("if (built != null && liquidEntry === entry)"))
        assertTrue("液态回写条目自己的引擎", s.contains("publishOwnerFrame(entry.owner, publishedKey, built)"))
        assertFalse("不得按发布时全局 owner 回写", s.contains("publishOwnerFrame(liquidOwner"))
        assertTrue("液态条目记壁纸代", s.contains("val wallpaperId: Int,"))
        assertTrue("液态派生键用条目壁纸代", s.contains("liquidFrameKey(entry.identity, w, h, entry.wallpaperId)"))
        assertTrue(
            "命中判据用当前壁纸代",
            s.contains("liquidFrameKey(slotIdentity(slot), cached.width, cached.height, wallpaperId())"),
        )
        assertTrue("旧液态条目不再排队", s.contains("if (liquidEntry !== entry) {"))
    }

    @Test
    fun wallpaperGenerationSnapshotIsTakenAtIntercept() {
        val s = src("hook/WallpaperEffectHook.kt")
        assertTrue("拦截入口取一次壁纸代", s.contains("val wallpaperId = wallpaperId()"))
        assertTrue("静态键用快照", s.contains("keyOf(slot, original.width, original.height, wallpaperId)"))
        assertTrue("构建传入快照", s.contains("requestBuild(slot, original, key, engine, wallpaperId)"))
        val build = s.substringAfter("private fun requestBuild(")
            .substringBefore("private fun triggerRedraw(")
        assertFalse("worker 内不得实时取壁纸 id", build.contains("wallpaperId()"))
        assertTrue("液态条目用快照", build.contains("LiquidEntry(built, slotIdentity(slot), wallpaperId, engine)"))
        assertTrue("光栅底键用快照", build.contains("rasterFrameKey(slot, baseWidth, baseHeight, wallpaperId)"))
        assertTrue("d5 底键用快照", build.contains("flashFrameKey(slot, baseWidth, baseHeight, wallpaperId)"))
    }

    @Test
    fun liveHomeBlockStillReportsFailure() {
        val s = src("ui/SettingsActivity.kt")
        val apply = s.substringAfter("private fun applySystemWallpaper")
            .substringBefore("private fun backupWallpaper")
        assertFalse("不得用 return@Thread 跳过回执", apply.contains("return@Thread"))
        assertTrue("动态桌面保护仍在", apply.contains("val liveHome = flag == WallpaperManager.FLAG_LOCK && follow &&"))
        assertTrue(
            "动态桌面分支返回失败并走回执",
            Regex("""if \(liveHome\)[\s\S]{0,260}?false""").containsMatchIn(s),
        )
    }

    @Test
    fun pointerUpResetsDragBaseline() {
        val hook = src("hook/WallpaperEffectHook.kt")
        assertTrue("hook 处理抬指", hook.contains("MotionEvent.ACTION_POINTER_UP ->"))
        assertTrue("hook 换基准到剩余手指", hook.contains("val keep = if (ev.actionIndex == 0) 1 else 0"))
        val preview = src("ui/aod/AodPreviewView.kt")
        assertTrue("预览处理抬指", preview.contains("val keep = if (event.actionIndex == 0) 1 else 0"))
    }
}
