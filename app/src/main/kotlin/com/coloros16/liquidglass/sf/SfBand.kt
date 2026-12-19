package com.coloros16.liquidglass.sf

internal data class SfBand(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    companion object {
        const val LIMIT = 768

        fun encode(
            bands: List<SfBand>?, x: Float, y: Float, width: Float, height: Float, corner: Float, radius: Float,
        ): Array<FloatArray> {
            if (!x.isFinite() || !y.isFinite() || !width.isFinite() || !height.isFinite() ||
                width <= 0f || height <= 0f || !radius.isFinite() || radius <= 0f
            ) return emptyArray()
            if (bands == null) {
                val r = if (corner.isFinite()) corner.coerceIn(0f, minOf(width, height) / 2f) else 0f
                return arrayOf(SfBlurCall.regionOf(radius, 1f, x, y, x + width, y + height, r))
            }
            if (bands.size > LIMIT) return emptyArray()
            return Array(bands.size) { i ->
                val b = bands[i]
                if (b.left < 0 || b.top < 0 || b.left >= b.right || b.top >= b.bottom ||
                    b.right > width + 0.5f || b.bottom > height + 0.5f
                ) return emptyArray()
                SfBlurCall.regionOf(radius, 1f, x + b.left, y + b.top, x + b.right, y + b.bottom, 0f)
            }
        }
    }
}
