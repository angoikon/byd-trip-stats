package com.byd.tripstats.media

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.MainThread
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.byd.tripstats.BuildConfig
import com.byd.tripstats.util.BootAnchor
import com.byd.tripstats.util.DiagLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the dashboard's top bar and the floating trip card show. */
sealed interface MusicState {
    /** No player to show or open. */
    object Hidden : MusicState

    /** Nothing playing; the car has Spotify, which a tap opens. */
    object Idle : MusicState

    @Immutable
    data class Track(
        val packageName: String,
        val appName: String,
        val title: String?,
        val artist: String?,
        val cover: ImageBitmap?,
        val playing: Boolean,
        val canPlayPause: Boolean,
        val canPrevious: Boolean,
        val canNext: Boolean,
        val canSeek: Boolean,
        val durationMs: Long,
        val reportedPositionMs: Long,
        val reportedAtMs: Long,
        val speed: Float,
    ) : MusicState {
        fun positionMs(nowMs: Long = SystemClock.elapsedRealtime()): Long =
            positionAt(reportedPositionMs, reportedAtMs, speed, playing, durationMs, nowMs)
    }
}

/**
 * What's playing on the head unit, and its previous, play/pause and next, for the dashboard's top bar
 * and the floating trip card.
 * It drives whichever app plays; it plays nothing itself.
 *
 * Two ways in:
 *  - **Android's list of media sessions**, which takes notification access: on DiLink 3 in Always On
 *    the boot listener holds it already ([BootAnchor]). It covers every player.
 *  - **Spotify's own media service**, everywhere that access is missing: in Deep Sleep, which gives it
 *    up because the listener would restart the app after every switch-off; on DiLink 5, whose build
 *    leaves the listener out for the same reason (a relaunch racing the SDK injection); on DiLink 100.
 *    Spotify only, and Spotify decides whether to let the app in.
 *
 * Watches only while the dashboard or the full floating card is on screen ([start], [stop]), so
 * nothing runs or stays bound otherwise. Plain Android calls, no BYD SDK. Nothing may throw out of
 * here: [start] runs with the dashboard's first composition, and on DiLink 5 a crash there is a
 * relaunch loop.
 *
 * Nothing leaves the car from here: covers come from the player on the device, and `diag.log`, which
 * people share, never gets a title or an artist. Only [LyricsFinder] goes online, once allowed.
 */
object MusicControls {
    private const val TAG = "Music"
    private const val BROWSER_ACTION = "android.media.browse.MediaBrowserService"
    private const val COVER_PX = 512
    /** How long a track stays shown while the player reports none: a seek takes Spotify about half a second. */
    private const val GAP_MS = 3_000L
    private const val COVER_MAX_BYTES = 8 * 1024 * 1024

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<MusicState>(MusicState.Hidden)
    val state: StateFlow<MusicState> = _state.asStateFlow()

    private var watchers = 0
    private var app: Context? = null
    private var sessionManager: MediaSessionManager? = null
    private var browser: MediaBrowser? = null
    private var controllers: List<MediaController> = emptyList()
    private var current: MediaController? = null
    private var followed: String? = null
    private var lastRoute: String? = null

    /** A track was read since [start], so the one in [state] isn't left over from an earlier visit. */
    private var trackSeen = false
    private var gapJob: Job? = null
    private var gapOver = false
    private var gapSinceMs = 0L
    private var gapLogged = false

    private var coverKey: Any? = null
    private var cover: ImageBitmap? = null
    private var coverJob: Job? = null

    // ── Watching ──────────────────────────────────────────────────────────────

    @MainThread
    fun start(context: Context) {
        if (watchers++ > 0) return
        val ctx = context.applicationContext
        app = ctx
        guarded("start") { if (!watchSessions(ctx)) connectSpotify(ctx) }
    }

    @MainThread
    fun stop() {
        if (watchers == 0 || --watchers > 0) return
        runCatching { sessionManager?.removeOnActiveSessionsChangedListener(sessionsChanged) }
        sessionManager = null
        disconnectSpotify()
        follow(emptyList())
        current = null
        trackSeen = false
        coverJob?.cancel()
        // One that was still loading is asked for again next time.
        if (cover == null) coverKey = null
    }

    private inline fun guarded(what: String, block: () -> Unit) {
        runCatching(block).onFailure { e ->
            app?.let { DiagLog.event(it, TAG, "$what failed: ${e.javaClass.simpleName}") }
        }
    }

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        if (watchers > 0) guarded("session change") {
            follow(list.orEmpty())
            refresh()
            app?.let(::testSpotifyDirectOnce)
        }
    }

    /** Every player, through the boot listener's notification access; false where that isn't held. */
    private fun watchSessions(ctx: Context): Boolean {
        val listener = ComponentName.unflattenFromString(BootAnchor.COMPONENT) ?: return false
        return runCatching {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm?.isNotificationListenerAccessGranted(listener) != true) return false
            val msm = ctx.getSystemService(MediaSessionManager::class.java) ?: return false
            val now = msm.getActiveSessions(listener)
            msm.addOnActiveSessionsChangedListener(sessionsChanged, listener, main)
            sessionManager = msm
            follow(now)
            logRoute(ctx, "every player, through the media sessions")
            refresh()
            testSpotifyDirectOnce(ctx)
        }.onFailure {
            // Access withdrawn between the check and the call (a switch to Deep Sleep).
            DiagLog.event(ctx, TAG, "media sessions not readable: ${it.javaClass.simpleName}")
        }.isSuccess
    }

    /** Callbacks on every session, as any of them may be the next to play. */
    private fun follow(list: List<MediaController>) {
        controllers.forEach { c -> runCatching { c.unregisterCallback(callback) } }
        controllers = list
        list.forEach { c -> runCatching { c.registerCallback(callback, main) } }
    }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = refresh()
        override fun onMetadataChanged(metadata: MediaMetadata?) = refresh()
        override fun onSessionDestroyed() = refresh()
    }

    // ── Spotify's own service ─────────────────────────────────────────────────

    /** Spotify's, by its usual name; else by any that carries it, as only the dev Seal's is known. */
    private fun spotifyService(ctx: Context): ComponentName? = runCatching {
        val services = ctx.packageManager.queryIntentServices(Intent(BROWSER_ACTION), 0)
            .mapNotNull { it.serviceInfo }
            .filter { it.exported }
        val spotify = services.firstOrNull { it.packageName == SPOTIFY_PACKAGE }
            ?: services.firstOrNull { it.packageName.contains("spotify", ignoreCase = true) }
        spotify?.let { ComponentName(it.packageName, it.name) }
    }.getOrNull()

    private fun connectSpotify(ctx: Context) {
        val service = spotifyService(ctx) ?: run {
            logRoute(ctx, "off — no Spotify media service on this head unit, and no access to the media sessions")
            _state.value = MusicState.Hidden
            return
        }
        openBrowser(ctx, service, keep = { browser = it }) { mb ->
            // An answer that comes after the dashboard left the screen is dropped.
            if (watchers == 0 || (mb != null && browser !== mb)) return@openBrowser
            val controller = mb?.let { runCatching { MediaController(ctx, it.sessionToken) }.getOrNull() }
            if (controller == null) {
                logRoute(ctx, "off — Spotify refused or dropped the direct connection, and no access to the media sessions")
                disconnectSpotify()
                follow(emptyList())
                _state.value = MusicState.Hidden
            } else {
                logRoute(ctx, "Spotify only, connected directly")
                follow(listOf(controller))
                followed = service.packageName
                refresh()
            }
        }
    }

    private fun disconnectSpotify() {
        endGap()
        browser?.let { b -> runCatching { b.disconnect() } }
        browser = null
    }

    /** Connects to [service]; [onResult] gets the connected browser, or null when it didn't connect. */
    private fun openBrowser(
        ctx: Context,
        service: ComponentName,
        keep: (MediaBrowser?) -> Unit,
        onResult: (MediaBrowser?) -> Unit,
    ) {
        var made: MediaBrowser? = null
        val connection = object : MediaBrowser.ConnectionCallback() {
            override fun onConnected() = guarded("connection") { onResult(made) }
            override fun onConnectionFailed() = guarded("connection") { onResult(null) }
            override fun onConnectionSuspended() = guarded("connection") { onResult(null) }
        }
        runCatching {
            made = MediaBrowser(ctx, service, connection, null).also(keep)
            made?.connect()
        }.onFailure { onResult(null) }
    }

    /**
     * Betas only, once per version: whether Spotify also lets the app in directly, noted in `diag.log`.
     * That decides whether the controls can work in Deep Sleep, where the media sessions are out of
     * reach. Asked only while Spotify is running, so it starts nothing.
     */
    private fun testSpotifyDirectOnce(ctx: Context) {
        if (!BuildConfig.VERSION_NAME.contains("beta")) return
        if (controllers.none { it.packageName == SPOTIFY_PACKAGE }) return
        val prefs = ctx.getSharedPreferences("music_controls", Context.MODE_PRIVATE)
        if (prefs.getInt("direct_test_version", 0) == BuildConfig.VERSION_CODE) return
        val service = spotifyService(ctx) ?: return
        prefs.edit().putInt("direct_test_version", BuildConfig.VERSION_CODE).apply()
        openBrowser(ctx, service, keep = {}) { mb ->
            val outcome = if (mb == null) "refused" else runCatching {
                val c = MediaController(ctx, mb.sessionToken)
                "accepted (title=${c.metadata?.let(::titleOf) != null}, actions=${c.playbackState?.actions ?: 0})"
            }.getOrElse { "connected, but no session: ${it.javaClass.simpleName}" }
            DiagLog.event(ctx, TAG, "test: direct connection to Spotify $outcome")
            mb?.let { runCatching { it.disconnect() } }
        }
    }

    private fun logRoute(ctx: Context, route: String) {
        if (route == lastRoute) return
        lastRoute = route
        DiagLog.event(ctx, TAG, "music controls: $route")
    }

    // ── What to show ──────────────────────────────────────────────────────────

    private fun titleOf(m: MediaMetadata): String? =
        firstText(m.getText(MediaMetadata.METADATA_KEY_TITLE), m.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE))

    private fun artistOf(m: MediaMetadata): String? = firstText(
        m.getText(MediaMetadata.METADATA_KEY_ARTIST),
        m.getText(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
        m.getText(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
    )

    private fun refresh() {
        val ctx = app ?: return
        if (watchers == 0) return
        runCatching { publish(ctx) }.onFailure {
            DiagLog.event(ctx, TAG, "couldn't read the player: ${it.javaClass.simpleName}")
        }
    }

    private fun publish(ctx: Context) {
        val read = controllers.map { c -> Triple(c, c.playbackState, c.metadata) }
        val index = pickSession(
            read.map { (c, s, m) ->
                SessionCandidate(c.packageName.orEmpty(), s?.state ?: PlaybackState.STATE_NONE, m?.let(::titleOf) != null)
            },
            followed,
        )
        val shown = (_state.value as? MusicState.Track)?.takeIf { trackSeen }
        val gap = shown != null && (
            index == null || read[index].let { (c, _, m) ->
                c.packageName == shown.packageName && isGap(
                    shown.title, shown.durationMs,
                    m?.let(::titleOf), m?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
                )
            }
        )
        if (gap && holdThroughGap()) return
        if (gapJob != null && !gapOver && !gapLogged) {
            // Once per run, so a tester's diag.log shows how long their player needs.
            gapLogged = true
            DiagLog.event(ctx, TAG, "the player had no track for ${SystemClock.elapsedRealtime() - gapSinceMs} ms")
        }
        endGap()
        if (index == null) {
            current = null
            trackSeen = false
            _state.value = if (spotifyLauncher(ctx) != null) MusicState.Idle else MusicState.Hidden
            return
        }
        val (controller, playback, metadata) = read[index]
        current = controller
        followed = controller.packageName
        val playing = isActivelyPlaying(playback?.state ?: PlaybackState.STATE_NONE)
        val duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0) ?: 0L
        val actions = playerActions(playback?.actions ?: 0L, playing, duration)
        loadCover(ctx, metadata)
        trackSeen = true
        _state.value = MusicState.Track(
            packageName = controller.packageName,
            appName = appName(ctx, controller.packageName),
            title = metadata?.let(::titleOf),
            artist = metadata?.let(::artistOf),
            cover = cover,
            playing = playing,
            canPlayPause = actions.playPause,
            canPrevious = actions.previous,
            canNext = actions.next,
            canSeek = actions.seek,
            durationMs = duration,
            reportedPositionMs = playback?.position?.coerceAtLeast(0) ?: 0L,
            reportedAtMs = playback?.lastPositionUpdateTime ?: 0L,
            speed = playback?.playbackSpeed ?: 1f,
        )
    }

    /**
     * The player has nothing complete to say about the track shown: true while that may still be a
     * seek or a change of track. What is shown stays, and with it the larger view and its lyrics,
     * which would close without a track.
     */
    private fun holdThroughGap(): Boolean {
        if (gapOver) return false
        if (gapJob == null) {
            gapSinceMs = SystemClock.elapsedRealtime()
            gapJob = scope.launch {
                delay(GAP_MS)
                gapOver = true
                refresh()
            }
        }
        return true
    }

    private fun endGap() {
        gapJob?.cancel()
        gapJob = null
        gapOver = false
    }

    private val appNames = HashMap<String, String>()

    private fun appName(ctx: Context, packageName: String): String = appNames.getOrPut(packageName) {
        if (packageName == SPOTIFY_PACKAGE) return@getOrPut "Spotify"
        runCatching {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        }.getOrDefault(packageName)
    }

    // ── Cover ─────────────────────────────────────────────────────────────────

    /** The track's cover, read once per track: a picture in the metadata, or the player's own `content://`. */
    private fun loadCover(ctx: Context, metadata: MediaMetadata?) {
        val uri = metadata?.let { m ->
            listOf(
                MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
                MediaMetadata.METADATA_KEY_ART_URI,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI,
            ).firstNotNullOfOrNull { key -> m.getString(key)?.takeIf(::isLocalCover) }
        }
        val picture = if (uri != null) null else metadata?.let { m ->
            m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        }
        // A picture is a new object in every read of the metadata, so the track names it.
        val key: Any? = uri ?: picture?.let { "${titleOf(metadata!!)}|${artistOf(metadata)}|${it.width}x${it.height}" }
        if (key == coverKey) return
        coverKey = key
        coverJob?.cancel()
        cover = picture?.asImageBitmap()
        if (uri == null) return
        coverJob = scope.launch {
            // A player can announce a track a moment before its picture is ready.
            val loaded = readCover(ctx, uri) ?: run { delay(1_500); readCover(ctx, uri) }
            if (coverKey != key) return@launch
            if (loaded == null) {
                DiagLog.event(ctx, TAG, "cover not readable from $followed")
                return@launch
            }
            cover = loaded.asImageBitmap()
            (_state.value as? MusicState.Track)?.let { _state.value = it.copy(cover = cover) }
        }
    }

    private suspend fun readCover(ctx: Context, uri: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = ctx.contentResolver.openInputStream(Uri.parse(uri))?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    if (out.size() > COVER_MAX_BYTES) return@runCatching null
                }
                out.toByteArray()
            } ?: return@runCatching null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0) return@runCatching null
            BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size,
                BitmapFactory.Options().apply {
                    inSampleSize = coverSampleSize(bounds.outWidth, bounds.outHeight, COVER_PX)
                },
            )
        }.getOrNull()
    }

    // ── Commands ──────────────────────────────────────────────────────────────

    fun previous() = command { it.skipToPrevious() }
    fun next() = command { it.skipToNext() }
    fun seekTo(positionMs: Long) = command { it.seekTo(positionMs) }
    fun playPause() {
        val playing = (_state.value as? MusicState.Track)?.playing ?: return
        command { if (playing) it.pause() else it.play() }
    }

    private fun command(send: (MediaController.TransportControls) -> Unit) {
        val controller = current ?: return
        runCatching { send(controller.transportControls) }.onFailure {
            app?.let { ctx -> DiagLog.event(ctx, TAG, "command failed: ${it.javaClass.simpleName}") }
        }
    }

    // ── Opening the player ────────────────────────────────────────────────────

    /** On the car Spotify's icon belongs to BYD's app in front of it; the player itself has none. */
    private fun spotifyLauncher(ctx: Context): Intent? =
        ctx.packageManager.getLaunchIntentForPackage(SPOTIFY_BYD_LAUNCHER)
            ?: ctx.packageManager.getLaunchIntentForPackage(SPOTIFY_PACKAGE)

    /** Opens the app that plays, or Spotify when nothing does. */
    fun openPlayer(context: Context) {
        val packageName = (_state.value as? MusicState.Track)?.packageName ?: SPOTIFY_PACKAGE
        runCatching {
            // The screen the player names for itself; Spotify on the car names none.
            current?.sessionActivity?.let { it.send(); return }
            val intent = if (packageName == SPOTIFY_PACKAGE) spotifyLauncher(context)
            else context.packageManager.getLaunchIntentForPackage(packageName)
            intent?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }.onFailure { DiagLog.event(context, TAG, "couldn't open $packageName: ${it.javaClass.simpleName}") }
    }
}
