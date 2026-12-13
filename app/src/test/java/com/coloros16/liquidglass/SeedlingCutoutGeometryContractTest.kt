package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SeedlingCutoutGeometry
import com.coloros16.liquidglass.engine.SeedlingCutoutGeometry.CutoutKind
import com.coloros16.liquidglass.engine.SeedlingCutoutGeometry.Hole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 摄像头包绕几何契约：分类/包孔宽度/内容分居两侧不压孔，含阳性对照。 */
class SeedlingCutoutGeometryContractTest {

    private val sw = 1080f
    private val gap = 24f   // 8dp×3
    private val pad = 42f   // 14dp×3

    private fun centerHole() = Hole(500f, 20f, 580f, 100f, sw)
    private fun leftHole() = Hole(60f, 20f, 140f, 100f, sw)
    private fun rightHole() = Hole(940f, 20f, 1020f, 100f, sw)
    private fun waterdrop() = Hole(490f, 0f, 590f, 60f, sw)

    // ---------- 分类 ----------

    @Test
    fun classifyPositions() {
        assertEquals(CutoutKind.CENTER, SeedlingCutoutGeometry.classify(centerHole()))
        assertEquals(CutoutKind.LEFT, SeedlingCutoutGeometry.classify(leftHole()))
        assertEquals(CutoutKind.RIGHT, SeedlingCutoutGeometry.classify(rightHole()))
        assertEquals(CutoutKind.WATERDROP, SeedlingCutoutGeometry.classify(waterdrop()))
    }

    @Test
    fun cornerRoundIsNotCameraStation() {
        // 贴角圆角（平板/无孔屏把屏幕圆角报成 cutout）：不当摄像头站位，不占宽度
        val leftCorner = Hole(0f, 0f, 165f, 93f, sw)
        val rightCorner = Hole(915f, 0f, 1080f, 93f, sw)
        assertEquals(CutoutKind.NONE, SeedlingCutoutGeometry.classify(leftCorner))
        assertEquals(CutoutKind.NONE, SeedlingCutoutGeometry.classify(rightCorner))
        assertEquals("贴角圆角不留孔位宽", fitW(null, 120f, 0f), fitW(leftCorner, 120f, 0f), 1e-3f)
    }

    // ---------- 水滴灵动额头凹口 ----------

    @Test
    fun notchGeometryWaterdrop() {
        // 水滴孔(490,0,590,60)：半宽=50+24=74，中心540，槽底=60-0+24=84
        val n = SeedlingCutoutGeometry.notchGeometry(200f, 0f, 880f, 24f, waterdrop(), gap)!!
        assertEquals(466f, n[0], 1e-3f)
        assertEquals(614f, n[1], 1e-3f)
        assertEquals(84f, n[2], 1e-3f)
    }

    @Test
    fun notchGeometryNonWaterdrop_positiveControl() {
        // 阳性对照：居中/左/右/无孔都不凹（返回 null）
        assertEquals(null, SeedlingCutoutGeometry.notchGeometry(200f, 0f, 880f, 24f, centerHole(), gap))
        assertEquals(null, SeedlingCutoutGeometry.notchGeometry(200f, 0f, 880f, 24f, leftHole(), gap))
        assertEquals(null, SeedlingCutoutGeometry.notchGeometry(200f, 0f, 880f, 24f, null, gap))
    }

    @Test
    fun notchClampedIntoCard() {
        // 孔偏心时凹口中心钳进卡矩形：卡(700,0,1000)，孔中心540 → 钳到 700+74+24=798
        val n = SeedlingCutoutGeometry.notchGeometry(700f, 0f, 1000f, 24f, waterdrop(), gap)!!
        assertEquals(798f - 74f, n[0], 1e-3f)
        assertEquals(798f + 74f, n[1], 1e-3f)
    }

    @Test
    fun notchDepthAtLeastCorner() {
        // 浅孔（bottom=10）槽底=10+24=34 < cornerR=60 → 钳到 60
        val shallow = Hole(490f, 0f, 590f, 10f, sw)
        val n = SeedlingCutoutGeometry.notchGeometry(200f, 0f, 880f, 60f, shallow, gap)!!
        assertEquals(60f, n[2], 1e-3f)
    }

    @Test
    fun classifyNearCenterTolerance_positiveControl() {
        // 阳性对照：中心偏 5% 屏宽仍算居中（挖孔不必严格在正中）
        val off = Hole(540f, 20f, 620f, 100f, sw)
        assertEquals(CutoutKind.CENTER, SeedlingCutoutGeometry.classify(off))
        val farOff = Hole(700f, 20f, 780f, 100f, sw)
        assertEquals(CutoutKind.RIGHT, SeedlingCutoutGeometry.classify(farOff))
    }


    // ---------- 包孔宽度：按真实内容逐侧累加，不预留空位 ----------

    private fun fitW(hole: Hole?, text: Float, trailing: Float) =
        SeedlingCutoutGeometry.capsuleWidthForLayout(hole, gap, pad, 48f, text, trailing)

    @Test
    fun capsuleWidthEqualsContentPlusHoleOnly() {
        // 居中孔：左=pad+符号+gap(42+48+24=114) 孔80 右=gap+文字+尾+pad(24+120+84+42=270)
        assertEquals(464f, fitW(centerHole(), 120f, 60f), 1e-3f)
        // 左孔：孔左只留 pad+gap(66)，孔右=gap+符号+gap+文字+尾+pad
        assertEquals(488f, fitW(leftHole(), 120f, 60f), 1e-3f)
        // 右孔镜像等宽
        assertEquals(488f, fitW(rightHole(), 120f, 60f), 1e-3f)
    }

    @Test
    fun capsuleWidthTracksTextLengthExactly() {
        // 文字从 120 缩到 20，宽度必须恰好缩 100（不留固定余量）
        assertEquals(100f, fitW(centerHole(), 120f, 60f) - fitW(centerHole(), 20f, 60f), 1e-3f)
        // 无文字时不补「最小文字宽」：只剩两边包孔所需
        assertEquals(344f, fitW(centerHole(), 0f, 60f), 1e-3f)
    }

    @Test
    fun capsuleWidthDropsTrailingReserveWhenNoWaveform() {
        val withWave = fitW(centerHole(), 120f, 60f)
        val without = fitW(centerHole(), 120f, 0f)
        assertEquals("无波形须少掉 gap+波形宽", 84f, withWave - without, 1e-3f)
    }

    @Test
    fun capsuleWidthNoHole_positiveControl() {
        // 无挖孔：pad*2 + 符号 + gap + 文字 + 尾 = 84+48+24+120
        assertEquals(276f, fitW(null, 120f, 0f), 1e-3f)
    }

    // ---------- 左缘方位：孔是固定站位，内容一侧延伸 ----------

    @Test
    fun capsuleLeftByPosition() {
        val cw = 400f
        assertEquals(
            "居中挖孔：左缘由孔位与左侧内容反推，不整体居中",
            500f - gap - pad - 48f,
            SeedlingCutoutGeometry.capsuleLeft(centerHole(), sw, cw, gap, pad, 48f), 1e-3f,
        )
        assertEquals("左挖孔贴左", 60f - gap - pad, SeedlingCutoutGeometry.capsuleLeft(leftHole(), sw, cw, gap, pad, 48f), 1e-3f)
        assertEquals("右挖孔贴右", 1020f + gap + pad - cw, SeedlingCutoutGeometry.capsuleLeft(rightHole(), sw, cw, gap, pad, 48f), 1e-3f)
        assertEquals("无挖孔居中", sw / 2f - cw / 2f, SeedlingCutoutGeometry.capsuleLeft(null, sw, cw, gap, pad, 48f), 1e-3f)
    }

    // ---------- 顶缘 ----------

    @Test
    fun capsuleTopAlignsHoleCenter() {
        val ch = 120f
        assertEquals("胶囊垂直中心对齐孔中心", 60f - ch / 2f, SeedlingCutoutGeometry.capsuleTop(centerHole(), ch), 1e-3f)
        assertEquals("水滴贴顶", 0f, SeedlingCutoutGeometry.capsuleTop(waterdrop(), ch), 1e-3f)
    }

    @Test
    fun cardTopBelowCamera() {
        assertEquals("大卡在挖孔下方", 100f + gap, SeedlingCutoutGeometry.cardTop(centerHole(), gap), 1e-3f)
        assertEquals("水滴大卡贴顶", 0f, SeedlingCutoutGeometry.cardTop(waterdrop(), gap), 1e-3f)
        assertEquals(0f, SeedlingCutoutGeometry.cardTop(null, gap), 1e-3f)
    }

    // ---------- 内容分居两侧 ----------

    @Test
    fun roundPunchUsesCameraSizeInsteadOfStatusBarReservation() {
        assertEquals(21f, SeedlingCutoutGeometry.roundPunchRadius(leftHole(), 21f), 0f)
        assertEquals(10f, SeedlingCutoutGeometry.roundPunchRadius(
            SeedlingCutoutGeometry.Hole(470f, 20f, 490f, 40f, sw), 21f,
        ), 0f)
    }

    @Test
    fun narrowTransientCapsuleDoesNotThrowWhenNotchCannotFit() {
        assertNull(SeedlingCutoutGeometry.notchGeometry(490f, 0f, 590f, 30f, waterdrop(), gap))
    }

    @Test
    fun centerHoleContentSplitsAroundHole() {
        val hole = centerHole()
        val cw = fitW(hole, 120f, 60f)
        val cl = SeedlingCutoutGeometry.capsuleLeft(hole, sw, cw, gap, pad, 48f)
        val a = SeedlingCutoutGeometry.capsuleContent(cl, cw, hole, gap, pad, 24f, 60f)
        // 符号在孔左侧、文字区在孔右侧，均不压孔
        assertTrue("符号中心在孔左", a[0] < hole.left)
        assertTrue("文字区左缘在孔右+间隙外", a[1] >= hole.right + gap)
        assertFalse("文字区不压孔", SeedlingCutoutGeometry.overlapsHole(a[1], a[2], hole))
        assertTrue("文字区有效宽", a[2] > a[1])
    }

    @Test
    fun leftHoleContentAllRight() {
        val hole = leftHole()
        val cw = fitW(hole, 120f, 60f)
        val cl = SeedlingCutoutGeometry.capsuleLeft(hole, sw, cw, gap, pad, 48f)
        val a = SeedlingCutoutGeometry.capsuleContent(cl, cw, hole, gap, pad, 24f, 60f)
        assertTrue("左挖孔：符号也在孔右侧", a[0] > hole.right)
        assertFalse(SeedlingCutoutGeometry.overlapsHole(a[1], a[2], hole))
    }

    @Test
    fun rightHoleContentAllLeft() {
        val hole = rightHole()
        val cw = fitW(hole, 120f, 60f)
        val cl = SeedlingCutoutGeometry.capsuleLeft(hole, sw, cw, gap, pad, 48f)
        val a = SeedlingCutoutGeometry.capsuleContent(cl, cw, hole, gap, pad, 24f, 60f)
        assertTrue("右挖孔：波形在孔左侧", a[3] < hole.left)
        assertFalse(SeedlingCutoutGeometry.overlapsHole(a[1], a[2], hole))
    }

    @Test
    fun noHoleOriginalLayout_positiveControl() {
        val a = SeedlingCutoutGeometry.capsuleContent(340f, 400f, null, gap, pad, 24f, 60f)
        assertEquals("阳性对照：无挖孔符号在左端", 340f + pad + 24f, a[0], 1e-3f)
        assertTrue(a[1] < a[2])
    }

    @Test
    fun waterdropKeepsContentOutsideItsSilhouette() {
        val hole = waterdrop()
        val width = fitW(hole, 400f, 60f)
        val left = SeedlingCutoutGeometry.capsuleLeft(hole, sw, width, gap, pad, 48f)
        val layout = SeedlingCutoutGeometry.capsuleContent(left, width, hole, gap, pad, 24f, 60f)
        assertTrue(layout[0] + 24f < hole.left)
        assertTrue(layout[1] > hole.right)
        assertTrue(layout[2] > layout[1])
    }

    @Test
    fun compactMediaWidthWrapsHoleTightly() {
        val centerW = SeedlingCutoutGeometry.compactMediaWidth(centerHole(), gap, pad, 24f, 60f)
        val waterdropW = SeedlingCutoutGeometry.compactMediaWidth(waterdrop(), gap, pad, 24f, 60f)
        val leftW = SeedlingCutoutGeometry.compactMediaWidth(leftHole(), gap, pad, 24f, 60f)
        val noneW = SeedlingCutoutGeometry.compactMediaWidth(null, gap, pad, 24f, 60f)
        // 居中：pad*2+封面+gap*2+孔+波形 = 84+48+48+80+60
        assertEquals(320f, centerW, 1e-3f)
        // 水滴孔宽 100：84+48+48+100+60
        assertEquals(340f, waterdropW, 1e-3f)
        // 贴边孔：pad*2+孔+gap*3+封面+波形 = 84+80+72+48+60
        assertEquals(344f, leftW, 1e-3f)
        // 无孔：pad*2+封面+gap+波形 = 84+48+24+60
        assertEquals(216f, noneW, 1e-3f)
        assertTrue("媒体卡与普通卡都按内容贴合", centerW > 0f && noneW > 0f)
    }

    @Test
    fun centerHoleSymbolHugsLeftArc() {
        val hole = centerHole()
        val cw = 600f
        val cl = SeedlingCutoutGeometry.capsuleLeft(hole, sw, cw, gap, pad, 48f)
        val layout = SeedlingCutoutGeometry.capsuleContent(cl, cw, hole, gap, pad, 24f, 60f)
        assertEquals("居中挖孔符号紧贴左圆弧", cl + pad + 24f, layout[0], 1e-3f)
        assertTrue("符号不越挖孔左界", layout[0] + 24f <= hole.left - gap)
    }
}
