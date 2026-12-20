package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.LauncherRegistration
import com.coloros16.liquidglass.engine.LauncherRegistration.Action
import com.coloros16.liquidglass.hook.MatchKind
import com.coloros16.liquidglass.hook.Profiles
import com.coloros16.liquidglass.hook.VersionPool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LauncherRegistrationTest {
    @Test fun delayedMasterSyncInstallsOnce() {
        val registration = LauncherRegistration()
        assertEquals(Action.WAIT, registration.take(false))
        assertEquals(Action.WAIT, registration.take(false))
        assertEquals(Action.INSTALL, registration.take(true))
        assertEquals(Action.SKIP, registration.take(true))
        assertEquals(Action.SKIP, registration.take(false))
    }

    @Test fun callbacksFromOldReloadCannotInstallAgain() {
        val old = LauncherRegistration()
        assertEquals(Action.WAIT, old.take(false))
        old.close()
        assertEquals(Action.SKIP, old.take(true))
        assertEquals(Action.INSTALL, LauncherRegistration().take(true))
    }

    @Test fun loaderCandidatesMustActuallyResolveTheLauncher() {
        val probes = mutableListOf<String>()
        val unrelated = object : ClassLoader(null) {
            override fun loadClass(name: String): Class<*> {
                probes.add(name)
                throw ClassNotFoundException(name)
            }
        }
        val broken = object : ClassLoader(null) {
            override fun loadClass(name: String): Class<*> {
                probes.add(name)
                throw NoClassDefFoundError(name)
            }
        }
        assertNull(LauncherRegistration.resolve(sequenceOf(null, unrelated, unrelated, broken)))
        assertEquals(listOf("com.android.common.LauncherApplication", "com.android.common.LauncherApplication"), probes)
    }

    @Test fun bothLauncherVersionsSelectTheEnabledProfile() {
        for (version in listOf(160040028L, 160060011L)) {
            val result = VersionPool.query("com.android.launcher", version)
            assertEquals(MatchKind.Exact, result.match)
            assertSame(Profiles.LAUNCHER_PRE17, result.profile)
            assertTrue(result.profile.launcherMainHook)
            assertTrue(result.profile.launcherAnimHook)
        }
    }

    @Test fun launcherStartupAndReloadAreIsolatedByFeature() {
        val source = File("src/main/kotlin/com/coloros16/liquidglass/entry/XposedEntry.kt").readText()
        val body = source.substringAfter("PACKAGE_LAUNCHER -> {").substringBefore("launcher-entry registration complete")
        for (feature in listOf("LauncherHook", "LauncherAnimHook", "LauncherTiltHook", "LauncherIconMotionHook", "QuickBack", "DesktopClockAnchorHook")) {
            assertTrue(feature, body.contains("installStep(\"$feature\")"))
        }
        assertTrue(source.contains("override fun onPackageReady("))
        assertTrue(source.contains("LauncherRegistration.resolve(candidates)"))
        assertTrue(source.contains("LauncherHook.shutdownForHotReload()"))
        val hooks = File("src/main/kotlin/com/coloros16/liquidglass/hook/LauncherHook.kt").readText()
        assertEquals(2, hooks.split("unregisterReceiver(receiver)").size - 1)
        assertTrue(hooks.contains("unregisterOnSharedPreferenceChangeListener(listener)"))
    }
}
