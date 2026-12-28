package com.byd.tripstats.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The one line the app sends the daemon to tune the car's radio. Pure JVM. */
class HiddenRadioTest {

    @Test fun `a request reads back`() {
        assertEquals(1 to 92_600, parseTuneRequest(tuneRequest(1, 92_600)))
        assertEquals(2 to 729, parseTuneRequest(tuneRequest(2, 729)))
    }

    @Test fun `anything a radio couldn't be on is turned away`() {
        for (line in listOf(null, "", "tune", "tune 1", "tune 1 x", "tune 1 92600 3", "play 1 92600", "tune 3 92600", "tune 1 729", "tune 2 92600", "tune 1 -92600")) {
            assertNull(line, parseTuneRequest(line))
        }
    }
}
