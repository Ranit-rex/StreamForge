package app.streamforge.ui

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CastDooDiscoveryFormatTest {
    private val created = "2026-12-13T08:03:55.123456+00:00"
    private val createdMs = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.parse("2026-12-13T08:03:55")!!.time

    @Test
    fun timeLabelCountsUpFromNow() {
        assertEquals("now", discoveryTimeLabel(created, createdMs + 20_000L))
        assertEquals("5m", discoveryTimeLabel(created, createdMs + 5 * 60_000L))
        assertEquals("3h", discoveryTimeLabel(created, createdMs + 3 * 3_600_000L))
        assertEquals("2d", discoveryTimeLabel(created, createdMs + 2 * 86_400_000L))
    }

    @Test
    fun timeLabelFallsBackToADateAfterAWeek() {
        assertTrue(discoveryTimeLabel(created, createdMs + 9 * 86_400_000L).isNotBlank())
    }

    @Test
    fun timeLabelIsBlankForUnreadableTimestamps() {
        assertEquals("", discoveryTimeLabel("", createdMs))
        assertEquals("", discoveryTimeLabel("soon", createdMs))
        assertEquals("", discoveryTimeLabel("not-a-date-at-all-xx", createdMs))
    }

    @Test
    fun timeLabelNeverGoesNegative() {
        assertEquals("now", discoveryTimeLabel(created, createdMs - 60_000L))
    }

    @Test
    fun compactCountHidesZeroAndShortensLargeNumbers() {
        assertEquals("", discoveryCompactCount(0))
        assertEquals("", discoveryCompactCount(-4))
        assertEquals("7", discoveryCompactCount(7))
        assertEquals("999", discoveryCompactCount(999))
        assertEquals("1k", discoveryCompactCount(1000))
        assertEquals("1.2k", discoveryCompactCount(1200))
        assertEquals("15k", discoveryCompactCount(15_300))
        assertEquals("1M", discoveryCompactCount(1_000_000))
        assertEquals("2.5M", discoveryCompactCount(2_500_000))
    }
}
