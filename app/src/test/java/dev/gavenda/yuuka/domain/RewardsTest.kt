package dev.gavenda.yuuka.domain

import dev.gavenda.yuuka.data.model.InterestFrequency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RewardsTest {
    @Test
    fun `parseBasisPoints parses exact decimal percentages without float drift`() {
        assertEquals(0, parseBasisPoints("0"))
        assertEquals(1, parseBasisPoints("0.01"))
        assertEquals(50, parseBasisPoints("0.5"))
        assertEquals(375, parseBasisPoints("3.75"))
        assertEquals(415, parseBasisPoints("4.15"))
        assertEquals(450, parseBasisPoints("4,5"))
        assertEquals(2000, parseBasisPoints(" 20 "))
        assertEquals(10000, parseBasisPoints("100"))
        assertEquals(10000, parseBasisPoints("100.00"))
    }

    @Test
    fun `parseBasisPoints rejects out-of-range or malformed percentages`() {
        assertNull(parseBasisPoints(""))
        assertNull(parseBasisPoints("   "))
        assertNull(parseBasisPoints("."))
        assertNull(parseBasisPoints("-1"))
        assertNull(parseBasisPoints("100.01"))
        assertNull(parseBasisPoints("4.125"))
        assertNull(parseBasisPoints("abc"))
    }

    @Test
    fun `toPercentString and formatBasisPoints drop trailing zeros cleanly`() {
        assertEquals("0", toPercentString(0))
        assertEquals("4", toPercentString(400))
        assertEquals("4.5", toPercentString(450))
        assertEquals("3.75", toPercentString(375))
        assertEquals("0.05", toPercentString(5))
        assertEquals("4%", formatBasisPoints(400))
        assertEquals("4.5%", formatBasisPoints(450))
        assertEquals("3.75%", formatBasisPoints(375))
    }

    @Test
    fun `calculateInterestPayout computes daily interest with and without withholding tax`() {
        // ₱100,000.00 at 4% p.a. daily: 10,000,000 * 0.04 / 365 = 1095.89 -> 1096 centavos (₱10.96)
        assertEquals(
            1096L,
            calculateInterestPayout(
                balance = 10_000_000L,
                annualRateBp = 400,
                frequency = InterestFrequency.daily,
            ),
        )
        // With 20% PH deposit withholding tax: 1095.8904 * 0.80 = 876.71 -> 877 centavos (₱8.77)
        assertEquals(
            877L,
            calculateInterestPayout(
                balance = 10_000_000L,
                annualRateBp = 400,
                frequency = InterestFrequency.daily,
                withholdingTaxBp = 2000,
            ),
        )
    }

    @Test
    fun `calculateInterestPayout computes monthly interest and respects balance cap`() {
        // ₱100,000.00 at 4% p.a. monthly: 400,000 / 12 = 33,333.33 -> 33,333 centavos (₱333.33)
        assertEquals(
            33_333L,
            calculateInterestPayout(
                balance = 10_000_000L,
                annualRateBp = 400,
                frequency = InterestFrequency.monthly,
            ),
        )
        // ₱250,000.00 capped at ₱100,000.00 with 20% tax: 33,333.33 * 0.8 = 26,666.67 -> 26,667 (₱266.67)
        assertEquals(
            26_667L,
            calculateInterestPayout(
                balance = 25_000_000L,
                annualRateBp = 400,
                frequency = InterestFrequency.monthly,
                withholdingTaxBp = 2000,
                balanceCap = 10_000_000L,
            ),
        )
        // Balance below cap uses actual balance
        assertEquals(
            13_333L,
            calculateInterestPayout(
                balance = 5_000_000L,
                annualRateBp = 400,
                frequency = InterestFrequency.monthly,
                withholdingTaxBp = 2000,
                balanceCap = 10_000_000L,
            ),
        )
    }

    @Test
    fun `calculateInterestPayout returns zero for non-positive balance, zero rate, or 100 percent tax`() {
        assertEquals(0L, calculateInterestPayout(0L, 400, InterestFrequency.daily))
        assertEquals(0L, calculateInterestPayout(-50_000L, 400, InterestFrequency.daily))
        assertEquals(0L, calculateInterestPayout(10_000_000L, 0, InterestFrequency.daily))
        assertEquals(0L, calculateInterestPayout(10_000_000L, 400, InterestFrequency.daily, withholdingTaxBp = 10_000))
        // Tiny balance rounding below half a centavo
        assertEquals(0L, calculateInterestPayout(100L, 100, InterestFrequency.daily))
    }

    @Test
    fun `calculateCashback computes percentage on expenses only and honours monthly cap`() {
        // -₱1,500.00 at 1% = ₱15.00
        assertEquals(1_500L, calculateCashback(expenseAmount = -150_000L, rateBp = 100))
        // -₱43.50 at 1.5% = 65.25 -> 65 centavos
        assertEquals(65L, calculateCashback(expenseAmount = -4_350L, rateBp = 150))
        // Inflows and zero never earn cashback
        assertEquals(0L, calculateCashback(expenseAmount = 150_000L, rateBp = 100))
        assertEquals(0L, calculateCashback(expenseAmount = 0L, rateBp = 100))
        // Monthly cap clamping
        assertEquals(1_500L, calculateCashback(-150_000L, rateBp = 100, monthlyCap = 10_000L, earnedThisMonth = 5_000L))
        assertEquals(800L, calculateCashback(-150_000L, rateBp = 100, monthlyCap = 10_000L, earnedThisMonth = 9_200L))
        assertEquals(0L, calculateCashback(-150_000L, rateBp = 100, monthlyCap = 10_000L, earnedThisMonth = 10_000L))
        assertEquals(0L, calculateCashback(-150_000L, rateBp = 100, monthlyCap = 10_000L, earnedThisMonth = 12_000L))
    }

    @Test
    fun `interest scheduling advances daily and clamps monthly end-of-month dates`() {
        assertEquals("2026-12-21", nextInterestOccurrence(InterestFrequency.daily, 20, "2026-12-20"))
        assertEquals("2027-01-01", nextInterestOccurrence(InterestFrequency.daily, 31, "2026-12-31"))
        assertEquals("2026-02-28", nextInterestOccurrence(InterestFrequency.monthly, 31, "2026-01-31"))
        assertEquals("2026-03-31", nextInterestOccurrence(InterestFrequency.monthly, 31, "2026-02-28"))

        assertEquals("2026-12-20", firstInterestOccurrenceOnOrAfter(InterestFrequency.daily, 1, "2026-12-20"))
        assertEquals("2026-12-25", firstInterestOccurrenceOnOrAfter(InterestFrequency.monthly, 25, "2026-12-20"))
        assertEquals("2027-01-10", firstInterestOccurrenceOnOrAfter(InterestFrequency.monthly, 10, "2026-12-20"))
    }
}
