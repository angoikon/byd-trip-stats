package com.byd.tripstats.ui.screens

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.byd.tripstats.R
import com.byd.tripstats.data.config.CarCatalog
import com.byd.tripstats.data.model.VehicleTelemetry
import com.byd.tripstats.data.preferences.ClassicCardColumns
import com.byd.tripstats.data.preferences.ClassicChartSide
import com.byd.tripstats.data.preferences.DashboardLayout
import com.byd.tripstats.data.preferences.PreferencesManager
import com.byd.tripstats.data.preferences.SocSource
import com.byd.tripstats.data.preferences.UnitSystem
import com.byd.tripstats.data.preferences.convertDistance
import com.byd.tripstats.sdk.VehicleTelemetrySnapshot
import com.byd.tripstats.ui.components.AltitudeChart
import com.byd.tripstats.ui.components.BrandNavigationBar
import com.byd.tripstats.ui.components.CompactBattery
import com.byd.tripstats.ui.components.RangeDataPoint
import com.byd.tripstats.ui.screens.dashboard.*
import com.byd.tripstats.ui.theme.AccelerationOrange
import com.byd.tripstats.ui.theme.BatteryBlue
import com.byd.tripstats.ui.theme.RegenGreen
import com.byd.tripstats.ui.viewmodel.DashboardViewModel
import kotlinx.coroutines.launch

private const val SHOW_MOCK_BUTTON = false  // Set to true for testing, false for production

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3WindowSizeClassApi::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onNavigateToHistory: () -> Unit,
    onNavigateToCharging: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToBatteryDegradation: () -> Unit = {}
) {
    val telemetry by viewModel.displayTelemetry.collectAsState()
    val vehicleSnapshot by viewModel.displayVehicleSnapshot.collectAsState()
    val batteryVoltageHistory24h by viewModel.batteryVoltageHistory24h.collectAsState()
    val isMockModeActive by viewModel.isMockModeActive.collectAsState()
    val isInTrip by viewModel.isInTrip.collectAsState()
    val pendingAutoStop by viewModel.pendingAutoStop.collectAsState()
    val updateInfo by viewModel.updateInfo.collectAsState()
    val autoTripDetection by viewModel.autoTripDetection.collectAsState()
    val tripDataPoints by viewModel.tripDataPoints.collectAsState()
    val liveDistanceKm by viewModel.liveDistanceKm.collectAsState()
    val liveOdometerDistanceKm by viewModel.liveOdometerDistanceKm.collectAsState()
    val liveSegmentDistanceKm by viewModel.liveSegmentDistanceKm.collectAsState()
    val distanceSinceLastChargeKm by viewModel.distanceSinceLastChargeKm.collectAsState()
    val instantConsumptionKwhPer100km by viewModel.instantConsumptionKwhPer100km.collectAsState()
    val liveSessionStartMs by viewModel.liveSessionStartMs.collectAsState()
    val liveOffStateMs by viewModel.liveOffStateMs.collectAsState()
    val liveAccumulatedKwh by viewModel.liveAccumulatedKwh.collectAsState()
    val activeRangeModel by viewModel.activeRangeModel.collectAsState()
    val usageCharts by viewModel.usageCharts.collectAsState()

    val activity = LocalContext.current as androidx.activity.ComponentActivity
    val windowSizeClass = calculateWindowSizeClass(activity)
    val widthSizeClass = windowSizeClass.widthSizeClass

    val context = LocalContext.current
    val prefs = remember { PreferencesManager(context.applicationContext) }
    val selectedCar by prefs.selectedCarConfig.collectAsState(initial = null)
    val dashboardIconsEnabled by prefs.dashboardAnimationsEnabled
        .collectAsState(initial = prefs.getCachedAnimationsEnabled())
    val socSource by prefs.socSource.collectAsState(initial = prefs.getCachedSocSource())

    val musicControlsShown by prefs.musicControlsShown.collectAsState(initial = prefs.getCachedMusicControlsShown())

    val isPro by com.byd.tripstats.data.entitlement.EntitlementManager.isPro.collectAsState()
    val dashboardLayout by prefs.dashboardLayout.collectAsState(initial = prefs.getCachedDashboardLayout())
    val shownLayout = dashboardLayout.shownWith(isPro)
    val useCardsLayout = shownLayout == DashboardLayout.CARDS
    val useEssentialsLayout = shownLayout == DashboardLayout.ESSENTIALS
    // Only while Essentials is shown, so the other layouts don't run its queries.
    val essentialsData = if (useEssentialsLayout) rememberEssentialsData(viewModel) else null
    var showElevationChart by remember { mutableStateOf(false) }
    val classicChartSide by prefs.classicChartSide.collectAsState(initial = prefs.getCachedClassicChartSide())
    val classicCardColumns by prefs.classicCardColumns.collectAsState(initial = prefs.getCachedClassicCardColumns())
    // Editing the CARDS grid is a full-screen action; in a narrow split-screen window the
    // grid reflows to a compact read-only view, so the edit (pencil) affordance is hidden.
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val isSplitNarrow = remember(configuration.screenWidthDp) {
        val dmet = android.content.res.Resources.getSystem().displayMetrics
        val fullDp = maxOf(dmet.widthPixels, dmet.heightPixels) / dmet.density
        fullDp > 0f && configuration.screenWidthDp < fullDp * 0.72f
    }
    var cardsEditMode by remember { mutableStateOf(false) }
    LaunchedEffect(useCardsLayout, isSplitNarrow) { if (!useCardsLayout || isSplitNarrow) cardsEditMode = false }
    val musicShown = musicControlsShown && !cardsEditMode
    val musicInTopBar = configuration.screenWidthDp >= MUSIC_IN_TOP_BAR_FROM_DP
    // Classic in split screen: above its chart instead of under the top bar (see MusicSecondBar).
    val musicOverChart = !musicInTopBar && shownLayout == DashboardLayout.CLASSIC &&
        widthSizeClass == WindowWidthSizeClass.Medium
    // Essentials at full width: the car's picture names the car and opens its choice.
    val carOnPicture = useEssentialsLayout && !isSplitNarrow

    val scope = rememberCoroutineScope()
    var showCarSelectionDialog by remember { mutableStateOf(false) }
    var showBattery12vDialog by remember { mutableStateOf(false) }
    var showLifetimeEnergyDialog by remember { mutableStateOf(false) }
    val recordedTripsAverage by viewModel.recordedTripsAverage.collectAsState()
    var consumptionExpanded by remember { mutableStateOf(false) }
    var showTyreUnitDialog by remember { mutableStateOf(false) }
    val tyrePrefs: SharedPreferences = remember { context.getSharedPreferences("tyre_unit_prefs", 0) }
    var tyreUnit by remember {
        mutableStateOf(
            TyrePressureUnit.entries.getOrElse(
                tyrePrefs.getInt("unit", TyrePressureUnit.BAR.ordinal)
            ) { TyrePressureUnit.BAR }
        )
    }

    val carCategories = remember {
        listOf(
            context.getString(R.string.car_type_bev) to CarCatalog.groupedBev,
            context.getString(R.string.car_type_phev) to CarCatalog.groupedPhev
        )
    }

    // Remembered so the trip bar can skip a rebuild when nothing it shows changed: written inline
    // in the call below they were new objects on every live update (up to 5 a second), and a new
    // callback counts as a changed input.
    val onStartTrip: () -> Unit = remember(viewModel) { { viewModel.startManualTrip() } }
    val onEndTrip: () -> Unit = remember(viewModel) { { viewModel.endManualTrip() } }
    val onToggleAutoDetection: () -> Unit = remember(viewModel) { { viewModel.toggleAutoTripDetection() } }

    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        topBar = {
            // One shadow under both bars.
            Column(modifier = Modifier.shadow(elevation = 8.dp)) {
                TopAppBar(
                    title = {
                        // Essentials at full width shows the car's picture, which opens the car choice
                        // instead; in split screen it has no picture, so the name stays here.
                        // The music controls take the end of the slot, and the name what they leave; a
                        // narrow window has them in a bar of their own below.
                        MusicTopBarSlot(shown = musicShown && musicInTopBar) {
                            selectedCar?.takeIf { !carOnPicture }?.let { car ->
                                Text(
                                    text = car.displayName.uppercase(),
                                    color = MaterialTheme.colorScheme.secondary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable { showCarSelectionDialog = true }
                                )
                            }
                        }
                    },
                    navigationIcon = { BrandNavigationBar(showTrailingDivider = selectedCar != null && !carOnPicture) },
                    actions = {
                        if (SHOW_MOCK_BUTTON) {
                            IconButton(onClick = { viewModel.startMockDrive() }) {
                                Icon(
                                    imageVector = if (isMockModeActive) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                                    contentDescription = if (isMockModeActive) "Stop Mock Drive" else "Mock Drive",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            // Dev tool: replay Download/BydTripStats/replay.json through the
                            // real telemetry pipeline (records a trip!). English-only on
                            // purpose — never visible with the flag off.
                            val isReplayActive by viewModel.isReplayActive.collectAsState()
                            IconButton(onClick = { viewModel.startTripReplay() }) {
                                Icon(
                                    imageVector = if (isReplayActive) Icons.Filled.Stop else Icons.Filled.Refresh,
                                    contentDescription = if (isReplayActive) "Stop Trip Replay" else "Replay Trip JSON",
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }

                        // The battery + consumption shortcuts normally live inside the
                        // animated Classic diagram, so the top bar only shows them when
                        // animations are off. The CARDS layout has no such host, so it must
                        // always show them (except while editing cards). Essentials shows the
                        // battery only: its Reports and History tiles stand for the other two.
                        if ((!dashboardIconsEnabled || useCardsLayout || useEssentialsLayout) && !cardsEditMode) {
                            IconButton(onClick = onNavigateToCharging) {
                                CompactBattery(
                                    soc = (if (socSource == SocSource.PANEL) telemetry?.socPanel?.toFloat() else telemetry?.soc?.toFloat()) ?: 0f,
                                    isCharging = telemetry?.isCharging ?: false
                                )
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            if (!useEssentialsLayout) {
                                IconButton(onClick = { consumptionExpanded = true }) {
                                    Icon(
                                        imageVector = Icons.Filled.BarChart,
                                        contentDescription = "Consumption Charts",
                                        tint = RegenGreen,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.width(12.dp))
                            }
                        }

                        if (!cardsEditMode && !useEssentialsLayout) {
                            IconButton(onClick = onNavigateToHistory) {
                                Icon(
                                    imageVector = Icons.Filled.History,
                                    contentDescription = "Trip History",
                                    tint = BatteryBlue,
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            Spacer(modifier = Modifier.width(12.dp))
                        }

                        if (useCardsLayout && !isSplitNarrow) {
                            IconButton(onClick = { cardsEditMode = !cardsEditMode }) {
                                Icon(
                                    imageVector = if (cardsEditMode) Icons.Filled.Done else Icons.Filled.Edit,
                                    contentDescription = if (cardsEditMode) "Done editing" else "Edit dashboard cards",
                                    tint = if (cardsEditMode) RegenGreen else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            Spacer(modifier = Modifier.width(12.dp))
                        }

                        BadgedBox(
                            modifier = Modifier.padding(end = 8.dp),
                            badge = {
                                if (updateInfo != null) {
                                    Badge(containerColor = AccelerationOrange) {
                                        Text(
                                            text = "1",
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        ) {
                            IconButton(onClick = onNavigateToSettings) {
                                Icon(
                                    imageVector = Icons.Filled.Settings,
                                    contentDescription = "Settings",
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                )
                if (musicShown && !musicInTopBar && !musicOverChart) MusicSecondBar()
            }
        }
    ) { paddingValues ->
        val currentTelemetry = telemetry
        if (currentTelemetry == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
          Box(modifier = Modifier.fillMaxSize()) {
            DashboardContent(
                telemetry = currentTelemetry,
                vehicleSnapshot = vehicleSnapshot,
                isInTrip = isInTrip,
                autoTripDetection = autoTripDetection,
                tripDataPoints = tripDataPoints,
                usageCharts = usageCharts,
                onCustomUsageRange = viewModel::setCustomUsageRange,
                onStartTrip = onStartTrip,
                onEndTrip = onEndTrip,
                onToggleAutoDetection = onToggleAutoDetection,
                onNavigateToBatteryDegradation = onNavigateToBatteryDegradation,
                onShowBattery12vHistory = { showBattery12vDialog = true },
                onShowLifetimeEnergy = { showLifetimeEnergyDialog = true },
                consumptionExpanded = consumptionExpanded,
                onConsumptionExpand = { consumptionExpanded = true },
                onConsumptionClose = { consumptionExpanded = false },
                tyreUnit = tyreUnit,
                onShowTyreDialog = { showTyreUnitDialog = true },
                dashboardIconsEnabled = dashboardIconsEnabled,
                socSource = socSource,
                onNavigateToCharging = onNavigateToCharging,
                widthSizeClass = widthSizeClass,
                sessionDistanceKm = liveSegmentDistanceKm,
                tripDistanceKm = liveDistanceKm,
                distanceSinceChargeKm = distanceSinceLastChargeKm,
                instantConsumptionKwhPer100km = instantConsumptionKwhPer100km,
                liveOdometerDistanceKm = liveOdometerDistanceKm,
                liveSessionStartMs = liveSessionStartMs,
                liveOffStateMs = liveOffStateMs,
                liveAccumulatedKwh = liveAccumulatedKwh,
                activeRangeModel = activeRangeModel,
                useCardsLayout = useCardsLayout,
                cardsEditMode = cardsEditMode,
                classicChartSide = classicChartSide,
                classicCardColumns = classicCardColumns,
                essentialsData = essentialsData,
                onNavigateToHistory = onNavigateToHistory,
                onShowElevation = { showElevationChart = true },
                onPickCar = { showCarSelectionDialog = true },
                musicOverChart = musicShown && musicOverChart,
                modifier = Modifier.padding(paddingValues)
            )
            if (currentTelemetry.speedGetterWedged) {
                SpeedWedgeBanner(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(paddingValues)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
          }
        }
    }
    }

    telemetry?.let { currentTelemetry ->
        if (showBattery12vDialog) {
            Battery12vHistoryDialog(
                historyPoints = batteryVoltageHistory24h,
                telemetry = currentTelemetry,
                vehicleSnapshot = vehicleSnapshot,
                socSource = socSource,
                onDismiss = { showBattery12vDialog = false }
            )
        }
        if (showLifetimeEnergyDialog) {
            LifetimeEnergyDialog(
                telemetry = currentTelemetry,
                recordedTrips = recordedTripsAverage,
                onDismiss = { showLifetimeEnergyDialog = false }
            )
        }
    }

    if (pendingAutoStop) {
        val offTimeoutMin = remember { prefs.getCachedCarOffTimeoutMinutes() }
        AlertDialog(
            onDismissRequest = { /* require Keep or Stop — don't dismiss on outside tap */ },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            title = { Text(stringResource(R.string.keep_trip_going_title)) },
            text = {
                Text(stringResource(R.string.keep_recording_body, offTimeoutMin))
            },
            confirmButton = {
                TextButton(onClick = { viewModel.keepTripAcrossOff() }) {
                    Text(stringResource(R.string.keep_recording_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.confirmAutoStop() }) {
                    Text(stringResource(R.string.stop_trip_action))
                }
            }
        )
    }

    if (showElevationChart) {
        ElevationChartDialog(viewModel, onDismiss = { showElevationChart = false })
    }

    if (showCarSelectionDialog) {
        AlertDialog(
            onDismissRequest = { showCarSelectionDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            title = {
                Text(stringResource(R.string.select_car_label))
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    CarSelectionPicker(
                        categories = carCategories,
                        selectedCarId = selectedCar?.id,
                        onCarSelected = { car ->
                            scope.launch { prefs.saveSelectedCar(car.id) }
                            showCarSelectionDialog = false
                        },
                        compact = true
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = { showCarSelectionDialog = false }
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showTyreUnitDialog) {
        AlertDialog(
            onDismissRequest = { showTyreUnitDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            title = { Text(stringResource(R.string.tyre_pressure_unit_title)) },
            text = {
                Column {
                    TyrePressureUnit.entries.forEach { u ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    tyreUnit = u
                                    tyrePrefs.edit().putInt("unit", u.ordinal).apply()
                                    showTyreUnitDialog = false
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = tyreUnit == u,
                                onClick = {
                                    tyreUnit = u
                                    tyrePrefs.edit().putInt("unit", u.ordinal).apply()
                                    showTyreUnitDialog = false
                                }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when (u) {
                                    TyrePressureUnit.BAR -> stringResource(R.string.tyre_unit_bar)
                                    TyrePressureUnit.PSI -> stringResource(R.string.tyre_unit_psi)
                                    TyrePressureUnit.KPA -> stringResource(R.string.tyre_unit_kpa)
                                },
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showTyreUnitDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

/** The consumption charts full size, for the layouts with no EnergyFlow diagram to open them in. */
@Composable
private fun ConsumptionChartsDialog(
    usageCharts: DashboardViewModel.UsageCharts,
    onCustomUsageRange: (DashboardViewModel.UsageRange) -> Unit,
    onClose: () -> Unit,
) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.92f).fillMaxHeight(0.82f),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            com.byd.tripstats.ui.components.ConsumptionChartExpanded(
                usage = usageCharts,
                onCustomRange = onCustomUsageRange,
                onClose = onClose,
                modifier = Modifier.fillMaxSize().padding(12.dp)
            )
        }
    }
}

@Composable
private fun SpeedWedgeBanner(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 4.dp,
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Filled.WarningAmber, contentDescription = null)
            Column {
                Text(
                    stringResource(R.string.live_telemetry_paused),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    stringResource(R.string.speed_wedge_banner),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
@Composable
fun DashboardContent(
    modifier: Modifier = Modifier,
    telemetry: VehicleTelemetry,
    vehicleSnapshot: VehicleTelemetrySnapshot? = null,
    isInTrip: Boolean,
    autoTripDetection: Boolean,
    tripDataPoints: List<RangeDataPoint>,
    usageCharts: DashboardViewModel.UsageCharts,
    onCustomUsageRange: (DashboardViewModel.UsageRange) -> Unit,
    onStartTrip: () -> Unit,
    onEndTrip: () -> Unit,
    onToggleAutoDetection: () -> Unit,
    onNavigateToBatteryDegradation: () -> Unit = {},
    onShowBattery12vHistory: () -> Unit = {},
    onShowLifetimeEnergy: () -> Unit = {},
    consumptionExpanded: Boolean = false,
    onConsumptionExpand: () -> Unit = {},
    onConsumptionClose: () -> Unit = {},
    tyreUnit: TyrePressureUnit = TyrePressureUnit.BAR,
    onShowTyreDialog: () -> Unit = {},
    dashboardIconsEnabled: Boolean = true,
    socSource: SocSource = SocSource.PANEL,
    onNavigateToCharging: () -> Unit = {},
    widthSizeClass: WindowWidthSizeClass = WindowWidthSizeClass.Expanded,
    sessionDistanceKm: Double = 0.0,
    tripDistanceKm: Double = 0.0,
    distanceSinceChargeKm: Double? = null,
    instantConsumptionKwhPer100km: Double? = null,
    liveOdometerDistanceKm: Double = 0.0,
    liveSessionStartMs: Long? = null,
    liveOffStateMs: Long = 0L,
    liveAccumulatedKwh: Double = 0.0,
    activeRangeModel: DashboardViewModel.RangeModel = DashboardViewModel.RangeModel.BASELINE,
    useCardsLayout: Boolean = false,
    cardsEditMode: Boolean = false,
    classicChartSide: ClassicChartSide = ClassicChartSide.START,
    classicCardColumns: ClassicCardColumns = ClassicCardColumns.TWO,
    /** Non-null while the Essentials layout is shown (see rememberEssentialsData). */
    essentialsData: EssentialsData? = null,
    onShowElevation: () -> Unit = {},
    onPickCar: () -> Unit = {},
    onNavigateToHistory: () -> Unit = {},
    /** Classic in split screen: the music bar sits above the chart. */
    musicOverChart: Boolean = false,
) {
    val context = LocalContext.current
    val prefs = remember { PreferencesManager(context.applicationContext) }
    val unitSystem by prefs.unitSystem.collectAsState(initial = prefs.getCachedUnitSystem())

    val styledModifier = modifier.background(MaterialTheme.colorScheme.background)

    if (essentialsData != null) {
        EssentialsDashboard(
            telemetry = telemetry,
            vehicleSnapshot = vehicleSnapshot,
            data = essentialsData,
            tripDataPoints = tripDataPoints,
            activeRangeModel = activeRangeModel,
            socSource = socSource,
            isInTrip = isInTrip,
            autoTripDetection = autoTripDetection,
            onStartTrip = onStartTrip,
            onEndTrip = onEndTrip,
            onToggleAutoDetection = onToggleAutoDetection,
            tripDistanceKm = tripDistanceKm,
            distanceSinceChargeKm = distanceSinceChargeKm,
            liveSessionStartMs = liveSessionStartMs,
            liveOffStateMs = liveOffStateMs,
            liveOdometerDistanceKm = liveOdometerDistanceKm,
            liveAccumulatedKwh = liveAccumulatedKwh,
            unitSystem = unitSystem,
            compactWidth = widthSizeClass == WindowWidthSizeClass.Compact,
            onNavigateToBatteryDegradation = onNavigateToBatteryDegradation,
            onShowBattery12vHistory = onShowBattery12vHistory,
            onNavigateToCharging = onNavigateToCharging,
            onNavigateToHistory = onNavigateToHistory,
            onOpenCharts = onConsumptionExpand,
            modifier = styledModifier,
            tyreUnit = tyreUnit,
            onShowTyreDialog = onShowTyreDialog,
            onShowLifetimeEnergy = onShowLifetimeEnergy,
            onShowElevation = onShowElevation,
            onPickCar = onPickCar,
            instantConsumptionKwhPer100km = instantConsumptionKwhPer100km,
        )
        // Its Charts tile opens the consumption charts, as the CARDS top bar's chart icon does.
        if (consumptionExpanded) {
            ConsumptionChartsDialog(usageCharts, onCustomUsageRange, onConsumptionClose)
        }
        return
    }

    if (useCardsLayout) {
        CardsDashboard(
            telemetry = telemetry,
            vehicleSnapshot = vehicleSnapshot,
            tripDataPoints = tripDataPoints,
            activeRangeModel = activeRangeModel,
            socSource = socSource,
            editMode = cardsEditMode,
            sessionDistanceKm = sessionDistanceKm,
            tripDistanceKm = tripDistanceKm,
            distanceSinceChargeKm = distanceSinceChargeKm,
            instantConsumptionKwhPer100km = instantConsumptionKwhPer100km,
            tyreUnit = tyreUnit,
            isInTrip = isInTrip,
            autoTripDetection = autoTripDetection,
            onStartTrip = onStartTrip,
            onEndTrip = onEndTrip,
            onToggleAutoDetection = onToggleAutoDetection,
            liveSessionStartMs = liveSessionStartMs,
            liveOffStateMs = liveOffStateMs,
            liveOdometerDistanceKm = liveOdometerDistanceKm,
            liveAccumulatedKwh = liveAccumulatedKwh,
            unitSystem = unitSystem,
            onNavigateToBatteryDegradation = onNavigateToBatteryDegradation,
            onShowBattery12vHistory = onShowBattery12vHistory,
            onShowLifetimeEnergy = onShowLifetimeEnergy,
            onShowTyreDialog = onShowTyreDialog,
            onShowElevation = onShowElevation,
            modifier = styledModifier
        )
        // The CARDS layout has no EnergyFlow to host the consumption charts, so open
        // them in a dialog when the top-bar icon is tapped.
        if (consumptionExpanded) {
            ConsumptionChartsDialog(usageCharts, onCustomUsageRange, onConsumptionClose)
        }
        return
    }

    when (widthSizeClass) {
        WindowWidthSizeClass.Compact -> {
            Column(
                modifier = styledModifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                VehicleStats(
                    telemetry = telemetry,
                    vehicleSnapshot = vehicleSnapshot,
                    modifier  = Modifier.fillMaxWidth(),
                    onNavigateToBatteryDegradation = onNavigateToBatteryDegradation,
                    onShowBattery12vHistory = onShowBattery12vHistory,
                    onShowLifetimeEnergy = onShowLifetimeEnergy,
                    tyreUnit = tyreUnit,
                    onShowTyreDialog = onShowTyreDialog,
                    dashboardIconsEnabled = dashboardIconsEnabled
                )

                EnergyFlowDiagram(
                    telemetry = telemetry,
                    liveSpeedKmh = vehicleSnapshot?.directSpeedKmh,
                    livePowerKw = vehicleSnapshot?.enginePower,
                    tripDataPoints = tripDataPoints,
                    usageCharts = usageCharts,
                    onCustomUsageRange = onCustomUsageRange,
                    sessionDistanceKm = sessionDistanceKm,
                    tripDistanceKm = tripDistanceKm,
                    distanceSinceChargeKm = distanceSinceChargeKm,
                    instantConsumptionKwhPer100km = instantConsumptionKwhPer100km,
                    consumptionExpanded = consumptionExpanded,
                    onConsumptionExpand = onConsumptionExpand,
                    onConsumptionClose = onConsumptionClose,
                    dashboardIconsEnabled = dashboardIconsEnabled,
                    socSource = socSource,
                    activeRangeModel = activeRangeModel,
                    onNavigateToCharging = onNavigateToCharging,
                    onShowTyreDialog = onShowTyreDialog,
                    onShowElevation = onShowElevation,
                    tyreUnit = tyreUnit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 320.dp)
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(12.dp)
                        )
                )

                TripControls(
                    telemetry = telemetry,
                    liveGear = vehicleSnapshot?.gear,
                    isInTrip = isInTrip,
                    autoTripDetection = autoTripDetection,
                    onStartTrip = onStartTrip,
                    onEndTrip = onEndTrip,
                    onToggleAutoDetection = onToggleAutoDetection,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        else -> {
            // Side by side: the chart and trip bar on one side, the vehicle cards on the other,
            // in the order Settings → Appearance picks (START is the left in a left-to-right
            // language). Split screen (Medium) keeps the cards in one column, of 32 %: at 28 % a
            // half-screen window (~635 dp) gave them ~170 dp and cut the tyre pressures off. Not
            // more: the chart's row of figures under it needs ~370 dp on a BEV showing its
            // consumption, and 68 % leaves it ~380.
            //
            // Full width: the vehicle cards get about a third of the width as a two-column grid.
            // Stacked eight high in a 15 % column (~190 dp on a 1280 dp head unit) each had ~60 dp
            // and only room for its compact type; two columns give each card the same width and
            // twice the height. The chart keeps ~800 dp, plenty for a curve that is nearly flat.
            // Settings → Appearance can keep the one column instead (ClassicCardColumns.ONE), for
            // those who'd rather have the chart's width: 16 % (~199 dp), the split-screen column's
            // width, so its cards fit as they do there; 2.20's 15 % would be ~187 dp.
            val fullWidth = widthSizeClass != WindowWidthSizeClass.Medium
            val twoColumns = fullWidth && classicCardColumns == ClassicCardColumns.TWO

            @Composable
            fun ChartColumn(columnModifier: Modifier) {
                Column(
                    modifier = columnModifier.fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (musicOverChart) MusicSecondBar(asCard = true)
                    EnergyFlowDiagram(
                        telemetry = telemetry,
                        liveSpeedKmh = vehicleSnapshot?.directSpeedKmh,
                        livePowerKw = vehicleSnapshot?.enginePower,
                        tripDataPoints = tripDataPoints,
                        usageCharts = usageCharts,
                        onCustomUsageRange = onCustomUsageRange,
                        sessionDistanceKm = sessionDistanceKm,
                        tripDistanceKm = tripDistanceKm,
                        distanceSinceChargeKm = distanceSinceChargeKm,
                        instantConsumptionKwhPer100km = instantConsumptionKwhPer100km,
                        consumptionExpanded = consumptionExpanded,
                        onConsumptionExpand = onConsumptionExpand,
                        onConsumptionClose = onConsumptionClose,
                        dashboardIconsEnabled = dashboardIconsEnabled,
                        socSource = socSource,
                        activeRangeModel = activeRangeModel,
                        onNavigateToCharging = onNavigateToCharging,
                        onShowTyreDialog = onShowTyreDialog,
                        onShowElevation = onShowElevation,
                        tyreUnit = tyreUnit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(12.dp)
                            )
                    )
                    TripControls(
                        telemetry = telemetry,
                        liveGear = vehicleSnapshot?.gear,
                        isInTrip = isInTrip,
                        autoTripDetection = autoTripDetection,
                        onStartTrip = onStartTrip,
                        onEndTrip = onEndTrip,
                        onToggleAutoDetection = onToggleAutoDetection,
                        liveSessionStartMs = liveSessionStartMs,
                        liveOffStateMs = liveOffStateMs,
                        liveDistanceKm = tripDistanceKm,
                        liveOdometerDistanceKm = liveOdometerDistanceKm,
                        liveAccumulatedKwh = liveAccumulatedKwh,
                        unitSystem = unitSystem,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            @Composable
            fun CardsColumn(columnModifier: Modifier) {
                Column(
                    modifier = columnModifier.fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    VehicleStats(
                        telemetry  = telemetry,
                        vehicleSnapshot = vehicleSnapshot,
                        modifier   = Modifier.fillMaxWidth(),
                        fillHeight = true,
                        columns    = if (twoColumns) 2 else 1,
                        onNavigateToBatteryDegradation = onNavigateToBatteryDegradation,
                        onShowBattery12vHistory = onShowBattery12vHistory,
                        onShowLifetimeEnergy = onShowLifetimeEnergy,
                        tyreUnit = tyreUnit,
                        onShowTyreDialog = onShowTyreDialog,
                        dashboardIconsEnabled = dashboardIconsEnabled
                    )
                }
            }

            Row(
                modifier = styledModifier
                    .fillMaxSize()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val cardsShare = when {
                    twoColumns -> 0.36f
                    fullWidth  -> 0.16f
                    else       -> 0.32f
                }
                val chartModifier = Modifier.weight(1f - cardsShare)
                val cardsModifier = Modifier.weight(cardsShare)
                if (classicChartSide == ClassicChartSide.START) {
                    ChartColumn(chartModifier)
                    CardsColumn(cardsModifier)
                } else {
                    CardsColumn(cardsModifier)
                    ChartColumn(chartModifier)
                }
            }
        }
    }
}

/**
 * The elevation of the trip being recorded, from its start, or of the last trip while none is open:
 * Essentials' Altitude & incline card opens it, and a long press on Speed on Classic and Cards. Its
 * readings are read only while it's open, and follow the drive as they're recorded.
 */
@Composable
private fun ElevationChartDialog(viewModel: DashboardViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val currentTripId by viewModel.currentTripId.collectAsState()
    val lastTrip by viewModel.lastCompletedTrip.collectAsState()
    val tripId = currentTripId ?: lastTrip?.id
    // Null while loading, so a long trip's first read doesn't flash "no data".
    val points by remember(tripId) {
        tripId?.let { id -> viewModel.tripReadings(id) } ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(initial = null)
    val subtitle = when {
        currentTripId != null -> stringResource(R.string.essentials_current_trip)
        lastTrip != null -> stringResource(
            R.string.essentials_last_trip,
            android.text.format.DateUtils.formatDateTime(
                context,
                lastTrip!!.endTime ?: lastTrip!!.startTime,
                android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_SHOW_TIME or
                    android.text.format.DateUtils.FORMAT_ABBREV_MONTH
            )
        )
        else -> null
    }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(0.92f).fillMaxHeight(0.82f),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.chart_elevation_profile),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (subtitle != null) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.close))
                    }
                }
                Spacer(Modifier.height(8.dp))
                points?.let { AltitudeChart(dataPoints = it, modifier = Modifier.fillMaxSize()) }
            }
        }
    }
}
