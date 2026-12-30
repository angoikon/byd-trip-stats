package com.byd.tripstats.ui.screens.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.byd.tripstats.R
import com.byd.tripstats.data.entitlement.EntitlementManager
import com.byd.tripstats.data.preferences.ClassicCardColumns
import com.byd.tripstats.data.preferences.ClassicChartSide
import com.byd.tripstats.data.preferences.DashboardLayout
import com.byd.tripstats.data.preferences.EssentialsTripSide
import com.byd.tripstats.data.preferences.PreferencesManager
import com.byd.tripstats.data.preferences.ThemeMode
import com.byd.tripstats.service.FloatingTripCardPrefs
import com.byd.tripstats.ui.components.BrandSwitch
import com.byd.tripstats.util.MusicAccess
import kotlinx.coroutines.launch

/**
 * Preferences → Appearance: theme, dashboard layout, Classic's chart side, card columns and
 * dashboard icons & animations, and Essentials' trip side and floating trip card: each layout's own
 * settings show only while it is the one in use.
 */
@Composable
internal fun AppearanceSection(
    preferencesManager: PreferencesManager,
    onNavigateToProTab: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val dashboardIconsEnabled by preferencesManager.dashboardAnimationsEnabled.collectAsState(
        initial = preferencesManager.getCachedAnimationsEnabled()
    )
    val themeMode by preferencesManager.themeMode.collectAsState(
        initial = preferencesManager.getCachedThemeMode()
    )
    val dashboardLayout by preferencesManager.dashboardLayout.collectAsState(
        initial = preferencesManager.getCachedDashboardLayout()
    )
    val classicChartSide by preferencesManager.classicChartSide.collectAsState(
        initial = preferencesManager.getCachedClassicChartSide()
    )
    val classicCardColumns by preferencesManager.classicCardColumns.collectAsState(
        initial = preferencesManager.getCachedClassicCardColumns()
    )
    val essentialsTripSide by preferencesManager.essentialsTripSide.collectAsState(
        initial = preferencesManager.getCachedEssentialsTripSide()
    )
    val musicControlsShown by preferencesManager.musicControlsShown.collectAsState(
        initial = preferencesManager.getCachedMusicControlsShown()
    )
    val lyricsAllowed by preferencesManager.lyricsAllowed.collectAsState(
        initial = preferencesManager.getCachedLyricsAllowed()
    )
    val isPro by EntitlementManager.isPro.collectAsState()

    SectionHeader(icon = Icons.Filled.Palette, title = stringResource(R.string.pref_appearance_title))

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                stringResource(R.string.pref_theme),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                stringResource(R.string.theme_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                buildList {
                    add(ThemeMode.SYSTEM to stringResource(R.string.theme_system))
                    add(ThemeMode.LIGHT to stringResource(R.string.theme_light))
                    add(ThemeMode.DARK to stringResource(R.string.theme_dark))
                    // Neon is a Pro, dark-only theme — always shown, but locked until unlocked.
                    add(ThemeMode.NEON to stringResource(R.string.theme_neon))
                }.forEach { (mode, label) ->
                    val locked = mode == ThemeMode.NEON && !isPro
                    val selected = themeMode == mode
                    Button(
                        onClick = {
                            if (locked) onNavigateToProTab()
                            else scope.launch { preferencesManager.saveThemeMode(mode) }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .then(if (locked) Modifier.alpha(0.55f) else Modifier),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (selected)
                                MaterialTheme.colorScheme.primary
                            else
                                MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (selected)
                                MaterialTheme.colorScheme.onPrimary
                            else
                                MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    ) {
                        if (locked) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(label, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.pref_dashboard_layout),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.width(8.dp))
                    ProBadge()
                }
                // Locked — tapping the lock opens the Pro tab (a preview lives there).
                if (!isPro) {
                    IconButton(onClick = onNavigateToProTab) {
                        Icon(Icons.Filled.Lock, contentDescription = stringResource(R.string.unlock_pro_action))
                    }
                }
            }
            Text(
                stringResource(R.string.dashboard_layout_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    DashboardLayout.CLASSIC to stringResource(R.string.dashboard_layout_classic),
                    DashboardLayout.CARDS to stringResource(R.string.dashboard_layout_cards),
                    DashboardLayout.ESSENTIALS to stringResource(R.string.dashboard_layout_essentials),
                ).forEach { (layout, label) ->
                    // A Pro layout is always shown, but locked until unlocked.
                    val locked = layout.requiresPro && !isPro
                    val selected = dashboardLayout == layout
                    Button(
                        onClick = {
                            if (locked) onNavigateToProTab()
                            else scope.launch { preferencesManager.saveDashboardLayout(layout) }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .then(if (locked) Modifier.alpha(0.55f) else Modifier),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (selected)
                                MaterialTheme.colorScheme.primary
                            else
                                MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (selected)
                                MaterialTheme.colorScheme.onPrimary
                            else
                                MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    ) {
                        if (locked) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(label, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }
    }

    // Every layout: the top bar is the same one.
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SwitchRow(
                title = stringResource(R.string.pref_music_controls),
                // Its favourites and its search need the car's own radio in the list of players.
                description = listOfNotNull(
                    stringResource(R.string.music_controls_desc),
                    if (MusicAccess.canSwitchBydSources) stringResource(R.string.music_controls_radio_desc) else null
                ).joinToString("\n"),
                checked = musicControlsShown,
                onCheckedChange = { shown ->
                    scope.launch {
                        preferencesManager.saveMusicControlsShown(shown)
                        MusicAccess.sync(context)
                    }
                },
            )
            // Part of the controls' larger view, so there is nothing to choose without them.
            if (musicControlsShown) {
                SwitchRow(
                    title = stringResource(R.string.music_lyrics),
                    description = stringResource(R.string.music_lyrics_desc),
                    checked = lyricsAllowed,
                    onCheckedChange = { allowed -> scope.launch { preferencesManager.saveLyricsAllowed(allowed) } },
                )
            }
        }
    }

    // Only while Classic is the layout in use; Cards and Essentials arrange their own tiles.
    if (dashboardLayout.shownWith(isPro) == DashboardLayout.CLASSIC) {
        // The buttons follow the Row's reading direction, as the dashboard does, so the one on
        // the left of the screen is always labelled Left (START in English, END in Hebrew).
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val left = stringResource(R.string.chart_side_left)
        val right = stringResource(R.string.chart_side_right)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    stringResource(R.string.pref_chart_side),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    stringResource(R.string.chart_side_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ChoiceButtons(
                    options = listOf(
                        ClassicChartSide.START to if (rtl) right else left,
                        ClassicChartSide.END to if (rtl) left else right,
                    ),
                    selected = classicChartSide,
                    onSelect = { side -> scope.launch { preferencesManager.saveClassicChartSide(side) } }
                )

                // Full width only: split screen and a phone always stack the cards in one column.
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.15f))
                Text(
                    stringResource(R.string.pref_card_columns),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    stringResource(R.string.card_columns_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ChoiceButtons(
                    options = listOf(
                        ClassicCardColumns.ONE to stringResource(R.string.card_columns_one),
                        ClassicCardColumns.TWO to stringResource(R.string.card_columns_two),
                    ),
                    selected = classicCardColumns,
                    onSelect = { columns -> scope.launch { preferencesManager.saveClassicCardColumns(columns) } }
                )
            }
        }
    }

    // Only while Essentials is the layout in use: which side of its trip card the trip takes, the car's
    // picture taking the other, as Classic's chart side above. Left and Right as on the screen.
    if (dashboardLayout.shownWith(isPro) == DashboardLayout.ESSENTIALS) {
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val left = stringResource(R.string.chart_side_left)
        val right = stringResource(R.string.chart_side_right)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    stringResource(R.string.pref_essentials_trip_side),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    stringResource(R.string.essentials_trip_side_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ChoiceButtons(
                    options = listOf(
                        EssentialsTripSide.START to if (rtl) right else left,
                        EssentialsTripSide.END to if (rtl) left else right,
                    ),
                    selected = essentialsTripSide,
                    onSelect = { side -> scope.launch { preferencesManager.saveEssentialsTripSide(side) } }
                )
            }
        }
    }

    // Only while Essentials is the layout in use: the floating card is its trip card. The pop-out
    // button on that card turns it on; here it goes off again. Full or compact is the card's own
    // button. The telemetry service reads it on its next tick, and asks for the permission.
    if (dashboardLayout.shownWith(isPro) == DashboardLayout.ESSENTIALS) {
        var floatingOn by remember { mutableStateOf(FloatingTripCardPrefs.isEnabled(context)) }
        // The card turned itself off after the app crashed while it was up (FloatingTripCard's guard).
        val turnedOffAfterCrash = remember { FloatingTripCardPrefs.turnedOffAfterCrash(context) }
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        stringResource(R.string.essentials_trip_card_float_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        stringResource(R.string.essentials_trip_card_floating_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (turnedOffAfterCrash && !floatingOn) {
                        Text(
                            stringResource(R.string.essentials_trip_card_floating_crashed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                BrandSwitch(
                    checked = floatingOn,
                    onCheckedChange = { on ->
                        floatingOn = on
                        FloatingTripCardPrefs.setChoice(context, on, FloatingTripCardPrefs.isCompact(context))
                    },
                )
            }
        }
    }

    // Only while Classic is the layout in use: the battery icon, AWD drawing and consumption
    // thumbnail live in its range diagram. Cards and Essentials always show the top bar's icons.
    if (dashboardLayout.shownWith(isPro) == DashboardLayout.CLASSIC) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            stringResource(R.string.pref_dashboard_icons),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            stringResource(R.string.dashboard_icons_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    BrandSwitch(
                        checked = dashboardIconsEnabled,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                preferencesManager.saveDashboardAnimationsEnabled(enabled)
                            }
                        },
                    )
                }
            }
        }
    }
}

/** A row of equal-width buttons, one per option, the selected one in the primary colour. */
@Composable
private fun <T> ChoiceButtons(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { (option, label) ->
            val isSelected = selected == option
            Button(
                onClick = { onSelect(option) },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isSelected)
                        MaterialTheme.colorScheme.primary
                    else
                        MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (isSelected)
                        MaterialTheme.colorScheme.onPrimary
                    else
                        MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) {
                Text(label, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, description: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        BrandSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
