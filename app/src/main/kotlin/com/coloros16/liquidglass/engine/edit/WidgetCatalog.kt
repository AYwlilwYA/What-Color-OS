package com.coloros16.liquidglass.engine.edit

/** 一条可添加的小组件定义；[nameKey] 由 UI 侧提供文案，[fallbackName] 供取不到模块资源的宿主进程兜底。 */
data class WidgetDef(
    val id: String,
    val nameKey: String,
    val fallbackName: String,
    val sizes: List<WidgetSize> = DEFAULT_SIZES,
    val defaultSize: WidgetSize = WidgetSize.SPAN_1X1,
    val defaultX: Float = 0.75f,
    val defaultY: Float = 0.35f,
    /** 息屏面默认落点：息屏大钟居中，默认位必须避开时钟与日期/信息行。 */
    val aodDefaultX: Float = defaultX,
    val aodDefaultY: Float = defaultY,
) {
    companion object {
        val DEFAULT_SIZES: List<WidgetSize> =
            listOf(WidgetSize.SPAN_1X1, WidgetSize.SPAN_2X1, WidgetSize.SPAN_2X2, WidgetSize.SPAN_1X4)
    }
}

/** 可添加小组件目录：id 稳定，列表可继续追加。 */
object WidgetCatalog {

    const val WEATHER = "weather"
    const val MUSIC = "music"
    const val BATTERY = "battery"
    const val STEPS = "steps"

    /** 息屏默认行：时钟块（时间 + 日期 + 信息行）底边约 0.55h，底排格从 0.60h 起。 */
    private const val AOD_DEFAULT_Y = 0.75f

    /** 息屏底排左右两列：同排两张 2x1 卡并排不重叠，左列避开右列。 */
    private const val AOD_COLUMN_LEFT = 0.0f
    private const val AOD_COLUMN_RIGHT = 0.5f

    val all: List<WidgetDef> = listOf(
        WidgetDef(
            WEATHER, "lock_widget_weather", "天气",
            defaultSize = WidgetSize.SPAN_2X1, defaultX = 0.5f, defaultY = 0.28f,
            aodDefaultX = AOD_COLUMN_LEFT, aodDefaultY = AOD_DEFAULT_Y,
        ),
        WidgetDef(
            MUSIC, "lock_widget_music", "音乐",
            defaultSize = WidgetSize.SPAN_2X1, defaultX = 0.5f, defaultY = 0.62f,
            aodDefaultX = AOD_COLUMN_LEFT, aodDefaultY = AOD_DEFAULT_Y,
        ),
        WidgetDef(
            BATTERY, "lock_widget_battery", "电量",
            defaultSize = WidgetSize.SPAN_2X1, defaultX = 0.5f, defaultY = 0.40f,
            aodDefaultX = AOD_COLUMN_RIGHT, aodDefaultY = AOD_DEFAULT_Y,
        ),
        WidgetDef(
            STEPS, "lock_widget_steps", "步数",
            defaultSize = WidgetSize.SPAN_2X1, defaultX = 0.5f, defaultY = 0.52f,
            aodDefaultX = AOD_COLUMN_RIGHT, aodDefaultY = AOD_DEFAULT_Y,
        ),
    )

    private val byId: Map<String, WidgetDef> = all.associateBy { it.id }

    fun find(id: String?): WidgetDef? = if (id == null) null else byId[id]

    fun isKnown(id: String?): Boolean = find(id) != null

    /** 按目录默认值创建一个小组件；未知 id 返回 null。息屏面用息屏默认位。 */
    fun create(
        id: String?,
        enabled: Boolean = true,
        surface: EditSurface = EditSurface.LOCK,
    ): LockWidget? {
        val def = find(id) ?: return null
        val aod = surface == EditSurface.AOD
        return LockWidget(
            typeId = def.id,
            enabled = enabled,
            x = if (aod) def.aodDefaultX else def.defaultX,
            y = if (aod) def.aodDefaultY else def.defaultY,
            size = def.defaultSize,
        )
    }
}
