package app.streamforge.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CastDooSubscriptionMathTest {
    @Test
    fun savingIsMeasuredAgainstPayingMonthly() {
        // 12 months at 349 would be 4,188; the yearly plan costs 2,999
        assertEquals(28, plusSavingPercent(349_000_000L, 2_999_000_000L, 12))
        assertEquals(14, plusSavingPercent(349_000_000L, 899_000_000L, 3))
    }

    @Test
    fun noSavingWhenThePlanIsNotCheaperOrPricesAreUnknown() {
        assertNull(plusSavingPercent(349_000_000L, 349_000_000L, 1))
        assertNull(plusSavingPercent(349_000_000L, 1_100_000_000L, 3))
        assertNull(plusSavingPercent(null, 899_000_000L, 3))
        assertNull(plusSavingPercent(349_000_000L, null, 3))
        assertNull(plusSavingPercent(0L, 899_000_000L, 3))
    }

    @Test
    fun perMonthDividesTheTotalByTheMonths() {
        assertEquals(249_916_666L, perMonthMicros(2_999_000_000L, 12))
        assertEquals(299_666_666L, perMonthMicros(899_000_000L, 3))
        assertEquals(349_000_000L, perMonthMicros(349_000_000L, 1))
    }
}
