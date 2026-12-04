package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 息屏动态总闸与起播窗口的预览/hook 对齐契约。
 *
 * 总闸只做总开关；入场 3 秒窗口只收自转，混色与照片倾斜继续。
 * 预览若把「一直播放」并进总闸，关闸后仍会动，与真机不一致。
 */
class AodDynamicWindowParityContractTest {

    private fun read(vararg parts: String): String =
        File(listOf("src", "main", "kotlin", "com", "coloros16", "liquidglass", *parts).joinToString(File.separator))
            .readText()

    @Test
    fun masterGateStaysPure() {
        val ctl = read("ui", "aod", "AodDisplayController.kt")
        assertFalse(
            "总闸不许并进一直播放，否则关闸后预览仍动",
            ctl.contains("|| effects.aodAlwaysPlay"),
        )
        assertTrue(
            "总闸只读配置键",
            Regex("preview\\.allowAodDynamic = readBoolean\\(\\s*Prefs\\.KEY_EFFECT_ALLOW_AOD_DYNAMIC,\\s*Prefs\\.DEFAULT_EFFECT_ALLOW_AOD_DYNAMIC,?\\s*\\)")
                .containsMatchIn(ctl),
        )
        assertTrue(
            "一直播放单独注入预览",
            ctl.contains("preview.aodAlwaysPlay = effects.aodAlwaysPlay"),
        )
    }

    @Test
    fun previewTracksAodEnterWindow() {
        val src = read("ui", "aod", "AodPreviewView.kt")
        assertTrue("窗口起点字段", src.contains("private var aodEnterAtMs = 0L"))
        val note = src.substringAfter("private fun noteAodWindow(").substringBefore("private fun spinWindowSpeed(")
        assertTrue("入场边起算", note.contains("edge.to == SceneState.AOD"))
        assertTrue("离场边清零", note.contains("edge.from == SceneState.AOD -> aodEnterAtMs = 0L"))
        assertTrue("静止息屏补记", note.contains("state == SceneState.AOD && aodEnterAtMs == 0L"))
        assertTrue("窗口过期后重新起算", note.contains("AodMotionWindow.running(now - aodEnterAtMs)"))
        val render = src.substringAfter("fun render(scene: SceneState, edge: TransitionEdge?, t: Float) {")
            .substringBefore("fun beginScrub(")
        assertTrue("每次落位都要记账", render.contains("noteAodWindow(scene, edge)"))
    }

    @Test
    fun alwaysPlayBypassesWindowButNotMasterGate() {
        val src = read("ui", "aod", "AodPreviewView.kt")
        val window = src.substringAfter("private fun spinWindowSpeed(").substringBefore("private val clockThin")
        assertTrue("一直播放恒满速", window.contains("if (aodAlwaysPlay) return 1f"))
        assertTrue("未记账时满速", window.contains("if (aodEnterAtMs == 0L) return 1f"))
        assertTrue("衰减走共享窗口件", window.contains("AodMotionWindow.speed(nowMs - aodEnterAtMs)"))
        assertFalse("不许另抄一份时长", window.contains("3000"))

        val spin = src.substringAfter("private fun lensSpinActive(").substringBefore("/** 息屏动态帧泵按需武装")
        val gateAt = spin.indexOf("AodSpinGate.active(allowAodDynamic")
        val windowAt = spin.indexOf("spinWindowSpeed(")
        assertTrue("先过总闸与样式门", gateAt >= 0)
        assertTrue("再过起播窗口", windowAt > gateAt)
    }

    @Test
    fun windowOnlyGatesSpinNotMixOrTilt() {
        val src = read("ui", "aod", "AodPreviewView.kt")
        val tick = src.substringAfter("private val lensTick = object : Choreographer.FrameCallback {")
            .substringBefore("private fun lensSpinActive(")
        assertTrue("自转速度乘窗口倍率", tick.contains("spinWindowSpeed(SystemClock.uptimeMillis())"))

        val animating = src.substringAfter("private fun motionAnimating(").substringBefore("private fun scheduleLensTick(")
        assertTrue("帧链判定走共享门", animating.contains("AodSpinGate.stillAnimating("))
        assertTrue("窗口只作为自转条件", animating.contains("spinWindowRunning = spinWindowSpeed("))

        val evaluates = Regex("SystemClock\\.uptimeMillis\\(\\), allowAodDynamic, aodColorMix")
            .findAll(src).count()
        assertTrue("混色与倾斜仍只认总闸，不认窗口", evaluates >= 2)
    }
}
