package dev.gavenda.yuuka.domain

import java.text.NumberFormat
import java.util.*
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Money is handled as integer minor units (cents) everywhere, so arithmetic is
 * exact. Conversion to and from a decimal string happens only at the edges.
 */

/** The currency used when none is known. */
const val DEFAULT_CURRENCY = "PHP"

/** What stands in for a figure while amounts are hidden. */
const val MASK = "••••"

private val NUMERIC_RUN = Regex("[0-9][0-9.,]*")
private val WHITESPACE_UNDERSCORE = Regex("[\\s_]")
private val RATE_PATTERN = Regex("^\\d*\\.?\\d+$|^\\d+\\.$")

/**
 * Formats minor units as a localised currency string, e.g. `-4599` -> `-₱45.99`.
 *
 * A currency code [Currency.getInstance] does not recognise (unlike `Intl`,
 * which renders an unknown but well-formed code as the code itself) falls back
 * to the amount plus the code, rather than throwing and blanking the figure.
 */
fun formatMoney(minor: Long, currency: String = DEFAULT_CURRENCY): String {
    return try {
        val instance = Currency.getInstance(currency)
        val format = NumberFormat.getCurrencyInstance(Locale.getDefault())
        format.currency = instance
        format.minimumFractionDigits = 2
        format.maximumFractionDigits = 2
        format.format(minor / 100.0)
    } catch (_: IllegalArgumentException) {
        "${formatAmount(minor)} $currency".trim()
    }
}

/** [formatMoney], with the digits replaced by [MASK] when [hidden] is true. */
fun maskMoney(minor: Long, currency: String = DEFAULT_CURRENCY, hidden: Boolean): String {
    val formatted = formatMoney(minor, currency)
    if (!hidden) return formatted
    val match = NUMERIC_RUN.find(formatted)
    return if (match == null) formatted else formatted.replaceRange(match.range, MASK)
}

/** The currency's symbol alone, e.g. `"PHP"` -> `"₱"`, for an input field's prefix affix. */
fun currencySymbol(currency: String = DEFAULT_CURRENCY): String {
    return try {
        Currency.getInstance(currency).getSymbol(Locale.getDefault())
    } catch (_: IllegalArgumentException) {
        currency
    }
}

/** The currency's full name, e.g. `"PHP"` -> `"Philippine Peso"`; a code it does not recognise is shown as itself. */
fun currencyName(currency: String = DEFAULT_CURRENCY): String {
    return try {
        Currency.getInstance(currency).getDisplayName(Locale.getDefault())
    } catch (_: IllegalArgumentException) {
        currency
    }
}

/** Formats without the currency symbol, for tables that label the currency once. */
private fun formatAmount(minor: Long): String {
    val format = NumberFormat.getNumberInstance(Locale.getDefault())
    format.minimumFractionDigits = 2
    format.maximumFractionDigits = 2
    return format.format(minor / 100.0)
}

/** Renders minor units as an editable decimal string, e.g. `4599` -> `45.99`. */
fun toDecimalString(minor: Long): String {
    val negative = minor < 0
    val absolute = abs(minor)
    val whole = absolute / 100
    val cents = absolute % 100
    return "${if (negative) "-" else ""}$whole.${cents.toString().padStart(2, '0')}"
}

private val MONEY_PATTERN = Regex("^(-)?(\\d*)(?:\\.(\\d{1,2}))?$")

/**
 * Normalises whitespace, underscores, thousands separators, and locale decimal commas into a standard `.` decimal string.
 *
 * - Both `,` and `.` present: whichever appears last is the decimal separator (`1.234,56` -> `1234.56`, `1,234.56` -> `1234.56`).
 * - Only `,` present: a single comma followed by digits that aren't a 3-digit thousands group (e.g. `12,50`, `,50`, `63,7796`)
 *   is treated as a decimal separator (`12.50`); otherwise commas are stripped as thousands separators (`1,000`, `1,234,567`).
 */
private fun normaliseDecimalInput(input: String, maxFractionDigits: Int? = null): String {
    val cleaned = input.trim().replace(WHITESPACE_UNDERSCORE, "")
    val hasComma = ',' in cleaned
    val hasDot = '.' in cleaned
    return when {
        hasComma && hasDot -> {
            if (cleaned.lastIndexOf(',') > cleaned.lastIndexOf('.')) {
                cleaned.replace(".", "").replace(',', '.')
            } else {
                cleaned.replace(",", "")
            }
        }
        hasComma -> {
            val commaCount = cleaned.count { it == ',' }
            val after = cleaned.substringAfter(',')
            val beforeDigits = cleaned.substringBefore(',').removePrefix("-")
            val looksLikeThousands = beforeDigits.isNotEmpty() && after.length == 3
            val isDecimalComma = commaCount == 1 && !looksLikeThousands && (maxFractionDigits == null || after.length in 1..maxFractionDigits)
            if (isDecimalComma) cleaned.replace(',', '.') else cleaned.replace(",", "")
        }
        else -> cleaned
    }
}

/**
 * Parses a decimal string into minor units, or returns null if it is not a
 * number. Splitting on the decimal point rather than multiplying by 100 avoids
 * the float rounding that turns 45.99 into 4598.999…
 */
fun parseMoney(input: String): Long? {
    val normalised = normaliseDecimalInput(input, maxFractionDigits = 2)
    if (normalised.isEmpty()) return null

    val match = MONEY_PATTERN.matchEntire(normalised) ?: return null
    val (sign, whole, fraction) = match.destructured
    if (whole.isEmpty() && fraction.isEmpty()) return null

    // A digit string long enough to overflow Long (e.g. pasted or typed in
    // bulk) must not throw — it is simply not a representable amount.
    val wholeMinor = (whole.ifEmpty { "0" }).toLongOrNull() ?: return null
    val fractionMinor = fraction.padEnd(2, '0').ifEmpty { "00" }.toLongOrNull() ?: return null
    val minor = try {
        Math.addExact(Math.multiplyExact(wholeMinor, 100), fractionMinor)
    } catch (_: ArithmeticException) {
        return null
    }
    return if (sign.isNotEmpty()) -minor else minor
}

/** Parses a percentage input like "12.5" into 0-100, or null if it is not a valid share. */
fun parsePercent(input: String): Double? {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return null

    val value = trimmed.toDoubleOrNull() ?: return null
    if (!value.isFinite() || value < 0 || value > 100) return null
    return value
}

/** Percentage of [planned] consumed by [actual], clamped for use as a bar width. */
fun percentOf(actual: Long, planned: Long): Int {
    if (planned <= 0) return if (actual > 0) 100 else 0
    return min(100, max(0, ((actual.toDouble() / planned.toDouble()) * 100).roundToInt()))
}

/**
 * What [minor] comes to at [rate], in the other currency's minor unit. Every currency here is kept in hundredths, so
 * the conversion is one multiplication, rounded to the nearest hundredth. The twin of `convertAtRate` in the web's
 * `lib/money.ts`. A rate is a ratio rather than money, so it may be a double; only what it produces has to be whole.
 */
fun convertAtRate(minor: Long, rate: Double): Long = Math.round(minor * rate)

/** The rate two amounts imply, quoted as Wise does — what left for each one that arrived, `1 USD = 63.78 PHP` — or null when either is not above zero. */
fun rateBetween(sent: Long, received: Long): Double? = if (sent > 0 && received > 0) sent.toDouble() / received else null

/** A rate as it is typed and shown: six significant figures, without a trailing zero or an exponent. */
fun formatRate(rate: Double): String =
    java.math.BigDecimal(rate).round(java.math.MathContext(6)).stripTrailingZeros().toPlainString()

/** Parses a typed rate into a positive number, or null when it is not one. */
fun parseRate(input: String): Double? {
    val normalised = normaliseDecimalInput(input)
    if (!RATE_PATTERN.matches(normalised)) return null
    val value = normalised.toDoubleOrNull() ?: return null
    return if (value.isFinite() && value > 0) value else null
}

/** Synthetic payee for Save the Change round-ups; never taught to payee history. */
const val ROUND_UP_PAYEE = "Save the Change"

/**
 * What "Save the Change" moves for an expense: the gap up to the next multiple of [roundTo],
 * or 0 if [amount] is non-negative or already an exact multiple.
 */
fun roundUpFor(amount: Long, roundTo: Long): Long {
    if (amount >= 0 || roundTo <= 0) return 0
    val remainder = (-amount) % roundTo
    return if (remainder == 0L) 0 else roundTo - remainder
}

/** A transfer's default display name when none was typed. */
fun transferName(fromAccountName: String?, toAccountName: String?): String =
    "${fromAccountName ?: "—"} → ${toAccountName ?: "—"}"
