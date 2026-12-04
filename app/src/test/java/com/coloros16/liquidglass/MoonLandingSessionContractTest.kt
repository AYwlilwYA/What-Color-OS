package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.MoonLandingSession
import com.coloros16.liquidglass.engine.MoonSceneCamera
import com.coloros16.liquidglass.engine.MoonSceneDriver
import com.coloros16.liquidglass.engine.SceneState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 锁屏落地点跨引擎共享：系统与锁屏两个壁纸引擎必须取同一个下标。
 */
class MoonLandingSessionContractTest {

    @Test
    fun twoEnginesPrePickSameIndex() {
        val session = MoonLandingSession()
        val a = MoonSceneDriver(random = Random(1), session = session)
        val b = MoonSceneDriver(random = Random(2), session = session)
        a.reset(SceneState.AOD)
        b.reset(SceneState.AOD)
        assertEquals(a.pendingLockLandingIndex(), b.pendingLockLandingIndex())
        assertTrue(a.pendingLockLandingIndex() in 0 until MoonSceneCamera.LOCK_PHRASES.size)
    }

    @Test
    fun twoEnginesConsumeSameIndex() {
        val session = MoonLandingSession()
        val a = MoonSceneDriver(random = Random(3), session = session)
        val b = MoonSceneDriver(random = Random(4), session = session)
        a.reset(SceneState.AOD)
        b.reset(SceneState.AOD)
        a.retarget(SceneState.LOCK, snap = true)
        b.retarget(SceneState.LOCK, snap = true)
        assertEquals(a.landingIndex(), b.landingIndex())
    }

    @Test
    fun homeToLockFirstEnginePicksSecondAdopts() {
        val session = MoonLandingSession()
        val a = MoonSceneDriver(random = Random(5), session = session)
        val b = MoonSceneDriver(random = Random(6), session = session)
        a.reset(SceneState.HOME)
        b.reset(SceneState.HOME)
        a.retarget(SceneState.LOCK, snap = true)
        b.retarget(SceneState.LOCK, snap = true)
        assertEquals(a.landingIndex(), b.landingIndex())
    }

    @Test
    fun lockToAodReusesIndexAcrossEngines() {
        val session = MoonLandingSession()
        val a = MoonSceneDriver(random = Random(7), session = session)
        val b = MoonSceneDriver(random = Random(8), session = session)
        a.reset(SceneState.LOCK)
        b.reset(SceneState.LOCK)
        val index = a.landingIndex()
        assertEquals(index, b.landingIndex())
        a.retarget(SceneState.AOD, snap = true)
        b.retarget(SceneState.AOD, snap = true)
        assertEquals(index, a.pendingLockLandingIndex())
        assertEquals(index, b.pendingLockLandingIndex())
    }

    @Test
    fun resetClearsSession() {
        val session = MoonLandingSession()
        session.prePick(false, Random(9))
        assertTrue(session.pendingIndex() >= 0)
        session.reset()
        assertEquals(-1, session.pendingIndex())
        assertEquals(-1, session.currentIndex())
    }
}
