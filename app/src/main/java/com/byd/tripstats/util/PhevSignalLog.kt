package com.byd.tripstats.util

import com.byd.tripstats.data.model.VehicleTelemetry
import java.util.Locale

/**
 * diag.log lines for PHEV test drives. Each one puts what the car reports for its EV/HEV selection
 * and for the engine next to the counters and battery readings that PHEV trip analysis and the
 * range projection rely on, so one log can settle what those readings mean on a DM-i.
 *
 * Pure: the caller (the telemetry loop, for a PHEV with compatibility probing on) writes the line
 * [lineFor] returns. A line comes out
 * - at the first reading, when the car comes on, and when the selection (mode register, cluster
 *   EV/HEV lamps, EV preference) changes, at most every [MODE_MIN_GAP_MS];
 * - when the drivetrain switches between idle, electric and engine (energy state, engine rpm), at
 *   most every [DRIVETRAIN_MIN_GAP_MS], counting the switches in between;
 * - every [PERIODIC_MS] while the car is on, moving or charging, for the battery readings across SoC.
 *
 * About 40 KB per hour of driving at most, well inside diag.log's 2.5 MB.
 */
class PhevSignalLog {

    private var lastSelection: List<Int?>? = null
    private var lastDrivetrain: String? = null
    private var lastCarOn: Boolean? = null
    private var lastLineMs: Long = 0L
    private var switches = 0

    /** The line to write for this reading, or null. [carOn] null = the car doesn't say. */
    fun lineFor(t: VehicleTelemetry, carOn: Boolean?, nowMs: Long): String? {
        val selection = listOf(t.energyModeRaw, lamp(t.evIndicatorLamp), lamp(t.hevIndicatorLamp), t.mandatoryElectricState)
        val drivetrain = drivetrainKey(t)
        if (lastDrivetrain != null && drivetrain != lastDrivetrain) switches++
        lastDrivetrain = drivetrain

        val sinceLast = nowMs - lastLineMs
        val reason = when {
            lastSelection == null -> "start"
            // Gapped too, so a register that flickers can't write a line every second.
            selection != lastSelection && sinceLast >= MODE_MIN_GAP_MS -> "mode"
            carOn == true && lastCarOn != true -> "car-on"
            switches > 0 && sinceLast >= DRIVETRAIN_MIN_GAP_MS -> "drivetrain"
            // Moving counts as on: DiLink 5 has no car-on reading.
            (carOn == true || t.speed > 1.0 || t.chargingActive) && sinceLast >= PERIODIC_MS -> "periodic"
            else -> null
        }
        lastCarOn = carOn
        if (reason == null) return null

        lastSelection = selection
        lastLineMs = nowMs
        val line = format(reason, t, switches)
        switches = 0
        return line
    }

    companion object {
        const val MODE_MIN_GAP_MS = 10_000L
        const val DRIVETRAIN_MIN_GAP_MS = 30_000L
        const val PERIODIC_MS = 5 * 60_000L

        /** A cluster lamp register for change detection: 1 lit, 0 or 2 off (reportedly), else as read. */
        fun lamp(raw: Int?): Int? = if (raw == 2) 0 else raw

        /** The engine's rpm above this means it runs (the value another app uses for the same test). */
        const val ENGINE_RUNNING_RPM = 600

        /**
         * getEnergyState() as reportedly drawn on BYD's energy-flow page: 0 idle, 1–6 electric
         * only, 7–33 engine running. Unverified — that is what these logs are for.
         */
        fun energyStateFamily(state: Int?): String? = when (state) {
            null -> null
            0 -> "idle"
            in 1..6 -> "electric"
            in 7..33 -> "engine"
            else -> "other"
        }

        fun engineRunning(rpm: Int?): Boolean = rpm != null && rpm in (ENGINE_RUNNING_RPM + 1)..8000

        private fun drivetrainKey(t: VehicleTelemetry): String =
            "${energyStateFamily(t.energyStateRaw) ?: "-"}/${if (engineRunning(t.iceEngineRpm)) "rpm" else "-"}"

        private fun Any?.orDash(): String = this?.toString() ?: "-"

        private fun num(v: Double?, decimals: Int): String =
            v?.takeIf { it.isFinite() }?.let { String.format(Locale.ROOT, "%.${decimals}f", it) } ?: "-"

        internal fun format(reason: String, t: VehicleTelemetry, switches: Int): String {
            val family = energyStateFamily(t.energyStateRaw)
            return buildString {
                append("PHEV ").append(reason).append(": ")
                append("mode reg=").append(t.energyModeRaw.orDash())
                append(" app=").append(t.energyModeName)
                append(" lamps EV/HEV=").append(t.evIndicatorLamp.orDash()).append('/').append(t.hevIndicatorLamp.orDash())
                append(" evPref=").append(t.mandatoryElectricState.orDash())
                append(" | state=").append(t.energyStateRaw.orDash())
                if (family != null) append('(').append(family).append(')')
                append(" rpm=").append(t.iceEngineRpm.orDash())
                append(" gen=").append(t.powerGenerationState.orDash()).append('/').append(t.powerGenerationKw.orDash()).append("kW")
                if (switches > 0) append(" switches=").append(switches)
                append(" | charging=").append(t.chargingActive).append(' ').append(num(t.chargingPower, 1)).append("kW")
                append(" | fuel inst=").append(num(t.instantFuelConsumption, 1))
                append(" total=").append(num(t.totalFuelConsumption, 2))
                append(" evKm=").append(t.evMileageKm.orDash())
                append(" iceKm=").append(t.iceMileageKm.orDash())
                append(" tank=").append(t.fuelPercentage).append('%')
                append(" | soc=").append(num(t.soc, 1))
                append(" panel=").append(t.socPanel)
                append(" bms=").append(num(t.statisticSocBms, 1))
                append(" remainEV=").append(num(t.batteryRemainPowerEV, 2))
                append(" powerRemainEV=").append(num(t.powerBatteryRemainPowerEV, 2))
                append(" hev=").append(num(t.bodyworkBatteryPowerHEV, 2))
                append(" capAh=").append(t.bodyworkBatteryCapacity.orDash())
                append(" | range EV/fuel=").append(t.electricDrivingRangeKm).append('/').append(t.fuelDrivingRangeKm).append("km")
                append(" | ").append(num(t.speed, 0)).append("km/h ")
                append(t.enginePower).append("kW gear=").append(t.gear)
            }
        }
    }
}
