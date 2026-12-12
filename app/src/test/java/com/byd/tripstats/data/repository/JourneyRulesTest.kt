package com.byd.tripstats.data.repository

import com.byd.tripstats.data.local.entity.JourneyAutoStop
import com.byd.tripstats.data.local.entity.TripEntity
import com.byd.tripstats.data.repository.JourneyRules.Drive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId

/** When Trip 1 and Trip 2 stop by themselves ([JourneyRules]). Pure JVM. */
class JourneyRulesTest {

    private val athens = ZoneId.of("Europe/Athens")
    private fun at(y: Int, mo: Int, d: Int, h: Int = 0, mi: Int = 0) =
        LocalDateTime.of(y, mo, d, h, mi).atZone(athens).toInstant().toEpochMilli()

    // 2026-11-27 is a Friday.
    private val fridayEvening = at(2026, 11, 27, 18, 2)

    private fun stop(kind: JourneyAutoStop, days: Int = 3, start: Long = fridayEvening, weekendEnds: DayOfWeek = DayOfWeek.SUNDAY) =
        JourneyRules.stopAt(kind, days, start, athens, weekendEnds)

    @Test fun `three days from Friday evening stop at midnight after Sunday`() {
        assertEquals(at(2026, 11, 30), stop(JourneyAutoStop.DAYS, days = 3))
        // one day is the start day itself
        assertEquals(at(2026, 11, 28), stop(JourneyAutoStop.DAYS, days = 1))
    }

    @Test fun `the weekend ends at midnight after its last day`() {
        assertEquals(at(2026, 11, 30), stop(JourneyAutoStop.WEEKEND))
        // started on the Sunday itself: that night
        assertEquals(at(2026, 11, 30), stop(JourneyAutoStop.WEEKEND, start = at(2026, 11, 29, 9)))
        // started on a Monday: the coming weekend
        assertEquals(at(2026, 12, 7), stop(JourneyAutoStop.WEEKEND, start = at(2026, 11, 30, 8)))
        // where the weekend is Friday and Saturday, Thursday's start stops after Saturday
        assertEquals(
            at(2026, 11, 29),
            stop(JourneyAutoStop.WEEKEND, start = at(2026, 11, 26, 17), weekendEnds = DayOfWeek.SATURDAY),
        )
    }

    @Test fun `a round trip has no stop time`() {
        assertNull(stop(JourneyAutoStop.ROUND_TRIP))
    }

    @Test fun `a manual one has no stop time`() {
        assertNull(stop(JourneyAutoStop.MANUAL))
    }

    @Test fun `the day count is kept within 1 to 30`() {
        assertEquals(at(2026, 11, 28), stop(JourneyAutoStop.DAYS, days = 0))
        assertEquals(stop(JourneyAutoStop.DAYS, days = 30), stop(JourneyAutoStop.DAYS, days = 99))
    }

    @Test fun `days are calendar days across a clock change`() {
        // Greece leaves summer time on 2026-10-25: a 2-day trip from Saturday still ends at midnight
        assertEquals(at(2026, 10, 26), stop(JourneyAutoStop.DAYS, days = 2, start = at(2026, 10, 24, 20)))
    }

    private val midnight = at(2026, 11, 30)

    @Test fun `nothing ends before the stop`() {
        assertNull(JourneyRules.timeStopEnd(midnight, midnight - 1, emptyList()))
    }

    @Test fun `with no drive under way at midnight, it ends at midnight`() {
        val drives = listOf(Drive(at(2026, 11, 29, 17), at(2026, 11, 29, 19)))
        assertEquals(midnight, JourneyRules.timeStopEnd(midnight, midnight + 60_000, drives))
        // settled the next morning, after a new drive began: still midnight
        val withMorning = drives + Drive(at(2026, 11, 30, 8), null)
        assertEquals(midnight, JourneyRules.timeStopEnd(midnight, at(2026, 11, 30, 8, 5), withMorning))
    }

    @Test fun `a drive under way at midnight finishes first`() {
        val late = Drive(at(2026, 11, 29, 23, 40), null)
        assertNull(JourneyRules.timeStopEnd(midnight, at(2026, 11, 30, 0, 10), listOf(late)))
        val ended = late.copy(endMs = at(2026, 11, 30, 0, 25))
        assertEquals(ended.endMs, JourneyRules.timeStopEnd(midnight, at(2026, 11, 30, 0, 26), listOf(ended)))
    }

    @Test fun `a round trip comes home only after having been away`() {
        assertTrue(JourneyRules.backAtStart(farthestM = 85_000.0, endFromStartM = 120.0))
        // an errand round the corner before leaving
        assertFalse(JourneyRules.backAtStart(farthestM = 1_200.0, endFromStartM = 40.0))
        // parked at the hotel, 40 km from home
        assertFalse(JourneyRules.backAtStart(farthestM = 85_000.0, endFromStartM = 40_000.0))
    }

    @Test fun `distances are great-circle metres`() {
        // Athens (Syntagma) to Patras, about 179 km in a straight line
        val d = JourneyRules.distanceM(37.9755, 23.7348, 38.2466, 21.7346)
        assertEquals(178_500.0, d, 2_000.0)
        assertEquals(0.0, JourneyRules.distanceM(37.0, 23.0, 37.0, 23.0), 1e-6)
    }

    @Test fun `0,0 is no position`() {
        assertFalse(JourneyRules.isPosition(0.0, 0.0))
        assertFalse(JourneyRules.isPosition(Double.NaN, 23.0))
        assertTrue(JourneyRules.isPosition(37.9, 23.7))
    }

    private fun trip(start: Long, end: Long?, km: Double, kwh: Double, active: Boolean = false) = TripEntity(
        startTime = start,
        endTime = end,
        startOdometer = 1000.0,
        endOdometer = 1000.0 + km,
        startSoc = 80.0,
        startTotalDischarge = 500.0,
        endTotalDischarge = 500.0 + kwh,
        isActive = active,
    )

    @Test fun `the export's drives are the card's, oldest first`() {
        val start = at(2026, 11, 27, 18)
        val end = at(2026, 11, 29, 23)
        val trips = listOf(
            trip(at(2026, 11, 28, 10), at(2026, 11, 28, 11), km = 40.0, kwh = 7.0),
            trip(at(2026, 11, 27, 17), at(2026, 11, 27, 19), km = 90.0, kwh = 15.0),  // under way at the start
            trip(at(2026, 11, 26, 9), at(2026, 11, 26, 10), km = 10.0, kwh = 2.0),    // before it
            trip(at(2026, 11, 29, 22), null, km = 0.0, kwh = 0.0, active = true),      // still open
        )
        val drives = JourneyRules.drives(trips, start, end)
        assertEquals(listOf(at(2026, 11, 27, 17), at(2026, 11, 28, 10)), drives.map { it.startTime })
        assertEquals(drives.size, JourneyRules.totals(trips, start, end).drives)
    }

    @Test fun `a journey adds up every drive under way inside it`() {
        val start = at(2026, 11, 27, 18)
        val end = at(2026, 11, 30)
        val trips = listOf(
            trip(at(2026, 11, 27, 9), at(2026, 11, 27, 9, 30), km = 12.0, kwh = 2.0),   // the morning commute: before
            trip(at(2026, 11, 27, 17, 50), at(2026, 11, 27, 20), km = 180.0, kwh = 30.0), // started in this one
            trip(at(2026, 11, 29, 16), at(2026, 11, 29, 18), km = 170.0, kwh = 28.0),
            trip(at(2026, 11, 30, 8), at(2026, 11, 30, 8, 30), km = 12.0, kwh = 2.0),   // Monday: after
            trip(at(2026, 11, 29, 20), null, km = 0.0, kwh = 0.0, active = true),       // the open one is the live part
        )
        val totals = JourneyRules.totals(trips, start, end)
        assertEquals(2, totals.drives)
        assertEquals(350.0, totals.distanceKm, 1e-9)
        assertEquals(58.0, totals.energyKwh, 1e-9)
        assertEquals((130 + 120) * 60_000L, totals.drivingMs)
    }
}
