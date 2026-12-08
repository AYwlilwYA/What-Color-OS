package com.coloros16.liquidglass.engine

/**
 * 跟随壁纸样式在息屏画哪颗天体：把 3D 场景种类映射成可画的贴图球。
 *
 * 只有带反照率贴图的球体可画（月球/地球/火星/土星），土星只画球体不画环；
 * 几何与雪山不是球体，返回 null 由调用方留黑底，不再拿月球顶替。
 * 曲线模式（场景 id 为空）沿用月球近似，避免改变既有观感。
 */
object AodBodyScene {

    /** 可画天体；null 表示该场景在息屏不画世界球体。 */
    fun bodyOf(kind: Scene3DKind): Scene3DKind? = when (kind) {
        Scene3DKind.MOON, Scene3DKind.EARTH, Scene3DKind.MARS, Scene3DKind.SATURN -> kind
        Scene3DKind.CURVE -> Scene3DKind.MOON
        Scene3DKind.SNOW_MOUNTAIN, Scene3DKind.GEOMETRY -> null
    }

    /** 球半径按场景种类的相对倍率放大；月球倍率 1，与既有息屏机位一致。 */
    fun radiusOf(kind: Scene3DKind): Float = if (kind == Scene3DKind.MOON) 1f else kind.radius

    /** 暗面环境光沿用场景真值，行星比月球更暗。 */
    fun ambientOf(kind: Scene3DKind, moonAmbient: Float): Float =
        if (kind == Scene3DKind.MOON) moonAmbient else kind.ambient
}
