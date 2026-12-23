package com.byd.tripstats.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.byd.tripstats.R
import com.byd.tripstats.data.analysis.ChargeType
import com.byd.tripstats.ui.theme.AccelerationOrange
import com.byd.tripstats.ui.theme.BatteryBlue

/** "AC" or "DC" on a charge, in the shape of the history's other badges. The same in every language. */
@Composable
fun ChargeTypeBadge(type: ChargeType, modifier: Modifier = Modifier) {
    val color = if (type == ChargeType.DC) AccelerationOrange else BatteryBlue
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.15f)
    ) {
        Text(
            text = type.name,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

/**
 * The Charging history's AC / DC filter, in its top bar: it reads what the list shows, "AC/DC" for
 * both, or the one picked, in the accent colour as [DateFilterButton] is while it filters.
 */
@Composable
fun ChargeTypeFilterButton(selected: ChargeType?, onSelect: (ChargeType?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val description = stringResource(R.string.filter_by_charge_type)
    // Read out here: inside the TextButton it is the button's own accent colour.
    val idleColor = LocalContentColor.current
    Box {
        TextButton(
            onClick = { expanded = true },
            modifier = Modifier.semantics { contentDescription = description }
        ) {
            Text(
                text = selected?.name ?: "AC/DC",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (selected != null) MaterialTheme.colorScheme.primary else idleColor
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            tonalElevation = 0.dp
        ) {
            listOf(null, ChargeType.AC, ChargeType.DC).forEach { type ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = type?.name ?: stringResource(R.string.show_all_sessions),
                            fontWeight = if (type == selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (type == selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    onClick = { onSelect(type); expanded = false }
                )
            }
        }
    }
}
