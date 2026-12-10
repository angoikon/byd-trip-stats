package com.byd.tripstats.ui.screens.tripdetail

import com.byd.tripstats.data.local.entity.TripDataPointEntity
import com.byd.tripstats.data.local.entity.TripEntity
import com.byd.tripstats.data.preferences.UnitSystem
import com.byd.tripstats.data.preferences.consumptionUnit
import com.byd.tripstats.data.preferences.convertDistance
import com.byd.tripstats.data.preferences.convertEfficiency
import com.byd.tripstats.data.preferences.distanceUnit
import com.byd.tripstats.util.altitudeAboveSeaLevel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/*
 * GPX and KML: a trip's route for other map apps. GPX (Strava, Komoot, OsmAnd, GPX viewers) keeps
 * every reading with its time, its height above sea level and the speed, and starts a new segment
 * where the recording stopped for a while. KML (Google Earth, Google My Maps) draws the route as a
 * line on the ground with a pin where it started and where it ended. Both hold one track per drive,
 * so Trip 1 or Trip 2 comes out as all of its drives. Readings without a position are left out, as
 * the JSON leaves them out. Names and descriptions are English, like the trip's summary.
 */

const val GPX_MIME_TYPE = "application/gpx+xml"
const val KML_MIME_TYPE = "application/vnd.google-earth.kml+xml"

/** One drive in a GPX or KML file: its name, a line about it, and its readings, oldest first. */
internal data class RouteTrack(
    val name: String,
    val description: String?,
    val points: List<TripDataPointEntity>,
)

/** A gap this long between two readings starts a new GPX segment: the recording stopped. */
internal const val ROUTE_SEGMENT_GAP_MS = 120_000L

/**
 * KML leaves out a reading this close to the last one it kept: a car standing still, whose GPS
 * wanders a few metres. Moving, a reading a second apart is 14 m at 50 km/h.
 */
internal const val KML_MIN_STEP_M = 5.0

private fun TripDataPointEntity.hasPosition(): Boolean =
    latitude.isFinite() && longitude.isFinite() &&
        (latitude != 0.0 || longitude != 0.0) &&
        abs(latitude) <= 90.0 && abs(longitude) <= 180.0

/** [points] with a position, split where [gapMs] or more passed between two of them. */
internal fun routeSegments(points: List<TripDataPointEntity>, gapMs: Long = ROUTE_SEGMENT_GAP_MS): List<List<TripDataPointEntity>> {
    val segments = mutableListOf<MutableList<TripDataPointEntity>>()
    var lastTime = Long.MIN_VALUE
    for (point in points) {
        if (!point.hasPosition()) continue
        if (segments.isEmpty() || point.timestamp - lastTime >= gapMs) segments.add(mutableListOf())
        segments.last().add(point)
        lastTime = point.timestamp
    }
    return segments
}

/** Metres between two positions, close enough for a few metres apart. */
private fun stepMetres(a: TripDataPointEntity, b: TripDataPointEntity): Double {
    val metresPerDegree = 111_195.0
    val dLat = (b.latitude - a.latitude) * metresPerDegree
    val dLon = (b.longitude - a.longitude) * metresPerDegree * cos((a.latitude + b.latitude) / 2.0 * PI / 180.0)
    return sqrt(dLat * dLat + dLon * dLon)
}

/** The positions KML draws: every one at least [minStepM] from the last kept, and the last one. */
internal fun kmlLinePoints(points: List<TripDataPointEntity>, minStepM: Double = KML_MIN_STEP_M): List<TripDataPointEntity> {
    val positioned = points.filter { it.hasPosition() }
    if (positioned.size <= 2) return positioned
    val kept = mutableListOf(positioned.first())
    for (point in positioned.subList(1, positioned.size - 1)) {
        if (stepMetres(kept.last(), point) >= minStepM) kept.add(point)
    }
    kept.add(positioned.last())
    return kept
}

/** Text for an XML element or attribute. Characters XML 1.0 can't hold are dropped. */
internal fun xmlEscape(s: String): String = buildString(s.length) {
    for (c in s) {
        when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            '\t', '\n', '\r' -> append(c)
            else -> if (c >= ' ') append(c)
        }
    }
}

private fun coord(value: Double): String = String.format(Locale.ROOT, "%.6f", value)

private val isoTime: DateTimeFormatter = DateTimeFormatter.ISO_INSTANT

// ── GPX ───────────────────────────────────────────────────────────────────────

internal fun Appendable.gpxStart(name: String, description: String?, timeMs: Long) {
    append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
    append("<gpx version=\"1.1\" creator=\"BYD Trip Stats\"")
    append(" xmlns=\"http://www.topografix.com/GPX/1/1\"")
    append(" xmlns:gpxtpx=\"http://www.garmin.com/xmlschemas/TrackPointExtension/v2\"")
    append(" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"")
    append(" xsi:schemaLocation=\"http://www.topografix.com/GPX/1/1 http://www.topografix.com/GPX/1/1/gpx.xsd\">\n")
    append("<metadata><name>").append(xmlEscape(name)).append("</name>")
    description?.let { append("<desc>").append(xmlEscape(it)).append("</desc>") }
    append("<time>").append(isoTime.format(Instant.ofEpochMilli(timeMs))).append("</time></metadata>\n")
}

/**
 * A drive as a GPX track: each reading with its time, its height above sea level (where the car
 * reported one; the GPS's own figure is above the ellipsoid) and its speed in m/s (Garmin's
 * TrackPointExtension, which most GPX apps read).
 */
internal fun Appendable.gpxTrack(track: RouteTrack) {
    append("<trk><name>").append(xmlEscape(track.name)).append("</name>")
    track.description?.let { append("<desc>").append(xmlEscape(it)).append("</desc>") }
    append('\n')
    for (segment in routeSegments(track.points)) {
        append("<trkseg>\n")
        for (point in segment) {
            append("<trkpt lat=\"").append(coord(point.latitude)).append("\" lon=\"").append(coord(point.longitude)).append("\">")
            val elevation = point.altitudeAboveSeaLevel
            if (point.altitude != 0.0 && elevation.isFinite()) {
                append("<ele>").append(String.format(Locale.ROOT, "%.1f", elevation)).append("</ele>")
            }
            append("<time>").append(isoTime.format(Instant.ofEpochMilli(point.timestamp))).append("</time>")
            if (point.speed.isFinite() && point.speed >= 0.0) {
                append("<extensions><gpxtpx:TrackPointExtension><gpxtpx:speed>")
                append(String.format(Locale.ROOT, "%.2f", point.speed / 3.6))
                append("</gpxtpx:speed></gpxtpx:TrackPointExtension></extensions>")
            }
            append("</trkpt>\n")
        }
        append("</trkseg>\n")
    }
    append("</trk>\n")
}

internal fun Appendable.gpxEnd() {
    append("</gpx>\n")
}

// ── KML ───────────────────────────────────────────────────────────────────────

internal fun Appendable.kmlStart(name: String, description: String?) {
    append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
    append("<kml xmlns=\"http://www.opengis.net/kml/2.2\">\n<Document>\n")
    append("<name>").append(xmlEscape(name)).append("</name>\n")
    description?.let { append("<description>").append(xmlEscape(it)).append("</description>\n") }
    // The app's azure (#2196F3), as KML writes colours: alpha, blue, green, red.
    append("<Style id=\"route\"><LineStyle><color>fff39621</color><width>5</width></LineStyle></Style>\n")
}

/**
 * A drive as KML: the route as one line on the ground, and a pin where it started and where it
 * ended, each with its time. A drive without two positions has no line, only its pins.
 */
internal fun Appendable.kmlTrack(track: RouteTrack, zone: ZoneId = ZoneId.systemDefault()) {
    val line = kmlLinePoints(track.points)
    if (line.isEmpty()) return
    val time = DateTimeFormatter.ofPattern("MMM dd, HH:mm", Locale.ENGLISH).withZone(zone)
    append("<Folder><name>").append(xmlEscape(track.name)).append("</name>\n")
    if (line.size >= 2) {
        append("<Placemark><name>").append(xmlEscape(track.name)).append("</name>")
        track.description?.let { append("<description>").append(xmlEscape(it)).append("</description>") }
        append("<styleUrl>#route</styleUrl><LineString><tessellate>1</tessellate><coordinates>\n")
        for (point in line) {
            append(coord(point.longitude)).append(',').append(coord(point.latitude)).append('\n')
        }
        append("</coordinates></LineString></Placemark>\n")
    }
    fun pin(label: String, point: TripDataPointEntity) {
        append("<Placemark><name>").append(label).append("</name>")
        append("<description>").append(xmlEscape(time.format(Instant.ofEpochMilli(point.timestamp)))).append("</description>")
        append("<TimeStamp><when>").append(isoTime.format(Instant.ofEpochMilli(point.timestamp))).append("</when></TimeStamp>")
        append("<Point><coordinates>").append(coord(point.longitude)).append(',').append(coord(point.latitude))
        append("</coordinates></Point></Placemark>\n")
    }
    pin("Start", line.first())
    if (line.size >= 2) pin("End", line.last())
    append("</Folder>\n")
}

internal fun Appendable.kmlEnd() {
    append("</Document>\n</kml>\n")
}

// ── What a drive's name and line say ────────────────────────────────────────

/** "25.1 km · 32 min · 6.20 kWh · 24.7 kWh/100km", in the user's units. */
internal fun routeSummaryLine(
    distanceKm: Double?,
    durationMs: Long?,
    energyKwh: Double?,
    consumptionKwhPer100km: Double?,
    unitSystem: UnitSystem,
): String = buildList {
    add(String.format(Locale.ROOT, "%.1f %s", unitSystem.convertDistance(distanceKm ?: 0.0), unitSystem.distanceUnit))
    val minutes = (durationMs ?: 0L).coerceAtLeast(0L) / 60_000L
    add(if (minutes >= 60) "${minutes / 60}h ${minutes % 60}min" else "${minutes}min")
    energyKwh?.takeIf { it.isFinite() }?.let { add(String.format(Locale.ROOT, "%.2f kWh", it)) }
    consumptionKwhPer100km?.takeIf { it.isFinite() && (distanceKm ?: 0.0) > 0.5 }?.let {
        add(String.format(Locale.ROOT, "%.1f %s", unitSystem.convertEfficiency(it), unitSystem.consumptionUnit))
    }
}.joinToString(" · ")

/** A trip's track: "Trip #965 · Dec 09, 2026 17:35" and its summary line. */
internal fun tripRouteTrack(
    trip: TripEntity,
    points: List<TripDataPointEntity>,
    unitSystem: UnitSystem,
    zone: ZoneId = ZoneId.systemDefault(),
): RouteTrack {
    val start = DateTimeFormatter.ofPattern("MMM dd, yyyy HH:mm", Locale.ENGLISH).withZone(zone)
        .format(Instant.ofEpochMilli(trip.startTime))
    return RouteTrack(
        name = "Trip #${trip.id} · $start",
        description = routeSummaryLine(trip.distance, trip.duration, trip.energyConsumed, trip.efficiency, unitSystem),
        points = points,
    )
}

/** A single trip as GPX. */
fun buildTripGpx(trip: TripEntity, points: List<TripDataPointEntity>, unitSystem: UnitSystem): String =
    buildString { writeTripGpx(this, trip, points, unitSystem) }

/** [buildTripGpx], written as it goes. */
fun writeTripGpx(out: Appendable, trip: TripEntity, points: List<TripDataPointEntity>, unitSystem: UnitSystem) {
    val track = tripRouteTrack(trip, points, unitSystem)
    out.gpxStart("BYD Trip Stats — ${track.name}", track.description, trip.startTime)
    out.gpxTrack(track)
    out.gpxEnd()
}

/** A single trip as KML. */
fun buildTripKml(trip: TripEntity, points: List<TripDataPointEntity>, unitSystem: UnitSystem): String =
    buildString { writeTripKml(this, trip, points, unitSystem) }

/** [buildTripKml], written as it goes. */
fun writeTripKml(out: Appendable, trip: TripEntity, points: List<TripDataPointEntity>, unitSystem: UnitSystem) {
    val track = tripRouteTrack(trip, points, unitSystem)
    out.kmlStart("BYD Trip Stats — ${track.name}", track.description)
    out.kmlTrack(track)
    out.kmlEnd()
}

// ── Trip 1 / Trip 2 ───────────────────────────────────────────────────────────

/** "Drive 3 · Dec 12, 14:05". */
private fun journeyDriveName(index: Int, trip: TripEntity, zone: ZoneId): String =
    "Drive ${index + 1} · " + DateTimeFormatter.ofPattern("MMM dd, HH:mm", Locale.ENGLISH).withZone(zone)
        .format(Instant.ofEpochMilli(trip.startTime))

private fun journeyRouteDescription(data: JourneyExportData, unitSystem: UnitSystem): String {
    val totals = journeyExportTotals(data.drives)
    return (if (totals.drives == 1) "1 drive · " else "${totals.drives} drives · ") + routeSummaryLine(
        totals.distanceKm, totals.drivingMs, totals.energyKwh, totals.consumptionKwhPer100km, unitSystem,
    )
}

/**
 * Trip 1 or Trip 2 as GPX: a track per drive. Each drive's readings are read and written one drive
 * at a time ([loadPoints]), as the journey's JSON does.
 */
internal suspend fun writeJourneyGpx(
    out: Appendable,
    name: String,
    data: JourneyExportData,
    unitSystem: UnitSystem,
    loadPoints: suspend (tripId: Long) -> List<TripDataPointEntity>,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    out.gpxStart("BYD Trip Stats — $name", journeyRouteDescription(data, unitSystem), data.journey.startTime)
    data.drives.forEachIndexed { index, trip ->
        out.gpxTrack(
            RouteTrack(
                name = journeyDriveName(index, trip, zone),
                description = routeSummaryLine(trip.distance, trip.duration, trip.energyConsumed, trip.efficiency, unitSystem),
                points = loadPoints(trip.id),
            )
        )
    }
    out.gpxEnd()
}

/** Trip 1 or Trip 2 as KML: a folder per drive, its line and its two pins. */
internal suspend fun writeJourneyKml(
    out: Appendable,
    name: String,
    data: JourneyExportData,
    unitSystem: UnitSystem,
    loadPoints: suspend (tripId: Long) -> List<TripDataPointEntity>,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    out.kmlStart("BYD Trip Stats — $name", journeyRouteDescription(data, unitSystem))
    data.drives.forEachIndexed { index, trip ->
        out.kmlTrack(
            RouteTrack(
                name = journeyDriveName(index, trip, zone),
                description = routeSummaryLine(trip.distance, trip.duration, trip.energyConsumed, trip.efficiency, unitSystem),
                points = loadPoints(trip.id),
            ),
            zone,
        )
    }
    out.kmlEnd()
}
