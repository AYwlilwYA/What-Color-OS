package com.coloros16.liquidglass.engine

/**
 * 3D 场景种类：曲线模式之外的五款固定场景。
 *
 * [radius] 是球体/几何体在场景相机单位下的半径（雪山不用球体，留 0）；
 * [ambient] 是暗面环境光，行星比月球更暗以保留昼夜对比。
 *
 * [fitExtent] / [fitFrac] 是「离体取景」参数：月球与地球火星沿用落地机位贴脸画面，
 * 土星环与几何整个主体必须看得全，故按主体局部最大半径与目标 NDC 半径重新定距。
 * [fitFrac] 是主体半径在 NDC 里占的半屏比例；[fitExtent] 为 0 表示不重取景。
 */
enum class Scene3DKind(
    val id: String,
    val radius: Float,
    val ambient: Float,
    val fitExtent: Float = 0f,
    val fitFrac: Float = 0f,
) {
    CURVE("", 0f, 0f),
    SNOW_MOUNTAIN("snowmountain", 0f, 0f),
    MOON("moon", 1f, 0.22f),
    EARTH("earth", 1.15f, 0.10f),
    MARS("mars", 0.78f, 0.12f),
    SATURN("saturn", 0.92f, 0.16f, fitExtent = 2.3f, fitFrac = 0.42f),
    GEOMETRY("geometry", 1.05f, 0.10f, fitExtent = 1.1f, fitFrac = 0.32f);

    /** 固定机位 + 球体/几何体：由月球落地点驱动喂位姿。 */
    val isBody: Boolean get() = radius > 0f

    /** 走贴图球体；月球另有法线贴图，行星只用反照率。 */
    val isTextured: Boolean get() = this == MOON || this == EARTH || this == MARS || this == SATURN

    /** 主体需离体取景（整个环带/网格必须落在画面内）。 */
    val framed: Boolean get() = fitExtent > 0f && fitFrac > 0f

    val styleId: String get() = "scene3d.$id"

    companion object {
        private val byStyle = values().filter { it != CURVE }.associateBy { it.styleId }

        fun fromStyle(id: String?): Scene3DKind? = byStyle[id]

        fun of(id: String?): Scene3DKind = values().firstOrNull { it.id == id } ?: CURVE

        fun valid(id: String?): Boolean = values().any { it.id == id && it != CURVE }
    }
}
