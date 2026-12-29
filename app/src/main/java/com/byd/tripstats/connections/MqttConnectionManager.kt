package com.byd.tripstats.connections

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.byd.tripstats.data.model.VehicleTelemetry
import com.byd.tripstats.data.config.CarConfig
import com.hivemq.client.mqtt.MqttClient
import com.hivemq.client.mqtt.MqttClientTransportConfig
import com.hivemq.client.mqtt.MqttProxyProtocol
import com.hivemq.client.mqtt.datatypes.MqttQos
import com.hivemq.client.mqtt.mqtt3.Mqtt3AsyncClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject
import android.provider.Settings
import android.os.Build
import com.byd.tripstats.sdk.PackCurrentMeter
import com.byd.tripstats.sdk.acCompressorOnFrom
import com.byd.tripstats.ui.components.energyModeLabel
import com.byd.tripstats.util.DiagLog
import com.byd.tripstats.util.Geoid
import com.byd.tripstats.util.TailscaleManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.security.MessageDigest
import java.time.Instant
import kotlin.math.abs

class MqttConnectionManager(context: Context) {
    private val appContext = context.applicationContext
    private val lock = Any()
    private val inFlight = AtomicBoolean(false)
    private val eventFlushGate = EventFlushGate()
    @Volatile private var client: Mqtt3AsyncClient? = null
    @Volatile private var connected = false
    @Volatile private var lastEndpoint: String = ""
    // The tailnet route last written to diag.log, and the one whose connect failure was: one line
    // per route rather than one per retry tick.
    @Volatile private var loggedProxyRoute: String = ""
    @Volatile private var loggedProxyFailure: String = ""
    @Volatile private var currentDeviceId: String = ""
    // Which broker + device id we have already reconciled discovery against, so the common
    // case costs a string compare rather than rebuilding the whole set on every publish tick.
    @Volatile private var discoveryCheckedFor: String = ""
    @Volatile private var forceDiscoveryRepublish: Boolean = false
    @Volatile private var lastDiscoveryReconcileMs: Long = 0L
    @Volatile private var lastOnlineAssertMs: Long = 0L
    @Volatile private var lastKnownLat: Double = 0.0
    @Volatile private var lastKnownLon: Double = 0.0
    @Volatile private var lastKnownAlt: Double = 0.0
    @Volatile private var lastKnownHeading: Double? = null
    // The pack current's running total at the last update that got through.
    @Volatile private var lastSentPackCurrent: PackCurrentMeter.Reading? = null

    init {
        val prefs = appContext.getSharedPreferences("mqtt_gps_cache", android.content.Context.MODE_PRIVATE)
        lastKnownLat = Double.fromBits(prefs.getLong("lat", 0L))
        lastKnownLon = Double.fromBits(prefs.getLong("lon", 0L))
        lastKnownAlt = Double.fromBits(prefs.getLong("alt", 0L))
    }

    private fun persistGps() {
        appContext.getSharedPreferences("mqtt_gps_cache", android.content.Context.MODE_PRIVATE)
            .edit()
            .putLong("lat", lastKnownLat.toBits())
            .putLong("lon", lastKnownLon.toBits())
            .putLong("alt", lastKnownAlt.toBits())
            .apply()
    }

    private val availabilityTopic get() = "byd-trip-stats/$currentDeviceId/availability"
    private val stateTopic get() = "byd-trip-stats/$currentDeviceId/state"

    /**
     * [packCurrent] is where the pack current's running total stands (DiLink 3). With it, the current
     * goes out as its average since the last update that got through; without it (DiLink 5, or nothing
     * read yet) as the telemetry's own reading.
     */
    fun onTelemetry(
        telemetry: VehicleTelemetry,
        carConfig: CarConfig?,
        scope: CoroutineScope,
        packCurrent: PackCurrentMeter.Reading? = null,
    ) {
        val config = MqttConnectionStore.load(appContext)
        if (!config.enabled || config.brokerUrl.isBlank()) return
        val intervalMs = if (telemetry.isCarOn) {
            config.publishIntervalSeconds.coerceIn(1, 120) * 1000L
        } else {
            30_000L
        }
        val now = System.currentTimeMillis()
        val lastPublished = config.lastPublishAtMs
        if (lastPublished > 0L && now - lastPublished < intervalMs) return
        if (!inFlight.compareAndSet(false, true)) return

        scope.launch(Dispatchers.IO) {
            try {
                val amps = packCurrent?.let { PackCurrentMeter.average(lastSentPackCurrent, it).round(2) }
                    ?: telemetry.batteryTotalCurrent
                val ok = publish(buildPayload(telemetry, carConfig, amps), config, isPhevCar(carConfig))
                val status = if (ok) "MQTT publish ok" else "MQTT publish failed"
                if (ok) {
                    lastSentPackCurrent = packCurrent
                    MqttConnectionStore.updateStatus(appContext, status, now)
                } else {
                    MqttConnectionStore.updateStatus(appContext, status)
                }
            } finally {
                inFlight.set(false)
            }
        }
    }

    fun testPublish(telemetry: VehicleTelemetry, carConfig: CarConfig?): Pair<Boolean, String> {
        val config = MqttConnectionStore.load(appContext)
        if (!config.enabled || config.brokerUrl.isBlank()) {
            return false to "MQTT is not configured"
        }
        val ok = publish(buildPayload(telemetry, carConfig), config, isPhevCar(carConfig))
        val status = if (ok) "MQTT test publish ok" else "MQTT test publish failed"
        if (ok) {
            MqttConnectionStore.updateStatus(appContext, status, System.currentTimeMillis())
        } else {
            MqttConnectionStore.updateStatus(appContext, status)
        }
        return ok to status
    }

    /**
     * Forces the next connection check to send the discovery set again, whether or not the broker
     * is believed to have it. This is the remedy for a broker that lost its retained store, which
     * nothing observable from the car can detect.
     */
    fun requestDiscoveryRepublish() {
        forceDiscoveryRepublish = true
    }

    fun shutdown() {
        synchronized(lock) {
            runCatching { client?.disconnect() }
            client = null
            connected = false
            lastEndpoint = ""
        }
    }

    private fun ensureConnected(config: MqttConnectionConfig, isPhev: Boolean): Boolean {
        val resolvedId = resolveDeviceId(config)
        val host = config.brokerUrl.trim()
        val endpoint = "$host:${config.brokerPort}"
        // A broker on the tailnet can only be reached through the Tailscale daemon's SOCKS5
        // listener (see TailscaleManager.outboundProxyPort). The route is part of what a live
        // connection has to match, so Tailscale coming up or going away reconnects over the right
        // path; the discovery scope below stays on `endpoint`, which names the broker alone.
        val proxyPort = TailscaleManager.outboundProxyPort(appContext, host)
        val connectKey = if (proxyPort != null) "$endpoint via 127.0.0.1:$proxyPort" else endpoint
        val avTopic = "byd-trip-stats/$resolvedId/availability"
        val stTopic = "byd-trip-stats/$resolvedId/state"
        synchronized(lock) {
            if (connected && client != null && connectKey == lastEndpoint && resolvedId == currentDeviceId) {
                // Test & Save asks for a republish over a connection that is already up, so this
                // path has to be able to send discovery as well — it is not only a connect-time job.
                // Unlike the connect path below this sits outside publish()'s try, and the service
                // scope has no handler, so anything thrown here would take the service down with it
                // — on DiLink-5 that is a relaunch loop. Nothing in there should throw; this is a
                // net, not a plan.
                runCatching { ensureDiscoveryPublished(config, resolvedId, avTopic, stTopic, endpoint, isPhev) }
                    .onFailure { Log.w(TAG, "Discovery check failed on the live connection", it) }
                return true
            }
            shutdown()
            lastEndpoint = connectKey
            currentDeviceId = resolvedId
            if (proxyPort != null && connectKey != loggedProxyRoute) {
                loggedProxyRoute = connectKey
                DiagLog.event(appContext, TAG, "MQTT: $host is on the tailnet — connecting through Tailscale (127.0.0.1:$proxyPort)")
            }

            // Built on its own and handed over whole: the proxy setting exists only here, and
            // mixing these calls with the client builder's own serverHost/ssl setters would leave
            // two transport configs, one of them silently ignored.
            val transport = MqttClientTransportConfig.builder()
                .serverHost(host)
                .serverPort(config.brokerPort.coerceIn(1, 65535))

            // WebSocket transport lets users front the broker with a reverse proxy
            // (nginx/Traefik/Caddy) that speaks HTTP/WS rather than raw MQTT TCP.
            if (config.useWebSocket) {
                transport.webSocketConfig()
                    // HiveMQ expects the path without a leading slash (e.g. "mqtt").
                    .serverPath(config.webSocketPath.trim().removePrefix("/").ifBlank { "mqtt" })
                    .applyWebSocketConfig()
            }

            // wss:// = WebSocket + TLS; otherwise TLS over raw TCP (mqtts).
            if (config.useTls) {
                transport.sslWithDefaultConfig()
            }

            // HiveMQ hands the proxy the broker's name unresolved, so a MagicDNS name is resolved
            // by tailscaled, which knows the tailnet's names; the head unit's DNS doesn't.
            if (proxyPort != null) {
                transport.proxyConfig()
                    .protocol(MqttProxyProtocol.SOCKS_5)
                    .host("127.0.0.1")
                    .port(proxyPort)
                    .applyProxyConfig()
            }

            // Do NOT use automaticReconnect — it reconnects internally and bypasses
            // ensureConnected(), so the availability "online" publish never fires
            // after a WiFi drop/LWT. We rely on ensureConnected() on every tick:
            // a failed publish resets connected=false and the next tick does a full
            // reconnect that re-publishes "online".
            val builder = MqttClient.builder()
                .useMqttVersion3()
                .identifier("BydTripStats")
                .transportConfig(transport.build())

            if (config.username.isNotBlank()) {
                builder.simpleAuth()
                    .username(config.username.trim())
                    .password(config.password.toByteArray())
                    .applySimpleAuth()
            }

            builder.identifier("BydTripStats-$resolvedId")
            val newClient = builder.buildAsync()
            val latch = CountDownLatch(1)
            var ok = false
            var failure: Throwable? = null
            // Set Last Will and Testament so Home Assistant sees offline on unexpected disconnect
            try {
                newClient.connectWith()
                    .cleanSession(true)
                    .willPublish()
                        .topic(avTopic)
                        .payload("offline".toByteArray(Charsets.UTF_8))
                        .qos(MqttQos.AT_LEAST_ONCE)
                        .retain(true)
                    .applyWillPublish()
                    .send()
                    .whenComplete { _, throwable ->
                        ok = throwable == null
                        if (throwable != null) {
                            failure = throwable
                            Log.e(TAG, "MQTT connect failed", throwable)
                        }
                        latch.countDown()
                    }
            } catch (t: Throwable) {
                // Fallback to normal connect if willPublish not supported by client
                newClient.connectWith()
                    .cleanSession(true)
                    .send()
                    .whenComplete { _, throwable ->
                        ok = throwable == null
                        if (throwable != null) {
                            failure = throwable
                            Log.e(TAG, "MQTT connect failed", throwable)
                        }
                        latch.countDown()
                    }
            }
            latch.await(10, TimeUnit.SECONDS)
            connected = ok
            client = if (ok) newClient else null
            // Release builds strip Log.e, and the tailnet route is the one nobody can check from
            // the car, so its first failure on each route goes to diag.log.
            if (ok) {
                loggedProxyFailure = ""
            } else if (proxyPort != null && connectKey != loggedProxyFailure) {
                loggedProxyFailure = connectKey
                val reason = failure
                    ?.let { t -> generateSequence(t) { it.cause }.take(3).joinToString(" <- ") { "${it.javaClass.simpleName}: ${it.message}" } }
                    ?: "no answer within 10 s"
                DiagLog.event(appContext, TAG, "MQTT: connecting through Tailscale failed — ${reason.take(300)}")
            }
            if (ok) {
                try {
                    // Discovery first (retained) so HA knows entities before seeing them go online
                    ensureDiscoveryPublished(config, resolvedId, avTopic, stTopic, endpoint, isPhev)
                    // Then mark available — state arrives right after from publish()
                    publishRetained(avTopic, "online")
                    lastOnlineAssertMs = System.currentTimeMillis()
                    subscribeToHomeAssistantStatus()
                } catch (e: Throwable) {
                    Log.w(TAG, "Failed to publish discovery/availability", e)
                }
            }
            return ok
        }
    }

    private fun publish(payload: JSONObject, config: MqttConnectionConfig, isPhev: Boolean): Boolean {
        if (!ensureConnected(config, isPhev)) return false
        val activeClient = client ?: return false
        val latch = CountDownLatch(1)
        var ok = false
        try {
            activeClient.publishWith()
                .topic(stateTopic)
                .payload(payload.toString().toByteArray(Charsets.UTF_8))
                .qos(MqttQos.AT_LEAST_ONCE)
                .retain(true)
                .send()
                .whenComplete { _, throwable ->
                    ok = throwable == null
                    if (throwable != null) {
                        Log.e(TAG, "MQTT publish failed", throwable)
                    }
                    latch.countDown()
                }
            latch.await(10, TimeUnit.SECONDS)
            if (!ok) synchronized(lock) { connected = false }
            // Re-assert retained "online" periodically. The will only ever publishes
            // "offline", and we otherwise publish "online" just once on connect — so a
            // stray "offline" (e.g. a retained will that lands after a same-client-id
            // takeover) can leave Home Assistant stuck "unavailable" even while state
            // keeps flowing. Re-asserting here lets availability self-heal within ~30s.
            if (ok) {
                val now = System.currentTimeMillis()
                if (now - lastOnlineAssertMs >= ONLINE_REASSERT_INTERVAL_MS) {
                    lastOnlineAssertMs = now
                    publishRetained(availabilityTopic, "online")
                }
                // Strictly after the state publish has succeeded, and strictly unable to affect
                // it: `ok` is already decided, and anything thrown in here is swallowed. A broker
                // that refuses the event topics — an ACL, a quota, a malformed payload — must not
                // be able to mark this connection dead or stall the next state tick.
                try {
                    flushEvents()
                } catch (t: Throwable) {
                    Log.w(TAG, "Event flush failed", t)
                }
            }
            return ok
        } catch (t: Throwable) {
            Log.e(TAG, "MQTT publish error", t)
            synchronized(lock) { connected = false }
            return false
        }
    }

    /**
     * Sends whatever closed while the broker was out of reach, on its own topic per kind.
     *
     * Deliberately fire-and-forget: the state tick is the thing that matters and must not wait on
     * these. An event is removed from the queue only once its send completes, so being killed
     * mid-flush costs a repeat rather than the summary itself; the queue's own cap is what stops a
     * permanently rejecting broker from growing it without limit. [eventFlushGate] keeps one flush
     * at a time, abandons one whose sends never settle, and backs off after a failure so a broker
     * that refuses the topics is not retried on every state tick.
     */
    private fun flushEvents() {
        val activeClient = client ?: return
        val deviceId = currentDeviceId
        if (deviceId.isBlank()) return
        if (!MqttConnectionStore.hasPendingEvents(appContext)) return
        val token = eventFlushGate.tryStart(SystemClock.elapsedRealtime()) ?: return

        val failedAny = AtomicBoolean(false)
        // The loop holds one count of its own, released in `finally`, so the gate cannot close
        // while sends are still being started — a send can settle before the next one begins.
        val outstanding = AtomicInteger(1)
        fun settle() {
            if (outstanding.decrementAndGet() == 0) {
                eventFlushGate.finish(token, !failedAny.get(), SystemClock.elapsedRealtime())
            }
        }
        try {
            // The oldest of each kind only — see oldestOfEachKind: sending a whole backlog at once
            // could leave an older summary as a topic's retained value.
            val batch = PendingEventQueue.oldestOfEachKind(
                MqttConnectionStore.readEvents(appContext), MqttConnectionStore::eventKindOf,
            )
            for (stored in batch) {
                outstanding.incrementAndGet()
                val message = try {
                    val envelope = JSONObject(stored)
                    val kind = envelope.getString(KEY_EVENT_KIND)
                    if (kind in EVENT_TOPICS) {
                        kind to envelope.getJSONObject(KEY_EVENT_PAYLOAD).toString().toByteArray(Charsets.UTF_8)
                    } else {
                        null
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Malformed queued event dropped", t)
                    null
                }
                if (message == null) {
                    // No topic will ever take this one, and an event stays queued until a send
                    // succeeds, so leaving it would retry it on every flush for ever. Not a
                    // failure of the broker, so it does not count towards the back-off.
                    MqttConnectionStore.removeEvent(appContext, stored)
                    settle()
                    continue
                }
                val (kind, payload) = message
                val sending = try {
                    activeClient.publishWith()
                        .topic("byd-trip-stats/$deviceId/$kind")
                        .payload(payload)
                        .qos(MqttQos.AT_LEAST_ONCE)
                        .retain(true)
                        .send()
                } catch (t: Throwable) {
                    Log.w(TAG, "Event publish failed, still queued", t)
                    null
                }
                if (sending == null) {
                    failedAny.set(true)
                    settle()
                    continue
                }
                sending.whenComplete { _, throwable ->
                    // Only here, and only on success. A kill anywhere before this line leaves the
                    // event on disk, which is the whole point of queuing it.
                    if (throwable == null) {
                        MqttConnectionStore.removeEvent(appContext, stored)
                    } else {
                        failedAny.set(true)
                        Log.w(TAG, "Event publish failed, still queued", throwable)
                    }
                    settle()
                }
            }
        } catch (t: Throwable) {
            failedAny.set(true)
            Log.w(TAG, "Event flush aborted, remaining events stay queued", t)
        } finally {
            settle()
        }
    }

    private fun publishRetained(topic: String, payload: String): Boolean {
        val activeClient = client ?: return false
        return try {
            val latch = CountDownLatch(1)
            var ok = false
            activeClient.publishWith()
                .topic(topic)
                .payload(payload.toByteArray(Charsets.UTF_8))
                .qos(MqttQos.AT_LEAST_ONCE)
                .retain(true)
                .send()
                .whenComplete { _, throwable ->
                    ok = throwable == null
                    if (throwable != null) Log.e(TAG, "publishRetained failed", throwable)
                    latch.countDown()
                }
            latch.await(5, TimeUnit.SECONDS)
            ok
        } catch (t: Throwable) {
            Log.w(TAG, "publishRetained error", t)
            false
        }
    }

    /**
     * Sends the discovery set only when the broker does not already have this exact one.
     *
     * Home Assistant reads the retained configs on its own subscribe, so restating all of them
     * after a dropped connection costs around 19.6 KB and tells nobody anything new. The fingerprint is persisted
     * rather than held in a field because on DiLink-5 the app process is killed and restarted
     * several times a day: a gate that lives only in memory is discarded with the process that
     * owns it, and every restart pays for the whole set again.
     */
    private fun ensureDiscoveryPublished(
        config: MqttConnectionConfig,
        resolvedId: String,
        avTopic: String,
        stTopic: String,
        endpoint: String,
        isPhev: Boolean
    ) {
        // The broker belongs in the key as much as the device id does: pointing the app at a new
        // broker leaves the old one's retained set behind and the new one with nothing.
        val scope = "$endpoint|$resolvedId"
        val checkKey = discoveryCheckKey(scope, isPhev)
        val now = System.currentTimeMillis()
        if (checkKey == discoveryCheckedFor &&
            !forceDiscoveryRepublish &&
            now - lastDiscoveryReconcileMs < DISCOVERY_REFRESH_INTERVAL_MS
        ) {
            return
        }

        val messages = buildDiscoveryMessages(config, resolvedId, avTopic, stTopic, isPhev)
        val fingerprint = fingerprintOf(scope, messages)
        val publishedAt = MqttConnectionStore.loadDiscoveryPublishedAt(appContext)
        val stale = discoveryIsStale(now, publishedAt)
        if (forceDiscoveryRepublish || stale || MqttConnectionStore.loadDiscoveryFingerprint(appContext) != fingerprint) {
            for ((topic, payload) in messages) {
                // A burst cut off halfway by a dropped connection must be sent again in full, so
                // stop at the first failure and leave the stored fingerprint alone — otherwise the
                // topics after the break stay missing until something else happens to change.
                if (!publishRetained(topic, payload)) return
            }
            MqttConnectionStore.saveDiscovery(appContext, fingerprint, now)
            lastDiscoveryReconcileMs = now
        } else {
            // Keep the in-memory clock on the set's own age, or a long-lived process would restart
            // the countdown on every check and never reach the refresh at all.
            lastDiscoveryReconcileMs = publishedAt
        }
        discoveryCheckedFor = checkKey
        forceDiscoveryRepublish = false
    }

    /**
     * Home Assistant publishes "online" to [HA_STATUS_TOPIC] when it starts, and a broker that was
     * recreated underneath it has lost every retained config. Re-sending on that birth message is
     * what puts the entities back before anyone notices they went.
     */
    private fun subscribeToHomeAssistantStatus() {
        val activeClient = client ?: return
        runCatching {
            activeClient.subscribeWith()
                .topicFilter(HA_STATUS_TOPIC)
                .qos(MqttQos.AT_LEAST_ONCE)
                .callback { message ->
                    // A retained copy is the broker replaying an old birth on our own subscribe,
                    // not Home Assistant restarting — acting on it would re-send the whole set on
                    // every connect. A real restart reaches a live subscription with retain unset.
                    if (message.isRetain) return@callback
                    val payload = String(message.payloadAsBytes, Charsets.UTF_8).trim()
                    if (payload.equals("online", ignoreCase = true)) {
                        // Raise the flag rather than publish from the broker's callback thread; the
                        // next telemetry tick sends the set through the path everything else uses.
                        forceDiscoveryRepublish = true
                    }
                }
                .send()
        }.onFailure { Log.w(TAG, "Could not subscribe to $HA_STATUS_TOPIC", it) }
    }

    /**
     * The discovery set, built but not sent, so it can be fingerprinted before we decide whether
     * the broker already holds it.
     */
    private fun buildDiscoveryMessages(
        config: MqttConnectionConfig,
        resolvedId: String,
        avTopic: String,
        stTopic: String,
        isPhev: Boolean
    ): List<Pair<String, String>> {
        val messages = mutableListOf<Pair<String, String>>()
        val displayName = config.friendlyName.trim().ifBlank { "BYD Trip Stats" }
        val device = JSONObject()
            .put("identifiers", org.json.JSONArray().put("byd-trip-stats_$resolvedId"))
            .put("name", displayName)
            .put("manufacturer", "angoikon")
            .put("model", "BYD vehicle")

        data class SensorDef(val id: String, val name: String, val unit: String?, val deviceClass: String?, val stateClass: String?, val valueTemplate: String? = null)

        val allSensors = listOf(
            SensorDef("current_datetime", "Current Datetime", null, "timestamp", null,
                valueTemplate = "{{ value_json.current_datetime | as_datetime | as_local }}"),
            SensorDef("soc", "State of Charge", "%", "battery", "measurement"),
            SensorDef("soc_panel", "SOC (Panel)", "%", "battery", "measurement"),
            SensorDef("battery_12v_voltage", "Battery 12V Voltage", "V", "voltage", null),
            SensorDef("battery_total_voltage", "Battery Total Voltage", "V", "voltage", null),
            SensorDef("battery_total_current", "Battery Total Current", "A", "current", "measurement"),
            SensorDef("electric_driving_range_km", "Driving Range", "km", null, "measurement"),
            SensorDef("total_discharge", "Total Discharge", "kWh", null, "measurement"),
            SensorDef("speed", "Speed", "km/h", "speed", null),
            SensorDef("gear", "Gear", null, null, null),
            SensorDef("odometer", "Odometer", "km", null, "total_increasing"),
            SensorDef("engine_power", "Engine Power", "kW", "power", "measurement"),
            SensorDef("engine_speed_front", "Engine Speed Front", "rpm", null, "measurement"),
            SensorDef("engine_speed_rear", "Engine Speed Rear", "rpm", null, "measurement"),
            // Gross charge power on cars with a working m33 getter (e.g. Seal); on m33-dead cars
            // (e.g. Atto 3) it falls back to a NET-into-battery rate that reads lower than engine_power
            // and dips with accessory/aircon load. See effectiveChargingPowerKw in BydVehicleDataSource.
            SensorDef("charging_power", "Charging Power", "kW", "power", "measurement"),
            SensorDef("fuel_percentage", "Fuel Percentage", "%", null, "measurement"),
            SensorDef("fuel_driving_range_km", "Fuel Driving Range", "km", null, "measurement"),
            SensorDef("drive_mode", "Drive Mode", null, null, null),
            SensorDef("regen_mode", "Regen Mode", null, null, null),
            // PHEV powertrain source (EV / Force EV / HEV / Fuel / Keep). Publishes
            // "—" on BEVs, where energyMode is always 0.
            SensorDef("energy_mode", "Energy Mode", null, null, null),
            SensorDef("location_latitude", "Latitude", null, null, null),
            SensorDef("location_longitude", "Longitude", null, null, null),
            SensorDef("location_altitude", "Altitude", "m", null, null),
            SensorDef("heading", "Heading", "°", null, null),
            SensorDef("ext_temp", "External Temperature", "°C", "temperature", "measurement"),
            SensorDef("cabin_temp", "Cabin Temperature", "°C", "temperature", "measurement"),
            SensorDef("soh", "State of Health", "%", null, "measurement"),
            SensorDef("statistic_soh", "Statistic SOH", "%", null, "measurement"), // Falls back to capacity-based soh or remaining-energy-based 
            SensorDef("available_power", "Available Power", "kW", "power", "measurement"),
            SensorDef("battery_remain_power_ev", "Battery Remaining Energy EV", "kWh", null, "measurement"),
            SensorDef("battery_pack_temp", "Battery Pack Temp", "°C", "temperature", "measurement"),
            SensorDef("battery_cell_temp_min", "Cell Temp Min", "°C", "temperature", "measurement"),
            SensorDef("battery_cell_temp_max", "Cell Temp Max", "°C", "temperature", "measurement"),
            SensorDef("battery_cell_temp_avg", "Cell Temp Avg", "°C", "temperature", "measurement"),
            SensorDef("cell_voltage_min", "Cell Voltage Min", "V", "voltage", "measurement"),
            SensorDef("cell_voltage_max", "Cell Voltage Max", "V", "voltage", "measurement"),
            SensorDef("wifi_ssid", "WiFi SSID", null, null, null),
            SensorDef("tyre_pressure_left_front_psi", "Tyre Pressure LF", "psi", null, "measurement"),
            SensorDef("tyre_pressure_right_front_psi", "Tyre Pressure RF", "psi", null, "measurement"),
            SensorDef("tyre_pressure_left_rear_psi", "Tyre Pressure LR", "psi", null, "measurement"),
            SensorDef("tyre_pressure_right_rear_psi", "Tyre Pressure RR", "psi", null, "measurement"),
            SensorDef("tyre_temperature_left_front_c", "Tyre Temp LF", "°C", "temperature", "measurement"),
            SensorDef("tyre_temperature_right_front_c", "Tyre Temp RF", "°C", "temperature", "measurement"),
            SensorDef("tyre_temperature_left_rear_c", "Tyre Temp LR", "°C", "temperature", "measurement"),
            SensorDef("tyre_temperature_right_rear_c", "Tyre Temp RR", "°C", "temperature", "measurement"),
        )

        for ((id, name, unit, deviceClass, stateClass, valueTemplate) in allSensors) {
            if (!advertisesSensor(id, isPhev)) continue

            val discovery = JSONObject()
                .put("name", "$name")
                .put("unique_id", "byd-trip-stats_${resolvedId}_$id")
                .put("state_topic", stTopic)
                .put("value_template", valueTemplate ?: "{{ value_json.$id }}")
                .put("availability_topic", avTopic)
                .put("device", device)

            if (unit != null) discovery.put("unit_of_measurement", unit)
            if (deviceClass != null) discovery.put("device_class", deviceClass)
            if (stateClass != null) discovery.put("state_class", stateClass)

            val topic = "homeassistant/sensor/$resolvedId/$id/config"
            messages += topic to discovery.toString().replace("\\/", "/")
        }

        data class BinarySensorDef(val id: String, val name: String, val deviceClass: String?, val valueTemplate: String? = null)
        val binarySensors = listOf(
            BinarySensorDef("is_charging", "Charging", "battery_charging"),
            BinarySensorDef("car_on", "Car On", "running"),
            // device_class lock: ON = Unlocked, OFF = Locked — invert so true (locked) maps to OFF
            BinarySensorDef("car_locked", "Locked", "lock",
                valueTemplate = "{{ (not value_json.car_locked) | lower }}"),
            BinarySensorDef("any_door_opened", "Door Open", "door"),
            BinarySensorDef("ac_compressor_on", "AC Compressor", "running"),
        )
        for ((id, name, deviceClass, valueTemplate) in binarySensors) {
            val discovery = JSONObject()
                .put("name", "$name")
                .put("unique_id", "byd-trip-stats_${resolvedId}_$id")
                .put("state_topic", stTopic)
                .put("value_template", valueTemplate ?: "{{ value_json.$id | lower }}")
                .put("payload_on", "true")
                .put("payload_off", "false")
                .put("availability_topic", avTopic)
                .put("device", device)

            if (deviceClass != null) discovery.put("device_class", deviceClass)

            val topic = "homeassistant/binary_sensor/$resolvedId/$id/config"
            messages += topic to discovery.toString().replace("\\/", "/")
        }
        // Sent after the set that replaces them, so a burst cut short by a dropped connection
        // leaves the broker with the old entities rather than with none.
        messages += retiredFuelTopics(resolvedId, isPhev)
        return messages
    }

    private fun resolveDeviceId(config: MqttConnectionConfig): String {
        val provided = config.friendlyName.trim()
        return if (provided.isNotEmpty()) {
            provided.replace("[^a-zA-Z0-9_-]".toRegex(), "_")
        } else {
            val androidId = Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
            (androidId ?: appContext.packageName).replace("[^a-zA-Z0-9_-]".toRegex(), "_")
        }
    }

    private fun buildPayload(
        telemetry: VehicleTelemetry,
        carConfig: CarConfig?,
        batteryAmps: Double? = telemetry.batteryTotalCurrent,
    ): JSONObject {
        val isPhev = isPhevCar(carConfig)
        val payload = JSONObject()
        payload.put("current_datetime", Instant.now().toString())
        putReadTotals(
            payload,
            soc = telemetry.soc,
            socPanel = telemetry.socPanel,
            totalDischarge = telemetry.totalDischarge,
            odometer = telemetry.odometer,
        )
        payload.put("battery_12v_voltage", telemetry.battery12vVoltage)
        payload.put("battery_total_voltage", telemetry.batteryTotalVoltage)
        batteryAmps?.let { payload.put("battery_total_current", it) }
        payload.put("electric_driving_range_km", telemetry.electricDrivingRangeKm)
        payload.put("speed", telemetry.locationGpsSpeed?.takeIf { it > 0.1 } ?: telemetry.speed)
        payload.put("gear", telemetry.gear)
        payload.put("engine_power", telemetry.enginePower)
        payload.put("engine_speed_front", telemetry.engineSpeedFront)
        payload.put("engine_speed_rear", telemetry.engineSpeedRear)
        payload.put("is_charging", telemetry.isCharging)
        payload.put("charging_power", telemetry.chargingPower)
        payload.put("car_on", telemetry.isCarOn)
        payload.put("car_locked", telemetry.carLocked > 0)
        payload.put("any_door_opened", telemetry.anyDoorOpened > 0)
        acCompressorOnFrom(telemetry.acCompressorMode, telemetry.isCarOn)?.let { payload.put("ac_compressor_on", it) }
        if (isPhev) {
            payload.put("fuel_percentage", telemetry.fuelPercentage)
            payload.put("fuel_driving_range_km", telemetry.fuelDrivingRangeKm)
        }
        payload.put("drive_mode", telemetry.driveModeName)
        payload.put("regen_mode", telemetry.regenModeName)
        // PHEV only, on the same rule as the fuel gauges above. Gated on the car, not on
        // energyMode != 0: the DiLink-3 poll stores getEnergyMode for every car and a BEV Seal
        // reports 1 (=EV), which would publish a meaningless "EV" on every BEV.
        payload.put(
            "energy_mode",
            if (isPhev && telemetry.energyMode != 0) energyModeLabel(telemetry.energyMode) else "—"
        )
        var gpsUpdated = false
        telemetry.locationLatitude.takeIf { it != 0.0 }?.let { lastKnownLat = it; gpsUpdated = true }
        telemetry.locationLongitude.takeIf { it != 0.0 }?.let { lastKnownLon = it; gpsUpdated = true }
        telemetry.locationAltitude.takeIf { it != 0.0 && it.isFinite() }?.let { lastKnownAlt = it; gpsUpdated = true }
        telemetry.locationOrientation?.takeIf { it.isFinite() }?.let { lastKnownHeading = it.toDouble() }
        if (gpsUpdated) persistGps()
        if (lastKnownLat != 0.0) payload.put("location_latitude", lastKnownLat)
        if (lastKnownLon != 0.0) payload.put("location_longitude", lastKnownLon)
        // lastKnownAlt stays the GPS reading, as stored by every earlier version; it converts here.
        if (lastKnownAlt != 0.0) {
            payload.put("location_altitude", Geoid.aboveSeaLevel(lastKnownAlt, lastKnownLat, lastKnownLon).round(2))
        }
        lastKnownHeading?.let { payload.put("heading", it) }
        telemetry.instrumentOutCarTemperature?.let { payload.put("ext_temp", it) }
        telemetry.cabinTemperature?.let { payload.put("cabin_temp", it.round(1)) }
        telemetry.soh.takeIf { it > 0 }?.let { payload.put("soh", it) }
        telemetry.statisticBatterySoh?.takeIf { it > 0.0 }?.let { payload.put("statistic_soh", it.round(1)) }
        telemetry.statisticAvailPower?.let { payload.put("available_power", it.round(1)) }
        telemetry.batteryRemainPowerEV?.let { payload.put("battery_remain_power_ev", it.round(1)) }
        telemetry.batteryPackTemp.takeIf { it > 0.0 }?.let { payload.put("battery_pack_temp", it.round(1)) }
        telemetry.statisticCellTempMin?.let { payload.put("battery_cell_temp_min", it.round(1)) }
        telemetry.statisticCellTempMax?.let { payload.put("battery_cell_temp_max", it.round(1)) }
        telemetry.statisticCellTempAvg?.let { payload.put("battery_cell_temp_avg", it.round(1)) }
        telemetry.statisticCellVoltageMin?.let { payload.put("cell_voltage_min", it.round(3)) }
        telemetry.statisticCellVoltageMax?.let { payload.put("cell_voltage_max", it.round(3)) }
        telemetry.wifiSsid.takeIf { it.isNotBlank() }?.let { payload.put("wifi_ssid", it) }
        telemetry.tyrePressureLF.takeIf { it > 0.0 }?.let { payload.put("tyre_pressure_left_front_psi", it.round(2)) }
        telemetry.tyrePressureRF.takeIf { it > 0.0 }?.let { payload.put("tyre_pressure_right_front_psi", it.round(2)) }
        telemetry.tyrePressureLR.takeIf { it > 0.0 }?.let { payload.put("tyre_pressure_left_rear_psi", it.round(2)) }
        telemetry.tyrePressureRR.takeIf { it > 0.0 }?.let { payload.put("tyre_pressure_right_rear_psi", it.round(2)) }
        telemetry.tyreTempLF.takeIf { it > 0 }?.let { payload.put("tyre_temperature_left_front_c", it) }
        telemetry.tyreTempRF.takeIf { it > 0 }?.let { payload.put("tyre_temperature_right_front_c", it) }
        telemetry.tyreTempLR.takeIf { it > 0 }?.let { payload.put("tyre_temperature_left_rear_c", it) }
        telemetry.tyreTempRR.takeIf { it > 0 }?.let { payload.put("tyre_temperature_right_rear_c", it) }
        return payload
    }

    private fun Double.round(decimals: Int): Double {
        val factor = Math.pow(10.0, decimals.toDouble())
        return Math.round(this * factor) / factor
    }

    companion object {
        private const val TAG = "MqttConnectionMgr"
        private const val ONLINE_REASSERT_INTERVAL_MS = 30_000L
        internal const val KEY_EVENT_KIND = "kind"
        private const val KEY_EVENT_PAYLOAD = "payload"

        /**
         * The event kinds that get a topic, which is also the whitelist a queued kind is checked
         * against before it is ever interpolated into one. Alerts are absent on purpose: they are
         * advice about a condition, not a record of something that finished, and a retained alert
         * would outlive the state that caused it.
         */
        private val EVENT_TOPICS = setOf("trip", "charge_session")

        /**
         * Offers a closed trip or charge session to the broker, additively: a new retained topic
         * beside `state` and `availability`, and nothing a subscriber that has not asked for it
         * can observe. It contributes nothing to the discovery fingerprint, so it cannot trigger a
         * republish of the retained configs.
         *
         * Only queues. Publishing happens on the service's long-lived connection at its next tick,
         * which keeps the close path free of network work and means this is safe to call from
         * anywhere, including the cold start where a trip from the previous drive is finalised
         * before the client has finished connecting.
         */
        fun queueEvent(context: Context, kind: String, facts: Map<String, Any?>) {
            if (kind !in EVENT_TOPICS || facts.isEmpty()) return
            try {
                val config = MqttConnectionStore.load(context)
                // Nothing is stored when the user has no broker: an app that does not publish
                // should not accumulate things to publish.
                if (!config.enabled || config.brokerUrl.isBlank()) return
                val payload = JSONObject()
                for ((key, value) in facts) if (value != null) payload.put(key, value)
                val envelope = JSONObject()
                    .put(KEY_EVENT_KIND, kind)
                    .put(KEY_EVENT_PAYLOAD, payload)
                MqttConnectionStore.enqueueEvent(context.applicationContext, envelope.toString())
            } catch (t: Throwable) {
                Log.w(TAG, "Could not queue $kind event", t)
            }
        }
        private const val DISCOVERY_REFRESH_INTERVAL_MS = 24L * 60 * 60 * 1000
        private const val HA_STATUS_TOPIC = "homeassistant/status"

        /**
         * The two entities only a car with a tank can fill.
         *
         * On a BEV there is nothing to read. The SDK's getters answer with their sentinels,
         * 0xFF for the percentage and 0x7FE for the range, BydVehicleDataSource filters both to
         * null, and `toTelemetry` substitutes 0, so the published value is a flat 0 for ever and
         * Home Assistant draws an empty tank. That is why this is a gate and not a plausibility
         * check: 0 is also what a PHEV reports when it really is out of fuel, so no value read
         * from the field can tell the two cars apart.
         */
        val FUEL_SENSOR_IDS = listOf("fuel_percentage", "fuel_driving_range_km")

        /**
         * Whether this car burns anything. A car that has not been chosen yet reads as a BEV,
         * because advertising a tank that turns out not to exist is the harder of the two
         * mistakes to undo: the entity has to be deleted from the broker afterwards.
         */
        fun isPhevCar(car: CarConfig?): Boolean = car?.isPhev == true

        /**
         * The in-memory "already reconciled" key.
         *
         * It has to carry everything that decides what the set contains, and the broker scope
         * alone does not: choosing a different car in Settings changes the set without changing
         * the broker or the device id, and the manager outlives that change because the service
         * only restarts its telemetry loop. Without the flag in here, switching a PHEV to a BEV
         * leaves the two fuel entities advertised, and unfed, until the daily refresh.
         *
         * Deliberately not the string the fingerprint is scoped to. That one names where a set
         * was published, and widening it would move every existing PHEV's digest and cost them a
         * republish of its whole set for something that has not changed.
         */
        fun discoveryCheckKey(scope: String, isPhev: Boolean): String =
            "$scope|" + if (isPhev) "phev" else "bev"

        /** Whether [id] belongs in the discovery set for this car. */
        fun advertisesSensor(id: String, isPhev: Boolean): Boolean = isPhev || id !in FUEL_SENSOR_IDS

        /**
         * The state of charge and the car's running totals, each only once it has been read.
         *
         * Each falls back to 0 until the car reports it: after every start of the app, and on
         * DiLink 5 at a wake, when the lifetime discharge counter reads a sentinel and the poll
         * drops it. 0 is never a real value for any of them, but it went out as one. The odometer
         * is `total_increasing`, so Home Assistant takes a 0 as a meter reset. And a consumer that
         * worked out a day's consumption from `total_discharge` saw it fall to 0 and climb back by
         * the car's whole lifetime, about 700 kWh in a day without a single trip (Sealion 7,
         * 2026-11-13). So an unread one is left out, as the SoH, tyre and pack-temperature
         * readings already are.
         */
        internal fun putReadTotals(
            payload: JSONObject,
            soc: Double,
            socPanel: Int,
            totalDischarge: Double,
            odometer: Double,
        ) {
            if (soc > 0.0) payload.put("soc", soc)
            if (socPanel > 0) payload.put("soc_panel", socPanel)
            if (totalDischarge > 0.0) payload.put("total_discharge", totalDischarge)
            if (odometer > 0.0) payload.put("odometer", odometer)
        }

        /**
         * The deletions that have to ride along with a BEV's discovery set.
         *
         * An install that advertised the fuel gauges before this change left its configs retained
         * on the broker, and dropping them from the set does not remove them: Home Assistant would
         * keep both entities for ever, reading "Unknown" because nothing publishes the fields any
         * more. An empty retained payload is how MQTT deletes a retained message, and sending one
         * to a topic that was never published is a no-op, so a fresh install pays two small
         * messages once rather than needing to know its own history.
         */
        fun retiredFuelTopics(resolvedId: String, isPhev: Boolean): List<Pair<String, String>> =
            if (isPhev) emptyList()
            else FUEL_SENSOR_IDS.map { "homeassistant/sensor/$resolvedId/$it/config" to "" }

        /**
         * Whether the stored set is old enough to be worth restating.
         *
         * A broker that lost its retained messages — Mosquitto without persistence, a container
         * recreated — leaves Home Assistant with no entities and nothing to say so. Restating once
         * a day repairs that on its own; it is one burst a day against the eight a day this gate
         * was written to stop. A timestamp from the future means the head unit's clock moved, and
         * a set that can never expire is worse than one sent again.
         */
        fun discoveryIsStale(nowMs: Long, publishedAtMs: Long): Boolean =
            publishedAtMs <= 0L || nowMs < publishedAtMs || nowMs - publishedAtMs >= DISCOVERY_REFRESH_INTERVAL_MS

        /**
         * Digest of a discovery set, scoped to the broker and device id it was published under.
         *
         * Fields are separated by a NUL, which neither a topic nor a JSON payload can contain, so
         * moving text across the boundary between them cannot go unnoticed.
         */
        fun fingerprintOf(scope: String, messages: List<Pair<String, String>>): String {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(scope.toByteArray(Charsets.UTF_8))
            digest.update(0)
            for ((topic, payload) in messages) {
                digest.update(topic.toByteArray(Charsets.UTF_8))
                digest.update(0)
                digest.update(payload.toByteArray(Charsets.UTF_8))
                digest.update(0)
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
