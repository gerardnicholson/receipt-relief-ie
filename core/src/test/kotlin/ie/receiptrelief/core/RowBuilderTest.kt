package ie.receiptrelief.core

import java.time.LocalDate
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals

class RowBuilderTest {
    /** A receipt as OCR returns it: the whole left column first, then the whole right column. */
    private fun receipt(degrees: Double = 0.0): List<OcrLine> {
        val a = Math.toRadians(degrees).toFloat()
        fun at(text: String, left: Float, y: Float, height: Float = 30f): OcrLine {
            val w = text.length * 16f
            val x = left + w / 2
            return OcrLine(text, x * cos(a) - y * sin(a), x * sin(a) + y * cos(a), w, height, a)
        }
        return listOf(
            at("Hickey's Pharmacy", 300f, 50f), at("Date", 40f, 100f), at("Prescription", 40f, 140f), at("Sun cream", 40f, 180f),
            at("Subtotal", 40f, 220f), at("TOTAL", 40f, 262f, 44f), at("Cash", 40f, 310f), at("Change", 40f, 350f),
            at("14/03/26 10:42", 700f, 101f), at("12.50", 850f, 141f), at("23.99", 850f, 181f),
            at("36.49", 850f, 221f), at("36.49", 850f, 265f), at("50.00", 850f, 311f), at("13.51", 850f, 351f),
        )
    }

    @Test
    fun joinsColumnsIntoRows() {
        val rows = RowBuilder.toText(receipt()).lines()
        assertEquals("Hickey's Pharmacy", rows[0])
        assertEquals("Date  14/03/26 10:42", rows[1])
        assertEquals("TOTAL  36.49", rows[5])
        assertEquals(8, rows.size)
    }

    @Test
    fun readsTiltedAndSidewaysReceipts() {
        listOf(0.0, 3.0, -3.0, 8.0, 90.0, -90.0, 180.0).forEach { degrees ->
            val r = ReceiptParser.parse(RowBuilder.toText(receipt(degrees)), LocalDate.of(2026, 12, 16))
            assertEquals(3649L, r.amountCents, "$degrees°")
            assertEquals(LocalDate.of(2026, 3, 14), r.date, "$degrees°")
        }
    }

    @Test
    fun emptyInput() = assertEquals("", RowBuilder.toText(emptyList()))
}
