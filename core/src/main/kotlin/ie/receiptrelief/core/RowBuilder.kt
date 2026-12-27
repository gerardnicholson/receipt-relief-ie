package ie.receiptrelief.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * One run of text found by OCR, in image pixels. [width] is measured along the text and [height]
 * across it; [angle] is the direction the text runs in, in radians clockwise from horizontal.
 */
data class OcrLine(
    val text: String,
    val centerX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float,
    val angle: Float = 0f,
)

/**
 * Puts OCR text back into the rows printed on the paper.
 *
 * Text recognizers group text into blocks, so a receipt with descriptions on the left and prices on
 * the right comes back as all the descriptions followed by all the prices. "TOTAL" and its figure
 * are then nowhere near each other. This joins pieces that sit side by side into one line of text.
 */
object RowBuilder {

    private class Piece(val text: String, val x: Float, val y: Float, val w: Float, val h: Float) {
        val left get() = x - w / 2
        val right get() = x + w / 2
    }

    fun toText(lines: List<OcrLine>): String {
        val usable = lines.filter { it.text.isNotBlank() && it.height > 0 }
        if (usable.isEmpty()) return ""

        // Straighten the page first: at a 2° tilt the two ends of a wide row are a line apart.
        // Long lines give the most reliable angle, so take the median of those.
        val angles = usable.sortedByDescending { it.width }.take(maxOf(1, usable.size / 2)).map { it.angle }.sorted()
        val tilt = angles[angles.size / 2]
        val c = cos(-tilt)
        val s = sin(-tilt)
        val pieces = usable.map {
            Piece(it.text.trim(), it.centerX * c - it.centerY * s, it.centerX * s + it.centerY * c, it.width, it.height)
        }.sortedBy { it.y }

        val rows = mutableListOf<MutableList<Piece>>()
        for (p in pieces) {
            val row = rows.takeLast(6)
                .mapNotNull { r -> distance(r, p)?.let { r to it } }
                .minByOrNull { it.second }?.first
            if (row != null) row += p else rows += mutableListOf(p)
        }
        return rows.sortedBy { r -> r.map { it.y }.average() }
            .joinToString("\n") { r -> r.sortedBy { it.x }.joinToString("  ") { it.text } }
    }

    /** How far [p] is from sitting on [row], or null if it belongs on a different row. */
    private fun distance(row: List<Piece>, p: Piece): Float? {
        val overlaps = row.any { minOf(it.right, p.right) - maxOf(it.left, p.left) > 0.2f * minOf(it.w, p.w) }
        if (overlaps) return null
        // Paper curls, so compare with the closest neighbour rather than the whole row.
        val near = row.minBy { maxOf(it.left - p.right, p.left - it.right) }
        val gap = abs(near.y - p.y)
        return gap.takeIf { it <= 0.55f * (near.h + p.h) / 2 }
    }
}
