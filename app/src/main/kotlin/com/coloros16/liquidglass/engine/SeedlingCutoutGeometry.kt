package com.coloros16.liquidglass.engine

/**
 * 摄像头挖孔与岛几何（纯 JVM）：岛把挖孔包进去，内容分居挖孔两侧（居中挖孔）
 * 或排挖孔一侧（左/右挖孔）；水滴嵌顶缘凹口（灵动额头）；大卡顶缘包挖孔、内容排下方。
 * 真值：挖孔两侧间隙 gap_hole=8dp（参考默认），文字不压挖孔。
 */
object SeedlingCutoutGeometry {

    /** 挖孔在屏幕上的位置分类。 */
    enum class CutoutKind { NONE, CENTER, LEFT, RIGHT, WATERDROP }

    /** 挖孔矩形（屏幕 px）+ 屏宽。 */
    data class Hole(val left: Float, val top: Float, val right: Float, val bottom: Float, val screenW: Float) {
        val centerX: Float get() = (left + right) / 2f
        val centerY: Float get() = (top + bottom) / 2f
        val width: Float get() = right - left
        val height: Float get() = bottom - top
    }

    /**
     * 贴角圆角：挖孔矩形同时贴顶且贴左/右屏缘，且宽不小于高（圆角包围盒是横宽角区）。
     * 这类不是摄像头站位，而是屏幕圆角（平板/无孔屏会把圆角报成 cutout），
     * 不能当真孔去预留宽度；方形/竖高的贴边挖孔仍按摄像头站位处理。
     */
    fun isCornerRound(hole: Hole): Boolean =
        hole.top <= 1f && hole.width >= hole.height &&
            (hole.left <= 1f || hole.right >= hole.screenW - 1f)

    /**
     * 位置分类：贴角圆角=NONE；中心在屏中 ±10% 内=CENTER；贴顶且高<宽（横长条）=WATERDROP；
     * 中心在左半=LEFT，右半=RIGHT。
     */
    fun classify(hole: Hole): CutoutKind {
        if (isCornerRound(hole)) return CutoutKind.NONE
        val cx = hole.centerX
        val mid = hole.screenW / 2f
        if (kotlin.math.abs(cx - mid) <= hole.screenW * 0.1f) {
            return if (hole.top <= 1f && hole.height < hole.width) CutoutKind.WATERDROP else CutoutKind.CENTER
        }
        return if (cx < mid) CutoutKind.LEFT else CutoutKind.RIGHT
    }

    /**
     * 胶囊贴合宽（与 [capsuleContent] 严格互逆的逐侧累加）：孔站位固定，两侧各按真实内容取宽，
     * 不预留空位——符号/文字/波形需要多少就多宽，无内容的一侧只留内边距。
     *
     * @param symbolW 符号占位宽（直径）
     * @param textW   文字实测宽（0=无文字，不补最小宽）
     * @param trailingW 尾部波形宽（0=无波形）
     */
    fun capsuleWidthForLayout(
        hole: Hole?, gapPx: Float, padPx: Float, symbolW: Float, textW: Float, trailingW: Float,
    ): Float {
        val gap = gapPx.coerceAtLeast(0f)
        val pad = padPx.coerceAtLeast(0f)
        val tail = if (trailingW > 0f) gap + trailingW else 0f
        val sym = symbolW.coerceAtLeast(0f)
        val text = textW.coerceAtLeast(0f)
        if (hole == null) return pad * 2f + sym + gap + text + tail
        return when (classify(hole)) {
            // 符号在孔左、文字在孔右：左=pad+符号+gap，右=gap+文字+尾部+pad
            CutoutKind.CENTER, CutoutKind.WATERDROP ->
                pad + sym + gap + hole.width + gap + text + tail + pad
            // 内容全在孔右（孔左只留 pad+gap 包住孔）
            CutoutKind.LEFT ->
                pad + gap + hole.width + gap + sym + gap + text + tail + pad
            // 镜像：内容全在孔左，孔右只留 gap+pad
            CutoutKind.RIGHT ->
                pad + sym + gap + text + tail + gap + hole.width + gap + pad
            CutoutKind.NONE -> pad * 2f + sym + gap + text + tail
        }
    }

    /** 音乐紧凑态（左封面 + 挖孔 + 右波形）的贴合胶囊宽度：两侧各按真实内容取，不重复预留。 */
    fun compactMediaWidth(hole: Hole?, gapPx: Float, padPx: Float, symbolR: Float, waveW: Float): Float {
        val gap = gapPx.coerceAtLeast(0f)
        val pad = padPx.coerceAtLeast(0f)
        val cover = (symbolR * 2f).coerceAtLeast(0f)
        val wave = waveW.coerceAtLeast(0f)
        if (hole == null) return pad * 2f + cover + gap + wave
        return when (classify(hole)) {
            // 封面在孔左、波形在孔右，各留一个间隙
            CutoutKind.CENTER, CutoutKind.WATERDROP -> pad * 2f + cover + gap * 2f + hole.width + wave
            // 孔贴一侧：孔左只留 pad+gap，孔右依次符号/文字全区
            CutoutKind.LEFT, CutoutKind.RIGHT -> pad * 2f + hole.width + gap * 3f + cover + wave
            CutoutKind.NONE -> pad * 2f + cover + gap + wave
        }
    }

    /**
     * 胶囊左缘（屏幕 px）。挖孔是物理固定站位，胶囊绕孔定位、内容一侧延伸；
     * CENTER/WATERDROP 的左侧内容（内边距+符号）从孔左缘反向推，不再整体居中（居中会把内容少的一侧撑出空白）。
     */
    fun capsuleLeft(
        hole: Hole?, screenW: Float, capsuleW: Float, gapPx: Float, padPx: Float, symbolW: Float = 0f,
    ): Float {
        if (hole == null) return screenW / 2f - capsuleW / 2f
        return when (classify(hole)) {
            CutoutKind.LEFT -> hole.left - gapPx - padPx
            CutoutKind.RIGHT -> hole.right + gapPx + padPx - capsuleW
            else -> hole.left - gapPx - padPx - symbolW
        }
    }

    /** 胶囊顶缘：对齐挖孔垂直中心（挖孔嵌在胶囊高度中部）；水滴=顶缘贴屏幕上缘。 */
    fun capsuleTop(hole: Hole?, capsuleH: Float): Float {
        if (hole == null) return 0f
        return if (classify(hole) == CutoutKind.WATERDROP) 0f
        else (hole.centerY - capsuleH / 2f).coerceAtLeast(0f)
    }

    fun roundPunchRadius(hole: Hole, maxRadius: Float): Float =
        minOf(hole.width / 2f, hole.height / 2f, maxRadius).coerceAtLeast(0f)

    fun compactGroupLeft(anchorLeft: Float, screenWidth: Float, mainWidth: Float, accessoryWidth: Float, edge: Float): Float {
        val maxLeft = (screenWidth - mainWidth - accessoryWidth - edge).coerceAtLeast(0f)
        return (anchorLeft - accessoryWidth / 2f).coerceIn(edge.coerceAtMost(maxLeft), maxLeft)
    }

    /**
     * 胶囊内容布局：返回 [符号中心x, 文字区左, 文字区右, 波形中心x]（屏幕 px，-1=不画）。
     * 居中挖孔：符号在左半、文字在右半（挖孔两侧）；左挖孔：内容全排右侧；右挖孔镜像；
     * 水滴/无挖孔：符号左端、文字居中、波形右端（原布局）。
     */
    /**
     * 胶囊内容布局：返回 [符号中心x, 文字区左, 文字区右, 波形中心x]（屏幕 px，-1=不画）。
     * 全部按「胶囊自身矩形」推导（不取挖孔绝对坐标）：胶囊被屏幕边缘/编组钳位后，
     * 内容仍严格落在胶囊内、孔位不会被推移出内容区。
     */
    fun capsuleContent(
        capsuleLeft: Float, capsuleW: Float, hole: Hole?, gapPx: Float, padPx: Float,
        symbolR: Float, waveW: Float,
    ): FloatArray {
        val l = capsuleLeft
        val r = capsuleLeft + capsuleW
        val gap = gapPx.coerceAtLeast(0f)
        val pad = padPx.coerceAtLeast(0f)
        // 尾部占位与 capsuleWidthForLayout 严格同口径：波形才占「间隙+波形宽」，没有就不留空
        val tail = if (waveW > 0f) gap + waveW else 0f
        val textRight = r - pad - tail
        val waveCx = r - pad - waveW / 2f
        if (hole == null) {
            return floatArrayOf(l + pad + symbolR, l + pad + symbolR * 2f + gap, textRight, waveCx)
        }
        return when (classify(hole)) {
            CutoutKind.CENTER, CutoutKind.WATERDROP -> {
                // 左内边距+符号+间隙之后就是孔，孔右一个间隙起文字
                val holeLeft = l + pad + symbolR * 2f + gap
                val holeRight = holeLeft + hole.width
                val tl = holeRight + gap
                if (textRight - tl < 24f) {
                    // 右半放不下文字：降级为孔右单侧排布（同左挖孔）
                    floatArrayOf(holeRight + gap + symbolR, holeRight + gap + symbolR * 2f + gap, textRight, waveCx)
                } else {
                    floatArrayOf(l + pad + symbolR, tl, textRight, waveCx)
                }
            }
            // 孔贴左：孔左一个间隙，孔右一个间隙起符号，再一个间隙起文字
            CutoutKind.LEFT -> {
                val holeLeft = l + pad + gap
                val holeRight = holeLeft + hole.width
                floatArrayOf(
                    holeRight + gap + symbolR,
                    holeRight + gap + symbolR * 2f + gap,
                    textRight,
                    waveCx,
                )
            }
            // 镜像：符号/文字从胶囊左内边距起，文字右缘留「尾部+间隙」给孔
            CutoutKind.RIGHT -> {
                val holeRight = r - pad - gap
                val holeLeft = holeRight - hole.width
                floatArrayOf(
                    l + pad + symbolR,
                    l + pad + symbolR * 2f + gap,
                    holeLeft - gap - tail,
                    holeLeft - gap - waveW / 2f,
                )
            }
            CutoutKind.NONE -> floatArrayOf(l + pad + symbolR, l + pad + symbolR * 2f + gap, textRight, waveCx)
        }
    }

    /** 大卡顶缘：默认在挖孔下方（card_below_camera 真值）；水滴=贴顶（凹口包水滴）。 */
    fun cardTop(hole: Hole?, gapPx: Float): Float {
        if (hole == null) return 0f
        return if (classify(hole) == CutoutKind.WATERDROP) 0f else hole.bottom + gapPx
    }

    /** 内容是否与挖孔相交（文字不压挖孔校验）。 */
    fun overlapsHole(contentLeft: Float, contentRight: Float, hole: Hole?): Boolean {
        if (hole == null) return false
        return contentLeft < hole.right && contentRight > hole.left
    }

    /**
     * 水滴灵动额头凹口半宽：孔半宽 + 两侧间隙（胶囊/大卡顶缘 Path 在此区间下凹包水滴）。
     * 非水滴返回 0（不凹）。
     */
    fun notchHalfWidth(hole: Hole?, gapPx: Float): Float {
        if (hole == null || classify(hole) != CutoutKind.WATERDROP) return 0f
        return hole.width / 2f + gapPx
    }

    /**
     * 灵动额头凹口几何（纯 JVM）：返回 [凹口左, 凹口右, 槽底y]，非水滴返回 null。
     * 槽底=孔底+间隙；凹口中心钳进卡矩形（防孔偏心时凹口出界）。
     * Path 构造归渲染侧（engine 零 android.* 铁律）。
     */
    fun notchGeometry(
        left: Float, top: Float, right: Float,
        cornerR: Float, hole: Hole?, gapPx: Float,
    ): FloatArray? {
        val hw = notchHalfWidth(hole, gapPx)
        if (hw <= 0f) return null
        val minX = left + hw + cornerR
        val maxX = right - hw - cornerR
        if (minX > maxX) return null
        val cx = hole!!.centerX.coerceIn(minX, maxX)
        val depth = (hole.bottom - top + gapPx).coerceAtLeast(cornerR)
        return floatArrayOf(cx - hw, cx + hw, top + depth)
    }
}
