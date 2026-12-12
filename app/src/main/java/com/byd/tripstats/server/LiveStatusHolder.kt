package com.byd.tripstats.server

import com.byd.tripstats.connections.CalculatedRangeHolder
import com.byd.tripstats.data.config.CarConfig
import com.byd.tripstats.data.model.VehicleTelemetry
import org.json.JSONObject

/**
 * The newest telemetry from VehicleTelemetryService, served to the phone companion as
 * `GET /api/live`. Same process as the service, so a plain in-memory holder is enough.
 */
object LiveStatusHolder {
    @Volatile private var telemetry: VehicleTelemetry? = null
    @Volatile private var carName: String? = null
    @Volatile private var updatedAtMs: Long = 0L

    fun update(t: VehicleTelemetry, car: CarConfig?) {
        telemetry = t
        carName = car?.displayName
        updatedAtMs = System.currentTimeMillis()
    }

    fun toJson(): String {
        val t = telemetry ?: return """{"available":false}"""
        return JSONObject().apply {
            put("available", true)
            put("updatedAt", updatedAtMs)
            put("car", carName ?: JSONObject.NULL)
            put("soc", t.soc)
            put("socPanel", t.socPanel)
            put("carRangeKm", t.electricDrivingRangeKm)
            put("calculatedRangeKm", CalculatedRangeHolder.fresh() ?: JSONObject.NULL)
            put("isCarOn", t.isCarOn)
            put("isCharging", t.isCharging)
            put("chargingKw", t.chargingPower)
            put("powerKw", t.enginePower)
            put("speedKmh", t.locationGpsSpeed?.takeIf { it > 0.1 } ?: t.speed)
            put("gear", t.gear)
            put("odometerKm", t.odometer)
            put("lat", t.locationLatitude)
            put("lon", t.locationLongitude)
            put("outsideTempC", t.instrumentOutCarTemperature ?: JSONObject.NULL)
            put("hvVoltage", t.batteryTotalVoltage)
            put("soh", t.soh)
            put("tyrePsi", JSONObject().apply {
                put("fl", t.tyrePressureLF); put("fr", t.tyrePressureRF)
                put("rl", t.tyrePressureLR); put("rr", t.tyrePressureRR)
            })
        }.toString()
    }
}
