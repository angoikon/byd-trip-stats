package com.seanus94.tripstats.companion

import android.content.Context

/** Connection details, alert settings and the alert worker's memory. */
class CompanionPrefs(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("companion", Context.MODE_PRIVATE)

    var address: String
        get() = p.getString("address", "") ?: ""
        set(v) { p.edit().putString("address", v.trim()).putString("cookie", "").apply() }
    var pin: String
        get() = p.getString("pin", "") ?: ""
        set(v) { p.edit().putString("pin", v.trim()).putString("cookie", "").apply() }
    var cookie: String
        get() = p.getString("cookie", "") ?: ""
        set(v) { p.edit().putString("cookie", v).apply() }

    // Alert settings
    var alertChargeDone: Boolean
        get() = p.getBoolean("alert_charge_done", true)
        set(v) { p.edit().putBoolean("alert_charge_done", v).apply() }
    var alertLowSoc: Boolean
        get() = p.getBoolean("alert_low_soc", true)
        set(v) { p.edit().putBoolean("alert_low_soc", v).apply() }
    var lowSocPct: Int
        get() = p.getInt("low_soc_pct", 20)
        set(v) { p.edit().putInt("low_soc_pct", v.coerceIn(1, 99)).apply() }
    var alertTyres: Boolean
        get() = p.getBoolean("alert_tyres", true)
        set(v) { p.edit().putBoolean("alert_tyres", v).apply() }
    var tyreMinPsi: Int
        get() = p.getInt("tyre_min_psi", 36)
        set(v) { p.edit().putInt("tyre_min_psi", v.coerceIn(10, 80)).apply() }
    var alertCarEvents: Boolean
        get() = p.getBoolean("alert_car_events", true)
        set(v) { p.edit().putBoolean("alert_car_events", v).apply() }

    // Worker state
    var lastWasCharging: Boolean
        get() = p.getBoolean("s_was_charging", false)
        set(v) { p.edit().putBoolean("s_was_charging", v).apply() }
    var lowSocAlerted: Boolean
        get() = p.getBoolean("s_low_soc_alerted", false)
        set(v) { p.edit().putBoolean("s_low_soc_alerted", v).apply() }
    var tyresAlerted: Boolean
        get() = p.getBoolean("s_tyres_alerted", false)
        set(v) { p.edit().putBoolean("s_tyres_alerted", v).apply() }
    var lastEventTs: Long
        get() = p.getLong("s_last_event_ts", 0L)
        set(v) { p.edit().putLong("s_last_event_ts", v).apply() }

    // Last good live reading, shown while the car is asleep
    fun saveLastLive(json: String) {
        p.edit().putString("last_live", json).putLong("last_live_at", System.currentTimeMillis()).apply()
    }
    fun lastLive(): LiveStatus? = p.getString("last_live", null)?.let { runCatching { LiveStatus.parse(it) }.getOrNull() }
}
