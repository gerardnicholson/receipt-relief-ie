package ie.receiptrelief.app.export

import ie.receiptrelief.app.data.taxYear
import ie.receiptrelief.app.data.toExpense
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import ie.receiptrelief.app.data.ReceiptEntity
import ie.receiptrelief.app.data.ReceiptRepository
import ie.receiptrelief.core.Deadlines
import ie.receiptrelief.core.ReceiptParser
import ie.receiptrelief.core.ReliefCalculator
import ie.receiptrelief.core.TaxProfile
import ie.receiptrelief.core.formatEuro
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Builds one ZIP per tax year: every receipt image (JPEG under 2 MB, named by date, provider and
 * amount, in a folder per relief), a CSV of all items, and a one-page PDF summary. The images are
 * ready to upload into Revenue's Receipts Tracker.
 */
class Exporter(private val repo: ReceiptRepository) {

    suspend fun exportYear(year: Int, all: List<ReceiptEntity>, profile: TaxProfile, out: OutputStream): Int {
        val items = all.filter { it.taxYear == year && !it.isHealthRecord }
        val records = all.filter { it.taxYear == year && it.isHealthRecord }
        ZipOutputStream(out).use { zip ->
            val used = mutableSetOf<String>()
            for (r in items + records) {
                val folder = if (r.isHealthRecord) "Health records" else r.relief.label.replace("/", "-")
                val base = ReceiptParser.exportName(r.date, r.provider, r.amountCents)
                r.imageFiles.forEachIndexed { i, file ->
                    val bytes = repo.loadJpeg(file) ?: return@forEachIndexed
                    var name = "$folder/${base}_${i + 1}.jpg"
                    var n = 2
                    while (!used.add(name)) name = "$folder/${base}_${i + 1}_${n++}.jpg"
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
            zip.putNextEntry(ZipEntry("receipts_$year.csv"))
            zip.write(csv(items).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("summary_$year.pdf"))
            zip.write(summaryPdf(year, items, profile))
            zip.closeEntry()
        }
        return items.size + records.size
    }

    private fun csv(items: List<ReceiptEntity>): String {
        fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        val sb = StringBuilder("﻿Date,Provider,Relief,Amount (EUR),Reimbursed by insurer (EUR),Net (EUR),Paid by,For,Notes\n")
        for (r in items.sortedBy { it.date }) {
            sb.append(listOf(
                r.date.toString(), q(r.provider), q(r.relief.label),
                cents(r.amountCents), cents(r.reimbursedCents), cents(r.toExpense().netCents),
                r.paidBy.label, r.forWhom.label, q(r.notes),
            ).joinToString(",")).append('\n')
        }
        return sb.toString()
    }

    private fun cents(c: Long) = "%d.%02d".format(c / 100, c % 100)

    private fun summaryPdf(year: Int, items: List<ReceiptEntity>, profile: TaxProfile): ByteArray {
        val totals = ReliefCalculator.totalsFor(year, items.map { it.toExpense() }, profile)
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create()) // A4
        val c = page.canvas
        val title = Paint().apply { textSize = 20f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true }
        val body = Paint().apply { textSize = 12f; isAntiAlias = true }
        val small = Paint().apply { textSize = 9.5f; isAntiAlias = true; color = 0xFF555555.toInt() }
        var y = 60f
        c.drawText("Tax relief summary $year", 48f, y, title); y += 22f
        c.drawText("Claim deadline: 31 December ${Deadlines.claimDeadline(year).year}. ${items.size} receipts.", 48f, y, body); y += 32f
        for (t in totals) {
            c.drawText(t.relief.label, 48f, y, body.apply { typeface = Typeface.DEFAULT_BOLD })
            body.typeface = Typeface.DEFAULT
            c.drawText("Spent ${formatEuro(t.spentCents)}", 300f, y, body)
            c.drawText("Est. refund ${formatEuro(t.estimatedRefundCents)}", 420f, y, body); y += 16f
            c.drawText(t.note, 48f, y, small); y += 24f
            if (y > 780f) break
        }
        val total = totals.sumOf { it.estimatedRefundCents }
        y += 8f
        c.drawText("Estimated total refund: ${formatEuro(total)}", 48f, y, body.apply { typeface = Typeface.DEFAULT_BOLD })
        y += 28f
        c.drawText("Estimate only. Revenue limits any refund to the income tax you paid that year.", 48f, y, small); y += 13f
        c.drawText("Keep receipts for six years, or upload them to the Receipts Tracker in Revenue myAccount.", 48f, y, small)
        doc.finishPage(page)
        return ByteArrayOutputStream().use { doc.writeTo(it); doc.close(); it.toByteArray() }
    }
}
