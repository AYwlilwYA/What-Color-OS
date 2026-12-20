package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodPhotoRequests
import com.coloros16.liquidglass.engine.AodStaticSource
import com.coloros16.liquidglass.engine.AodWallpaperImages
import com.coloros16.liquidglass.engine.WallpaperRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AodStaticSourceTest {
    @Test fun staticRouteOnlyExemptsTheActualModuleLockComponent() {
        val route = WallpaperRoute.STATIC
        assertTrue(AodStaticSource.moduleStaticLock(route, 1, true, false))
        assertTrue(AodStaticSource.moduleStaticLock(route, -1, null, true))
        assertFalse(AodStaticSource.moduleStaticLock(route, 1, false, true))
        assertFalse(AodStaticSource.moduleStaticLock(route, 1, null, true))
        assertFalse(AodStaticSource.moduleStaticLock(route, -1, false, true))
        assertFalse(AodStaticSource.moduleStaticLock(route, -1, null, false))
        assertFalse(AodStaticSource.moduleStaticLock("moon", 1, true, true))
        assertFalse(AodStaticSource.moduleStaticLock(null, 1, true, true))
    }

    @Test fun eachSideResolvesOnlyItsOwnImage() {
        for (home in listOf(false, true)) {
            val images = if (home) AodWallpaperImages(home = "home") else AodWallpaperImages(lock = "lock")
            assertEquals(AodStaticSource.IMAGE, AodStaticSource.resolve(images, home, false))
            assertEquals(AodStaticSource.IMAGE, AodStaticSource.resolve(images, home, true))
            assertEquals(AodStaticSource.SYSTEM, AodStaticSource.resolve(images, !home, false))
            assertEquals(AodStaticSource.LIVE, AodStaticSource.resolve(images, !home, true))
        }
    }

    @Test fun staticPhotoReplacesLiveWithoutWaitingForServiceToExit() {
        val empty = AodWallpaperImages()
        val both = empty.resolve("photo")
        for (home in listOf(false, true)) {
            assertEquals(AodStaticSource.LIVE, AodStaticSource.resolve(empty, home, true))
            assertEquals(AodStaticSource.IMAGE, AodStaticSource.resolve(empty, home, true, moduleStatic = true))
            assertEquals(AodStaticSource.IMAGE, AodStaticSource.resolve(both, home, true))
            assertEquals(AodStaticSource.SYSTEM, AodStaticSource.resolve(empty, home, false))
        }
    }

    @Test fun replacingWhileBusyStartsOnlyLatestAndDropsOldCompletion() {
        val requests = AodPhotoRequests()
        val events = mutableListOf<String>()
        var first = 0L
        var last = 0L
        requests.submit { first = it }
        requests.submit { events.add("second") }
        requests.submit { last = it }
        assertEquals(0L, last)
        requests.complete(first) { events.add("old-photo") }
        assertTrue(last > first)
        assertTrue(requests.get())
        requests.complete(first) { events.add("old-failure") }
        requests.complete(last) { events.add("new-photo") }
        assertEquals(listOf("new-photo"), events)
        assertFalse(requests.get())
    }

    @Test fun clearingCancelsPendingAndDoesNotPoisonNextRetry() {
        val requests = AodPhotoRequests()
        var first = 0L
        var retry = 0L
        var failures = 0
        requests.submit { first = it }
        requests.submit { error("已清空的图片不应再次解码") }
        requests.invalidate()
        requests.complete(first) { failures++ }
        assertFalse(requests.get())
        requests.submit { retry = it }
        requests.complete(retry) { failures++ }
        assertEquals(1, failures)
    }
}
