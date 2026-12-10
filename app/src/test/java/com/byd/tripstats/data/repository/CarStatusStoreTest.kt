package com.byd.tripstats.data.repository

import com.byd.tripstats.data.model.VehicleTelemetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [carStatusReadings]: which of a telemetry update's readings are real, for the companion's Car tab. */
class CarStatusStoreTest {

    private fun telemetry(
        soc: Double = 72.4,
        socPanel: Int = 72,
        range: Int = 312,
        v12: Double = 12.6,
        cellMin: Int = 19,
        cellMax: Int = 23,
        soh: Int = 98,
        outside: Int? = 14,
        cabin: Double? = null,
        tyre: Double = 36.3,
        tyreTemp: Int = 18,
        odometer: Double = 23_456.7,
        totalDischarge: Double = 4_321.0,
        statisticSoh: Double? = null,
        statisticCellAvg: Double? = null,
    ) = VehicleTelemetry(
        soc = soc, speed = 0.0, gear = "P", odometer = odometer, totalDischarge = totalDischarge,
        socPanel = socPanel, electricDrivingRangeKm = range, battery12vVoltage = v12,
        batteryCellTempMin = cellMin, batteryCellTempMax = cellMax, soh = soh,
        instrumentOutCarTemperature = outside, cabinTemperature = cabin,
        tyrePressureLF = tyre, tyrePressureRF = tyre, tyrePressureLR = tyre, tyrePressureRR = tyre,
        tyreTempLF = tyreTemp, tyreTempRF = tyreTemp, tyreTempLR = tyreTemp, tyreTempRR = tyreTemp,
        statisticBatterySoh = statisticSoh, statisticCellTempAvg = statisticCellAvg,
    )

    @Test fun `a parked car's readings all count`() {
        val r = carStatusReadings(telemetry())
        assertEquals(72.4, r.getValue("soc"), 0.0)
        assertEquals(72.0, r.getValue("socPanel"), 0.0)
        assertEquals(312.0, r.getValue("range"), 0.0)
        assertEquals(12.6, r.getValue("v12"), 0.0)
        assertEquals(21.0, r.getValue("batteryTemp"), 0.0)
        assertEquals(19.0, r.getValue("cellTempMin"), 0.0)
        assertEquals(23.0, r.getValue("cellTempMax"), 0.0)
        assertEquals(98.0, r.getValue("soh"), 0.0)
        assertEquals(14.0, r.getValue("outsideTemp"), 0.0)
        assertEquals(36.3, r.getValue("tyreLF"), 0.0)
        assertEquals(18.0, r.getValue("tyreTempRR"), 0.0)
        assertEquals(23_456.7, r.getValue("odometer"), 0.0)
        assertEquals(4_321.0, r.getValue("totalDischarge"), 0.0)
    }

    @Test fun `what the head unit hasn't read is left out, so the last real reading stands`() {
        // A revived process after BYD's switch-off restart: getters reading 0.
        val r = carStatusReadings(
            telemetry(soc = 0.0, socPanel = 0, range = 0, v12 = 0.0, cellMin = 0, cellMax = 0, soh = 0,
                outside = null, tyre = 0.0, tyreTemp = 0, odometer = 0.0, totalDischarge = 0.0)
        )
        assertTrue(r.toString(), r.isEmpty())
    }

    @Test fun `implausible readings are left out`() {
        val r = carStatusReadings(telemetry(v12 = 3.1, tyre = 900.0, range = 65_535, cellMin = 10, cellMax = 90))
        assertNull(r["v12"])
        assertNull(r["tyreLF"])
        assertNull(r["range"])
        // Cells 80 °C apart aren't a pair: no battery temperature from them, and none from elsewhere here.
        assertNull(r["batteryTemp"])
        assertNull(r["cellTempMin"])
    }

    @Test fun `a real 0 °C outside or inside counts, where unread is null`() {
        val r = carStatusReadings(telemetry(outside = 0, cabin = 0.0))
        assertEquals(0.0, r.getValue("outsideTemp"), 0.0)
        assertEquals(0.0, r.getValue("cabinTemp"), 0.0)
    }

    @Test fun `state of health and battery temperature as the dashboard cards read them`() {
        val r = carStatusReadings(telemetry(soh = 97, statisticSoh = 95.6, cellMin = 0, cellMax = 0, statisticCellAvg = 17.5))
        assertEquals(95.6, r.getValue("soh"), 0.0)
        assertEquals(17.5, r.getValue("batteryTemp"), 0.0)
        assertFalse(r.containsKey("cellTempMin"))
    }

    @Test fun `DiLink 5 at a red light reads on, switched off reads off`() {
        assertTrue(carOnForDisplay(isCarOn = false, isDiLink5 = true, powerLevel = 2, standstillHeld = false))
        assertFalse(carOnForDisplay(isCarOn = false, isDiLink5 = true, powerLevel = 0, standstillHeld = false))
    }
}
