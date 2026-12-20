package dev.gavenda.yuuka.domain

import dev.gavenda.yuuka.data.model.Subscription
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import kotlin.math.min

/** `1` -> `1st`, `22` -> `22nd`, `13` -> `13th`. */
fun ordinal(day: Int): String {
    val teens = day % 100
    if (teens in 11..13) return "${day}th"

    return when (day % 10) {
        1 -> "${day}st"
        2 -> "${day}nd"
        3 -> "${day}rd"
        else -> "${day}th"
    }
}

/** Today's date in UTC. Subscriptions run at 00:00 UTC. */
fun utcToday(now: Instant = Instant.now()): LocalDate = now.atZone(ZoneOffset.UTC).toLocalDate()

private fun dateInMonth(month: String, day: Int): String {
    val ym = YearMonth.parse(month)
    val clamped = min(day, ym.lengthOfMonth())
    return "%04d-%02d-%02d".format(ym.year, ym.monthValue, clamped)
}

/** The occurrence of a monthly schedule anchored on [day] that follows [after]'s month. */
fun nextOccurrence(day: Int, after: String): String =
    dateInMonth(addMonths(after.take(7), 1), day)

/** The first occurrence of a monthly schedule anchored on [day] that is [from] or later. */
fun firstOccurrenceOnOrAfter(day: Int, from: String): String {
    val thisMonth = dateInMonth(from.take(7), day)
    return if (thisMonth >= from) thisMonth else dateInMonth(addMonths(from.take(7), 1), day)
}

/** What active subscriptions come to in a month, signed like amounts themselves. */
fun monthlyTotal(subscriptions: List<Subscription>): Long = subscriptions.filter { it.enabled }.sumOf { it.amount }
