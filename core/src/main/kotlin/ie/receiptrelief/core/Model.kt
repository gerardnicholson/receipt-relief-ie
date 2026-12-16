package ie.receiptrelief.core

/**
 * The Irish tax reliefs the app tracks. [revenueUrl] points at Revenue's own page so the
 * person can always check the official rules.
 */
enum class Relief(val label: String, val revenueUrl: String) {
    HEALTH(
        "Health expenses",
        "https://www.revenue.ie/en/personal-tax-credits-reliefs-and-exemptions/health-and-age/health-expenses/how-do-you-claim-health-expenses.aspx",
    ),
    DENTAL_NON_ROUTINE(
        "Non-routine dental (Med 2)",
        "https://www.revenue.ie/en/personal-tax-credits-reliefs-and-exemptions/health-and-age/health-expenses/dental-expenses.aspx",
    ),
    NURSING_HOME(
        "Nursing home",
        "https://www.revenue.ie/en/personal-tax-credits-reliefs-and-exemptions/health-and-age/health-expenses/nursing-home-and-additional-nursing-care-expenses.aspx",
    ),
    RENT(
        "Rent Tax Credit",
        "https://www.revenue.ie/en/personal-tax-credits-reliefs-and-exemptions/rent-credit/index.aspx",
    ),
    TUITION(
        "College tuition fees",
        "https://www.revenue.ie/en/personal-tax-credits-reliefs-and-exemptions/",
    ),
    REMOTE_WORKING(
        "Remote working bills",
        "https://revenue.ie/en/jobs-and-pensions/eworking/calculate-allowable-remote-working-costs.aspx",
    ),
    OTHER("Other / not sure", "https://www.revenue.ie/en/personal-tax-credits-reliefs-and-exemptions/"),
    ;
}

enum class Person(val label: String) { SELF("Me"), SPOUSE("Spouse / partner"), CHILD("Child"), OTHER("Someone else") }

/** Money is held in euro cents to avoid floating-point rounding. */
data class Expense(
    val year: Int,
    val relief: Relief,
    val amountCents: Long,
    val reimbursedCents: Long = 0,
    val paidBy: Person = Person.SELF,
) {
    val netCents: Long get() = (amountCents - reimbursedCents).coerceAtLeast(0)
}

fun formatEuro(cents: Long): String {
    val sign = if (cents < 0) "-" else ""
    val abs = kotlin.math.abs(cents)
    val euros = abs / 100
    val rest = abs % 100
    val grouped = euros.toString().reversed().chunked(3).joinToString(",").reversed()
    return "$sign€$grouped.${rest.toString().padStart(2, '0')}"
}
