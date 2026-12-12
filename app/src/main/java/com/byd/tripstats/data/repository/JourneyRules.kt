package com.byd.tripstats.data.repository

import com.byd.tripstats.data.local.entity.JourneyAutoStop
import com.byd.tripstats.data.local.entity.TripEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * When Trip 1 and Trip 2 stop by themselves, and what they add up to. Pure, so the rules are
 * tested without a database or a clock ([JourneyRepository] applies them).
 */
object JourneyRules {

    /** A drive that ends within this of where a round trip started brings it home. */
    const val BACK_RADIUS_M = 500.0

    /** ...once the car has been at least this far away, so an errand before leaving doesn't. */
    const val AWAY_M = 2_000.0

    /** The custom stop's longest choice, in days. */
    const val MAX_DAYS = 30

    /**
     * The midnight a journey started at [startMs] stops at: after the last of [days] calendar days,
     * the start day included, or after [weekendLastDay] (the start day itself when it is that day).
     * Null for a round trip, which stops where it started instead, and for a manual one.
     */
    fun stopAt(
        autoStop: JourneyAutoStop,
        days: Int,
        startMs: Long,
        zone: ZoneId,
        weekendLastDay: DayOfWeek,
    ): Long? {
        val startDay = Instant.ofEpochMilli(startMs).atZone(zone).toLocalDate()
        val lastDay = when (autoStop) {
            JourneyAutoStop.ROUND_TRIP, JourneyAutoStop.MANUAL -> return null
            JourneyAutoStop.DAYS -> startDay.plusDays(days.coerceIn(1, MAX_DAYS) - 1L)
            JourneyAutoStop.WEEKEND -> {
                var day = startDay
                while (day.dayOfWeek != weekendLastDay) day = day.plusDays(1)
                day
            }
        }
        return lastDay.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /** A drive, as far as a journey's end goes: when it started and when it ended (null while it goes on). */
    data class Drive(val startMs: Long, val endMs: Long?)

    /**
     * When a journey that stops at [stopAt] ended, from the drives across that moment, or null
     * while it hasn't: before [stopAt], and while a drive under way at [stopAt] goes on. That drive
     * finishes first and the journey ends with it. Worked out from the drives rather than the
     * clock, so it comes out the same when the app was asleep at midnight and settles it later.
     */
    fun timeStopEnd(stopAt: Long, now: Long, drives: List<Drive>): Long? {
        if (now < stopAt) return null
        val across = drives.filter { it.startMs < stopAt && (it.endMs == null || it.endMs > stopAt) }
        if (across.any { it.endMs == null }) return null
        return across.maxOfOrNull { it.endMs!! } ?: stopAt
    }

    /** Whether a drive that ended this far from a round trip's start brings it home. */
    fun backAtStart(farthestM: Double, endFromStartM: Double): Boolean =
        farthestM >= AWAY_M && endFromStartM <= BACK_RADIUS_M

    /** A position the car reported: 0,0 is the head unit's "none". */
    fun isPosition(lat: Double, lon: Double): Boolean =
        lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0 &&
            !(lat == 0.0 && lon == 0.0)

    /** Great-circle distance in metres. */
    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * asin(sqrt(max(0.0, minOf(1.0, a))))
    }

    /** What a journey's finished drives add up to, in metric units. */
    data class Totals(val distanceKm: Double, val drivingMs: Long, val energyKwh: Double, val drives: Int)

    /**
     * The finished [trips] that belong to a journey from [startMs] to [endMs], oldest first: every
     * one that was under way at some point in between, so the drive it was started in counts in full.
     * The card's totals and the export both take their drives from here, so they always agree.
     */
    fun drives(trips: List<TripEntity>, startMs: Long, endMs: Long): List<TripEntity> =
        trips.filter { trip ->
            !trip.isActive && trip.startTime <= endMs && (trip.endTime ?: trip.startTime) >= startMs
        }.sortedBy { it.startTime }

    /** What the drives of a journey from [startMs] to [endMs] add up to ([drives]). */
    fun totals(trips: List<TripEntity>, startMs: Long, endMs: Long): Totals {
        val inside = drives(trips, startMs, endMs)
        return Totals(
            distanceKm = inside.sumOf { it.distance ?: 0.0 },
            drivingMs = inside.sumOf { it.duration ?: 0L },
            energyKwh = inside.sumOf { it.energyConsumed ?: 0.0 },
            drives = inside.size,
        )
    }
}
