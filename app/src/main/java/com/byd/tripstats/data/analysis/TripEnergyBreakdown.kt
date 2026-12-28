package com.byd.tripstats.data.analysis

import com.byd.tripstats.data.config.CarConfig
import com.byd.tripstats.data.local.entity.TripDataPointEntity
import kotlin.math.abs

// ── Physical constants ────────────────────────────────────────────────────────

private const val GRAVITY_MS2        = 9.80665        // m/s²
private const val JOULES_PER_KWH     = 3_600_000.0    // J/kWh
private const val AIR_DENSITY_KGM3   = 1.225          // kg/m³ at sea level, 15°C
private const val CRR_DEFAULT        = 0.0074         // rolling resistance coeff — BYD LFP EVs on tarmac
                                                       // (ISO 28580 for premium EV tyres: 0.007–0.008).
                                                       // Once said "back-calculated from a 501 km highway
                                                       // trip", but that fit ran on a distance 1.19× the
                                                       // odometer (see the distance note below); kept for
                                                       // the tyre data, not re-fitted: the stored points
                                                       // (whole-kW power, unknown climate and wind) gave an
                                                       // unphysical fit (Crr 0.023, a negative constant draw;
                                                       // dev Seal, 2026-12-09). A clean fit needs a steady
                                                       // run on a flat road, both ways, climate off.
private const val DRIVETRAIN_ETA     = 0.88           // motor + inverter round-trip efficiency
                                                       // Battery energy = mechanical work / η.
                                                       // Scales modelled forces to battery-equivalent kWh.
private const val GAP_SECS           = 60.0           // a pair further apart is a gap in the recording:
                                                       // its distance comes from the odometer alone
private const val SPEED_SCALE_MIN    = 0.8            // odometer ÷ speed×time within this band reads as the
private const val SPEED_SCALE_MAX    = 1.25           // speedometer's own error, and corrects the speed too

// ── Data class ────────────────────────────────────────────────────────────────

/**
 * Physics-based breakdown of trip energy consumption into its main contributors.
 *
 * All energy values are in kWh, signed where direction matters.
 *
 * The model accounts for:
 *  - Gradient (slope resistance) — climb cost vs. descent credit
 *  - Rolling resistance — proportional to mass × distance
 *  - Aerodynamic drag — proportional to CdA × speed²
 *  - Drivetrain losses — measured residual after all modelled forces
 *
 * Gradient, rolling and aero estimates require [estimatedKerbMassKg].
 * Aero additionally requires [cdA].
 *
 * On a plug-in hybrid the forces are only worked out for an all-electric trip ([excludedAsHybrid]):
 * with the engine running, fuel pays for part of the driving while [totalConsumedKwh] is battery
 * energy only, so the modelled forces outgrow the total and the residual reads 0.
 *
 * HVAC is intentionally excluded: the BYD DiLink firmware does not expose a
 * reliable real-time HVAC power signal. The compressor mode bit stays active
 * during low-load modulation and the refrigerant line temperature lags too
 * far behind actual draw to produce a trustworthy per-trip estimate.
 */
data class TripEnergyBreakdown(
    val totalConsumedKwh: Double,

    // ── Gradient ─────────────────────────────────────────────────────────────
    /** Battery energy spent climbing, m·g·Δh ÷ η (always ≥ 0). */
    val climbKwh: Double,
    /**
     * Battery energy the descents supplied (always ≥ 0), m·g·Δh ÷ η: the same factor as [climbKwh],
     * so a road driven up and back nets to zero and what the hill really cost on the round trip
     * (braking, regen below 100 %) stays in [drivetrainLossesKwh]. A gentle descent saves motor work
     * worth about m·g·Δh ÷ η; a steep one returns its excess through regen at about 0.7–0.8 — the
     * reasoning the range projection's levelling uses (2.19.0, DashboardViewModel.WindowLeveller).
     */
    val descentKwh: Double,
    /** Net gradient effect = climbKwh − descentKwh = m·g·(end − start height) ÷ η. Positive = net uphill trip. */
    val netGradientKwh: Double,
    /** Number of intervals whose height change could be measured (both readings had a GPS fix). */
    val gradientSamples: Int,

    // ── Rolling resistance ────────────────────────────────────────────────────
    /** Energy lost to tyre rolling resistance over the trip's odometer distance. */
    val rollingResistanceKwh: Double,

    // ── Aerodynamic drag ─────────────────────────────────────────────────────
    /** Energy lost to air resistance, integrated from speed² × distance per interval. */
    val aeroDragKwh: Double,

    // ── Residual ─────────────────────────────────────────────────────────────
    /**
     * "Other losses" on screen: the battery energy the modelled forces don't explain (they are
     * already scaled by drivetrain efficiency η=0.88): total − rolling − aero − net gradient,
     * with a net descent counted as the credit it is. Climate, the 12 V system, braking and
     * speed changes, wind, real-world drag above the catalogue CdA, GPS noise and any other
     * model error. On the dev Seal about half of all energy (2026-12-09): even at a steady
     * 112 km/h it drew 22.4 kW where rolling + aero explain about 17.3, so this is not only
     * climate. Motor/inverter conversion losses are accounted for via the η factor applied
     * to rolling, aero, and gradient terms.
     *
     * Kinetic energy (½mΔv²) is intentionally excluded: OBD speed data is too
     * coarse/noisy to accumulate ΔKE reliably over a full trip — the per-interval
     * signed sum drifts positive with speed jitter rather than cancelling to zero.
     */
    val drivetrainLossesKwh: Double,

    // ── Metadata ──────────────────────────────────────────────────────────────
    val estimatedKerbMassKg: Double? = null,
    val cdA: Double? = null,
    /** A plug-in hybrid trip that wasn't all-electric (or can't be shown to be): no forces worked out. */
    val excludedAsHybrid: Boolean = false
) {
    // ── Convenience flags ─────────────────────────────────────────────────────

    val hasPhysicsBreakdown: Boolean get() = estimatedKerbMassKg != null && !excludedAsHybrid
    val hasGradientEstimate: Boolean get() = hasPhysicsBreakdown && gradientSamples > 0
    val hasAeroEstimate: Boolean get() = cdA != null && hasPhysicsBreakdown

    /** Rolling + aero + net gradient, a net descent counting as negative. */
    val modelledKwh: Double get() = rollingResistanceKwh + aeroDragKwh + netGradientKwh

    /**
     * What the modelled figures are multiplied by for display: 1, or less when they add up to more
     * than was measured, so the rows never claim more energy than the trip used. Scaled this way,
     * rolling + aero + net gradient + [drivetrainLossesKwh] always comes to [totalConsumedKwh].
     */
    val displayScale: Double get() {
        val modelled = modelledKwh
        return if (modelled > totalConsumedKwh && modelled > 0.0) totalConsumedKwh / modelled else 1.0
    }

    // ── Share percentages (null when total is zero) ───────────────────────────

    private fun sharePct(kwh: Double): Double? =
        totalConsumedKwh.takeIf { it > 0.0 }?.let { (kwh / it) * 100.0 }

    val rollingSharePct: Double? get() = sharePct(rollingResistanceKwh)
    val aeroSharePct: Double? get() = sharePct(aeroDragKwh)
    val gradientSharePct: Double? get() = sharePct(netGradientKwh)
    val drivetrainSharePct: Double? get() = sharePct(drivetrainLossesKwh)
}

// ── Calculation ───────────────────────────────────────────────────────────────

/**
 * @param phevTrip the trip's [PhevTripAnalysis] result. On a plug-in hybrid the forces are worked
 *        out only when it shows an all-electric trip (no engine distance, no fuel); null there means
 *        the trip can't be shown to be one, and it gets the total alone. Ignored on a BEV.
 */
fun calculateTripEnergyBreakdown(
    dataPoints: List<TripDataPointEntity>,
    carConfig: CarConfig?,
    totalEnergyConsumedKwh: Double? = null,
    phevTrip: PhevTripBreakdown? = null
): TripEnergyBreakdown? {
    if (dataPoints.size < 2) return null

    // Power-integrated net consumption as a floor. car frequently
    // under-reports totalDischarge (lumpy updates, stale zeros), which otherwise
    // collapses the residual (other losses) to 0.00 kWh. Power × dt is sampled
    // on every telemetry tick and is a more reliable lower bound.
    var tractionIntegratedKwh = 0.0
    var regenIntegratedKwh = 0.0
    dataPoints.zipWithNext { a, b ->
        val dtHours = (b.timestamp - a.timestamp).coerceAtLeast(0L) / 3_600_000.0
        if (dtHours in 0.0..(60.0 / 3600.0)) {
            if (a.power > 0.0) tractionIntegratedKwh += a.power * dtHours
            if (a.power < 0.0) regenIntegratedKwh    += -a.power * dtHours
        }
    }
    val powerIntegratedKwh = (tractionIntegratedKwh - regenIntegratedKwh).coerceAtLeast(0.0)

    val explicitTripTotalKwh = totalEnergyConsumedKwh
        ?.takeIf { it.isFinite() && it >= 0.0 }
    val reportedKwh = explicitTripTotalKwh
        ?: (dataPoints.last().totalDischarge - dataPoints.first().totalDischarge)
            .takeIf { it.isFinite() && it >= 0.0 }
        ?: 0.0
    val totalConsumed = explicitTripTotalKwh ?: maxOf(reportedKwh, powerIntegratedKwh)

    val massKg = carConfig?.estimatedKerbMassKg?.takeIf { it.isFinite() && it > 0.0 }
    val cdA    = carConfig?.cdA?.takeIf { it.isFinite() && it > 0.0 }
    val excludedAsHybrid = carConfig?.isPhev == true &&
        (phevTrip == null || phevTrip.iceKm != 0.0 || phevTrip.fuelLiters != 0.0 || !phevTrip.allElectricEvidence)

    var climbKwh              = 0.0
    var descentKwh            = 0.0
    var gradientSamples       = 0
    var rollingResistanceKwh  = 0.0
    var aeroDragKwh           = 0.0

    // Physics forces require vehicle mass, and on a PHEV an all-electric trip
    val m = massKg?.takeUnless { excludedAsHybrid }
    if (m != null) {
        val distance = TripDistance.of(dataPoints)

        // Height along the trip, from the last good GPS reading and held to a plausible grade,
        // measured once per 100 m driven (see AltitudeRise). Comparing each point with the one
        // before it booked a GPS jump up and back as a climb and a descent, a missing fix (stored
        // as 0) as a drop to sea level and a climb back, and dropped every gentle step under 0.5 m.
        val height = AltitudeRise().apply { anchor(dataPoints.first().altitude) }
        var heightPendingKm = 0.0
        var lastMovingAltitudeM = 0.0

        fun measureHeight(altitudeM: Double) {
            height.rise(altitudeM, heightPendingKm)?.let { riseM ->
                gradientSamples++
                val gradKwh = m * GRAVITY_MS2 * abs(riseM) / JOULES_PER_KWH / DRIVETRAIN_ETA
                if (riseM > 0.0) climbKwh   += gradKwh
                if (riseM < 0.0) descentKwh += gradKwh
            }
            heightPendingKm = 0.0
        }

        dataPoints.zipWithNext { a, b ->
            // Speed in m/s (data points store km/h), corrected like the distance (see TripDistance)
            val vA = (a.speed / 3.6).coerceAtLeast(0.0)
            val vB = (b.speed / 3.6).coerceAtLeast(0.0)
            val vAvg = (vA + vB) / 2.0 * distance.speedScale

            // Distance for this interval (m), adding up to the odometer's over the trip
            val distM = distance.stepM(a, b)

            // Standing still: no force does work, and the GPS height isn't measured.
            if (distM <= 0.0) return@zipWithNext

            // ── Gradient: W = m × g × Δh ÷ η, the same factor both ways ──────
            // Climbing draws m·g·Δh ÷ η from the battery; a descent is credited the same, so the
            // net is m·g·(end − start height) ÷ η and GPS noise between the ends cancels.
            heightPendingKm += distM / 1000.0
            lastMovingAltitudeM = b.altitude
            if (heightPendingKm >= AltitudeRise.STEP_KM - 1e-9) measureHeight(b.altitude)

            // ── Rolling resistance: F_rr = Crr × m × g; W = F × d ───────────────
            // Divided by η to convert wheel-side mechanical work to battery-draw equivalent.
            val rollingJ = CRR_DEFAULT * m * GRAVITY_MS2 * distM
            if (rollingJ.isFinite() && rollingJ > 0.0) {
                rollingResistanceKwh += rollingJ / JOULES_PER_KWH / DRIVETRAIN_ETA
            }

            // ── Aerodynamic drag: F_aero = ½ × ρ × CdA × v²; W = F × d ─────────
            if (cdA != null) {
                val aeroJ = 0.5 * AIR_DENSITY_KGM3 * cdA * vAvg * vAvg * distM
                if (aeroJ.isFinite() && aeroJ > 0.0) {
                    aeroDragKwh += aeroJ / JOULES_PER_KWH / DRIVETRAIN_ETA
                }
            }
        }
        // The last stretch, under 100 m since the last measured step, up to the last point that moved.
        if (heightPendingKm > 0.0) measureHeight(lastMovingAltitudeM)
    }

    // ── Drivetrain losses = measured total minus all modelled forces ──────────
    // Net gradient: climb costs energy, descent supplies it; a net descent counts as negative,
    // so on a downhill trip the residual is what the battery spent beyond what gravity gave.
    // Negative drivetrainLosses would indicate model over-estimation; clamp to 0.
    val netGradientKwh = climbKwh - descentKwh
    val modelledKwh = rollingResistanceKwh + aeroDragKwh + netGradientKwh
    val drivetrainLossesKwh = (totalConsumed - modelledKwh).coerceAtLeast(0.0)

    return TripEnergyBreakdown(
        totalConsumedKwh      = totalConsumed,
        climbKwh              = climbKwh,
        descentKwh            = descentKwh,
        netGradientKwh        = netGradientKwh,
        gradientSamples       = gradientSamples,
        rollingResistanceKwh  = rollingResistanceKwh,
        aeroDragKwh           = aeroDragKwh,
        drivetrainLossesKwh   = drivetrainLossesKwh,
        estimatedKerbMassKg   = massKg,
        cdA                   = cdA,
        excludedAsHybrid      = excludedAsHybrid
    )
}

/**
 * The distance of each pair of points, adding up over the trip to what the odometer says.
 *
 * The stored odometer moves in 0.1 km counts (whole km on some DiLink-5 cars under 1000 km), and
 * points are often 1–2 s apart, so most pairs see it unchanged. The breakdown used to take the
 * odometer's change where it moved and speed × time where it didn't: a pair where it ticked got
 * the whole 100 m on top of the speed × time the pairs before it had already counted. Over 499
 * trips of the dev Seal that came to 1.54× the odometer (a typical trip 1.68×, the 501 km highway
 * trip 1.19×: the closer the points, the more), and rolling resistance and drag with it.
 *
 * Now speed × time gives each pair its share and the odometer the total: [scale] is the odometer's
 * distance over the speed × time of the pairs that aren't gaps. A pair more than [GAP_SECS] apart
 * is a gap in the recording and takes the odometer's change instead. Without speed readings the
 * odometer's own changes are used; without an odometer, speed × time as it is.
 *
 * The speed reads a few % high on most cars, as speedometers do (on the dev Seal speed × time came
 * to 1.07× the odometer), and drag goes with its square, so where [scale] sits in a plausible band
 * for that the speed is corrected by it too ([speedScale]); outside it the speed is left alone.
 */
internal class TripDistance private constructor(
    private val scale: Double?,
    /** Multiplies the recorded speed into the speed the distance implies; 1 outside a plausible band. */
    val speedScale: Double
) {
    /** Metres covered between [a] and [b]. */
    fun stepM(a: TripDataPointEntity, b: TripDataPointEntity): Double {
        val dtSecs = (b.timestamp - a.timestamp) / 1000.0
        if (dtSecs <= 0.0) return 0.0
        val odometerM = odometerMetres(a, b)
        val speedTimeM = speedTimeMetres(a, b, dtSecs)
        return when {
            dtSecs > GAP_SECS && odometerM > 0.0 -> odometerM
            scale == null -> odometerM
            else -> speedTimeM * scale
        }
    }

    companion object {
        fun of(points: List<TripDataPointEntity>): TripDistance {
            var odometerM = 0.0
            var gapOdometerM = 0.0
            var speedTimeM = 0.0
            points.zipWithNext { a, b ->
                val dtSecs = (b.timestamp - a.timestamp) / 1000.0
                if (dtSecs <= 0.0) return@zipWithNext
                val odoM = odometerMetres(a, b)
                odometerM += odoM
                if (dtSecs > GAP_SECS && odoM > 0.0) gapOdometerM += odoM
                else speedTimeM += speedTimeMetres(a, b, dtSecs)
            }
            val sharedM = odometerM - gapOdometerM
            val scale = when {
                speedTimeM > 0.0 && sharedM > 0.0 -> sharedM / speedTimeM
                speedTimeM > 0.0 -> 1.0            // no odometer: speed × time as it is
                else -> null                       // no speed: the odometer's own changes
            }
            val speedScale = scale?.takeIf { it in SPEED_SCALE_MIN..SPEED_SCALE_MAX } ?: 1.0
            return TripDistance(scale, speedScale)
        }

        private fun odometerMetres(a: TripDataPointEntity, b: TripDataPointEntity): Double =
            ((b.odometer - a.odometer) * 1000.0).takeIf { it.isFinite() && it > 0.0 } ?: 0.0

        private fun speedTimeMetres(a: TripDataPointEntity, b: TripDataPointEntity, dtSecs: Double): Double {
            val v = (a.speed.coerceAtLeast(0.0) + b.speed.coerceAtLeast(0.0)) / 2.0 / 3.6
            return (v * dtSecs).takeIf { it.isFinite() } ?: 0.0
        }
    }
}
