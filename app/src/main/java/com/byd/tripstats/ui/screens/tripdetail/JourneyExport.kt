package com.byd.tripstats.ui.screens.tripdetail

import com.byd.tripstats.data.backup.TelegramManager
import com.byd.tripstats.data.local.entity.JourneyEntity
import com.byd.tripstats.data.local.entity.TripDataPointEntity
import com.byd.tripstats.data.local.entity.TripEntity
import com.byd.tripstats.data.preferences.UnitSystem
import com.byd.tripstats.data.preferences.consumptionUnit
import com.byd.tripstats.data.preferences.convertDistance
import com.byd.tripstats.data.preferences.convertEfficiency
import com.byd.tripstats.data.preferences.convertSpeed
import com.byd.tripstats.data.preferences.distanceUnit
import com.byd.tripstats.data.preferences.speedUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.io.OutputStreamWriter
import java.io.Writer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Trip 1 or Trip 2 as its export sees it: the journey and its finished drives, oldest first, as
 * [com.byd.tripstats.data.repository.JourneyRules.drives] picks them, so the export holds the same
 * drives the card adds up. The drive under way is left out until it ends.
 */
data class JourneyExportData(
    val slot: Int,
    val journey: JourneyEntity,
    val drives: List<TripEntity>,
)

/**
 * A journey's figures, worked out as the Essentials card works them out (`journeyFigures`): the
 * average speed needs 10 s of driving and the consumption 0.5 km.
 */
internal data class JourneyExportTotals(
    val drives: Int,
    val distanceKm: Double,
    val drivingMs: Long,
    val energyKwh: Double,
    val avgSpeedKmh: Double?,
    val consumptionKwhPer100km: Double?,
)

internal fun journeyExportTotals(drives: List<TripEntity>): JourneyExportTotals {
    val distanceKm = drives.sumOf { it.distance ?: 0.0 }
    val drivingMs = drives.sumOf { it.duration ?: 0L }
    val energyKwh = drives.sumOf { it.energyConsumed ?: 0.0 }
    return JourneyExportTotals(
        drives = drives.size,
        distanceKm = distanceKm,
        drivingMs = drivingMs,
        energyKwh = energyKwh,
        avgSpeedKmh = if (drivingMs > 10_000L) distanceKm / (drivingMs / 3_600_000.0) else null,
        consumptionKwhPer100km = if (distanceKm > 0.5) energyKwh / distanceKm * 100.0 else null,
    )
}

private fun TripEntity.avgSpeedKmh(): Double? {
    val ms = duration ?: return null
    return if (ms > 10_000L) (distance ?: 0.0) / (ms / 3_600_000.0) else null
}

private fun TripEntity.consumptionKwhPer100km(): Double? =
    efficiency?.takeIf { (distance ?: 0.0) > 0.5 && it.isFinite() }

// ── Summary (clipboard) ──────────────────────────────────────────────────────

/**
 * The journey as text, in the user's units: its period, what its drives add up to, then a line for
 * each drive. English, like a single trip's summary ([copyTripSummaryToClipboard]).
 */
fun buildJourneySummary(
    name: String,
    data: JourneyExportData,
    unitSystem: UnitSystem,
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
): String = buildString {
    val totals = journeyExportTotals(data.drives)
    val dateTime = DateTimeFormatter.ofPattern("MMM dd, yyyy HH:mm", locale).withZone(zone)
    val shortDateTime = DateTimeFormatter.ofPattern("MMM dd, HH:mm", locale).withZone(zone)
    fun distance(km: Double) = String.format(locale, "%.1f %s", unitSystem.convertDistance(km), unitSystem.distanceUnit)
    fun consumption(kwhPer100km: Double?) = kwhPer100km
        ?.let { String.format(locale, "%.1f %s", unitSystem.convertEfficiency(it), unitSystem.consumptionUnit) }
        ?: "—"

    appendLine("🚗 BYD Trip Stats — $name")
    appendLine("")
    val start = dateTime.format(Instant.ofEpochMilli(data.journey.startTime))
    val end = data.journey.endTime
    appendLine(if (end == null) "📅 Since $start" else "📅 $start → ${dateTime.format(Instant.ofEpochMilli(end))}")
    appendLine("🚙 Drives: ${totals.drives}")
    appendLine("🛣️ Distance: ${distance(totals.distanceKm)}")
    appendLine("⏱️ Driving time: ${formatJourneyDuration(totals.drivingMs)}")
    appendLine("⚡ Energy: ${String.format(locale, "%.2f", totals.energyKwh)} kWh")
    appendLine("🌿 Consumption: ${consumption(totals.consumptionKwhPer100km)}")
    totals.avgSpeedKmh?.let {
        appendLine("🏁 Avg speed: ${String.format(locale, "%.0f", unitSystem.convertSpeed(it))} ${unitSystem.speedUnit}")
    }
    if (data.drives.isNotEmpty()) {
        appendLine("")
        data.drives.forEachIndexed { index, trip ->
            append("${index + 1}. ${shortDateTime.format(Instant.ofEpochMilli(trip.startTime))}")
            append(" · ${distance(trip.distance ?: 0.0)}")
            append(" · ${formatJourneyDuration(trip.duration ?: 0L)}")
            append(" · ${String.format(locale, "%.2f", trip.energyConsumed ?: 0.0)} kWh")
            appendLine(" · ${consumption(trip.consumptionKwhPer100km())}")
        }
    }
}.trimEnd()

private fun formatJourneyDuration(ms: Long): String {
    val minutesTotal = ms.coerceAtLeast(0L) / 60_000L
    val hours = minutesTotal / 60
    val minutes = minutesTotal % 60
    return if (hours > 0) "${hours}h ${minutes}min" else "${minutes}min"
}

// ── Drives (CSV) ─────────────────────────────────────────────────────────────

/**
 * One row per drive, for a spreadsheet. Metric with the unit in each column's name, and a full stop
 * for the decimals whatever the phone's language, like the trip CSV. A panel SoC the car never
 * reported is left empty.
 */
fun buildJourneyDrivesCsv(data: JourneyExportData, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
    val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT).withZone(zone)
    fun num(value: Double?, decimals: Int): String =
        value?.takeIf { it.isFinite() }?.let { String.format(Locale.ROOT, "%.${decimals}f", it) } ?: ""
    appendLine(
        listOf(
            "drive", "tripId", "start", "end",
            "distanceKm", "drivingTimeMin", "energyKwh", "consumptionKwhPer100km",
            "avgSpeedKmh", "maxSpeedKmh",
            "startSocPercent", "endSocPercent", "startSocPanelPercent", "endSocPanelPercent",
            "startOdometerKm", "endOdometerKm",
        ).joinToString(",")
    )
    data.drives.forEachIndexed { index, trip ->
        appendLine(
            listOf(
                (index + 1).toString(),
                trip.id.toString(),
                time.format(Instant.ofEpochMilli(trip.startTime)),
                trip.endTime?.let { time.format(Instant.ofEpochMilli(it)) } ?: "",
                num(trip.distance, 2),
                num(trip.duration?.let { it / 60_000.0 }, 1),
                num(trip.energyConsumed, 3),
                num(trip.consumptionKwhPer100km(), 1),
                num(trip.avgSpeedKmh(), 1),
                num(trip.maxSpeed, 1),
                num(trip.startSoc, 1),
                num(trip.endSoc, 1),
                num(trip.startSocPanel.takeIf { it > 0.0 }, 0),
                num(trip.endSocPanel?.takeIf { trip.startSocPanel > 0.0 }, 0),
                num(trip.startOdometer, 1),
                num(trip.endOdometer, 1),
            ).joinToString(",") { csvEscape(it) }
        )
    }
}

// ── Every drive with its readings (JSON, and the HTML viewer) ────────────────

/**
 * The trip export's reading columns, each with its place in [exportValues], without the raw
 * telemetry blob, which only a single trip's export carries.
 */
private val journeyPointColumns = tripExportColumns.withIndex().filter { it.value != "rawJson" }

/** A JSON value. A string's `<` is escaped, so the JSON can sit inside the HTML's `<script>`. */
private fun journeyJson(value: Any?): String = when (value) {
    null -> "null"
    is Boolean -> value.toString()
    is Double -> if (value.isFinite()) value.toString() else "null"
    is Float -> if (value.isFinite()) value.toString() else "null"
    is Number -> value.toString()
    else -> "\"" + jsonEscape(value.toString()).replace("<", "\\u003c") + "\""
}

private fun Appendable.jsonField(name: String, value: Any?, last: Boolean = false): Appendable =
    append('"').append(name).append("\":").append(journeyJson(value)).append(if (last) "" else ",")

/**
 * The journey as JSON: `{"journey": {…}, "drives": [{…, "dataPoints": […]}, …]}`, which the trip
 * viewer recognises by its `drives`. Metric, like a single trip's JSON. Each drive's readings are
 * read and written one drive at a time ([loadPoints]), so a long holiday never sits in memory whole.
 * Readings without a position are left out, as a single trip's JSON leaves them out.
 */
internal suspend fun writeJourneyJson(
    out: Appendable,
    name: String,
    data: JourneyExportData,
    loadPoints: suspend (tripId: Long) -> List<TripDataPointEntity>,
) {
    val totals = journeyExportTotals(data.drives)
    out.append("{\"journey\":{")
    out.jsonField("name", name)
    out.jsonField("slot", data.slot)
    out.jsonField("startTime", data.journey.startTime)
    out.jsonField("endTime", data.journey.endTime)
    out.jsonField("running", data.journey.isRunning)
    out.jsonField("drives", totals.drives)
    out.jsonField("distance", totals.distanceKm)
    out.jsonField("duration", totals.drivingMs)
    out.jsonField("energyConsumed", totals.energyKwh)
    out.jsonField("consumption", totals.consumptionKwhPer100km)
    out.jsonField("avgSpeed", totals.avgSpeedKmh, last = true)
    out.append("},\n\"drives\":[")
    data.drives.forEachIndexed { index, trip ->
        out.append(if (index == 0) "\n{" else ",\n{")
        out.jsonField("tripId", trip.id)
        out.jsonField("startTime", trip.startTime)
        out.jsonField("endTime", trip.endTime)
        out.jsonField("distance", trip.distance)
        out.jsonField("startOdometer", trip.startOdometer)
        out.jsonField("endOdometer", trip.endOdometer)
        out.jsonField("duration", trip.duration)
        out.jsonField("consumption", trip.consumptionKwhPer100km())
        out.jsonField("energyConsumed", trip.energyConsumed)
        out.jsonField("maxSpeed", trip.maxSpeed)
        out.jsonField("maxPower", trip.maxPower)
        out.jsonField("startSoc", trip.startSoc)
        out.jsonField("endSoc", trip.endSoc)
        out.jsonField("startSocPanel", trip.startSocPanel.takeIf { it > 0.0 })
        out.jsonField("endSocPanel", trip.endSocPanel?.takeIf { trip.startSocPanel > 0.0 })
        out.append("\"dataPoints\":[")
        var first = true
        for (point in loadPoints(trip.id)) {
            if (point.latitude == 0.0 && point.longitude == 0.0) continue
            out.append(if (first) "\n{" else ",\n{")
            first = false
            val values = point.exportValues()
            journeyPointColumns.forEachIndexed { i, column ->
                out.jsonField(column.value, values[column.index], last = i == journeyPointColumns.lastIndex)
            }
            out.append('}')
        }
        out.append("]}")
    }
    out.append("\n]}\n")
}

/**
 * The trip viewer with the journey inside it, as a single trip's HTML export embeds its trip
 * ([buildTripEmbeddedHtml]): double-click it and every drive opens on one map, in [unitSystem].
 */
internal suspend fun writeJourneyHtml(
    out: Appendable,
    viewerTemplate: String,
    name: String,
    data: JourneyExportData,
    unitSystem: UnitSystem,
    loadPoints: suspend (tripId: Long) -> List<TripDataPointEntity>,
) {
    val headEnd = viewerTemplate.indexOf("</head>")
    if (headEnd < 0) throw IOException("The trip viewer has no </head>")
    out.append(viewerTemplate, 0, headEnd)
    out.append("<script>window.__embeddedTrip = ")
    writeJourneyJson(out, name, data, loadPoints)
    out.append(";</script>\n")
    writeViewerUnits(out, unitSystem)
    out.append(viewerTemplate, headEnd, viewerTemplate.length)
}

// ── Saving and sending ───────────────────────────────────────────────────────

/**
 * Runs the exports. Not the dialog's scope: closing the dialog mustn't stop a file half-written,
 * as a trip's Telegram send isn't stopped either.
 */
internal val JourneyExportScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** "trip1_2026-12-12_1765530000000.csv": which Trip, the day it started, and when it was exported. */
internal fun journeyExportFileName(data: JourneyExportData, extension: String, zone: ZoneId = ZoneId.systemDefault()): String {
    val day = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT).withZone(zone)
        .format(Instant.ofEpochMilli(data.journey.startTime))
    return "trip${data.slot}_${day}_${System.currentTimeMillis()}.$extension"
}

/**
 * Writes a file into Download as it is produced, without holding it in memory. A file that fails
 * half-way is removed rather than left behind cut short.
 */
internal suspend fun saveJourneyFileToDownloads(
    context: android.content.Context,
    fileName: String,
    mimeType: String,
    write: suspend (Writer) -> Unit,
) = withContext(Dispatchers.IO) {
    val values = android.content.ContentValues().apply {
        put(android.provider.MediaStore.Downloads.DISPLAY_NAME, fileName)
        put(android.provider.MediaStore.Downloads.MIME_TYPE, mimeType)
        put(android.provider.MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
        put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ?: throw IOException("Could not create file in Download")
    try {
        val stream = resolver.openOutputStream(uri) ?: throw IOException("Could not open output stream")
        BufferedWriter(OutputStreamWriter(stream, Charsets.UTF_8), 64 * 1024).use { writer ->
            write(writer)
        }
        values.clear()
        values.put(android.provider.MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    } catch (t: Throwable) {
        runCatching { resolver.delete(uri, null, null) }
        throw t
    }
}

/**
 * Writes the file into the cache and sends it to the linked Telegram chat, then removes it. Returns
 * what to tell the user; the failure text is TelegramManager's own, which never carries the token.
 */
internal suspend fun sendJourneyFileToTelegram(
    context: android.content.Context,
    telegram: TelegramManager,
    fileName: String,
    caption: String,
    write: suspend (Writer) -> Unit,
): String = withContext(Dispatchers.IO) {
    val tempFile = File(context.cacheDir, fileName)
    try {
        tempFile.bufferedWriter(Charsets.UTF_8).use { writer -> write(writer) }
        telegram.sendFile(tempFile, caption)
        when (val state = telegram.state.value) {
            is TelegramManager.TelegramState.Success -> "Sent to Telegram ✓"
            is TelegramManager.TelegramState.Error -> "Telegram send failed: ${state.message}"
            else -> "Telegram send finished."
        }
    } finally {
        tempFile.delete()
    }
}
