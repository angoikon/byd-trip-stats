package com.byd.tripstats.data.repository

import android.content.Context
import com.byd.tripstats.data.model.VehicleTelemetry
import com.byd.tripstats.sdk.carOnFromBodyworkPowerLevel
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * The car's readings for the web companion's Car tab, each with when it was last read for real.
 *
 * Fed from every live telemetry update ([TripRepository.processTelemetry]). A reading that comes
 * back unread (0, null, out of range) keeps its last value and time: BYD's switch-off restart can
 * leave a revived process reading 0 for some getters, and a parked car should still show its tyres
 * as they were. Kept in its own preferences file, saved every [SAVE_EVERY_MS] and at once when the
 * car is switched off, so the process BYD revives after a switch-off still has them.
 *
 * Only what means something with the car off: no speed, power, motor speeds, gear or instant
 * consumption. Doors and locks are left out: an unread door reads as closed, and the DiLink-5 lock
 * reading isn't confirmed on a car yet.
 */
class CarStatusStore private constructor(context: Context) {

    /** A reading and when it was taken (wall clock). */
    data class Reading(val value: Double, val atMs: Long)

    /** Where the car was, and when. */
    data class Position(val latitude: Double, val longitude: Double, val atMs: Long)

    /** Whether the car is charging, as of [atMs]: a state, so only as fresh as the last update. */
    data class Charging(val active: Boolean, val powerKw: Double, val atMs: Long)

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val readings = ConcurrentHashMap<String, Reading>()

    @Volatile var position: Position? = null
        private set
    @Volatile var charging: Charging? = null
        private set
    /** Whether the car was on at the last update; null before the first one. */
    @Volatile var carOn: Boolean? = null
        private set
    /** When the last update came. */
    @Volatile var lastUpdateMs: Long = 0L
        private set
    /** The last update that found the car on: with the car off, when it was parked. */
    @Volatile var lastOnMs: Long = 0L
        private set

    private var lastSavedMs = 0L

    init {
        load()
    }

    fun readings(): Map<String, Reading> = HashMap(readings)

    /** With the car off: since when it has been parked (the last time it was seen on), else null. */
    val parkedSinceMs: Long?
        get() = if (carOn == false && lastOnMs > 0L) lastOnMs else null

    @Synchronized
    fun update(t: VehicleTelemetry, carIsOn: Boolean, nowMs: Long = System.currentTimeMillis()) {
        carStatusReadings(t).forEach { (key, value) -> readings[key] = Reading(value, nowMs) }
        if (JourneyRules.isPosition(t.locationLatitude, t.locationLongitude)) {
            position = Position(t.locationLatitude, t.locationLongitude, nowMs)
        }
        charging = Charging(t.isCharging, t.chargingPower.takeIf { it.isFinite() && it > 0.0 } ?: 0.0, nowMs)
        val wasOn = carOn
        carOn = carIsOn
        lastUpdateMs = nowMs
        if (carIsOn) lastOnMs = nowMs
        // Switched off: saved now, before BYD's switch-off sweep stops the app.
        if ((wasOn == true && !carIsOn) || nowMs - lastSavedMs >= SAVE_EVERY_MS) save(nowMs)
    }

    private fun save(nowMs: Long) {
        lastSavedMs = nowMs
        val json = JSONObject()
        val r = JSONObject()
        readings.forEach { (key, reading) -> r.put(key, JSONArray().put(reading.value).put(reading.atMs)) }
        json.put("r", r)
        position?.let { json.put("pos", JSONArray().put(it.latitude).put(it.longitude).put(it.atMs)) }
        charging?.let { json.put("chg", JSONArray().put(it.active).put(it.powerKw).put(it.atMs)) }
        carOn?.let { json.put("on", it) }
        json.put("upd", lastUpdateMs)
        json.put("lastOn", lastOnMs)
        runCatching { prefs.edit().putString(KEY, json.toString()).apply() }
    }

    private fun load() {
        val json = runCatching { prefs.getString(KEY, null)?.let { JSONObject(it) } }.getOrNull() ?: return
        runCatching {
            json.optJSONObject("r")?.let { r ->
                r.keys().forEach { key ->
                    val a = r.getJSONArray(key)
                    readings[key] = Reading(a.getDouble(0), a.getLong(1))
                }
            }
            json.optJSONArray("pos")?.let { position = Position(it.getDouble(0), it.getDouble(1), it.getLong(2)) }
            json.optJSONArray("chg")?.let { charging = Charging(it.getBoolean(0), it.getDouble(1), it.getLong(2)) }
            if (json.has("on")) carOn = json.getBoolean("on")
            lastUpdateMs = json.optLong("upd", 0L)
            lastOnMs = json.optLong("lastOn", 0L)
        }
    }

    companion object {
        private const val PREFS = "car_status"
        private const val KEY = "status"
        /** Every telemetry update while driving would be a write a second: every 10 s is enough. */
        const val SAVE_EVERY_MS = 10_000L

        @Volatile private var instance: CarStatusStore? = null

        fun getInstance(context: Context): CarStatusStore =
            instance ?: synchronized(this) {
                instance ?: CarStatusStore(context.applicationContext).also { instance = it }
            }
    }
}

/**
 * The readings in [t] that are real, by key, in the app's units: SoC in %, range in km, the 12 V
 * battery in V, temperatures in °C, tyre pressures in psi (as the car gives them), odometer in km,
 * total discharge in kWh. A reading the head unit hasn't given (0, null, or out of range) is left
 * out, so the last real one stands. Pure, for the tests.
 */
internal fun carStatusReadings(t: VehicleTelemetry): Map<String, Double> = buildMap {
    // [zeroIsUnread]: the head unit's "not read" for the fields that default to 0; a temperature
    // that is null when unread can be a real 0 °C.
    fun add(key: String, value: Double?, valid: ClosedFloatingPointRange<Double>, zeroIsUnread: Boolean = true) {
        if (value != null && value.isFinite() && value in valid && !(zeroIsUnread && value == 0.0)) put(key, value)
    }
    add("soc", t.soc, 0.0..100.0)
    add("socPanel", t.socPanel.toDouble(), 1.0..100.0)
    add("range", t.electricDrivingRangeKm.toDouble(), 1.0..2_000.0)
    add("fuel", t.fuelPercentage.toDouble(), 1.0..100.0)
    add("fuelRange", t.fuelDrivingRangeKm.toDouble(), 1.0..2_000.0)
    add("v12", t.battery12vVoltage, 9.0..16.5)
    // The battery's temperature as the Battery temp card reads it: the cells' lowest and highest
    // when they make a plausible pair, their middle as the figure; else the statistic average.
    val cellMin = t.batteryCellTempMin.toDouble().takeIf { it > 0.0 } ?: t.statisticCellTempMin
    val cellMax = t.batteryCellTempMax.toDouble().takeIf { it > 0.0 } ?: t.statisticCellTempMax
    val pair = cellMin != null && cellMax != null && cellMax >= cellMin && cellMax - cellMin <= 25.0
    if (pair) {
        add("cellTempMin", cellMin, -40.0..120.0)
        add("cellTempMax", cellMax, -40.0..120.0)
    }
    add("batteryTemp", if (pair) (cellMin!! + cellMax!!) / 2.0 else t.statisticCellTempAvg, -40.0..120.0)
    // State of health as the Battery card reads it: the statistic figure within 50–110 %, else the BMS one.
    add("soh", t.statisticBatterySoh?.takeIf { it in 50.0..110.0 } ?: t.soh.toDouble(), 1.0..110.0)
    add("outsideTemp", t.instrumentOutCarTemperature?.toDouble(), -60.0..70.0, zeroIsUnread = false)
    add("cabinTemp", t.cabinTemperature, -40.0..80.0, zeroIsUnread = false)
    add("tyreLF", t.tyrePressureLF, 5.0..100.0)
    add("tyreRF", t.tyrePressureRF, 5.0..100.0)
    add("tyreLR", t.tyrePressureLR, 5.0..100.0)
    add("tyreRR", t.tyrePressureRR, 5.0..100.0)
    add("tyreTempLF", t.tyreTempLF.toDouble(), -40.0..120.0)
    add("tyreTempRF", t.tyreTempRF.toDouble(), -40.0..120.0)
    add("tyreTempLR", t.tyreTempLR.toDouble(), -40.0..120.0)
    add("tyreTempRR", t.tyreTempRR.toDouble(), -40.0..120.0)
    add("odometer", t.odometer, 0.1..10_000_000.0)
    add("totalDischarge", t.totalDischarge, 0.1..10_000_000.0)
}

/**
 * Car-on as a screen should show it. DiLink 5 reports no on/off state, so its [isCarOn] is only
 * speed and power and a red light would read as switched off; there the bodywork power level
 * ([powerLevel], 2 with the car on and 0 once it is switched off, on a Sealion 7 and a Shark 6) and
 * the trip's own standstill rule ([standstillHeld], TripRepository.di5StandstillHeld) keep it on.
 * The floating trip card and the companion's Car tab both read it.
 */
internal fun carOnForDisplay(isCarOn: Boolean, isDiLink5: Boolean, powerLevel: Int?, standstillHeld: Boolean): Boolean =
    isCarOn || standstillHeld || (isDiLink5 && carOnFromBodyworkPowerLevel(powerLevel) == 2)
