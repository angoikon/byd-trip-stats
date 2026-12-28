package com.byd.tripstats.data.local

import com.byd.tripstats.data.local.MilesToKmMigration.TripOdometer
import com.byd.tripstats.sdk.CarDistanceUnit.KM
import com.byd.tripstats.sdk.CarDistanceUnit.MILES
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** Which trips the v17 migration takes for miles. Its SQL runs in MilesToKmMigrationSqlTest (androidTest). */
class MilesToKmMigrationTest {

    private fun trip(id: Long, start: Double, end: Double?, unit: Int?, lastPoint: Double = end ?: start) =
        TripOdometer(id, startTime = id * 1000, start, end, lastPoint, unit)

    private fun units(vararg trips: TripOdometer) = MilesToKmMigration.resolveTripUnits(trips.toList())

    @Test fun `a trip that names no unit takes the next one's`() {
        val units = units(trip(1, 100.0, 110.0, null), trip(2, 110.0, 120.0, null), trip(3, 120.0, 130.0, MILES))
        assertEquals(mapOf(1L to MILES, 2L to MILES, 3L to MILES), units)
    }

    @Test fun `or the last one's when none follows`() {
        assertEquals(MILES, units(trip(1, 100.0, 110.0, MILES), trip(2, 110.0, 120.0, null))[2])
        assertEquals(KM, units(trip(1, 100.0, 110.0, KM), trip(2, 110.0, 120.0, null))[2])
    }

    @Test fun `a trip in km from before the car was switched to miles stays in km`() {
        // 16,000 km reads 9,942 miles after the switch.
        val units = units(trip(1, 15_990.0, 16_000.0, null), trip(2, 9_942.0, 9_950.0, MILES))
        assertEquals(KM, units[1])
        assertEquals(MILES, units[2])
    }

    @Test fun `no trip that names a unit means km`() {
        assertEquals(mapOf(1L to KM), units(trip(1, 100.0, 110.0, null)))
    }

    @Test fun `an end past the last reading is the speed fallback's km, so the reading is kept`() {
        assertEquals(129.9, trip(1, 100.0, 148.1, MILES, lastPoint = 129.9).endInMiles()!!, 0.0)
        assertEquals(130.0, trip(1, 100.0, 130.0, MILES, lastPoint = 129.9).endInMiles()!!, 0.0)
        // The points never moved: nothing better than what was stored.
        assertEquals(148.1, trip(1, 100.0, 148.1, MILES, lastPoint = 100.0).endInMiles()!!, 0.0)
        assertNull(trip(1, 100.0, null, MILES).endInMiles())
    }

    @Test fun `consumption by speed becomes per 100 km`() {
        val out = JSONObject(MilesToKmMigration.perKm("""{"0-20":32.18688,"20-40":16.09344}"""))
        assertEquals(20.0, out.getDouble("0-20"), 1e-9)
        assertEquals(10.0, out.getDouble("20-40"), 1e-9)
        assertEquals("", MilesToKmMigration.perKm(""))
        assertEquals("{}", MilesToKmMigration.perKm("{}"))
    }

    /** Room compares the migrated tables with 17.json, and a mismatch crash-loops the app on update. */
    @Test fun `version 17 changes no table`() {
        fun schema(version: Int): JSONObject {
            val path = "schemas/com.byd.tripstats.data.local.BydStatsDatabase/$version.json"
            val file = listOf(File(path), File("app/$path")).first { it.exists() }
            return JSONObject(file.readText()).getJSONObject("database")
        }
        assertEquals(17, schema(17).getInt("version"))
        assertEquals(schema(16).getString("identityHash"), schema(17).getString("identityHash"))
    }
}
