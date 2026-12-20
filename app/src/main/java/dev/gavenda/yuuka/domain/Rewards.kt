package dev.gavenda.yuuka.domain

import dev.gavenda.yuuka.data.model.InterestFrequency
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.min

/** Synthetic payee for automated interest payouts; never taught to payee history. */
const val INTEREST_PAYEE = "Interest"

/** Synthetic payee for automated cashback credits; never taught to payee history. */
const val CASHBACK_PAYEE = "Cashback"

private val BASIS_POINT_PATTERN = Regex("^(\\d*)(?:\\.(\\d{1,2}))?$")
private val WHITESPACE_UNDERSCORE = Regex("[\\s_]")
private val BP_DENOMINATOR = BigDecimal(10_000)
private val DAILY_DIVISOR = BigDecimal(365)
private val MONTHLY_DIVISOR = BigDecimal(12)

/**
 * Parses a percentage string like `"4.25"` into integer basis points (`425`),
 * or returns null if invalid or outside `0..10000` (0%..100%).
 * Splits on the decimal separator rather than multiplying floats so `"4.15"` is exact.
 */
fun parseBasisPoints(input: String): Int? {
    val trimmed = input.trim().replace(WHITESPACE_UNDERSCORE, "").replace(',', '.')
    if (trimmed.isEmpty()) return null
    val match = BASIS_POINT_PATTERN.matchEntire(trimmed) ?: return null
    val (whole, fraction) = match.destructured
    if (whole.isEmpty() && fraction.isEmpty()) return null

    val wholeNum = (whole.ifEmpty { "0" }).toIntOrNull() ?: return null
    val fracNum = fraction.padEnd(2, '0').ifEmpty { "00" }.toIntOrNull() ?: return null
    val bp = wholeNum * 100 + fracNum
    return if (bp in 0..10_000) bp else null
}

/** Editable percentage string without trailing zeros: `400` -> `"4"`, `450` -> `"4.5"`, `375` -> `"3.75"`. */
fun toPercentString(bp: Int): String {
    val whole = bp / 100
    val frac = abs(bp % 100)
    return when {
        frac == 0 -> whole.toString()
        frac % 10 == 0 -> "$whole.${frac / 10}"
        else -> "$whole.${frac.toString().padStart(2, '0')}"
    }
}

/** Human-readable percentage label: `400` -> `"4%"`, `450` -> `"4.5%"`, `375` -> `"3.75%"`. */
fun formatBasisPoints(bp: Int): String = "${toPercentString(bp)}%"

/**
 * Computes one net interest payout in minor units using exact decimal arithmetic.
 *
 * - Non-positive balances earn nothing.
 * - [balanceCap], when set, caps the balance eligible for interest.
 * - Daily payouts divide the annual rate by 365; monthly payouts divide by 12.
 * - [withholdingTaxBp] reduces the payout in one step (`100% - tax%`) before HALF_UP rounding.
 */
fun calculateInterestPayout(
    balance: Long,
    annualRateBp: Int,
    frequency: InterestFrequency,
    withholdingTaxBp: Int = 0,
    balanceCap: Long? = null,
): Long {
    if (balance <= 0L || annualRateBp <= 0) return 0L
    val principal = balanceCap?.let { min(balance, it) } ?: balance
    if (principal <= 0L) return 0L

    val clampedTax = withholdingTaxBp.coerceIn(0, 10_000)
    val netFactor = 10_000 - clampedTax
    if (netFactor <= 0) return 0L

    val divisor = when (frequency) {
        InterestFrequency.daily -> DAILY_DIVISOR
        InterestFrequency.monthly -> MONTHLY_DIVISOR
    }
    val numerator = BigDecimal.valueOf(principal)
        .multiply(BigDecimal.valueOf(annualRateBp.toLong()))
        .multiply(BigDecimal.valueOf(netFactor.toLong()))
    val denominator = BP_DENOMINATOR.multiply(BP_DENOMINATOR).multiply(divisor)
    return numerator.divide(denominator, 0, RoundingMode.HALF_UP).toLong().coerceAtLeast(0L)
}

/**
 * Computes cashback for a single expense transaction in minor units.
 *
 * - Only negative (expense) amounts earn cashback; inflows and zero return 0.
 * - When [monthlyCap] is set, the payout is clamped to the remaining cap after [earnedThisMonth].
 */
fun calculateCashback(
    expenseAmount: Long,
    rateBp: Int,
    monthlyCap: Long? = null,
    earnedThisMonth: Long = 0L,
): Long {
    if (expenseAmount >= 0L || rateBp <= 0) return 0L
    val spent = -expenseAmount
    val raw = BigDecimal.valueOf(spent)
        .multiply(BigDecimal.valueOf(rateBp.toLong()))
        .divide(BP_DENOMINATOR, 0, RoundingMode.HALF_UP)
        .toLong()
        .coerceAtLeast(0L)
    if (raw <= 0L) return 0L
    if (monthlyCap == null) return raw
    val remaining = (monthlyCap - earnedThisMonth.coerceAtLeast(0L)).coerceAtLeast(0L)
    return min(raw, remaining)
}

/** Next scheduled UTC date (YYYY-MM-DD) after [after] for an interest rule. */
fun nextInterestOccurrence(frequency: InterestFrequency, dayOfMonth: Int, after: String): String = when (frequency) {
    InterestFrequency.daily -> LocalDate.parse(after).plusDays(1).toString()
    InterestFrequency.monthly -> nextOccurrence(dayOfMonth, after)
}

/** First scheduled UTC date (YYYY-MM-DD) on or after [from] when resuming a paused interest rule. */
fun firstInterestOccurrenceOnOrAfter(frequency: InterestFrequency, dayOfMonth: Int, from: String): String = when (frequency) {
    InterestFrequency.daily -> from
    InterestFrequency.monthly -> firstOccurrenceOnOrAfter(dayOfMonth, from)
}
