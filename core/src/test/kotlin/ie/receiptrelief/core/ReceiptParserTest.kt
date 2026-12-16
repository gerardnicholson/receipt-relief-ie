package ie.receiptrelief.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReceiptParserTest {
    private val today = LocalDate.of(2026, 12, 16)

    @Test
    fun pharmacyReceipt() {
        val text = """
            Hickey's Pharmacy
            Grafton Street, Dublin 2
            Tel 01 679 0467
            Date: 14/03/2026 10:42
            Prescription item        12.50
            Paracetamol 24            3.99
            Subtotal                 16.49
            VAT 0.00
            TOTAL               €16.49
            Card                 16.49
        """.trimIndent()
        val r = ReceiptParser.parse(text, today)
        assertEquals("Hickey's Pharmacy", r.provider)
        assertEquals(LocalDate.of(2026, 3, 14), r.date)
        assertEquals(1649L, r.amountCents)
        assertEquals(Relief.HEALTH, r.relief)
    }

    @Test
    fun consultantInvoiceWithTotalOnNextLine() {
        val text = """
            INVOICE
            Dr Aoife Byrne, Consultant Dermatologist
            12 March 2025
            Consultation
            Amount paid
            €200.00
        """.trimIndent()
        val r = ReceiptParser.parse(text, today)
        assertEquals("Dr Aoife Byrne, Consultant Dermatologist", r.provider)
        assertEquals(LocalDate.of(2025, 3, 12), r.date)
        assertEquals(20000L, r.amountCents)
        assertEquals(Relief.HEALTH, r.relief)
    }

    @Test
    fun med2IsDental() {
        val text = "Form MED 2\nDentist: Smile Dental\nRoot canal treatment\nTotal 1,250.00\n05-09-24"
        val r = ReceiptParser.parse(text, today)
        assertTrue(r.isMed2)
        assertEquals(Relief.DENTAL_NON_ROUTINE, r.relief)
        assertEquals(125000L, r.amountCents)
        assertEquals(LocalDate.of(2024, 9, 5), r.date)
    }

    @Test
    fun rentAndUtilities() {
        assertEquals(Relief.RENT, ReceiptParser.findRelief(" monthly rent payment rtb reg 12345 "))
        assertEquals(Relief.REMOTE_WORKING, ReceiptParser.findRelief(" electric ireland bill 2026 "))
        assertEquals(Relief.TUITION, ReceiptParser.findRelief(" trinity college dublin fees "))
        assertEquals(Relief.OTHER, ReceiptParser.findRelief(" tesco groceries "))
    }

    @Test
    fun futureDatesIgnored() {
        val text = "Valid until 01/01/2030\nIssued 02/02/2026\nTotal 10.00"
        assertEquals(LocalDate.of(2026, 2, 2), ReceiptParser.parse(text, today).date)
    }

    @Test
    fun exportName() {
        assertEquals(
            "2026-03-14_Hickey_s_Pharmacy_EUR16-49",
            ReceiptParser.exportName(LocalDate.of(2026, 3, 14), "Hickey's Pharmacy", 1649),
        )
    }
}
