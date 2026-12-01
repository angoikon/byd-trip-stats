package com.byd.tripstats.ui.viewmodel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** [DashboardViewModel.UsageRange.contains]: the histories' date filter. Pure JVM. */
class UsageRangeContainsTest {

    private val athens = ZoneId.of("Europe/Athens")

    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).atStartOfDay(athens).toInstant().toEpochMilli()
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int) =
        LocalDateTime.of(y, m, d, h, min).atZone(athens).toInstant().toEpochMilli()

    @Test fun `the first and last days count whole, the days around them don't`() {
        val range = DashboardViewModel.UsageRange(day(2026, 11, 1), day(2026, 11, 30))
        assertTrue(range.contains(at(2026, 11, 1, 0, 0), athens))
        assertTrue(range.contains(at(2026, 11, 30, 23, 59), athens))
        assertFalse(range.contains(at(2026, 10, 31, 23, 59), athens))
        assertFalse(range.contains(at(2026, 12, 1, 0, 0), athens))
    }

    @Test fun `a single picked day is that whole day`() {
        val range = DashboardViewModel.UsageRange(day(2026, 11, 29), day(2026, 11, 29))
        assertTrue(range.contains(at(2026, 11, 29, 18, 41), athens))
        assertFalse(range.contains(at(2026, 11, 30, 0, 5), athens))
    }

    @Test fun `a last day that ends the summer time is still 25 hours long`() {
        // 25 Oct 2026: clocks go back in Athens, so the day lasts 25 hours.
        val range = DashboardViewModel.UsageRange(day(2026, 10, 25), day(2026, 10, 25))
        assertTrue(range.contains(at(2026, 10, 25, 23, 30), athens))
        assertFalse(range.contains(at(2026, 10, 26, 0, 0), athens))
    }
}
