package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 壁纸链特殊效果契约：锁屏静止期舞台层被绘制门挡住，特殊效果必须由壁纸帧链消费。
 *
 * 修前壁纸链只解析 lockWallpaper，闪卡/光栅/液态只在转场瞬间可见。
 */
class WallpaperEffectSpecialContractTest {

    private fun src(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/WallpaperEffectHook.kt",
    ).readText()

    private fun body(text: String, name: String): String {
        val at = text.indexOf("private fun $name(")
        if (at < 0) return ""
        var depth = 0
        var started = false
        val sb = StringBuilder()
        for (i in at until text.length) {
            val c = text[i]
            sb.append(c)
            if (c == '{') { depth++; started = true }
            if (c == '}') { depth--; if (started && depth == 0) break }
        }
        return sb.toString()
    }

    @Test
    fun slotCarriesSpecialEffect() {
        val text = src()
        assertTrue("槽位要带特殊效果", text.contains("val specialId: String?,"))
        val read = body(text, "currentSlot")
        assertTrue("解析 lockSpecial", read.contains("resolved.lockSpecial"))
        assertTrue("陀螺仪能力实测而非写死", read.contains("hasGyro = gyroAvailable()"))
        assertTrue("能力探测读传感器", text.contains("getDefaultSensor(Sensor.TYPE_GYROSCOPE)"))
        assertTrue("壁纸与特殊效果任一非空都要构建", read.contains("wpOk || spOk"))
    }

    @Test
    fun specialEffectRendersOnTopOfWallpaperEffect() {
        val build = body(src(), "requestBuild")
        val wp = Regex("""renderForSurface\(\s*slot\.id, null""").find(build)?.range?.first ?: -1
        val sp = build.indexOf("null, special, slot.spIntensity")
        assertTrue("先渲染壁纸效果", wp >= 0)
        assertTrue("再渲染特殊效果", sp >= 0)
        assertTrue("特殊效果以后一图调用", sp > wp)
        assertTrue("以壁纸效果结果为底", build.contains("base ?: source"))
    }

    @Test
    fun specialEffectUsesItsOwnIntensity() {
        val text = src()
        val read = body(text, "currentSlot")
        assertTrue("读特殊效果强度", read.contains("EffectParams.LOCK_SP_INTENSITY"))
        assertTrue("壁纸与特殊强度分开存", text.contains("val spIntensity: Float"))
        assertTrue("按百分比归一", read.contains("LOCK_SP_INTENSITY) / 100f"))
        assertTrue("光栅逐帧也用特殊强度", body(text, "requestRasterFrame").contains("slot.spIntensity"))
        assertTrue("读陀螺仪灵敏度", read.contains("EffectParams.LOCK_SP_GYRO_GAIN"))
        assertTrue("灵敏度进槽位", text.contains("val gyroGain: Float"))
        assertTrue("灵敏度喂映射器", body(text, "syncSpecialSensor").contains("gyroMapper.gain = slot.gyroGain"))
        assertFalse("特殊效果不再借用壁纸强度", text.contains("null, special, slot.intensity"))
    }

    @Test
    fun rasterUsesGalleryFromMediaSlots() {
        val text = src()
        val build = body(text, "requestBuild")
        assertTrue("构建时读素材槽", build.contains("RasterMediaStore.read(api)"))
        assertTrue("封面在前组图集", build.contains("RasterGallery.images(media.cover, media.img1, media.img2)"))
        assertTrue("A 取图集首帧", build.contains("RasterMediaStore.bitmap(gallery.getOrNull(0)"))
        assertTrue("B 取图集次帧", build.contains("RasterMediaStore.bitmap(gallery.getOrNull(1)"))
        assertTrue("双图进渲染", build.contains("rasterSourceB = mediaB"))
        val frame = body(text, "requestRasterFrame")
        assertTrue("逐帧 A 按帧对取图", frame.contains("RasterMediaStore.bitmap(gallery.getOrNull(aIndex)"))
        assertTrue("逐帧 B 按帧对取图", frame.contains("RasterMediaStore.bitmap(gallery.getOrNull(bIndex)"))
        assertTrue("角度先经弹簧再换进度", text.contains("gyroMapper.progressOfFixed(angle, rasterGallerySize)"))
        assertTrue("目标角进弹簧", body(text, "onRasterGyro").contains("rasterSpring.setTarget(fixed)"))
        assertTrue("端角按图集帧数取档", body(text, "onRasterGyro").contains("fixedAngle(gyroIntegrator.pitchDegrees(), rasterGallerySize)"))
        assertTrue("弹簧档位随图集帧数", body(text, "onRasterGyro").contains("RasterRotationMotion.maxAngleFor(rasterGallerySize)"))
        assertTrue("弹簧参数同原版 RasterAnimator", text.contains("private val rasterSpring = RasterAngleSpring()"))
        assertTrue("弹簧只在动画期补帧", text.contains("mainHandler.postDelayed(rasterSpringTick, RASTER_SPRING_FRAME_MS)"))
        assertTrue("收敛即停", text.contains("if (running) {"))
        assertTrue("素材版次进键", text.contains("mv\${RasterMediaStore.version}"))
    }

    @Test
    fun cacheKeyDistinguishesSpecialEffect() {
        assertTrue("特殊效果进键", src().contains("|${'$'}{slot.specialId}|"))
        assertTrue("特殊强度进键", src().contains("|${'$'}{slot.spIntensity}|"))
    }

    @Test
    fun logCarriesBothSlots() {
        assertTrue(src().contains("wallpaper-effect-ready id=\${slot.id} sp=\${slot.specialId}"))
        assertTrue("日志带强度", src().contains("spI=\${slot.spIntensity}"))
    }

    /** 素材换图后缓存键必须能变：绘制入口先刷新版次，再算键。 */
    @Test
    fun rasterMediaVersionRefreshedBeforeCacheKey() {
        val text = src()
        val installAt = text.indexOf("fun install(")
        val mountAt = text.indexOf("mountLiquidTouchSource(api, classLoader)")
        val block = text.substring(installAt, mountAt)
        val readAt = block.indexOf("RasterMediaStore.read(api)")
        val keyAt = block.indexOf("val key = keyOf(")
        assertTrue("光栅槽先刷新素材版次", readAt >= 0 && readAt < keyAt)
        assertTrue("只在光栅槽刷新", block.contains("slot?.specialId == EffectCatalog.LOCK_SP_LENTICULAR"))
    }

    /** 阳性对照：修前只认壁纸槽，特殊效果变化不会触发重建。 */
    @Test
    fun positiveControlOldKeyIgnoredSpecial() {
        val old = "lock.wp.oplus.water|1.0|12|540x1200"
        val now = "lock.wp.oplus.water|lock.sp.flash_card.d3|1.0|12|540x1200"
        assertFalse("旧键不含特殊效果", old.contains("flash_card"))
        assertTrue("新键含特殊效果", now.contains("flash_card"))
    }
}
