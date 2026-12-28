package com.byd.tripstats.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.byd.tripstats.sdk.CarDistanceUnit
import com.byd.tripstats.sdk.CarDistanceUnit.KM_PER_MILE
import com.byd.tripstats.sdk.CarDistanceUnit.MILES
import org.json.JSONObject

/**
 * v17 (2.23.0): history recorded in miles becomes km. No table changes.
 *
 * Up to v16 the odometer and range were stored in the unit the car counts in, and everything that
 * reads them takes them for km ([CarDistanceUnit]). A UK car's trips were therefore 1.6 times too
 * short and their consumption 1.6 times too high. Each trip point's rawJson names the car's unit
 * (`instrument_mileage_unit`), so the trips recorded in miles can be told apart, one by one.
 *
 * A migration, and not a one-time job behind a preference, because the version lives in the
 * database file: it runs once per file, whole or not at all, and an older backup restored later
 * gets it too. SQLite 3.22 (Android 10) has no JSON functions, hence the LIKE.
 */
internal class MilesToKmMigration(private val log: (String) -> Unit = {}) : Migration(16, 17) {

    override fun migrate(db: SupportSQLiteDatabase) {
        // Reading every point means reading the whole file (hundreds of MB), so a car that has
        // never counted in miles is let through on a sample.
        if (!sampleHasMiles(db)) return

        val trips = readTrips(db)
        val units = resolveTripUnits(trips)
        val inMiles = trips.filter { units[it.id] == MILES }
        if (inMiles.isEmpty()) return

        db.execSQL("CREATE TEMP TABLE miles_trips (id INTEGER PRIMARY KEY NOT NULL)")
        inMiles.forEach { db.execSQL("INSERT INTO miles_trips (id) VALUES (?)", arrayOf<Any>(it.id)) }
        val ofMilesTrips = "WHERE tripId IN (SELECT id FROM miles_trips)"

        db.execSQL(
            "UPDATE trip_data_points SET odometer = odometer * $KM_PER_MILE, " +
                "electricDrivingRangeKm = CAST(ROUND(electricDrivingRangeKm * $KM_PER_MILE) AS INTEGER) $ofMilesTrips"
        )
        db.execSQL("UPDATE trip_segments SET distance = distance * $KM_PER_MILE $ofMilesTrips")
        inMiles.forEach { trip ->
            val end = trip.endInMiles()
            db.execSQL(
                "UPDATE trips SET startOdometer = ?, endOdometer = ? WHERE id = ?",
                arrayOf<Any?>(trip.startOdometer * KM_PER_MILE, end?.times(KM_PER_MILE), trip.id)
            )
            convertStats(db, trip, end)
        }
        val sessions = convertChargingSessions(db, trips, units)
        db.execSQL("DROP TABLE miles_trips")
        log("history in miles converted to km: ${inMiles.size} of ${trips.size} trips, $sessions charging sessions")
    }

    private fun sampleHasMiles(db: SupportSQLiteDatabase): Boolean {
        val maxId = db.query("SELECT MAX(id) FROM trip_data_points").use {
            if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else return false
        }
        // Newest first: a car in miles nearly always is so to this day.
        val step = maxOf(1L, maxId / SAMPLE_ROWS)
        var id = maxId
        while (id > 0) {
            db.query("SELECT $IS_MILES FROM trip_data_points WHERE id <= $id ORDER BY id DESC LIMIT 1").use {
                if (it.moveToFirst() && it.getInt(0) == 1) return true
            }
            id -= step
        }
        return false
    }

    private fun readTrips(db: SupportSQLiteDatabase): List<TripOdometer> {
        class Points(val miles: Int, val km: Int, val maxOdometer: Double)
        val points = HashMap<Long, Points>()
        db.query("SELECT tripId, SUM($IS_MILES), SUM($IS_KM), MAX(odometer) FROM trip_data_points GROUP BY tripId").use {
            while (it.moveToNext()) points[it.getLong(0)] = Points(it.getInt(1), it.getInt(2), it.getDouble(3))
        }
        return db.query("SELECT id, startTime, startOdometer, endOdometer FROM trips ORDER BY startTime, id").use {
            buildList {
                while (it.moveToNext()) {
                    val p = points[it.getLong(0)]
                    add(
                        TripOdometer(
                            id = it.getLong(0),
                            startTime = it.getLong(1),
                            startOdometer = it.getDouble(2),
                            endOdometer = if (it.isNull(3)) null else it.getDouble(3),
                            maxPointOdometer = p?.maxOdometer ?: 0.0,
                            namedUnit = when {
                                p == null || p.miles + p.km == 0 -> null
                                p.miles > p.km -> MILES
                                else -> CarDistanceUnit.KM
                            },
                        )
                    )
                }
            }
        }
    }

    /** The figures worked out from the trip's distance, for its corrected distance. */
    private fun convertStats(db: SupportSQLiteDatabase, trip: TripOdometer, endInMiles: Double?) {
        val (oldDistance, bySpeed) = db.query(
            "SELECT totalDistance, energyConsumptionBySpeed FROM trip_stats WHERE tripId = ${trip.id}"
        ).use { if (it.moveToFirst()) it.getDouble(0) to it.getString(1) else return }
        val distance = endInMiles?.let { (it - trip.startOdometer) * KM_PER_MILE }?.takeIf { it > 0.0 }
            ?: (oldDistance * KM_PER_MILE)
        // By how much the distance grew. Not always a mile's worth: see endInMiles.
        val growth = if (oldDistance > 0.0 && distance > 0.0) distance / oldDistance else 1.0
        db.execSQL(
            "UPDATE trip_stats SET totalDistance = ?, avgSpeed = avgSpeed * ?, avgEfficiency = avgEfficiency / ?, " +
                "energyConsumptionBySpeed = ? WHERE tripId = ?",
            arrayOf<Any>(distance, growth, growth, perKm(bySpeed.orEmpty()), trip.id)
        )
    }

    /** A charge counts in the unit of the trip before it, or of the first trip. Returns how many changed. */
    private fun convertChargingSessions(
        db: SupportSQLiteDatabase,
        trips: List<TripOdometer>,
        units: Map<Long, Int>,
    ): Int {
        val inMiles = db.query("SELECT id, startTime FROM charging_sessions WHERE startOdometer > 0").use {
            buildList {
                while (it.moveToNext()) {
                    val startTime = it.getLong(1)
                    val trip = trips.lastOrNull { t -> t.startTime <= startTime } ?: trips.first()
                    if (units[trip.id] == MILES) add(it.getLong(0))
                }
            }
        }
        inMiles.forEach {
            db.execSQL("UPDATE charging_sessions SET startOdometer = startOdometer * $KM_PER_MILE WHERE id = ?", arrayOf<Any>(it))
        }
        return inMiles.size
    }

    /** A trip as stored up to v16: odometers in the car's unit, and the unit its points name, if any. */
    internal data class TripOdometer(
        val id: Long,
        val startTime: Long,
        val startOdometer: Double,
        val endOdometer: Double?,
        val maxPointOdometer: Double,
        val namedUnit: Int?,
    ) {
        /**
         * The end odometer, in miles. While the odometer stood still after a restart, a trip closed on
         * its start plus the distance worked out from speed — which is in km, so for these cars the end
         * landed past the last odometer reading. The reading is the one to keep.
         */
        fun endInMiles(): Double? = when {
            endOdometer == null -> null
            maxPointOdometer > startOdometer && endOdometer > maxPointOdometer + END_SLACK_MILES -> maxPointOdometer
            else -> endOdometer
        }
    }

    internal companion object {
        private const val SAMPLE_ROWS = 500L
        private const val END_SLACK_MILES = 1.0
        // The value ends at a comma or the closing brace, so 2 can't match 20.
        private const val IS_MILES =
            "(rawJson LIKE '%\"instrument_mileage_unit\":2,%' OR rawJson LIKE '%\"instrument_mileage_unit\":2}%')"
        private const val IS_KM =
            "(rawJson LIKE '%\"instrument_mileage_unit\":1,%' OR rawJson LIKE '%\"instrument_mileage_unit\":1}%')"

        /**
         * The unit each trip was recorded in; [trips] in start order. A trip whose points name none
         * (the database trim clears old rawJson, and early versions didn't record it) takes its
         * neighbour's: the next trip that names one, else the one before. Not miles, though, where its
         * odometer then runs ahead of that later trip's: the driver has switched from km since.
         */
        internal fun resolveTripUnits(trips: List<TripOdometer>): Map<Long, Int> {
            val units = HashMap<Long, Int>()
            var next: TripOdometer? = null
            for (trip in trips.asReversed()) {
                val named = trip.namedUnit
                if (named != null) {
                    units[trip.id] = named
                    next = trip
                    continue
                }
                val later = next ?: continue
                val end = trip.endOdometer ?: trip.startOdometer
                units[trip.id] =
                    if (later.namedUnit == MILES && end > later.startOdometer + END_SLACK_MILES) CarDistanceUnit.KM
                    else later.namedUnit ?: CarDistanceUnit.KM
            }
            // Those after the last trip that names a unit.
            var last: Int? = null
            for (trip in trips) {
                if (trip.namedUnit != null) last = trip.namedUnit
                else if (trip.id !in units) units[trip.id] = last ?: CarDistanceUnit.KM
            }
            return units
        }

        /** kWh/100 miles by speed bin, as Converters stores it, in kWh/100 km. */
        internal fun perKm(bySpeedJson: String): String {
            val old = runCatching { JSONObject(bySpeedJson) }.getOrNull() ?: return bySpeedJson
            val new = JSONObject()
            old.keys().forEach { bin ->
                old.optDouble(bin).takeIf { it.isFinite() }?.let { new.put(bin, it / KM_PER_MILE) }
            }
            return new.toString()
        }
    }
}
