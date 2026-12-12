package com.seanus94.tripstats.companion

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

// ── Data from the car's web companion ────────────────────────────────────────

data class LiveStatus(
    val available: Boolean,
    val updatedAt: Long,
    val car: String?,
    val soc: Double,
    val socPanel: Int,
    val carRangeKm: Int,
    val calculatedRangeKm: Double?,
    val isCarOn: Boolean,
    val isCharging: Boolean,
    val chargingKw: Double,
    val powerKw: Int,
    val speedKmh: Double,
    val gear: String,
    val odometerKm: Double,
    val lat: Double,
    val lon: Double,
    val outsideTempC: Int?,
    val hvVoltage: Int,
    val soh: Int,
    val tyrePsi: List<Double>, // FL, FR, RL, RR
) {
    companion object {
        fun parse(json: String): LiveStatus {
            val o = JSONObject(json)
            val t = o.optJSONObject("tyrePsi")
            return LiveStatus(
                available = o.optBoolean("available", false),
                updatedAt = o.optLong("updatedAt", 0L),
                car = o.optStringOrNull("car"),
                soc = o.optDouble("soc", 0.0),
                socPanel = o.optInt("socPanel", 0),
                carRangeKm = o.optInt("carRangeKm", 0),
                calculatedRangeKm = o.optDoubleOrNull("calculatedRangeKm"),
                isCarOn = o.optBoolean("isCarOn", false),
                isCharging = o.optBoolean("isCharging", false),
                chargingKw = o.optDouble("chargingKw", 0.0),
                powerKw = o.optInt("powerKw", 0),
                speedKmh = o.optDouble("speedKmh", 0.0),
                gear = o.optString("gear", ""),
                odometerKm = o.optDouble("odometerKm", 0.0),
                lat = o.optDouble("lat", 0.0),
                lon = o.optDouble("lon", 0.0),
                outsideTempC = if (o.isNull("outsideTempC")) null else o.optInt("outsideTempC"),
                hvVoltage = o.optInt("hvVoltage", 0),
                soh = o.optInt("soh", 0),
                tyrePsi = listOf("fl", "fr", "rl", "rr").map { t?.optDouble(it, 0.0) ?: 0.0 },
            )
        }
    }
}

data class Trip(
    val id: Long,
    val startTime: Long,
    val endTime: Long,
    val distanceKm: Double?,
    val kwhPer100: Double,
    val energyKwh: Double,
    val startSoc: Double,
    val endSoc: Double,
    val avgSpeed: Double,
)

data class ChargeSession(
    val id: Long,
    val startTime: Long,
    val endTime: Long,
    val socStart: Double,
    val socEnd: Double,
    val kwhAdded: Double,
    val peakKw: Double,
    val avgKw: Double,
)

data class CarEvent(val key: String, val type: String, val title: String, val body: String, val timestamp: Long)

private fun JSONObject.optDoubleOrNull(name: String): Double? =
    if (isNull(name)) null else optDouble(name).takeIf { !it.isNaN() }

private fun JSONObject.optStringOrNull(name: String): String? =
    if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }

// ── HTTP client ──────────────────────────────────────────────────────────────

class CarApi(context: Context) {
    private val prefs = CompanionPrefs(context)

    class NotConfigured : IOException("Car address not set")
    class BadPin : IOException("Wrong PIN")

    /** "100.101.102.103" → "http://100.101.102.103:8888"; a full URL is used as given. */
    private fun baseUrl(): String {
        val raw = prefs.address.trim().trimEnd('/')
        if (raw.isEmpty()) throw NotConfigured()
        val withScheme = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "http://$raw"
        val hostPart = withScheme.substringAfter("://")
        return if (withScheme.startsWith("http://") && !hostPart.contains(':')) "$withScheme:8888" else withScheme
    }

    /** Logs in with the PIN and stores the session cookie. */
    fun login() {
        val conn = (URL(baseUrl() + "/login").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            connectTimeout = 8_000
            readTimeout = 8_000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        try {
            conn.outputStream.use { it.write(("pin=" + URLEncoder.encode(prefs.pin, "UTF-8")).toByteArray()) }
            conn.responseCode
            val cookie = conn.headerFields.entries
                .filter { it.key.equals("Set-Cookie", ignoreCase = true) }
                .flatMap { it.value }
                .firstOrNull { it.startsWith("byd_session=") && !it.startsWith("byd_session=;") }
                ?.substringBefore(';')
                ?: throw BadPin()
            prefs.cookie = cookie
        } finally {
            conn.disconnect()
        }
    }

    private fun get(path: String, retried: Boolean = false): String {
        if (prefs.cookie.isBlank()) login()
        val conn = (URL(baseUrl() + path).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 15_000
            setRequestProperty("Cookie", prefs.cookie)
        }
        try {
            val code = conn.responseCode
            if (code == 401 && !retried) {
                prefs.cookie = ""
                return get(path, retried = true)
            }
            if (code !in 200..299) throw IOException("HTTP $code")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    fun live(): LiveStatus {
        val json = get("/api/live")
        val status = LiveStatus.parse(json)
        if (status.available) prefs.saveLastLive(json)
        return status
    }

    fun trips(): List<Trip> {
        val arr = JSONArray(get("/api/trips"))
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Trip(
                id = o.optLong("id"),
                startTime = o.optLong("startTime"),
                endTime = o.optLong("endTime"),
                distanceKm = o.optDoubleOrNull("dist"),
                kwhPer100 = o.optDouble("eff", 0.0),
                energyKwh = o.optDouble("energy", 0.0),
                startSoc = o.optDouble("startSoc", 0.0),
                endSoc = o.optDouble("endSoc", 0.0),
                avgSpeed = o.optDouble("avgSpd", 0.0),
            )
        }
    }

    fun charges(): List<ChargeSession> {
        val arr = JSONArray(get("/api/charges"))
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ChargeSession(
                id = o.optLong("id"),
                startTime = o.optLong("startTime"),
                endTime = o.optLong("endTime"),
                socStart = o.optDouble("socStart", 0.0),
                socEnd = o.optDouble("socEnd", 0.0),
                kwhAdded = o.optDouble("kwhAdded", 0.0),
                peakKw = o.optDouble("peakKw", 0.0),
                avgKw = o.optDouble("avgKw", 0.0),
            )
        }.sortedByDescending { it.startTime }
    }

    fun events(): List<CarEvent> {
        val arr = JSONArray(get("/api/notifications"))
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            CarEvent(
                key = o.optString("key"),
                type = o.optString("type"),
                title = o.optString("title"),
                body = o.optString("body"),
                timestamp = o.optLong("timestamp"),
            )
        }
    }
}
