package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 借用位图所有权契约。
 *
 * 真实现象：锁屏播放音乐（岛展开）从时间区下滑，SystemUI 原生 abort
 * `Error, cannot access an invalid/free'd bitmap here!`，栈落在
 * `KeyguardGlassHook.acceptWallpaper` 的 `canvas.drawBitmap`——直接把系统
 * `copyWallpaperBitmap` 借出的位图录进 RenderNode/硬件层，上游 recycle 后
 * 录制或重放即崩。钉的是意图：凡跨帧持有（录制、缓存、交给 worker）的位图
 * 必须是自有副本，且在 GPU 取用完成后才允许回收。
 */
class BorrowedBitmapOwnershipContractTest {

    private fun src(path: String): String = File("src/main/kotlin/com/coloros16/liquidglass/hook/$path").readText()

    private fun block(text: String, anchor: String, size: Int): String {
        val i = text.indexOf(anchor)
        assertTrue("锚点必须在：$anchor", i >= 0)
        return text.substring(i, minOf(text.length, i + size))
    }

    @Test
    fun keyguardWallpaperRecordsOwningCopy() {
        val accept = block(src("KeyguardGlassHook.kt"), "private fun acceptWallpaper(image:Bitmap)", 1900)
        val hw = accept.indexOf("image.config==Bitmap.Config.HARDWARE")
        val copy = accept.indexOf("image.copy(Bitmap.Config.ARGB_8888,false)")
        val record = accept.indexOf("canvas.drawBitmap(")
        assertTrue("必须先挡住硬件位图（外部 buffer 释放后 isRecycled 仍 false）", hw >= 0)
        assertTrue("硬件位图判定必须先于复制", hw < copy)
        assertTrue("必须先复制自有副本", copy >= 0)
        assertTrue("复制必须先于录制", copy < record)
        assertTrue("录制的必须是自有副本", accept.contains("canvas.drawBitmap(owned,"))
        assertFalse("不得把借来的位图直接录进节点", accept.contains("canvas.drawBitmap(image,"))
        assertTrue("节点必须持有副本强引用（生命周期跟随 node）", accept.contains("WallpaperCapture(node,owned.width,owned.height,owned)"))
    }

    @Test
    fun keyguardWallpaperReleasesOwnedAfterGpuUse() {
        val text = src("KeyguardGlassHook.kt")
        val worker = block(text, "val captured=pendingWallpaper?.also { it.inUse=true }", 2600)
        val discard = worker.indexOf("captured?.node?.discardDisplayList()")
        val recycle = worker.indexOf("captured?.owner?.takeUnless { it.isRecycled }?.recycle()")
        assertTrue("worker 结束必须丢弃节点", discard >= 0)
        assertTrue("副本必须在 GPU 取用完成后才回收", recycle > discard)
        assertTrue("替换未使用的 pending 时同样回收副本", text.contains("old.owner?.takeUnless { it.isRecycled }?.recycle()"))
    }

    @Test
    fun lockWallpaperBackdropRecordsOwningCopy() {
        val text = src("LockWallpaperBackdrop.kt")
        val accept = block(text, "fun accept(bitmap:Bitmap)", 700)
        assertTrue("必须先挡住硬件位图", accept.contains("bitmap.config==Bitmap.Config.HARDWARE"))
        val record = block(text, "private fun record(bitmap:Bitmap)", 900)
        val copy = record.indexOf("bitmap.copy(Bitmap.Config.ARGB_8888,false)")
        val draw = record.indexOf("canvas.drawBitmap(")
        assertTrue("必须先复制自有副本", copy >= 0)
        assertTrue("复制必须先于录制", copy < draw)
        assertTrue("录制必须画副本", record.contains("canvas.drawBitmap(owned,"))
        val close = block(text, "override fun close()", 300)
        val discard = close.indexOf("node.discardDisplayList()")
        val recycle = close.indexOf("owner.recycle()")
        assertTrue("关闭时必须丢弃节点", discard >= 0)
        assertTrue("节点丢弃后才能回收副本", recycle > discard)
        val get = block(text, "val native=nativeImage?.get()", 2200)
        assertTrue("worker 必须用 owning source", get.contains("src?.close()"))
        assertFalse("不得再把借来的位图节点交给 worker", get.contains("node?.discardDisplayList()"))
    }

    @Test
    fun mediaCoverCacheHoldsOwningCopy() {
        val text = src("SeedlingMediaSource.kt")
        val resolve = block(text, "private fun resolveCover(", 2200)
        assertTrue("metadata 位图必须先缩放或复制", resolve.contains("scaled !== bmp"))
        assertTrue("未缩放时必须转自有副本", resolve.contains("ownCopy(scaled)"))
        assertTrue("缓存里只能放自有位图", resolve.contains("coverCache[contentId] = owned"))
        assertFalse("不得缓存借来的 metadata 位图", resolve.contains("coverCache[contentId] = bmp"))
        val own = block(text, "private fun ownCopy(", 400)
        assertTrue("副本失败必须可失败返回", own.contains("isRecycled"))
        assertTrue("副本必须是独立像素", own.contains("src.copy(android.graphics.Bitmap.Config.ARGB_8888, false)"))
    }

    @Test
    fun pluginIconCacheHoldsOwningCopy() {
        assertTrue(src("SeedlingDataHook.kt").contains("SeedlingIconAssets.update("))
        val text = src("SeedlingIconAssets.kt")
        val update = block(text, "    fun update(", 1400)
        assertTrue(update.contains("image(null, icon, previous?.left)"))
        assertTrue(update.contains("image(left, compact.left, previous?.left)"))
        assertTrue(update.contains("image(right, compact.right, previous?.right)"))
        assertTrue(update.contains("cache.put(id, assets)"))
        val image = block(text, "private fun image(", 900)
        assertTrue(image.contains("bitmap.isRecycled"))
        assertTrue(image.contains("return cached(previous, source) { copy(bitmap) }"))
        val own = block(text, "private fun copy(bitmap:", 1100)
        assertTrue(own.contains("return bitmap.copy(Bitmap.Config.ARGB_8888, false)"))
        assertTrue(own.contains("return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)"))
        assertTrue(own.contains("Canvas(it).drawBitmap(source,"))
        assertFalse(own.contains("return bitmap\n"))
        assertFalse(text.contains(".recycle("))
    }
}
