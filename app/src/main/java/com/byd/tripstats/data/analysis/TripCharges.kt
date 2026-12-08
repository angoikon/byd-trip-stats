package com.byd.tripstats.data.analysis

import com.byd.tripstats.data.local.entity.ChargingSessionEntity
import com.byd.tripstats.data.local.entity.TripEntity

/**
 * One charging stop taken inside a trip. A trip stays open until the car is switched off or the
 * user stops it, so a charge taken with the car left on (DiLink-3: a DC charge without switching
 * off) lands inside it. The charge is still recorded as its own session; this is that session
 * seen from the trip's side.
 *
 * Several sessions with no driving between them are one stop (a charge that paused and resumed is
 * recorded as two sessions), so a stop spans from its first session's start to its last one's end.
 */
data class TripChargeStop(
    val startTime: Long,
    val endTime: Long,
    /** BMS SoC at plug-in and at unplug. */
    val socStart: Double,
    val socEnd: Double,
    /** Panel SoC at plug-in and at unplug; null where the session didn't record it. */
    val socStartPanel: Double?,
    val socEndPanel: Double?,
    /** Energy the pack gained, summed over the stop's sessions. */
    val kwhAdded: Double,
    val sessionIds: List<Long>,
) {
    val durationMs: Long get() = (endTime - startTime).coerceAtLeast(0L)
}

/**
 * A trip's SoC read leg by leg across its charging stops, in one SoC source (panel or BMS).
 * [legs] are the driven stretches: start → first plug-in, each unplug → next plug-in, last
 * unplug → end. [charged] is what the stops added, [used] what the driving took:
 * `start − end + charged`. A trip without stops has one leg and [charged] = 0.
 */
data class TripSocLegs(
    val legs: List<Pair<Double, Double>>,
    val used: Double,
    val charged: Double,
) {
    val stops: Int get() = legs.size - 1
}

/**
 * Which charging sessions happened inside which trip, and what that does to the trip's SoC and
 * time. Pure, shared by the app's screens, the trip-finished event and cost attribution; the web
 * companion carries a JavaScript copy (docs/pwa/index.html, `tripStops`) with the same rules.
 */
object TripCharges {

    /** A session that added less than this (percentage points) is no charge: a plug-in that
     *  never started, or a few seconds before the car stopped it. */
    const val MIN_ADDED_PCT = 1.0

    /** Sessions closer than this with no driving between them are one stop. */
    const val JOIN_MAX_GAP_MS = 15 * 60_000L

    /** Odometer movement that means the car was driven between two sessions. */
    const val JOIN_MAX_KM = 0.5

    /**
     * The charging stops inside [trip], in time order. A session counts when it is completed and
     * lies wholly within the trip: one that started in the trip but ran on after it closed (the
     * car was switched off while charging) is the next trip's business, not this one's.
     */
    fun stopsWithin(trip: TripEntity, sessions: List<ChargingSessionEntity>): List<TripChargeStop> {
        val end = trip.endTime ?: return emptyList()
        return join(sessions.filter { it.isCompleteWithin(trip.startTime, end) }.sortedBy { it.startTime })
    }

    /** [stopsWithin] for many trips at once, keyed by trip id; trips without stops are absent. */
    fun forTrips(trips: List<TripEntity>, sessions: List<ChargingSessionEntity>): Map<Long, List<TripChargeStop>> {
        val done = sessions.filter { !it.isActive && it.endTime != null && it.socEnd != null }
            .sortedBy { it.startTime }
        if (done.isEmpty()) return emptyMap()
        val starts = LongArray(done.size) { done[it].startTime }
        val result = HashMap<Long, List<TripChargeStop>>()
        for (trip in trips) {
            val end = trip.endTime ?: continue
            var i = lowerBound(starts, trip.startTime)
            val inside = ArrayList<ChargingSessionEntity>()
            while (i < done.size && done[i].startTime <= end) {
                if (done[i].isCompleteWithin(trip.startTime, end)) inside += done[i]
                i++
            }
            if (inside.isEmpty()) continue
            val stops = join(inside)
            if (stops.isNotEmpty()) result[trip.id] = stops
        }
        return result
    }

    /**
     * [trip]'s SoC leg by leg in the panel figures ([panel]) or the BMS ones. A stop without a
     * panel reading falls back to its BMS one. Null when the trip has no end SoC in that source.
     */
    fun socLegs(trip: TripEntity, stops: List<TripChargeStop>, panel: Boolean): TripSocLegs? {
        val start = if (panel) trip.startSocPanel else trip.startSoc
        val end = (if (panel) trip.endSocPanel else trip.endSoc) ?: return null
        val legs = ArrayList<Pair<Double, Double>>(stops.size + 1)
        var from = start
        var charged = 0.0
        for (s in stops) {
            val plugIn = if (panel) s.socStartPanel ?: s.socStart else s.socStart
            val unplug = if (panel) s.socEndPanel ?: s.socEnd else s.socEnd
            legs += from to plugIn
            charged += unplug - plugIn
            from = unplug
        }
        legs += from to end
        return TripSocLegs(legs = legs, used = start - end + charged, charged = charged)
    }

    /**
     * Time the trip spent charging, for subtracting from its driving time. Counted only where the
     * trip was recording ([pointTimes] closer together than [gapThresholdMs]): a gap is car-off
     * time, already subtracted through the trip's off-state duration — the charge that sits in
     * the seam of two merged trips, for one. Without points (trimmed away) the stops' own spans
     * stand in.
     */
    fun chargingDurationMs(pointTimes: List<Long>, stops: List<TripChargeStop>, gapThresholdMs: Long): Long {
        if (stops.isEmpty()) return 0L
        if (pointTimes.size < 2) return stops.sumOf { it.durationMs }
        var total = 0L
        for (i in 1 until pointTimes.size) {
            val a = pointTimes[i - 1]
            val b = pointTimes[i]
            if (b - a > gapThresholdMs || b <= a) continue
            for (s in stops) {
                val lo = maxOf(a, s.startTime)
                val hi = minOf(b, s.endTime)
                if (hi > lo) total += hi - lo
            }
        }
        return total
    }

    private fun ChargingSessionEntity.isCompleteWithin(start: Long, end: Long): Boolean {
        val e = endTime ?: return false
        return !isActive && socEnd != null && startTime >= start && e <= end
    }

    /** Joins sessions (sorted by start) with no driving between them, then drops the ones that
     *  added under [MIN_ADDED_PCT]. */
    private fun join(sorted: List<ChargingSessionEntity>): List<TripChargeStop> {
        val groups = ArrayList<MutableList<ChargingSessionEntity>>()
        for (s in sorted) {
            val group = groups.lastOrNull()
            val prev = group?.last()
            if (prev != null && sameStop(prev, s)) group.add(s) else groups += mutableListOf(s)
        }
        return groups.mapNotNull { g ->
            val first = g.first()
            val last = g.last()
            val socEnd = last.socEnd ?: return@mapNotNull null
            if (socEnd - first.socStart < MIN_ADDED_PCT) return@mapNotNull null
            TripChargeStop(
                startTime = first.startTime,
                endTime = last.endTime ?: return@mapNotNull null,
                socStart = first.socStart,
                socEnd = socEnd,
                socStartPanel = first.socStartPanel.takeIf { it > 0.0 },
                socEndPanel = last.socEndPanel?.takeIf { it > 0.0 },
                kwhAdded = g.sumOf { it.kwhAdded ?: 0.0 },
                sessionIds = g.map { it.id },
            )
        }
    }

    private fun sameStop(a: ChargingSessionEntity, b: ChargingSessionEntity): Boolean {
        val aEnd = a.endTime ?: return false
        if (b.startTime - aEnd > JOIN_MAX_GAP_MS) return false
        val oa = a.startOdometer
        val ob = b.startOdometer
        return oa == null || ob == null || ob - oa < JOIN_MAX_KM
    }

    private fun lowerBound(sorted: LongArray, key: Long): Int {
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sorted[mid] < key) lo = mid + 1 else hi = mid
        }
        return lo
    }
}
