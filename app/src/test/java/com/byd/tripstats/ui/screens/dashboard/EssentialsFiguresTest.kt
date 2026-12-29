package com.byd.tripstats.ui.screens.dashboard

import com.byd.tripstats.data.local.entity.TripEntity
import com.byd.tripstats.data.local.entity.JourneyAutoStop
import com.byd.tripstats.data.local.entity.JourneyEntity
import com.byd.tripstats.data.repository.JourneyRepository
import com.byd.tripstats.data.repository.JourneyRules
import com.byd.tripstats.ui.viewmodel.DashboardViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The trip figures the Essentials layout and the trip bar show. Pure JVM. */
class EssentialsFiguresTest {

    private fun trip(km: Double, minutes: Long, kwh: Double, offMinutes: Long = 0) = TripEntity(
        startTime = 0L,
        endTime = (minutes + offMinutes) * 60_000L,
        startOdometer = 1000.0,
        endOdometer = 1000.0 + km,
        startSoc = 80.0,
        startTotalDischarge = 500.0,
        endTotalDischarge = 500.0 + kwh,
        isActive = false,
        offStateDurationMs = offMinutes * 60_000L,
    )

    @Test fun `a finished trip's figures exclude its time parked with the trip open`() {
        val f = tripFiguresOf(trip(km = 60.0, minutes = 45, kwh = 9.0, offMinutes = 20))
        assertEquals(60.0, f.distanceKm, 1e-9)
        assertEquals(45 * 60_000L, f.drivingMs)
        assertEquals(80.0, f.avgSpeedKmh!!, 1e-9)
        assertEquals(9.0, f.energyKwh, 1e-9)
        assertEquals(15.0, f.consumptionKwhPer100km!!, 1e-9)
    }

    @Test fun `a hop under half a kilometre has no consumption`() {
        assertNull(tripFiguresOf(trip(km = 0.3, minutes = 2, kwh = 0.2)).consumptionKwhPer100km)
    }

    @Test fun `the open trip's average speed is over the odometer distance`() {
        val f = liveTripFigures(distanceKm = 10.4, odometerDistanceKm = 10.0, energyKwh = 1.5, elapsedMs = 600_000L)
        assertEquals(60.0, f.avgSpeedKmh!!, 1e-9)
        assertEquals(1.5 / 10.4 * 100.0, f.consumptionKwhPer100km!!, 1e-9)
    }

    @Test fun `the open trip has no average speed in its first ten seconds`() {
        assertNull(liveTripFigures(0.1, 0.1, 0.0, elapsedMs = 9_000L).avgSpeedKmh)
    }

    @Test fun `driving time reads as the trip history writes it`() {
        assertEquals("0min", formatDrivingTime(59_000L))
        assertEquals("42min", formatDrivingTime(42 * 60_000L))
        assertEquals("7h 42min", formatDrivingTime((7 * 60 + 42) * 60_000L))
        assertEquals("0min", formatDrivingTime(-5L))
    }

    @Test fun `trip figures keep full size where three rows fit and shrink where they don't`() {
        // Driving on the car: the rows have ~58 dp each.
        assertEquals(1f, tripStatScale(58f, 1f), 1e-6f)
        // Parked in split screen, under the last trip's caption: ~45 dp each.
        val tight = tripStatScale(45f, 1f)
        assertTrue("figures shrink, got $tight", tight < 1f && tight > 0.6f)
        // Never below 60 %, nor larger with a larger system font.
        assertEquals(0.6f, tripStatScale(10f, 1f), 1e-6f)
        assertTrue(tripStatScale(58f, 1.3f) < tripStatScale(58f, 1f))
    }

    @Test fun `the other windows' ranges fit the height the label and the chip leave them`() {
        // Full width on the car, no music bar: full size, 8 dp apart.
        assertEquals(1f, otherRangesScale(112f, 1f), 1e-6f)
        assertEquals(8f, otherRangesGap(112f, 1f), 1e-6f)
        // Split screen with the music bar: closer together, then smaller; both fit, name lines included.
        val height = 80f
        val scale = otherRangesScale(height, 1f)
        assertTrue("figures shrink, got $scale", scale < 1f && scale > 0.6f)
        assertEquals(height, 2 * (28f * scale + 16f) + otherRangesGap(height, 1f), 1e-3f)
        assertEquals(0.6f, otherRangesScale(10f, 1f), 1e-6f)
        assertTrue(otherRangesScale(height, 1.15f) < scale)
    }

    @Test fun `a journey adds the drive under way to its finished drives`() {
        val totals = com.byd.tripstats.data.repository.JourneyRules.Totals(
            distanceKm = 350.0, drivingMs = 250 * 60_000L, energyKwh = 58.0, drives = 2
        )
        val live = liveTripFigures(distanceKm = 50.0, odometerDistanceKm = 50.0, energyKwh = 7.0, elapsedMs = 50 * 60_000L)
        val f = journeyFigures(totals, live)
        assertEquals(400.0, f.distanceKm, 1e-9)
        assertEquals(300 * 60_000L, f.drivingMs)
        assertEquals(65.0, f.energyKwh, 1e-9)
        assertEquals(16.25, f.consumptionKwhPer100km!!, 1e-9)
        assertEquals(80.0, f.avgSpeedKmh!!, 1e-9)
        // just started, nothing driven yet: no average to show
        val fresh = journeyFigures(null, null)
        assertNull(fresh.avgSpeedKmh)
        assertNull(fresh.consumptionKwhPer100km)
    }

    @Test fun `the battery gauge runs from -10 to 60 degrees and stops at its ends`() {
        assertEquals(0f, batteryGaugeFraction(-10.0), 1e-6f)
        assertEquals(1f, batteryGaugeFraction(60.0), 1e-6f)
        assertEquals(0.5f, batteryGaugeFraction(25.0), 1e-6f)
        // a frozen pack or a sensor's nonsense stays on the bar
        assertEquals(0f, batteryGaugeFraction(-30.0), 1e-6f)
        assertEquals(1f, batteryGaugeFraction(95.0), 1e-6f)
    }
    // ── shownTripFigures: what the full and the compact card show for a tab ──

    private val live = liveTripFigures(distanceKm = 12.0, odometerDistanceKm = 12.0, energyKwh = 2.0, elapsedMs = 900_000L)

    private fun journey(running: Boolean, km: Double = 100.0) = DashboardViewModel.JourneyState(
        slot = 1,
        journey = JourneyEntity(slot = 1, startTime = 0L, endTime = if (running) null else 1L, autoStop = "ROUND_TRIP"),
        choice = JourneyRepository.Choice(JourneyAutoStop.ROUND_TRIP, 0),
        totals = JourneyRules.Totals(distanceKm = km, drivingMs = 3_600_000L, energyKwh = 15.0, drives = 2),
    )

    @Test fun `the current trip shows the open trip, bright`() {
        val (f, dimmed) = shownTripFigures(0, isInTrip = true, live = live, lastTrip = null, journeyState = null)
        assertEquals(12.0, f!!.distanceKm, 1e-9)
        assertEquals(false, dimmed)
    }

    @Test fun `between trips the current tab shows the last trip, dimmed`() {
        val (f, dimmed) = shownTripFigures(0, isInTrip = false, live = live, lastTrip = trip(60.0, 45, 9.0), journeyState = null)
        assertEquals(60.0, f!!.distanceKm, 1e-9)
        assertTrue(dimmed)
    }

    @Test fun `a running Trip 1 adds the drive under way`() {
        val (f, dimmed) = shownTripFigures(1, isInTrip = true, live = live, lastTrip = null, journeyState = journey(running = true))
        assertEquals(112.0, f!!.distanceKm, 1e-9)
        assertEquals(false, dimmed)
    }

    @Test fun `an ended Trip 1 leaves the drive under way out, dimmed`() {
        val (f, dimmed) = shownTripFigures(1, isInTrip = true, live = live, lastTrip = null, journeyState = journey(running = false))
        assertEquals(100.0, f!!.distanceKm, 1e-9)
        assertTrue(dimmed)
    }

    @Test fun `a Trip that never ran shows dashes`() {
        val never = journey(running = true).copy(journey = null, totals = null)
        assertNull(shownTripFigures(2, isInTrip = true, live = live, lastTrip = null, journeyState = never).first)
    }
}
