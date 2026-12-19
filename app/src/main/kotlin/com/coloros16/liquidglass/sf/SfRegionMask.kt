package com.coloros16.liquidglass.sf

import android.graphics.Matrix
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.graphics.RegionIterator
import kotlin.math.roundToInt

internal class SfRegionMask private constructor(private val path: Path) {
    fun bands(width: Float, height: Float, corner: Float): List<SfBand>? {
        val w = width.roundToInt()
        val h = height.roundToInt()
        if (w !in 1..8192 || h !in 1..8192) return emptyList()
        val clip = Region(0, 0, w, h)
        val mask = Region()
        if (!mask.setPath(path, clip)) return emptyList()
        val bounds = Rect(0, 0, w, h)
        if (mask.bounds == bounds) {
            val rounded = Path()
            rounded.addRoundRect(0f, 0f, width, height, corner, corner, Path.Direction.CW)
            if (mask == Region().apply { setPath(rounded, clip) }) return null
        }
        val bands = ArrayList<SfBand>()
        val rect = Rect()
        val iterator = RegionIterator(mask)
        while (iterator.next(rect)) {
            if (bands.size == SfBand.LIMIT) return emptyList()
            bands.add(SfBand(rect.left, rect.top, rect.right, rect.bottom))
        }
        return bands
    }

    companion object {
        fun snapshot(path: Path?, source: RectF, width: Float, height: Float): SfRegionMask? {
            if (path == null || source.isEmpty) return null
            val copy = Path(path)
            val matrix = Matrix()
            matrix.setRectToRect(source, RectF(0f, 0f, width, height), Matrix.ScaleToFit.FILL)
            copy.transform(matrix)
            return SfRegionMask(copy)
        }
    }
}
