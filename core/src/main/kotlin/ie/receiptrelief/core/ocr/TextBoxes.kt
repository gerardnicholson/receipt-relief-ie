package ie.receiptrelief.core.ocr

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Turns the detector's "is this text?" map into tilted boxes (PaddleOCR's DB post-processing). */
internal object TextBoxes {
    private const val PIXEL_THRESHOLD = 0.3f
    private const val BOX_THRESHOLD = 0.5f
    private const val GROW = 1.6f
    private const val MIN_SIDE = 3f

    /** Boxes in the coordinates of [map], which is [w] × [h] probabilities. */
    fun find(map: FloatArray, w: Int, h: Int): List<TextBox> {
        // Thicken by one pixel up and left so broken letters join, as PaddleOCR does.
        val on = BooleanArray(w * h) { i ->
            val x = i % w
            map[i] > PIXEL_THRESHOLD || (x > 0 && map[i - 1] > PIXEL_THRESHOLD) ||
                (i >= w && map[i - w] > PIXEL_THRESHOLD) || (x > 0 && i >= w && map[i - w - 1] > PIXEL_THRESHOLD)
        }
        val boxes = mutableListOf<TextBox>()
        val stack = IntArray(w * h)
        for (start in on.indices) {
            if (!on[start]) continue
            // Collect one blob, keeping only the two ends of each row: enough for its outline.
            val left = HashMap<Int, Int>()
            val right = HashMap<Int, Int>()
            var n = 0
            stack[n++] = start
            on[start] = false
            while (n > 0) {
                val i = stack[--n]
                val x = i % w
                val y = i / w
                left[y] = min(left[y] ?: x, x)
                right[y] = max(right[y] ?: x, x)
                for (yy in max(0, y - 1)..min(h - 1, y + 1)) for (xx in max(0, x - 1)..min(w - 1, x + 1)) {
                    val j = yy * w + xx
                    if (on[j]) {
                        on[j] = false
                        stack[n++] = j
                    }
                }
            }
            val outline = left.map { (y, x) -> x to y } + right.map { (y, x) -> x to y }
            val box = smallestBox(hull(outline)) ?: continue
            if (min(box.width, box.height) < MIN_SIDE || meanInside(map, w, h, box) < BOX_THRESHOLD) continue
            // The map covers only the core of each line; grow the box to take in whole letters.
            val grow = box.width * box.height * GROW / (2 * (box.width + box.height))
            boxes += box.copy(width = box.width + 2 * grow, height = box.height + 2 * grow)
        }
        return boxes
    }

    private fun hull(points: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
        val p = points.distinct().sortedWith(compareBy({ it.first }, { it.second }))
        if (p.size < 3) return p
        fun half(q: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
            val out = ArrayList<Pair<Int, Int>>()
            for (c in q) {
                while (out.size >= 2) {
                    val (a, b) = out[out.size - 2] to out[out.size - 1]
                    val turn = (b.first - a.first) * (c.second - a.second) - (b.second - a.second) * (c.first - a.first)
                    if (turn > 0) break
                    out.removeAt(out.size - 1)
                }
                out += c
            }
            return out.dropLast(1)
        }
        return half(p) + half(p.reversed())
    }

    /** The smallest rectangle around [hull], turned so its width runs within 45° of horizontal. */
    private fun smallestBox(hull: List<Pair<Int, Int>>): TextBox? {
        if (hull.size < 3) return null
        var best: TextBox? = null
        for (i in hull.indices) {
            val (ax, ay) = hull[i]
            val (bx, by) = hull[(i + 1) % hull.size]
            var angle = atan2((by - ay).toFloat(), (bx - ax).toFloat())
            val quarter = (PI / 2).toFloat()
            while (angle > quarter / 2) angle -= quarter
            while (angle <= -quarter / 2) angle += quarter
            val c = cos(angle)
            val s = sin(angle)
            val us = hull.map { (x, y) -> x * c + y * s }
            val vs = hull.map { (x, y) -> -x * s + y * c }
            val w = us.max() - us.min()
            val h = vs.max() - vs.min()
            if (best == null || w * h < best.width * best.height) {
                val u = (us.max() + us.min()) / 2
                val v = (vs.max() + vs.min()) / 2
                best = TextBox(u * c - v * s, u * s + v * c, w, h, angle)
            }
        }
        return best
    }

    private fun meanInside(map: FloatArray, w: Int, h: Int, b: TextBox): Float {
        val reach = hypot(b.width, b.height) / 2
        val c = cos(b.angle)
        val s = sin(b.angle)
        var sum = 0f
        var n = 0
        for (y in max(0, (b.centerY - reach).toInt())..min(h - 1, ceil(b.centerY + reach).toInt())) {
            for (x in max(0, (b.centerX - reach).toInt())..min(w - 1, ceil(b.centerX + reach).toInt())) {
                val dx = x - b.centerX
                val dy = y - b.centerY
                if (abs(dx * c + dy * s) > b.width / 2 || abs(-dx * s + dy * c) > b.height / 2) continue
                sum += map[y * w + x]
                n++
            }
        }
        return if (n == 0) 0f else sum / n
    }
}
