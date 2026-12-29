package com.byd.tripstats.sdk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** DiLink 3's pack current ([decodeStatisticPackCurrentAmps]) and compressor state ([acCompressorOnFrom]). */
class PackCurrentDecodeTest {

    private val eps = 1e-9

    @Test fun `5000 is no current`() {
        assertEquals(0.0, decodeStatisticPackCurrentAmps(5000.0)!!, eps)
    }

    @Test fun `drawing from the pack is positive`() {
        assertEquals(1.2, decodeStatisticPackCurrentAmps(5012.0)!!, eps)
        assertEquals(826.7, decodeStatisticPackCurrentAmps(13267.0)!!, eps) // the dev Seal's hardest pull
    }

    @Test fun `charging and regen are negative`() {
        // A DC charge on the dev Seal: 589 V, and the car read 76 kW.
        val amps = decodeStatisticPackCurrentAmps(3692.0)!!
        assertEquals(-130.8, amps, eps)
        assertEquals(-77.0, amps * 589 / 1000, 0.1)
    }

    @Test fun `no-data values are dropped`() {
        for (raw in listOf(0.0, -1.0, 65535.0, -999999999.0, -2147482645.0)) {
            assertNull("$raw", decodeStatisticPackCurrentAmps(raw))
        }
    }

    @Test fun `the compressor reads on, off or nothing`() {
        assertEquals(true, acCompressorOnFrom(1, carOn = true))
        assertEquals(false, acCompressorOnFrom(0, carOn = true))
        for (mode in listOf(null, -1, 255, -2147482645)) assertNull("$mode", acCompressorOnFrom(mode, carOn = true))
    }

    @Test fun `a car that is off has no compressor running, though the getter still reads 1`() {
        assertEquals(false, acCompressorOnFrom(1, carOn = false))
        assertEquals(false, acCompressorOnFrom(0, carOn = false))
        assertNull(acCompressorOnFrom(null, carOn = false))
    }
}
