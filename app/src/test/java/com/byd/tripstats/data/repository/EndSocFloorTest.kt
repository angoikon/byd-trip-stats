package com.byd.tripstats.data.repository

import com.byd.tripstats.data.local.entity.TripDataPointEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [TripRepository.endSocFloor]: the lowest reading a trip's end SoC may fall back to. Modelled on
 * trip 545 on the dev Seal (2026-07-26): it charged 22 → 44 % mid-trip and ended at 41.7 %, but
 * the floor was the whole trip's minimum, so 21.7 % was stored as its end.
 */
class EndSocFloorTest {

    private fun pt(ts: Long, soc: Double) = TripDataPointEntity(
        tripId = 1L, timestamp = ts, latitude = 0.0, longitude = 0.0, altitude = 0.0,
        speed = 0.0, power = 0.0, soc = soc, odometer = 0.0, batteryTemp = 20.0,
        totalDischarge = 0.0, gear = "D", isRegenerating = false
    )

    private val points = listOf(
        pt(0, 24.1), pt(10, 21.7),             // driving down to the low
        pt(20, 30.0), pt(30, 44.0),            // charging
        pt(40, 43.0), pt(50, 41.7),            // driving on
    )

    @Test fun `without a charge the running minimum is the floor`() {
        assertEquals(21.7, TripRepository.endSocFloor(21.7, points, lastChargeEnd = null)!!, 0.0)
    }

    @Test fun `after a charge the floor is the lowest reading since it ended`() {
        assertEquals(41.7, TripRepository.endSocFloor(21.7, points, lastChargeEnd = 35)!!, 0.0)
    }

    @Test fun `no reading since the charge and no running minimum mean no floor`() {
        assertNull(TripRepository.endSocFloor(Double.MAX_VALUE, points, lastChargeEnd = 60))
        assertNull(TripRepository.endSocFloor(Double.MAX_VALUE, emptyList(), lastChargeEnd = null))
    }

    @Test fun `zero readings are not a floor`() {
        assertEquals(41.7, TripRepository.endSocFloor(21.7, points + pt(55, 0.0), lastChargeEnd = 35)!!, 0.0)
    }
}
