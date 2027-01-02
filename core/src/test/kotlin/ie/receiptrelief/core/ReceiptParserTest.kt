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

    private fun amount(vararg lines: String) = ReceiptParser.findAmount(lines.toList())
    private fun date(text: String) = ReceiptParser.findDate(text, today)

    @Test
    fun totalIsNotConfusedWithOtherFigures() {
        assertEquals(4520L, amount("TOTAL 45.20", "CASH 50.00", "CHANGE 4.80"))
        assertEquals(4520L, amount("BALANCE DUE 45.20", "CASH 50.00", "CHANGE DUE 4.80"))
        assertEquals(4500L, amount("Total (incl. VAT) 45.00", "VAT 23% 8.41"))
        assertEquals(4500L, amount("Total ex VAT 36.59", "Total VAT 8.41", "Total 45.00"))
        assertEquals(4500L, amount("TOTAL 45.00 VAT 8.41", "Year to date total 310.00"))
        assertEquals(12000L, amount("Total 200.00", "Insurer 80.00", "Amount paid 120.00"))
        assertEquals(2200L, amount("SUBTOTAL 27.00", "TOTAL SAVINGS -5.00", "TOTAL 22.00"))
        assertEquals(20000L, amount("Consultation 1 200.00"))
        assertEquals(1649L, amount("Items 12.50 3.99", "VISA DEBIT 16.49"))
    }

    @Test
    fun totalSurvivesOcrSlips() {
        assertEquals(1649L, amount("T0TAL 16 .49"))
        assertEquals(1649L, amount("TOTAL € 16. 49"))
        assertEquals(1500L, amount("TOTAL 15.OO"))
        assertEquals(1649L, amount("TOTAL 16,49"))
        assertEquals(125000L, amount("TOTAL €1,250.00"))
    }

    @Test
    fun wholeEuroAmounts() {
        assertEquals(6000L, amount("GP visit", "Fee €60"))
        assertEquals(125000L, amount("Total: €1,250"))
        assertEquals(6000L, amount("Received with thanks", "Total paid 60"))
        assertEquals(null, amount("Total items 3"))
    }

    @Test
    fun datesAreNotMoney() {
        assertEquals(500L, amount("14.03.26", "Item 5.00"))
        assertEquals(null, amount("Date 14.03.2026"))
    }

    @Test
    fun dateFormats() {
        val expected = LocalDate.of(2026, 3, 14)
        listOf(
            "14/03/2026", "14/3/26", "14-03-26 10:42", "14.03.2026", "14 / 03 / 2026", "14 03 2026", "14/03/202610:42", "14/03/2610:42",
            "14/O3/2O26", "14 Mar 26", "14-MAR-2026", "14MAR26", "14th March, 2026", "Sat 14 Mar 2026", "14th of March 2026",
            "March 14, 2026", "2026-03-14", "2026-03-14T10:42", "2026/03/14", "14 Mar '26",
        ).forEach { assertEquals(expected, date(it), it) }
    }

    @Test
    fun octoberReadWithAZero() {
        assertEquals(LocalDate.of(2026, 10, 9), date("09-0ct-2026"))
        assertEquals(LocalDate.of(2026, 10, 10), date("10 0ctober 2026"))
    }

    @Test
    fun picksTheDateOfPurchase() {
        val expected = LocalDate.of(2026, 3, 14)
        assertEquals(expected, date("Date: 14/03/2026\nPrinted 02/05/2026"))
        assertEquals(expected, date("DOB 05/06/2019\n14/03/2026"))
        assertEquals(expected, date("DOB 05/06/2019  Date 14/03/2026"))
        assertEquals(expected, date("14/03/2026 10:42\nReturn before 11/04/2026"))
        assertEquals(expected, date("Date\n14/03/2026\nRegistered 01/09/2026"))
        assertEquals(null, date("Date of birth 05/06/2019"))
        assertEquals(null, date("Tel 01 679 0467\nOpen 09:00 to 18:30"))
        assertEquals(null, date("Mon 5 May 18:30"))
    }

    @Test
    fun claimForm() {
        val text = """
            PRESCRIPTION CLAIM  FORM  FORM NO.  A/00001
            DAY  MONTH  YEAR
            PRIVATE SCRIPTS (0)  DATE DISPENSED  14052026
            PATIENT NAME  Example Person  PRESCRIBER NAME  Dr Ann Sample
            PARACETAMOL 500MG TABS  12345  E9.35
            VITAMIN D TABS  67890  E5.00
            FOURTFFN FUrOs AND 35c  E14.35
            TOTAL PAID BY/OR ON BEHALF OF PATIENT
            Complete the following only  Sampletown Pharmacy Ltd  21000
            Claimant Signature
        """.trimIndent()
        val r = ReceiptParser.parse(text, LocalDate.of(2026, 12, 31))
        assertEquals(LocalDate.of(2026, 5, 14), r.date)
        assertEquals(1435L, r.amountCents)
        assertEquals("Sampletown Pharmacy Ltd", r.provider)
        assertEquals(Relief.HEALTH, r.relief)
    }

    @Test
    fun amountsInWords() {
        assertEquals(1208L, amount("TOTAL PAID BY/OR ON BEHALF OF PATIENT  TWELVE Euros AND 8c"))
        assertEquals(1435L, amount("FOURTEEN Euros AND 35c  614.35")) // € misread as 6
        assertEquals(12500L, amount("One hundred and twenty-five euro"))
        assertEquals(null, amount("Prices in euros"))
    }

    @Test
    fun handwrittenAmountReadAsLetters() {
        assertEquals(5000L, amount("The sum of  Eso"))
        assertEquals(null, amount("Esso", "Eso"))
    }

    @Test
    fun stampedAndBoxedDates() {
        assertEquals(LocalDate.of(2026, 4, 23), date("2 3 APR 2026"))
        assertEquals(LocalDate.of(2026, 4, 23), date("DATE DISPENSED  2 3 0 4 2 0 2 6"))
        assertEquals(null, date("Ref 14052026"))
    }

    @Test
    fun shortNamesOnlyMatchWholeWords() {
        assertEquals(Relief.OTHER, ReceiptParser.findRelief(" signature "))
        assertEquals(Relief.TUITION, ReceiptParser.findRelief(" atu sligo "))
    }

    @Test
    fun secondReadingFillsGaps() {
        val r = ReceiptParser.parseAll(listOf("Example Pharmacy\n14/03/2026", "Example Pharmacy\nTotal 12.00\n15/03/2026"), today)
        assertEquals(LocalDate.of(2026, 3, 14), r.date)
        assertEquals(1200L, r.amountCents)
    }

    @Test
    fun bestLabelledAmountWinsAcrossReadings() {
        // On a bent page the first reading put each figure one row too low.
        val slipped = "Consultant fees  1,850.00\n250.00\nPatient excess paid by card  0.00\nBalance outstanding"
        val right = "Consultant fees  1,850.00\nPatient excess paid by card  250.00\nBalance outstanding  0.00"
        assertEquals(25000L, ReceiptParser.parseAll(listOf(slipped, right), today).amountCents)
    }
}
