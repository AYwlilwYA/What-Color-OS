package com.coloros16.liquidglass.engine.edit

/**
 * 息屏场景胶囊的内容：主标题 + 副标题 + 进度。
 *
 * 主标题取事件标题、缺省回落胶囊文字；副标题取副题、缺省回落正文。
 */
data class AodSceneCapsule(
    val title: String,
    val subtitle: String? = null,
    val progressPercent: Int? = null,
) {
    companion object {
        /** 主标题单行上限。 */
        const val TITLE_MAX_CHARS = 16

        /** 副标题单行上限。 */
        const val SUBTITLE_MAX_CHARS = 26

        fun compose(
            title: String?,
            subtitle: String?,
            body: String?,
            compact: String?,
            progressPercent: Int?,
        ): AodSceneCapsule? {
            val head = AodSceneLine.oneLine(title, TITLE_MAX_CHARS)
                ?: AodSceneLine.oneLine(compact, TITLE_MAX_CHARS)
                ?: return null
            val sub = AodSceneLine.oneLine(subtitle, SUBTITLE_MAX_CHARS)
                ?: AodSceneLine.oneLine(body, SUBTITLE_MAX_CHARS)
            val percent = progressPercent?.takeIf { it in 1..99 }
            return AodSceneCapsule(head, sub, percent)
        }
    }
}
