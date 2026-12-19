package com.coloros16.liquidglass

import com.coloros16.liquidglass.hook.PosteffectArch
import com.coloros16.liquidglass.sf.SfGlassChannel
import com.coloros16.liquidglass.ui.SfLocalModule
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class SfLocalModuleTest {
    @Test fun legacyCompositorIsNeverArmed() {
        assertTrue(SfLocalModule.regionsOnly(PosteffectArch.PRE_AGSL))
        assertTrue(SfLocalModule.regionsOnly(PosteffectArch.UNKNOWN))
        assertFalse(SfGlassChannel.classifyProbe("LEGACY").first)
    }

    @Test fun regionSubmissionCannotTurnOnNativeMaterial() {
        val dir = File("src/main/kotlin/com/coloros16/liquidglass")
        val channel = File(dir, "sf/SfGlassChannel.kt").readText()
        assertTrue(channel.contains("if (!regionsOnly && (!confOn"))
        assertTrue(channel.contains("if (regionsOnly) return Prefs.RENDER_MODE_APP"))
        assertTrue(File(dir, "provider/SfBridgeProvider.kt").readText().contains("SfLocalModule.regionsOnly(ctx) -> false"))
        assertTrue(File(dir, "ui/SfModulePacker.kt").readText().contains("if (SfLocalModule.regionsOnly(context)) throw"))
    }
}
