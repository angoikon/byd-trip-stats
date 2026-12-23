package com.byd.tripstats.data.analysis

import com.byd.tripstats.data.local.entity.ChargingSessionEntity
import com.byd.tripstats.data.local.entity.TripEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ElectricityTariffTest {

    private val min = 60_000L

    private fun charge(
        peak: Double = 0.0,
        kwh: Double? = 20.0,
        minutes: Long? = 60,
        price: Double? = null,
        start: Long = 0L,
        id: Long = 1,
    ) = ChargingSessionEntity(
        id = id,
        startTime = start,
        endTime = minutes?.let { start + it * min },
        socStart = 20.0,
        kwhAdded = kwh,
        peakKw = peak,
        pricePerKwh = price,
        isActive = minutes == null,
    )

    private val both = ElectricityTariff(standard = 0.30, dc = 0.55)

    // ── AC or DC ──────────────────────────────────────────────────────────────

    @Test fun `the peak decides, with 11 kW AC and slow DC on the right sides`() {
        assertEquals(ChargeType.AC, charge(peak = 10.2).chargeType)
        assertEquals(ChargeType.AC, charge(peak = 11.5).chargeType) // 3 × 16 A at 240 V
        assertEquals(ChargeType.DC, charge(peak = 18.0).chargeType)
        assertEquals(ChargeType.DC, charge(peak = 49.9).chargeType)
    }

    @Test fun `a slow overall average does not undo a DC peak`() {
        assertEquals(ChargeType.DC, charge(peak = 76.6, kwh = 5.0, minutes = 120).chargeType)
    }

    @Test fun `a reconstructed charge goes by its average`() {
        // The dev Seal's 247 (21.8 kWh in ~16 min) and 74 (55.4 kWh in 9.3 h).
        assertEquals(ChargeType.DC, charge(kwh = 21.8, minutes = 16).chargeType)
        assertEquals(ChargeType.AC, charge(kwh = 55.4, minutes = 558).chargeType)
    }

    @Test fun `nothing to go by is neither`() {
        assertNull(charge(kwh = null, minutes = null).chargeType)
        assertNull(charge(kwh = 0.0).chargeType)
        assertNull(charge(minutes = 0).chargeType)
    }

    @Test fun `a charge under way is typed once it has power`() {
        assertEquals(ChargeType.DC, charge(peak = 90.0, kwh = null, minutes = null).chargeType)
    }

    // ── Price ─────────────────────────────────────────────────────────────────

    @Test fun `each type gets its own price`() {
        assertEquals(0.30, both.rateFor(charge(peak = 7.0))!!, 1e-9)
        assertEquals(0.55, both.rateFor(charge(peak = 120.0))!!, 1e-9)
    }

    @Test fun `the charge's own price wins, free included`() {
        assertEquals(0.42, both.rateFor(charge(peak = 120.0, price = 0.42))!!, 1e-9)
        assertEquals(0.0, both.rateFor(charge(peak = 120.0, price = 0.0))!!, 1e-9)
    }

    @Test fun `without a DC price a DC charge costs the standard one`() {
        assertEquals(0.30, ElectricityTariff(0.30).rateFor(charge(peak = 120.0))!!, 1e-9)
    }

    @Test fun `a DC price alone prices nothing`() {
        val dcOnly = ElectricityTariff(standard = 0.0, dc = 0.55)
        assertNull(dcOnly.dcInForce)
        assertNull(dcOnly.rateFor(charge(peak = 120.0)))
        assertNull(dcOnly.rateFor(charge(peak = 7.0)))
    }

    // ── Trips ─────────────────────────────────────────────────────────────────

    @Test fun `a trip pays the DC price for the energy it took from a DC charge`() {
        // 10 kWh AC, then 20 kWh DC; a 20 kWh trip takes 10 of each, and one of 15 kWh the
        // remaining 10 DC plus 5 no charge accounts for, which cost the standard price.
        val sessions = listOf(
            charge(id = 1, peak = 7.0, kwh = 10.0, start = 100 * min),
            charge(id = 2, peak = 120.0, kwh = 20.0, start = 200 * min),
        )
        fun trip(id: Long, startMin: Long, energy: Double) = TripEntity(
            id = id, startTime = startMin * min, endTime = (startMin + 60) * min, startOdometer = 0.0,
            startSoc = 50.0, startTotalDischarge = 0.0, endTotalDischarge = energy, isActive = false,
        )
        val trips = listOf(trip(10, 300, 20.0), trip(11, 400, 15.0))
        val rates = CostAttribution.blendedTripRates(trips, sessions, both)
        assertEquals((10 * 0.30 + 10 * 0.55) / 20, rates[10]!!, 1e-9)
        assertEquals((10 * 0.55 + 5 * 0.30) / 15, rates[11]!!, 1e-9)
    }
}
