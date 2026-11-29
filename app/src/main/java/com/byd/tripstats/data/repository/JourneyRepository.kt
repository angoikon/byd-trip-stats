package com.byd.tripstats.data.repository

import android.content.Context
import android.content.res.Resources
import com.byd.tripstats.data.local.BydStatsDatabase
import com.byd.tripstats.data.local.entity.JourneyAutoStop
import com.byd.tripstats.data.local.entity.JourneyEnd
import com.byd.tripstats.data.local.entity.JourneyEntity
import com.byd.tripstats.util.DiagLog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.DayOfWeek
import java.time.ZoneId
import java.util.Locale

/**
 * Trip 1 and Trip 2 ([JourneyEntity]): starting, stopping and resuming them, and the stops they
 * make by themselves ([JourneyRules]). Those are settled whenever a drive ends ([onTripClosed]),
 * every minute while the app runs ([settle], from TripRepository's watchdog) and when the
 * dashboard opens. Each works out the end from the recorded drives, not from when it runs, so a
 * stop due while the app was asleep comes out the same.
 */
class JourneyRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val database = BydStatsDatabase.getDatabase(appContext)
    private val journeyDao = database.journeyDao()
    private val tripDao = database.tripDao()
    private val dataPointDao = database.tripDataPointDao()
    private val prefs = appContext.getSharedPreferences("journeys", Context.MODE_PRIVATE)
    private val mutex = Mutex()

    private val _shownSlot = MutableStateFlow(prefs.getInt("shown_slot", 0).coerceIn(0, SLOTS.last()))
    /**
     * Which trip the Essentials card shows: 0 for the current trip, else a slot. Kept across
     * restarts, so a holiday's Trip 1 is still there after every switch-on.
     */
    val shownSlot: StateFlow<Int> = _shownSlot.asStateFlow()

    fun showSlot(slot: Int) {
        val clean = slot.coerceIn(0, SLOTS.last())
        prefs.edit().putInt("shown_slot", clean).apply()
        _shownSlot.value = clean
    }

    /** Each slot's newest journey; a slot that has never run has none. */
    val latestPerSlot: Flow<List<JourneyEntity>> = journeyDao.observeLatestPerSlot()

    /** How a journey will stop, chosen before it starts (and changeable while it runs). */
    data class Choice(val autoStop: JourneyAutoStop, val days: Int)

    private val _choices = MutableStateFlow(SLOTS.associateWith { readChoice(it) })
    /** Each slot's choice, for its next start; a running journey's own is on its row. */
    val choices: StateFlow<Map<Int, Choice>> = _choices.asStateFlow()

    private fun readChoice(slot: Int) = Choice(
        JourneyAutoStop.fromName(prefs.getString("slot${slot}_auto_stop", null) ?: JourneyAutoStop.ROUND_TRIP.name),
        prefs.getInt("slot${slot}_days", DEFAULT_DAYS).coerceIn(1, JourneyRules.MAX_DAYS),
    )

    /**
     * Sets how [slot] stops. A running journey takes it at once, its stop worked out again from
     * its own start; one whose new stop has already passed is settled at the next check.
     */
    suspend fun setChoice(slot: Int, choice: Choice) {
        val clean = choice.copy(days = choice.days.coerceIn(1, JourneyRules.MAX_DAYS))
        prefs.edit()
            .putString("slot${slot}_auto_stop", clean.autoStop.name)
            .putInt("slot${slot}_days", clean.days)
            .apply()
        _choices.value = _choices.value + (slot to clean)
        mutex.withLock {
            val running = journeyDao.getLatest(slot)?.takeIf { it.isRunning } ?: return
            journeyDao.update(
                running.copy(
                    autoStop = clean.autoStop.name,
                    days = clean.days,
                    stopAt = stopAtFor(clean, running.startTime),
                )
            )
        }
    }

    /**
     * Starts [slot] now, from where the car is ([latitude], [longitude]; a round trip without a
     * position takes the first drive's start instead). Does nothing while it already runs.
     */
    suspend fun start(slot: Int, nowMs: Long, latitude: Double?, longitude: Double?) = mutex.withLock {
        if (journeyDao.getLatest(slot)?.isRunning == true) return@withLock
        val choice = _choices.value[slot] ?: Choice(JourneyAutoStop.ROUND_TRIP, DEFAULT_DAYS)
        val known = latitude != null && longitude != null && JourneyRules.isPosition(latitude, longitude)
        val id = journeyDao.insert(
            JourneyEntity(
                slot = slot,
                startTime = nowMs,
                autoStop = choice.autoStop.name,
                days = choice.days,
                stopAt = stopAtFor(choice, nowMs),
                startLatitude = latitude.takeIf { known },
                startLongitude = longitude.takeIf { known },
            )
        )
        DiagLog.event(appContext, TAG, "journey start id=$id slot=$slot autoStop=${choice.autoStop} days=${choice.days} position=${if (known) "yes" else "no"}")
    }

    suspend fun stop(slot: Int, nowMs: Long) = mutex.withLock {
        val running = journeyDao.getLatest(slot)?.takeIf { it.isRunning } ?: return@withLock
        end(running, nowMs, JourneyEnd.MANUAL)
    }

    /** Takes back a round trip's stop at home (an errand before leaving, something forgotten). */
    suspend fun resume(slot: Int) = mutex.withLock {
        val ended = journeyDao.getLatest(slot)?.takeIf { it.endKind == JourneyEnd.BACK_AT_START } ?: return@withLock
        journeyDao.update(ended.copy(endTime = null, endReason = null))
        DiagLog.event(appContext, TAG, "journey resume id=${ended.id} slot=$slot")
    }

    /** Ends every running journey whose last day has run out. */
    suspend fun settle(nowMs: Long) = mutex.withLock { settleLocked(nowMs) }

    private suspend fun settleLocked(nowMs: Long) {
        for (journey in journeyDao.getRunning()) {
            val stopAt = journey.stopAt ?: continue
            if (nowMs < stopAt) continue
            val drives = tripDao.getTripsAcross(stopAt).map { JourneyRules.Drive(it.startTime, it.endTime) }
            val endMs = JourneyRules.timeStopEnd(stopAt, nowMs, drives) ?: continue
            end(journey, endMs, JourneyEnd.TIME)
        }
    }

    /**
     * A drive has ended: a round trip it brought home stops with it, and a stop that waited for it
     * (a drive under way at midnight) is settled.
     */
    suspend fun onTripClosed(tripId: Long, nowMs: Long) = mutex.withLock {
        val trip = tripDao.getTripById(tripId) ?: return@withLock
        val tripEnd = trip.endTime ?: return@withLock
        val roundTrips = journeyDao.getRunning().filter {
            it.autoStopKind == JourneyAutoStop.ROUND_TRIP && tripEnd >= it.startTime
        }
        if (roundTrips.isNotEmpty()) {
            val positions = dataPointDao.getDataPointsForTripSync(tripId)
                .filter { JourneyRules.isPosition(it.latitude, it.longitude) }
            if (positions.isNotEmpty()) {
                for (journey in roundTrips) {
                    val startLat = journey.startLatitude ?: positions.first().latitude
                    val startLon = journey.startLongitude ?: positions.first().longitude
                    val farthest = maxOf(
                        journey.farthestM,
                        positions.maxOf { JourneyRules.distanceM(startLat, startLon, it.latitude, it.longitude) },
                    )
                    val last = positions.last()
                    val endFromStart = JourneyRules.distanceM(startLat, startLon, last.latitude, last.longitude)
                    val updated = journey.copy(startLatitude = startLat, startLongitude = startLon, farthestM = farthest)
                    if (JourneyRules.backAtStart(farthest, endFromStart)) {
                        end(updated, tripEnd, JourneyEnd.BACK_AT_START)
                        DiagLog.event(
                            appContext, TAG,
                            "journey ${journey.id} back at start: trip $tripId ended ${endFromStart.toInt()} m " +
                                "from the start, farthest ${farthest.toInt()} m"
                        )
                    } else {
                        journeyDao.update(updated)
                    }
                }
            }
        }
        settleLocked(nowMs)
    }

    private suspend fun end(journey: JourneyEntity, endMs: Long, reason: JourneyEnd) {
        journeyDao.update(journey.copy(endTime = maxOf(endMs, journey.startTime), endReason = reason.name))
        DiagLog.event(appContext, TAG, "journey end id=${journey.id} slot=${journey.slot} via=$reason")
    }

    private fun stopAtFor(choice: Choice, startMs: Long): Long? =
        JourneyRules.stopAt(choice.autoStop, choice.days, startMs, ZoneId.systemDefault(), weekendLastDay())

    companion object {
        private const val TAG = "JourneyRepository"
        val SLOTS = listOf(1, 2)
        const val DEFAULT_DAYS = 3

        /**
         * The last day of the weekend where the car is: Sunday in most of Europe, Saturday where
         * the weekend is Friday and Saturday (Israel, most of the Gulf). From the system's region
         * rather than the app's language, which needn't name one. Android's ICU knows each.
         */
        internal fun weekendLastDay(): DayOfWeek = runCatching {
            val region = Resources.getSystem().configuration.locales[0].country
                .ifEmpty { Locale.getDefault().country }
                .ifEmpty { "001" }
            val cease = android.icu.util.Calendar.getWeekDataForRegion(region).weekendCease
            // ICU counts SUNDAY = 1 … SATURDAY = 7.
            DayOfWeek.SUNDAY.plus((cease - 1).toLong())
        }.getOrDefault(DayOfWeek.SUNDAY)

        @Volatile private var INSTANCE: JourneyRepository? = null

        fun getInstance(context: Context): JourneyRepository =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: JourneyRepository(context.applicationContext).also { INSTANCE = it }
            }
    }
}
