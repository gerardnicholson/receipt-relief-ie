package ie.receiptrelief.core.ocr

import ie.receiptrelief.core.OcrLine
import ie.receiptrelief.core.RowBuilder

/**
 * What was read off one page. [quarterTurns] is how far clockwise the photo must be turned to stand
 * upright. [boostedText] is a second reading with shadows removed and faint print darkened.
 */
data class PageText(val quarterTurns: Int, val text: String, val boostedText: String)

/** Reads a photo of a receipt whichever way up it was taken. */
class PageReader(private val ocr: PaddleOcr) {

    fun read(photo: Picture): PageText {
        val page = photo.limitedTo(PAGE_PIXELS)
        val turns = turnsToUpright(page)
        val upright = page.turned(turns)
        return PageText(turns, textOf(upright), textOf(upright.limitedTo(BOOSTED_PIXELS).contrastBoosted()))
    }

    /**
     * Phones held flat over a table often record the wrong rotation, so the text itself decides.
     * Sideways text shows up as tall boxes; which way round it is, by which reading makes sense.
     */
    private fun turnsToUpright(page: Picture): Int {
        val boxes = ocr.findBoxes(page)
        if (boxes.isEmpty()) return 0
        // Weigh by length: a box around a single digit says nothing about direction.
        val across = boxes.filter { it.width > 2 * it.height }.sumOf { it.width.toDouble() }
        val down = boxes.filter { it.height > 2 * it.width }.sumOf { it.height.toDouble() }
        val first = if (down > across) 1 else 0
        return listOf(first, first + 2).maxBy { turns -> legibility(page.turned(turns), turns, boxes, page) }
    }

    private fun legibility(turned: Picture, turns: Int, boxes: List<TextBox>, page: Picture): Float {
        val sample = boxes.sortedByDescending { maxOf(it.width, it.height) }.take(SAMPLE)
        val read = sample.map { ocr.readBox(turned, it.turned(turns, page)) }
        val letters = read.sumOf { it.text.length }
        return if (letters == 0) 0f else read.map { it.confidence * it.text.length }.sum() / letters
    }

    private fun TextBox.turned(turns: Int, page: Picture): TextBox = when (Math.floorMod(turns, 4)) {
        1 -> TextBox(page.height - centerY, centerX, height, width, angle)
        2 -> copy(centerX = page.width - centerX, centerY = page.height - centerY)
        3 -> TextBox(centerY, page.width - centerX, height, width, angle)
        else -> this
    }

    private fun textOf(page: Picture): String = RowBuilder.toText(
        ocr.findBoxes(page).map { ocr.readBox(page, it) }
            .filter { it.confidence >= MIN_CONFIDENCE && it.text.isNotBlank() }
            .map { OcrLine(it.text, it.box.centerX, it.box.centerY, it.box.width, it.box.height, it.box.angle) },
    )

    private companion object {
        /** About 2000 × 1500: larger pages need a lot of memory and aren't read any better. */
        const val PAGE_PIXELS = 3_000_000
        const val BOOSTED_PIXELS = 1_700_000
        const val SAMPLE = 8
        const val MIN_CONFIDENCE = 0.5f
    }
}
