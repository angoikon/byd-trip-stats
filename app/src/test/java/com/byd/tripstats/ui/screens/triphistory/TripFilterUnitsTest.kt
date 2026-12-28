package com.byd.tripstats.ui.screens.triphistory

import com.byd.tripstats.data.preferences.UnitSystem
import com.byd.tripstats.data.preferences.convertDistance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The trip filter's limits are kept in km and typed in the driver's unit. */
class TripFilterUnitsTest {
    private val miles = UnitSystem.IMPERIAL.convertDistance(1.0)

    @Test fun `10 miles filters from 16 km and reads 10 miles again`() {
        val stored = filterValue("10", null, miles)!!
        assertEquals(16.09f, stored, 0.01f)
        assertEquals("10.0", filterText(stored, miles))
    }

    @Test fun `applying an untouched field doesn't shift the limit`() {
        val stored = 7f
        assertEquals("4.3", filterText(stored, miles))
        assertEquals(stored, filterValue("4.3", stored, miles)!!, 0f)
    }

    @Test fun `metric is as before, and an empty field is no limit`() {
        assertEquals("12.5", filterText(12.5f, 1.0))
        assertEquals(12.5f, filterValue("12.5", null, 1.0)!!, 0f)
        assertNull(filterValue("", 12.5f, miles))
        assertEquals("", filterText(null, miles))
    }
}
