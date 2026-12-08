package com.coloros16.liquidglass.engine.effect

import kotlin.math.abs
import kotlin.math.floor

/**
 * 光栅图集：封面与两张光栅图按序排成一条可滑动图带，进度落在整条带上。
 *
 * 静止进度 0 显示首帧（封面），正转依次滑向第 2、3 张，负转同序但镜像。
 */
object RasterGallery {

    /** 帧对：A/B 在图带中的索引与 shader 的混合、可见度、翻转三参。 */
    data class Frame(
        val a: Int,
        val b: Int,
        val progressA: Float,
        val progressM: Float,
        val direction: Float,
    )

    /** 按封面、光栅1、光栅2 的顺序取非空槽。 */
    fun images(cover: String?, img1: String?, img2: String?): List<String> =
        listOf(cover, img1, img2).mapNotNull { it?.takeIf(String::isNotEmpty) }

    /** 进度换帧对：夹到 ±(n-1)，i=floor(|p|)，A=i、B=i+1，余数保留符号。 */
    fun frame(progress: Float, count: Int): Frame {
        val n = count.coerceAtLeast(2)
        val limit = (n - 1) - 1e-4f
        val p = progress.coerceIn(-limit, limit)
        val i = floor(abs(p)).toInt().coerceIn(0, n - 2)
        val frac = p % 1f
        return Frame(
            a = i,
            b = i + 1,
            progressA = abs(frac),
            progressM = if (frac <= 0f) frac + 1f else frac,
            direction = if (frac < 0f) 1f else 0f,
        )
    }
}
