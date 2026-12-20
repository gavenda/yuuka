package dev.gavenda.yuuka.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyTest {
    @Test
    fun `parses a plain decimal amount`() {
        assertEquals(4599L, parseMoney("45.99"))
    }

    @Test
    fun `parses a negative amount`() {
        assertEquals(-4599L, parseMoney("-45.99"))
    }

    @Test
    fun `rejects a non-numeric string`() {
        assertNull(parseMoney("not a number"))
    }

    @Test
    fun `rejects an amount too large to represent, rather than crashing`() {
        assertNull(parseMoney("9".repeat(30)))
    }

    @Test
    fun `rejects an amount that overflows only once multiplied into minor units`() {
        // Below Long.MAX_VALUE (9223372036854775807), but *100 overflows.
        assertNull(parseMoney("92233720368547759"))
    }

    @Test
    fun `converts at a rate to whole minor units`() {
        // Wise: 70 USD received at 1 USD = 63.7796 PHP is 4,464.57 PHP converted.
        assertEquals(446_457L, convertAtRate(7_000L, 63.7796))
        assertEquals(5813L, convertAtRate(100L, 58.125))
    }

    @Test
    fun `works the rate out of two amounts, as what left for each one that arrived`() {
        assertEquals(63.7796, rateBetween(446_457L, 7_000L)!!, 1e-4)
        assertNull(rateBetween(0L, 10_000L))
    }

    @Test
    fun `writes a rate in six significant figures, as the web does`() {
        assertEquals("0.0172414", formatRate(0.017241379))
        assertEquals("58", formatRate(58.0))
        assertEquals("1.5", formatRate(1.5))
        assertEquals("0.000000123457", formatRate(0.000000123456789))
    }

    @Test
    fun `reads only a positive number as a rate`() {
        assertEquals(0.0172, parseRate(" 0.0172 ")!!, 0.0)
        assertEquals(1000.5, parseRate("1,000.5")!!, 0.0)
        assertEquals(63.7796, parseRate("63,7796")!!, 0.0)
        assertEquals(1000.5, parseRate("1.000,5")!!, 0.0)
        assertNull(parseRate("0"))
        assertNull(parseRate("-1"))
        assertNull(parseRate("abc"))
    }

    @Test
    fun `parses comma-decimal and thousands-grouped money inputs safely`() {
        assertEquals(1250L, parseMoney("12,50"))
        assertEquals(1250L, parseMoney("12,5"))
        assertEquals(50L, parseMoney(",50"))
        assertEquals(-4599L, parseMoney("-45,99"))
        assertEquals(123456L, parseMoney("1.234,56"))
        assertEquals(123456L, parseMoney("1,234.56"))
        assertEquals(123400L, parseMoney("1,234"))
        assertEquals(100000000L, parseMoney("1,000,000"))
    }
}
