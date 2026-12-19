package com.coloros16.liquidglass.hook

import android.graphics.Color
import android.graphics.Matrix
import android.os.Build
import android.view.View

// 只在真实横幅实际翻转时保存并接管本行的属性
internal class NotifRowTilt(row: View) {
    private val pivotSet = Build.VERSION.SDK_INT >= 28 && row.isPivotSet
    private val pivotX = row.pivotX
    private val pivotY = row.pivotY
    private val camera = row.cameraDistance
    private val rotation = row.rotationX
    private val ambient = if (Build.VERSION.SDK_INT >= 28) row.outlineAmbientShadowColor else 0
    private val spot = if (Build.VERSION.SDK_INT >= 28) row.outlineSpotShadowColor else 0
    private val appliedMatrix = Matrix()
    private var ownsMatrix = false
    private var appliedPivot = pivotX
    private var appliedRotation = rotation
    private var appliedCamera = camera
    private var started = false

    fun apply(row: View, angle: Float, scale: Float) {
        if (Build.VERSION.SDK_INT < 29 || row.width <= 0) return
        if (!started) {
            if (row.animationMatrix != null || row.rotationX != 0f) return
            started = true
            row.cameraDistance = 2500f
            appliedCamera = row.cameraDistance
            row.pivotY = 0f
            // 倾斜时暂时去掉硬件投影，保留系统用于层级排序的高度
            row.outlineAmbientShadowColor = Color.TRANSPARENT
            row.outlineSpotShadowColor = Color.TRANSPARENT
        } else if (row.rotationX != appliedRotation || row.pivotX != appliedPivot || row.pivotY != 0f ||
            (ownsMatrix && row.animationMatrix != appliedMatrix)) {
            return
        }
        appliedPivot = row.width * .5f
        row.pivotX = appliedPivot
        row.rotationX = angle
        appliedRotation = row.rotationX
        if (scale != 1f && (ownsMatrix || row.animationMatrix == null)) {
            appliedMatrix.setScale(scale, scale, appliedPivot, 0f)
            row.animationMatrix = appliedMatrix
            ownsMatrix = true
        } else if (ownsMatrix) {
            row.animationMatrix = null
            ownsMatrix = false
        }
    }

    // 系统接手后保留它的新值，普通通知的位移和缩放始终由系统管理
    fun restore(row: View) {
        if (!started || Build.VERSION.SDK_INT < 29) return
        if (ownsMatrix && row.animationMatrix == appliedMatrix) row.animationMatrix = null
        if (row.rotationX == appliedRotation) row.rotationX = rotation
        if (row.cameraDistance == appliedCamera) row.cameraDistance = camera
        if (row.pivotX == appliedPivot && row.pivotY == 0f) {
            if (pivotSet) {
                row.pivotX = pivotX
                row.pivotY = pivotY
            } else row.resetPivot()
        }
        if (row.outlineAmbientShadowColor == Color.TRANSPARENT) row.outlineAmbientShadowColor = ambient
        if (row.outlineSpotShadowColor == Color.TRANSPARENT) row.outlineSpotShadowColor = spot
        started = false
    }
}
