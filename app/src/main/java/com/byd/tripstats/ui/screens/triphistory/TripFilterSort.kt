package com.byd.tripstats.ui.screens.triphistory

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.byd.tripstats.data.local.entity.TagEntity
import com.byd.tripstats.data.preferences.UnitSystem
import com.byd.tripstats.data.preferences.consumptionUnit
import com.byd.tripstats.data.preferences.convertDistance
import com.byd.tripstats.data.preferences.convertEfficiency
import com.byd.tripstats.data.preferences.distanceUnit
import com.byd.tripstats.data.preferences.speedUnit
import androidx.compose.ui.res.stringResource
import com.byd.tripstats.R
import com.byd.tripstats.ui.components.TagChip
import com.byd.tripstats.ui.viewmodel.DashboardViewModel.TripFilterState
import com.byd.tripstats.ui.viewmodel.DashboardViewModel.TripSortField
import com.byd.tripstats.ui.viewmodel.DashboardViewModel.TripSortOrder

@Composable
internal fun SortSheetContent(
    currentField: TripSortField,
    currentOrder: TripSortOrder,
    onFieldSelected: (TripSortField) -> Unit,
    onOrderToggle: () -> Unit,
    onDismiss: () -> Unit
) {
    val fields = listOf(
        TripSortField.DATE        to stringResource(R.string.sort_date),
        TripSortField.DISTANCE    to stringResource(R.string.sort_distance),
        TripSortField.DURATION    to stringResource(R.string.sort_duration),
        TripSortField.CONSUMPTION to stringResource(R.string.sort_avg_consumption),
        TripSortField.REGEN_EFF   to stringResource(R.string.sort_regen_eff),
        TripSortField.MAX_SPEED   to stringResource(R.string.sort_max_speed)
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp)
            .padding(bottom = 32.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.sort_by), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            FilledTonalButton(onClick = onOrderToggle) {
                Icon(
                    imageVector = if (currentOrder == TripSortOrder.DESC)
                        Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(if (currentOrder == TripSortOrder.DESC) stringResource(R.string.sort_descending) else stringResource(R.string.sort_ascending))
            }
        }

        Spacer(Modifier.height(16.dp))

        fields.forEach { (field, label) ->
            val selected = field == currentField
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(
                        if (selected) MaterialTheme.colorScheme.primaryContainer
                        else Color.Transparent
                    )
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = selected,
                    onClick = { onFieldSelected(field); onDismiss() }
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
internal fun FilterSheetContent(
    current: TripFilterState,
    unitSystem: UnitSystem = UnitSystem.METRIC,
    allTags: List<TagEntity> = emptyList(),
    onApply: (TripFilterState) -> Unit,
    onClear: () -> Unit
) {
    var selectedTagIds by remember { mutableStateOf(current.tagIds) }
    // The filter is kept in km, km/h and kWh/100km like the trips; the fields are in the driver's unit.
    val distanceFactor = unitSystem.convertDistance(1.0)
    val consumptionFactor = unitSystem.convertEfficiency(1.0)
    var distMin    by remember { mutableStateOf(filterText(current.distanceMin, distanceFactor)) }
    var distMax    by remember { mutableStateOf(filterText(current.distanceMax, distanceFactor)) }
    var durMin     by remember { mutableStateOf(current.durationMin?.toString()    ?: "") }
    var durMax     by remember { mutableStateOf(current.durationMax?.toString()    ?: "") }
    var consMin    by remember { mutableStateOf(filterText(current.consumptionMin, consumptionFactor)) }
    var consMax    by remember { mutableStateOf(filterText(current.consumptionMax, consumptionFactor)) }
    var regenMin   by remember { mutableStateOf(current.regenEffMin?.toString()    ?: "") }
    var regenMax   by remember { mutableStateOf(current.regenEffMax?.toString()    ?: "") }
    var speedMin   by remember { mutableStateOf(filterText(current.maxSpeedMin, distanceFactor)) }
    var speedMax   by remember { mutableStateOf(filterText(current.maxSpeedMax, distanceFactor)) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 24.dp)
            .padding(bottom = 32.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(stringResource(R.string.filter_trips_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

        FilterRangeRow(stringResource(R.string.filter_distance, unitSystem.distanceUnit), distMin, distMax) { a, b -> distMin = a; distMax = b }
        FilterRangeRow(stringResource(R.string.filter_duration),                    durMin,  durMax)  { a, b -> durMin  = a; durMax  = b }
        FilterRangeRow(stringResource(R.string.filter_consumption, unitSystem.consumptionUnit), consMin, consMax) { a, b -> consMin = a; consMax = b }
        FilterRangeRow(stringResource(R.string.filter_regen_eff),              regenMin, regenMax) { a, b -> regenMin = a; regenMax = b }
        FilterRangeRow(stringResource(R.string.filter_max_speed, unitSystem.speedUnit), speedMin, speedMax) { a, b -> speedMin = a; speedMax = b }

        if (allTags.isNotEmpty()) {
            Text(stringResource(R.string.tags_label), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                allTags.forEach { tag ->
                    TagChip(
                        tag = tag,
                        selected = tag.id in selectedTagIds,
                        onClick = {
                            selectedTagIds = if (tag.id in selectedTagIds)
                                selectedTagIds - tag.id else selectedTagIds + tag.id
                        }
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(onClick = onClear, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.clear_all)) }
            Button(
                onClick = {
                    onApply(TripFilterState(
                        distanceMin    = filterValue(distMin, current.distanceMin, distanceFactor),
                        distanceMax    = filterValue(distMax, current.distanceMax, distanceFactor),
                        durationMin    = durMin.toFloatOrNull(),
                        durationMax    = durMax.toFloatOrNull(),
                        consumptionMin = filterValue(consMin, current.consumptionMin, consumptionFactor),
                        consumptionMax = filterValue(consMax, current.consumptionMax, consumptionFactor),
                        regenEffMin    = regenMin.toFloatOrNull(),
                        regenEffMax    = regenMax.toFloatOrNull(),
                        maxSpeedMin    = filterValue(speedMin, current.maxSpeedMin, distanceFactor),
                        maxSpeedMax    = filterValue(speedMax, current.maxSpeedMax, distanceFactor),
                        favouritesOnly = current.favouritesOnly,
                        tagIds         = selectedTagIds
                    ))
                },
                modifier = Modifier.weight(1f)
            ) { Text(stringResource(R.string.apply)) }
        }
    }
}

/** A filter limit as its field shows it: [stored] (metric) times [factor], at most one decimal. */
internal fun filterText(stored: Float?, factor: Double): String {
    if (stored == null) return ""
    if (factor == 1.0) return stored.toString()
    return (Math.round(stored * factor * 10.0) / 10.0).toString()
}

/**
 * The metric limit for a field's [text]. An untouched field keeps [stored] as it was, so opening
 * and applying the filter again doesn't shift the limit by the rounding of [filterText].
 */
internal fun filterValue(text: String, stored: Float?, factor: Double): Float? {
    if (stored != null && text == filterText(stored, factor)) return stored
    val shown = text.toFloatOrNull() ?: return null
    return if (factor == 1.0) shown else (shown / factor).toFloat()
}

@Composable
private fun FilterRangeRow(
    label: String,
    minVal: String,
    maxVal: String,
    onValuesChange: (String, String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = minVal,
                onValueChange = { onValuesChange(it, maxVal) },
                modifier = Modifier.weight(1f),
                label = { Text(stringResource(R.string.filter_min)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
            Text("–", style = MaterialTheme.typography.bodyLarge)
            OutlinedTextField(
                value = maxVal,
                onValueChange = { onValuesChange(minVal, it) },
                modifier = Modifier.weight(1f),
                label = { Text(stringResource(R.string.filter_max)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
        }
    }
}

private fun formatDuration(milliseconds: Long): String {
    val seconds = milliseconds / 1000
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    return if (hours > 0) String.format("%dh %dmin", hours, minutes)
    else String.format("%dmin", minutes)
}

private fun formatTimestamp(timestamp: Long): String {
    val instant = java.time.Instant.ofEpochMilli(timestamp)
    val formatter = java.time.format.DateTimeFormatter
        .ofPattern("MMM dd, yyyy HH:mm")
        .withZone(java.time.ZoneId.systemDefault())
    return formatter.format(instant)
}
