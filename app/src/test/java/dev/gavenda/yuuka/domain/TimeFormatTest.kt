package dev.gavenda.yuuka.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime
import java.util.Locale

class TimeFormatTest {
    @Test
    fun resolveUse24HourRespectsPreferenceAndSystemFallback() {
        assertFalse(resolveUse24Hour(TimeFormatMode.system, system24Hour = false))
        assertTrue(resolveUse24Hour(TimeFormatMode.system, system24Hour = true))
        assertFalse(resolveUse24Hour(TimeFormatMode.h12, system24Hour = true))
        assertTrue(resolveUse24Hour(TimeFormatMode.h24, system24Hour = false))
    }

    @Test
    fun formatLocalTimeHandles12And24HourFormats() {
        val afternoon = LocalTime.of(14, 5)
        val midnight = LocalTime.of(0, 30)

        assertEquals("14:05", formatLocalTime(afternoon, use24Hour = true, locale = Locale.US))
        assertEquals("2:05 PM", formatLocalTime(afternoon, use24Hour = false, locale = Locale.US))
        assertEquals("00:30", formatLocalTime(midnight, use24Hour = true, locale = Locale.US))
        assertEquals("12:30 AM", formatLocalTime(midnight, use24Hour = false, locale = Locale.US))
    }

    @Test
    fun formatTimeFormatsIsoTimestampOrReturnsNullWithoutTime() {
        assertEquals("20:09", formatTime("2026-12-15T20:09", use24Hour = true, locale = Locale.US))
        assertEquals("8:09 PM", formatTime("2026-12-15T20:09", use24Hour = false, locale = Locale.US))
        assertNull(formatTime("2026-12-15", use24Hour = true, locale = Locale.US))
    }
}
