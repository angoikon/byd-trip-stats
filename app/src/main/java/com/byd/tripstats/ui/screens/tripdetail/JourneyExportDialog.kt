package com.byd.tripstats.ui.screens.tripdetail

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.byd.tripstats.R
import com.byd.tripstats.data.backup.TelegramManager
import com.byd.tripstats.data.local.entity.TripDataPointEntity
import com.byd.tripstats.data.preferences.UnitSystem
import com.byd.tripstats.data.preferences.convertDistance
import com.byd.tripstats.data.preferences.distanceUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Writer

/**
 * Trip 1 or Trip 2's export: its summary to the clipboard, and its drives saved to Download or sent
 * to Telegram as a CSV (a row per drive), a JSON, the HTML trip viewer with every drive on one
 * map, or every drive's route as GPX or KML (RouteExport.kt). Laid out as a single trip's [ExportDialog].
 *
 * The drives are read when the dialog opens; their readings only when a file that carries them is
 * written, a drive at a time. A file is written on [JourneyExportScope], so closing the dialog
 * doesn't cut it short, and the dialog closes by itself once it is done.
 */
@Composable
fun JourneyExportDialog(
    slot: Int,
    /** "Trip 1". */
    name: String,
    /** When it ran: "Since Dec 12, 09:14", or "Dec 12, 09:14 – Dec 14, 18:40". */
    period: String,
    /** True while a drive is under way inside a running journey: that drive isn't in the export yet. */
    driveUnderWay: Boolean,
    unitSystem: UnitSystem,
    loadExport: suspend (slot: Int) -> JourneyExportData?,
    loadPoints: suspend (tripId: Long) -> List<TripDataPointEntity>,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    var data by remember { mutableStateOf<JourneyExportData?>(null) }
    LaunchedEffect(slot) { data = loadExport(slot) }
    var busy by remember { mutableStateOf(false) }

    val telegram = remember { TelegramManager.getInstance(context) }
    val telegramConfig by telegram.config.collectAsState()
    val telegramState by telegram.state.collectAsState()
    val telegramSending = telegramState is TelegramManager.TelegramState.InProgress

    val loaded = data
    val ready = loaded != null && loaded.drives.isNotEmpty() && !busy

    /** Runs one export off the main thread, tells the user how it went, then closes the dialog. */
    fun export(work: suspend (JourneyExportData) -> String) {
        val exportData = data ?: return
        busy = true
        JourneyExportScope.launch {
            val message = try {
                work(exportData)
            } catch (e: Exception) {
                "Export failed: ${e.message ?: e.javaClass.simpleName}"
            }
            withContext(Dispatchers.Main) {
                Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
                busy = false
                onDismiss()
            }
        }
    }

    fun save(extension: String, mimeType: String, write: suspend (Writer, JourneyExportData) -> Unit) = export { d ->
        val fileName = journeyExportFileName(d, extension)
        saveJourneyFileToDownloads(appContext, fileName, mimeType) { writer -> write(writer, d) }
        "Saved to Download: $fileName"
    }

    fun send(extension: String, write: suspend (Writer, JourneyExportData) -> Unit) = export { d ->
        sendJourneyFileToTelegram(
            appContext, telegram,
            fileName = journeyExportFileName(d, extension),
            caption = "BYD Trip Stats — $name (${extension.uppercase()})",
        ) { writer -> write(writer, d) }
    }

    val writeCsv: suspend (Writer, JourneyExportData) -> Unit = { writer, d -> writer.write(buildJourneyDrivesCsv(d)) }
    val writeJson: suspend (Writer, JourneyExportData) -> Unit = { writer, d -> writeJourneyJson(writer, name, d, loadPoints) }
    val writeHtml: suspend (Writer, JourneyExportData) -> Unit = { writer, d ->
        val template = withContext(Dispatchers.IO) {
            appContext.assets.open("trip-viewer.html").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
        writeJourneyHtml(writer, template, name, d, unitSystem, loadPoints)
    }
    val writeGpx: suspend (Writer, JourneyExportData) -> Unit = { writer, d -> writeJourneyGpx(writer, name, d, unitSystem, loadPoints) }
    val writeKml: suspend (Writer, JourneyExportData) -> Unit = { writer, d -> writeJourneyKml(writer, name, d, unitSystem, loadPoints) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        title = { Text(stringResource(R.string.essentials_journey_export, name), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(period, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (loaded != null) {
                        val totals = remember(loaded) { journeyExportTotals(loaded.drives) }
                        val distance = "%.1f %s".format(unitSystem.convertDistance(totals.distanceKm), unitSystem.distanceUnit)
                        Text(
                            stringResource(R.string.essentials_journey_export_drives, totals.drives, distance),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (driveUnderWay) {
                        Text(
                            stringResource(R.string.essentials_journey_export_live),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            stringResource(R.string.essentials_journey_export_preparing),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }

                // ── Clipboard ─────────────────────────────────────────────────
                ExportButton(Icons.Filled.ContentCopy, stringResource(R.string.export_copy_summary), enabled = ready) {
                    val d = data ?: return@ExportButton
                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                        as android.content.ClipboardManager
                    clipboard.setPrimaryClip(
                        android.content.ClipData.newPlainText("Trip Summary", buildJourneySummary(name, d, unitSystem))
                    )
                    Toast.makeText(context, "Trip summary copied to clipboard!", Toast.LENGTH_SHORT).show()
                    onDismiss()
                }

                HorizontalDivider()

                // ── Downloads (open: there is no link to share here, so it leads) ──
                var downloadsExpanded by remember { mutableStateOf(true) }
                ExpandableSectionHeader(
                    label = stringResource(R.string.export_save_downloads),
                    expanded = downloadsExpanded,
                    onToggle = { downloadsExpanded = !downloadsExpanded }
                )
                if (downloadsExpanded) {
                    Text(
                        stringResource(R.string.essentials_journey_export_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    ExportButton(Icons.Filled.TableChart, stringResource(R.string.export_save_csv), enabled = ready) {
                        save("csv", "text/csv", writeCsv)
                    }
                    ExportButton(Icons.Filled.DataObject, stringResource(R.string.export_save_json), enabled = ready) {
                        save("json", "application/json", writeJson)
                    }
                    ExportButton(Icons.Filled.Public, stringResource(R.string.export_save_html), enabled = ready) {
                        save("html", "text/html", writeHtml)
                    }
                    ExportButton(Icons.Filled.Route, stringResource(R.string.export_save_gpx), enabled = ready) {
                        save("gpx", GPX_MIME_TYPE, writeGpx)
                    }
                    ExportButton(Icons.Filled.Map, stringResource(R.string.export_save_kml), enabled = ready) {
                        save("kml", KML_MIME_TYPE, writeKml)
                    }
                }

                HorizontalDivider()

                // ── Telegram (collapsible) ────────────────────────────────────
                var telegramExpanded by remember { mutableStateOf(false) }
                ExpandableSectionHeader(
                    label = if (telegramConfig != null)
                        stringResource(R.string.export_send_telegram) + " (@${telegramConfig!!.botName})"
                    else
                        stringResource(R.string.export_telegram_not_configured),
                    expanded = telegramExpanded,
                    onToggle = { telegramExpanded = !telegramExpanded }
                )
                if (telegramExpanded) {
                    if (telegramConfig == null) {
                        Text(
                            stringResource(R.string.export_telegram_setup_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val canSend = ready && telegramConfig != null && !telegramSending
                    ExportButton(Icons.AutoMirrored.Filled.Send, stringResource(R.string.export_send_csv), enabled = canSend) {
                        send("csv", writeCsv)
                    }
                    ExportButton(Icons.AutoMirrored.Filled.Send, stringResource(R.string.export_send_json), enabled = canSend) {
                        send("json", writeJson)
                    }
                    ExportButton(Icons.AutoMirrored.Filled.Send, stringResource(R.string.export_send_html), enabled = canSend) {
                        send("html", writeHtml)
                    }
                    ExportButton(Icons.AutoMirrored.Filled.Send, stringResource(R.string.export_send_gpx), enabled = canSend) {
                        send("gpx", writeGpx)
                    }
                    ExportButton(Icons.AutoMirrored.Filled.Send, stringResource(R.string.export_send_kml), enabled = canSend) {
                        send("kml", writeKml)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun ExportButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Icon(icon, null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}
