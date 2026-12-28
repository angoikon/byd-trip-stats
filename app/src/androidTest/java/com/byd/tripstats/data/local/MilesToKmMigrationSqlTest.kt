package com.byd.tripstats.data.local

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The v17 migration against a real file: a UK car's history turns from miles into km, a metric
 * car's isn't touched. The numbers of trip 2 are the UK Seal's of 2026-12-25.
 */
@RunWith(AndroidJUnit4::class)
class MilesToKmMigrationSqlTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        BydStatsDatabase::class.java,
    )

    /** A row of [table] with [set], and 0 or '' in every other column that needs a value. */
    private fun SupportSQLiteDatabase.insertRow(table: String, vararg set: Pair<String, Any?>) {
        val given = set.toMap()
        val values = ContentValues()
        query("PRAGMA table_info(`$table`)").use {
            while (it.moveToNext()) {
                val column = it.getString(1)
                val value = when {
                    column in given -> given[column]
                    it.getInt(3) == 0 || it.getInt(5) > 0 -> continue
                    it.getString(2) == "TEXT" -> ""
                    else -> 0
                }
                when (value) {
                    null -> values.putNull(column)
                    is String -> values.put(column, value)
                    is Double -> values.put(column, value)
                    is Number -> values.put(column, value.toLong())
                    else -> error("$column: $value")
                }
            }
        }
        insert(table, SQLiteDatabase.CONFLICT_ABORT, values)
    }

    private fun SupportSQLiteDatabase.addTrip(id: Long, start: Double, end: Double?, rawJson: String) {
        insertRow("trips", "id" to id, "startTime" to id * 1_000_000, "endTime" to end?.let { id * 1_000_000 + 3_600_000 },
            "startOdometer" to start, "endOdometer" to end)
        listOf(start, end ?: (start + 1)).forEachIndexed { i, odometer ->
            insertRow("trip_data_points", "tripId" to id, "timestamp" to id * 1_000_000 + i, "odometer" to odometer,
                "electricDrivingRangeKm" to 247, "speed" to 100.0, "rawJson" to rawJson)
        }
        insertRow("trip_segments", "tripId" to id, "distance" to 10.0, "avgSpeed" to 80.0)
        if (end != null) insertRow("trip_stats", "tripId" to id, "totalDistance" to end - start, "avgSpeed" to 29.9,
            "maxSpeed" to 120.0, "avgEfficiency" to 32.18688, "energyConsumptionBySpeed" to """{"0-20":32.18688}""")
    }

    private fun SupportSQLiteDatabase.number(sql: String): Double =
        query(sql).use { assertTrue(sql, it.moveToFirst()); it.getDouble(0) }

    private fun migrated(name: String, fill: SupportSQLiteDatabase.() -> Unit): SupportSQLiteDatabase {
        helper.createDatabase(name, 16).apply { fill(); close() }
        return helper.runMigrationsAndValidate(name, 17, true, MilesToKmMigration())
    }

    @Test
    fun historyInMilesBecomesKm() {
        val db = migrated("migration-miles") {
            addTrip(1, 10000.0, 10010.0, "{}")   // trimmed: takes the next trip's unit
            addTrip(2, 10156.9, 10186.8, """{"soc":65.0,"instrument_mileage_unit":2,"speed":1.0}""")
            addTrip(3, 10186.8, null, """{"soc":65.0,"instrument_mileage_unit":2}""")
            insertRow("charging_sessions", "id" to 1L, "startTime" to 2_500_000L, "startOdometer" to 10186.8)
            insertRow("charging_sessions", "id" to 2L, "startTime" to 2_600_000L, "startOdometer" to null)
        }
        assertEquals(16093.44, db.number("SELECT startOdometer FROM trips WHERE id = 1"), 0.001)
        assertEquals(48.119, db.number("SELECT endOdometer - startOdometer FROM trips WHERE id = 2"), 0.001)
        assertEquals(1.0, db.number("SELECT endOdometer IS NULL FROM trips WHERE id = 3"), 0.0)
        assertEquals(16394.066, db.number("SELECT MAX(odometer) FROM trip_data_points WHERE tripId = 2"), 0.001)
        assertEquals(398.0, db.number("SELECT electricDrivingRangeKm FROM trip_data_points WHERE tripId = 2"), 0.0)
        assertEquals(100.0, db.number("SELECT speed FROM trip_data_points WHERE tripId = 2"), 0.0)
        assertEquals(16.093, db.number("SELECT distance FROM trip_segments WHERE tripId = 2"), 0.001)
        assertEquals(48.119, db.number("SELECT totalDistance FROM trip_stats WHERE tripId = 2"), 0.001)
        assertEquals(48.119, db.number("SELECT avgSpeed FROM trip_stats WHERE tripId = 2"), 0.001)
        assertEquals(120.0, db.number("SELECT maxSpeed FROM trip_stats WHERE tripId = 2"), 0.0)
        assertEquals(20.0, db.number("SELECT avgEfficiency FROM trip_stats WHERE tripId = 2"), 1e-6)
        db.query("SELECT energyConsumptionBySpeed FROM trip_stats WHERE tripId = 2").use {
            it.moveToFirst()
            assertEquals(20.0, Converters().toDoubleMap(it.getString(0)).getValue("0-20"), 1e-6)
        }
        assertEquals(16394.066, db.number("SELECT startOdometer FROM charging_sessions WHERE id = 1"), 0.001)
        assertEquals(1.0, db.number("SELECT startOdometer IS NULL FROM charging_sessions WHERE id = 2"), 0.0)
        assertEquals(0.0, db.number("SELECT COUNT(*) FROM sqlite_temp_master WHERE name = 'miles_trips'"), 0.0)
    }

    @Test
    fun onlyTheTripsInMilesChange() {
        val db = migrated("migration-switched") {
            addTrip(1, 16000.0, 16010.0, """{"instrument_mileage_unit":1,"speed":1.0}""")
            addTrip(2, 9950.0, 9960.0, """{"instrument_mileage_unit":2,"speed":1.0}""")
        }
        assertEquals(16010.0, db.number("SELECT endOdometer FROM trips WHERE id = 1"), 0.0)
        assertEquals(10.0, db.number("SELECT totalDistance FROM trip_stats WHERE tripId = 1"), 0.0)
        assertEquals(16.093, db.number("SELECT totalDistance FROM trip_stats WHERE tripId = 2"), 0.001)
    }

    @Test
    fun aMetricCarAndAnEmptyDatabaseAreUntouched() {
        // 20 and 2.5 must not read as 2.
        val db = migrated("migration-metric") {
            addTrip(1, 10000.0, 10010.0, """{"instrument_mileage_unit":1,"speed":1.0}""")
            addTrip(2, 10010.0, 10020.0, """{"instrument_mileage_unit":20,"speed":1.0}""")
            addTrip(3, 10020.0, 10030.0, "{}")
        }
        assertEquals(30060.0, db.number("SELECT SUM(endOdometer) FROM trips"), 0.0)
        assertEquals(30.0, db.number("SELECT SUM(totalDistance) FROM trip_stats"), 1e-9)
        assertEquals(247.0, db.number("SELECT MAX(electricDrivingRangeKm) FROM trip_data_points"), 0.0)
        assertEquals(0.0, migrated("migration-empty") {}.number("SELECT COUNT(*) FROM trips"), 0.0)
    }
}
