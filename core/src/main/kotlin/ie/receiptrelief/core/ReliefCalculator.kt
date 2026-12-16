package ie.receiptrelief.core

import java.time.LocalDate

/** Settings that change the estimate; all optional with sensible defaults. */
data class TaxProfile(
    /** Highest rate of income tax the person pays: 20 or 40. */
    val marginalRatePercent: Int = 40,
    /** Jointly assessed married couple / civil partners (doubles the rent credit cap). */
    val jointlyAssessed: Boolean = false,
    /** Days worked from home, keyed by tax year. */
    val remoteDaysByYear: Map<Int, Int> = emptyMap(),
    /** Tuition fees are for a full-time course (else part-time: smaller disregard). */
    val tuitionFullTime: Boolean = true,
)

data class ReliefTotal(
    val relief: Relief,
    val spentCents: Long,
    val estimatedRefundCents: Long,
    val note: String,
)

/**
 * Rough refund estimates. These are estimates only: Revenue limits any refund to the tax
 * actually paid in the year, which the app does not know.
 */
object ReliefCalculator {
    const val STANDARD_RATE = 20

    fun rentCapCents(year: Int, joint: Boolean): Long = when {
        year < 2022 -> 0
        year <= 2023 -> if (joint) 100_000 else 50_000
        else -> if (joint) 200_000 else 100_000 // 2024 to 2028 per Revenue
    }

    fun tuitionDisregardCents(fullTime: Boolean): Long = if (fullTime) 300_000 else 150_000

    fun totalsFor(year: Int, expenses: List<Expense>, profile: TaxProfile = TaxProfile()): List<ReliefTotal> {
        val inYear = expenses.filter { it.year == year }
        return Relief.entries.mapNotNull { relief ->
            val spent = inYear.filter { it.relief == relief }.sumOf { it.netCents }
            if (spent == 0L) return@mapNotNull null
            estimate(year, relief, spent, profile)
        }
    }

    fun estimate(year: Int, relief: Relief, spent: Long, profile: TaxProfile): ReliefTotal = when (relief) {
        Relief.HEALTH, Relief.DENTAL_NON_ROUTINE -> ReliefTotal(
            relief, spent, pct(spent, STANDARD_RATE),
            "20% of what you paid, minus insurer refunds",
        )
        Relief.NURSING_HOME -> ReliefTotal(
            relief, spent, pct(spent, profile.marginalRatePercent),
            "At your top rate (${profile.marginalRatePercent}%)",
        )
        Relief.RENT -> {
            val cap = rentCapCents(year, profile.jointlyAssessed)
            ReliefTotal(
                relief, spent, minOf(pct(spent, STANDARD_RATE), cap),
                if (cap == 0L) "Rent credit starts in 2022" else "20% of rent, capped at ${formatEuro(cap)}",
            )
        }
        Relief.TUITION -> {
            val disregard = tuitionDisregardCents(profile.tuitionFullTime)
            ReliefTotal(
                relief, spent, pct((spent - disregard).coerceAtLeast(0), STANDARD_RATE),
                "20% of fees above ${formatEuro(disregard)}; max €7,000 per course",
            )
        }
        Relief.REMOTE_WORKING -> {
            val days = profile.remoteDaysByYear[year] ?: 0
            val daysInYear = LocalDate.of(year, 12, 31).dayOfYear
            val allowable = spent * days / daysInYear * 30 / 100
            ReliefTotal(
                relief, spent, pct(allowable, profile.marginalRatePercent),
                if (days == 0) "Add your work-from-home days in Settings" else "30% of bills × $days/$daysInYear days, at ${profile.marginalRatePercent}%",
            )
        }
        Relief.OTHER -> ReliefTotal(relief, spent, 0, "Not counted in the estimate")
    }

    private fun pct(cents: Long, percent: Int): Long = cents * percent / 100
}

/** Revenue's four-year rule: a year can be claimed until 31 December four years later. */
object Deadlines {
    fun claimDeadline(year: Int): LocalDate = LocalDate.of(year + 4, 12, 31)

    fun openYears(today: LocalDate): List<Int> = ((today.year - 4)..today.year).toList().reversed()

    fun oldestOpenYear(today: LocalDate): Int = today.year - 4

    fun daysLeftForOldest(today: LocalDate): Long =
        java.time.temporal.ChronoUnit.DAYS.between(today, claimDeadline(oldestOpenYear(today)))
}
