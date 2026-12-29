package com.byd.tripstats.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import com.byd.tripstats.data.local.BydStatsDatabase
import com.byd.tripstats.data.local.TestDatabaseRule
import com.byd.tripstats.data.local.entity.ChargingSessionEntity
import com.byd.tripstats.data.local.entity.TripDataPointEntity
import com.byd.tripstats.data.local.entity.TripEntity
import com.byd.tripstats.data.local.entity.TripSegmentEntity
import com.byd.tripstats.data.preferences.PreferencesManager
import com.byd.tripstats.test.telemetry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Trips that end with the car still on (#45), closed by the repository against a database: a charge
 * at the end of the trip, and the time in P. Each resumes a trip recorded over the last half hour,
 * so nothing has to wait. The rules themselves are in TripCutTest.
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
class TripCutDatabaseTest {

    @get:Rule val dbRule = TestDatabaseRule()
    private lateinit var db: BydStatsDatabase
    private lateinit var repo: TripRepository
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = PreferencesManager(context)
    private val min = 60_000L
    private val now = System.currentTimeMillis()

    @Before fun setUp() {
        db = dbRule.db
        runBlocking { prefs.saveParkedTimeoutMinutes(0) }
    }

    @After fun tearDown() {
        if (::repo.isInitialized) repo.close()
        runBlocking { prefs.saveParkedTimeoutMinutes(0) }
        instance(null)
    }

    private fun instance(value: TripRepository?) = TripRepository::class.java.getDeclaredField("INSTANCE")
        .also { it.isAccessible = true }.set(null, value)

    /** A 10-minute, 10 km drive from 30 minutes ago, then in P for 20 minutes, the car on throughout. */
    private suspend fun recordedTrip(chargingFrom: Long? = null): Long {
        val start = now - 30 * min
        val id = db.tripDao().insertTrip(
            TripEntity(startTime = start, startOdometer = 1000.0, startSoc = 60.0, startSocPanel = 60.0,
                startTotalDischarge = 5000.0, isActive = true)
        )
        var t = start
        while (t <= now) {
            val driven = minOf((t - start).toDouble() / (10 * min), 1.0)
            val charged = chargingFrom?.let { ((t - it).coerceAtLeast(0L)).toDouble() / min } ?: 0.0
            val soc = 60.0 - 5 * driven + charged
            db.tripDataPointDao().insertDataPoint(
                TripDataPointEntity(tripId = id, timestamp = t, latitude = 38.0, longitude = 23.0, altitude = 50.0,
                    speed = if (driven < 1.0) 60.0 else 0.0, power = if (driven < 1.0) 12.0 else if (charged > 0) -60.0 else 1.0,
                    soc = soc, odometer = 1000.0 + 10 * driven, batteryTemp = 25.0,
                    // Standing still draws a little.
                    totalDischarge = 5000.0 + 2 * driven + (t - start - 10 * min).coerceAtLeast(0L).toDouble() / (100 * min),
                    gear = if (driven < 1.0) "D" else "P", isRegenerating = false, socPanel = soc.toInt())
            )
            t += 10_000L
        }
        for (s in 0 until 30) db.tripSegmentDao().insertSegment(
            TripSegmentEntity(tripId = id, startTime = start + s * min, endTime = start + (s + 1) * min, startLat = 38.0,
                startLon = 23.0, endLat = 38.0, endLon = 23.0, avgSpeed = 0.0, avgPower = 0.0, distance = 0.0, energyUsed = 0.0)
        )
        return id
    }

    private fun resume() {
        instance(null)
        repo = TripRepository.getInstance(context)
        repo.setAutoTripDetection(true)
        Thread.sleep(1500)
        assertTrue("the trip is resumed, not closed", repo.isInTrip.value)
    }

    private fun parked(soc: Double = 55.0) =
        telemetry(gear = "P", speed = 0.0, enginePower = 1, carOn = 1, odometer = 1010.0, soc = soc, totalDischarge = 5002.2)
            .copy(carReadsPark = true)

    @Test fun chargeAtTheEndIsNotPartOfTheTrip() = runBlocking {
        val plugIn = now - 15 * min
        val id = recordedTrip(chargingFrom = plugIn)
        db.chargingSessionDao().insertSession(
            ChargingSessionEntity(startTime = plugIn, socStart = 55.0, socStartPanel = 55.0, isActive = true)
        )
        resume()
        repo.processTelemetry(parked(soc = 70.0))
        Thread.sleep(600)
        repo.requestManualStop()
        Thread.sleep(1500)

        val trip = db.tripDao().getTripById(id)!!
        assertFalse(trip.isActive)
        assertEquals(plugIn, trip.endTime)
        assertEquals(1010.0, trip.endOdometer!!, 0.01)
        assertEquals(55.0, trip.endSoc!!, 0.2)
        assertEquals(55.0, trip.endSocPanel!!, 1.0)
        assertEquals(5002.05, trip.endTotalDischarge!!, 0.02)
        assertTrue(db.tripDataPointDao().getDataPointsForTripSync(id).all { it.timestamp <= plugIn })
        assertTrue(db.tripSegmentDao().getSegmentsForTripSync(id).all { it.endTime <= plugIn })
        assertNotNull(db.tripStatsDao().getStatsForTrip(id))
    }

    @Test fun withoutAChargeOrTheTimerTheTripGoesOn() = runBlocking {
        val id = recordedTrip()
        resume()
        parkedSince(now - 20 * min)
        repo.processTelemetry(parked())
        Thread.sleep(600)
        assertEquals(id, repo.currentTripId.value)
    }

    @Test fun timeInPEndsTheTripWhereItParkedAndTheNextOneStartsThere() = runBlocking {
        val putInP = now - 20 * min
        val id = recordedTrip()
        prefs.saveParkedTimeoutMinutes(10)
        resume()
        parkedSince(putInP)
        repo.processTelemetry(parked())
        Thread.sleep(1500)

        val first = db.tripDao().getTripById(id)!!
        assertFalse("ended by the time in P", first.isActive)
        assertFalse(repo.isInTrip.value)
        assertEquals(putInP, first.endTime)
        assertEquals(1010.0, first.endOdometer!!, 0.01)
        assertEquals(5002.0, first.endTotalDischarge!!, 0.02)

        // Still in P: no new trip. Pulling away: a new one, not reaching back over the first,
        // although the car's journey counter has both.
        repo.processTelemetry(parked())
        Thread.sleep(400)
        assertFalse(repo.isInTrip.value)
        val away = telemetry(gear = "D", speed = 0.0, enginePower = 1, carOn = 1, odometer = 1010.0, soc = 55.0, totalDischarge = 5002.2)
            .copy(currentJourneyDriveMileage = 10.0, currentJourneyDriveTime = 30.0)
        repo.processTelemetry(away)
        Thread.sleep(400)
        repo.processTelemetry(away.copy(speed = 12.0, enginePower = 15))
        Thread.sleep(1000)
        val second = db.tripDao().getActiveTrip()!!
        assertNotEquals(id, second.id)
        assertEquals(1010.0, second.startOdometer, 0.01)
        assertTrue(second.startTime >= first.endTime!!)
    }

    private fun parkedSince(at: Long) = TripRepository::class.java.getDeclaredField("parkedSinceMs")
        .also { it.isAccessible = true }.setLong(repo, at)
}
