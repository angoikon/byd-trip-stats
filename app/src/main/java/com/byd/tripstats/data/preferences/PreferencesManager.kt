package com.byd.tripstats.data.preferences

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.byd.tripstats.data.analysis.ElectricityTariff
import com.byd.tripstats.data.config.CarCatalog
import com.byd.tripstats.data.config.CarConfig
import com.byd.tripstats.sdk.DiLink5Platform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import java.util.Locale

// The backing file keeps its historical name so existing installs preserve
// their selected car and other preferences across upgrades.
private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "mqtt_settings")

private val SELECTED_CAR_ID             = stringPreferencesKey("selected_car_id")
private val LAST_SEEN_VERSION_CODE       = intPreferencesKey("last_seen_version_code")
private val DASHBOARD_ANIMATIONS_ENABLED = booleanPreferencesKey("dashboard_animations_enabled")
private val KEEP_SERVICE_ALIVE_WHEN_OFF  = booleanPreferencesKey("keep_service_alive_when_off")
private val WIFI_KEEPALIVE_WHEN_OFF      = booleanPreferencesKey("wifi_keepalive_when_off")
private val OPEN_ON_SWITCH_ON           = booleanPreferencesKey("open_on_switch_on")
private val OFF_STATE_MODE               = stringPreferencesKey("off_state_mode")
private val ELECTRICITY_PRICE            = doublePreferencesKey("electricity_price_per_kwh")
private val ELECTRICITY_PRICE_DC         = doublePreferencesKey("electricity_price_dc_per_kwh")
private val CURRENCY_SYMBOL              = stringPreferencesKey("currency_symbol")
// ISO currency code → the symbol used in the tariff currency picker (CostsSection.currencyOptions).
// Used only to pre-select a sensible default from the device locale on a fresh install.
private val LOCALE_CURRENCY_SYMBOLS = mapOf(
    "EUR" to "€", "GBP" to "£", "USD" to "$", "AUD" to "A$",
    "THB" to "฿", "BRL" to "R$", "MYR" to "RM",
)
private val SOH_BASELINE_EPOCH_MS        = longPreferencesKey("soh_baseline_epoch_ms") // legacy; migrated
private val SOH_EXCLUSION_MODE           = stringPreferencesKey("soh_exclusion_mode")   // AUTO|CUSTOM|OFF
private val SOH_CUSTOM_CUTOFF_MS         = longPreferencesKey("soh_custom_cutoff_ms")
private val UNIT_SYSTEM                  = stringPreferencesKey("unit_system")
private val THEME_MODE                   = stringPreferencesKey("theme_mode")
private val DASHBOARD_LAYOUT             = stringPreferencesKey("dashboard_layout")
private val CLASSIC_CHART_SIDE           = stringPreferencesKey("classic_chart_side")
private val CLASSIC_CARD_COLUMNS         = stringPreferencesKey("classic_card_columns")
private val DASHBOARD_CARD_ORDER         = stringPreferencesKey("dashboard_card_order")
private val DASHBOARD_HIDDEN_CARDS       = stringPreferencesKey("dashboard_hidden_cards")
private val DASHBOARD_CHART_HIDDEN       = booleanPreferencesKey("dashboard_chart_hidden")
private val DASHBOARD_POWER_ORDER        = stringPreferencesKey("dashboard_power_order")
private val ESSENTIALS_CARDS             = stringPreferencesKey("essentials_cards")
private val ESSENTIALS_TRIP_SIDE         = stringPreferencesKey("essentials_trip_side")
private val MUSIC_CONTROLS_SHOWN         = booleanPreferencesKey("music_controls_shown")
private val LYRICS_ALLOWED               = booleanPreferencesKey("lyrics_allowed")
private val SOC_SOURCE                   = stringPreferencesKey("soc_source")
private val RANGE_WINDOW                 = stringPreferencesKey("range_window")
private val DASHBOARD_SHOW_REMAINING_KWH = booleanPreferencesKey("dashboard_show_remaining_kwh")
private val DASHBOARD_SHOW_DISTANCE_SINCE_CHARGE = booleanPreferencesKey("dashboard_show_distance_since_charge")
private val DASHBOARD_SHOW_INSTANT_CONSUMPTION = booleanPreferencesKey("dashboard_show_instant_consumption")
private val DASHBOARD_SHOW_ALTITUDE      = booleanPreferencesKey("dashboard_show_altitude")
private val CAR_OFF_TIMEOUT_MINUTES      = intPreferencesKey("car_off_timeout_minutes")
private val PARKED_TIMEOUT_MINUTES       = intPreferencesKey("parked_timeout_minutes")
private val CONFIRM_BEFORE_AUTO_STOP     = booleanPreferencesKey("confirm_before_auto_stop")
private val MIN_TRIP_DISTANCE_KM         = doublePreferencesKey("min_trip_distance_km")
private val WEB_SERVER_ENABLED           = booleanPreferencesKey("web_server_enabled")
private val WEB_SERVER_PORT              = intPreferencesKey("web_server_port")
private val WEB_SERVER_PIN               = stringPreferencesKey("web_server_pin")
private val CELL_IMBALANCE_ALERT_ENABLED = booleanPreferencesKey("cell_imbalance_alert_enabled")
private val CELL_IMBALANCE_THRESHOLD_V   = doublePreferencesKey("cell_imbalance_threshold_v")
private val SETTINGS_BACKUP_CREDENTIALS  = booleanPreferencesKey("settings_backup_include_credentials")

const val DEFAULT_CAR_OFF_TIMEOUT_MINUTES = 3
const val DEFAULT_CONFIRM_BEFORE_AUTO_STOP = true
const val DEFAULT_MIN_TRIP_DISTANCE_KM    = 0.0
const val DEFAULT_CELL_IMBALANCE_THRESHOLD_V = 0.05   // 50 mV

class PreferencesManager(private val context: Context) {

    // ── Synchronous bootstrap cache ───────────────────────────────────────────
    // All UI-critical preferences are mirrored into SharedPreferences so
    // collectAsState(initial = cached) renders the correct value on the very
    // first frame without waiting for DataStore's async disk read.
    private val cache: SharedPreferences =
        context.getSharedPreferences("startup_cache", Context.MODE_PRIVATE)

    // ── Selected car ──────────────────────────────────────────────────────────

    val selectedCarId: Flow<String?> = context.dataStore.data
        .map { it[SELECTED_CAR_ID] }
        .onEach { id -> if (id != null) cache.edit().putString("selected_car_id", id).apply() }

    val selectedCarConfig: Flow<CarConfig?> = selectedCarId.map { CarCatalog.fromId(it) }

    fun getCachedSelectedCarId(): String? = cache.getString("selected_car_id", null)

    /** Synchronous — returns CarConfig immediately from SharedPreferences cache.
     *  Safe to call from any thread, including service onCreate/onStartCommand.
     */
    fun getCachedSelectedCarConfig(): com.byd.tripstats.data.config.CarConfig? =
        CarCatalog.fromId(getCachedSelectedCarId())

    suspend fun saveSelectedCar(carId: String) {
        context.dataStore.edit { it[SELECTED_CAR_ID] = carId }
        cache.edit().putString("selected_car_id", carId).apply()
    }

    suspend fun saveInitialSetup(carId: String) = saveSelectedCar(carId)

    suspend fun getSelectedCarId(): String? =
        context.dataStore.data.map { it[SELECTED_CAR_ID] }.first()

    suspend fun getSelectedCarConfig(): CarConfig? = CarCatalog.fromId(getSelectedCarId())

    // ── Animations ────────────────────────────────────────────────────────────

    val dashboardAnimationsEnabled: Flow<Boolean> = context.dataStore.data
        .map { it[DASHBOARD_ANIMATIONS_ENABLED] ?: false }   // off by default; users opt in
        .onEach { cache.edit().putBoolean("animations_enabled", it).apply() }

    /** Synchronous read — safe to use as collectAsState initial value. */
    fun getCachedAnimationsEnabled(): Boolean = cache.getBoolean("animations_enabled", false)

    suspend fun saveDashboardAnimationsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[DASHBOARD_ANIMATIONS_ENABLED] = enabled }
        cache.edit().putBoolean("animations_enabled", enabled).apply()
    }

    // ── Music controls ────────────────────────────────────────────────────────

    /** What's playing and its buttons, in the dashboard's top bar (media/MusicControls). */
    val musicControlsShown: Flow<Boolean> = context.dataStore.data
        .map { it[MUSIC_CONTROLS_SHOWN] ?: true }
        .onEach { cache.edit().putBoolean("music_controls_shown", it).apply() }

    fun getCachedMusicControlsShown(): Boolean = cache.getBoolean("music_controls_shown", true)

    suspend fun saveMusicControlsShown(shown: Boolean) {
        context.dataStore.edit { it[MUSIC_CONTROLS_SHOWN] = shown }
        cache.edit().putBoolean("music_controls_shown", shown).apply()
    }

    /** Whether lyrics may be looked up online (media/LyricsFinder): off until the user allows it. */
    val lyricsAllowed: Flow<Boolean> = context.dataStore.data
        .map { it[LYRICS_ALLOWED] ?: false }
        .onEach { cache.edit().putBoolean("lyrics_allowed", it).apply() }

    fun getCachedLyricsAllowed(): Boolean = cache.getBoolean("lyrics_allowed", false)

    suspend fun saveLyricsAllowed(allowed: Boolean) {
        context.dataStore.edit { it[LYRICS_ALLOWED] = allowed }
        cache.edit().putBoolean("lyrics_allowed", allowed).apply()
    }

    // ── Dashboard layout (Pro) ────────────────────────────────────────────────
    // CLASSIC is the chart-centric default for everyone; CARDS and ESSENTIALS are Pro
    // (DashboardLayout.requiresPro). Gating is enforced where the layout is shown
    // (DashboardLayout.shownWith); this only persists the user's choice.

    val dashboardLayout: Flow<DashboardLayout> = context.dataStore.data
        .map {
            it[DASHBOARD_LAYOUT]?.let { name -> runCatching { DashboardLayout.valueOf(name) }.getOrNull() }
                ?: DashboardLayout.CLASSIC
        }
        .onEach { cache.edit().putString("dashboard_layout", it.name).apply() }

    fun getCachedDashboardLayout(): DashboardLayout =
        cache.getString("dashboard_layout", null)
            ?.let { runCatching { DashboardLayout.valueOf(it) }.getOrNull() }
            ?: DashboardLayout.CLASSIC

    suspend fun saveDashboardLayout(layout: DashboardLayout) {
        context.dataStore.edit { it[DASHBOARD_LAYOUT] = layout.name }
        cache.edit().putString("dashboard_layout", layout.name).apply()
    }

    // ── Classic layout: the range chart's side ────────────────────────────────
    // Mirrored into the startup cache so the dashboard opens with the chart on its side,
    // without a first frame on the default one.

    val classicChartSide: Flow<ClassicChartSide> = context.dataStore.data
        .map {
            it[CLASSIC_CHART_SIDE]?.let { name -> runCatching { ClassicChartSide.valueOf(name) }.getOrNull() }
                ?: ClassicChartSide.START
        }
        .onEach { cache.edit().putString("classic_chart_side", it.name).apply() }

    fun getCachedClassicChartSide(): ClassicChartSide =
        cache.getString("classic_chart_side", null)
            ?.let { runCatching { ClassicChartSide.valueOf(it) }.getOrNull() }
            ?: ClassicChartSide.START

    suspend fun saveClassicChartSide(side: ClassicChartSide) {
        context.dataStore.edit { it[CLASSIC_CHART_SIDE] = side.name }
        cache.edit().putString("classic_chart_side", side.name).apply()
    }

    // ── Classic layout: one or two columns of vehicle cards at full width ─────
    // Mirrored into the startup cache, as the chart's side is, for the first frame.

    val classicCardColumns: Flow<ClassicCardColumns> = context.dataStore.data
        .map {
            it[CLASSIC_CARD_COLUMNS]?.let { name -> runCatching { ClassicCardColumns.valueOf(name) }.getOrNull() }
                ?: ClassicCardColumns.TWO
        }
        .onEach { cache.edit().putString("classic_card_columns", it.name).apply() }

    fun getCachedClassicCardColumns(): ClassicCardColumns =
        cache.getString("classic_card_columns", null)
            ?.let { runCatching { ClassicCardColumns.valueOf(it) }.getOrNull() }
            ?: ClassicCardColumns.TWO

    suspend fun saveClassicCardColumns(columns: ClassicCardColumns) {
        context.dataStore.edit { it[CLASSIC_CARD_COLUMNS] = columns.name }
        cache.edit().putString("classic_card_columns", columns.name).apply()
    }

    // All three are mirrored into the startup cache so the CARDS layout renders the
    // saved order/visibility on the very first frame — no flash of the default order.

    /** Ordered list of the customisable middle-section cards (CARDS layout). */
    val dashboardCardOrder: Flow<List<DashboardCardId>> = context.dataStore.data
        .map { DashboardCardId.parseOrder(it[DASHBOARD_CARD_ORDER]) }
        .onEach { cache.edit().putString("dashboard_card_order", it.joinToString(",") { id -> id.name }).apply() }

    fun getCachedDashboardCardOrder(): List<DashboardCardId> =
        DashboardCardId.parseOrder(cache.getString("dashboard_card_order", null))

    /** Cards the user has hidden in the CARDS layout. */
    val dashboardHiddenCards: Flow<Set<DashboardCardId>> = context.dataStore.data
        .map { DashboardCardId.parseHidden(it[DASHBOARD_HIDDEN_CARDS]) }
        .onEach { cache.edit().putString("dashboard_hidden_cards", it.joinToString(",") { id -> id.name }).apply() }

    fun getCachedDashboardHiddenCards(): Set<DashboardCardId> =
        DashboardCardId.parseHidden(cache.getString("dashboard_hidden_cards", null))

    suspend fun saveDashboardCardLayout(order: List<DashboardCardId>, hidden: Set<DashboardCardId>) {
        val orderCsv = order.joinToString(",") { id -> id.name }
        val hiddenCsv = hidden.joinToString(",") { id -> id.name }
        context.dataStore.edit {
            it[DASHBOARD_CARD_ORDER] = orderCsv
            it[DASHBOARD_HIDDEN_CARDS] = hiddenCsv
        }
        cache.edit().putString("dashboard_card_order", orderCsv).putString("dashboard_hidden_cards", hiddenCsv).apply()
    }

    /** The cards the Essentials layout shows under its trip card, in order (see [EssentialsCardId]). */
    val essentialsCards: Flow<List<EssentialsCardId>> = context.dataStore.data
        .map { EssentialsCardId.parseShown(it[ESSENTIALS_CARDS]) }
        .onEach { cache.edit().putString("essentials_cards", EssentialsCardId.toCsv(it)).apply() }

    fun getCachedEssentialsCards(): List<EssentialsCardId> =
        EssentialsCardId.parseShown(cache.getString("essentials_cards", null))

    suspend fun saveEssentialsCards(cards: List<EssentialsCardId>) {
        val csv = EssentialsCardId.toCsv(EssentialsCardId.parseShown(EssentialsCardId.toCsv(cards)))
        context.dataStore.edit { it[ESSENTIALS_CARDS] = csv }
        cache.edit().putString("essentials_cards", csv).apply()
    }

    // ── Essentials layout: the trip card's side for the trip, the car's picture on the other ──
    // Mirrored into the startup cache, as Classic's chart side is, for the first frame.

    val essentialsTripSide: Flow<EssentialsTripSide> = context.dataStore.data
        .map {
            it[ESSENTIALS_TRIP_SIDE]?.let { name -> runCatching { EssentialsTripSide.valueOf(name) }.getOrNull() }
                ?: EssentialsTripSide.START
        }
        .onEach { cache.edit().putString("essentials_trip_side", it.name).apply() }

    fun getCachedEssentialsTripSide(): EssentialsTripSide =
        cache.getString("essentials_trip_side", null)
            ?.let { runCatching { EssentialsTripSide.valueOf(it) }.getOrNull() }
            ?: EssentialsTripSide.START

    suspend fun saveEssentialsTripSide(side: EssentialsTripSide) {
        context.dataStore.edit { it[ESSENTIALS_TRIP_SIDE] = side.name }
        cache.edit().putString("essentials_trip_side", side.name).apply()
    }

    /** Order of the always-visible power-metric tiles (CARDS layout). */
    val dashboardPowerOrder: Flow<List<PowerMetricId>> = context.dataStore.data
        .map { PowerMetricId.parseOrder(it[DASHBOARD_POWER_ORDER]) }
        .onEach { cache.edit().putString("dashboard_power_order", it.joinToString(",") { id -> id.name }).apply() }

    fun getCachedDashboardPowerOrder(): List<PowerMetricId> =
        PowerMetricId.parseOrder(cache.getString("dashboard_power_order", null))

    suspend fun saveDashboardPowerOrder(order: List<PowerMetricId>) {
        val csv = order.joinToString(",") { id -> id.name }
        context.dataStore.edit { it[DASHBOARD_POWER_ORDER] = csv }
        cache.edit().putString("dashboard_power_order", csv).apply()
    }

    /** Whether the pinned centre range-projection chart is hidden (CARDS layout). */
    val dashboardChartHidden: Flow<Boolean> = context.dataStore.data
        .map { it[DASHBOARD_CHART_HIDDEN] ?: false }
        .onEach { cache.edit().putBoolean("dashboard_chart_hidden", it).apply() }

    fun getCachedDashboardChartHidden(): Boolean = cache.getBoolean("dashboard_chart_hidden", false)

    suspend fun saveDashboardChartHidden(hidden: Boolean) {
        context.dataStore.edit { it[DASHBOARD_CHART_HIDDEN] = hidden }
        cache.edit().putBoolean("dashboard_chart_hidden", hidden).apply()
    }

    // ── Keep service alive when off ───────────────────────────────────────────
    // When true, the telemetry service does NOT self-stop after carOff+notCharging.
    // Benefits: continuous 12V/SoC sampling, ADB-over-WiFi stays reachable without
    // remote-waking the car. Cost: small additional wake-lock/WiFi-lock load on
    // top of the BYD stock-process drain (which is the dominant component).
    // Defaulting to true: real-world data shows our app's contribution to off-state
    // drain is within measurement noise vs. the BYD GPS/telematics baseline, and
    // the convenience win is large.
    val keepServiceAliveWhenOff: Flow<Boolean> = context.dataStore.data
        .map { it[KEEP_SERVICE_ALIVE_WHEN_OFF] ?: true }
        .onEach { cache.edit().putBoolean("keep_service_alive_when_off", it).apply() }

    fun getCachedKeepServiceAliveWhenOff(): Boolean =
        cache.getBoolean("keep_service_alive_when_off", true)

    suspend fun saveKeepServiceAliveWhenOff(enabled: Boolean) {
        context.dataStore.edit { it[KEEP_SERVICE_ALIVE_WHEN_OFF] = enabled }
        cache.edit().putBoolean("keep_service_alive_when_off", enabled).apply()
    }

    // ── Wi-Fi keepalive when car is off ──────────────────────────────────────
    // Opt-in (default false): while the car is OFF, a privileged (UID-2000) loop re-runs
    // `svc wifi enable` when Wi-Fi drops, so the head unit stays reachable on the LAN
    // (web companion / adb / LAN MQTT) instead of the MCU cutting Wi-Fi minutes after park.
    // Guarded in the daemon by 12V + SoC + power-state so it can't flatten the 12V battery.
    // Needs the privileged adb setup; DiLink-3 only (see WifiKeepalive / TelemetryDaemonMain).
    val wifiKeepaliveWhenOff: Flow<Boolean> = context.dataStore.data
        .map { it[WIFI_KEEPALIVE_WHEN_OFF] ?: false }
        .onEach { cache.edit().putBoolean("wifi_keepalive_when_off", it).apply() }

    fun getCachedWifiKeepaliveWhenOff(): Boolean =
        cache.getBoolean("wifi_keepalive_when_off", false)

    suspend fun saveWifiKeepaliveWhenOff(enabled: Boolean) {
        context.dataStore.edit { it[WIFI_KEEPALIVE_WHEN_OFF] = enabled }
        cache.edit().putBoolean("wifi_keepalive_when_off", enabled).apply()
    }

    // Bring the app to the screen when the car is switched on (OpenOnSwitchOn). On by default;
    // DiLink-3 and DiLink 100 only.
    val openOnSwitchOn: Flow<Boolean> = context.dataStore.data
        .map { it[OPEN_ON_SWITCH_ON] ?: true }
        .onEach { cache.edit().putBoolean("open_on_switch_on", it).apply() }

    fun getCachedOpenOnSwitchOn(): Boolean =
        cache.getBoolean("open_on_switch_on", true)

    suspend fun saveOpenOnSwitchOn(enabled: Boolean) {
        context.dataStore.edit { it[OPEN_ON_SWITCH_ON] = enabled }
        cache.edit().putBoolean("open_on_switch_on", enabled).apply()
    }

    // ── Off-state mode ────────────────────────────────────────────────────────
    // Enum replacing the old boolean keepServiceAliveWhenOff:
    //   ENABLED    — service runs 24/7 (old true)
    //   DISABLED   — Minimal, removed in 2.21.0: runs as DEEP_SLEEP (see OffStateMode)
    //   DEEP_SLEEP — service stops after 5 min, no wakeups, car can fully deep sleep
    // Default is ENABLED (Always On) — the only mode that keeps parked telemetry and
    // off-state charging detection working on cars that cut head-unit power at park.
    // Backward compat: only an EXPLICIT legacy keepServiceAliveWhenOff=false is honoured
    // as DISABLED (and so runs as Deep Sleep); everyone else — new installs and the old
    // `true` default — gets Always On. An explicit OFF_STATE_MODE choice always wins.
    // Both readers return the mode in effect (effectiveOffStateMode): Always On on DiLink-5,
    // never Minimal; the cache and the store keep the user's own choice.

    val offStateMode: Flow<OffStateMode> = context.dataStore.data
        .map { prefs ->
            prefs[OFF_STATE_MODE]
                ?.let { runCatching { OffStateMode.valueOf(it) }.getOrNull() }
                ?: if (prefs[KEEP_SERVICE_ALIVE_WHEN_OFF] == false) OffStateMode.DISABLED
                   else OffStateMode.ENABLED
        }
        .onEach { cache.edit().putString("off_state_mode", it.name).apply() }
        .map { effectiveOffStateMode(it, DiLink5Platform.isDiLink5) }

    fun getCachedOffStateMode(): OffStateMode = effectiveOffStateMode(
        cache.getString("off_state_mode", null)
            ?.let { runCatching { OffStateMode.valueOf(it) }.getOrNull() }
            ?: if (cache.contains("keep_service_alive_when_off") && !getCachedKeepServiceAliveWhenOff())
                   OffStateMode.DISABLED
               else OffStateMode.ENABLED,
        DiLink5Platform.isDiLink5,
    )

    suspend fun saveOffStateMode(mode: OffStateMode) {
        context.dataStore.edit { it[OFF_STATE_MODE] = mode.name }
        cache.edit().putString("off_state_mode", mode.name).apply()
    }

    // ── Electricity cost ──────────────────────────────────────────────────────

    val electricityTariff: Flow<ElectricityTariff> = context.dataStore.data
        .map { ElectricityTariff(standard = it[ELECTRICITY_PRICE] ?: 0.0, dc = it[ELECTRICITY_PRICE_DC] ?: 0.0) }
        .onEach { cacheTariff(it) }

    fun getCachedElectricityTariff(): ElectricityTariff = ElectricityTariff(
        standard = cache.getFloat("electricity_price", 0f).toDouble(),
        dc = cache.getFloat("electricity_price_dc", 0f).toDouble(),
    )

    private fun cacheTariff(tariff: ElectricityTariff) {
        cache.edit()
            .putFloat("electricity_price", tariff.standard.toFloat())
            .putFloat("electricity_price_dc", tariff.dc.toFloat())
            .apply()
    }

    val currencySymbol: Flow<String> = context.dataStore.data
        .map { it[CURRENCY_SYMBOL] ?: localeDefaultCurrencySymbol() }
        .onEach { cache.edit().putString("currency_symbol", it).apply() }

    fun getCachedCurrencySymbol(): String =
        cache.getString("currency_symbol", localeDefaultCurrencySymbol()) ?: localeDefaultCurrencySymbol()

    /**
     * Currency symbol to pre-select on a fresh install, derived from the device's locale
     * (e.g. RM for Malaysia, ฿ for Thailand, $ for the US). Falls back to € for any locale
     * whose currency the app doesn't offer, or when the locale has no country. Only used as
     * the default — once the user saves a currency, that saved value wins.
     */
    private fun localeDefaultCurrencySymbol(): String = runCatching {
        val code = java.util.Currency.getInstance(java.util.Locale.getDefault()).currencyCode
        LOCALE_CURRENCY_SYMBOLS[code]
    }.getOrNull() ?: "€"

    suspend fun saveElectricityTariff(tariff: ElectricityTariff, symbol: String) {
        context.dataStore.edit {
            it[ELECTRICITY_PRICE]    = tariff.standard
            it[ELECTRICITY_PRICE_DC] = tariff.dc
            it[CURRENCY_SYMBOL]      = symbol
        }
        cacheTariff(tariff)
        cache.edit().putString("currency_symbol", symbol).apply()
    }

    // ── Version tracking ──────────────────────────────────────────────────────

    /** Returns 0 if never persisted (i.e. first install or fresh data). */
    suspend fun getLastSeenVersionCode(): Int =
        context.dataStore.data.map { it[LAST_SEEN_VERSION_CODE] ?: 0 }.first()

    suspend fun saveLastSeenVersionCode(versionCode: Int) {
        context.dataStore.edit { it[LAST_SEEN_VERSION_CODE] = versionCode }
    }

    // ── SoH degradation exclusion ─────────────────────────────────────────────
    // The battery degradation chart/trend/report excludes a span of early trips
    // whose SoH was recorded by the legacy *calculated* method (it under-estimated
    // SoH, producing a spurious dip-and-recover). This is a view filter only — it
    // never deletes data and is fully reversible.
    //
    // Three modes:
    //   AUTO   → exclude trips before the statistical-SoH cutover (the default)
    //   CUSTOM → exclude trips before [sohCustomCutoffMs]
    //   OFF    → include everything (legacy values may read low)
    // The effective cutoff is resolved in DashboardViewModel.

    /** Null until the user makes an explicit choice; resolved against the legacy key. */
    val sohExclusionMode: Flow<String?> = context.dataStore.data
        .map { it[SOH_EXCLUSION_MODE] }

    val sohCustomCutoffMs: Flow<Long?> = context.dataStore.data
        .map { it[SOH_CUSTOM_CUTOFF_MS] }

    /** Legacy "baseline" key, kept only so existing users' choice can be migrated. */
    val sohBaselineEpochMs: Flow<Long?> = context.dataStore.data
        .map { it[SOH_BASELINE_EPOCH_MS] }

    suspend fun saveSohExclusionMode(mode: String) {
        context.dataStore.edit {
            it[SOH_EXCLUSION_MODE] = mode
            it.remove(SOH_BASELINE_EPOCH_MS) // supersede the legacy key once a choice is made
        }
    }

    suspend fun saveSohCustomCutoffMs(epochMs: Long) {
        context.dataStore.edit {
            it[SOH_CUSTOM_CUTOFF_MS] = epochMs
            it[SOH_EXCLUSION_MODE] = "CUSTOM"
            it.remove(SOH_BASELINE_EPOCH_MS)
        }
    }

    // ── Unit system ───────────────────────────────────────────────────────────

    val unitSystem: Flow<UnitSystem> = context.dataStore.data
        .map { prefs ->
            prefs[UNIT_SYSTEM]
                ?.let { runCatching { UnitSystem.valueOf(it) }.getOrNull() }
                ?: localeDefaultUnitSystem()
        }
        .onEach { cache.edit().putString("unit_system", it.name).apply() }

    fun getCachedUnitSystem(): UnitSystem =
        cache.getString("unit_system", null)
            ?.let { runCatching { UnitSystem.valueOf(it) }.getOrNull() }
            ?: localeDefaultUnitSystem()

    suspend fun saveUnitSystem(system: UnitSystem) {
        context.dataStore.edit { it[UNIT_SYSTEM] = system.name }
        cache.edit().putString("unit_system", system.name).apply()
    }

    private fun localeDefaultUnitSystem(): UnitSystem =
        if (Locale.getDefault().country.uppercase() == "GB") UnitSystem.IMPERIAL
        else UnitSystem.METRIC

    // ── Theme mode ────────────────────────────────────────────────────────────

    val themeMode: Flow<ThemeMode> = context.dataStore.data
        .map { prefs ->
            prefs[THEME_MODE]
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM
        }
        .onEach { cache.edit().putString("theme_mode", it.name).apply() }

    fun getCachedThemeMode(): ThemeMode =
        cache.getString("theme_mode", null)
            ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: ThemeMode.SYSTEM

    suspend fun saveThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[THEME_MODE] = mode.name }
        cache.edit().putString("theme_mode", mode.name).apply()
    }

    // ── SoC source ────────────────────────────────────────────────────────────

    val socSource: Flow<SocSource> = context.dataStore.data
        .map { prefs ->
            prefs[SOC_SOURCE]
                ?.let { runCatching { SocSource.valueOf(it) }.getOrNull() }
                ?: SocSource.PANEL
        }
        .onEach { cache.edit().putString("soc_source", it.name).apply() }

    fun getCachedSocSource(): SocSource =
        cache.getString("soc_source", null)
            ?.let { runCatching { SocSource.valueOf(it) }.getOrNull() }
            ?: SocSource.PANEL

    suspend fun saveSocSource(source: SocSource) {
        context.dataStore.edit { it[SOC_SOURCE] = source.name }
        cache.edit().putString("soc_source", source.name).apply()
    }

    // ── Range projection window ───────────────────────────────────────────────

    val rangeWindow: Flow<RangeWindow> = context.dataStore.data
        .map { prefs ->
            prefs[RANGE_WINDOW]
                ?.let { runCatching { RangeWindow.valueOf(it) }.getOrNull() }
                ?: RangeWindow.DEFAULT
        }
        .onEach { cache.edit().putString("range_window", it.name).apply() }

    fun getCachedRangeWindow(): RangeWindow =
        cache.getString("range_window", null)
            ?.let { runCatching { RangeWindow.valueOf(it) }.getOrNull() }
            ?: RangeWindow.DEFAULT

    suspend fun saveRangeWindow(window: RangeWindow) {
        context.dataStore.edit { it[RANGE_WINDOW] = window.name }
        cache.edit().putString("range_window", window.name).apply()
    }

    // ── Dashboard battery readout: show remaining kWh instead of SoC % ──────────
    // Dashboard-only view flag on the live SoC tile. When true the tile shows the BMS
    // remaining-EV energy (powerBatteryRemainPowerEV) instead of a SoC percentage;
    // the underlying [socSource] (Panel/BMS) is left untouched so charts/history and the
    // Settings → Preferences choice are unaffected. Tapping the tile toggles this flag,
    // switching the view between the settings-chosen SoC and kWh remaining.
    val dashboardShowRemainingKwh: Flow<Boolean> = context.dataStore.data
        .map { it[DASHBOARD_SHOW_REMAINING_KWH] ?: false }
        .onEach { cache.edit().putBoolean("dashboard_show_remaining_kwh", it).apply() }

    fun getCachedDashboardShowRemainingKwh(): Boolean =
        cache.getBoolean("dashboard_show_remaining_kwh", false)

    suspend fun saveDashboardShowRemainingKwh(show: Boolean) {
        context.dataStore.edit { it[DASHBOARD_SHOW_REMAINING_KWH] = show }
        cache.edit().putBoolean("dashboard_show_remaining_kwh", show).apply()
    }

    // ── Dashboard distance readout: distance since the last charge ─────────────
    // Dashboard-only view flag on the Distance tile, the counterpart of
    // [dashboardShowRemainingKwh] on the SoC tile. When true the tile shows the distance
    // driven since the most recent charge instead of the current session's; tapping the
    // tile toggles it. Nothing recorded depends on it.
    val dashboardShowDistanceSinceCharge: Flow<Boolean> = context.dataStore.data
        .map { it[DASHBOARD_SHOW_DISTANCE_SINCE_CHARGE] ?: false }
        .onEach { cache.edit().putBoolean("dashboard_show_distance_since_charge", it).apply() }

    fun getCachedDashboardShowDistanceSinceCharge(): Boolean =
        cache.getBoolean("dashboard_show_distance_since_charge", false)

    suspend fun saveDashboardShowDistanceSinceCharge(show: Boolean) {
        context.dataStore.edit { it[DASHBOARD_SHOW_DISTANCE_SINCE_CHARGE] = show }
        cache.edit().putBoolean("dashboard_show_distance_since_charge", show).apply()
    }

    // ── Dashboard power readout: instant consumption ──────────────────────────
    // Dashboard-only view flag on the Power tile, like [dashboardShowRemainingKwh] on the SoC
    // tile. When true the tile shows the instant consumption (kWh/100 km) instead of the motor
    // power in kW; tapping the tile toggles it. Nothing recorded depends on it.
    val dashboardShowInstantConsumption: Flow<Boolean> = context.dataStore.data
        .map { it[DASHBOARD_SHOW_INSTANT_CONSUMPTION] ?: false }
        .onEach { cache.edit().putBoolean("dashboard_show_instant_consumption", it).apply() }

    fun getCachedDashboardShowInstantConsumption(): Boolean =
        cache.getBoolean("dashboard_show_instant_consumption", false)

    suspend fun saveDashboardShowInstantConsumption(show: Boolean) {
        context.dataStore.edit { it[DASHBOARD_SHOW_INSTANT_CONSUMPTION] = show }
        cache.edit().putBoolean("dashboard_show_instant_consumption", show).apply()
    }

    // ── Dashboard speed readout: altitude above sea level ─────────────────────
    // Dashboard-only view flag on the Speed tile, like [dashboardShowInstantConsumption] on the
    // Power tile. When true the tile shows the GPS altitude above sea level instead of the speed;
    // tapping the tile toggles it. Nothing recorded depends on it.
    val dashboardShowAltitude: Flow<Boolean> = context.dataStore.data
        .map { it[DASHBOARD_SHOW_ALTITUDE] ?: false }
        .onEach { cache.edit().putBoolean("dashboard_show_altitude", it).apply() }

    fun getCachedDashboardShowAltitude(): Boolean =
        cache.getBoolean("dashboard_show_altitude", false)

    suspend fun saveDashboardShowAltitude(show: Boolean) {
        context.dataStore.edit { it[DASHBOARD_SHOW_ALTITUDE] = show }
        cache.edit().putBoolean("dashboard_show_altitude", show).apply()
    }

    // ── Engine-off timeout (trip auto-end) ────────────────────────────────────
    // Minutes the trip stays open after the engine turns off. If the car comes
    // back on within this window the trip resumes seamlessly; otherwise it is
    // auto-ended. Read synchronously by TripRepository on every telemetry tick
    // so the cache mirror must always be in sync with DataStore.

    val carOffTimeoutMinutes: Flow<Int> = context.dataStore.data
        .map { it[CAR_OFF_TIMEOUT_MINUTES] ?: DEFAULT_CAR_OFF_TIMEOUT_MINUTES }
        .onEach { cache.edit().putInt("car_off_timeout_minutes", it).apply() }

    fun getCachedCarOffTimeoutMinutes(): Int =
        cache.getInt("car_off_timeout_minutes", DEFAULT_CAR_OFF_TIMEOUT_MINUTES)
            .coerceAtLeast(1)

    suspend fun saveCarOffTimeoutMinutes(minutes: Int) {
        val clamped = minutes.coerceAtLeast(1)
        context.dataStore.edit { it[CAR_OFF_TIMEOUT_MINUTES] = clamped }
        cache.edit().putInt("car_off_timeout_minutes", clamped).apply()
    }

    // Minutes in P with the car on after which a trip ends where it parked; 0 = never, the default.
    // Not used on DiLink 5, which reports no gear. Read synchronously by TripRepository.
    val parkedTimeoutMinutes: Flow<Int> = context.dataStore.data
        .map { it[PARKED_TIMEOUT_MINUTES] ?: 0 }
        .onEach { cache.edit().putInt("parked_timeout_minutes", it).apply() }

    fun getCachedParkedTimeoutMinutes(): Int =
        cache.getInt("parked_timeout_minutes", 0).coerceAtLeast(0)

    suspend fun saveParkedTimeoutMinutes(minutes: Int) {
        val clamped = minutes.coerceAtLeast(0)
        context.dataStore.edit { it[PARKED_TIMEOUT_MINUTES] = clamped }
        cache.edit().putInt("parked_timeout_minutes", clamped).apply()
    }

    // When true, an active trip that hits the car-off timeout while the app is in
    // the foreground is held (not auto-stopped) and a confirmation prompt is shown,
    // so a parked-but-occupied stop (e.g. taking a phone call) doesn't silently end
    // the trip. Backgrounded / screen-off parking still auto-stops as before.
    // Read synchronously by TripRepository, so the cache mirror must stay in sync.
    val confirmBeforeAutoStop: Flow<Boolean> = context.dataStore.data
        .map { it[CONFIRM_BEFORE_AUTO_STOP] ?: DEFAULT_CONFIRM_BEFORE_AUTO_STOP }
        .onEach { cache.edit().putBoolean("confirm_before_auto_stop", it).apply() }

    fun getCachedConfirmBeforeAutoStop(): Boolean =
        cache.getBoolean("confirm_before_auto_stop", DEFAULT_CONFIRM_BEFORE_AUTO_STOP)

    suspend fun saveConfirmBeforeAutoStop(enabled: Boolean) {
        context.dataStore.edit { it[CONFIRM_BEFORE_AUTO_STOP] = enabled }
        cache.edit().putBoolean("confirm_before_auto_stop", enabled).apply()
    }

    // ── Minimum trip distance ─────────────────────────────────────────────────
    // Trips shorter than this on auto-end are deleted (entity, datapoints,
    // segments, stats). Stored in km; the UI converts to/from miles when the
    // user has imperial units selected. 0.0 disables the filter.

    val minTripDistanceKm: Flow<Double> = context.dataStore.data
        .map { it[MIN_TRIP_DISTANCE_KM] ?: DEFAULT_MIN_TRIP_DISTANCE_KM }
        .onEach { cache.edit().putFloat("min_trip_distance_km", it.toFloat()).apply() }

    fun getCachedMinTripDistanceKm(): Double =
        cache.getFloat("min_trip_distance_km", DEFAULT_MIN_TRIP_DISTANCE_KM.toFloat()).toDouble()
            .coerceAtLeast(0.0)

    suspend fun saveMinTripDistanceKm(km: Double) {
        val clamped = km.coerceAtLeast(0.0)
        context.dataStore.edit { it[MIN_TRIP_DISTANCE_KM] = clamped }
        cache.edit().putFloat("min_trip_distance_km", clamped.toFloat()).apply()
    }

    // ── Cell imbalance alert ──────────────────────────────────────────────────
    // Opt-in notification fired by the telemetry service when the live cell
    // voltage spread (batteryCellVoltageMax − batteryCellVoltageMin) stays above
    // the configured threshold. Read synchronously on every telemetry tick, so
    // both the enabled flag and the threshold mirror into the cache.

    val cellImbalanceAlertEnabled: Flow<Boolean> = context.dataStore.data
        .map { it[CELL_IMBALANCE_ALERT_ENABLED] ?: false }
        .onEach { cache.edit().putBoolean("cell_imbalance_alert_enabled", it).apply() }

    fun getCachedCellImbalanceAlertEnabled(): Boolean =
        cache.getBoolean("cell_imbalance_alert_enabled", false)

    suspend fun saveCellImbalanceAlertEnabled(enabled: Boolean) {
        context.dataStore.edit { it[CELL_IMBALANCE_ALERT_ENABLED] = enabled }
        cache.edit().putBoolean("cell_imbalance_alert_enabled", enabled).apply()
    }

    val cellImbalanceThresholdV: Flow<Double> = context.dataStore.data
        .map { it[CELL_IMBALANCE_THRESHOLD_V] ?: DEFAULT_CELL_IMBALANCE_THRESHOLD_V }
        .onEach { cache.edit().putFloat("cell_imbalance_threshold_v", it.toFloat()).apply() }

    fun getCachedCellImbalanceThresholdV(): Double =
        cache.getFloat("cell_imbalance_threshold_v", DEFAULT_CELL_IMBALANCE_THRESHOLD_V.toFloat())
            .toDouble().coerceIn(0.01, 0.5)

    suspend fun saveCellImbalanceThresholdV(v: Double) {
        val clamped = v.coerceIn(0.01, 0.5)
        context.dataStore.edit { it[CELL_IMBALANCE_THRESHOLD_V] = clamped }
        cache.edit().putFloat("cell_imbalance_threshold_v", clamped.toFloat()).apply()
    }

    // ── Settings backup ───────────────────────────────────────────────────────
    // Whether the settings file written alongside every database backup carries the
    // secrets it holds (MQTT password, ABRP and Telegram tokens, web PIN, Pro code).
    // Defaults to true: the file lives in the car's own Download folder next to the
    // database, and restoring the connections without their credentials would leave
    // them configured but silently unable to connect. Turn it off to share the file.

    val settingsBackupIncludeCredentials: Flow<Boolean> = context.dataStore.data
        .map { it[SETTINGS_BACKUP_CREDENTIALS] ?: true }

    suspend fun saveSettingsBackupIncludeCredentials(include: Boolean) {
        context.dataStore.edit { it[SETTINGS_BACKUP_CREDENTIALS] = include }
    }

    // ── Web companion server ──────────────────────────────────────────────────

    val webServerEnabled: Flow<Boolean> = context.dataStore.data
        .map { it[WEB_SERVER_ENABLED] ?: true }

    fun getCachedWebServerEnabled(): Boolean =
        context.dataStore.data.let { false }  // non-critical; always read from Flow

    suspend fun saveWebServerEnabled(enabled: Boolean) {
        context.dataStore.edit { it[WEB_SERVER_ENABLED] = enabled }
    }

    val webServerPort: Flow<Int> = context.dataStore.data
        .map { it[WEB_SERVER_PORT] ?: DEFAULT_WEB_SERVER_PORT }

    suspend fun saveWebServerPort(port: Int) {
        context.dataStore.edit { it[WEB_SERVER_PORT] = port }
    }

    val webServerPin: Flow<String> = context.dataStore.data
        .map { it[WEB_SERVER_PIN] ?: "" }

    /** Returns the stored PIN, auto-generating and persisting one if none exists yet. */
    suspend fun getOrCreateWebServerPin(): String {
        val existing = webServerPin.first()
        if (existing.isNotEmpty()) return existing
        val generated = (100_000..999_999).random().toString()
        saveWebServerPin(generated)
        return generated
    }

    suspend fun saveWebServerPin(pin: String) {
        context.dataStore.edit { it[WEB_SERVER_PIN] = pin }
    }

    companion object {
        const val DEFAULT_WEB_SERVER_PORT = 8888
    }
}