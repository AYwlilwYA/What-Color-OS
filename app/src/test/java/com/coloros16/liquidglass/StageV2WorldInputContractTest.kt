package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.StageRenderSnapshot
import com.coloros16.liquidglass.engine.StageSnapshotEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V2 世界层样式输入不得漏项：照片倾斜/帧对/取景裁切/月球落点与旧链同源。
 *
 * 旧链 `applyWorld` 一直传这些参数，幕布早期只传了系统壁纸开关；
 * 缺项在真机上表现为「边内照片不倾斜、裁切回到居中、月球落点回表首」。
 */
class StageV2WorldInputContractTest {

    private val stage = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt",
    ).readText()

    private val snapshotSource = File(
        "src/main/kotlin/com/coloros16/liquidglass/engine/StageRenderSnapshot.kt",
    ).readText()

    private fun body(marker: String, endMarker: String): String =
        stage.substring(stage.indexOf(marker), stage.indexOf(endMarker))

    private val v2World = body("fun applyV2World(", "fun applyV2Effect(")
    private val oldWorld = body("private fun applyWorld(", "private fun readMoonLanding(")

    @Test
    fun snapshotCarriesPhotoInputs() {
        assertTrue("倾斜", snapshotSource.contains("var tiltDeg: Float = 0f"))
        assertTrue("帧对", snapshotSource.contains("var framePair: Boolean = false"))
        assertTrue("裁切 X", snapshotSource.contains("var cropX: Float = 0.5f"))
        assertTrue("裁切 Y", snapshotSource.contains("var cropY: Float = 0.5f"))
        assertTrue("裁切尺寸", snapshotSource.contains("var cropSize: Float = 1f"))
        assertTrue("裁切角度", snapshotSource.contains("var cropAngle: Float = 0f"))
        assertTrue("月球锁屏落点", snapshotSource.contains("var moonLandingLock: Int = 0"))
        assertTrue("月球桌面落点", snapshotSource.contains("var moonLandingHome: Int = 0"))
        assertTrue("复用不泄漏倾斜", snapshotSource.contains("tiltDeg = other.tiltDeg"))
        assertTrue("复位清裁切", snapshotSource.contains("cropX = 0.5f"))
    }

    @Test
    fun evaluatorCopiesPhotoInputs() {
        val out = StageRenderSnapshot()
        StageSnapshotEvaluator.fillWorldPhoto(
            out,
            tiltDeg = 6.5f,
            framePair = true,
            cropX = 0.42f,
            cropY = 0.58f,
            cropSize = 1.3f,
            cropAngle = -7f,
            moonLandingLock = 3,
            moonLandingHome = 1,
        )
        assertEquals(6.5f, out.tiltDeg, 0f)
        assertTrue(out.framePair)
        assertEquals(0.42f, out.cropX, 0f)
        assertEquals(0.58f, out.cropY, 0f)
        assertEquals(1.3f, out.cropSize, 0f)
        assertEquals(-7f, out.cropAngle, 0f)
        assertEquals(3, out.moonLandingLock)
        assertEquals(1, out.moonLandingHome)
    }

    @Test
    fun curtainFillsPhotoInputsFromSameSources() {
        assertTrue("倾斜取运动真值", v2World.contains("motion.photoTiltDeg"))
        assertTrue("倾斜门与旧链同判", v2World.contains("PhotoStyleMotion.tiltEnabled(spec.photo.id)"))
        assertTrue(
            "帧对与旧链同判",
            v2World.contains("src.framePair && snapshot.styleId == AodStyleCatalog.ID_LEAVE_LIGHT"),
        )
        assertTrue("装配进快照", v2World.contains("StageSnapshotEvaluator.fillWorldPhoto("))
        assertTrue("月球门独立", v2World.contains("v2MoonLandingGate.due(edge, t)"))
        assertTrue(
            "月球落点写快照",
            v2World.contains("moonLandingLock = moonLandingLock") &&
                v2World.contains("moonLandingHome = moonLandingHome"),
        )
    }

    @Test
    fun curtainBindsFromSnapshotNotRecomputed() {
        assertTrue("倾斜读快照", v2World.contains("tiltDeg = snapshot.tiltDeg"))
        assertTrue("帧对读快照", v2World.contains("framePair = snapshot.framePair"))
        assertTrue("裁切 X 读快照", v2World.contains("cropX = snapshot.cropX"))
        assertTrue("裁切 Y 读快照", v2World.contains("cropY = snapshot.cropY"))
        assertTrue("裁切尺寸读快照", v2World.contains("cropSize = snapshot.cropSize"))
        assertTrue("裁切角度读快照", v2World.contains("cropAngle = snapshot.cropAngle"))
        assertTrue(
            "月球落点读快照",
            v2World.contains("layer.bindMoonLanding(snapshot.moonLandingLock, snapshot.moonLandingHome)"),
        )
        assertFalse("世界层不再拿原始边（落位后要收静止语义）", v2World.contains("snapshot.edge,"))
    }

    @Test
    fun oldChainKeepsFullInputSet() {
        assertTrue("旧链倾斜", oldWorld.contains("motion.photoTiltDeg"))
        assertTrue("旧链帧对", oldWorld.contains("framePair = src.framePair && styleId() == AodStyleCatalog.ID_LEAVE_LIGHT"))
        assertTrue("旧链裁切", oldWorld.contains("cropAngle = src.cropAngle"))
        assertTrue("旧链月球", oldWorld.contains("layer.bindMoonLanding(moonLandingLock, moonLandingHome)"))
    }

    @Test
    fun moonGateNotSharedBetweenChains() {
        assertTrue("幕布独立门", stage.contains("private val v2MoonLandingGate = MoonLandingGate()"))
        val oldGateUses = Regex("moonLandingGate\\.due\\(").findAll(stage).count()
        assertEquals("旧链只用共享门一次", 1, oldGateUses)
    }
}
