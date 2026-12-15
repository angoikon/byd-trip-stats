package com.byd.tripstats.data.config

import org.junit.Assert.*
import org.junit.Test

class BatteryEnergyPolicyTest {
    private val p = BatteryEnergyPolicy
    @Test fun comfortReserve() {
        assertEquals(21.28, p.projectionKwh(21.28, 100.0, null, true, 26.6, 20.0)!!, 1e-9)
        assertEquals(7.98, p.projectionKwh(21.28, 50.0, null, true, 26.6, 20.0)!!, 1e-9)
        assertEquals(0.0, p.projectionKwh(21.28, 20.0, null, true, 26.6, 20.0)!!, 0.0)
    }
    @Test fun bmsWinsOnlyWhenPlausible() {
        assertEquals(3.0, p.projectionKwh(21.28, 50.0, 3.0, true, 26.6, 20.0)!!, 0.0)
        for (bad in listOf(128.0, 26.6, Double.NaN, Double.POSITIVE_INFINITY, -2.0, 0.0))
            assertEquals(7.98, p.projectionKwh(21.28, 50.0, bad, true, 26.6, 20.0)!!, 1e-9)
        assertNull(p.validRemainingKwh(18.0, 18.0, 21.28, true))
        assertEquals(3.0, p.validRemainingKwh(3.0, 6.0, 21.28, true)!!, 0.0)
    }
    @Test fun bevAndLegacyPhevRemainCompatible() {
        assertEquals(37.0425, p.projectionKwh(82.5, 44.9, 30.0, false)!!, 1e-9)
        assertEquals(2.888, p.projectionKwh(15.2, 19.0, null, true)!!, 1e-9)
    }
    @Test fun invalidInputsAndSoh() {
        assertNull(p.projectionKwh(Double.NaN, 50.0, null, true))
        assertNull(p.projectionKwh(20.0, Double.NaN, null, true))
        assertEquals(62.0, p.rangeSoc(Double.NaN, 62.0, false)!!, 0.0)
        assertEquals(62.0, p.rangeSoc(50.0, 62.0, true)!!, 0.0)
        assertEquals(0.0, p.rangeSoc(0.0, 0.0, true)!!, 0.0)
        assertNull(p.estimatedSoh(128.0)); assertNull(p.estimatedSoh(20.0))
        assertNull(p.estimatedSoh(Double.NaN)); assertEquals(92.0, p.estimatedSoh(92.0)!!, 0.0)
    }
}
