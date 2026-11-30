package com.byd.tripstats.data.backup

import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import com.byd.tripstats.R
import com.byd.tripstats.util.BackupNaming
import org.json.JSONObject
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Handles Telegram private Bot API backup.
 *
 * SETUP (one-time, per user):
 *   1. Message @BotFather on Telegram → /newbot → copy the token
 *   2. Message your new bot once (so it can find your chat ID)
 *   3. Open Settings → Backup & Restore → Telegram section
 *   4. Paste token → tap "Validate & Save" → chat ID is fetched automatically
 *
 * BACKUP:
 *   Flushes WAL, gzips the .db into a .db.gz, streams it via multipart/form-data to
 *   https://api.telegram.org/bot{TOKEN}/sendDocument
 *   The file lands in your private Telegram chat, accessible from any device.
 *
 * RESTORE:
 *   Download the .db.gz (or a legacy .db) from your Telegram chat on any device,
 *   then use the file picker or ADB push to restore it.
 */
class TelegramManager private constructor(private val context: Context) {

    companion object {
        private const val TAG = "TelegramManager"
        private const val PREFS_NAME = "telegram_prefs"
        private const val KEY_TOKEN = "bot_token"
        private const val KEY_CHAT_ID = "chat_id"
        private const val KEY_BOT_NAME = "bot_name"
        private const val KEY_BOT_ID   = "bot_id"
        private const val KEY_LAST_AUTO_BACKUP = "last_auto_backup"
        private const val KEY_OVERSIZE_DB_BYTES      = "auto_backup_oversize_db_bytes"
        private const val KEY_OVERSIZE_ARCHIVE_BYTES = "auto_backup_oversize_archive_bytes"
        private const val KEY_SCHEDULE = "backup_schedule"
        private const val KEY_AUTO_ENABLED  = "auto_backup_enabled"
        private const val KEY_WIFI_ONLY     = "auto_backup_wifi_only"
        private const val KEY_SENT_FILES      = "sent_files"        // JSON array of sent backup metadata
        private const val REGISTRY_FILE_NAME  = "telegram_registry.json"  // survives uninstalls
        // The complete list, .db.gz backups included. Builds before 2.17 drop every entry not
        // ending in ".db" from REGISTRY_FILE_NAME and rewrite it, so compressed backups are kept
        // in a file those builds never open — a downgrade can no longer wipe them from the list.
        private const val FULL_REGISTRY_FILE_NAME = "telegram_registry_full.json"
        private const val BASE_URL      = "https://api.telegram.org/bot"
        private const val FILE_BASE_URL = "https://api.telegram.org/file/bot"

        // Telegram Bot API caps `sendDocument` at 50 MB. Larger files are rejected by
        // the server, but the multipart body has already been transmitted by then —
        // so an over-cap weekly/daily backup quietly burns the user's data plan
        // before the rejection arrives. We pre-check against this constant on every
        // sendFile() path to short-circuit before any bytes go on the wire.
        const val TELEGRAM_MAX_FILE_SIZE_BYTES = 50L * 1024 * 1024

        /**
         * Bot API cap for `getFile`: a bot can download files of at most 20 MB, though it may send
         * up to 50. A backup between the two reaches the chat but can't come back through the app.
         */
        const val TELEGRAM_MAX_DOWNLOAD_BYTES = 20L * 1024 * 1024

        /** Bot API cap for a single sendMessage body. Longer text is rejected outright. */
        const val TELEGRAM_MAX_MESSAGE_CHARS = 4096

        @Volatile private var INSTANCE: TelegramManager? = null

        fun getInstance(context: Context): TelegramManager {
            return INSTANCE ?: synchronized(this) {
                TelegramManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    // ── Schedule ──────────────────────────────────────────────────────────────

    enum class Schedule(@StringRes val labelRes: Int, val days: Long) {
        DAILY(R.string.schedule_daily, 1L),
        WEEKLY(R.string.schedule_weekly, 7L),
        MONTHLY(R.string.schedule_monthly, 30L)
    }

    // ── State ─────────────────────────────────────────────────────────────────

    sealed class TelegramState {
        object Idle : TelegramState()
        data class InProgress(val message: String) : TelegramState()
        data class Success(val message: String) : TelegramState()
        data class Error(val message: String) : TelegramState()
    }

    data class TelegramBackupFile(
        val fileId:    String,
        val fileName:  String,
        val fileSize:  Long,
        val date:      Long,      // unix timestamp × 1000 → ms
        // Telegram message that carries the document. Needed by deleteMessage;
        // 0 for entries recorded before we started tracking it — those can only
        // be dropped from the local list, not removed from the chat.
        val messageId: Long = 0L
    )

    data class TelegramConfig(
        val token: String,
        val chatId: String,
        val botName: String,
        val botId: Long
    )

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow<TelegramState>(TelegramState.Idle)
    val state: StateFlow<TelegramState> = _state.asStateFlow()

    // Config as StateFlow so UI reacts immediately to connect/disconnect
    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<TelegramConfig?> = _config.asStateFlow()

    // Schedule as StateFlow for reactive UI
    private val _schedule = MutableStateFlow(loadSchedule())
    val schedule: StateFlow<Schedule> = _schedule.asStateFlow()

    // Auto-backup toggle as StateFlow
    private val _autoEnabled = MutableStateFlow(prefs.getBoolean(KEY_AUTO_ENABLED, true))
    val autoEnabled: StateFlow<Boolean> = _autoEnabled.asStateFlow()

    // Wi-Fi-only toggle as StateFlow. Defaults to true so auto-backups don't quietly
    // burn a limited mobile-data plan; the scheduled worker only runs on unmetered Wi-Fi.
    private val _wifiOnly = MutableStateFlow(prefs.getBoolean(KEY_WIFI_ONLY, true))
    val wifiOnly: StateFlow<Boolean> = _wifiOnly.asStateFlow()

    private val _telegramBackups = MutableStateFlow<List<TelegramBackupFile>>(loadSentFiles())
    val telegramBackups: StateFlow<List<TelegramBackupFile>> = _telegramBackups.asStateFlow()

    val lastAutoBackup: String?
        get() = prefs.getString(KEY_LAST_AUTO_BACKUP, null)

    // ── Private loaders ───────────────────────────────────────────────────────

    private fun loadConfig(): TelegramConfig? {
        val token = prefs.getString(KEY_TOKEN, null) ?: return null
        val chatId = prefs.getString(KEY_CHAT_ID, null) ?: return null
        val botName = prefs.getString(KEY_BOT_NAME, "") ?: ""
        val botId   = prefs.getLong(KEY_BOT_ID, 0L)
        return TelegramConfig(token, chatId, botName, botId)
    }

    private fun loadSchedule(): Schedule {
        val name = prefs.getString(KEY_SCHEDULE, Schedule.WEEKLY.name) ?: Schedule.WEEKLY.name
        return Schedule.entries.firstOrNull { it.name == name } ?: Schedule.WEEKLY
    }

    // ── Setup ─────────────────────────────────────────────────────────────────

    /**
     * Validates the token via getMe, then fetches the chat ID from the most
     * recent message sent to the bot via getUpdates.
     *
     * The user must have sent at least one message to the bot before calling this.
     */
    suspend fun validateAndSave(token: String) = withContext(Dispatchers.IO) {
        try {
            _state.value = TelegramState.InProgress("Validating token…")

            val trimmedToken = token.trim()
            if (trimmedToken.isBlank()) {
                _state.value = TelegramState.Error("Token cannot be empty.")
                return@withContext
            }

            // Step 1: validate token via getMe
            val meJson = getRequest("$BASE_URL$trimmedToken/getMe")
            if (!meJson.optBoolean("ok", false)) {
                // 401 for a token Telegram doesn't know, 404 for one that isn't shaped like a token.
                _state.value = TelegramState.Error(
                    if (meJson.optInt("error_code") in setOf(401, 404)) "Invalid token — check and try again."
                    else "Telegram: ${telegramDescription(meJson)}"
                )
                return@withContext
            }
            val botResult = meJson.getJSONObject("result")
            val botName   = botResult.getString("username")
            val botId     = botResult.getLong("id")

            // Step 2: fetch chat ID from updates
            _state.value = TelegramState.InProgress("Finding your chat ID…")
            val updatesJson = getRequest("$BASE_URL$trimmedToken/getUpdates")
            if (!updatesJson.optBoolean("ok", false)) {
                _state.value = TelegramState.Error("Could not fetch updates: ${telegramDescription(updatesJson)}")
                return@withContext
            }

            val updates = updatesJson.getJSONArray("result")
            if (updates.length() == 0) {
                _state.value = TelegramState.Error(
                    "No messages found.\nSend any message to @$botName on Telegram first, then try again."
                )
                return@withContext
            }

            // Take the most recent update's chat ID
            val lastUpdate = updates.getJSONObject(updates.length() - 1)
            val chatId = lastUpdate.getJSONObject("message")
                .getJSONObject("chat")
                .getLong("id")
                .toString()

            // Save
            prefs.edit()
                .putString(KEY_TOKEN, trimmedToken)
                .putString(KEY_CHAT_ID, chatId)
                .putString(KEY_BOT_NAME, botName)
                .putLong(KEY_BOT_ID, botId)
                .apply()

            // Update StateFlow so UI reacts immediately
            _config.value = TelegramConfig(trimmedToken, chatId, botName, botId)

            _state.value = TelegramState.Success("Connected to @$botName")
            Log.i(TAG, "Telegram configured: bot=@$botName chatId=$chatId")

            if (_autoEnabled.value) scheduleAutoBackup()

        } catch (e: Exception) {
            Log.e(TAG, "Setup failed", e)
            _state.value = TelegramState.Error("Setup failed: ${telegramErrorText(e, token.trim())}")
        }
    }

    /**
     * Re-installs a bot connection from a settings backup, without the getMe/getUpdates
     * round-trip [validateAndSave] does — after a reinstall the car may have no network
     * yet, and the token was already validated when it was first saved. An invalid token
     * simply fails on the next send, exactly as an expired one would.
     */
    fun restoreConfig(token: String, chatId: String, botName: String, botId: Long) {
        val trimmedToken = token.trim()
        if (trimmedToken.isBlank() || chatId.isBlank()) return
        prefs.edit()
            .putString(KEY_TOKEN, trimmedToken)
            .putString(KEY_CHAT_ID, chatId)
            .putString(KEY_BOT_NAME, botName)
            .putLong(KEY_BOT_ID, botId)
            .apply()
        _config.value = TelegramConfig(trimmedToken, chatId, botName, botId)
        // Rediscovers the backups already in the chat from the registry in Download/.
        _telegramBackups.value = loadSentFiles()
        if (_autoEnabled.value) scheduleAutoBackup()
        Log.i(TAG, "Telegram config restored from settings backup: bot=@$botName")
    }

    fun clearConfig() {
        cancelAutoBackup()
        prefs.edit()
            .remove(KEY_TOKEN)
            .remove(KEY_CHAT_ID)
            .remove(KEY_BOT_NAME)
            .remove(KEY_BOT_ID)
            .remove(KEY_LAST_AUTO_BACKUP)
            .remove(KEY_SENT_FILES)
            .apply()
        // Update StateFlow so UI reacts immediately
        _config.value = null
        _state.value = TelegramState.Idle
    }

    // ── Schedule settings ─────────────────────────────────────────────────────

    fun setSchedule(newSchedule: Schedule) {
        prefs.edit().putString(KEY_SCHEDULE, newSchedule.name).apply()
        _schedule.value = newSchedule
        _state.value = TelegramState.Idle   // clear any stale banner
        if (_autoEnabled.value && _config.value != null) {
            scheduleAutoBackup()
        }
        Log.i(TAG, "Backup schedule set to ${newSchedule.name}")
    }

    fun setAutoEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_ENABLED, enabled).apply()
        _autoEnabled.value = enabled
        _state.value = TelegramState.Idle   // clear any stale error/success banner
        if (enabled && _config.value != null) {
            scheduleAutoBackup()
        } else {
            cancelAutoBackup()
        }
        Log.i(TAG, "Auto backup ${if (enabled) "enabled" else "disabled"}")
    }

    fun setWifiOnly(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY, enabled).apply()
        _wifiOnly.value = enabled
        _state.value = TelegramState.Idle   // clear any stale banner
        // Re-enqueue so the new network constraint takes effect immediately.
        if (_autoEnabled.value && _config.value != null) {
            scheduleAutoBackup()
        }
        Log.i(TAG, "Auto backup Wi-Fi only ${if (enabled) "enabled" else "disabled"}")
    }

    // ── Send ──────────────────────────────────────────────────────────────────

    /**
     * Sends [file] to the configured Telegram chat as a document.
     * Uses chunked multipart/form-data so large files don't need to be fully
     * buffered — Telegram supports up to 50 MB per document.
     *
     * Failures never throw: they land in [state] as [TelegramState.Error].
     *
     * @return true only when Telegram accepted the file.
     */
    suspend fun sendFile(file: File, caption: String = ""): Boolean = withContext(Dispatchers.IO) {
        try {
            val cfg = _config.value ?: throw Exception("Telegram not configured.")
            val size = file.length()
            if (size > TELEGRAM_MAX_FILE_SIZE_BYTES) {
                val sizeMb = size.toDouble() / (1024.0 * 1024.0)
                val msg = "Backup file is ${"%.1f".format(sizeMb)} MB — Telegram bots can only " +
                    "accept files up to 50 MB. Upload skipped to avoid wasting your data plan. " +
                    "Consider trimming the database (delete old trips) or using local backups instead."
                Log.w(TAG, msg)
                _state.value = TelegramState.Error(msg)
                return@withContext false
            }
            _state.value = TelegramState.InProgress("Sending to Telegram…")

            val boundary = "----BydBackup${System.currentTimeMillis()}"
            val url = URL("$BASE_URL${cfg.token}/sendDocument")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setChunkedStreamingMode(4096)
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            }

            // Use write(ByteArray) instead of writeBytes() — writeBytes() only writes
            // the low byte of each char (ISO-8859-1), which mangles any non-ASCII content
            // (emoji, en-dashes, etc.) and causes Telegram to reject with UTF-8 errors.
            fun DataOutputStream.utf8(s: String) = write(s.toByteArray(Charsets.UTF_8))

            DataOutputStream(conn.outputStream).use { out ->
                // chat_id field
                out.utf8("--$boundary\r\n")
                out.utf8("Content-Disposition: form-data; name=\"chat_id\"\r\n\r\n")
                out.utf8("${cfg.chatId}\r\n")

                // caption field (optional)
                if (caption.isNotEmpty()) {
                    out.utf8("--$boundary\r\n")
                    out.utf8("Content-Disposition: form-data; name=\"caption\"\r\n\r\n")
                    out.utf8("$caption\r\n")
                }

                // document field — stream directly from disk
                out.utf8("--$boundary\r\n")
                out.utf8(
                    "Content-Disposition: form-data; name=\"document\"; filename=\"${file.name}\"\r\n"
                )
                out.utf8("Content-Type: application/octet-stream\r\n\r\n")
                FileInputStream(file).use { fis -> fis.copyTo(out) }
                out.utf8("\r\n")
                out.utf8("--$boundary--\r\n")
            }

            val responseCode = conn.responseCode
            val responseBody = if (responseCode == 200) {
                conn.inputStream.bufferedReader().readText()
            } else {
                conn.errorStream?.bufferedReader()?.readText() ?: "Unknown error"
            }
            conn.disconnect()

            val json = JSONObject(responseBody)
            if (json.getBoolean("ok")) {
                // Extract and persist the file_id so listTelegramBackups() can find it
                // without needing getUpdates (which only shows incoming messages).
                // Only database snapshots go in the registry — the same bot chat also
                // receives diag logs, probe reports and exported trips through sendFile(),
                // and none of those are restorable.
                if (isBackupFile(file.name)) try {
                    val result = json.getJSONObject("result")
                    val doc    = result.getJSONObject("document")
                    saveSentFile(TelegramBackupFile(
                        fileId    = doc.getString("file_id"),
                        fileName  = doc.optString("file_name", file.name),
                        fileSize  = doc.optLong("file_size", file.length()),
                        date      = System.currentTimeMillis(),
                        messageId = result.optLong("message_id", 0L)
                    ))
                } catch (e: Exception) {
                    Log.w(TAG, "Could not extract file_id from response: ${e.message}")
                }
                _state.value = TelegramState.Success("Sent to Telegram ✓\n${file.name}")
                Log.i(TAG, "Telegram send success: ${file.name}")
                true
            } else {
                val desc = json.optString("description", "Unknown error")
                _state.value = TelegramState.Error("Telegram rejected the file: $desc")
                false
            }

        } catch (e: Exception) {
            Log.e(TAG, "Send failed", e)
            _state.value = TelegramState.Error("Send failed: ${telegramErrorText(e, _config.value?.token)}")
            false
        }
    }


    /**
     * Sends a short text message to the configured chat (`sendMessage`, HTML parse mode).
     *
     * Used by the event notifications — trip summary, charging stopped early, cell
     * imbalance — which is why it deliberately leaves [state] alone: those fire from the
     * telemetry service at any moment, and hijacking the banner the Backup & Restore
     * screen is using to report a backup would be a lie about what just happened.
     * The caller gets the outcome as the return value instead.
     *
     * @return true only when Telegram acknowledged the message (`ok: true`).
     */
    suspend fun sendMessage(text: String): Boolean = withContext(Dispatchers.IO) {
        val cfg = _config.value ?: return@withContext false
        try {
            val json = postForm(
                "$BASE_URL${cfg.token}/sendMessage",
                mapOf(
                    "chat_id" to cfg.chatId,
                    "text" to text.take(TELEGRAM_MAX_MESSAGE_CHARS),
                    "parse_mode" to "HTML",
                    "disable_web_page_preview" to "true",
                )
            )
            val ok = json.optBoolean("ok", false)
            if (!ok) Log.w(TAG, "sendMessage rejected: ${json.optString("description")}")
            ok
        } catch (e: Exception) {
            // No network is the expected failure while parked on a cut Wi-Fi link,
            // so this is a warning, not an error — TelegramNotifier queues and retries.
            Log.w(TAG, "sendMessage failed: ${e.message}")
            false
        }
    }

    // ── Local sent-file registry ──────────────────────────────────────────────

    /**
     * True for files that belong in the restore list. sendFile() is shared with the
     * diagnostics log, the compatibility probe report and trip exports, so the chat —
     * and any registry written before this filter existed — holds plenty of documents
     * that are not restorable databases.
     */
    private fun isBackupFile(fileName: String): Boolean =
        BackupCodec.isBackupName(fileName)

    /** Persists metadata for every successfully sent backup so listTelegramBackups()
     *  can reconstruct the list without relying on getUpdates (which only shows
     *  messages the bot *received*, not messages it *sent*). */
    private fun saveSentFile(backup: TelegramBackupFile) {
        val existing = loadSentFiles().toMutableList()
        if (existing.none { it.fileId == backup.fileId }) {
            existing.add(0, backup)   // newest first
        }
        persistRegistry(existing)
        _telegramBackups.value = existing
    }

    /**
     * Writes [backups] to every store: SharedPreferences (fast access while the app is
     * installed) and the two files in Download/BydTripStats (survive uninstalls).
     *
     * The legacy file only ever gets the plain `.db` entries — exactly what an older build
     * understands, so a downgraded app finds nothing in it to purge. The full list goes to
     * [FULL_REGISTRY_FILE_NAME], which those builds never open.
     */
    private fun persistRegistry(backups: List<TelegramBackupFile>) {
        val jsonStr = buildRegistryJson(backups)
        prefs.edit().putString(KEY_SENT_FILES, jsonStr).apply()
        writeExternalRegistry(FULL_REGISTRY_FILE_NAME, jsonStr)
        val legacy = backups.filter { it.fileName.endsWith(BackupCodec.PLAIN_EXTENSION, ignoreCase = true) }
        writeExternalRegistry(REGISTRY_FILE_NAME, buildRegistryJson(legacy))
    }

    private fun buildRegistryJson(backups: List<TelegramBackupFile>): String {
        val arr = org.json.JSONArray()
        backups.forEach { b ->
            arr.put(org.json.JSONObject().apply {
                put("fileId",    b.fileId)
                put("fileName",  b.fileName)
                put("fileSize",  b.fileSize)
                put("date",      b.date)
                put("messageId", b.messageId)
            })
        }
        return arr.toString()
    }

    private fun writeExternalRegistry(fileName: String, jsonStr: String) {
        try {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/json")
                put(android.provider.MediaStore.Downloads.RELATIVE_PATH,
                    "Download/BydTripStats")
                put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val collection = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI

            // Delete existing registry file first (MediaStore doesn't overwrite by display name)
            resolver.delete(collection,
                "${android.provider.MediaStore.Downloads.DISPLAY_NAME} = ? AND " +
                "${android.provider.MediaStore.Downloads.RELATIVE_PATH} LIKE ?",
                arrayOf(fileName, "%BydTripStats%")
            )

            val uri = resolver.insert(collection, values) ?: run {
                Log.w(TAG, "Could not create registry file in Download")
                return
            }
            resolver.openOutputStream(uri)?.use { it.write(jsonStr.toByteArray(Charsets.UTF_8)) }
            values.clear()
            values.put(android.provider.MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            Log.i(TAG, "External registry written: $fileName")
        } catch (e: Exception) {
            Log.w(TAG, "External registry write failed (non-fatal): ${e.message}")
        }
    }

    private fun readExternalRegistry(fileName: String): List<TelegramBackupFile> {
        // Try MediaStore first (fast path when ownership is intact)
        val fromMediaStore = readExternalRegistryViaMediaStore(fileName)
        if (fromMediaStore.isNotEmpty()) return fromMediaStore

        // Fallback: read the JSON file directly from disk.
        // This succeeds after a reinstall when MediaStore ownership is lost
        // but READ_EXTERNAL_STORAGE is granted.
        return readExternalRegistryFromFilesystem(fileName)
    }

    private fun readExternalRegistryViaMediaStore(fileName: String): List<TelegramBackupFile> {
        return try {
            val resolver = context.contentResolver
            val collection = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val projection = arrayOf(android.provider.MediaStore.Downloads._ID)
            val cursor = resolver.query(
                collection, projection,
                "${android.provider.MediaStore.Downloads.DISPLAY_NAME} = ? AND " +
                "${android.provider.MediaStore.Downloads.RELATIVE_PATH} LIKE ?",
                arrayOf(fileName, "%BydTripStats%"),
                null
            )
            val uri = cursor?.use {
                if (it.moveToFirst()) {
                    val id = it.getLong(it.getColumnIndexOrThrow(android.provider.MediaStore.Downloads._ID))
                    android.content.ContentUris.withAppendedId(collection, id)
                } else null
            } ?: return emptyList()

            val jsonStr = resolver.openInputStream(uri)?.bufferedReader()?.readText()
                ?: return emptyList()
            parseRegistryJson(jsonStr)
        } catch (e: Exception) {
            Log.w(TAG, "MediaStore registry read failed: ${e.message}")
            emptyList()
        }
    }

    private fun readExternalRegistryFromFilesystem(fileName: String): List<TelegramBackupFile> {
        return try {
            val base = android.os.Environment.getExternalStorageDirectory()
            val file = listOf(
                java.io.File(base, "Download/BydTripStats/$fileName"),
                java.io.File(base, "Downloads/BydTripStats/$fileName")
            ).firstOrNull { it.exists() } ?: return emptyList()

            val jsonStr = file.readText(Charsets.UTF_8)
            val result = parseRegistryJson(jsonStr)
            Log.i(TAG, "Registry loaded from filesystem ($fileName): ${result.size} entries")
            result
        } catch (e: Exception) {
            Log.w(TAG, "Filesystem registry read failed: ${e.message}")
            emptyList()
        }
    }

    private fun parseRegistryJson(jsonStr: String): List<TelegramBackupFile> {
        val arr = org.json.JSONArray(jsonStr)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            TelegramBackupFile(
                fileId    = o.getString("fileId"),
                fileName  = o.getString("fileName"),
                fileSize  = o.getLong("fileSize"),
                date      = o.getLong("date"),
                messageId = o.optLong("messageId", 0L)
            )
        }
    }

    private fun loadSentFiles(): List<TelegramBackupFile> {
        // Merge SharedPreferences (fast) + external registries (survive uninstalls). Both
        // files are read: the full one holds the compressed backups, and the legacy one
        // picks up any plain .db a downgraded older build sent in the meantime.
        val fromPrefs = try {
            val raw = prefs.getString(KEY_SENT_FILES, null) ?: ""
            if (raw.isBlank()) emptyList() else parseRegistryJson(raw)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse prefs registry: ${e.message}")
            emptyList()
        }
        val fromExternal = readExternalRegistry(FULL_REGISTRY_FILE_NAME) +
            readExternalRegistry(REGISTRY_FILE_NAME)

        // Merge, deduplicate by fileId, sort newest first
        val all = (fromPrefs + fromExternal)
            .distinctBy { it.fileId }
            .sortedByDescending { it.date }

        // Drop everything that isn't a database. Registries written before the
        // send-side filter existed also recorded diag logs, probe reports and trip
        // exports; rewrite both stores so they don't come back on the next load.
        val merged  = all.filter { isBackupFile(it.fileName) }
        val dropped = all.size - merged.size
        if (dropped > 0) {
            persistRegistry(merged)
            Log.i(TAG, "Purged $dropped non-backup entries from the Telegram registry")
        } else if (fromExternal.isNotEmpty() && merged.size > fromPrefs.size) {
            // External had entries that prefs didn't — persist back to prefs
            prefs.edit().putString(KEY_SENT_FILES, buildRegistryJson(merged)).apply()
            Log.i(TAG, "Restored ${merged.size - fromPrefs.size} backup(s) from external registry")
        }
        return merged
    }

    /** Drops [fileId] from every registry store and the exposed list. */
    private fun removeSentFile(fileId: String) {
        val remaining = loadSentFiles().filterNot { it.fileId == fileId }
        persistRegistry(remaining)
        _telegramBackups.value = remaining
        Log.i(TAG, "Backup removed from registry: $fileId")
    }

    // ── Restore from Telegram ─────────────────────────────────────────────────

    /**
     * Scans the bot chat history for .db / .db.gz document messages.
     * Populates [telegramBackups] sorted newest-first.
     */
    /**
     * Merges the local sent-file registry with a getUpdates scan filtered to
     * messages sent BY the bot (from.id == botId). This means backups are
     * discoverable even after an uninstall or data reset, as long as the
     * Telegram chat history is intact.
     *
     * Newly discovered files are persisted back to the local registry.
     */
    /**
     * Loads the registry of sent backups, merging SharedPreferences with the
     * external telegram_registry.json in Download/BydTripStats (which survives
     * uninstalls). After reconnecting the bot, this will rediscover all previous
     * backups automatically.
     */
    fun listTelegramBackups() {
        val backups = loadSentFiles()
        _telegramBackups.value = backups
        _state.value = if (backups.isEmpty())
            TelegramState.Error("No backups found. Send a backup first.")
        else
            TelegramState.Idle
    }

        /**
     * Downloads [backup] to the app's cache dir and returns the local File.
     * The caller is responsible for deleting the temp file after restore.
     */
    suspend fun downloadBackup(backup: TelegramBackupFile, context: Context): File? =
        withContext(Dispatchers.IO) {
            try {
                val cfg = _config.value ?: throw Exception("Telegram not configured.")
                // Telegram refuses it anyway; saying why, and what works instead, beats its "file is too big".
                if (backup.fileSize > TELEGRAM_MAX_DOWNLOAD_BYTES) {
                    _state.value = TelegramState.Error(tooBigToDownload(backup.fileSize))
                    return@withContext null
                }
                _state.value = TelegramState.InProgress("Downloading ${backup.fileName}…")

                // Step 1: resolve file path on Telegram servers
                val fileJson = getRequest("$BASE_URL${cfg.token}/getFile?file_id=${backup.fileId}")
                if (!fileJson.optBoolean("ok", false)) {
                    val reason = telegramDescription(fileJson)
                    // A registry entry without its size (0) only finds out here.
                    _state.value = TelegramState.Error(
                        if (reason.contains("too big", ignoreCase = true)) tooBigToDownload(backup.fileSize)
                        else "Download failed: $reason"
                    )
                    return@withContext null
                }
                val filePath = fileJson.getJSONObject("result").getString("file_path")

                // Step 2: stream download
                val url      = URL("$FILE_BASE_URL${cfg.token}/$filePath")
                val tempFile = File(context.cacheDir, backup.fileName)
                val conn     = (url.openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout    = 60_000
                }
                try {
                    // Never read an HTTP error through inputStream: the exception it throws carries
                    // this address, and the address holds the bot token.
                    val code = conn.responseCode
                    if (code !in 200..299) throw java.io.IOException("Telegram answered HTTP $code")
                    conn.inputStream.use { input ->
                        tempFile.outputStream().use { out -> input.copyTo(out) }
                    }
                } finally {
                    conn.disconnect()
                }

                _state.value = TelegramState.Success("Downloaded ${backup.fileName} ✓")
                tempFile

            } catch (e: Exception) {
                Log.e(TAG, "downloadBackup failed", e)
                _state.value = TelegramState.Error("Download failed: ${telegramErrorText(e, _config.value?.token)}")
                null
            }
        }

    /**
     * Removes [backup] from the restore list and, when Telegram still permits it,
     * deletes the document message from the chat.
     *
     * The Bot API only lets a bot delete its own messages for 48 hours, and entries
     * recorded before we tracked `message_id` have nothing to delete against. Either
     * way the local registry entry goes — the list is the thing the user is managing —
     * and the result says whether the chat copy survived.
     */
    suspend fun deleteBackup(backup: TelegramBackupFile) = withContext(Dispatchers.IO) {
        val cfg = _config.value
        _state.value = TelegramState.InProgress("Deleting ${backup.fileName}…")

        val chatDeleted = if (cfg == null || backup.messageId == 0L) false else try {
            getRequest(
                "$BASE_URL${cfg.token}/deleteMessage" +
                    "?chat_id=${cfg.chatId}&message_id=${backup.messageId}"
            ).optBoolean("ok", false)
        } catch (e: Exception) {
            // Telegram answers 400 (→ IOException on getInputStream) for a message
            // that is too old, already gone, or not the bot's to delete.
            Log.w(TAG, "deleteMessage failed for ${backup.fileName}: ${e.message}")
            false
        }

        removeSentFile(backup.fileId)

        _state.value = TelegramState.Success(
            if (chatDeleted) {
                "Deleted ✓\n${backup.fileName}"
            } else {
                "Removed from the list ✓\n${backup.fileName}\n" +
                    "The Telegram message is still in your chat — bots can only delete " +
                    "their own messages for 48 hours, so remove it there yourself."
            }
        )
        Log.i(TAG, "Deleted backup ${backup.fileName} (chat message deleted=$chatDeleted)")
    }

    fun clearTelegramBackups() {
        _telegramBackups.value = emptyList()
    }

    // ── Auto backup scheduling ────────────────────────────────────────────────

    fun scheduleAutoBackup() {
        val days = _schedule.value.days
        // Wi-Fi-only backups stream the whole .db (up to 50 MB) over the network, so on a
        // metered mobile connection they can eat a limited data plan. UNMETERED restricts the
        // worker to unmetered networks (typically Wi-Fi); CONNECTED allows any connection.
        val networkType = if (_wifiOnly.value) NetworkType.UNMETERED else NetworkType.CONNECTED
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .build()
        val request = PeriodicWorkRequestBuilder<TelegramBackupWorker>(days, TimeUnit.DAYS)
            // Without an initial delay, WorkManager fires the worker immediately on first
            // enqueue (and on every UPDATE re-enqueue). Delaying by the full period means
            // the first run happens after one interval, matching user expectations.
            .setInitialDelay(days, TimeUnit.DAYS)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            TelegramBackupWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
        Log.i(
            TAG,
            "Auto backup scheduled every $days day(s), first run in $days day(s), " +
                "network=${if (_wifiOnly.value) "Wi-Fi only" else "any"}"
        )
    }

    fun cancelAutoBackup() {
        WorkManager.getInstance(context).cancelUniqueWork(TelegramBackupWorker.WORK_NAME)
        Log.i(TAG, "Auto backup cancelled")
    }

    /** Called by TelegramBackupWorker after a successful run to persist the timestamp. */
    fun recordAutoBackup(timestamp: String) {
        prefs.edit().putString(KEY_LAST_AUTO_BACKUP, timestamp).apply()
    }

    /**
     * The last scheduled backup that came out over [TELEGRAM_MAX_FILE_SIZE_BYTES], as
     * (database bytes, archive bytes); null when there is none, or one has fitted since.
     * TelegramBackupWorker scales it to today's database instead of compressing again.
     */
    fun lastOversizedAutoBackup(): Pair<Long, Long>? {
        val dbBytes = prefs.getLong(KEY_OVERSIZE_DB_BYTES, 0L)
        val archiveBytes = prefs.getLong(KEY_OVERSIZE_ARCHIVE_BYTES, 0L)
        return if (dbBytes > 0L && archiveBytes > 0L) dbBytes to archiveBytes else null
    }

    fun recordOversizedAutoBackup(dbBytes: Long, archiveBytes: Long) {
        prefs.edit()
            .putLong(KEY_OVERSIZE_DB_BYTES, dbBytes)
            .putLong(KEY_OVERSIZE_ARCHIVE_BYTES, archiveBytes)
            .apply()
    }

    fun clearOversizedAutoBackup() {
        prefs.edit()
            .remove(KEY_OVERSIZE_DB_BYTES)
            .remove(KEY_OVERSIZE_ARCHIVE_BYTES)
            .apply()
    }

    fun resetState() {
        _state.value = TelegramState.Idle
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /**
     * POSTs a form-encoded body. Message text goes in the body rather than the query
     * string so a long summary can't blow the URL length, and so the encoding is UTF-8
     * end to end (emoji in the card, € in the cost line).
     */
    private fun postForm(urlString: String, params: Map<String, String>): JSONObject {
        val body = params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }.toByteArray(Charsets.UTF_8)

        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
            setFixedLengthStreamingMode(body.size)
        }
        val responseBody = try {
            conn.outputStream.use { it.write(body) }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().readText()
            } else {
                conn.errorStream?.bufferedReader()?.readText() ?: """{"ok":false}"""
            }
        } finally {
            conn.disconnect()
        }
        return JSONObject(responseBody)
    }

    /**
     * A Bot API GET, answered as JSON whether it succeeded or not ([telegramResponse]); callers
     * check "ok". An HTTP error is read from errorStream: reading it through inputStream throws an
     * exception whose message is [urlString], bot token and all, and that message used to reach
     * the screen.
     */
    private fun getRequest(urlString: String): JSONObject {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 10_000
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let { BufferedReader(InputStreamReader(it)).use { r -> r.readText() } }
            return telegramResponse(code, body)
        } finally {
            conn.disconnect()
        }
    }
}

/** A bot token where a Bot API address carries it: "bot123456789:AAF…". */
private val BOT_TOKEN_IN_TEXT = Regex("""bot\d+:[A-Za-z0-9_-]+""")

/**
 * [text] with the bot token masked. Every Bot API address holds the token
 * (`https://api.telegram.org/bot<token>/getFile…`), and Android's HttpURLConnection names the
 * address in the exception it throws for an HTTP error, so an error message shown or logged as it
 * comes can show the token. [token], when known, is masked wherever it appears on its own too.
 */
internal fun redactBotToken(text: String, token: String? = null): String {
    val masked = BOT_TOKEN_IN_TEXT.replace(text, "bot•••")
    return if (token.isNullOrBlank()) masked else masked.replace(token, "•••")
}

/** An exception's message fit for the banner or diag.log: the token masked, the type when it has no message. */
internal fun telegramErrorText(e: Throwable, token: String? = null): String =
    redactBotToken(e.message ?: e.javaClass.simpleName, token)

/**
 * A Bot API answer as JSON, error or not. Telegram answers errors with a JSON body too
 * (`{"ok":false,"error_code":400,"description":"Bad Request: file is too big"}`), which callers
 * read as they read a success; a body that isn't JSON becomes `{"ok":false}` with the HTTP status.
 */
internal fun telegramResponse(httpCode: Int, body: String?): JSONObject =
    body?.let { runCatching { JSONObject(it) }.getOrNull() }
        ?: JSONObject().put("ok", false).put("error_code", httpCode).put("description", "HTTP $httpCode")

/** Telegram's reason for an answer that isn't "ok" ("Bad Request: file is too big"). */
internal fun telegramDescription(json: JSONObject): String =
    json.optString("description").ifBlank { "HTTP ${json.optInt("error_code")}" }

/**
 * Why a backup over [TelegramManager.TELEGRAM_MAX_DOWNLOAD_BYTES] can't be restored from the list,
 * and the way that works. [bytes] is 0 when the registry never learnt the size.
 */
internal fun tooBigToDownload(bytes: Long): String {
    val size = if (bytes > 0) "%.1f MB".format(java.util.Locale.ROOT, bytes / (1024.0 * 1024.0)) else "over 20 MB"
    return "This backup is $size, and Telegram lets the app download at most 20 MB. " +
        "Save it from the Telegram chat on your phone, upload it to Backups (Download) in the " +
        "web companion's Files tab, and restore it from the backup list."
}
