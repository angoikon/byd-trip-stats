package com.byd.tripstats.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Trip 1 or Trip 2 on the Essentials dashboard: a stretch of time the driver starts by hand (a
 * weekend away, a holiday) that gathers every drive recorded in it. It holds no figures of its
 * own: they are the trips between [startTime] and [endTime], so a stop worked out late (the app
 * asleep at midnight) or a resume loses nothing.
 *
 * Stored as plain columns, the enums by name, so the schema never depends on a converter. Any
 * change here needs a database version bump and a migration, even before a release (CLAUDE.md).
 */
@Entity(tableName = "journeys", indices = [Index(value = ["slot"])])
data class JourneyEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    /** 1 for Trip 1, 2 for Trip 2. A slot's newest row is the one the dashboard shows. */
    val slot: Int,
    val startTime: Long,
    /** When it ended; null while it runs. */
    val endTime: Long? = null,
    /** How it stops by itself: a [JourneyAutoStop] name. */
    val autoStop: String,
    /** For [JourneyAutoStop.DAYS]: how many calendar days, the start day included. */
    val days: Int = 0,
    /** For [JourneyAutoStop.WEEKEND] and [JourneyAutoStop.DAYS]: the midnight it stops at. */
    val stopAt: Long? = null,
    /** For [JourneyAutoStop.ROUND_TRIP]: where it started; null until a position is known. */
    val startLatitude: Double? = null,
    val startLongitude: Double? = null,
    /** For [JourneyAutoStop.ROUND_TRIP]: the farthest the car has been from the start, in metres. */
    val farthestM: Double = 0.0,
    /** How it ended: a [JourneyEnd] name; null while it runs. */
    val endReason: String? = null,
) {
    val isRunning: Boolean get() = endTime == null
    val autoStopKind: JourneyAutoStop get() = JourneyAutoStop.fromName(autoStop)
    val endKind: JourneyEnd? get() = endReason?.let { JourneyEnd.fromName(it) }
}

/** How a journey stops by itself, if it does. The driver can always stop it sooner. */
enum class JourneyAutoStop {
    /** When a drive ends back where the journey started, after having been away. */
    ROUND_TRIP,
    /** At midnight after the last day of the weekend (Sunday in most of Europe). */
    WEEKEND,
    /** At midnight after the last of [JourneyEntity.days] calendar days. */
    DAYS,
    /**
     * Never by itself: it runs until the driver stops it, as the car's own trip meters do. For a
     * stay longer than [com.byd.tripstats.data.repository.JourneyRules.MAX_DAYS], a one-way move
     * or a tally kept for months. Added after the others, so an older version reading it (a
     * restored backup) takes it for a round trip ([fromName]), which also has no time stop.
     */
    MANUAL;

    companion object {
        fun fromName(name: String): JourneyAutoStop = entries.firstOrNull { it.name == name } ?: ROUND_TRIP
    }
}

enum class JourneyEnd {
    /** Stopped by the driver. */
    MANUAL,
    /** A drive ended back where it started ([JourneyAutoStop.ROUND_TRIP]); it can be resumed. */
    BACK_AT_START,
    /** Its last day ran out ([JourneyAutoStop.WEEKEND], [JourneyAutoStop.DAYS]). */
    TIME;

    companion object {
        fun fromName(name: String): JourneyEnd? = entries.firstOrNull { it.name == name }
    }
}
