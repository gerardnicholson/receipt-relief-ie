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

    /** 1,250.00 or 16,49, not part of a longer number, a percentage or a negative (discount) figure. */
    private val amountRegex = Regex(
        """(?<![\d.,])(?<!(?:^|\s)-\s?[€£]?)(?:€|EUR|eur)?\s?(\d{1,3}(?:,\d{3})+|\d+)[.,](\d{2})(?!\d|[.,]\d|\s?%|-)""",
    )
    /** €60 with no cents, common on doctors' receipts. */
    private val wholeEuroRegex = Regex("""(?:€|\bEUR)\s?(\d{1,3}(?:,\d{3})+|\d{1,6})(?![\d.,]*\d|\s?%)""", RegexOption.IGNORE_CASE)
    /** "Total 60" at the end of a line, used only when nothing else on the receipt looks like money. */
    private val bareTotalRegex = Regex("""\b(?:total|paid|amount|fee)\b\D{0,12}?(\d{1,3}(?:,\d{3})+|\d{1,6})$""", RegexOption.IGNORE_CASE)

    /** Labels whose figure is never what was paid. */
    private val notTotal = Regex(
        """sub\s?-?\s?total|\bchange\b|\bdiscount|\bsaving|\bsaved\b|\bpoints\b|\bcash\s?back\b|\brounding\b|""" +
            """\btotal\s+(?:items|qty|quantity|vat|tax|ex\b|excl|before|net)|\b(?:vat|tax)\s+total|\bnet\b|\bex\.?\s?vat|\bexcl|""" +
            """\bto date\b|\bgross\b|\binsurer\b|\bytd\b|\b(?:previous|opening)\s+balance|\brefund|\bsort code|\bauth""",
    )
    private val vatWord = Regex("""\bvat\b|\btax\b""")
    private val totalInclVat = Regex("""\b(?:total|amount|paid|due)\b.*\binc|\binc.*\b(?:total|amount|paid|due)\b""")
    private val cashWord = Regex("""\bcash\b|\btendered\b|\btender\b""")

    /** Label → how likely its figure is the amount the person paid. First match wins. */
    private val totalLabels = listOf(
        Regex("""\btotal paid by\b""") to 105,
        Regex("""\b(?:amount|total|you|fee|fees)\s+paid\b|\bpayment received\b|\bpaid with thanks\b""") to 105,
        Regex("""\bgrand\s?total\b|\btotal\s+(?:to pay|due|payable|amount|eur|euro|sale)\b|\binvoice total\b""") to 100,
        Regex("""\btotal\b""") to 95,
        Regex("""\bsum of\b""") to 90,
        Regex("""\b(?:amount|balance)\s+(?:due|to pay|payable)\b|\bto pay\b""") to 85,
        Regex("""\bpaid\b|\bpayment\b""") to 80,
        Regex("""\bamount\b|\bbalance\b""") to 70,
        Regex("""\b(?:visa|mastercard|debit|credit|card|contactless|sale|laser)\b""") to 60,
        Regex("""\bfees?\b|\bcharges?\b|\bcost\b|\bprice\b|\bconsultation\b""") to 40,
    )

    /** "FOURTEEN Euros AND 35c", printed on pharmacy claim forms. OCR may garble a letter or two. */
    private val euroWords = Regex("""([a-z][a-z\s-]{2,60}?)\s+eur[o0]s?\b(?:\s*(?:and|&)?\s*(\d{1,2})\s?c\b)?""", RegexOption.IGNORE_CASE)
    private val numberWords = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen",
        "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    ).mapIndexed { i, w -> w to i.toLong() }.toMap() +
        listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety").mapIndexed { i, w -> w to (i + 2) * 10L } +
        mapOf("hundred" to 100L, "thousand" to 1000L)
    private const val WORDS_SCORE = 110

    /** A handwritten "€50" is often read as "Eso": € as E, and the digits as the letters they resemble. */
    private val letterAmount = Regex("""(?<![\w€£])[€E£]([\dsSoOlI]{1,4})(?![\w.,])""")

    private const val MONTHS =
        "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sept?(?:ember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?"
    private val monthKeys = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    /** The year ends at a non-digit, or straight into a time: tills often print 14/03/202610:42. */
    private const val YEAR = """(20\d{2}|\d{2})(?:(?=\d{2}:\d{2})|(?![\d:]))"""
    private val isoDate = Regex("""(?<!\d)(20\d{2})\s?[-/.]\s?(\d{1,2})\s?[-/.]\s?(\d{1,2})(?!\d(?!\d:))""")
    private val numericDate = Regex("""(?<![\d/.\-])(\d{1,2})\s?([/.\-])\s?(\d{1,2})\s?\2\s?$YEAR""")
    private val spacedDate = Regex("""(?<![\d/.\-])(\d{2})\s(\d{2})\s(20\d{2})(?!\d)""")
    /** Day, month and year in one box per digit, as on claim forms: 14052026. */
    private val boxedDate = Regex("""(?<!\d)(\d{2})(\d{2})(20\d{2})(?!\d)""")
    private val spacedDigits = Regex("""(?<![\d.,/])\d(?:[\s|]{1,3}\d){7}(?![\d.,/])""")
    private val boxedLabel = Regex("""\bdate\b|\bdispensed\b|\bday\b|\bmonth\b|\byear\b""", RegexOption.IGNORE_CASE)
    /** The day may be split, "2 3 APR 2026", because date stamps set each digit apart. */
    private val textDate = Regex("""(?<!\d)(\d\s?\d|\d)\s?(?:st|nd|rd|th)?(?:\s+of)?[\s\-./,]*($MONTHS)[\s\-./,']*$YEAR""", RegexOption.IGNORE_CASE)
    private val monthFirstDate = Regex("""\b($MONTHS)\.?\s+(\d{1,2})(?:st|nd|rd|th)?,?\s+(20\d{2})(?!\d)""", RegexOption.IGNORE_CASE)

    private val birthWord = Regex("""\bd\.?o\.?b\b|\bbirth\b|\bborn\b|\bsort code\b""", RegexOption.IGNORE_CASE)
    private val otherDateWord = Regex(
        """\bexp(?:iry|ires|iration)?\b|\bvalid\b|\bnext\b|\bdue\b|\breturns?\b|\buntil\b|\bbest before\b|\bappointment\b|""" +
            """\bperiod\b|\bfrom\b|\bto\b|\bprinted\b|\bregistered\b|\bsince\b|\bprescribed\b""",
        RegexOption.IGNORE_CASE,
    )
    private val dateWord = Regex("""\bdate\b|\bissued\b|\bdispensed\b|\bpaid\b|\bsale\b|\btransaction\b""", RegexOption.IGNORE_CASE)
    private val timeRegex = Regex("""\d{1,2}:\d{2}""")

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
        val lines = linesOf(text)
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

    private fun linesOf(text: String) = text.lines().map { it.trim() }.filter { it.isNotEmpty() }

    fun findRelief(lowerText: String): Relief {
        if (claimForm.containsMatchIn(lowerText)) return Relief.HEALTH
        return categoryRules.firstOrNull { (_, words) -> words.any { hasWord(lowerText, it.trim()) } }?.first ?: Relief.OTHER
    }

    private val claimForm = Regex("""\bprescription\s+claim\b|\bdrugs\s+payment\b""")

    /** Whether [word] appears on its own: "atu" must not match "signature". Longer words may have endings. */
    private fun hasWord(text: String, word: String): Boolean {
        var at = text.indexOf(word)
        while (at >= 0) {
            val end = at + word.length
            val startsClean = at == 0 || !text[at - 1].isLetter()
            val endsClean = word.length > 4 || !word.last().isLetter() || end >= text.length || !text[end].isLetter()
            if (startsClean && endsClean) return true
            at = text.indexOf(word, at + 1)
        }
        return false
    }

    /** A figure and how strongly its label says it is what was paid. */
    private data class Hit(val cents: Long, val score: Int)

    fun findAmount(lines: List<String>): Long? = bestAmount(lines)?.cents

    private fun bestAmount(lines: List<String>): Hit? {
        val hits = mutableListOf<Hit>()
        var labelAbove: String? = null // text of the previous line, if it had no figure of its own
        var unlabelledAbove = listOf<Long>() // figures with no label on the previous line
        for (raw in lines) {
            val line = maskDates(fixLetterAmounts(fixDigits(raw), labelAbove))
            amountInWords(line)?.let { hits += Hit(it, WORDS_SCORE) }
            val matches = (amountRegex.findAll(line) + wholeEuroRegex.findAll(line)).sortedBy { it.range.first }.toList()
            if (matches.isEmpty()) {
                // Forms are often printed a little high, leaving the figure above its label.
                val score = scoreLabel(line) ?: 0
                if (score >= 95) unlabelledAbove.forEach { hits += Hit(it, 75) }
                unlabelledAbove = emptyList()
                labelAbove = line
                continue
            }
            var label = ""
            val unlabelled = mutableListOf<Long>()
            matches.forEachIndexed { i, m ->
                // A figure belongs to the words just before it: "TOTAL 45.00 VAT 8.41".
                val start = if (i == 0) 0 else matches[i - 1].range.last + 1
                var own = line.substring(start, m.range.first)
                if (i == 0 && !hasWords(own)) {
                    val after = line.substring(m.range.last + 1, matches.getOrNull(1)?.range?.first ?: line.length)
                    own = after.takeIf { hasWords(it) } ?: labelAbove.orEmpty()
                }
                if (hasWords(own)) label = own
                val cents = toCents(m)
                val score = scoreLabel(label)
                if (cents != null && score == 0) unlabelled += cents
                if (cents != null && score != null) {
                    hits += Hit(cents, score + if (m.value.contains('€') || m.value.contains("eur", true)) 2 else 0)
                }
            }
            labelAbove = null
            unlabelledAbove = unlabelled
        }
        if (hits.isEmpty()) {
            return lines.firstNotNullOfOrNull { l ->
                val line = maskDates(fixDigits(l))
                if (scoreLabel(line) == null) null
                else bareTotalRegex.find(line)?.let { it.groupValues[1].replace(",", "").toLong() * 100 }?.takeIf { it > 0 }?.let { Hit(it, 0) }
            }
        }
        val best = hits.maxOf { it.score }
        return hits.filter { it.score == best }.maxBy { it.cents }
    }

    /** Reads "TWELVE Euros AND 8c" as 1208, or null if any word isn't a number. */
    private fun amountInWords(line: String): Long? {
        val m = euroWords.find(line) ?: return null
        val words = m.groupValues[1].lowercase(Locale.ROOT).split(Regex("[\\s-]+")).filter { it.isNotEmpty() && it != "and" }
        // The label may run into the words: "on behalf of patient twelve euros".
        val numbers = words.takeLastWhile { numberFor(it) != null }.map { numberFor(it)!! }
        if (numbers.isEmpty()) return null
        var total = 0L
        var part = 0L
        for (n in numbers) when (n) {
            1000L -> { total += maxOf(part, 1) * 1000; part = 0 }
            100L -> part = maxOf(part, 1) * 100
            else -> part += n
        }
        val cents = (total + part) * 100 + (m.groupValues[2].toLongOrNull() ?: 0)
        return cents.takeIf { it > 0 }
    }

    /** The number a word stands for. Longer words may have a couple of letters misread, if only one number fits. */
    private fun numberFor(word: String): Long? {
        numberWords[word]?.let { return it }
        val slips = when { word.length >= 8 -> 2; word.length >= 6 -> 1; else -> return null }
        return numberWords.entries.filter { editDistance(it.key, word) <= slips }.map { it.value }.singleOrNull()
    }

    private fun editDistance(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val next = IntArray(b.length + 1)
            next[0] = i
            for (j in 1..b.length) next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            row = next
        }
        return row[b.length]
    }

    /** Turns "The sum of Eso" into "The sum of €50", only where the label says to expect money. */
    private fun fixLetterAmounts(line: String, labelAbove: String?): String {
        val expected = listOf(line, labelAbove.orEmpty()).any { l -> totalLabels.take(7).any { it.first.containsMatchIn(l.lowercase(Locale.ROOT)) } }
        if (!expected) return line
        return letterAmount.replace(line) { m ->
            val digits = m.groupValues[1].map { c -> when (c) { 's', 'S' -> '5'; 'o', 'O' -> '0'; 'l', 'I' -> '1'; else -> c } }.joinToString("")
            if (m.value.equals("esso", ignoreCase = true)) m.value else "€$digits"
        }
    }

    /** How likely a figure with this label is the amount paid, or null if it can't be. */
    private fun scoreLabel(label: String): Int? {
        // OCR often reads the letters of TOTAL as digits.
        val l = label.lowercase(Locale.ROOT).replace(Regex("""\bt[o0]t[a4][l1i|]"""), "total")
        if (notTotal.containsMatchIn(l)) return null
        if (vatWord.containsMatchIn(l) && !totalInclVat.containsMatchIn(l)) return null
        // Cash handed over can be more than the bill, so it is only a last resort.
        if (cashWord.containsMatchIn(l)) return -10
        return totalLabels.firstOrNull { (words, _) -> words.containsMatchIn(l) }?.second ?: 0
    }

    private fun hasWords(s: String) = s.replace(Regex("(?i)eur"), "").count { it.isLetter() } >= 2

    /** Undoes common OCR slips in numbers and dates: "16 .49", "16. 49", "2O26", "5.OO", "0ct". */
    private fun fixDigits(s: String): String = s
        .replace(Regex("""0ct(?=\b|\d|ober)""", RegexOption.IGNORE_CASE), "Oct")
        .replace(Regex("""(?<=\d[.,/]?)[oO](?=[\doO.,/\s]|$)"""), "0")
        .replace(Regex("""(?<=\d[.,/]?0)[oO](?=\D|$)"""), "0")
        .replace(Regex("""(?<=\d)\s\.\s?(?=\d{2}(?!\d))|(?<=\d)\.\s(?=\d{2}(?!\d))"""), ".")

    /** Hides dates such as 14.03.26 so they aren't read as money. */
    private fun maskDates(line: String): String =
        listOf(isoDate, numericDate, spacedDate, boxedDate).fold(line) { l, r -> r.replace(l) { "#".repeat(it.value.length) } }

    private fun toCents(m: MatchResult): Long? {
        val whole = m.groupValues[1].replace(",", "")
        val cents = m.groupValues.getOrNull(2)?.toLong() ?: 0
        val v = (whole.toLongOrNull() ?: return null) * 100 + cents
        return if (v in 1..10_000_000_00) v else null
    }

    /** The date on the receipt, preferring one labelled "Date" or printed beside a time. */
    fun findDate(text: String, today: LocalDate): LocalDate? {
        data class Hit(val date: LocalDate, val score: Int)
        val hits = mutableListOf<Hit>()
        var labelAbove = ""
        val lines = text.lines().filter { it.isNotBlank() }
        lines.forEachIndexed { n, raw ->
            val line = fixDigits(raw).replace(spacedDigits) { m -> m.value.filter { it.isDigit() } }
            // Eight digits in a row are a date only where the form asks for one.
            val boxed = lines.subList(maxOf(0, n - 2), minOf(lines.size, n + 2)).any { boxedLabel.containsMatchIn(it) }
            val found = datesIn(line, boxed)
            var label = ""
            found.forEachIndexed { i, (range, date) ->
                val before = line.substring(if (i == 0) 0 else found[i - 1].first.last + 1, range.first)
                if (hasWords(before)) label = before else if (i == 0) label = labelAbove
                if (birthWord.containsMatchIn(label)) return@forEachIndexed
                if (date.isAfter(today) || date.year < today.year - 10) return@forEachIndexed
                var score = 0
                if (dateWord.containsMatchIn(label)) score += 30
                if (otherDateWord.containsMatchIn(label)) score -= 40
                if (timeRegex.containsMatchIn(before) || timeRegex.containsMatchIn(line.drop(range.last + 1).take(15))) score += 20
                hits += Hit(date, score)
            }
            labelAbove = if (found.isEmpty()) line else ""
        }
        val best = hits.maxOfOrNull { it.score } ?: return null
        return hits.filter { it.score == best }.maxOf { it.date }
    }

    private fun datesIn(line: String, boxed: Boolean): List<Pair<IntRange, LocalDate>> {
        val out = mutableListOf<Pair<IntRange, LocalDate>>()
        fun add(m: MatchResult, y: String, month: Int, d: String) {
            if (out.any { it.first.first <= m.range.last && m.range.first <= it.first.last }) return
            val year = y.toInt().let { if (it < 100) it + 2000 else it }
            safeDate(year, month, d.filter { it.isDigit() }.toInt())?.let { out += m.range to it }
        }
        isoDate.findAll(line).forEach { m -> m.groupValues.let { add(m, it[1], it[2].toInt(), it[3]) } }
        // Irish receipts use day/month/year.
        numericDate.findAll(line).forEach { m -> m.groupValues.let { add(m, it[4], it[3].toInt(), it[1]) } }
        if (boxed) boxedDate.findAll(line).forEach { m -> m.groupValues.let { add(m, it[3], it[2].toInt(), it[1]) } }
        spacedDate.findAll(line).forEach { m -> m.groupValues.let { add(m, it[3], it[2].toInt(), it[1]) } }
        textDate.findAll(line).forEach { m -> m.groupValues.let { add(m, it[3], monthOf(it[2]), it[1]) } }
        monthFirstDate.findAll(line).forEach { m -> m.groupValues.let { add(m, it[3], monthOf(it[1]), it[2]) } }
        return out.sortedBy { it.first.first }
    }

    private fun monthOf(name: String) = monthKeys.indexOf(name.take(3).lowercase(Locale.ROOT)) + 1

    private fun safeDate(y: Int, m: Int, d: Int): LocalDate? = try {
        LocalDate.of(y, m, d)
    } catch (e: Exception) {
        null
    }

    fun findProvider(lines: List<String>): String? {
        // On printed forms the top lines are headings and the patient's name; look for who was paid.
        if (lines.take(4).any { formHeading.containsMatchIn(it) }) {
            val parts = lines.flatMap { it.split(Regex("\\s{2,}")) }.map { it.trim() }.filter { !it.contains("stamp", ignoreCase = true) }
            payeeWords.firstNotNullOfOrNull { w -> parts.firstOrNull { w.containsMatchIn(it) && it.length >= 6 } }?.let { return it.take(60) }
        }
        return lines.take(6).firstOrNull { line ->
            val letters = line.count { it.isLetter() }
            val digits = line.count { it.isDigit() }
            letters >= 3 && digits <= letters / 3 && !notProvider.containsMatchIn(line)
        }?.take(60)
    }

    private val formHeading = Regex("""\bclaim\s+form\b|^receipt\b|^received\b""", RegexOption.IGNORE_CASE)
    private val payeeWords = listOf("""\bpharmacy\b|\bchemists?\b""", """\bdr\b""", """\b(?:clinic|dental|dentist|hospital|surgery|medical|opticians?)\b""")
        .map { Regex(it, RegexOption.IGNORE_CASE) }
    private val notProvider = Regex(
        """^(?:receipt|received|invoice|tax|date|tel|www|@|vat|prescription\s+claim|form no|page \d|day\b|scheme|patient)""",
        RegexOption.IGNORE_CASE,
    )

    /** Fills gaps in this reading from a second reading of the same page. */
    private fun ParsedReceipt.orElse(other: ParsedReceipt) = copy(
        provider = provider ?: other.provider,
        date = date ?: other.date,
        relief = if (relief == Relief.OTHER) other.relief else relief,
        isMed2 = isMed2 || other.isMed2,
    )

    /** Combines several readings of the same pages, best first. */
    fun parseAll(readings: List<String>, today: LocalDate = LocalDate.now()): ParsedReceipt =
        readings.map { parse(it, today) }.reduce { best, next -> best.orElse(next) }
            // On a creased page one reading may pair figures with the wrong rows, so the best label wins.
            .copy(amountCents = readings.mapNotNull { bestAmount(linesOf(it)) }.maxByOrNull { it.score }?.cents)

    /** File name used in exports, e.g. 2026-03-14_Boots_Pharmacy_EUR45-20. */
    fun exportName(date: LocalDate?, provider: String?, amountCents: Long?): String {
        val d = date?.format(DateTimeFormatter.ISO_LOCAL_DATE) ?: "undated"
        val p = (provider ?: "receipt").replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').take(30).ifEmpty { "receipt" }
        val a = amountCents?.let { "EUR${it / 100}-${(it % 100).toString().padStart(2, '0')}" } ?: "EUR"
        return "${d}_${p}_$a"
    }
}
