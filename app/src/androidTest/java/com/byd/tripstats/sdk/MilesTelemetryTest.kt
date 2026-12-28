package com.byd.tripstats.sdk

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** A car that counts in miles comes out of toTelemetry in km, and only such a car is changed. */
@RunWith(AndroidJUnit4::class)
class MilesTelemetryTest {

    private val miles = CarDistanceUnit.MILES
    private val km = CarDistanceUnit.KM

    private fun snapshot(unit: Int?) = VehicleTelemetrySnapshot(
        statisticTotalMileageDecimal = 10186.8,
        statisticElecDrivingRangeValue = 247,
        statisticFuelDrivingRangeValue = 100,
        statisticEvMileageValue = 50,
        statisticHevMileageValue = 20,
        instrumentCurrentJourneyDriveMileage = 29.9,
        instrumentLast50KmPowerConsume = 32.7,
        instrumentMileageUnit = unit,
        directSpeedKmh = 100.0,
    )

    @Test
    fun aUkCarsDistancesReachTheAppInKmItsSpeedAsItWas() {
        // The UK Seal's trip of 2026-12-25: 29.9 on the odometer, 48.8 km by GPS.
        val t = snapshot(miles).toTelemetry()
        assertEquals(16394.07, t.odometer, 0.01)
        assertEquals(398, t.electricDrivingRangeKm)
        assertEquals(161, t.fuelDrivingRangeKm)
        assertEquals(80, t.evMileageKm)
        assertEquals(32, t.iceMileageKm)
        assertEquals(48.12, t.currentJourneyDriveMileage!!, 0.01)
        assertEquals(20.32, t.instrumentLast50KmPowerConsume!!, 0.01)
        assertEquals(100.0, t.speed, 1e-9)
    }

    @Test
    fun aCarInKmOrOneThatNamesNoUnitIsUnchanged() {
        for (unit in listOf(km, null)) {
            val t = snapshot(unit).toTelemetry()
            assertEquals(10186.8, t.odometer, 0.0)
            assertEquals(247, t.electricDrivingRangeKm)
            assertEquals(100, t.fuelDrivingRangeKm)
            assertEquals(29.9, t.currentJourneyDriveMileage!!, 0.0)
            assertEquals(32.7, t.instrumentLast50KmPowerConsume!!, 0.0)
        }
    }

    @Test
    fun theSettledOdometerIsTakenAsItIsUnreadIncluded() {
        assertEquals(16394.0, snapshot(miles).copy(odometerKm = 16394.0).toTelemetry().odometer, 0.0)
        assertEquals(0.0, snapshot(miles).copy(odometerKm = 0.0).toTelemetry().odometer, 0.0)
    }
}
