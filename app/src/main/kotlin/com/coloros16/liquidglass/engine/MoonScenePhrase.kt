package com.coloros16.liquidglass.engine

import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * 月球场景的月相真值：农历日到相位值，再按相位在息屏相位表上插值出月球与光照欧拉角。
 *
 * 纯 JVM，不依赖 Android。
 */
object MoonScenePhrase {

    /** 取不到农历日时使用的相位值。 */
    const val DEFAULT_PHASE = -20f

    /** 农历日 1..30 对应的相位值，表外回落默认值。 */
    val LUNAR_DAY_PHASE = floatArrayOf(
        -100f, -95f, -90f, -86f, -83f, -74f, -66f, -58f, -50f, -42f,
        -33f, -24f, -16f, -8f, 0f, 7f, 13f, 20f, 27f, 33f,
        40f, 47f, 53f, 60f, 67f, 73f, 80f, 87f, 93f, 100f,
    )

    /** 农历日到相位值。 */
    fun phaseOfLunarDay(day: Int?): Float {
        if (day == null || day < 1 || day > LUNAR_DAY_PHASE.size) return DEFAULT_PHASE
        return LUNAR_DAY_PHASE[day - 1]
    }

    /** 公历日期到相位值。 */
    fun phaseOf(date: LocalDate): Float = phaseOfLunarDay(LunarDate.dayOf(date))

    /**
     * 按相位值在息屏相位表上线性插值。
     *
     * 月球欧拉角写入 moonRotOut[0..2]，光照欧拉角写入 lightRotOut[0..2]，返回外壳功率；
     * 相位越界夹紧到表两端。
     */
    fun aodPose(phase: Float, moonRotOut: FloatArray, lightRotOut: FloatArray): Float {
        val table = MoonSceneCamera.MOON_PHRASES
        val first = table.first()
        val last = table.last()
        if (phase <= first.data[0]) {
            copy3(first.moonRot, moonRotOut)
            copy3(first.lightRot, lightRotOut)
            return first.data[1]
        }
        if (phase >= last.data[0]) {
            copy3(last.moonRot, moonRotOut)
            copy3(last.lightRot, lightRotOut)
            return last.data[1]
        }
        for (i in 0 until table.size - 1) {
            val a = table[i]
            val b = table[i + 1]
            if (phase < a.data[0] || phase > b.data[0]) continue
            val span = b.data[0] - a.data[0]
            val t = if (span == 0f) 0f else (phase - a.data[0]) / span
            val f = 1f - t
            for (k in 0 until 3) {
                moonRotOut[k] = a.moonRot[k] * f + b.moonRot[k] * t
                lightRotOut[k] = a.lightRot[k] * f + b.lightRot[k] * t
            }
            return a.data[1] * f + b.data[1] * t
        }
        copy3(last.moonRot, moonRotOut)
        copy3(last.lightRot, lightRotOut)
        return last.data[1]
    }

    /** 锁屏落地点下标：上一态已是静态锁屏时沿用旧下标，否则在表内随机。 */
    fun lockLandingIndex(previousWasStaticLock: Boolean, previousIndex: Int, random: Random): Int {
        val size = MoonSceneCamera.LOCK_PHRASES.size
        if (previousWasStaticLock && previousIndex in 0 until size) return previousIndex
        return random.nextInt(size)
    }

    /** 农历日的受照比例（0..1）：初一近全暗，十五全亮，三十再回全暗。 */
    fun illuminatedFraction(day: Int?): Float {
        val d = day?.coerceIn(1, 30) ?: return 0.5f
        return ((1.0 - cos(2.0 * PI * d / 30.0)) / 2.0).toFloat()
    }

    /**
     * 农历日的月相光照方向（朝光源），写入 out[0..2]。
     *
     * 相机在 -Z 朝 +Z 看，世界 +X 显示在屏幕左侧：上半月亮面在屏幕右（光源偏 -X），
     * 下半月亮面在屏幕左（光源偏 +X）。
     */
    fun phaseLightDirection(day: Int?, out: FloatArray) {
        val d = day?.coerceIn(1, 30) ?: 15
        val psi = PI * abs(1.0 - d / 15.0)
        val side = if (d <= 15) -1.0 else 1.0
        out[0] = (side * sin(psi)).toFloat()
        out[1] = 0f
        out[2] = (-cos(psi)).toFloat()
    }

    private fun copy3(src: FloatArray, dst: FloatArray) {
        dst[0] = src[0]
        dst[1] = src[1]
        dst[2] = src[2]
    }
}
