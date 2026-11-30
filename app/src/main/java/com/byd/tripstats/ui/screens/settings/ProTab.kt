package com.byd.tripstats.ui.screens.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.byd.tripstats.R
import com.byd.tripstats.data.entitlement.EntitlementManager
import com.byd.tripstats.data.entitlement.RedeemResult
import com.byd.tripstats.sdk.DiLink5Platform
import com.byd.tripstats.ui.theme.BydElectricAzure

/**
 * One dashboard layout in the Pro tab's layouts section: its screenshot, its name and what it does.
 * Both screenshots are 1200 × 570 (the car's screen), so the two line up side by side.
 */
@Composable
private fun LayoutPreview(
    @androidx.annotation.DrawableRes image: Int,
    name: String,
    description: String,
    info: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Image(
            painter = painterResource(image),
            contentDescription = description,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1200f / 570f)
                .clip(RoundedCornerShape(12.dp)),
            contentScale = ContentScale.Crop
        )
        Text(
            name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            info,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * The "Pro" settings tab — the unlock/status card, and what each Pro feature does (Essentials
 * dashboard layout with Trip 1 / Trip 2, Cards dashboard layout, Neon theme, cell-imbalance alert). The settings themselves live with the
 * others of their kind — Theme and Dashboard Layout on Preferences → Appearance, the alert on
 * Preferences → Battery — shown to everyone, with locked options that route here.
 */
@Composable
internal fun ProTab() {
    val context = LocalContext.current

    val isPro by EntitlementManager.isPro.collectAsState()
    val hasSavedCode by EntitlementManager.hasSavedCode.collectAsState()
    val currentDeviceId by EntitlementManager.currentDeviceId.collectAsState()
    var showLicenseDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SectionHeader(icon = Icons.Filled.WorkspacePremium, title = stringResource(R.string.settings_tab_pro))

        // Unlock / status card.
        ProUnlockCard(
            isPro = isPro,
            currentDeviceId = currentDeviceId,
            hasSavedCode = hasSavedCode,
            onEnterCode = { showLicenseDialog = true },
        )

        // ── Dashboard layouts: Essentials and Cards side by side, each with a preview ──
        // One section rather than two full-width screenshots, so the tab doesn't scroll for pages.
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.pref_dashboard_layout),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (!isPro) {
                        Spacer(Modifier.width(8.dp))
                        ProBadge()
                    }
                }
                val essentials: @Composable (Modifier) -> Unit = { m ->
                    LayoutPreview(
                        image = R.drawable.essentials_preview,
                        name = stringResource(R.string.dashboard_layout_essentials),
                        description = stringResource(R.string.pro_essentials_layout_title),
                        info = stringResource(R.string.pro_essentials_layout_info),
                        modifier = m
                    )
                }
                val cards: @Composable (Modifier) -> Unit = { m ->
                    LayoutPreview(
                        image = R.drawable.cards_neon,
                        name = stringResource(R.string.dashboard_layout_cards),
                        description = stringResource(R.string.pro_cards_layout_title),
                        info = stringResource(R.string.pro_cards_layout_info),
                        modifier = m
                    )
                }
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    // Side by side on the car's full screen; one above the other in split screen.
                    if (maxWidth >= 600.dp) {
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            essentials(Modifier.weight(1f))
                            cards(Modifier.weight(1f))
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            essentials(Modifier.fillMaxWidth())
                            cards(Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }

        // ── Neon theme (informational) ────────────────────────────────────────────
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.pro_neon_theme_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (!isPro) {
                        Spacer(Modifier.width(8.dp))
                        ProBadge()
                    }
                }
                Text(
                    stringResource(R.string.pro_neon_theme_info),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ── Cell imbalance alert (informational — the switch is in Preferences → Battery) ─
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.pref_cell_imbalance),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (!isPro) {
                        Spacer(Modifier.width(8.dp))
                        ProBadge()
                    }
                }
                Text(
                    stringResource(R.string.pro_cell_imbalance_info),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // Said before the unlock, not after: on DiLink-5 this Pro feature has nothing to watch.
                if (DiLink5Platform.isDiLink5) {
                    CellVoltageUnavailableNote()
                }
            }
        }
    }

    if (showLicenseDialog) {
        var codeInput by remember { mutableStateOf("") }
        var errorMsg by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showLicenseDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            title = { Text("Unlock BYD Trip Stats Pro", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Enter the unlock code you received after purchase. It's a short, " +
                            "vehicle-specific code, checked on-device — nothing leaves your car.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { codeInput = it; errorMsg = null },
                        label = { Text("Unlock code") },
                        singleLine = true,
                        isError = errorMsg != null
                    )
                    if (errorMsg != null) {
                        Text(
                            errorMsg!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        when (EntitlementManager.redeem(codeInput)) {
                            RedeemResult.SUCCESS -> {
                                android.widget.Toast.makeText(
                                    context, "Pro unlocked ✓", android.widget.Toast.LENGTH_SHORT
                                ).show()
                                showLicenseDialog = false
                            }
                            RedeemResult.INVALID ->
                                errorMsg = "That code isn't valid for this vehicle."
                            RedeemResult.NO_VEHICLE_YET ->
                                errorMsg = "Start the car so the app can read your Vehicle ID, then try again."
                            RedeemResult.UNAVAILABLE ->
                                errorMsg = "Pro verification is unavailable in this build."
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BydElectricAzure)
                ) { Text("Unlock") }
            },
            dismissButton = {
                TextButton(onClick = { showLicenseDialog = false }) { Text("Cancel") }
            }
        )
    }
}
