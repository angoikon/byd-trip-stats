package com.byd.tripstats.ui.screens.dashboard

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.byd.tripstats.R
import com.byd.tripstats.data.preferences.convertDistance
import com.byd.tripstats.ui.components.OpensChevron
import com.byd.tripstats.data.config.Drivetrain
import com.byd.tripstats.data.model.VehicleTelemetry
import com.byd.tripstats.data.preferences.DashboardCardId
import com.byd.tripstats.data.preferences.PreferencesManager
import com.byd.tripstats.data.preferences.distanceUnit
import com.byd.tripstats.sdk.DiLink5Platform
import com.byd.tripstats.sdk.VehicleTelemetrySnapshot
import com.byd.tripstats.ui.components.energyModeLabel
import com.byd.tripstats.ui.theme.AccelerationOrange
import com.byd.tripstats.ui.theme.BatteryBlue
import com.byd.tripstats.ui.theme.BydEcoTealDim
import com.byd.tripstats.ui.theme.BydElectricBlue
import com.byd.tripstats.ui.theme.BydErrorRed
import com.byd.tripstats.ui.theme.RegenGreen
import com.byd.tripstats.ui.theme.isNeon

/**
 * When true, card value text is rendered smaller so it fits the narrow tiles of the
 * split (chart-visible) layout. Provided by the split grids; defaults to full-size.
 */
val LocalDashboardCardCompact = compositionLocalOf { false }

/**
 * When true, cards render a dense two-line form (icon + title, then value; no subtitle)
 * so a whole grid fits the height without scrolling. Provided by the split-screen reflow.
 */
val LocalDashboardCardDense = compositionLocalOf { false }

/**
 * With [LocalDashboardCardDense]: a card alone on its row of the split-screen grid, the odd one out,
 * which spans the row. With the room it gets back the line under its reading (*Ambient: 8 °C*,
 * *Cells: …*), beside the reading, and its full title. Only where the row is at least
 * [WIDE_CARD_MIN_WIDTH] wide: a phone held upright spans the card without them.
 */
val LocalDashboardCardWide = compositionLocalOf { false }

/** The narrowest row where a spanning card ([LocalDashboardCardWide]) has room for its second line. */
internal val WIDE_CARD_MIN_WIDTH = 480.dp

/** Localised title for a card id — used by the edit sheet where no telemetry is drawn. */
@Composable
fun dashboardCardTitle(id: DashboardCardId): String = when (id) {
    DashboardCardId.BATTERY     -> stringResource(R.string.stat_battery)
    DashboardCardId.ENVIRONMENT -> stringResource(R.string.stat_environment)
    DashboardCardId.HV_12V      -> stringResource(R.string.stat_hv_12v)
    DashboardCardId.MOTORS      -> stringResource(R.string.stat_front_rear_motors)
    DashboardCardId.DRIVING     -> stringResource(R.string.stat_driving_dynamics)
    DashboardCardId.TYRES       -> stringResource(R.string.stat_tyres)
    DashboardCardId.ODOMETER    -> stringResource(R.string.stat_odometer)
    DashboardCardId.DISCHARGE   -> stringResource(R.string.stat_total_discharge)
}

/**
 * Renders a customisable middle-section card for the CARDS layout, matching the
 * redesign: icon + title on the top row, the value below, and the subtitle pinned
 * to the bottom (a four-row column). The tyre card keeps its bespoke 2×2 layout.
 */
@Composable
fun DashboardStatCard(
    id: DashboardCardId,
    telemetry: VehicleTelemetry,
    vehicleSnapshot: VehicleTelemetrySnapshot?,
    modifier: Modifier = Modifier,
    tyreUnit: TyrePressureUnit = TyrePressureUnit.BAR,
    interactive: Boolean = true,
    onNavigateToBatteryDegradation: () -> Unit = {},
    onShowBattery12vHistory: () -> Unit = {},
    onShowLifetimeEnergy: () -> Unit = {},
    onShowTyreDialog: () -> Unit = {},
    /** The motor card's kW line. Essentials leaves it out: the car's own cluster shows the power. */
    showMotorPower: Boolean = true,
) {
    // In edit mode the tile is dragged/toggled, so its own tap targets are disabled.
    val batteryClick = onNavigateToBatteryDegradation.takeIf { interactive }
    val hvClick = onShowBattery12vHistory.takeIf { interactive }
    val dischargeClick = onShowLifetimeEnergy.takeIf { interactive }
    val tyreClick = if (interactive) onShowTyreDialog else {{}}
    val context = LocalContext.current
    val prefs = remember { PreferencesManager(context.applicationContext) }
    val selectedCar by prefs.selectedCarConfig.collectAsState(initial = null)
    val unitSystem by prefs.unitSystem.collectAsState(initial = prefs.getCachedUnitSystem())
    val distanceUnit = unitSystem.distanceUnit

    when (id) {
        DashboardCardId.BATTERY -> {
            val sohDisplay: String = run {
                val statSoh = vehicleSnapshot?.statisticBatterySoh ?: telemetry.statisticBatterySoh
                val pct = when {
                    statSoh != null && statSoh in 50.0..110.0 -> String.format("%.1f%%", statSoh)
                    telemetry.soh in 1..110 -> String.format("%.1f%%", telemetry.soh.toDouble())
                    else -> "—"
                }
                val src = when {
                    statSoh != null && statSoh in 50.0..110.0 -> "stat"
                    !telemetry.sohEstimated && telemetry.soh in 1..110 -> "BMS"
                    telemetry.soh in 1..110 -> "~est"
                    else -> ""
                }
                if (pct == "—") stringResource(R.string.soh_value, "—")
                else stringResource(R.string.soh_value, "$pct${if (src.isNotEmpty()) " ($src)" else ""}")
            }
            val batteryTempSubtitle: String? = batteryTemps(telemetry, vehicleSnapshot).avg
                ?.let { stringResource(R.string.battery_temp_value, it.toInt()) }
            CardTile(
                title = stringResource(R.string.stat_battery),
                value = sohDisplay,
                subtitle = batteryTempSubtitle,
                icon = Icons.Filled.BatteryChargingFull,
                color = BatteryBlue,
                modifier = modifier,
                onClick = batteryClick
            )
        }

        DashboardCardId.ENVIRONMENT -> {
            val (value, subtitle) = environmentReading(telemetry, vehicleSnapshot)
            CardTile(
                title = stringResource(R.string.stat_environment),
                value = value,
                subtitle = subtitle,
                icon = Icons.Filled.Public,
                color = RegenGreen,
                modifier = modifier
            )
        }

        DashboardCardId.HV_12V -> CardTile(
            title = stringResource(R.string.stat_hv_12v),
            value = run {
                val cellMin = vehicleSnapshot?.statisticCellVoltageMin
                    ?: telemetry.statisticCellVoltageMin
                    ?: telemetry.batteryCellVoltageMin.takeIf { it > 0.0 }
                val cellMax = vehicleSnapshot?.statisticCellVoltageMax
                    ?: telemetry.statisticCellVoltageMax
                    ?: telemetry.batteryCellVoltageMax.takeIf { it > 0.0 }
                val cellV = cellMin ?: cellMax
                val cells = selectedCar?.cellCount ?: 0
                val packVoltage = vehicleSnapshot?.batteryTotalVoltage?.takeIf { it > 0 }
                    ?: telemetry.batteryTotalVoltage.takeIf { it > 0 }
                val hvVolts: Int? = when {
                    packVoltage != null -> packVoltage
                    cellV != null && cells > 0 -> (cellV * cells).toInt()
                    else -> null
                }
                val hvStr = if (hvVolts != null) "$hvVolts V" else "— V"
                val v12Str = if (telemetry.battery12vVoltage > 0.0) String.format("%.2f", telemetry.battery12vVoltage) + " V" else "— V"
                stringResource(R.string.hv_12v_pair, hvStr, v12Str)
            },
            subtitle = run {
                val cellMin = vehicleSnapshot?.statisticCellVoltageMin
                    ?: telemetry.statisticCellVoltageMin
                    ?: telemetry.batteryCellVoltageMin.takeIf { it > 0.0 }
                val cellMax = vehicleSnapshot?.statisticCellVoltageMax
                    ?: telemetry.statisticCellVoltageMax
                    ?: telemetry.batteryCellVoltageMax.takeIf { it > 0.0 }
                when {
                    cellMin != null && cellMax != null ->
                        stringResource(R.string.cells_range, String.format("%.3f", cellMin), String.format("%.3f", cellMax))
                    cellMin != null ->
                        stringResource(R.string.cells_min_only, String.format("%.3f", cellMin))
                    cellMax != null ->
                        stringResource(R.string.cells_min_only, String.format("%.3f", cellMax))
                    // DiLink-5 has no cell-voltage source, so "awaiting" would wait forever.
                    DiLink5Platform.isDiLink5 -> stringResource(R.string.cells_unavailable_di5)
                    else -> stringResource(R.string.cells_awaiting)
                }
            },
            icon = Icons.Filled.Bolt,
            color = BydEcoTealDim,
            modifier = modifier,
            onClick = hvClick
        )

        DashboardCardId.MOTORS -> {
            val liveFrontRpm = vehicleSnapshot?.engineSpeedFront ?: telemetry.engineSpeedFront
            val liveRearRpm = vehicleSnapshot?.engineSpeedRear ?: telemetry.engineSpeedRear
            val liveMotorSpeedKmh = vehicleSnapshot?.directSpeedKmh?.takeIf { it > 0.1 } ?: telemetry.speed
            val liveEnginePower = vehicleSnapshot?.enginePower ?: telemetry.enginePower
            val isStopped = liveMotorSpeedKmh < 0.5
            val frontMotorRpm = if (isStopped) null else liveFrontRpm.takeIf { it >= 10 }
            val rearMotorRpm = if (isStopped) null else liveRearRpm.takeIf { it >= 10 }
            val kwLine = "$liveEnginePower kW".takeIf { showMotorPower }

            when (selectedCar?.drivetrain) {
                Drivetrain.FWD -> CardTile(
                    title = stringResource(R.string.stat_front_motor),
                    value = frontMotorRpm?.let { "$it RPM" } ?: "0 RPM",
                    subtitle = kwLine,
                    iconRes = R.drawable.ic_motor_axle,
                    color = BydElectricBlue,
                    modifier = modifier
                )
                Drivetrain.RWD -> CardTile(
                    title = stringResource(R.string.stat_rear_motor),
                    value = rearMotorRpm?.let { "$it RPM" } ?: "0 RPM",
                    subtitle = kwLine,
                    iconRes = R.drawable.ic_motor_axle,
                    color = BydElectricBlue,
                    modifier = modifier
                )
                else -> {
                    val drivetrainLabel = when (telemetry.drivetrainState) {
                        1, 4 -> "AWD"
                        2, 5 -> "FWD"
                        3, 6, 19 -> "RWD"
                        else -> when (selectedCar?.drivetrain) {
                            Drivetrain.AWD -> "AWD"
                            Drivetrain.FWD -> "FWD"
                            Drivetrain.RWD -> "RWD"
                            else -> null
                        }
                    }
                    CardTile(
                        title = stringResource(R.string.stat_front_rear_motors),
                        value = "${frontMotorRpm ?: "0"} / ${rearMotorRpm ?: "0"} RPM",
                        subtitle = listOfNotNull(drivetrainLabel, kwLine).joinToString(" · ").ifEmpty { null },
                        iconRes = R.drawable.ic_motor_axle,
                        color = BydElectricBlue,
                        modifier = modifier
                    )
                }
            }
        }

        DashboardCardId.DRIVING -> CardTile(
            // Split screen puts the title and the modes on one line, where the full name was cut.
            title = stringResource(
                if (LocalDashboardCardDense.current && !LocalDashboardCardWide.current) R.string.stat_driving_dynamics_short
                else R.string.stat_driving_dynamics
            ),
            value = run {
                listOfNotNull(
                    // PHEV powertrain source — see the matching Classic-layout card in
                    // VehicleStats.kt. Gated on the car being a PHEV: a BEV Seal reports
                    // energyMode 1 (=EV), so energyMode != 0 alone is NOT enough.
                    energyModeLabel(telemetry.energyMode)
                        .takeIf { selectedCar?.isPhev == true && telemetry.energyMode != 0 },
                    telemetry.regenModeName.takeIf { telemetry.regenMode != 0 },
                    telemetry.driveModeName.takeIf { telemetry.driveMode != 0 },
                ).joinToString(" / ").ifEmpty { "—" }
            },
            subtitle = run {
                val slope = vehicleSnapshot?.roadSlopeDeg
                val needsInit = telemetry.isCarOn && telemetry.driveMode == 0
                when {
                    needsInit -> stringResource(R.string.change_drive_mode_hint)
                    slope != null -> stringResource(R.string.slope_value, String.format("%.1f", slope))
                    else -> null
                }
            },
            icon = Icons.Filled.DirectionsCar,
            color = BydElectricBlue,
            modifier = modifier
        )

        DashboardCardId.TYRES -> TyreCardTile(
            telemetry = telemetry,
            tyreUnit = tyreUnit,
            modifier = modifier,
            onClick = tyreClick
        )

        DashboardCardId.ODOMETER -> CardTile(
            title = stringResource(R.string.stat_odometer),
            value = "${String.format("%.1f", unitSystem.convertDistance(telemetry.odometer))} $distanceUnit",
            subtitle = stringResource(R.string.odometer_subtitle_lifetime),
            icon = Icons.Filled.Speed,
            color = MaterialTheme.colorScheme.primary,
            modifier = modifier
        )

        DashboardCardId.DISCHARGE -> CardTile(
            title = stringResource(R.string.stat_total_discharge),
            value = "${String.format("%.1f", telemetry.totalDischarge)} kWh",
            subtitle = run {
                val phm = telemetry.totalElecConPHM ?: return@run stringResource(R.string.discharge_subtitle_lifetime)
                val mileage = vehicleSnapshot?.statisticTotalMileageValue?.toDouble()
                    ?: vehicleSnapshot?.statisticTotalMileageDecimal
                    ?: telemetry.odometer
                if (mileage > 0) "Drivetrain: ${String.format("%.1f", phm * mileage / 100.0)} kWh"
                else stringResource(R.string.discharge_subtitle_lifetime)
            },
            icon = Icons.Filled.ElectricalServices,
            color = AccelerationOrange,
            modifier = modifier,
            onClick = dischargeClick
        )
    }
}

/** The battery's cell temperatures in °C, each null when the car doesn't report it. */
internal data class BatteryTemps(val min: Double?, val max: Double?, val avg: Double?)

/**
 * The cell temperatures as the Battery card reads them: the BMS min/max, else the statistic
 * device's; the average is their midpoint while they are a plausible pair (≤ 25 °C apart), else the
 * statistic average, and only within −40…120 °C.
 */
internal fun batteryTemps(telemetry: VehicleTelemetry, vehicleSnapshot: VehicleTelemetrySnapshot?): BatteryTemps {
    val cellMin = telemetry.batteryCellTempMin.toDouble().takeIf { it > 0.0 }
        ?: vehicleSnapshot?.statisticCellTempMin
    val cellMax = telemetry.batteryCellTempMax.toDouble().takeIf { it > 0.0 }
        ?: vehicleSnapshot?.statisticCellTempMax
    val pair = cellMin != null && cellMax != null && cellMax >= cellMin && (cellMax - cellMin) <= 25
    val avg = if (pair) (cellMin!! + cellMax!!) / 2.0 else vehicleSnapshot?.statisticCellTempAvg
    return BatteryTemps(
        min = cellMin.takeIf { pair },
        max = cellMax.takeIf { pair },
        avg = avg?.takeIf { it.isFinite() && it in -40.0..120.0 },
    )
}

/**
 * The particulates (PM2.5) inside and outside, the figures of *PM2.5: 7 / 19 µg/m³*, in the order a
 * pair reads elsewhere (HV / 12V); "—" for a side not read yet. Null with neither: cars without the
 * sensors never get one.
 */
internal fun pm25Figures(inside: Int?, outside: Int?): Pair<String, String>? =
    if (inside == null && outside == null) null
    else (inside?.toString() ?: "—") to (outside?.toString() ?: "—")

/**
 * The Environment card's reading and the line under it, in every layout: the particulates, with the
 * outside temperature under them, as the car's cluster already shows that. Split screen's one line
 * keeps the particulates. A car with no particulate reading leads with the temperature instead.
 */
@Composable
internal fun environmentReading(
    telemetry: VehicleTelemetry,
    vehicleSnapshot: VehicleTelemetrySnapshot?,
): Pair<String, String?> {
    val ambient = stringResource(
        R.string.ambient_temp_value,
        vehicleSnapshot?.instrumentOutCarTemperature ?: telemetry.instrumentOutCarTemperature ?: "—"
    )
    val pm25 = pm25Figures(vehicleSnapshot?.pm25InCar, vehicleSnapshot?.pm25OutCar)
        ?.let { (inside, outside) -> stringResource(R.string.pm25_value, inside, outside) }
    return if (pm25 != null) pm25 to ambient else ambient to null
}

/**
 * The battery's state of health in %, as the Battery card reads it: the statistic device's figure
 * within 50–110 %, else the BMS figure (or its estimate) within 1–110 %. Null with neither.
 */
internal fun displaySohPercent(telemetry: VehicleTelemetry, vehicleSnapshot: VehicleTelemetrySnapshot?): Double? {
    val statSoh = vehicleSnapshot?.statisticBatterySoh ?: telemetry.statisticBatterySoh
    return when {
        statSoh != null && statSoh in 50.0..110.0 -> statSoh
        telemetry.soh in 1..110 -> telemetry.soh.toDouble()
        else -> null
    }
}

/**
 * A four-row tile: (1) icon + title, (2) value, (3) flexible gap, (4) subtitle at
 * the far bottom. Fills the height it is given so the subtitle stays pinned down.
 * The CARDS layout's cards and the Essentials layout's both use it.
 */
@Composable
internal fun CardTile(
    title: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconRes: Int? = null,
    onClick: (() -> Unit)? = null,
    /** The bottom line in place of [subtitle] (the Essentials battery card's gauge); not in split screen. */
    footer: (@Composable RowScope.() -> Unit)? = null,
) {
    // In Neon, give the card an accent-tinted edge so it reads as a surface on black.
    val neon = MaterialTheme.isNeon
    // The icon and the title in the card's colour, as on Classic's cards (StackedCardHeader).
    val accent = accentTextColor(color)
    Card(
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = if (neon) 1.5.dp else 1.dp,
                color = if (neon) color.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(14.dp)
            )
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        shape = RoundedCornerShape(14.dp)
    ) {
        val dense = LocalDashboardCardDense.current
        // The reading as Classic's cards set it (ReadingText): figures larger and semibold in the
        // theme's main text colour (white on the dark themes, navy on the light one), units and
        // labels smaller and grey. The light theme had the whole reading at 80 % navy, medium
        // weight, number and unit alike, and at 18 sp beside a 16 sp subtitle it barely stood out.
        if (dense) {
            // Split-screen: one line — icon + title on the left, value pushed to the end.
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    icon != null -> Icon(icon, null, tint = accent, modifier = Modifier.size(18.dp))
                    iconRes != null -> Icon(painterResource(id = iconRes), null, tint = accent, modifier = Modifier.size(18.dp))
                }
                if (icon != null || iconRes != null) Spacer(Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                // The odd card out spans its row, and shows its second line before the reading, which
                // stays at the end, under the readings of the cards above.
                if (LocalDashboardCardWide.current && !subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 200.dp)
                    )
                    Spacer(Modifier.width(16.dp))
                }
                // Figures 18 sp, units 13 sp.
                ReadingText(value, LocalTextStyle.current, unitScale = 0.8f, figureScale = 1.15f, fontSize = 16.sp)
                if (onClick != null) OpensChevron(Modifier.padding(start = 4.dp), size = 18.dp)
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(14.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    when {
                        icon != null -> Icon(imageVector = icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                        iconRes != null -> Icon(painter = painterResource(id = iconRes), contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                    }
                    if (icon != null || iconRes != null) Spacer(Modifier.width(8.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = onClick != null)
                    )
                    // A card that opens a page or a dialog says so, as the Essentials shortcuts do.
                    if (onClick != null) OpensChevron()
                }
                Spacer(Modifier.height(8.dp))
                // On the car (compact): figures 22.5 sp, units 12.6 sp.
                ReadingText(
                    value,
                    MaterialTheme.typography.headlineSmall,
                    unitScale = 0.7f,
                    figureScale = 1.25f,
                    fontSize = if (LocalDashboardCardCompact.current) 18.sp else TextUnit.Unspecified
                )
                Spacer(Modifier.weight(1f))
                if (footer != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        content = footer
                    )
                } else {
                    Text(
                        text = subtitle ?: "",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Tyre tile shaped like [CardTile] for visual uniformity: icon + title on top, the
 * 2×2 pressure/temperature grid filling the middle, and a subtitle pinned to the bottom.
 */
@Composable
private fun TyreCardTile(
    telemetry: VehicleTelemetry,
    tyreUnit: TyrePressureUnit,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    val context = LocalContext.current
    val prefs = remember { PreferencesManager(context.applicationContext) }
    val selectedCar by prefs.selectedCarConfig.collectAsState(initial = null)
    val frontBar = selectedCar?.frontTyrePressureBar
    val rearBar = selectedCar?.rearTyrePressureBar
    val denseFont = LocalDashboardCardCompact.current
    val denseLayout = LocalDashboardCardDense.current
    val neon = MaterialTheme.isNeon
    val accent = accentTextColor(BydElectricBlue)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = if (neon) 1.5.dp else 1.dp,
                color = if (neon) BydElectricBlue.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable { onClick() },
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        shape = RoundedCornerShape(14.dp)
    ) {
        if (denseLayout) {
            // Split-screen: one line — icon + title, then the four pressures (FL FR RL RR).
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.TireRepair, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.stat_tyres),
                    style = MaterialTheme.typography.titleSmall,
                    color = accent,
                    maxLines = 1
                )
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TyreMini(telemetry.tyrePressureLF, tyreUnit, frontBar)
                    TyreMini(telemetry.tyrePressureRF, tyreUnit, frontBar)
                    TyreMini(telemetry.tyrePressureLR, tyreUnit, rearBar)
                    TyreMini(telemetry.tyrePressureRR, tyreUnit, rearBar)
                }
                OpensChevron(Modifier.padding(start = 4.dp), size = 18.dp)
            }
        } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp)
        ) {
            // Row 1 — icon + title, and the ">" of the tyre dialog it opens
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.TireRepair,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.stat_tyres),
                    style = MaterialTheme.typography.titleSmall,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                OpensChevron()
            }
            Spacer(Modifier.height(4.dp))
            // Rows 2–3 — the 2×2 grid; weighted rows so both always fit the card height
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TyreCell("FL", telemetry.tyreTempLF.takeIf { it > 0 }, telemetry.tyrePressureLF, tyreUnit, frontBar, modifier = Modifier.weight(1f).fillMaxHeight(), large = true, compact = denseFont)
                    TyreCell("FR", telemetry.tyreTempRF.takeIf { it > 0 }, telemetry.tyrePressureRF, tyreUnit, frontBar, modifier = Modifier.weight(1f).fillMaxHeight(), large = true, compact = denseFont)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TyreCell("RL", telemetry.tyreTempLR.takeIf { it > 0 }, telemetry.tyrePressureLR, tyreUnit, rearBar, modifier = Modifier.weight(1f).fillMaxHeight(), large = true, compact = denseFont)
                    TyreCell("RR", telemetry.tyreTempRR.takeIf { it > 0 }, telemetry.tyrePressureRR, tyreUnit, rearBar, modifier = Modifier.weight(1f).fillMaxHeight(), large = true, compact = denseFont)
                }
            }
            Spacer(Modifier.height(4.dp))
            // Row 4 — subtitle
            Text(
                text = stringResource(R.string.tyre_subtitle_pressure, tyreUnit.label()),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        }
    }
}

@Composable
private fun TyreMini(pressurePsi: Double, unit: TyrePressureUnit, recommendedBar: Double?) {
    val status = recommendedBar?.let { tyrePressureStatus(pressurePsi, it) }
    // Darkened on the light theme, where the plain status colours are too faint to read.
    val col = when (status) {
        TyrePressureStatus.LOW -> accentTextColor(AccelerationOrange)
        TyrePressureStatus.HIGH -> accentTextColor(BydErrorRed)
        TyrePressureStatus.NORMAL -> accentTextColor(RegenGreen)
        else -> MaterialTheme.colorScheme.onSurface
    }
    Text(unit.formatValue(pressurePsi), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = col, maxLines = 1)
}
