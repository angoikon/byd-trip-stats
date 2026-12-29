package com.byd.tripstats.sdk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The average pack current between two MQTT updates ([PackCurrentMeter]). */
class PackCurrentMeterTest {

    private val eps = 1e-6
    private val meter = PackCurrentMeter()

    @Test fun `nothing to read before the car sends a current`() {
        assertNull(meter.read(1_000))
    }

    @Test fun `the first update has nothing to average over and sends the reading itself`() {
        meter.add(1.5, 1_000)
        assertEquals(1.5, PackCurrentMeter.average(null, meter.read(1_400)!!), eps)
    }

    @Test fun `readings count for as long as they lasted`() {
        meter.add(1.0, 0)
        val before = meter.read(0)!!
        meter.add(21.0, 900)            // 1 A for 900 ms, then 21 A for 100 ms
        assertEquals(3.0, PackCurrentMeter.average(before, meter.read(1_000)!!), eps)
    }

    @Test fun `a current that doesn't change is sent once and still counts`() {
        meter.add(0.4, 0)
        val before = meter.read(10_000)!!
        assertEquals(0.4, PackCurrentMeter.average(before, meter.read(40_000)!!), eps)
    }

    @Test fun `regen and discharge cancel out`() {
        meter.add(-50.0, 0)
        val before = meter.read(0)!!
        meter.add(50.0, 500)
        assertEquals(0.0, PackCurrentMeter.average(before, meter.read(1_000)!!), eps)
    }

    @Test fun `updates at any pace add up to the same energy as the bursts of an AC`() {
        var published = 0.0
        var truth = 0.0
        var since: PackCurrentMeter.Reading? = null
        for (t in 0L..60_000L step 100) {
            // 8 s of 1 A / 25 A flipping every 100 ms, then 7 s of 1.5 A, every 15 s
            val amps = if (t % 15_000 < 8_000) (if (t / 100 % 2 == 0L) 1.0 else 25.0) else 1.5
            meter.add(amps, t)
            if (t < 60_000) truth += amps * 100
            if (t % 1_700 == 0L || t == 60_000L) {
                val now = meter.read(t)!!
                since?.let { published += PackCurrentMeter.average(it, now) * (now.atMs - it.atMs) }
                since = now
            }
        }
        assertEquals(truth, published, truth * 1e-9)
    }

    @Test fun `a cleared meter doesn't average across the gap`() {
        meter.add(30.0, 0)
        val before = meter.read(1_000)!!
        meter.clear()
        assertNull(meter.read(2_000))
        meter.add(0.6, 3_000)
        assertEquals(0.6, PackCurrentMeter.average(before, meter.read(4_000)!!), eps)
    }

    @Test fun `after a long time without an update the reading itself goes out`() {
        meter.add(80.0, 0)
        val before = meter.read(0)!!
        meter.add(0.5, PackCurrentMeter.MAX_AVERAGE_MS)
        assertEquals(0.5, PackCurrentMeter.average(before, meter.read(PackCurrentMeter.MAX_AVERAGE_MS + 1)!!), eps)
    }
}
