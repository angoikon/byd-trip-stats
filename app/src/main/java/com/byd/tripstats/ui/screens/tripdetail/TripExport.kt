package com.byd.tripstats.ui.screens.tripdetail

import android.util.Log
import com.byd.tripstats.data.analysis.TripChargeStop
import com.byd.tripstats.data.analysis.TripCharges
import com.byd.tripstats.data.backup.TelegramManager
import com.byd.tripstats.data.local.entity.TripDataPointEntity
import com.byd.tripstats.data.local.entity.TripEntity
import com.byd.tripstats.data.preferences.PreferencesManager
import com.byd.tripstats.data.preferences.SocSource
import com.byd.tripstats.data.preferences.UnitSystem
import com.byd.tripstats.data.preferences.consumptionUnit
import com.byd.tripstats.data.preferences.convertDistance
import com.byd.tripstats.data.preferences.convertEfficiency
import com.byd.tripstats.data.preferences.convertSpeed
import com.byd.tripstats.data.preferences.distanceUnit
import com.byd.tripstats.data.preferences.speedUnit
import com.byd.tripstats.ui.components.tripSocLegsFull
import com.byd.tripstats.util.altitudeAboveSeaLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.abs

// Copy summary to clipboard
fun copyTripSummaryToClipboard(
    context: android.content.Context,
    trip: TripEntity,
    unitSystem: UnitSystem = UnitSystem.METRIC,
    socSource: SocSource = SocSource.PANEL,
    /** Charges taken inside the trip (see TripCharges). */
    chargeStops: List<TripChargeStop> = emptyList()
) {
    val legs = chargeStops.takeIf { it.isNotEmpty() }
        ?.let { TripCharges.socLegs(trip, it, panel = socSource == SocSource.PANEL) }
    val summary = buildString {
        appendLine("🚗 BYD Trip Stats")
        appendLine("")
        appendLine("📅 Date: ${formatTimestampExport(trip.startTime)}")
        appendLine("🛣️ Distance: ${String.format("%.1f", unitSystem.convertDistance(trip.distance ?: 0.0))} ${unitSystem.distanceUnit}")
        appendLine("⏱️ Duration: ${formatDurationExport(trip.duration ?: 0)}" +
            if (trip.chargingDurationMs > 0L)
                " (car on ${formatDurationExport(trip.carOnDuration ?: 0)}, charging ${formatDurationExport(trip.chargingDurationMs)})"
            else "")
        appendLine("⚡ Energy: ${String.format("%.2f", trip.energyConsumed ?: 0.0)} kWh")
        appendLine("🌿 Consumption: ${String.format("%.1f", unitSystem.convertEfficiency(trip.efficiency ?: 0.0))} ${unitSystem.consumptionUnit}")
        if (legs != null) {
            val dp = if (socSource == SocSource.PANEL) 0 else 1
            val label = if (socSource == SocSource.PANEL) "Panel" else "BMS"
            appendLine("🔋 SoC ($label): ${tripSocLegsFull(legs, dp)} " +
                "(${String.format("%.${dp}f", legs.used)}% used, +${String.format("%.${dp}f", legs.charged)}% charged)")
        } else if (socSource == SocSource.PANEL) {
            appendLine("🔋 SoC (Panel): ${trip.startSocPanel.toInt()}% → ${trip.endSocPanel?.toInt() ?: 0}%")
        } else {
            appendLine("🔋 SoC (BMS): ${String.format("%.1f", trip.startSoc)}% → ${String.format("%.1f", trip.endSoc ?: 0.0)}%")
        }
        appendLine("⚡ Max Power: ${trip.maxPower.toInt()} kW")
        appendLine("🔋 Max Regen: ${abs(trip.maxRegenPower).toInt()} kW")
        appendLine("🏎️ Max Speed: ${unitSystem.convertSpeed(trip.maxSpeed).toInt()} ${unitSystem.speedUnit}")
    }

    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    val clip = android.content.ClipData.newPlainText("Trip Summary", summary)
    clipboard.setPrimaryClip(clip)

    android.widget.Toast.makeText(
        context,
        "Trip summary copied to clipboard!",
        android.widget.Toast.LENGTH_SHORT
    ).show()
}

internal fun csvEscape(value: Any?): String {
    val s = value?.toString() ?: ""
    return if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
        "\"${s.replace("\"", "\"\"")}\""
    } else s
}

internal fun jsonEscape(s: String): String = buildString {
    for (c in s) when (c) {
        '\\' -> append("\\\\")
        '"'  -> append("\\\"")
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        '\t' -> append("\\t")
        '\b' -> append("\\b")
        '\u000C' -> append("\\f")
        else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
    }
}

internal fun TripDataPointEntity.exportValues(): List<Any> = listOf(
    timestamp, latitude, longitude, altitude,
    speed, power, soc,
    odometer, batteryTemp, totalDischarge,
    gear, isRegenerating,
    engineSpeedFront, engineSpeedRear,
    electricDrivingRangeKm,
    tyrePressureLF, tyrePressureRF, tyrePressureLR, tyrePressureRR,
    soh,
    batteryTotalVoltage, battery12vVoltage,
    batteryCellVoltageMax, batteryCellVoltageMin,
    socPanel,
    tyreTempLF, tyreTempRF, tyreTempLR, tyreTempRR,
    altitudeAboveSeaLevel,
    rawJson,
)

// "altitude" stays the GPS reading, because replaying an export feeds it back in as one. New columns
// go before rawJson, so no column that a spreadsheet already reads moves.
internal val tripExportColumns = listOf(
    "timestamp", "latitude", "longitude", "altitude",
    "speed", "power", "soc",
    "odometer", "batteryTemp", "totalDischarge",
    "gear", "isRegenerating",
    "engineSpeedFront", "engineSpeedRear",
    "electricDrivingRangeKm",
    "tyrePressureLF", "tyrePressureRF", "tyrePressureLR", "tyrePressureRR",
    "soh",
    "batteryTotalVoltage", "battery12vVoltage",
    "batteryCellVoltageMax", "batteryCellVoltageMin",
    "socPanel",
    "tyreTempLF", "tyreTempRF", "tyreTempLR", "tyreTempRR",
    "altitudeAboveSeaLevel",
    "rawJson",
)

fun buildTripCsv(
    dataPoints: List<TripDataPointEntity>
): String = buildString { writeTripCsv(this, dataPoints) }

/** [buildTripCsv], written as it goes: a long trip's CSV never sits in memory whole. */
fun writeTripCsv(out: Appendable, dataPoints: List<TripDataPointEntity>) {
    out.appendLine(tripExportColumns.joinToString(","))
    dataPoints.forEach { point ->
        out.appendLine(point.exportValues().joinToString(",") { csvEscape(it) })
    }
}

fun saveTripAsCSV(
    context: android.content.Context,
    trip: TripEntity,
    dataPoints: List<TripDataPointEntity>
) {
    try {
        val fileName = "trip_${trip.id}_${System.currentTimeMillis()}.csv"
        saveToDownloads(context, fileName, "text/csv", buildTripCsv(dataPoints))
    } catch (e: Exception) {
        Log.e("TripDetailScreen", "Save CSV failed", e)
        android.widget.Toast.makeText(context, "Save failed: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
    }
}

internal fun Any?.toJsonLiteral(): String = when (this) {
    null       -> "null"
    is Boolean -> toString()
    is Number  -> toString()
    is String  -> {
        val trimmed = trim()
        if ((trimmed.startsWith("{") && trimmed.endsWith("}")) ||
            (trimmed.startsWith("[") && trimmed.endsWith("]"))) {
            trimmed
        } else {
            "\"${jsonEscape(this)}\""
        }
    }
    else -> "\"${jsonEscape(toString())}\""
}

/**
 * [report] carries the Overview-tab figures and the derived analyses (energy
 * breakdown, PHEV split) so the embedded viewer can render the same detail the app
 * shows. Optional: a caller without a car config or cost rate simply omits it and
 * the viewer falls back to the data points alone.
 */
fun buildTripJson(
    trip: TripEntity,
    dataPoints: List<TripDataPointEntity>,
    report: org.json.JSONObject? = null,
): String = buildString { writeTripJson(this, trip, dataPoints, report) }

/** [buildTripJson], written as it goes. */
fun writeTripJson(
    out: Appendable,
    trip: TripEntity,
    dataPoints: List<TripDataPointEntity>,
    report: org.json.JSONObject? = null,
): Unit = with(out) {
    appendLine("{")
    appendLine("  \"tripId\": ${trip.id},")
    appendLine("  \"startTime\": ${trip.startTime},")
    appendLine("  \"endTime\": ${trip.endTime},")
    appendLine("  \"distance\": ${trip.distance},")
    appendLine("  \"startOdometer\": ${trip.startOdometer},")
    appendLine("  \"endOdometer\": ${trip.endOdometer},")
    appendLine("  \"duration\": ${trip.duration},")
    appendLine("  \"consumption\": ${trip.efficiency},")
    appendLine("  \"energyConsumed\": ${trip.energyConsumed},")
    appendLine("  \"maxSpeed\": ${trip.maxSpeed},")
    appendLine("  \"maxPower\": ${trip.maxPower},")
    report?.let { appendLine("  \"report\": ${it.toString().replace("</", "<\\/")},") }
    appendLine("  \"dataPoints\": [")
    val exportable = dataPoints.filter { it.latitude != 0.0 || it.longitude != 0.0 }
    exportable.forEachIndexed { index, point ->
        val values = point.exportValues()
        appendLine("    {")
        tripExportColumns.forEachIndexed { i, col ->
            val raw = values[i]
            val literal = when {
                col == "gear" && raw is String -> "\"${jsonEscape(raw)}\""
                else -> raw.toJsonLiteral()
            }
            val sep = if (i < tripExportColumns.lastIndex) "," else ""
            appendLine("      \"$col\": $literal$sep")
        }
        appendLine("    }${if (index < exportable.size - 1) "," else ""}")
    }
    appendLine("  ]")
    appendLine("}")
}

fun saveTripAsJSON(
    context: android.content.Context,
    trip: TripEntity,
    dataPoints: List<TripDataPointEntity>,
    report: org.json.JSONObject? = null,
) {
    try {
        val fileName = "trip_${trip.id}_${System.currentTimeMillis()}.json"
        saveToDownloads(context, fileName, "application/json", buildTripJson(trip, dataPoints, report))
    } catch (e: Exception) {
        Log.e("TripDetailScreen", "Save JSON failed", e)
        android.widget.Toast.makeText(context, "Save failed: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
    }
}

/**
 * Uploads the trip's JSON export to litterbox (temporary public host) and returns the
 * public download URL. Mirrors the vehicle-compatibility-probe QR share: the head unit
 * has no mail app and no easy file transfer, so a tester can hand a full trip back to
 * the developer by scanning a QR that opens a pre-filled email carrying this link. The
 * file self-deletes after [retention] (default 72h — more slack than the probe's 24h
 * since a tester may not act immediately).
 *
 * Blocking network call — invoke from a background dispatcher. Throws on any failure so
 * the caller can surface a message.
 */
fun uploadTripJson(
    trip: TripEntity,
    dataPoints: List<TripDataPointEntity>,
    retention: String = "72h",
    report: org.json.JSONObject? = null,
): String = com.byd.tripstats.util.LitterboxUploader.upload(
    fileName = "trip_${trip.id}.json",
    content = buildTripJson(trip, dataPoints, report),
    retention = retention,
)

fun buildTripEmbeddedHtml(
    context: android.content.Context,
    trip: TripEntity,
    dataPoints: List<TripDataPointEntity>,
    report: org.json.JSONObject? = null,
): String {
    val viewerTemplate = context.assets.open("trip-viewer.html")
        .bufferedReader(Charsets.UTF_8)
        .use { it.readText() }
    val unitSystem = PreferencesManager(context).getCachedUnitSystem()
    return buildString { writeTripEmbeddedHtml(this, viewerTemplate, trip, dataPoints, report, unitSystem) }
}

/**
 * The trip viewer with the trip inside it, before its `</head>`, written as it goes: the web
 * companion's Export streams it to a file, where a whole copy, and a copy of that with `</`
 * escaped, ran a 48 MB heap out of memory on a 3 MB trip. The trip stays metric, as in the JSON
 * export; the viewer shows it in [unitSystem].
 */
fun writeTripEmbeddedHtml(
    out: Appendable,
    viewerTemplate: String,
    trip: TripEntity,
    dataPoints: List<TripDataPointEntity>,
    report: org.json.JSONObject? = null,
    unitSystem: UnitSystem = UnitSystem.METRIC,
) {
    val headEnd = viewerTemplate.indexOf("</head>")
    if (headEnd < 0) throw java.io.IOException("The trip viewer has no </head>")
    out.append(viewerTemplate, 0, headEnd)
    out.append("<script>window.__embeddedTrip = ")
    writeTripJson(ScriptSafeAppendable(out), trip, dataPoints, report)
    out.append(";</script>\n")
    writeViewerUnits(out, unitSystem)
    out.append(viewerTemplate, headEnd, viewerTemplate.length)
}

/** Tells the trip viewer which unit to show its (metric) figures in; metric needs no telling. */
internal fun writeViewerUnits(out: Appendable, unitSystem: UnitSystem) {
    if (unitSystem == UnitSystem.METRIC) return
    out.append("<script>window.__displayUnits = \"").append(unitSystem.name).append("\";</script>\n")
}

/**
 * Writes through to [out] with every `</` turned into `<\/`, so JSON can sit inside a `<script>`
 * (a `</script>` in a string would end it). Also across two appends: a `<` at the end of one and a
 * `/` at the start of the next.
 */
internal class ScriptSafeAppendable(private val out: Appendable) : Appendable {
    private var lastWasLt = false

    override fun append(c: Char): Appendable {
        if (c == '/' && lastWasLt) out.append('\\')
        out.append(c)
        lastWasLt = c == '<'
        return this
    }

    override fun append(csq: CharSequence?): Appendable {
        val s = csq ?: "null"
        var from = 0
        for (i in s.indices) {
            if (s[i] == '/' && (if (i == 0) lastWasLt else s[i - 1] == '<')) {
                out.append(s, from, i)
                out.append('\\')
                from = i
            }
        }
        out.append(s, from, s.length)
        if (s.isNotEmpty()) lastWasLt = s[s.length - 1] == '<'
        return this
    }

    override fun append(csq: CharSequence?, start: Int, end: Int): Appendable =
        append((csq ?: "null").subSequence(start, end))
}

/**
 * Application-wide scope for trip-export Telegram uploads. Independent of any
 * Composable's lifecycle so dismissing the export dialog doesn't cancel the
 * upload mid-flight.
 */
private val TripExportTelegramScope: CoroutineScope =
    CoroutineScope(SupervisorJob() + Dispatchers.IO)

fun saveTripAsHtml(
    context: android.content.Context,
    trip: TripEntity,
    dataPoints: List<TripDataPointEntity>,
    report: org.json.JSONObject? = null,
) {
    try {
        val fileName = "trip_${trip.id}_${System.currentTimeMillis()}.html"
        saveToDownloads(context, fileName, "text/html", buildTripEmbeddedHtml(context, trip, dataPoints, report))
    } catch (e: Exception) {
        Log.e("TripDetailScreen", "Save HTML failed", e)
        android.widget.Toast.makeText(context, "Save failed: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
    }
}

/** The trip's route as GPX or KML ([extension]), saved to Download (RouteExport.kt). */
fun saveTripRoute(
    context: android.content.Context,
    trip: TripEntity,
    extension: String,
    mimeType: String,
    content: String,
) {
    try {
        val fileName = "trip_${trip.id}_${System.currentTimeMillis()}.$extension"
        saveToDownloads(context, fileName, mimeType, content)
    } catch (e: Exception) {
        Log.e("TripDetailScreen", "Save ${extension.uppercase()} failed", e)
        android.widget.Toast.makeText(context, "Save failed: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
    }
}

@Suppress("UNUSED_PARAMETER")
fun sendTripExportToTelegram(
    context: android.content.Context,
    telegram: TelegramManager,
    scope: CoroutineScope,
    trip: TripEntity,
    format: String,
    content: String,
) {
    val fileName = "trip_${trip.id}_${System.currentTimeMillis()}.$format"
    android.widget.Toast.makeText(
        context, "Sending ${format.uppercase()} to Telegram…",
        android.widget.Toast.LENGTH_SHORT
    ).show()
    TripExportTelegramScope.launch(Dispatchers.IO) {
        val tempFile = java.io.File(context.cacheDir, fileName)
        try {
            tempFile.writeText(content, Charsets.UTF_8)
            telegram.sendFile(
                tempFile,
                caption = "BYD Trip Stats — trip #${trip.id} (${format.uppercase()})"
            )
            val finalState = telegram.state.value
            val msg = when (finalState) {
                is TelegramManager.TelegramState.Success -> "Sent to Telegram ✓"
                is TelegramManager.TelegramState.Error   -> "Telegram send failed: ${finalState.message}"
                else                                     -> "Telegram send finished."
            }
            launch(Dispatchers.Main) {
                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            Log.e("TripDetailScreen", "Telegram trip send failed", e)
            launch(Dispatchers.Main) {
                android.widget.Toast.makeText(
                    context, "Telegram send failed: ${e.message}",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
        } finally {
            tempFile.delete()
        }
    }
}

internal fun saveToDownloads(
    context: android.content.Context,
    fileName: String,
    mimeType: String,
    content: String
) {
    val values = android.content.ContentValues().apply {
        put(android.provider.MediaStore.Downloads.DISPLAY_NAME, fileName)
        put(android.provider.MediaStore.Downloads.MIME_TYPE, mimeType)
        put(android.provider.MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
        put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
    }

    val resolver = context.contentResolver
    val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ?: throw Exception("Could not create file in Download")

    resolver.openOutputStream(uri)?.use { stream ->
        stream.write(content.toByteArray(Charsets.UTF_8))
    } ?: throw Exception("Could not open output stream")

    values.clear()
    values.put(android.provider.MediaStore.Downloads.IS_PENDING, 0)
    resolver.update(uri, values, null, null)

    android.widget.Toast.makeText(
        context,
        "Saved to Download: $fileName",
        android.widget.Toast.LENGTH_LONG
    ).show()
}

// ── Private helpers used only within this file ────────────────────────────────

private fun formatDurationExport(milliseconds: Long): String {
    val seconds = milliseconds / 1000
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    return if (hours > 0) String.format("%dh %dmin", hours, minutes)
    else String.format("%dmin", minutes)
}

private fun formatTimestampExport(timestamp: Long): String {
    val instant = java.time.Instant.ofEpochMilli(timestamp)
    val formatter = java.time.format.DateTimeFormatter
        .ofPattern("MMM dd, yyyy HH:mm")
        .withZone(java.time.ZoneId.systemDefault())
    return formatter.format(instant)
}
