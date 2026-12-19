package com.coloros16.liquidglass.engine

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.Base64
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

object AodSketch {
    const val SIDE = 1024
    const val MAX_STROKES = 128
    const val MAX_POINTS = 4096
    private const val PREFIX = "s1."
    private const val MAX_LENGTH = 24000
    val colors = listOf(0xFFFAFAFA, 0xFF7CF0D3, 0xFF8ABCFF, 0xFFC8A1FF, 0xFFFF95AC, 0xFFFFD374).map { it.toInt() }
    val widths = listOf(8, 16, 30)

    data class Dot(val x: Int, val y: Int)
    data class Stroke(val color: Int, val width: Int, val points: List<Dot>)

    @Volatile var active: List<HandPaintSilk>? = null
        private set

    var applied: String = ""
        set(value) {
            if (field == value) return
            active = decode(value).takeIf { it.isNotEmpty() }?.let(::silks)
            field = value
        }

    fun shade(aodAlpha: Float): Int = (aodAlpha.coerceIn(0f, 1f) * 255f).roundToInt()

    fun encode(strokes: List<Stroke>): String {
        require(strokes.size in 1..MAX_STROKES)
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            var left = MAX_POINTS
            strokes.forEach { line ->
                require(line.points.size in 1..left && line.color in colors.indices && line.width in widths.indices)
                left -= line.points.size
                out.writeByte(line.color)
                out.writeByte(line.width)
                out.writeShort(line.points.size)
                line.points.forEach {
                    require(it.x in 0..SIDE && it.y in 0..SIDE)
                    out.writeShort(it.x)
                    out.writeShort(it.y)
                }
            }
        }
        return PREFIX + Base64.getEncoder().encodeToString(bytes.toByteArray())
    }

    fun decode(value: String): List<Stroke> {
        if (!value.startsWith(PREFIX) || value.length > MAX_LENGTH) return emptyList()
        return runCatching {
            val bytes = Base64.getDecoder().decode(value.substring(PREFIX.length))
            DataInputStream(bytes.inputStream()).use { input ->
                var left = MAX_POINTS
                buildList<Stroke> {
                    while (input.available() > 0) {
                        val color = input.readUnsignedByte()
                        val width = input.readUnsignedByte()
                        val count = input.readUnsignedShort()
                        require(size < MAX_STROKES && count in 1..left)
                        require(color in colors.indices && width in widths.indices)
                        left -= count
                        add(Stroke(color, width, List(count) {
                            val x = input.readUnsignedShort()
                            val y = input.readUnsignedShort()
                            require(x <= SIDE && y <= SIDE)
                            Dot(x, y)
                        }))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    // 单点在描边路径中没有长度，补一段极短的圆头线。
    fun silks(lines: List<Stroke>): List<HandPaintSilk> {
        val stride = maxOf(3, (lines.sumOf { it.points.size } + 119) / 120)
        return lines.mapIndexed { index, line ->
            val rgb = colors[line.color]
            val samples = line.points.map {
                HandPaintPoint(it.x.toFloat(), it.y.toFloat(), (rgb shr 16 and 255) / 255f,
                    (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f, 1f)
            }
            val points = if (samples.size == 1) {
                val first = samples.first()
                samples + first.copy(x = first.x + if (first.x < SIDE) .5f else -.5f)
            } else samples
            HandPaintSilk(index, true, false, 1, 1, widths[line.width].toFloat(),
                SIDE / 2f, SIDE / 2f, points, (points.size / stride).coerceAtLeast(1))
        }
    }

    // 没有设备预设时生成一笔连续的花形线条。
    val sample by lazy {
        silks(listOf(Stroke(1, 1, List(361) { i ->
            val theta = i * Math.PI / 180
            val radius = 260 + 164 * cos(6 * theta)
            Dot((512 + radius * sin(theta)).roundToInt(), (512 - radius * cos(theta)).roundToInt())
        })))
    }
}
