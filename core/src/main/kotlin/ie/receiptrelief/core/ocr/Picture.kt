package ie.receiptrelief.core.ocr

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** An RGB image as packed ints (0xRRGGBB; any alpha is ignored), free of Android types. */
class Picture(val width: Int, val height: Int, val pixels: IntArray) {

    init {
        require(pixels.size == width * height)
    }

    /** Scales by averaging the source area under each pixel, which keeps small print legible. */
    fun resized(w: Int, h: Int): Picture {
        if (w == width && h == height) return this
        val out = IntArray(w * h)
        val sx = width.toFloat() / w
        val sy = height.toFloat() / h
        for (y in 0 until h) {
            if (sx <= 1f && sy <= 1f) {
                for (x in 0 until w) out[y * w + x] = sample((x + .5f) * sx - .5f, (y + .5f) * sy - .5f)
                continue
            }
            val y0 = (y * sy).toInt()
            val y1 = min(height, max(y0 + 1, ((y + 1) * sy).roundToInt()))
            for (x in 0 until w) {
                val x0 = (x * sx).toInt()
                val x1 = min(width, max(x0 + 1, ((x + 1) * sx).roundToInt()))
                var r = 0
                var g = 0
                var b = 0
                for (yy in y0 until y1) for (xx in x0 until x1) {
                    val p = pixels[yy * width + xx]
                    r += p shr 16 and 255
                    g += p shr 8 and 255
                    b += p and 255
                }
                val n = (y1 - y0) * (x1 - x0)
                out[y * w + x] = rgb(r / n, g / n, b / n)
            }
        }
        return Picture(w, h, out)
    }

    /** Shrinks to at most [area] pixels. By area, so a long, narrow till receipt keeps its print size. */
    fun limitedTo(area: Int): Picture {
        val scale = sqrt(area.toFloat() / (width.toFloat() * height))
        return if (scale >= 1f) this else resized(max(1, (width * scale).toInt()), max(1, (height * scale).toInt()))
    }

    /** Turns the picture clockwise by [quarters] × 90°. */
    fun turned(quarters: Int): Picture = when (Math.floorMod(quarters, 4)) {
        1 -> remap(height, width) { x, y -> (height - 1 - x) * width + y }
        2 -> remap(width, height) { x, y -> (height - 1 - y) * width + (width - 1 - x) }
        3 -> remap(height, width) { x, y -> x * width + (width - 1 - y) }
        else -> this
    }

    private inline fun remap(w: Int, h: Int, from: (Int, Int) -> Int): Picture {
        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) out[y * w + x] = pixels[from(x, y)]
        return Picture(w, h, out)
    }

    /** Cuts out a tilted box and straightens it to [outW] × [outH]. */
    fun cropped(box: TextBox, outW: Int, outH: Int): Picture {
        val c = cos(box.angle)
        val s = sin(box.angle)
        val out = IntArray(outW * outH)
        for (y in 0 until outH) {
            val v = ((y + .5f) / outH - .5f) * box.height
            for (x in 0 until outW) {
                val u = ((x + .5f) / outW - .5f) * box.width
                out[y * outW + x] = sample(box.centerX + u * c - v * s, box.centerY + u * s + v * c)
            }
        }
        return Picture(outW, outH, out)
    }

    /**
     * Evens out shadows and lifts faint print: each pixel is compared with the paper around it, so
     * grey text in a dark corner comes out as dark as text in good light.
     */
    fun contrastBoosted(): Picture {
        val grey = FloatArray(pixels.size) { i ->
            val p = pixels[i]
            .299f * (p shr 16 and 255) + .587f * (p shr 8 and 255) + .114f * (p and 255)
        }
        // Paper brightness: the mean of each 16-pixel cell, smoothed and interpolated.
        val cw = (width + CELL - 1) / CELL
        val ch = (height + CELL - 1) / CELL
        var cells = FloatArray(cw * ch) { i ->
            val x0 = i % cw * CELL
            val y0 = i / cw * CELL
            var sum = 0f
            var n = 0
            for (y in y0 until min(height, y0 + CELL)) for (x in x0 until min(width, x0 + CELL)) {
                sum += grey[y * width + x]
                n++
            }
            sum / n
        }
        repeat(3) { cells = blur3(cells, cw, ch) }
        val out = IntArray(pixels.size)
        for (y in 0 until height) for (x in 0 until width) {
            val fx = ((x + .5f) / CELL - .5f).coerceIn(0f, cw - 1f)
            val fy = ((y + .5f) / CELL - .5f).coerceIn(0f, ch - 1f)
            val x0 = fx.toInt()
            val y0 = fy.toInt()
            val x1 = min(cw - 1, x0 + 1)
            val y1 = min(ch - 1, y0 + 1)
            val top = cells[y0 * cw + x0] * (1 - (fx - x0)) + cells[y0 * cw + x1] * (fx - x0)
            val low = cells[y1 * cw + x0] * (1 - (fx - x0)) + cells[y1 * cw + x1] * (fx - x0)
            val paper = max(1f, top * (1 - (fy - y0)) + low * (fy - y0))
            val v = (((grey[y * width + x] / paper - .5f) / .5f).coerceIn(0f, 1f) * 255).toInt()
            out[y * width + x] = rgb(v, v, v)
        }
        return Picture(width, height, out)
    }

    private fun blur3(a: FloatArray, w: Int, h: Int) = FloatArray(a.size) { i ->
        val x = i % w
        val y = i / w
        var sum = 0f
        var n = 0
        for (yy in max(0, y - 1)..min(h - 1, y + 1)) for (xx in max(0, x - 1)..min(w - 1, x + 1)) {
            sum += a[yy * w + xx]
            n++
        }
        sum / n
    }

    private fun sample(fx: Float, fy: Float): Int {
        val x = fx.coerceIn(0f, width - 1f)
        val y = fy.coerceIn(0f, height - 1f)
        val x0 = x.toInt()
        val y0 = y.toInt()
        val x1 = min(width - 1, x0 + 1)
        val y1 = min(height - 1, y0 + 1)
        val a = pixels[y0 * width + x0]
        val b = pixels[y0 * width + x1]
        val c = pixels[y1 * width + x0]
        val d = pixels[y1 * width + x1]
        val dx = x - x0
        val dy = y - y0
        fun mix(shift: Int): Int {
            val top = (a shr shift and 255) * (1 - dx) + (b shr shift and 255) * dx
            val low = (c shr shift and 255) * (1 - dx) + (d shr shift and 255) * dx
            return (top * (1 - dy) + low * dy).roundToInt()
        }
        return rgb(mix(16), mix(8), mix(0))
    }

    private companion object {
        const val CELL = 16
        fun rgb(r: Int, g: Int, b: Int) = (r shl 16) or (g shl 8) or b
    }
}

/** A box around one piece of text; [width] runs along the text, [angle] is clockwise in radians. */
data class TextBox(val centerX: Float, val centerY: Float, val width: Float, val height: Float, val angle: Float)
