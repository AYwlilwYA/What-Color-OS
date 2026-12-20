package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.LockUpdateSignal
import com.coloros16.liquidglass.engine.LockWallpaperSelection
import com.coloros16.liquidglass.engine.WallpaperReadScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockUpdateSignalTest {
    @Test fun lockAndAodReceiveChangesUntilEachIsReleased() {
        val feed = LockUpdateSignal()
        var lock = 0
        var aod = 0
        val first: () -> Unit = { lock++ }
        val second: () -> Unit = { aod++ }
        assertTrue(feed.add(first))
        assertFalse(feed.add(first))
        assertFalse(feed.add(second))
        feed.publish()
        assertFalse(feed.remove(second))
        feed.publish()
        assertTrue(feed.remove(first))
        assertFalse(feed.remove(first))
        feed.publish()
        assertEquals(2, lock)
        assertEquals(1, aod)
    }

    @Test fun removingLayerDuringCallbackDoesNotNotifyReleasedView() {
        val feed = LockUpdateSignal()
        val closing: () -> Unit = { error("released") }
        feed.add { feed.remove(closing) }
        feed.add(closing)
        feed.publish()
    }

    @Test fun ownWallpaperReadIgnoresOnlyItsSynchronousCallback() {
        val scope = WallpaperReadScope()
        var outside = false
        scope.read {
            scope.read { assertTrue(scope.internalRead) }
            assertTrue(scope.internalRead)
            val worker = Thread { outside = !scope.internalRead }
            worker.start()
            worker.join()
        }
        assertTrue(outside)
        assertFalse(scope.internalRead)
        runCatching { scope.read { error("copy failed") } }
        assertFalse(scope.internalRead)
    }

    @Test fun parkedSceneWakesOnConfigWithoutPolling() {
        val source = java.io.File("src/main/kotlin/com/coloros16/liquidglass/wallpaper/Lg3DWallpaperService.kt").readText()
        val wake = source.substringAfter("private val updateConfig = Runnable").substringBefore("private val prefsListener")
        assertTrue(wake.contains("configDirty = true"))
        assertTrue(wake.contains("visible && surfaceReady"))
        assertTrue(wake.contains("startLoopOnThread()"))
        assertTrue(source.contains("handler.post(updateConfig)"))
        assertTrue(source.contains("if (configDirty || photoSources != null || now - lastRenderMs >= interval)"))
        val park = source.substringAfter("if (photoSources != null && !photoMix.moving(now))")
            .substringBefore("if (sceneActive && !driver.needsFrame()")
        assertTrue(park.contains("loopRunning = false"))
        assertTrue(park.contains("return"))
        assertFalse(source.contains("now - configAtMs"))
    }

    @Test fun lockOnlyLiveAndIndependentStaticDoNotMirrorHome() {
        assertTrue(LockWallpaperSelection.live(9, true, false))
        assertFalse(LockWallpaperSelection.live(8, false, true))
        assertFalse(LockWallpaperSelection.live(8, null, true))
        assertTrue(LockWallpaperSelection.live(-1, false, true))
        assertTrue(LockWallpaperSelection.live(-1, null, true))
        assertFalse(LockWallpaperSelection.live(-1, false, false))
    }
}
