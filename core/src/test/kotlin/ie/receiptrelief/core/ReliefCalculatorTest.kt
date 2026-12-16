package ie.receiptrelief.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class ReliefCalculatorTest {
    @Test
    fun healthIsTwentyPercentOfNet() {
        val t = ReliefCalculator.totalsFor(
            2026,
            listOf(
                Expense(2026, Relief.HEALTH, 10_000),
                Expense(2026, Relief.HEALTH, 20_000, reimbursedCents = 5_000),
                Expense(2025, Relief.HEALTH, 99_999),
            ),
        ).single()
        assertEquals(25_000, t.spentCents)
        assertEquals(5_000, t.estimatedRefundCents)
    }

    @Test
    fun rentIsCapped() {
        val single = ReliefCalculator.estimate(2026, Relief.RENT, 1_500_000, TaxProfile())
        assertEquals(100_000, single.estimatedRefundCents)
        val joint = ReliefCalculator.estimate(2026, Relief.RENT, 1_500_000, TaxProfile(jointlyAssessed = true))
        assertEquals(200_000, joint.estimatedRefundCents)
        assertEquals(50_000, ReliefCalculator.estimate(2022, Relief.RENT, 1_500_000, TaxProfile()).estimatedRefundCents)
    }

    @Test
    fun tuitionDisregard() {
        assertEquals(40_000, ReliefCalculator.estimate(2026, Relief.TUITION, 500_000, TaxProfile()).estimatedRefundCents)
    }

    @Test
    fun remoteWorking() {
        // €2,000 bills, 146 of 365 days → 800 × 30% = 240 allowable → 40% = 96.
        val r = ReliefCalculator.estimate(2025, Relief.REMOTE_WORKING, 200_000, TaxProfile(remoteDaysByYear = mapOf(2025 to 146)))
        assertEquals(9_600, r.estimatedRefundCents)
    }

    @Test
    fun deadlines() {
        val today = LocalDate.of(2026, 12, 16)
        assertEquals(LocalDate.of(2026, 12, 31), Deadlines.claimDeadline(2022))
        assertEquals(listOf(2026, 2025, 2024, 2023, 2022), Deadlines.openYears(today))
        assertEquals(15, Deadlines.daysLeftForOldest(today))
        assertEquals("€1,234.50", formatEuro(123_450))
    }
}
