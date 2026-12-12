package com.seanus94.tripstats.companion

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ElectricCar
import androidx.compose.material.icons.filled.EvStation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.TireRepair
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Notify.ensureChannel(this)
        AlertWorker.schedule(this)
        if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent { CompanionTheme { CompanionApp() } }
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    LIVE("Live", Icons.Filled.ElectricCar),
    TRIPS("Trips", Icons.Filled.Route),
    CHARGING("Charging", Icons.Filled.EvStation),
    SETTINGS("Settings", Icons.Filled.Settings),
}

@Composable
private fun CompanionApp() {
    val context = LocalContext.current
    val prefs = remember { CompanionPrefs(context) }
    var tab by remember { mutableStateOf(if (prefs.address.isBlank()) Tab.SETTINGS else Tab.LIVE) }
    Scaffold(
        containerColor = Byd.Background,
        bottomBar = {
            NavigationBar(containerColor = Byd.StatusBar) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Byd.ElectricBlue,
                            selectedTextColor = Byd.ElectricBlue,
                            indicatorColor = Byd.AzureDeep,
                            unselectedIconColor = Byd.TextSecondary,
                            unselectedTextColor = Byd.TextSecondary,
                        )
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                Tab.LIVE -> LiveScreen()
                Tab.TRIPS -> TripsScreen()
                Tab.CHARGING -> ChargingScreen()
                Tab.SETTINGS -> SettingsScreen()
            }
        }
    }
}

// ── Formatting ───────────────────────────────────────────────────────────────

private fun fmtDateTime(ms: Long) = SimpleDateFormat("EEE d MMM, h:mm a", Locale.getDefault()).format(Date(ms))
private fun fmtTime(ms: Long) = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(ms))
private fun fmtDuration(ms: Long): String {
    val mins = (ms / 60_000).coerceAtLeast(0)
    return if (mins >= 60) "${mins / 60} h ${mins % 60} min" else "$mins min"
}
private fun errorText(e: Exception) = when (e) {
    is CarApi.NotConfigured -> "Set the car's address and PIN in Settings."
    is CarApi.BadPin -> "The PIN was rejected. Check it in Settings."
    else -> "Can't reach the car. It may be asleep (the screen unit shuts down a few minutes after switch-off), or Tailscale is off on this phone."
}

// ── Shared pieces ────────────────────────────────────────────────────────────

/** The car app's top bar: "trip stats" wordmark, then the car in teal capitals. */
@Composable
private fun TopBar(subtitle: String?, onRefresh: (() -> Unit)? = null, busy: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().background(Byd.StatusBar).padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("trip stats", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        if (!subtitle.isNullOrBlank()) {
            Box(Modifier.padding(horizontal = 10.dp).width(1.dp).height(22.dp).background(Byd.Outline))
            Text(
                subtitle.uppercase(), color = Byd.EcoTeal, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, modifier = Modifier.weight(1f)
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Byd.ElectricBlue)
        if (onRefresh != null) IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, "Refresh", tint = Byd.ElectricBlue) }
    }
}

@Composable
private fun ErrorTile(text: String, extra: String? = null) {
    Tile("Not connected", Byd.ErrorRedLight, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text(text, color = Color.White, style = MaterialTheme.typography.bodyMedium)
        extra?.let { Caption(it) }
    }
}

@Composable
private fun TileRow(content: @Composable RowScope.() -> Unit) =
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content
    )

/** Rounded battery bar in the battery accent. */
@Composable
private fun SocBar(soc: Double, charging: Boolean) {
    val frac = (soc / 100.0).toFloat().coerceIn(0f, 1f)
    Box(
        Modifier.fillMaxWidth().padding(top = 10.dp).height(10.dp)
            .clip(RoundedCornerShape(5.dp)).background(Byd.SurfaceVariant)
    ) {
        Box(
            Modifier.fillMaxHeight().fillMaxWidth(frac).clip(RoundedCornerShape(5.dp))
                .background(if (charging) Byd.Charging else Byd.Battery)
        )
    }
}

// ── Live ─────────────────────────────────────────────────────────────────────

@Composable
private fun LiveScreen() {
    val context = LocalContext.current
    val api = remember { CarApi(context) }
    val prefs = remember { CompanionPrefs(context) }
    var status by remember { mutableStateOf(prefs.lastLive()) }
    var isLive by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshKey) {
        while (true) {
            busy = true
            try {
                val s = withContext(Dispatchers.IO) { api.live() }
                if (s.available) { status = s; isLive = true; error = null }
                else { isLive = false; error = "The car app is running but has no readings yet." }
            } catch (e: Exception) {
                isLive = false
                error = errorText(e)
            }
            busy = false
            delay(10_000)
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(status?.car, onRefresh = { refreshKey++ }, busy = busy)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
            error?.let { ErrorTile(it, status?.let { s -> "Showing the last reading, from ${fmtDateTime(s.updatedAt)}." }) }
            val s = status ?: return@Column

            TileRow {
                Tile("Battery", Byd.Battery, Icons.Filled.BatteryChargingFull, Modifier.weight(1f)) {
                    Reading("%.1f".format(s.soc), "%", size = 34.sp)
                    Caption(if (s.socPanel > 0) "Dashboard ${s.socPanel}%" else "BMS reading")
                    SocBar(s.soc, s.isCharging)
                }
                Tile("Range", Byd.Range, Icons.Filled.Route, Modifier.weight(1f)) {
                    Reading(s.calculatedRangeKm?.let { "${it.roundToInt()}" } ?: "—", "km", size = 34.sp, color = Byd.Range)
                    Caption("Calculated · car says ${s.carRangeKm} km")
                }
            }

            val (statusTitle, statusColor, statusText) = when {
                !isLive -> Triple("Asleep", Byd.TextSecondary, "Last seen ${fmtTime(s.updatedAt)}")
                s.isCharging -> Triple("Charging", Byd.Charging, "%.1f kW".format(s.chargingKw))
                s.isCarOn && s.speedKmh > 1 -> Triple("Driving", Byd.Green, "${s.speedKmh.roundToInt()} km/h · ${s.powerKw} kW")
                s.isCarOn -> Triple("On", Byd.Green, "Gear ${s.gear}")
                else -> Triple("Parked", Byd.Azure, "Gear ${s.gear.ifBlank { "P" }}")
            }
            TileRow {
                Tile(statusTitle, statusColor, if (s.isCharging) Icons.Filled.Bolt else Icons.Filled.Speed, Modifier.weight(1f)) {
                    Text(statusText, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (isLive) Caption("Updated ${fmtTime(s.updatedAt)}")
                }
                Tile("Environment", Byd.Green, Icons.Filled.Public, Modifier.weight(1f)) {
                    Reading(s.outsideTempC?.toString() ?: "—", "°C")
                    Caption("Ambient")
                }
            }

            TileRow {
                Tile("Odometer", Byd.Azure, Icons.Filled.Speed, Modifier.weight(1f)) {
                    Reading("%.1f".format(s.odometerKm), "km")
                }
                Tile("Battery health", Byd.EcoTeal, Icons.Filled.HealthAndSafety, Modifier.weight(1f)) {
                    Reading(if (s.soh > 0) "${s.soh}" else "—", "%")
                    if (s.hvVoltage > 0) Caption("HV ${s.hvVoltage} V")
                }
            }

            TileRow {
                Tile("Tyres · psi", Byd.Violet, Icons.Filled.TireRepair, Modifier.fillMaxWidth()) {
                    fun f(v: Double) = if (v > 0) "%.1f".format(v) else "—"
                    val t = s.tyrePsi
                    Row {
                        TyreReading("FL", f(t[0]), Modifier.weight(1f)); TyreReading("FR", f(t[1]), Modifier.weight(1f))
                        TyreReading("RL", f(t[2]), Modifier.weight(1f)); TyreReading("RR", f(t[3]), Modifier.weight(1f))
                    }
                }
            }

            if (s.lat != 0.0 && s.lon != 0.0) {
                OutlinedButton(
                    onClick = {
                        val uri = Uri.parse("geo:${s.lat},${s.lon}?q=${s.lat},${s.lon}(Car)")
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                    },
                    border = androidx.compose.foundation.BorderStroke(1.dp, Byd.Azure),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Byd.ElectricBlue),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Filled.Place, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Show car on map")
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun TyreReading(label: String, value: String, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Text(label, color = Byd.TextSecondary, fontSize = 12.sp)
        Spacer(Modifier.width(4.dp))
        Text(value, color = Byd.Green, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ── Trips ────────────────────────────────────────────────────────────────────

@Composable
private fun TripsScreen() {
    val context = LocalContext.current
    val api = remember { CarApi(context) }
    var trips by remember { mutableStateOf<List<Trip>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun load() = scope.launch {
        busy = true
        try { trips = withContext(Dispatchers.IO) { api.trips() }; error = null }
        catch (e: Exception) { error = errorText(e) }
        busy = false
    }
    LaunchedEffect(Unit) { load() }

    Column(Modifier.fillMaxSize()) {
        TopBar("Trips", onRefresh = { load() }, busy = busy)
        error?.let { ErrorTile(it) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 6.dp)) {
            items(trips, key = { it.id }) { t ->
                Tile(fmtDateTime(t.startTime), Byd.EcoTeal, Icons.Filled.Route,
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row {
                        Column(Modifier.weight(1f)) {
                            Reading(t.distanceKm?.let { "%.1f".format(it) } ?: "—", "km")
                            Caption("Distance")
                        }
                        Column(Modifier.weight(1f)) {
                            Reading(if (t.kwhPer100 > 0) "%.1f".format(t.kwhPer100) else "—", "kWh/100km", color = Byd.Range)
                            Caption("Consumption")
                        }
                    }
                    Row(Modifier.padding(top = 8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Reading("${t.startSoc.roundToInt()}→${t.endSoc.roundToInt()}", "%", size = 18.sp, color = Byd.Battery)
                            Caption("Battery")
                        }
                        Column(Modifier.weight(1f)) {
                            Reading(fmtDuration(t.endTime - t.startTime), size = 18.sp)
                            Caption("Time")
                        }
                    }
                }
            }
        }
    }
}

// ── Charging ─────────────────────────────────────────────────────────────────

@Composable
private fun ChargingScreen() {
    val context = LocalContext.current
    val api = remember { CarApi(context) }
    var sessions by remember { mutableStateOf<List<ChargeSession>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun load() = scope.launch {
        busy = true
        try { sessions = withContext(Dispatchers.IO) { api.charges() }; error = null }
        catch (e: Exception) { error = errorText(e) }
        busy = false
    }
    LaunchedEffect(Unit) { load() }

    Column(Modifier.fillMaxSize()) {
        TopBar("Charging", onRefresh = { load() }, busy = busy)
        error?.let { ErrorTile(it) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 6.dp)) {
            items(sessions, key = { it.id }) { c ->
                Tile(fmtDateTime(c.startTime), Byd.Charging, Icons.Filled.EvStation,
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row {
                        Column(Modifier.weight(1f)) {
                            Reading("%.1f".format(c.kwhAdded), "kWh", color = Byd.Charging)
                            Caption("Added")
                        }
                        Column(Modifier.weight(1f)) {
                            Reading("${c.socStart.roundToInt()}→${c.socEnd.roundToInt()}", "%", color = Byd.Battery)
                            Caption("Battery")
                        }
                    }
                    Row(Modifier.padding(top = 8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Reading("%.1f / %.1f".format(c.peakKw, c.avgKw), "kW", size = 18.sp)
                            Caption("Peak / average")
                        }
                        Column(Modifier.weight(1f)) {
                            Reading(fmtDuration(c.endTime - c.startTime), size = 18.sp)
                            Caption("Time")
                        }
                    }
                }
            }
        }
    }
}

// ── Settings ─────────────────────────────────────────────────────────────────

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Byd.Azure,
    unfocusedBorderColor = Byd.Outline,
    focusedLabelColor = Byd.ElectricBlue,
    cursorColor = Byd.ElectricBlue,
)

@Composable
private fun SettingsScreen() {
    val context = LocalContext.current
    val prefs = remember { CompanionPrefs(context) }
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf(prefs.address) }
    var pin by remember { mutableStateOf(prefs.pin) }
    var result by remember { mutableStateOf<String?>(null) }
    var ok by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    var chargeDone by remember { mutableStateOf(prefs.alertChargeDone) }
    var lowSoc by remember { mutableStateOf(prefs.alertLowSoc) }
    var lowSocPct by remember { mutableStateOf(prefs.lowSocPct.toString()) }
    var tyres by remember { mutableStateOf(prefs.alertTyres) }
    var tyreMin by remember { mutableStateOf(prefs.tyreMinPsi.toString()) }
    var carEvents by remember { mutableStateOf(prefs.alertCarEvents) }

    Column(Modifier.fillMaxSize()) {
        TopBar("Settings")
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
            Tile("Connection", Byd.ElectricBlue, Icons.Filled.Link,
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                Caption("Use the car's Tailscale address (100.x.x.x or its .ts.net name) so this works away from home. " +
                    "The PIN is in the car app under Settings → App → Web Companion.")
                OutlinedTextField(
                    value = address, onValueChange = { address = it.trim() },
                    label = { Text("Car address") }, placeholder = { Text("100.64.0.5") },
                    singleLine = true, colors = fieldColors(),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
                OutlinedTextField(
                    value = pin, onValueChange = { pin = it.trim() },
                    label = { Text("PIN") }, singleLine = true, colors = fieldColors(),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = Byd.Azure),
                        onClick = {
                            prefs.address = address
                            prefs.pin = pin
                            scope.launch {
                                busy = true
                                try {
                                    val s = withContext(Dispatchers.IO) { CarApi(context).run { login(); live() } }
                                    result = if (s.available) "Connected to ${s.car ?: "the car"}" else "Connected (no readings yet)"
                                    ok = true
                                } catch (e: Exception) { result = errorText(e); ok = false }
                                busy = false
                            }
                        }
                    ) { Text("Save & test") }
                    if (busy) CircularProgressIndicator(Modifier.padding(start = 12.dp).size(20.dp), strokeWidth = 2.dp, color = Byd.ElectricBlue)
                }
                result?.let { Text(it, color = if (ok) Byd.Green else Byd.ErrorRedLight, modifier = Modifier.padding(top = 8.dp)) }
            }

            Tile("Alerts", Byd.Charging, Icons.Filled.Notifications,
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                Caption("Checked every 15 minutes while the car is awake. Parked charging can only be seen while the screen unit is on.")
                SwitchRow("Charging finished", chargeDone) { chargeDone = it; prefs.alertChargeDone = it }
                SwitchRow("Battery low", lowSoc) { lowSoc = it; prefs.alertLowSoc = it }
                if (lowSoc) NumberField("Below (%)", lowSocPct) { v -> lowSocPct = v; v.toIntOrNull()?.let { prefs.lowSocPct = it } }
                SwitchRow("Low tyre pressure", tyres) { tyres = it; prefs.alertTyres = it }
                if (tyres) NumberField("Below (psi)", tyreMin) { v -> tyreMin = v; v.toIntOrNull()?.let { prefs.tyreMinPsi = it } }
                SwitchRow("Car app notifications (trips, charges)", carEvents) { carEvents = it; prefs.alertCarEvents = it }
                OutlinedButton(
                    onClick = { Notify.show(context, 999, "Test alert", "Alerts from your car will look like this.") },
                    border = androidx.compose.foundation.BorderStroke(1.dp, Byd.Azure),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Byd.ElectricBlue),
                    modifier = Modifier.padding(top = 8.dp)
                ) { Text("Send test notification") }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, modifier = Modifier.weight(1f))
        BydSwitch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.filter(Char::isDigit).take(2)) },
        label = { Text(label) },
        singleLine = true,
        colors = fieldColors(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
    )
}
