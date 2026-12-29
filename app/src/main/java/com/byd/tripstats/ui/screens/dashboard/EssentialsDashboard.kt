package com.byd.tripstats.ui.screens.dashboard

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.byd.tripstats.data.preferences.EssentialsCardId
import com.byd.tripstats.ui.theme.AccelerationOrange
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.byd.tripstats.R
import com.byd.tripstats.data.config.CarConfig
import com.byd.tripstats.data.local.entity.JourneyAutoStop
import com.byd.tripstats.data.local.entity.JourneyEnd
import com.byd.tripstats.data.local.entity.JourneyEntity
import com.byd.tripstats.data.local.entity.TripDataPointEntity
import com.byd.tripstats.data.local.entity.TripEntity
import com.byd.tripstats.data.repository.JourneyRepository
import com.byd.tripstats.data.repository.JourneyRules
import com.byd.tripstats.data.model.VehicleTelemetry
import com.byd.tripstats.data.preferences.EssentialsTripSide
import com.byd.tripstats.data.preferences.PreferencesManager
import com.byd.tripstats.data.preferences.RangeWindow
import com.byd.tripstats.data.preferences.SocSource
import com.byd.tripstats.data.preferences.UnitSystem
import com.byd.tripstats.data.preferences.altitudeUnit
import com.byd.tripstats.data.preferences.consumptionUnit
import com.byd.tripstats.data.preferences.convertDistance
import com.byd.tripstats.data.preferences.convertEfficiency
import com.byd.tripstats.data.preferences.convertSpeed
import com.byd.tripstats.data.preferences.displayLabel
import com.byd.tripstats.data.preferences.distanceUnit
import com.byd.tripstats.data.preferences.speedUnit
import com.byd.tripstats.data.preferences.DashboardCardId
import com.byd.tripstats.sdk.VehicleTelemetrySnapshot
import com.byd.tripstats.ui.components.BrandSwitch
import com.byd.tripstats.ui.components.OpensChevron
import com.byd.tripstats.ui.components.RangeDataPoint
import com.byd.tripstats.ui.screens.tripdetail.JourneyExportData
import com.byd.tripstats.ui.screens.tripdetail.JourneyExportDialog
import com.byd.tripstats.ui.theme.BatteryBlue
import com.byd.tripstats.ui.theme.BydEcoTealDim
import com.byd.tripstats.ui.theme.BydElectricAzure
import com.byd.tripstats.ui.theme.BydElectricBlue
import com.byd.tripstats.ui.theme.BydErrorRed
import com.byd.tripstats.ui.theme.RegenGreen
import com.byd.tripstats.ui.theme.extendedColors
import com.byd.tripstats.ui.theme.isNeon
import com.byd.tripstats.ui.viewmodel.DashboardViewModel
import com.byd.tripstats.service.FloatingTripCard
import com.byd.tripstats.service.FloatingTripCardPrefs
import com.byd.tripstats.service.HIDDEN_APP_ON_SCREEN
import com.byd.tripstats.service.HIDDEN_NO_PERMISSION
import com.byd.tripstats.ui.theme.BydTripStatsTheme
import com.byd.tripstats.data.preferences.ThemeMode
import com.byd.tripstats.data.entitlement.EntitlementManager
import androidx.compose.foundation.isSystemInDarkTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What the Essentials layout reads from the ViewModel beyond what every layout gets. Collected by
 * [rememberEssentialsData] only while Essentials is the layout shown, so the others don't run these.
 */
@Immutable
data class EssentialsData(
    val rangeByWindow: Map<RangeWindow, Int>,
    val lastTrip: TripEntity?,
    val chargesThisMonth: DashboardViewModel.ChargeSummary,
    /** Distance of this calendar month's finished trips, in km, for the Trips shortcut. */
    val distanceThisMonthKm: Double,
    /** Trip 1 and Trip 2, by slot; empty until loaded. */
    val journeys: Map<Int, DashboardViewModel.JourneyState>,
    /** Which trip the card shows: 0 for the current trip, else a slot. */
    val shownSlot: Int,
    val journeyActions: JourneyActions,
)

/** What the trip tabs and Trip 1 / Trip 2's controls do, by slot. */
@Immutable
class JourneyActions(
    val show: (Int) -> Unit,
    val start: (Int) -> Unit,
    val stop: (Int) -> Unit,
    val resume: (Int) -> Unit,
    val setChoice: (Int, JourneyRepository.Choice) -> Unit,
    /** The slot's journey and its finished drives, for the export; null if it never ran. */
    val loadExport: suspend (Int) -> JourneyExportData?,
    /** A drive's readings, read once, as the export writes them. */
    val loadReadings: suspend (Long) -> List<TripDataPointEntity>,
)

@Composable
fun rememberEssentialsData(viewModel: DashboardViewModel): EssentialsData {
    val rangeByWindow by viewModel.rangeByWindow.collectAsState()
    val lastTrip by viewModel.lastCompletedTrip.collectAsState()
    val charges by viewModel.chargesThisMonth.collectAsState()
    val distanceThisMonth by viewModel.distanceThisMonth.collectAsState()
    val journeys by viewModel.journeys.collectAsState()
    val shownSlot by viewModel.essentialsShownSlot.collectAsState()
    val actions = remember(viewModel) {
        JourneyActions(
            show = viewModel::showEssentialsSlot,
            start = viewModel::startJourney,
            stop = viewModel::stopJourney,
            resume = viewModel::resumeJourney,
            setChoice = viewModel::setJourneyChoice,
            loadExport = viewModel::journeyExport,
            loadReadings = viewModel::tripReadingsOnce,
        )
    }
    return remember(rangeByWindow, lastTrip, charges, distanceThisMonth, journeys, shownSlot) {
        EssentialsData(rangeByWindow, lastTrip, charges, distanceThisMonth, journeys, shownSlot, actions)
    }
}

/**
 * The Essentials dashboard. It leaves out what the car's own cluster already shows (speed, power)
 * and leads with what it doesn't: the range over every window at once, the trip's figures, and the
 * car's condition, beside a picture of the chosen car.
 *
 * Full width: one card with the trip tabs, the range, the trip's figures and its controls on the
 * left and the car on the right, fading into the card (or the other way round, for a right-hand-drive
 * car: [EssentialsTripSide]); a row of five cards under it; a row of
 * shortcuts at the bottom. A narrow window (split screen, or a phone) stacks them and drops the
 * picture.
 */
@Composable
fun EssentialsDashboard(
    telemetry: VehicleTelemetry,
    vehicleSnapshot: VehicleTelemetrySnapshot?,
    data: EssentialsData,
    tripDataPoints: List<RangeDataPoint>,
    activeRangeModel: DashboardViewModel.RangeModel,
    socSource: SocSource,
    isInTrip: Boolean,
    autoTripDetection: Boolean,
    onStartTrip: () -> Unit,
    onEndTrip: () -> Unit,
    onToggleAutoDetection: () -> Unit,
    tripDistanceKm: Double,
    distanceSinceChargeKm: Double?,
    liveSessionStartMs: Long?,
    liveOffStateMs: Long,
    liveOdometerDistanceKm: Double,
    liveAccumulatedKwh: Double,
    unitSystem: UnitSystem,
    compactWidth: Boolean,
    onNavigateToBatteryDegradation: () -> Unit,
    onShowBattery12vHistory: () -> Unit,
    onNavigateToCharging: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onOpenCharts: () -> Unit,
    modifier: Modifier = Modifier,
    tyreUnit: TyrePressureUnit = TyrePressureUnit.BAR,
    onShowTyreDialog: () -> Unit = {},
    onShowLifetimeEnergy: () -> Unit = {},
    onShowElevation: () -> Unit = {},
    /** Tap on the car's picture: the car choice, which leaves the top bar while the picture shows. */
    onPickCar: () -> Unit = {},
    /** The Consumption card's figure, as the other layouts' Power tile shows it in its second view. */
    instantConsumptionKwhPer100km: Double? = null,
) {
    val context = LocalContext.current
    val prefs = remember { PreferencesManager(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val selectedCar by prefs.selectedCarConfig.collectAsState(initial = prefs.getCachedSelectedCarConfig())
    // The row under the trip card: the driver's choice, in order (Edit shortcut).
    val shownCards by prefs.essentialsCards.collectAsState(initial = prefs.getCachedEssentialsCards())
    // The trip card's side for the trip; the car's picture takes the other (Settings → Appearance).
    val tripSide by prefs.essentialsTripSide.collectAsState(initial = prefs.getCachedEssentialsTripSide())
    var showCardsDialog by remember { mutableStateOf(false) }
    if (showCardsDialog) {
        EssentialsCardsDialog(
            current = shownCards,
            onSave = { cards ->
                showCardsDialog = false
                scope.launch { prefs.saveEssentialsCards(cards) }
            },
            onDismiss = { showCardsDialog = false }
        )
    }
    // A tap on the range opens the projection chart, as the Cards layout's chart tile does.
    var showRangeChart by remember { mutableStateOf(false) }
    if (showRangeChart) {
        RangeChartDialog(
            tripDataPoints = tripDataPoints,
            activeRangeModel = activeRangeModel,
            liveSoc = if (socSource == SocSource.PANEL) telemetry.socPanel.toDouble() else telemetry.soc,
            liveElectricRangeKm = telemetry.electricDrivingRangeKm,
            unitSystem = unitSystem,
            onDismiss = { showRangeChart = false }
        )
    }

    // figuresWidth: the trip's side of a card that shows the car on the rest; null, no picture.
    val tripCard: @Composable (Modifier, Dp?) -> Unit = { m, figuresWidth ->
        TripCard(
            telemetry = telemetry,
            vehicleSnapshot = vehicleSnapshot,
            data = data,
            tripDataPoints = tripDataPoints,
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
            selectedCar = selectedCar,
            figuresWidth = figuresWidth,
            tripAtStart = tripSide == EssentialsTripSide.START,
            onOpenRangeChart = { showRangeChart = true },
            onPickCar = onPickCar,
            modifier = m,
            windowButtons = {
                FloatingWindowButton(
                    icon = PopOutIcon,
                    label = stringResource(R.string.essentials_trip_card_pop_out),
                    size = TAB_HEIGHT,
                    onClick = { scope.launch { popOutTripCard(context) } },
                )
            },
        )
    }
    val cards: @Composable (EssentialsCardId, Modifier) -> Unit = { card, m ->
        EssentialsCard(
            card, telemetry, vehicleSnapshot, unitSystem, tyreUnit,
            onShowBattery12vHistory, onShowTyreDialog, onShowLifetimeEnergy, onShowElevation, m,
            instantConsumptionKwhPer100km
        )
    }
    val shortcuts: @Composable (Modifier, ShortcutArrangement) -> Unit = { m, arrangement ->
        ShortcutTiles(
            telemetry = telemetry,
            vehicleSnapshot = vehicleSnapshot,
            charges = data.chargesThisMonth,
            distanceThisMonthKm = data.distanceThisMonthKm,
            unitSystem = unitSystem,
            arrangement = arrangement,
            onNavigateToBatteryDegradation = onNavigateToBatteryDegradation,
            onNavigateToCharging = onNavigateToCharging,
            onNavigateToHistory = onNavigateToHistory,
            onOpenCharts = onOpenCharts,
            onEditCards = { showCardsDialog = true },
            modifier = m,
        )
    }

    // Split screen is told apart from full width as the dashboard's top bar does: this window
    // against the display's long edge.
    val configuration = LocalConfiguration.current
    val narrow = compactWidth || remember(configuration.screenWidthDp) {
        val dm = android.content.res.Resources.getSystem().displayMetrics
        val fullDp = maxOf(dm.widthPixels, dm.heightPixels) / dm.density
        fullDp > 0f && configuration.screenWidthDp < fullDp * 0.72f
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        if (narrow) {
            // One column, without the picture, fitted to the window when it can be: split screen on
            // the car is about 635 × 540 dp, and had to be scrolled for the shortcuts. A window too
            // short for that (a phone held upright) scrolls. Below STACK_BELOW the card puts the
            // range above the figures, which needs about half as much height again.
            val inner = maxWidth - 24.dp
            val stackedCard = inner - TRIP_CARD_PADDING * 2 < STACK_BELOW
            val shortcutArrangement =
                if (inner >= SHORTCUTS_IN_ONE_ROW) ShortcutArrangement.ROW_COMPACT else ShortcutArrangement.GRID
            // Two by two takes three rows with Edit.
            val shortcutsHeight = if (shortcutArrangement == ShortcutArrangement.ROW_COMPACT) 52.dp else 190.dp
            val cardRows = (shownCards.size + 1) / 2
            val tripMin = if (stackedCard) STACKED_TRIP_CARD_MIN else TRIP_CARD_MIN
            // The trip card, the card rows and the shortcuts, with a gap between each two.
            fun leftForTrip(gap: Dp, edge: Dp) =
                maxHeight - edge * 2 - gap * (cardRows + 1) - NARROW_CARD_HEIGHT * cardRows - shortcutsHeight
            // The music bar under the top bar takes about 50 dp: closer together, everything still
            // fits on the car without scrolling.
            val tight = leftForTrip(NARROW_GAP, NARROW_EDGE) < tripMin
            val gap = if (tight) NARROW_GAP_TIGHT else NARROW_GAP
            val edge = if (tight) NARROW_EDGE_TIGHT else NARROW_EDGE
            val fits = leftForTrip(gap, edge) >= tripMin
            val scroll = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (fits) Modifier else Modifier.verticalScroll(scroll))
                    .padding(horizontal = 12.dp, vertical = edge),
                verticalArrangement = Arrangement.spacedBy(gap)
            ) {
                tripCard(
                    Modifier.fillMaxWidth().then(if (fits) Modifier.weight(1f) else Modifier.height(tripMin + 40.dp)),
                    null
                )
                CompositionLocalProvider(LocalDashboardCardDense provides true) {
                    shownCards.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth().height(NARROW_CARD_HEIGHT),
                            horizontalArrangement = Arrangement.spacedBy(NARROW_GAP)
                        ) {
                            // An odd one out spans the row rather than leave a gap beside it.
                            CompositionLocalProvider(
                                LocalDashboardCardWide provides (pair.size == 1 && inner >= WIDE_CARD_MIN_WIDTH)
                            ) {
                                pair.forEach { card -> cards(card, Modifier.weight(1f).fillMaxHeight()) }
                            }
                        }
                    }
                }
                shortcuts(Modifier.fillMaxWidth().height(shortcutsHeight), shortcutArrangement)
            }
        } else {
            val cardsHeight = (maxHeight * 0.22f).coerceIn(110.dp, 160.dp)
            val tilesHeight = (maxHeight * 0.12f).coerceIn(60.dp, 84.dp)
            // Up to five across (a sixth shows in split screen only): below ~200 dp each, their
            // figures take the smaller size.
            val rowCards = shownCards.take(EssentialsCardId.MAX_IN_ROW)
            val across = rowCards.size.coerceAtLeast(1)
            val compactCards = (maxWidth - 24.dp - 12.dp * (across - 1)) / across < 200.dp
            // The trip's side takes 58 % of the card (64 % under 1100 dp, where 58 % cut its longer
            // names short), but never so little that it would have to put the range above the
            // figures, which this card is too short for; the picture gives way.
            val share = if (maxWidth < 1100.dp) 0.64f else 0.58f
            val figuresWidth = maxOf((maxWidth - 24.dp) * share, STACK_BELOW + TRIP_CARD_PADDING * 2)
                .coerceAtMost(maxWidth - 24.dp)
            Column(
                modifier = Modifier.fillMaxSize().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                tripCard(Modifier.fillMaxWidth().weight(1f), figuresWidth)
                CompositionLocalProvider(LocalDashboardCardCompact provides compactCards) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(cardsHeight),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        rowCards.forEach { card -> cards(card, Modifier.weight(1f).fillMaxHeight()) }
                    }
                }
                shortcuts(Modifier.fillMaxWidth().height(tilesHeight), ShortcutArrangement.ROW)
            }
        }
    }
}

/** Narrower than this, the trip card puts the range above the figures instead of beside them. */
private val STACK_BELOW: Dp = 520.dp

/** The trip card's padding either side of its content. */
private val TRIP_CARD_PADDING: Dp = 16.dp

/** The trip tabs' height, at the top of the trip card. */
private val TAB_HEIGHT: Dp = 40.dp

/**
 * The least height of a trip card with the range beside the figures, and with the range above them:
 * the tabs, three rows of figures at their smallest, a caption and the controls.
 */
private val TRIP_CARD_MIN: Dp = 270.dp
private val STACKED_TRIP_CARD_MIN: Dp = 480.dp

/** A narrow window's card rows, and its gaps. */
private val NARROW_CARD_HEIGHT: Dp = 42.dp
private val NARROW_GAP: Dp = 8.dp
private val NARROW_GAP_TIGHT: Dp = 6.dp

/** A narrow window's margin above and below. */
private val NARROW_EDGE: Dp = 12.dp
private val NARROW_EDGE_TIGHT: Dp = 6.dp

/** From this width a narrow window has room for the shortcuts in one row, without their chevrons. */
private val SHORTCUTS_IN_ONE_ROW: Dp = 560.dp

// ── Trip tabs ────────────────────────────────────────────────────────────────

/**
 * The trips the card can show, along its top: the current trip, and Trip 1 and Trip 2, which the
 * driver starts by hand for a weekend or a holiday. A dot is green while its trip records.
 */
@Composable
private fun TripTabs(
    shownSlot: Int,
    currentRecording: Boolean,
    journeys: Map<Int, DashboardViewModel.JourneyState>,
    onShow: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TripTab(
            label = stringResource(R.string.essentials_current_trip),
            selected = shownSlot == 0,
            recording = currentRecording,
            onClick = { onShow(0) },
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
        JourneyRepository.SLOTS.forEach { slot ->
            TripTab(
                label = stringResource(R.string.essentials_trip_slot, slot),
                selected = shownSlot == slot,
                recording = journeys[slot]?.journey?.isRunning == true,
                onClick = { onShow(slot) },
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
        }
    }
}

@Composable
private fun TripTab(
    label: String,
    selected: Boolean,
    recording: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .clip(shape)
            .clickable(onClick = onClick)
            .then(
                if (selected) Modifier.background(BydElectricAzure)
                else Modifier
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            )
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        val content = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
        // Green while this trip is recording.
        Box(
            modifier = Modifier
                .size(9.dp)
                .background(if (recording) RegenGreen else content.copy(alpha = 0.35f), CircleShape)
        )
        Spacer(Modifier.width(10.dp))
        // A third of split screen is narrow for "Τρέχουσα διαδρομή" and the like: a size smaller first.
        FitText(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            smaller = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = content,
        )
    }
}

// ── Trip card ────────────────────────────────────────────────────────────────

@Composable
private fun TripCard(
    telemetry: VehicleTelemetry,
    vehicleSnapshot: VehicleTelemetrySnapshot?,
    data: EssentialsData,
    tripDataPoints: List<RangeDataPoint>,
    isInTrip: Boolean,
    autoTripDetection: Boolean,
    onStartTrip: () -> Unit,
    onEndTrip: () -> Unit,
    onToggleAutoDetection: () -> Unit,
    tripDistanceKm: Double,
    distanceSinceChargeKm: Double?,
    liveSessionStartMs: Long?,
    liveOffStateMs: Long,
    liveOdometerDistanceKm: Double,
    liveAccumulatedKwh: Double,
    unitSystem: UnitSystem,
    selectedCar: CarConfig?,
    /** The width the tabs, the range, the figures and the controls take; the car has the rest. Null: no car. */
    figuresWidth: Dp?,
    /**
     * The trip on the card's start side (the left, in a left-to-right language) and the car on its
     * end, or the other way round ([EssentialsTripSide]); only matters with [figuresWidth].
     */
    tripAtStart: Boolean = true,
    onOpenRangeChart: () -> Unit,
    onPickCar: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * Over other apps ([FloatingTripCardWindow]): no controls and nothing that opens a dialog; the
     * tabs still switch, and a tap anywhere else is [onOpenApp]. [windowButtons], at the end of the
     * tabs: there the window's own buttons, on the dashboard the one that floats the card.
     */
    floating: Boolean = false,
    onOpenApp: () -> Unit = {},
    windowButtons: (@Composable () -> Unit)? = null,
) {
    val shownSlot = data.shownSlot
    // The open drive's figures: the current trip's, and the live part of a running Trip 1 / Trip 2.
    val elapsedMs = rememberTripElapsedMs(liveSessionStartMs, liveOffStateMs)
    val live = liveTripFigures(tripDistanceKm, liveOdometerDistanceKm, liveAccumulatedKwh, elapsedMs)
    EssentialsSurface(modifier = modifier, onClick = if (floating) onOpenApp else null) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (figuresWidth != null) {
                CarHero(
                    carId = selectedCar?.id,
                    carName = selectedCar?.displayName,
                    figuresAtStart = tripAtStart,
                    onPickCar = onPickCar,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = if (tripAtStart) figuresWidth else 0.dp, end = if (tripAtStart) 0.dp else figuresWidth)
                )
            }
            Column(
                modifier = Modifier
                    .align(if (tripAtStart) Alignment.TopStart else Alignment.TopEnd)
                    .fillMaxHeight()
                    .then(if (figuresWidth != null) Modifier.width(figuresWidth) else Modifier.fillMaxWidth())
                    .padding(horizontal = TRIP_CARD_PADDING, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(TAB_HEIGHT),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TripTabs(
                        shownSlot = shownSlot,
                        currentRecording = isInTrip,
                        journeys = data.journeys,
                        onShow = data.journeyActions.show,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    if (windowButtons != null) {
                        Spacer(Modifier.width(10.dp))
                        windowButtons()
                    }
                }
                Spacer(Modifier.height(10.dp))
                BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    val range: @Composable (Modifier) -> Unit = { m ->
                        RangeBlock(
                            telemetry = telemetry,
                            tripDataPoints = tripDataPoints,
                            rangeByWindow = data.rangeByWindow,
                            unitSystem = unitSystem,
                            selectedCar = selectedCar,
                            onOpenChart = onOpenRangeChart,
                            interactive = !floating,
                            modifier = m
                        )
                    }
                    val stats: @Composable (Modifier) -> Unit = { m ->
                        if (shownSlot == 0) {
                            CurrentTripStats(isInTrip, data.lastTrip, live, distanceSinceChargeKm, unitSystem, m)
                        } else {
                            JourneyStats(data.journeys[shownSlot], isInTrip, live, distanceSinceChargeKm, unitSystem, m)
                        }
                    }
                    if (maxWidth < STACK_BELOW) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            range(Modifier.fillMaxWidth().weight(0.45f))
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 10.dp),
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                            stats(Modifier.fillMaxWidth().weight(0.55f))
                        }
                    } else {
                        Row(modifier = Modifier.fillMaxSize()) {
                            range(Modifier.weight(0.42f).fillMaxHeight())
                            VerticalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                            stats(Modifier.weight(0.58f).fillMaxHeight())
                        }
                    }
                }
                if (floating) {
                    // No controls over other apps: nothing there may start or stop a trip.
                } else if (shownSlot == 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    CurrentTripControls(
                        telemetry = telemetry,
                        liveGear = vehicleSnapshot?.gear,
                        isInTrip = isInTrip,
                        autoTripDetection = autoTripDetection,
                        onStartTrip = onStartTrip,
                        onEndTrip = onEndTrip,
                        onToggleAutoDetection = onToggleAutoDetection,
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    )
                } else {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    JourneyControls(
                        slot = shownSlot,
                        state = data.journeys[shownSlot],
                        actions = data.journeyActions,
                        isInTrip = isInTrip,
                        unitSystem = unitSystem,
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    )
                }
            }
        }
    }
}

/**
 * What the floating trip card's window holds (service/FloatingTripCard): the trip card in the app's
 * theme, full or [compact], drawn [scale] times its size (the driver resizes it from its corner
 * arrow), so the window, which is sized to it, grows and shrinks with it. The full card is the
 * dashboard's without the car, the controls or anything that opens a dialog, at the size where the
 * range still sits beside the figures; the compact one is [CompactTripCard]. It reads the process's
 * one dashboard ViewModel, so its figures are the dashboard's own. The margin keeps the card's
 * shadow inside the window.
 *
 * Its full/compact button ([onToggleCompact]), _ ([onMinimise]: the bubble), × ([onClose]) and the
 * arrow in its bottom-right corner work on the move too, so the card can be put out of the way of
 * the map. The window itself handles the arrow (a drag there resizes).
 */
@Composable
internal fun FloatingTripCardWindow(
    viewModel: DashboardViewModel,
    compact: Boolean,
    scale: State<Float>,
    onOpenApp: () -> Unit,
    onMinimise: () -> Unit,
    onClose: () -> Unit,
    onToggleCompact: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { PreferencesManager(context.applicationContext) }
    FloatingWindowTheme(scale = scale.value) {
        val telemetry by viewModel.displayTelemetry.collectAsState()
        val isInTrip by viewModel.isInTrip.collectAsState()
        val tripDataPoints by viewModel.tripDataPoints.collectAsState()
        val liveDistanceKm by viewModel.liveDistanceKm.collectAsState()
        val liveOdometerDistanceKm by viewModel.liveOdometerDistanceKm.collectAsState()
        val distanceSinceChargeKm by viewModel.distanceSinceLastChargeKm.collectAsState()
        val liveSessionStartMs by viewModel.liveSessionStartMs.collectAsState()
        val liveOffStateMs by viewModel.liveOffStateMs.collectAsState()
        val liveAccumulatedKwh by viewModel.liveAccumulatedKwh.collectAsState()
        val unitSystem by prefs.unitSystem.collectAsState(initial = prefs.getCachedUnitSystem())
        val selectedCar by prefs.selectedCarConfig.collectAsState(initial = prefs.getCachedSelectedCarConfig())
        val data = rememberEssentialsData(viewModel)
        val shown = telemetry
        if (shown != null) {
            Box(modifier = Modifier.padding(FLOATING_CARD_MARGIN)) {
                if (compact) {
                    val elapsedMs = rememberTripElapsedMs(liveSessionStartMs, liveOffStateMs)
                    CompactTripCard(
                        telemetry = shown,
                        data = data,
                        tripDataPoints = tripDataPoints,
                        isInTrip = isInTrip,
                        live = liveTripFigures(liveDistanceKm, liveOdometerDistanceKm, liveAccumulatedKwh, elapsedMs),
                        unitSystem = unitSystem,
                        onOpenApp = onOpenApp,
                        modifier = Modifier.size(COMPACT_CARD_WIDTH, COMPACT_CARD_HEIGHT),
                        windowButtons = {
                            FloatingWindowButtons(
                                compact = true,
                                size = COMPACT_BUTTON_SIZE,
                                onToggleCompact = onToggleCompact,
                                onMinimise = onMinimise,
                                onClose = onClose,
                            )
                        },
                    )
                } else {
                    TripCard(
                        telemetry = shown,
                        vehicleSnapshot = null,
                        data = data,
                        tripDataPoints = tripDataPoints,
                        isInTrip = isInTrip,
                        autoTripDetection = false,
                        onStartTrip = {},
                        onEndTrip = {},
                        onToggleAutoDetection = {},
                        tripDistanceKm = liveDistanceKm,
                        distanceSinceChargeKm = distanceSinceChargeKm,
                        liveSessionStartMs = liveSessionStartMs,
                        liveOffStateMs = liveOffStateMs,
                        liveOdometerDistanceKm = liveOdometerDistanceKm,
                        liveAccumulatedKwh = liveAccumulatedKwh,
                        unitSystem = unitSystem,
                        selectedCar = selectedCar,
                        figuresWidth = null,
                        onOpenRangeChart = {},
                        onPickCar = {},
                        modifier = Modifier.size(FLOATING_CARD_WIDTH, FLOATING_CARD_HEIGHT),
                        floating = true,
                        onOpenApp = onOpenApp,
                        windowButtons = {
                            FloatingWindowButtons(
                                compact = false,
                                size = TAB_HEIGHT,
                                onToggleCompact = onToggleCompact,
                                onMinimise = onMinimise,
                                onClose = onClose,
                            )
                        },
                    )
                }
                // Drawn only: the window takes a drag that starts on it (FloatingTripCard.DragFrame).
                Icon(
                    imageVector = Icons.Filled.SouthEast,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .size(RESIZE_ARROW_SIZE)
                )
            }
        }
    }
}

/**
 * The floating card's buttons, styled as its unselected tabs: the other card (folds the full one
 * into the compact strip, unfolds the strip), _ and ×, in a row on both cards: at the end of the
 * full card's tabs, and at the top right of the [compact] one, clear of the corner arrow.
 */
@Composable
private fun FloatingWindowButtons(
    compact: Boolean,
    size: Dp,
    onToggleCompact: () -> Unit,
    onMinimise: () -> Unit,
    onClose: () -> Unit,
) {
    val toggle: @Composable () -> Unit = {
        if (compact) {
            FloatingWindowButton(Icons.Filled.UnfoldMore, stringResource(R.string.essentials_trip_card_to_full), size, onToggleCompact)
        } else {
            FloatingWindowButton(Icons.Filled.UnfoldLess, stringResource(R.string.essentials_trip_card_to_compact), size, onToggleCompact)
        }
    }
    val minimise: @Composable () -> Unit = {
        FloatingWindowButton(Icons.Filled.Minimize, stringResource(R.string.essentials_trip_card_minimise), size, onMinimise)
    }
    val close: @Composable () -> Unit = {
        FloatingWindowButton(Icons.Filled.Close, stringResource(R.string.close), size, onClose)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)) {
        toggle()
        minimise()
        close()
    }
}

/**
 * The dashboard trip card's pop-out button: turns the floating card on (full or compact, as last
 * chosen), brings it back from its bubble or its ×, and moves the app aside so it floats at once,
 * over the screen the driver came from, the way a phone's picture-in-picture does. Where it can't go
 * up now (car off, R), the app stays and says when it will. A first time waits a moment for the
 * display-over-apps permission, which the card asks the adb channel for.
 */
private suspend fun popOutTripCard(context: Context) {
    FloatingTripCardPrefs.setChoice(context, floating = true, compact = FloatingTripCardPrefs.isCompact(context))
    var reason = FloatingTripCard.popOut()
    val until = SystemClock.elapsedRealtime() + POP_OUT_PERMISSION_WAIT_MS
    while (reason == HIDDEN_NO_PERMISSION && SystemClock.elapsedRealtime() < until) {
        delay(250)
        reason = FloatingTripCard.hiddenBecause()
    }
    val activity = context.findActivity()
    if (reason == HIDDEN_APP_ON_SCREEN && activity != null && runCatching { activity.moveTaskToBack(true) }.getOrDefault(false)) {
        return
    }
    Toast.makeText(context, R.string.essentials_trip_card_pop_out_later, Toast.LENGTH_LONG).show()
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** How long the pop-out button waits for the display-over-apps permission the first time. */
private const val POP_OUT_PERMISSION_WAIT_MS = 4_000L

@Composable
private fun FloatingWindowButton(icon: ImageVector, label: String, size: Dp, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(size * 0.55f))
    }
}

/**
 * The floating card minimised (its _): the app's icon in a bubble, at the right above the launcher's
 * widgets until the driver drags it elsewhere. A tap brings the card back ([onRestore]).
 */
@Composable
internal fun FloatingTripBubble(onRestore: () -> Unit) {
    FloatingWindowTheme(scale = 1f) {
        Box(
            modifier = Modifier
                .padding(FLOATING_CARD_MARGIN)
                .size(BUBBLE_SIZE)
                .shadow(6.dp, CircleShape)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                .clickable(onClick = onRestore),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(R.mipmap.ic_launcher_round),
                contentDescription = stringResource(R.string.essentials_trip_card_restore),
                modifier = Modifier.size(BUBBLE_SIZE - 6.dp).clip(CircleShape)
            )
        }
    }
}

/** The floating windows' theme: the app's own (light, dark or Neon), drawn [scale] times its size. */
@Composable
private fun FloatingWindowTheme(scale: Float, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { PreferencesManager(context.applicationContext) }
    val themeMode by prefs.themeMode.collectAsState(initial = prefs.getCachedThemeMode())
    val isPro by EntitlementManager.isPro.collectAsState()
    val neon = themeMode == ThemeMode.NEON && isPro
    val darkTheme = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.NEON -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val base = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(base.density * scale, base.fontScale)) {
        BydTripStatsTheme(darkTheme = darkTheme, neon = neon, content = content)
    }
}

/**
 * The floating window's size at scale 1, the card and its margin: the window is sized exactly to it
 * (times the scale). A window left to wrap its content is measured first at Android's preferred
 * dialog width and doesn't grow past it for a Compose view, which squeezed a card drawn larger.
 */
internal fun floatingTripCardWindowSize(compact: Boolean): DpSize =
    if (compact) DpSize(COMPACT_CARD_WIDTH + FLOATING_CARD_MARGIN * 2, COMPACT_CARD_HEIGHT + FLOATING_CARD_MARGIN * 2)
    else DpSize(FLOATING_CARD_WIDTH + FLOATING_CARD_MARGIN * 2, FLOATING_CARD_HEIGHT + FLOATING_CARD_MARGIN * 2)

/** The bubble's window: the bubble and the same margin, for its shadow. */
internal fun floatingTripBubbleWindowSize(): DpSize =
    DpSize(BUBBLE_SIZE + FLOATING_CARD_MARGIN * 2, BUBBLE_SIZE + FLOATING_CARD_MARGIN * 2)

/**
 * The floating card: wide enough that the range stays beside the figures (see STACK_BELOW) and that
 * "Current Trip" still fits its tab beside the window's three buttons.
 */
private val FLOATING_CARD_WIDTH: Dp = 608.dp
private val FLOATING_CARD_HEIGHT: Dp = 250.dp
private val FLOATING_CARD_MARGIN: Dp = 8.dp
private val BUBBLE_SIZE: Dp = 56.dp
private val RESIZE_ARROW_SIZE: Dp = 18.dp
private val COMPACT_BUTTON_SIZE: Dp = 26.dp

/**
 * The compact floating card: the range on the left, five figures in two rows in the middle, the
 * window's three buttons in a row at the right, as wide as it takes to keep the figures' room.
 */
private val COMPACT_CARD_WIDTH: Dp = 536.dp
private val COMPACT_CARD_HEIGHT: Dp = 108.dp
private val COMPACT_RANGE_WIDTH: Dp = 130.dp

/**
 * The compact floating card: which trip it shows (a tap on its name moves on to the next: Current
 * Trip, Trip 1, Trip 2; the three dots say which), the range over the chosen window, and the trip's
 * distance, driving time and average speed above its consumption and energy used, by icon and unit
 * alone. The same figures as the full card ([shownTripFigures]), dimmed as there; a tap anywhere
 * else opens the app.
 */
@Composable
private fun CompactTripCard(
    telemetry: VehicleTelemetry,
    data: EssentialsData,
    tripDataPoints: List<RangeDataPoint>,
    isInTrip: Boolean,
    live: TripFigures,
    unitSystem: UnitSystem,
    onOpenApp: () -> Unit,
    modifier: Modifier = Modifier,
    /** The window's own buttons, at the card's right end, clear of its corner arrow. */
    windowButtons: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    val prefs = remember { PreferencesManager(context.applicationContext) }
    val rangeWindow by prefs.rangeWindow.collectAsState(initial = prefs.getCachedRangeWindow())
    val shownSlot = data.shownSlot
    val journeyState = data.journeys[shownSlot]
    val (figures, dimmed) = shownTripFigures(shownSlot, isInTrip, live, data.lastTrip, journeyState)
    val recording = if (shownSlot == 0) isInTrip else journeyState?.journey?.isRunning == true
    val rangeKm = displayRangeKm(latestProjectedRangeKm(tripDataPoints), telemetry)
    val slots = listOf(0) + JourneyRepository.SLOTS
    val next = slots[(slots.indexOf(shownSlot) + 1).mod(slots.size)]
    val dash = "—"
    EssentialsSurface(modifier = modifier, onClick = onOpenApp) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.width(COMPACT_RANGE_WIDTH).fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { data.journeyActions.show(next) }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val content = MaterialTheme.colorScheme.onSurface
                    // Green while the trip shown records, as on the full card's tabs.
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(if (recording) RegenGreen else content.copy(alpha = 0.35f), CircleShape)
                    )
                    Spacer(Modifier.width(6.dp))
                    FitText(
                        text = if (shownSlot == 0) stringResource(R.string.essentials_current_trip)
                        else stringResource(R.string.essentials_trip_slot, shownSlot),
                        style = MaterialTheme.typography.titleSmall,
                        smaller = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = content,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(6.dp))
                    // Which of the three it is: a tap on the name moves on to the next.
                    slots.forEach { slot ->
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 1.5.dp)
                                .size(5.dp)
                                .background(
                                    if (slot == shownSlot) BydElectricAzure else content.copy(alpha = 0.3f),
                                    CircleShape
                                )
                        )
                    }
                }
                Row {
                    Text(
                        text = unitSystem.convertDistance(rangeKm).roundToInt().toString(),
                        fontSize = 30.sp,
                        lineHeight = 30.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        modifier = Modifier.alignByBaseline()
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = unitSystem.distanceUnit,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.alignByBaseline()
                    )
                }
                Text(
                    text = stringResource(R.string.range_subtitle_window, rangeWindow.displayLabel(unitSystem)),
                    style = MaterialTheme.typography.bodySmall,
                    color = accentTextColor(MaterialTheme.extendedColors.range),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            VerticalDivider(
                modifier = Modifier.padding(horizontal = 12.dp).fillMaxHeight(),
                color = MaterialTheme.colorScheme.outlineVariant
            )
            Column(
                modifier = Modifier.weight(1f).fillMaxHeight().alpha(if (dimmed) 0.6f else 1f),
                verticalArrangement = Arrangement.SpaceEvenly
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    CompactStat(
                        Icons.Filled.Place,
                        figures?.let { formatTripDistance(unitSystem.convertDistance(it.distanceKm)) } ?: dash,
                        unitSystem.distanceUnit,
                        Modifier.weight(1f)
                    )
                    CompactStat(
                        Icons.Filled.Schedule,
                        figures?.let { formatDrivingTime(it.drivingMs) } ?: dash,
                        null,
                        Modifier.weight(1f)
                    )
                    CompactStat(
                        Icons.Filled.Speed,
                        figures?.avgSpeedKmh?.let { "%.0f".format(unitSystem.convertSpeed(it)) } ?: dash,
                        unitSystem.speedUnit,
                        Modifier.weight(1f)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    CompactStat(
                        Icons.Filled.Bolt,
                        figures?.consumptionKwhPer100km?.let { "%.1f".format(unitSystem.convertEfficiency(it)) } ?: dash,
                        unitSystem.consumptionUnit,
                        Modifier.weight(2f)
                    )
                    CompactStat(
                        Icons.Filled.BatteryChargingFull,
                        figures?.let { "%.1f".format(it.energyKwh) } ?: dash,
                        "kWh",
                        Modifier.weight(1f)
                    )
                }
            }
            if (windowButtons != null) {
                Box(modifier = Modifier.fillMaxHeight().padding(start = 6.dp)) { windowButtons() }
            }
        }
    }
}

/** One of the compact card's figures: the full card's icon for it, the figure, its unit smaller. */
@Composable
private fun CompactStat(icon: ImageVector, value: String, unit: String?, modifier: Modifier = Modifier) {
    Row(modifier = modifier.padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = accentTextColor(BydElectricBlue), modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
        if (unit != null) {
            Spacer(Modifier.width(3.dp))
            Text(
                text = unit,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * The range for the chosen window, large, with the other two windows beside it. The large figure is
 * the Range tile's own ([displayRangeKm]), so the layouts agree; the chip opens the same window
 * choice as the tile, as a dialog so a stray tap while driving can't change it. A tap on the label
 * or the large figure opens the projection chart ([onOpenChart]), its line behind that figure.
 */
@Composable
private fun RangeBlock(
    telemetry: VehicleTelemetry,
    tripDataPoints: List<RangeDataPoint>,
    rangeByWindow: Map<RangeWindow, Int>,
    unitSystem: UnitSystem,
    selectedCar: CarConfig?,
    onOpenChart: () -> Unit,
    modifier: Modifier = Modifier,
    /** False on the floating card: nothing opens, and the › that says so goes. */
    interactive: Boolean = true,
) {
    val context = LocalContext.current
    val prefs = remember { PreferencesManager(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val rangeWindow by prefs.rangeWindow.collectAsState(initial = prefs.getCachedRangeWindow())
    var showWindowDialog by remember { mutableStateOf(false) }

    val projectedRangeKm = latestProjectedRangeKm(tripDataPoints)
    val rangeKm = displayRangeKm(projectedRangeKm, telemetry)
    val fuelRangeKm = phevFuelRangeKm(telemetry, selectedCar)
    val accent = accentTextColor(MaterialTheme.extendedColors.range)
    val fontScale = LocalDensity.current.fontScale
    // PHEV: the petrol and combined range under the EV projection, as the Range tile's subtitle.
    val fuelLine = fuelRangeKm?.let {
        stringResource(
            R.string.range_subtitle_phev,
            "${unitSystem.convertDistance(it.toDouble()).toInt()}",
            "${unitSystem.convertDistance(rangeKm + it).toInt()}"
        )
    }

    BoxWithConstraints(modifier = modifier) {
        // Too short for the petrol line below the chip (split screen with the music bar): it goes
        // under the large figure, beside the other two windows.
        val fuelUnderFigure = maxHeight.value < FUEL_BELOW_CHIP_MIN * fontScale
        val figure = unitSystem.convertDistance(rangeKm).roundToInt().toString()
        // The large figure takes a smaller size over that line.
        val bigShare = if (fuelLine != null && fuelUnderFigure) 0.8f else 1f
        val fullSize = minOf(maxHeight.value * 0.34f, maxWidth.value * 0.22f).coerceIn(34f, 92f) * bigShare
        Column(modifier = Modifier.fillMaxSize()) {
            // The chart icon, as on the Cards layout's chart tile, says what opens, and the ›, as on
            // everything else that opens something, that it does.
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .then(if (interactive) Modifier.clickable(onClick = onOpenChart) else Modifier),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ShowChart,
                    contentDescription = stringResource(R.string.range_projection_title),
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (projectedRangeKm != null) stringResource(R.string.essentials_estimated_range)
                    else "${stringResource(R.string.essentials_estimated_range)} · ${stringResource(R.string.chart_bms_estimate)}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    // Shrinks before the › does, when the label runs long.
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (interactive) OpensChevron()
            }
            // The label and the chip keep their height and the figures share what's left: the chip
            // was squashed where the block is short.
            BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = 2.dp)) {
                val othersGap = otherRangesGap(maxHeight.value, fontScale)
                val othersScale = otherRangesScale(maxHeight.value, fontScale)
                Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    BoxWithConstraints(modifier = Modifier.weight(1f)) {
                        // Smaller still where the other windows' names run so long that its unit
                        // doesn't fit beside them.
                        val bigSize = (fullSize * figureFit(figure, unitSystem.distanceUnit, fullSize.sp, maxWidth)).sp
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .then(if (interactive) Modifier.clickable(onClick = onOpenChart) else Modifier)
                                .fillMaxWidth()
                        ) {
                            Row {
                                Text(
                                    text = figure,
                                    fontSize = bigSize,
                                    lineHeight = bigSize,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    modifier = Modifier.alignByBaseline()
                                )
                                Spacer(Modifier.width(FIGURE_UNIT_GAP))
                                Text(
                                    text = unitSystem.distanceUnit,
                                    fontSize = bigSize * FIGURE_UNIT_SHARE,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    modifier = Modifier.alignByBaseline()
                                )
                            }
                            if (fuelLine != null && fuelUnderFigure) {
                                Text(
                                    text = fuelLine,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    VerticalDivider(
                        modifier = Modifier.padding(horizontal = 12.dp).height(fullSize.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(othersGap.dp)) {
                        RangeWindow.entries.filter { it != rangeWindow }.forEach { window ->
                            OtherWindowRange(window, rangeByWindow[window], unitSystem, othersScale)
                        }
                    }
                }
            }
            RangeWindowChip(
                label = stringResource(R.string.range_subtitle_window, rangeWindow.displayLabel(unitSystem)),
                accent = accent,
                onClick = if (interactive) ({ showWindowDialog = true }) else null
            )
            if (fuelLine != null && !fuelUnderFigure) {
                Text(
                    text = fuelLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    }

    if (showWindowDialog) {
        RangeWindowDialog(
            current = rangeWindow,
            unitSystem = unitSystem,
            onPick = { window ->
                showWindowDialog = false
                scope.launch { prefs.saveRangeWindow(window) }
            },
            onDismiss = { showWindowDialog = false }
        )
    }
}

/** The unit beside the range block's large figure: the gap before it, and its size as a share of the figure's. */
private val FIGURE_UNIT_GAP: Dp = 6.dp
private const val FIGURE_UNIT_SHARE = 0.34f

/** The share of [size] at which the large [figure] and its [unit] fit [width]: 1 at most, 0.6 at least. */
@Composable
private fun figureFit(figure: String, unit: String, size: TextUnit, width: Dp): Float {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val base = LocalTextStyle.current
    return remember(figure, unit, size, width, density, base) {
        fun widthOf(text: String, fontSize: TextUnit, weight: FontWeight) =
            measurer.measure(text, base.copy(fontSize = fontSize, fontWeight = weight), maxLines = 1).size.width
        val needed = widthOf(figure, size, FontWeight.Bold) + widthOf(unit, size * FIGURE_UNIT_SHARE, FontWeight.Medium)
        // 2 dp to spare: text widths are rounded up.
        val room = with(density) { (width - FIGURE_UNIT_GAP - 2.dp).toPx() }
        (room / needed).coerceIn(0.6f, 1f)
    }
}

/** Lower than this, in dp at a font scale of 1, the range block has no room for a line below its chip. */
private const val FUEL_BELOW_CHIP_MIN = 165f

/** Another window's range at full size: its figure line and its name line, in dp at a font scale of 1. */
private const val OTHER_RANGE_FIGURE_LINE = 28f
private const val OTHER_RANGE_NAME_LINE = 16f

/** The gap in dp between the other two windows' ranges, one above the other in [heightDp]. */
internal fun otherRangesGap(heightDp: Float, fontScale: Float): Float =
    (heightDp - (OTHER_RANGE_FIGURE_LINE + OTHER_RANGE_NAME_LINE) * fontScale * 2).coerceIn(4f, 8f)

/**
 * The size, as a share of the full size, at which the figures of the other two windows' ranges fit
 * [heightDp], one above the other: as [tripStatScale] does for the trip's figures.
 */
internal fun otherRangesScale(heightDp: Float, fontScale: Float): Float {
    val each = (heightDp - otherRangesGap(heightDp, fontScale)) / 2f
    return ((each - OTHER_RANGE_NAME_LINE * fontScale) / (OTHER_RANGE_FIGURE_LINE * fontScale)).coerceIn(0.6f, 1f)
}

/** Another window's range, its figure at [scale] of the full size. */
@Composable
private fun OtherWindowRange(window: RangeWindow, rangeKm: Int?, unitSystem: UnitSystem, scale: Float) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        val value = rangeKm?.let { unitSystem.convertDistance(it.toDouble()).roundToInt().toString() } ?: "—"
        val full = MaterialTheme.typography.titleLarge
        ReadingText(
            value = "$value ${unitSystem.distanceUnit}",
            style = if (scale < 1f) full.copy(fontSize = full.fontSize * scale, lineHeight = full.lineHeight * scale) else full,
            unitScale = 0.65f,
            figureScale = 1.1f
        )
        Text(
            text = stringResource(R.string.range_subtitle_window, window.displayLabel(unitSystem)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun RangeWindowChip(label: String, accent: Color, onClick: (() -> Unit)?) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = Modifier
            .clip(shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = 12.dp, end = if (onClick != null) 6.dp else 12.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.BarChart, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
        if (onClick != null) {
            Icon(
                Icons.Filled.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

/**
 * The current trip's figures. While no trip is open it shows the last finished trip's, dimmed and
 * labelled with when it ended, rather than a block of zeros.
 */
@Composable
private fun CurrentTripStats(
    isInTrip: Boolean,
    lastTrip: TripEntity?,
    live: TripFigures,
    distanceSinceChargeKm: Double?,
    unitSystem: UnitSystem,
    modifier: Modifier = Modifier,
) {
    val (figures, dimmed) = shownTripFigures(0, isInTrip, live, lastTrip, null)
    val caption: String? = when {
        isInTrip -> null
        lastTrip != null -> stringResource(R.string.essentials_last_trip, rememberWhen(lastTrip.endTime ?: lastTrip.startTime))
        else -> stringResource(R.string.essentials_no_trips_yet)
    }
    TripStatsGrid(figures, dimmed, caption, distanceSinceChargeKm, unitSystem, modifier)
}

/**
 * Trip 1 or Trip 2's figures: its finished drives, and the drive under way while it runs. Dimmed
 * once it has ended, as the current trip's are between drives; dashes before it has ever run.
 */
@Composable
private fun JourneyStats(
    state: DashboardViewModel.JourneyState?,
    isInTrip: Boolean,
    live: TripFigures,
    distanceSinceChargeKm: Double?,
    unitSystem: UnitSystem,
    modifier: Modifier = Modifier,
) {
    val journey = state?.journey
    val (figures, dimmed) = shownTripFigures(state?.slot ?: 1, isInTrip, live, null, state)
    val caption = when {
        state == null -> null // still loading
        journey == null -> stringResource(R.string.essentials_journey_never)
        journey.isRunning -> stringResource(R.string.essentials_journey_since, rememberWhen(journey.startTime))
        else -> stringResource(
            R.string.essentials_journey_span,
            rememberWhen(journey.startTime),
            rememberWhen(journey.endTime ?: journey.startTime),
        )
    }
    TripStatsGrid(figures, dimmed, caption, distanceSinceChargeKm, unitSystem, modifier)
}

/**
 * The figures the card shows for [shownSlot], and whether they are dimmed, for the full card and the
 * compact one alike. The current trip (slot 0): the open trip's, else the last finished trip's,
 * dimmed. Trip 1 / Trip 2: its finished drives and, while it runs, the drive under way; dimmed once
 * it has ended; none before it has ever run.
 */
internal fun shownTripFigures(
    shownSlot: Int,
    isInTrip: Boolean,
    live: TripFigures,
    lastTrip: TripEntity?,
    journeyState: DashboardViewModel.JourneyState?,
): Pair<TripFigures?, Boolean> {
    if (shownSlot == 0) {
        return when {
            isInTrip -> live to false
            lastTrip != null -> tripFiguresOf(lastTrip) to true
            else -> null to true
        }
    }
    val journey = journeyState?.journey ?: return null to true
    return journeyFigures(journeyState.totals, live.takeIf { journey.isRunning && isInTrip }) to !journey.isRunning
}

/** "15:27" today, "Nov 28, 15:27" on another day: when a trip started or ended. */
@Composable
private fun rememberWhen(ms: Long): String {
    val context = LocalContext.current
    return remember(ms) {
        val flags = if (DateUtils.isToday(ms)) DateUtils.FORMAT_SHOW_TIME
        else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME
        DateUtils.formatDateTime(context, ms, flags)
    }
}

/**
 * The figures, three by two, under an optional [caption]. The distance since the last charge is
 * the car's, not the trip's, so it is never dimmed.
 */
@Composable
private fun TripStatsGrid(
    figures: TripFigures?,
    dimmed: Boolean,
    caption: String?,
    distanceSinceChargeKm: Double?,
    unitSystem: UnitSystem,
    modifier: Modifier = Modifier,
) {
    val dash = "—"
    val distanceUnit = unitSystem.distanceUnit
    Column(modifier = modifier) {
        if (caption != null) {
            Text(
                text = caption,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
        }
        // Two columns, as in the mock-up: three across left ~120 dp a figure at full width, which cut
        // "kWh/100km" and the longer names short.
        val cells: List<@Composable (Modifier) -> Unit> = listOf(
            { m ->
                TripStat(
                    icon = Icons.Filled.Place,
                    label = stringResource(R.string.stat_distance),
                    value = figures?.let { formatTripDistance(unitSystem.convertDistance(it.distanceKm)) } ?: dash,
                    unit = distanceUnit,
                    dimmed = dimmed,
                    modifier = m
                )
            },
            { m ->
                TripStat(
                    icon = Icons.Filled.Schedule,
                    label = stringResource(R.string.essentials_driving_time),
                    value = figures?.let { formatDrivingTime(it.drivingMs) } ?: dash,
                    dimmed = dimmed,
                    modifier = m
                )
            },
            { m ->
                TripStat(
                    icon = Icons.Filled.Bolt,
                    label = stringResource(R.string.essentials_avg_consumption),
                    value = figures?.consumptionKwhPer100km?.let { "%.1f".format(unitSystem.convertEfficiency(it)) } ?: dash,
                    unit = unitSystem.consumptionUnit,
                    dimmed = dimmed,
                    modifier = m
                )
            },
            { m ->
                TripStat(
                    icon = Icons.Filled.BatteryChargingFull,
                    label = stringResource(R.string.essentials_energy_used),
                    value = figures?.let { "%.1f".format(it.energyKwh) } ?: dash,
                    unit = "kWh",
                    dimmed = dimmed,
                    modifier = m
                )
            },
            { m ->
                TripStat(
                    icon = Icons.Filled.Speed,
                    label = stringResource(R.string.essentials_avg_speed),
                    value = figures?.avgSpeedKmh?.let { "%.0f".format(unitSystem.convertSpeed(it)) } ?: dash,
                    unit = unitSystem.speedUnit,
                    dimmed = dimmed,
                    modifier = m
                )
            },
            { m ->
                TripStat(
                    icon = Icons.Filled.EvStation,
                    label = stringResource(R.string.essentials_since_charge),
                    value = distanceSinceChargeKm?.let { formatTripDistance(unitSystem.convertDistance(it)) } ?: dash,
                    unit = distanceUnit,
                    dimmed = false,
                    modifier = m
                )
            },
        )
        // The figures take what height the three rows have left, so the last row isn't cut off
        // where the card is short: under the last trip's caption, or in split screen.
        val fontScale = LocalDensity.current.fontScale
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val scale = tripStatScale(maxHeight.value / 3f, fontScale)
            CompositionLocalProvider(LocalTripStatScale provides scale) {
                Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
                    cells.chunked(2).forEach { pair ->
                        Row(modifier = Modifier.fillMaxWidth()) {
                            pair.forEach { cell -> cell(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

/** How large a trip figure is drawn: 1 is its full size. Set by [TripStatsBlock] from its height. */
private val LocalTripStatScale = compositionLocalOf { 1f }

/** A trip figure's name line, and its figure line at full size, in dp at a font scale of 1. */
private const val TRIP_STAT_NAME_LINE = 20f
private const val TRIP_STAT_FIGURE_LINE = 32f

/**
 * The size, as a share of the full size, at which a trip figure fits [rowHeightDp]: its name keeps
 * its size, the figure's line takes the rest. No larger than full size, nor smaller than 60 %.
 */
internal fun tripStatScale(rowHeightDp: Float, fontScale: Float): Float =
    ((rowHeightDp - TRIP_STAT_NAME_LINE * fontScale) / (TRIP_STAT_FIGURE_LINE * fontScale)).coerceIn(0.6f, 1f)

/**
 * One figure of the trip: its name, then the figure with its [unit] smaller and grey beside it. The
 * unit is set apart rather than left to [ReadingText], which would enlarge the 100 of kWh/100km as a
 * figure. A [value] with its units inside it ("7h 42min") goes through [ReadingText] whole.
 */
@Composable
private fun TripStat(
    icon: ImageVector,
    label: String,
    value: String,
    dimmed: Boolean,
    modifier: Modifier = Modifier,
    unit: String? = null,
) {
    Column(modifier = modifier.padding(end = 8.dp).alpha(if (dimmed) 0.6f else 1f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = accentTextColor(BydElectricBlue), modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row {
            val scale = LocalTripStatScale.current
            val full = MaterialTheme.typography.titleLarge
            ReadingText(
                value = value,
                style = if (scale < 1f) full.copy(fontSize = full.fontSize * scale, lineHeight = full.lineHeight * scale) else full,
                unitScale = 0.6f,
                figureScale = 1.2f,
                modifier = Modifier.alignByBaseline()
            )
            if (unit != null) {
                Spacer(Modifier.width(4.dp))
                val unitStyle = MaterialTheme.typography.bodyMedium
                Text(
                    text = unit,
                    style = if (scale < 1f) unitStyle.copy(fontSize = unitStyle.fontSize * maxOf(scale, 0.8f)) else unitStyle,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.alignByBaseline()
                )
            }
        }
    }
}

/**
 * The current trip's controls: the Auto switch and Record/Stop, with the trip bar's own
 * confirmations, and the car's state beside them.
 */
@Composable
private fun CurrentTripControls(
    telemetry: VehicleTelemetry,
    liveGear: String?,
    isInTrip: Boolean,
    autoTripDetection: Boolean,
    onStartTrip: () -> Unit,
    onEndTrip: () -> Unit,
    onToggleAutoDetection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showStopDialog by remember { mutableStateOf(false) }
    var showManualWarning by remember { mutableStateOf(false) }
    if (showStopDialog) {
        StopRecordingDialog(
            autoTripDetection = autoTripDetection,
            onDismiss = { showStopDialog = false },
            onStop = {
                showStopDialog = false
                stopRecording(autoTripDetection, onToggleAutoDetection, onEndTrip)
            }
        )
    }
    if (showManualWarning) {
        SwitchToManualDialog(
            onDismiss = { showManualWarning = false },
            onSwitch = {
                showManualWarning = false
                onToggleAutoDetection()
            }
        )
    }

    val gear = liveGear ?: telemetry.gear
    val status = tripStatus(isInTrip, gear, telemetry.speed)
    val recordDisabled = !isInTrip && autoTripDetection

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        val pill = RoundedCornerShape(50)
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, pill)
                .padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.auto_short),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.width(10.dp))
            BrandSwitch(
                checked = autoTripDetection,
                onCheckedChange = { enabled ->
                    if (!enabled) showManualWarning = true else onToggleAutoDetection()
                }
            )
        }
        Button(
            onClick = { if (isInTrip) showStopDialog = true else onStartTrip() },
            enabled = !recordDisabled,
            modifier = Modifier.fillMaxHeight(),
            shape = pill,
            contentPadding = PaddingValues(start = 14.dp, end = 18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isInTrip) BydErrorRed else BydElectricAzure,
                contentColor = Color.White,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            )
        ) {
            Icon(
                imageVector = if (isInTrip) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(if (isInTrip) R.string.btn_stop else R.string.btn_record),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(8.dp).background(status.color, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (isInTrip) status.text else "$gear · ${status.text}",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// ── Trip 1 / Trip 2 ──────────────────────────────────────────────────────────

/**
 * A journey's figures: its finished drives ([totals]) and the drive under way ([live], while it
 * runs), worked out as a finished trip's are ([tripFiguresOf]).
 */
internal fun journeyFigures(totals: JourneyRules.Totals?, live: TripFigures?): TripFigures {
    val distanceKm = (totals?.distanceKm ?: 0.0) + (live?.distanceKm ?: 0.0)
    val drivingMs = (totals?.drivingMs ?: 0L) + (live?.drivingMs ?: 0L)
    val energyKwh = (totals?.energyKwh ?: 0.0) + (live?.energyKwh ?: 0.0)
    return TripFigures(
        distanceKm = distanceKm,
        drivingMs = drivingMs,
        avgSpeedKmh = if (drivingMs > 10_000L) distanceKm / (drivingMs / 3_600_000.0) else null,
        energyKwh = energyKwh,
        consumptionKwhPer100km = if (distanceKm > 0.5) energyKwh / distanceKm * 100.0 else null,
    )
}

/**
 * Trip 1 or Trip 2's controls: Start / Stop, how it stops (changeable while it runs), and
 * where it stands. A round trip stopped on coming home can be resumed, in case that was an errand.
 * Once it has a finished drive, a Share button at the end exports it ([JourneyExportDialog]).
 */
@Composable
private fun JourneyControls(
    slot: Int,
    state: DashboardViewModel.JourneyState?,
    actions: JourneyActions,
    isInTrip: Boolean,
    unitSystem: UnitSystem,
    modifier: Modifier = Modifier,
) {
    val journey = state?.journey
    val running = journey?.isRunning == true
    // A running journey's own stop; otherwise the choice its next start takes.
    val choice = if (running) {
        JourneyRepository.Choice(journey!!.autoStopKind, journey.days)
    } else {
        state?.choice ?: JourneyRepository.Choice(JourneyAutoStop.ROUND_TRIP, JourneyRepository.DEFAULT_DAYS)
    }
    var showStopDialog by remember { mutableStateOf(false) }
    var showChoiceDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    val name = stringResource(R.string.essentials_trip_slot, slot)
    if (showExportDialog && journey != null) {
        val period = if (journey.isRunning) {
            stringResource(R.string.essentials_journey_since, rememberWhen(journey.startTime))
        } else {
            stringResource(
                R.string.essentials_journey_span,
                rememberWhen(journey.startTime),
                rememberWhen(journey.endTime ?: journey.startTime),
            )
        }
        JourneyExportDialog(
            slot = slot,
            name = name,
            period = period,
            driveUnderWay = running && isInTrip,
            unitSystem = unitSystem,
            loadExport = actions.loadExport,
            loadPoints = actions.loadReadings,
            onDismiss = { showExportDialog = false }
        )
    }
    if (showStopDialog) {
        StopJourneyDialog(
            name = name,
            onDismiss = { showStopDialog = false },
            onStop = { showStopDialog = false; actions.stop(slot) }
        )
    }
    if (showChoiceDialog) {
        AutoStopDialog(
            current = choice,
            onPick = { picked -> showChoiceDialog = false; actions.setChoice(slot, picked) },
            onDismiss = { showChoiceDialog = false }
        )
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        val pill = RoundedCornerShape(50)
        Button(
            onClick = { if (running) showStopDialog = true else actions.start(slot) },
            modifier = Modifier.fillMaxHeight(),
            shape = pill,
            contentPadding = PaddingValues(start = 14.dp, end = 18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (running) BydErrorRed else BydElectricAzure,
                contentColor = Color.White
            )
        ) {
            Icon(
                imageVector = if (running) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(if (running) R.string.btn_stop else R.string.essentials_journey_start),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
        AutoStopChip(choice = choice, onClick = { showChoiceDialog = true }, modifier = Modifier.fillMaxHeight())
        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(
                        if (running) RegenGreen else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        CircleShape
                    )
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = journeyStatus(journey),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (journey?.endKind == JourneyEnd.BACK_AT_START) {
                TextButton(onClick = { actions.resume(slot) }) {
                    Text(
                        text = stringResource(R.string.essentials_journey_resume),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = accentTextColor(BydElectricBlue)
                    )
                }
            }
        }
        if ((state?.totals?.drives ?: 0) > 0) {
            // A circle with the auto-stop chip's outline, so the row reads as one set of controls.
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(1f)
                    .clip(CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    .clickable { showExportDialog = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Share,
                    contentDescription = stringResource(R.string.essentials_journey_export, name),
                    tint = accentTextColor(BydElectricBlue),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/** Where a journey stands, beside its controls. */
@Composable
private fun journeyStatus(journey: JourneyEntity?): String {
    val context = LocalContext.current
    return when {
        journey == null -> stringResource(R.string.essentials_journey_hint)
        journey.isRunning -> {
            val stopAt = journey.stopAt
            if (journey.autoStopKind == JourneyAutoStop.MANUAL) {
                stringResource(R.string.essentials_journey_until_stopped)
            } else if (stopAt == null) {
                stringResource(R.string.essentials_journey_until_back)
            } else {
                // The last day, by name within a week and by date beyond: "Sunday", "Dec 12".
                val lastDayMs = stopAt - 1L
                val day = remember(lastDayMs) {
                    val withinWeek = lastDayMs - System.currentTimeMillis() < 6L * 24 * 3_600_000
                    val flags = if (withinWeek) DateUtils.FORMAT_SHOW_WEEKDAY
                    else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
                    DateUtils.formatDateTime(context, lastDayMs, flags)
                }
                stringResource(R.string.essentials_journey_until_end_of, day)
            }
        }
        else -> stringResource(
            when (journey.endKind) {
                JourneyEnd.BACK_AT_START -> R.string.essentials_journey_back_at_start
                JourneyEnd.TIME -> R.string.essentials_journey_finished
                JourneyEnd.MANUAL, null -> R.string.essentials_journey_stopped
            }
        )
    }
}

/** The name of a way of stopping: "Round trip", "Weekend", "3 days", "Manual". */
@Composable
private fun autoStopLabel(choice: JourneyRepository.Choice): String = when (choice.autoStop) {
    JourneyAutoStop.ROUND_TRIP -> stringResource(R.string.essentials_auto_stop_round_trip)
    JourneyAutoStop.WEEKEND -> stringResource(R.string.essentials_auto_stop_weekend)
    JourneyAutoStop.DAYS -> pluralStringResource(R.plurals.essentials_days, choice.days, choice.days)
    JourneyAutoStop.MANUAL -> stringResource(R.string.essentials_auto_stop_manual)
}

@Composable
private fun AutoStopChip(choice: JourneyRepository.Choice, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .clip(shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.Timer, contentDescription = null, tint = accentTextColor(BydElectricBlue), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = autoStopLabel(choice),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
        Icon(
            Icons.Filled.ArrowDropDown,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
    }
}

/**
 * How Trip 1 or Trip 2 stops: by itself on coming back where it started, at the end of the
 * weekend, or after a number of days set with a − / + stepper (no keyboard on the car's screen);
 * or only when the driver stops it.
 */
@Composable
private fun AutoStopDialog(
    current: JourneyRepository.Choice,
    onPick: (JourneyRepository.Choice) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by remember { mutableStateOf(current.autoStop) }
    var days by remember { mutableStateOf(current.days.coerceIn(1, JourneyRules.MAX_DAYS)) }
    val context = LocalContext.current
    val weekendEnd = remember {
        JourneyRepository.weekendLastDay().getDisplayName(java.time.format.TextStyle.FULL, context.resources.configuration.locales[0])
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        title = { Text(stringResource(R.string.essentials_auto_stop_title)) },
        text = {
            Column {
                AutoStopOption(
                    selected = selected == JourneyAutoStop.ROUND_TRIP,
                    title = stringResource(R.string.essentials_auto_stop_round_trip),
                    description = stringResource(R.string.essentials_auto_stop_round_trip_desc),
                    onSelect = { selected = JourneyAutoStop.ROUND_TRIP }
                )
                AutoStopOption(
                    selected = selected == JourneyAutoStop.WEEKEND,
                    title = stringResource(R.string.essentials_auto_stop_weekend),
                    description = stringResource(R.string.essentials_auto_stop_weekend_desc, weekendEnd),
                    onSelect = { selected = JourneyAutoStop.WEEKEND }
                )
                AutoStopOption(
                    selected = selected == JourneyAutoStop.DAYS,
                    title = stringResource(R.string.essentials_auto_stop_custom),
                    description = stringResource(R.string.essentials_auto_stop_custom_desc),
                    onSelect = { selected = JourneyAutoStop.DAYS }
                )
                // The stepper; using it picks Custom.
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 48.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalIconButton(
                        onClick = { days = (days - 1).coerceAtLeast(1); selected = JourneyAutoStop.DAYS },
                        enabled = days > 1
                    ) { Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.essentials_days_fewer)) }
                    Text(
                        text = pluralStringResource(R.plurals.essentials_days, days, days),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (selected == JourneyAutoStop.DAYS) 1f else 0.5f),
                        modifier = Modifier.widthIn(min = 96.dp).padding(horizontal = 12.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    FilledTonalIconButton(
                        onClick = { days = (days + 1).coerceAtMost(JourneyRules.MAX_DAYS); selected = JourneyAutoStop.DAYS },
                        enabled = days < JourneyRules.MAX_DAYS
                    ) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.essentials_days_more)) }
                }
                AutoStopOption(
                    selected = selected == JourneyAutoStop.MANUAL,
                    title = stringResource(R.string.essentials_auto_stop_manual),
                    description = stringResource(R.string.essentials_auto_stop_manual_desc),
                    onSelect = { selected = JourneyAutoStop.MANUAL }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(JourneyRepository.Choice(selected, days)) }) { Text(stringResource(R.string.done)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
private fun AutoStopOption(selected: Boolean, title: String, description: String, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Spacer(Modifier.width(8.dp))
        Column {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(text = description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StopJourneyDialog(name: String, onDismiss: () -> Unit, onStop: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        icon = { Icon(Icons.Filled.Stop, contentDescription = null, tint = BydErrorRed, modifier = Modifier.size(32.dp)) },
        title = { Text(stringResource(R.string.essentials_stop_journey_title, name), fontWeight = FontWeight.Bold) },
        text = { Text(stringResource(R.string.essentials_stop_journey_text), style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Button(onClick = onStop, colors = ButtonDefaults.buttonColors(containerColor = BydErrorRed)) {
                Text(stringResource(R.string.btn_stop))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

// ── The car ──────────────────────────────────────────────────────────────────

/**
 * The chosen car's picture, on the trip card's far side from the trip's figures ([figuresAtStart]:
 * the figures on the start side, the picture on the end): flush with the card's edges there (the card
 * rounds its corners) and fading into the card towards the figures, so the two read as one.
 * Setup can't finish without choosing a car, so there's always one; an id the catalog no longer has
 * leaves the space empty. Takes only the car, so the live updates don't redraw it. The car's name
 * sits in a corner with a ">", and a tap anywhere on the picture opens the car choice: the top bar
 * leaves the name out while the picture shows it (DashboardScreen).
 */
@Composable
private fun CarHero(
    carId: String?,
    carName: String?,
    figuresAtStart: Boolean,
    onPickCar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val imageRes = remember(carId) { CarImages.bodyFor(carId)?.let { CarImages.imageFor(it) } }
    // The card's own colour (EssentialsSurface), so the fade ends in it in every theme.
    val card = MaterialTheme.colorScheme.primaryContainer
    val density = LocalDensity.current
    val placement = remember(density, figuresAtStart) {
        with(density) { CarPicturePlacement(CAR_GAP.toPx(), CAR_EDGE_GAP.toPx(), figuresAtStart) }
    }
    if (imageRes != null) {
        val painter = painterResource(imageRes)
        Box(modifier = modifier.clickable(onClick = onPickCar)) {
            Image(
                painter = painter,
                contentDescription = null,
                contentScale = placement,
                alignment = placement,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val fade = easedFade(card)
                        val picture = painter.intrinsicSize
                        val (from, to) = placement.fadeSpan(picture, size, layoutDirection)
                        val side = Brush.horizontalGradient(*fade, startX = from, endX = to)
                        // A picture shorter than its space sits on the bottom edge: its top melts
                        // into the card over the upper part of the sky.
                        val pictureTop = size.height -
                            picture.height * placement.computeScaleFactor(picture, size).scaleY
                        val top = if (pictureTop >= 1f) {
                            Brush.verticalGradient(
                                *fade,
                                startY = pictureTop,
                                endY = pictureTop + (size.height - pictureTop) * 0.3f
                            )
                        } else null
                        onDrawBehind {
                            drawRect(side)
                            top?.let { drawRect(it) }
                        }
                    }
            )
            // The car's name, which the top bar leaves out beside the picture, and the ">" of the
            // car choice a tap opens. In the outer top corner, over the sky, clear of the car.
            if (carName != null) {
                Row(
                    modifier = Modifier
                        .align(if (figuresAtStart) Alignment.TopEnd else Alignment.TopStart)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f))
                        .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = carName.uppercase(),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1
                    )
                    OpensChevron(size = 18.dp)
                }
            }
        }
    }
}

/**
 * From [color] to clear along an S-curve (smoothstep): a straight fade's sudden start reads as an
 * edge of its own beside the solid card.
 */
private fun easedFade(color: Color): Array<Pair<Float, Color>> =
    Array(9) { i ->
        val t = i / 8f
        t to color.copy(alpha = color.alpha * (1f - t * t * (3f - 2f * t)))
    }

/** The least road between the trip's figures and the car's nose, so the car doesn't crowd them. */
private val CAR_GAP = 40.dp

/** The least room between the car's tail and the card's edge. */
private val CAR_EDGE_GAP = 12.dp

/** Where the car lies across every picture's width: its nose from about 8 %, its tail to about 88 %. */
internal const val CAR_FROM = 0.08f
internal const val CAR_TO = 0.88f

/**
 * Sizes and places a car picture in its space. The picture fills the space, cut where it overhangs,
 * unless the car would then come nearer the trip's figures than [figuresSide] or the card's edge than
 * [edgeSide]; it is then made just small enough for the car to fit between the two. The car is
 * centred between them, the picture cut on the card-edge side, and the picture rests on the bottom
 * edge, so one made smaller leaves sky to fade above it. The figures are on the start side
 * ([figuresAtStart]: the left, or the right in a right-to-left language) or, chosen in Settings, on
 * the end side. The car isn't mirrored, as its number plate would be, so with the figures on the
 * right it faces away from them, as it does in a right-to-left language.
 */
internal class CarPicturePlacement(
    private val figuresSide: Float,
    private val edgeSide: Float,
    private val figuresAtStart: Boolean = true,
) : ContentScale, Alignment {

    /** Whether the figures are on the left of the screen, which depends on the reading direction too. */
    private fun figuresLeft(layoutDirection: LayoutDirection): Boolean =
        (layoutDirection == LayoutDirection.Ltr) == figuresAtStart

    override fun computeScaleFactor(srcSize: Size, dstSize: Size): ScaleFactor {
        val fill = maxOf(dstSize.width / srcSize.width, dstSize.height / srcSize.height)
        val room = (dstSize.width - figuresSide - edgeSide).coerceAtLeast(1f)
        val carFits = room / (srcSize.width * (CAR_TO - CAR_FROM))
        val scale = minOf(fill, carFits)
        return ScaleFactor(scale, scale)
    }

    override fun align(size: IntSize, space: IntSize, layoutDirection: LayoutDirection): IntOffset {
        val figuresLeft = figuresLeft(layoutDirection)
        val pictureWidth = size.width.toFloat()
        val leftRoom = if (figuresLeft) figuresSide else edgeSide
        val rightRoom = if (figuresLeft) edgeSide else figuresSide
        val x = ((leftRoom + space.width - rightRoom) / 2f - pictureWidth * (CAR_FROM + CAR_TO) / 2f).let {
            // No strip of card at the card's edge; one on the figures' side is faded over (fadeSpan).
            if (figuresLeft) it.coerceAtLeast(space.width - pictureWidth) else it.coerceAtMost(0f)
        }
        return IntOffset(x.roundToInt(), space.height - size.height)
    }

    /**
     * Where the fade into the card runs, as x in the space: from the picture's edge on the figures'
     * side, where the card's colour is solid, to the car, which the fade never reaches. A picture
     * set in from the space's edge so shows no hard edge where it begins.
     */
    fun fadeSpan(srcSize: Size, dstSize: Size, layoutDirection: LayoutDirection): Pair<Float, Float> {
        val scale = computeScaleFactor(srcSize, dstSize).scaleX
        // As Image measures it: the scaled picture and the space, each rounded to whole px.
        val drawn = IntSize((srcSize.width * scale).roundToInt(), (srcSize.height * scale).roundToInt())
        val space = IntSize(dstSize.width.roundToInt(), dstSize.height.roundToInt())
        val left = align(drawn, space, layoutDirection).x.toFloat()
        return if (figuresLeft(layoutDirection)) {
            left.coerceAtLeast(0f) to left + drawn.width * CAR_FROM
        } else {
            (left + drawn.width).coerceAtMost(dstSize.width) to left + drawn.width * CAR_TO
        }
    }
}

// ── Cards ────────────────────────────────────────────────────────────────────

/**
 * One card of the row under the trip card. HV/12V and the motors are the CARDS layout's own (the
 * motors without their kW line, which the car's cluster shows), and so are the cards offered beside
 * the five (tyres, environment, driving, odometer, total discharge); the rest read the same sources
 * as the other layouts' cards.
 */
@Composable
private fun EssentialsCard(
    card: EssentialsCardId,
    telemetry: VehicleTelemetry,
    vehicleSnapshot: VehicleTelemetrySnapshot?,
    unitSystem: UnitSystem,
    tyreUnit: TyrePressureUnit,
    onShowBattery12vHistory: () -> Unit,
    onShowTyreDialog: () -> Unit,
    onShowLifetimeEnergy: () -> Unit,
    onShowElevation: () -> Unit,
    modifier: Modifier = Modifier,
    instantConsumptionKwhPer100km: Double? = null,
) {
    // Split screen's cards are one line without a subtitle, so a pair of readings shares the line;
    // the odd card out, spanning its row, has room for the subtitle beside the reading instead.
    val dense = LocalDashboardCardDense.current && !LocalDashboardCardWide.current
    // The Cards layout's own, for the cards Essentials offers beside its five.
    val statCard: @Composable (DashboardCardId) -> Unit = { id ->
        DashboardStatCard(
            id = id,
            telemetry = telemetry,
            vehicleSnapshot = vehicleSnapshot,
            tyreUnit = tyreUnit,
            onShowBattery12vHistory = onShowBattery12vHistory,
            onShowLifetimeEnergy = onShowLifetimeEnergy,
            onShowTyreDialog = onShowTyreDialog,
            modifier = modifier
        )
    }
    when (card) {
        EssentialsCardId.BATTERY_TEMP -> {
            val temps = batteryTemps(telemetry, vehicleSnapshot)
            val cellRange = if (temps.min != null && temps.max != null) {
                stringResource(R.string.essentials_cells_temp_range, "%.0f".format(temps.min), "%.0f".format(temps.max))
            } else null
            CardTile(
                title = stringResource(R.string.essentials_battery_temp),
                value = "${temps.avg?.let { formatCelsius(it) } ?: "—"} °C",
                subtitle = cellRange,
                icon = Icons.Filled.DeviceThermostat,
                color = BatteryBlue,
                modifier = modifier,
                // The gauge, and the cells' spread beside it.
                footer = {
                    BatteryTempGauge(
                        celsius = temps.avg,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { if (cellRange != null) contentDescription = cellRange }
                    )
                    if (temps.min != null && temps.max != null) {
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "%.0f – %.0f °C".format(temps.min, temps.max),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            )
        }

        EssentialsCardId.HV_12V -> statCard(DashboardCardId.HV_12V)

        EssentialsCardId.MOTORS -> DashboardStatCard(
            id = DashboardCardId.MOTORS,
            telemetry = telemetry,
            vehicleSnapshot = vehicleSnapshot,
            showMotorPower = false,
            modifier = modifier
        )

        EssentialsCardId.ALTITUDE_INCLINE -> {
            val altitude = formatAltitudeAboveSeaLevel(
                telemetry.locationAltitude, telemetry.locationLatitude, telemetry.locationLongitude, unitSystem
            )
            val slope = vehicleSnapshot?.roadSlopeDeg
            val slopeText = slope?.let { "%+.1f".format(it) }
            CardTile(
                title = stringResource(R.string.essentials_altitude_incline),
                value = if (dense && slopeText != null) "$altitude ${unitSystem.altitudeUnit} / $slopeText°"
                else "$altitude ${unitSystem.altitudeUnit}",
                subtitle = if (slopeText != null) stringResource(R.string.essentials_incline_value, slopeText)
                else stringResource(R.string.altitude_subtitle_sea_level),
                icon = Icons.Filled.Terrain,
                color = BydEcoTealDim,
                // The trip's elevation, from its start: Classic and Cards open it from Speed.
                onClick = onShowElevation,
                modifier = modifier
            )
        }

        // The other layouts' Power tile in its second view: the instant consumption, with the car's
        // state under it. A dash below walking pace, where the figure heads to infinity.
        EssentialsCardId.CONSUMPTION -> CardTile(
            title = stringResource(R.string.stat_consumption),
            value = "${formatInstantConsumption(instantConsumptionKwhPer100km, unitSystem)} ${unitSystem.consumptionUnit}",
            subtitle = powerStateSubtitle(telemetry, vehicleSnapshot),
            icon = Icons.Filled.Bolt,
            color = AccelerationOrange,
            modifier = modifier
        )

        EssentialsCardId.TYRES -> statCard(DashboardCardId.TYRES)
        EssentialsCardId.ENVIRONMENT -> statCard(DashboardCardId.ENVIRONMENT)
        EssentialsCardId.DRIVING -> statCard(DashboardCardId.DRIVING)
        EssentialsCardId.ODOMETER -> statCard(DashboardCardId.ODOMETER)
        EssentialsCardId.DISCHARGE -> statCard(DashboardCardId.DISCHARGE)
    }
}

/** The battery gauge's span, in °C: the coldest and hottest a pack is reported at in practice. */
internal const val GAUGE_MIN_C = -10.0
internal const val GAUGE_MAX_C = 60.0

/** Where [celsius] sits along the battery gauge, from 0 at [GAUGE_MIN_C] to 1 at [GAUGE_MAX_C]. */
internal fun batteryGaugeFraction(celsius: Double): Float =
    ((celsius - GAUGE_MIN_C) / (GAUGE_MAX_C - GAUGE_MIN_C)).toFloat().coerceIn(0f, 1f)

/**
 * The battery's temperature on a bar from cold to hot: blue where an LFP pack charges slowly (below
 * ~15 °C), green where it is happiest, orange and red as it heats past 40 °C. A dot marks [celsius];
 * none while the car reports no temperature.
 */
@Composable
private fun BatteryTempGauge(celsius: Double?, modifier: Modifier = Modifier) {
    val ring = MaterialTheme.colorScheme.primaryContainer
    val dot = MaterialTheme.colorScheme.onSurface
    val stops = remember {
        arrayOf(
            batteryGaugeFraction(-10.0) to BatteryBlue,
            batteryGaugeFraction(12.0) to BatteryBlue,
            batteryGaugeFraction(20.0) to RegenGreen,
            batteryGaugeFraction(35.0) to RegenGreen,
            batteryGaugeFraction(43.0) to AccelerationOrange,
            batteryGaugeFraction(52.0) to BydErrorRed,
        )
    }
    Canvas(modifier = modifier.height(16.dp)) {
        val barHeight = 6.dp.toPx()
        val radius = 6.dp.toPx()
        val y = size.height / 2
        // Inset by the dot's radius so the dot stays whole at either end.
        val left = radius
        val width = (size.width - radius * 2).coerceAtLeast(1f)
        drawRoundRect(
            brush = Brush.horizontalGradient(*stops, startX = left, endX = left + width),
            topLeft = Offset(left, y - barHeight / 2),
            size = Size(width, barHeight),
            cornerRadius = CornerRadius(barHeight / 2),
            alpha = if (celsius == null) 0.4f else 1f,
        )
        if (celsius != null) {
            val x = left + width * batteryGaugeFraction(celsius)
            drawCircle(ring, radius = radius + 2.dp.toPx(), center = Offset(x, y))
            drawCircle(dot, radius = radius, center = Offset(x, y))
        }
    }
}

// ── Shortcuts ────────────────────────────────────────────────────────────────

/** How the four shortcuts are set out. */
internal enum class ShortcutArrangement {
    /** Full width: one row. */
    ROW,
    /** A narrow window wide enough for one row: the tiles without their chevrons, and shorter lines. */
    ROW_COMPACT,
    /** A narrower window: two by two. */
    GRID,
}

@Composable
private fun ShortcutTiles(
    telemetry: VehicleTelemetry,
    vehicleSnapshot: VehicleTelemetrySnapshot?,
    charges: DashboardViewModel.ChargeSummary,
    distanceThisMonthKm: Double,
    unitSystem: UnitSystem,
    arrangement: ShortcutArrangement,
    onNavigateToBatteryDegradation: () -> Unit,
    onNavigateToCharging: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onOpenCharts: () -> Unit,
    onEditCards: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val soh = displaySohPercent(telemetry, vehicleSnapshot)
    val compact = arrangement == ShortcutArrangement.ROW_COMPACT
    // Charges and Trips read as a pair, energy in and distance driven, both this month. Where
    // "this month" doesn't fit beside the figure (split screen, longer languages) it is left out.
    val thisMonth = stringResource(R.string.essentials_tile_this_month)
    val tiles: List<@Composable (Modifier) -> Unit> = listOf(
        { m ->
            ShortcutTile(
                icon = Icons.Filled.MonitorHeart,
                color = RegenGreen,
                title = stringResource(R.string.nav_battery_health),
                value = soh?.let { "%.1f%%".format(it) } ?: "—",
                subtitle = null,
                progress = soh?.let { (it / 100.0).toFloat() },
                compact = compact,
                onClick = onNavigateToBatteryDegradation,
                modifier = m
            )
        },
        { m ->
            ShortcutTile(
                icon = Icons.Filled.EvStation,
                color = RegenGreen,
                title = stringResource(R.string.essentials_tile_charges),
                value = "%.0f kWh".format(charges.kwhAdded),
                subtitle = thisMonth,
                shortSubtitle = "",
                compact = compact,
                onClick = onNavigateToCharging,
                modifier = m
            )
        },
        { m ->
            ShortcutTile(
                icon = Icons.Filled.Route,
                color = BydElectricBlue,
                title = stringResource(R.string.essentials_tile_trips),
                value = "${unitSystem.convertDistance(distanceThisMonthKm).roundToInt()} ${unitSystem.distanceUnit}",
                subtitle = thisMonth,
                shortSubtitle = "",
                compact = compact,
                onClick = onNavigateToHistory,
                modifier = m
            )
        },
        { m ->
            // The consumption, distance and energy charts: "Stats & charts" promised more.
            ShortcutTile(
                icon = Icons.Filled.BarChart,
                color = BatteryBlue,
                title = stringResource(R.string.tab_charts),
                value = null,
                subtitle = stringResource(R.string.stat_consumption),
                compact = compact,
                onClick = onOpenCharts,
                modifier = m
            )
        },
    )
    // Edit, as in the mock-up: which cards the row shows, and in what order.
    val edit: @Composable (Modifier) -> Unit = { m ->
        ShortcutTile(
            icon = Icons.Filled.Edit,
            color = BydElectricBlue,
            title = stringResource(R.string.essentials_tile_edit),
            value = null,
            subtitle = stringResource(R.string.essentials_tile_edit_sub),
            onClick = onEditCards,
            modifier = m
        )
    }
    if (arrangement == ShortcutArrangement.GRID) {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (tiles + edit).chunked(2).forEach { pair ->
                Row(modifier = Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { it(Modifier.weight(1f).fillMaxHeight()) }
                }
            }
        }
    } else {
        Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
            tiles.forEach { it(Modifier.weight(1f).fillMaxHeight()) }
            if (compact) {
                // A quarter of split screen each leaves Edit room for its pencil only.
                EssentialsSurface(
                    modifier = Modifier.fillMaxHeight().aspectRatio(1f),
                    onClick = onEditCards
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.essentials_tile_edit_sub),
                            tint = accentTextColor(BydElectricBlue),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            } else {
                edit(Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

/**
 * A shortcut: icon, title, a figure and a line under it, and the chevron of a link. [compact] leaves
 * out the chevron and sets it smaller, for a quarter of split screen.
 */
@Composable
private fun ShortcutTile(
    icon: ImageVector,
    color: Color,
    title: String,
    value: String?,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    compact: Boolean = false,
    /** Shown in place of [subtitle] when that doesn't fit. */
    shortSubtitle: String? = null,
) {
    EssentialsSurface(modifier = modifier, accent = color, onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = if (compact) 8.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = accentTextColor(color),
                modifier = Modifier.size(if (compact) 20.dp else 30.dp)
            )
            Spacer(Modifier.width(if (compact) 6.dp else 12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(if (compact) 1.dp else 2.dp)
            ) {
                val lineStyle = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium
                // A quarter of split screen cuts names such as "Batteriezustand": a size smaller first.
                FitText(
                    text = title,
                    style = lineStyle,
                    smaller = if (compact) MaterialTheme.typography.labelMedium else lineStyle,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (value != null) {
                        Text(
                            text = value,
                            style = lineStyle,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        if (subtitle != null) Spacer(Modifier.width(if (compact) 6.dp else 8.dp))
                    }
                    if (subtitle != null) {
                        FitText(
                            text = subtitle,
                            style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                            smaller = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            shorter = shortSubtitle?.takeIf { it != subtitle },
                        )
                    }
                }
                if (progress != null) {
                    val track = MaterialTheme.colorScheme.outlineVariant
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (compact) 3.dp else 4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(track)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(progress.coerceIn(0f, 1f))
                                .background(color)
                        )
                    }
                }
            }
            if (!compact) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// ── Choosing the cards ───────────────────────────────────────────────────────

/** A card's name as its own title reads, for the Edit dialog. */
@Composable
private fun essentialsCardTitle(card: EssentialsCardId): String = when (card) {
    EssentialsCardId.BATTERY_TEMP -> stringResource(R.string.essentials_battery_temp)
    EssentialsCardId.HV_12V -> dashboardCardTitle(DashboardCardId.HV_12V)
    EssentialsCardId.MOTORS -> dashboardCardTitle(DashboardCardId.MOTORS)
    EssentialsCardId.ALTITUDE_INCLINE -> stringResource(R.string.essentials_altitude_incline)
    EssentialsCardId.TYRES -> dashboardCardTitle(DashboardCardId.TYRES)
    EssentialsCardId.ENVIRONMENT -> dashboardCardTitle(DashboardCardId.ENVIRONMENT)
    EssentialsCardId.CONSUMPTION -> stringResource(R.string.stat_consumption)
    EssentialsCardId.DRIVING -> dashboardCardTitle(DashboardCardId.DRIVING)
    EssentialsCardId.ODOMETER -> dashboardCardTitle(DashboardCardId.ODOMETER)
    EssentialsCardId.DISCHARGE -> dashboardCardTitle(DashboardCardId.DISCHARGE)
}

/**
 * Which cards the row shows, and in what order: up to [EssentialsCardId.MAX_SHOWN], ticked, moved
 * with ↑ and ↓ (no dragging on the car's screen while it moves). The shown ones come first, in
 * their order; the rest follow, and one past the full-width row's five says it shows in split
 * screen only. *Default* puts back the six it started with. (The floating trip card's switch is in
 * Settings → Preferences → Appearance, under the layout, while Essentials is the one in use.)
 */
@Composable
private fun EssentialsCardsDialog(
    current: List<EssentialsCardId>,
    onSave: (List<EssentialsCardId>) -> Unit,
    onDismiss: () -> Unit,
) {
    var shown by remember { mutableStateOf(current) }
    val rest = EssentialsCardId.entries.filter { it !in shown }
    val full = shown.size >= EssentialsCardId.MAX_SHOWN
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        title = { Text(stringResource(R.string.essentials_cards_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(R.string.essentials_cards_hint, EssentialsCardId.MAX_SHOWN),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                (shown + rest).forEach { card ->
                    val index = shown.indexOf(card)
                    val isShown = index >= 0
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = isShown,
                            enabled = isShown || !full,
                            onCheckedChange = { tick -> shown = if (tick) shown + card else shown - card }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = essentialsCardTitle(card),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isShown || !full) 1f else 0.5f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (index >= EssentialsCardId.MAX_IN_ROW) {
                                Text(
                                    text = stringResource(R.string.essentials_cards_split_only),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (isShown) {
                            IconButton(
                                onClick = { shown = shown.toMutableList().apply { add(index - 1, removeAt(index)) } },
                                enabled = index > 0
                            ) {
                                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = stringResource(R.string.essentials_move_up))
                            }
                            IconButton(
                                onClick = { shown = shown.toMutableList().apply { add(index + 1, removeAt(index)) } },
                                enabled = index < shown.size - 1
                            ) {
                                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.essentials_move_down))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(shown) }, enabled = shown.isNotEmpty()) {
                Text(stringResource(R.string.done))
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { shown = EssentialsCardId.DEFAULT_SHOWN }) {
                    Text(stringResource(R.string.essentials_cards_default))
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        }
    )
}

/**
 * One line of text in [style], or in [smaller] when it doesn't fit, then [shorter] (in [smaller]) when
 * that doesn't fit either, and cut short only if it still doesn't. Tried again only when the text
 * changes, as [ReadingText] does.
 */
@Composable
private fun FitText(
    text: String,
    style: androidx.compose.ui.text.TextStyle,
    smaller: androidx.compose.ui.text.TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    shorter: String? = null,
) {
    // 0: as given; 1: a size smaller; 2: the shorter text, a size smaller.
    var step by remember(text, shorter) { mutableStateOf(0) }
    Text(
        text = if (step == 2 && shorter != null) shorter else text,
        style = if (step == 0) style else smaller,
        fontWeight = fontWeight,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
        onTextLayout = {
            if (it.hasVisualOverflow) {
                step = when {
                    step == 0 && smaller != style -> 1
                    step < 2 && shorter != null -> 2
                    else -> step
                }
            }
        },
    )
}

/**
 * The container every Essentials block sits in: the Cards layout's ([CardTile]) — primary container,
 * 14 dp corners, a thin outline, in Neon an outline tinted by [accent].
 */
@Composable
private fun EssentialsSurface(
    modifier: Modifier = Modifier,
    accent: Color = BydElectricBlue,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val neon = MaterialTheme.isNeon
    val shape = RoundedCornerShape(14.dp)
    Card(
        modifier = modifier
            .border(
                width = if (neon) 1.5.dp else 1.dp,
                color = if (neon) accent.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant,
                shape = shape
            ),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        shape = shape
    ) {
        // The tap goes on the content, which the card already clips to its corners: a clip on the
        // card itself cut off its shadow, so the shortcuts looked flat beside the cards above them.
        if (onClick != null) {
            Box(modifier = Modifier.clickable(onClick = onClick)) { content() }
        } else {
            content()
        }
    }
}

// ── Formatting ───────────────────────────────────────────────────────────────

/** A finished trip's figures, the way the open trip's are worked out ([liveTripFigures]). */
internal fun tripFiguresOf(trip: TripEntity): TripFigures {
    val distanceKm = trip.distance ?: 0.0
    val drivingMs = trip.duration ?: 0L
    return TripFigures(
        distanceKm = distanceKm,
        drivingMs = drivingMs,
        avgSpeedKmh = if (drivingMs > 10_000L) distanceKm / (drivingMs / 3_600_000.0) else null,
        energyKwh = trip.energyConsumed ?: 0.0,
        consumptionKwhPer100km = trip.efficiency?.takeIf { distanceKm > 0.5 },
    )
}

/** "7h 42min", or "42min" under an hour — as the trip history writes a trip's duration. */
internal fun formatDrivingTime(ms: Long): String {
    val minutesTotal = ms.coerceAtLeast(0L) / 60_000L
    val hours = minutesTotal / 60
    val minutes = minutesTotal % 60
    return if (hours > 0) "${hours}h ${minutes}min" else "${minutes}min"
}

/** A distance in the display unit: one decimal under 100, whole above. */
internal fun formatTripDistance(distance: Double): String =
    if (abs(distance) < 100.0) "%.1f".format(distance) else "%.0f".format(distance)

/** 37 or 37.5: the BMS reports whole degrees, so the average of two is a whole or a half. */
private fun formatCelsius(celsius: Double): String =
    if (abs(celsius - celsius.roundToInt()) < 0.05) celsius.roundToInt().toString() else "%.1f".format(celsius)
