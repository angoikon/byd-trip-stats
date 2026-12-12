package com.seanus94.tripstats.companion

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                CompanionApp()
            }
        }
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
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = { Text(t.label) }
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

@Composable
private fun Header(title: String, onRefresh: (() -> Unit)? = null, busy: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        if (onRefresh != null) IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, "Refresh") }
    }
}

@Composable
private fun InfoCard(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

@Composable
private fun Label(text: String) =
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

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

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Header(status?.car ?: "Your car", onRefresh = { refreshKey++ }, busy = busy)
        error?.let {
            InfoCard {
                Text(it, color = MaterialTheme.colorScheme.error)
                status?.let { s -> Text("Showing last reading from ${fmtDateTime(s.updatedAt)}.", style = MaterialTheme.typography.bodySmall) }
            }
        }
        val s = status ?: return@Column
        InfoCard {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Label("Battery")
                    Text("${"%.1f".format(s.soc)}%", fontSize = 40.sp, fontWeight = FontWeight.Bold)
                    if (s.socPanel > 0) Text("Dashboard ${s.socPanel}%", style = MaterialTheme.typography.bodySmall)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Label("Range (calculated)")
                    Text(
                        s.calculatedRangeKm?.let { "${it.roundToInt()} km" } ?: "—",
                        fontSize = 40.sp, fontWeight = FontWeight.Bold
                    )
                    Text("Car says ${s.carRangeKm} km", style = MaterialTheme.typography.bodySmall)
                }
            }
            LinearProgressIndicator(
                progress = { (s.soc / 100.0).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
            )
        }
        InfoCard {
            Label("Status")
            val state = when {
                !isLive -> "Asleep — last seen ${fmtTime(s.updatedAt)}"
                s.isCharging -> "Charging at ${"%.1f".format(s.chargingKw)} kW"
                s.isCarOn && s.speedKmh > 1 -> "Driving · ${s.speedKmh.roundToInt()} km/h · ${s.powerKw} kW"
                s.isCarOn -> "On · gear ${s.gear}"
                else -> "Parked"
            }
            Text(state, style = MaterialTheme.typography.titleMedium)
            if (isLive) Text("Updated ${fmtTime(s.updatedAt)}", style = MaterialTheme.typography.bodySmall)
        }
        InfoCard {
            Row {
                Column(Modifier.weight(1f)) {
                    Label("Outside")
                    Text(s.outsideTempC?.let { "$it °C" } ?: "—", style = MaterialTheme.typography.titleMedium)
                }
                Column(Modifier.weight(1f)) {
                    Label("Odometer")
                    Text("${s.odometerKm.roundToInt()} km", style = MaterialTheme.typography.titleMedium)
                }
                Column(Modifier.weight(1f)) {
                    Label("Battery health")
                    Text(if (s.soh > 0) "${s.soh}%" else "—", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        InfoCard {
            Label("Tyres (psi)")
            val t = s.tyrePsi
            fun f(v: Double) = if (v > 0) "%.1f".format(v) else "—"
            Row(Modifier.padding(top = 4.dp)) {
                Text("FL ${f(t[0])}", Modifier.weight(1f)); Text("FR ${f(t[1])}", Modifier.weight(1f))
            }
            Row {
                Text("RL ${f(t[2])}", Modifier.weight(1f)); Text("RR ${f(t[3])}", Modifier.weight(1f))
            }
        }
        if (s.lat != 0.0 && s.lon != 0.0) {
            OutlinedButton(
                onClick = {
                    val uri = Uri.parse("geo:${s.lat},${s.lon}?q=${s.lat},${s.lon}(Car)")
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            ) { Text("Show car on map") }
        }
        Spacer(Modifier.height(16.dp))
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
        Header("Trips", onRefresh = { load() }, busy = busy)
        error?.let { InfoCard { Text(it, color = MaterialTheme.colorScheme.error) } }
        LazyColumn(Modifier.fillMaxSize()) {
            items(trips, key = { it.id }) { t ->
                InfoCard {
                    Text(fmtDateTime(t.startTime), style = MaterialTheme.typography.titleSmall)
                    Row(Modifier.padding(top = 6.dp)) {
                        Column(Modifier.weight(1f)) {
                            Label("Distance")
                            Text(t.distanceKm?.let { "%.1f km".format(it) } ?: "—")
                        }
                        Column(Modifier.weight(1f)) {
                            Label("Consumption")
                            Text(if (t.kwhPer100 > 0) "%.1f kWh/100km".format(t.kwhPer100) else "—")
                        }
                    }
                    Row(Modifier.padding(top = 6.dp)) {
                        Column(Modifier.weight(1f)) {
                            Label("Battery")
                            Text("${t.startSoc.roundToInt()}% → ${t.endSoc.roundToInt()}%")
                        }
                        Column(Modifier.weight(1f)) {
                            Label("Time")
                            Text(fmtDuration(t.endTime - t.startTime))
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
        Header("Charging", onRefresh = { load() }, busy = busy)
        error?.let { InfoCard { Text(it, color = MaterialTheme.colorScheme.error) } }
        LazyColumn(Modifier.fillMaxSize()) {
            items(sessions, key = { it.id }) { c ->
                InfoCard {
                    Text(fmtDateTime(c.startTime), style = MaterialTheme.typography.titleSmall)
                    Row(Modifier.padding(top = 6.dp)) {
                        Column(Modifier.weight(1f)) {
                            Label("Added")
                            Text("%.1f kWh".format(c.kwhAdded))
                        }
                        Column(Modifier.weight(1f)) {
                            Label("Battery")
                            Text("${c.socStart.roundToInt()}% → ${c.socEnd.roundToInt()}%")
                        }
                    }
                    Row(Modifier.padding(top = 6.dp)) {
                        Column(Modifier.weight(1f)) {
                            Label("Peak / average")
                            Text("%.1f / %.1f kW".format(c.peakKw, c.avgKw))
                        }
                        Column(Modifier.weight(1f)) {
                            Label("Time")
                            Text(fmtDuration(c.endTime - c.startTime))
                        }
                    }
                }
            }
        }
    }
}

// ── Settings ─────────────────────────────────────────────────────────────────

@Composable
private fun SettingsScreen() {
    val context = LocalContext.current
    val prefs = remember { CompanionPrefs(context) }
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf(prefs.address) }
    var pin by remember { mutableStateOf(prefs.pin) }
    var result by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    var chargeDone by remember { mutableStateOf(prefs.alertChargeDone) }
    var lowSoc by remember { mutableStateOf(prefs.alertLowSoc) }
    var lowSocPct by remember { mutableStateOf(prefs.lowSocPct.toString()) }
    var tyres by remember { mutableStateOf(prefs.alertTyres) }
    var tyreMin by remember { mutableStateOf(prefs.tyreMinPsi.toString()) }
    var carEvents by remember { mutableStateOf(prefs.alertCarEvents) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Header("Settings")
        InfoCard {
            Text("Connection", style = MaterialTheme.typography.titleMedium)
            Text(
                "Use the car's Tailscale address (100.x.x.x or its .ts.net name) so this works away from home. " +
                    "The PIN is in the car app under Settings → App → Web Companion.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 6.dp)
            )
            OutlinedTextField(
                value = address, onValueChange = { address = it.trim() },
                label = { Text("Car address") }, placeholder = { Text("100.64.0.5") },
                singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = pin, onValueChange = { pin = it.trim() },
                label = { Text("PIN") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            )
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(enabled = !busy, onClick = {
                    prefs.address = address
                    prefs.pin = pin
                    scope.launch {
                        busy = true
                        result = try {
                            val s = withContext(Dispatchers.IO) { CarApi(context).run { login(); live() } }
                            if (s.available) "Connected to ${s.car ?: "the car"} ✓" else "Connected ✓ (no readings yet)"
                        } catch (e: Exception) { errorText(e) }
                        busy = false
                    }
                }) { Text("Save & test") }
                if (busy) CircularProgressIndicator(Modifier.padding(start = 12.dp).size(20.dp), strokeWidth = 2.dp)
            }
            result?.let { Text(it, modifier = Modifier.padding(top = 8.dp)) }
        }

        InfoCard {
            Text("Alerts", style = MaterialTheme.typography.titleMedium)
            Text(
                "Checked every 15 minutes while the car is awake. Parked charging can only be seen while the screen unit is on.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 6.dp)
            )
            SwitchRow("Charging finished", chargeDone) { chargeDone = it; prefs.alertChargeDone = it }
            SwitchRow("Battery low", lowSoc) { lowSoc = it; prefs.alertLowSoc = it }
            if (lowSoc) NumberField("Below (%)", lowSocPct) { v -> lowSocPct = v; v.toIntOrNull()?.let { prefs.lowSocPct = it } }
            SwitchRow("Low tyre pressure", tyres) { tyres = it; prefs.alertTyres = it }
            if (tyres) NumberField("Below (psi)", tyreMin) { v -> tyreMin = v; v.toIntOrNull()?.let { prefs.tyreMinPsi = it } }
            SwitchRow("Car app notifications (trips, charges)", carEvents) { carEvents = it; prefs.alertCarEvents = it }
            OutlinedButton(
                onClick = { Notify.show(context, 999, "Test alert", "Alerts from your car will look like this.") },
                modifier = Modifier.padding(top = 8.dp)
            ) { Text("Send test notification") }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.filter(Char::isDigit).take(2)) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
    )
}
