package com.coloros16.liquidglass.engine

import java.io.File

/**
 * 宿主进程自持的手绘快照选择器：息屏应用把当前应用中的手绘同步到宿主自己的目录。
 *
 * 目录形态 `<aod>/<样式号>/<布局号>/layout.xml` 与 `<aod>/handpaint/<款号>/json.txt`；
 * 只在当前布局确实是手绘时认它的 `index`，判不出就不拿旧快照冒充。
 */
object HandPaintMirror {

    const val LAYOUT_FILE = "layout.xml"
    const val HANDPAINT_DIR = "handpaint"
    const val JSON_FILE = "json.txt"

    private const val HAND_PAINT_TAG = "HandPaintLayout"
    private const val INDEX_PREFIX = "index=\""

    /** 选中的轨迹文件与款号。 */
    data class Pick(val json: File, val index: Int)

    /**
     * 在 [root]（宿主 `files/aod`）下挑当前手绘轨迹。
     *
     * 最新布局不是手绘时返回 null（旧快照可能与当前样式无关）；
     * 完全没有布局文件时才退回手绘目录里最新的一份。
     */
    fun pick(root: File): Pick? {
        val newest = newestLayout(root)
        if (newest != null) {
            val text = runCatching { newest.readText() }.getOrNull() ?: return null
            if (!text.contains(HAND_PAINT_TAG)) return null
            val index = indexOf(text) ?: return null
            val json = File(File(File(root, HANDPAINT_DIR), index.toString()), JSON_FILE)
            return if (usable(json)) Pick(json, index) else null
        }
        val dir = File(root, HANDPAINT_DIR)
        val newestDir = dir.listFiles()
            ?.filter { it.isDirectory && usable(File(it, JSON_FILE)) }
            ?.maxByOrNull { it.lastModified() }
            ?: return null
        return Pick(File(newestDir, JSON_FILE), newestDir.name.toIntOrNull() ?: -1)
    }

    /** 最新布局文件：`<root>/<样式号>/<布局号>/layout.xml`。 */
    private fun newestLayout(root: File): File? =
        root.listFiles()
            ?.filter { it.isDirectory }
            ?.flatMap { style -> style.listFiles()?.toList().orEmpty() }
            ?.filter { it.isDirectory }
            ?.map { File(it, LAYOUT_FILE) }
            ?.filter { it.isFile && it.length() > 0L }
            ?.maxByOrNull { it.lastModified() }

    /** 取 `index="..."` 的数值；没有该属性返回 null。 */
    private fun indexOf(text: String): Int? {
        val at = text.indexOf(INDEX_PREFIX)
        if (at < 0) return null
        val start = at + INDEX_PREFIX.length
        val end = text.indexOf('"', start)
        if (end <= start) return null
        return text.substring(start, end).trim().toIntOrNull()
    }

    private fun usable(file: File): Boolean = file.isFile && file.length() > 0L
}
