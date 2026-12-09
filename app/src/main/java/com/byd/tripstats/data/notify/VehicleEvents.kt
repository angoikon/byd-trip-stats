package com.byd.tripstats.data.notify

import com.byd.tripstats.data.analysis.TripChargeStop
import com.byd.tripstats.data.analysis.TripCharges
import android.content.Context
import android.util.Log
import com.byd.tripstats.connections.MqttConnectionManager
import com.byd.tripstats.data.analysis.TripReport
import com.byd.tripstats.data.entitlement.EntitlementManager
import com.byd.tripstats.data.local.entity.ChargingSessionEntity
import com.byd.tripstats.data.local.entity.TripEntity
import com.byd.tripstats.data.local.entity.TripStatsEntity
import com.byd.tripstats.data.preferences.PreferencesManager
import com.byd.tripstats.data.preferences.SocSource
import com.byd.tripstats.data.preferences.UnitSystem

/**
 * Where the app decides that something happened, and what it is called.
 *
 * The repositories and monitors call the `onX` methods here; this class builds the
 * [VehicleEvent] once and hands it to every channel: the [VehicleEventLog] that the web
 * companion's notification feed reads, and [TelegramNotifier] for the push. Adding a channel
 * means touching this file, not the recording code.
 *
 * The *semantics* of an event live here (is this close live? did the charge add anything? is
 * this user entitled to the alert?); the *delivery* rules — is a bot linked, is that push
 * switched on, retry on failure — belong to the channel.
 */
class VehicleEvents private constructor(private val context: Context) {

    private val appPrefs = PreferencesManager(context)
    private val log = VehicleEventLog.getInstance(context)
    private val telegram = TelegramNotifier.getInstance(context)

    /**
     * A state of charge in the source the user reads everywhere else in the app — the instrument
     * panel by default (Settings → Preferences → SoC source), with the BMS value as the fallback
     * when the panel figure is missing, which it is on firmwares that don't report it and on rows
     * recorded before it was stored. A stored 0 means "never set".
     */
    private fun preferredSoc(panel: Double?, bms: Double?): Double? =
        if (appPrefs.getCachedSocSource() == SocSource.PANEL) {
            panel?.takeIf { it > 0.0 } ?: bms
        } else {
            bms ?: panel?.takeIf { it > 0.0 }
        }

    /** Logs the one drop that has no number to report, so both exits leave a trace. */
    private fun preferredSocMissing(session: ChargingSessionEntity): Double? {
        Log.i(TAG, "Charging session ${session.id} has no end SoC in either source — not published")
        return null
    }

    /**
     * Trip summary, fired from `TripRepository.doEndTrip` once the trip row is final and its
     * stats exist. Every value is read back from the stored row — nothing is recomputed here — so
     * the card matches the trip's own screen: [energyRatePerKwh] is the FIFO cost-basis rate from
     * [com.byd.tripstats.data.analysis.CostAttribution] that the app prices trips with (NOT the
     * flat tariff, which would disagree with the app whenever a charge carried its own price),
     * and [fleetAvgEfficiency] is the lifetime average in kWh/100 km, already including this trip
     * since the row is written before the average is queried.
     *
     * **The notification channels take live closes only**, decided by [liveClose] — the caller's
     * own close path, not a guess from timestamps. A trip is not always closed when the driving
     * stops: the cold-start-recovery path finalises it on the *next* start, and on DiLink-5 that
     * is the normal path, since the OEM force-stops the app at ignition-off. Announcing it anyway
     * would buzz the user's phone with "Trip finished" at the moment they switch the car back on,
     * about the drive before.
     *
     * MQTT takes both, carrying [liveClose] in the payload. A retained topic read by a machine has
     * no present tense to lie about, and gating it the same way would leave DiLink-5 publishing no
     * trips at all.
     *
     * Note what this does NOT gate on: how long after parking the trip ended. The car-off timeout
     * is user-configurable, so someone who sets 45 minutes has *defined* their trip as ending 45
     * minutes after they park, and the summary correctly arrives then.
     */
    fun onTripFinished(
        trip: TripEntity,
        stats: TripStatsEntity?,
        fleetAvgEfficiency: Double?,
        energyRatePerKwh: Double?,
        liveClose: Boolean,
        /** Charges taken inside the trip (see TripCharges). */
        chargeStops: List<TripChargeStop> = emptyList(),
    ) {
        val distance = trip.distance ?: return
        if (distance < MIN_TRIP_DISTANCE_KM) return
        val avgSpeed = stats?.avgSpeed?.takeIf { it > 0.0 }
        val event = TelegramEventMessages.tripSummary(
                tripId = trip.id,
                distanceKm = distance,
                durationMs = trip.duration,
                energyKwh = trip.energyConsumed,
                efficiencyKwh100km = trip.efficiency,
                fleetAvgKwh100km = fleetAvgEfficiency,
                startSoc = preferredSoc(trip.startSocPanel, trip.startSoc) ?: trip.startSoc,
                endSoc = preferredSoc(trip.endSocPanel, trip.endSoc),
                avgSpeedKmh = avgSpeed,
                tripScore = TripReport.tripScore(trip, avgSpeed),
                energyRatePerKwh = energyRatePerKwh,
                currencySymbol = appPrefs.getCachedCurrencySymbol(),
                imperial = appPrefs.getCachedUnitSystem() == UnitSystem.IMPERIAL,
                startTimeMs = trip.startTime,
                endTimeMs = trip.endTime,
                socFromBms = appPrefs.getCachedSocSource() == SocSource.BMS,
                closedAtMs = System.currentTimeMillis(),
                // The same source preferredSoc picked for start/end above.
                socLegs = chargeStops.takeIf { it.isNotEmpty() }?.let {
                    val panel = appPrefs.getCachedSocSource() == SocSource.PANEL &&
                        trip.startSocPanel > 0.0 && (trip.endSocPanel ?: 0.0) > 0.0
                    TripCharges.socLegs(trip, it, panel)
                },
                carOnDurationMs = trip.carOnDuration,
                chargingDurationMs = trip.chargingDurationMs,
        )

        // The only place the channels disagree. The gate below is right for a push, which would
        // otherwise announce yesterday's drive at today's ignition; a retained topic read by a
        // machine has no present tense to lie about, and honouring it here would mean publishing
        // no trips at all on DiLink-5. How the close happened travels in the payload instead.
        MqttConnectionManager.queueEvent(context, "trip", event.facts + ("live_close" to liveClose))

        if (!liveClose) {
            Log.i(TAG, "Trip ${trip.id} closed from a reconstructed state — not announced")
            return
        }
        // Backstop only, for a close that is live by path but ancient by clock (a frozen service
        // coming back, a back-dated override). Never the mechanism above.
        val endTime = trip.endTime ?: return
        val endedAgoMs = System.currentTimeMillis() - endTime
        if (endedAgoMs > TRIP_MAX_AGE_MS) {
            Log.i(TAG, "Trip ${trip.id} ended ${endedAgoMs / 3_600_000} h ago — not announced")
            return
        }
        publish(event, pushEnabled = telegram.tripSummaryEnabled.value)
    }

    /**
     * A charging session that has just closed, fired from `ChargingRepository` by each of the
     * three paths that can finalise one. [origin] says which, and the channels split on it the
     * same way the trip above splits on `liveClose`: the push takes live closes here, MQTT takes
     * all three and carries [origin] in the payload. A recovered close can be news too
     * ([ChargeOrigin.isNews]), but that is known only a pause hold later, so its push comes
     * separately, through [onRecoveredChargeEnded].
     *
     * A charge the app did not witness is still a charge that happened, and leaving those off the
     * wire would publish the exception and withhold the rule. The payloads differ in vocabulary —
     * a trip carries the boolean `live_close`, a charge the three-valued `origin` — because a
     * charge can be unwatched in two ways that a consumer has to tell apart.
     *
     * [ratePerKwh] is resolved the charging screen's way (the session's own price, else the
     * global tariff, else null) so the cost line matches the session's own screen.
     *
     * Sessions that added almost nothing are dropped on every channel: the BMS can flap in and
     * out of charging on a handshake, and each flap closes a row.
     *
     * [stillNews] is false for a live close announced only at the next start, because the app
     * was stopped before it went out (`ChargingRepository.announceOrphans`): MQTT still takes it,
     * as it takes every close, but it is no longer news for the push.
     */
    fun onChargingSessionClosed(
        session: ChargingSessionEntity,
        ratePerKwh: Double?,
        origin: ChargeOrigin,
        stillNews: Boolean = true,
    ) {
        val event = chargingEvent(session, ratePerKwh, origin) ?: return
        MqttConnectionManager.queueEvent(context, "charge_session", event.facts)

        if (origin != ChargeOrigin.LIVE) {
            Log.i(TAG, "Charging session ${session.id} finalised as ${origin.wireName} — not announced")
            return
        }
        if (!stillNews) {
            Log.i(TAG, "Charging session ${session.id} closed live but announced late — not announced")
            return
        }
        publish(event, pushEnabled = telegram.chargingFinishedEnabled.value)
    }

    /**
     * The push for a recovered close that turned out to be news ([ChargeOrigin.isNews]): its last
     * sample was minutes old, and a pause hold later the charge had not carried on. BYD's daily
     * DiLink-3 restart produces exactly these. [onChargingSessionClosed] put it on the wire at the
     * close, so only the push and the companion's feed get it here.
     */
    fun onRecoveredChargeEnded(session: ChargingSessionEntity, ratePerKwh: Double?) {
        val event = chargingEvent(session, ratePerKwh, ChargeOrigin.RECOVERED) ?: return
        publish(event, pushEnabled = telegram.chargingFinishedEnabled.value)
    }

    /** The charging event for [session], or null when it is dropped on every channel (logged). */
    private fun chargingEvent(session: ChargingSessionEntity, ratePerKwh: Double?, origin: ChargeOrigin): VehicleEvent? {
        val socEnd = preferredSoc(session.socEndPanel, session.socEnd) ?: preferredSocMissing(session)
            ?: return null
        if ((session.kwhAdded ?: 0.0) < MIN_CHARGE_KWH) {
            // Said out loud because the row still exists: a session can clear the storage floor
            // and miss this one, and without a line here the only symptom is a charge in History
            // that the broker never heard of.
            Log.i(TAG, "Charging session ${session.id} added ${session.kwhAdded} kWh — below the floor, not published")
            return null
        }
        // A window that ends before it starts is a head unit whose clock stepped back, not a
        // charge. Publishing it would file the session ahead of itself on any timeline.
        val endTime = session.endTime
        if (endTime != null && endTime < session.startTime) {
            Log.w(TAG, "Charging session ${session.id} ends before it starts — clock step, not published")
            return null
        }
        return TelegramEventMessages.chargingFinished(
                sessionId = session.id,
                socEnd = socEnd,
                socStart = preferredSoc(session.socStartPanel, session.socStart) ?: session.socStart,
                kwhAdded = session.kwhAdded,
                receivedKwh = session.energyReceivedKwh,
                durationMs = session.endTime?.let { it - session.startTime },
                avgKw = session.avgKw,
                peakKw = session.peakKw,
                ratePerKwh = ratePerKwh,
                currencySymbol = appPrefs.getCachedCurrencySymbol(),
                socFromBms = appPrefs.getCachedSocSource() == SocSource.BMS,
                startTimeMs = session.startTime,
                endTimeMs = session.endTime,
                origin = origin,
                closedAtMs = System.currentTimeMillis(),
        )
    }

    /**
     * The Pro cell-imbalance alert, already debounced by its evaluator — which also gates it on
     * Pro. The entitlement is re-checked here so neither channel can outlive that gate if the
     * alert ever gains another caller.
     */
    fun onCellImbalance(spreadV: Double, thresholdV: Double, soc: Double) {
        if (!EntitlementManager.isProNow()) return
        publish(
            TelegramEventMessages.cellImbalance(spreadV, thresholdV, soc),
            pushEnabled = telegram.cellImbalanceEnabled.value,
        )
    }

    /**
     * Records the event for every channel. The log always gets it — the companion's feed is the
     * car's own history, not a mirror of what a bot was configured to forward — while the push
     * additionally honours its per-event switch.
     */
    private fun publish(event: VehicleEvent, pushEnabled: Boolean) {
        log.record(event)
        if (pushEnabled) telegram.send(event)
    }

    companion object {
        private const val TAG = "VehicleEvents"

        /** Shorter drives are parking manoeuvres, not trips worth announcing. */
        private const val MIN_TRIP_DISTANCE_KM = 0.5

        /** Below this a "session" is a charger handshake flap, not a charge. */
        private const val MIN_CHARGE_KWH = 0.5

        /** A live-path close whose trip nonetheless ended this long ago is history, not news. */
        private const val TRIP_MAX_AGE_MS = 6 * 60 * 60 * 1000L

        @Volatile private var INSTANCE: VehicleEvents? = null

        fun getInstance(context: Context): VehicleEvents =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: VehicleEvents(context.applicationContext).also { INSTANCE = it }
            }
    }
}
