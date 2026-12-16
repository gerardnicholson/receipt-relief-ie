package ie.receiptrelief.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the app could read off a receipt. Every field may be missing; the person confirms. */
data class ParsedReceipt(
    val provider: String?,
    val date: LocalDate?,
    val amountCents: Long?,
    val relief: Relief,
    val isMed2: Boolean,
)

/**
 * Rule-based reader for the text that on-device OCR returns. Works on every phone, fully offline.
 */
object ReceiptParser {

    private val amountRegex = Regex("""(?<![\d.,])(?:€|EUR|eur)?\s?(\d{1,3}(?:[,\s]\d{3})*|\d+)[.,](\d{2})(?![\d])""")

    private val totalWords = listOf(
        "amount paid", "total paid", "total due", "amount due", "balance due", "grand total",
        "total", "to pay", "paid", "amount", "fee", "charge",
    )
    private val notTotalWords = listOf("subtotal", "sub total", "sub-total", "vat", "change", "tendered", "discount", "saving")

    private val monthNames = mapOf(
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6,
        "jul" to 7, "aug" to 8, "sep" to 9, "sept" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
    )
    private val numericDate = Regex("""\b(\d{1,2})[/.\-](\d{1,2})[/.\-](\d{4}|\d{2})\b""")
    private val isoDate = Regex("""\b(\d{4})-(\d{2})-(\d{2})\b""")
    private val textDate = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\s+([A-Za-z]{3,9})\.?,?\s+(\d{4})\b""")

    /** Keyword → relief, checked in order; first match wins. Lower-case. */
    private val categoryRules: List<Pair<Relief, List<String>>> = listOf(
        Relief.DENTAL_NON_ROUTINE to listOf("med 2", "med2", "non-routine dental", "root canal", "crown", "orthodont", "braces", "implant", "bridgework", "periodontal"),
        Relief.NURSING_HOME to listOf("nursing home", "nursing care", "care home"),
        Relief.RENT to listOf("rent ", "rent:", "rental", "rtb", "residential tenancies", "landlord", "letting agent", "tenancy"),
        Relief.TUITION to listOf("tuition", "student contribution", "university", "college", "institute of technology", "tu dublin", "ucd", "trinity college", "dcu", "nui galway", "university of galway", "ucc", "maynooth", "atu", "setu", "mtu"),
        Relief.REMOTE_WORKING to listOf("electric ireland", "bord gáis", "bord gais", "energia", "sse airtricity", "flogas", "pinergy", "panda power", "esb", "kwh", "broadband", "eir ", "virgin media", "vodafone broadband", "sky broadband", "pure telecom", "electricity", "gas bill", "heating oil"),
        Relief.HEALTH to listOf(
            "pharmacy", "chemist", "prescription", " rx ", "medical", "clinic", "hospital", "gp ", "general practice",
            "doctor", "dr ", "dr.", "consultant", "physio", "physiotherapy", "chiropod", "podiat", "psycholog", "counsell",
            "radiology", "scan", "x-ray", "mri", "laboratory", "blood test", "speech therap", "occupational therap",
            "optometrist", "ophthalm", "health", "surgery", "boots", "life pharmacy", "hickey", "mccabes", "allcare",
        ),
    )

    fun parse(text: String, today: LocalDate = LocalDate.now()): ParsedReceipt {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val lower = " " + text.lowercase(Locale.ROOT).replace('\n', ' ') + " "
        val isMed2 = Regex("""\bmed\s?2\b""").containsMatchIn(lower)
        return ParsedReceipt(
            provider = findProvider(lines),
            date = findDate(text, today),
            amountCents = findAmount(lines),
            relief = if (isMed2) Relief.DENTAL_NON_ROUTINE else findRelief(lower),
            isMed2 = isMed2,
        )
    }

    fun findRelief(lowerText: String): Relief =
        categoryRules.firstOrNull { (_, words) -> words.any { lowerText.contains(it) } }?.first ?: Relief.OTHER

    fun findAmount(lines: List<String>): Long? {
        data class Hit(val cents: Long, val score: Int)
        val hits = mutableListOf<Hit>()
        lines.forEachIndexed { i, line ->
            val l = line.lowercase(Locale.ROOT)
            val amounts = amountRegex.findAll(line).mapNotNull { toCents(it) }.toList()
            if (amounts.isEmpty()) return@forEachIndexed
            var score = 0
            val totalIdx = totalWords.indexOfFirst { l.contains(it) }
            if (totalIdx >= 0) score += 100 - totalIdx * 5
            if (notTotalWords.any { l.contains(it) }) score -= 150
            if (line.contains('€') || l.contains("eur")) score += 5
            // A "Total" label on its own line, with the figure on the next line.
            if (i > 0 && totalWords.take(8).any { lines[i - 1].lowercase(Locale.ROOT).trim().endsWith(it) } &&
                amountRegex.find(lines[i - 1]) == null
            ) score += 80
            amounts.forEach { hits += Hit(it, score) }
        }
        if (hits.isEmpty()) return null
        val best = hits.maxOf { it.score }
        return hits.filter { it.score == best }.maxOf { it.cents }
    }

    private fun toCents(m: MatchResult): Long? {
        val whole = m.groupValues[1].replace(",", "").replace(" ", "")
        val cents = m.groupValues[2]
        val v = (whole.toLongOrNull() ?: return null) * 100 + cents.toLong()
        return if (v in 1..10_000_000_00) v else null
    }

    fun findDate(text: String, today: LocalDate): LocalDate? {
        val found = mutableListOf<LocalDate>()
        isoDate.findAll(text).forEach { m ->
            safeDate(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())?.let(found::add)
        }
        numericDate.findAll(text).forEach { m ->
            var y = m.groupValues[3].toInt()
            if (y < 100) y += 2000
            // Irish receipts use day/month/year.
            safeDate(y, m.groupValues[2].toInt(), m.groupValues[1].toInt())?.let(found::add)
        }
        textDate.findAll(text).forEach { m ->
            val month = monthNames[m.groupValues[2].lowercase(Locale.ROOT).take(4).let { if (it == "sept") it else it.take(3) }]
            if (month != null) safeDate(m.groupValues[3].toInt(), month, m.groupValues[1].toInt())?.let(found::add)
        }
        val plausible = found.filter { !it.isAfter(today) && it.year >= today.year - 10 }
        return plausible.maxOrNull()
    }

    private fun safeDate(y: Int, m: Int, d: Int): LocalDate? = try {
        LocalDate.of(y, m, d)
    } catch (e: Exception) {
        null
    }

    fun findProvider(lines: List<String>): String? = lines.take(6).firstOrNull { line ->
        val letters = line.count { it.isLetter() }
        val digits = line.count { it.isDigit() }
        letters >= 3 && digits <= letters / 3 &&
            !line.lowercase(Locale.ROOT).let { l -> listOf("receipt", "invoice", "tax", "date", "tel", "www", "@", "vat").any { l.startsWith(it) } }
    }?.take(60)

    /** File name used in exports, e.g. 2026-03-14_Boots_Pharmacy_EUR45-20. */
    fun exportName(date: LocalDate?, provider: String?, amountCents: Long?): String {
        val d = date?.format(DateTimeFormatter.ISO_LOCAL_DATE) ?: "undated"
        val p = (provider ?: "receipt").replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').take(30).ifEmpty { "receipt" }
        val a = amountCents?.let { "EUR${it / 100}-${(it % 100).toString().padStart(2, '0')}" } ?: "EUR"
        return "${d}_${p}_$a"
    }
}
