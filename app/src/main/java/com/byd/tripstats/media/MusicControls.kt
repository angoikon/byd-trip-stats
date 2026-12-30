package com.byd.tripstats.media

import android.app.ActivityOptions
import android.app.Application
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.Rating
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.KeyEvent
import androidx.annotation.MainThread
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.byd.tripstats.service.CameraScreenWatch
import com.byd.tripstats.ui.viewmodel.AppViewModels
import com.byd.tripstats.util.BootAnchor
import com.byd.tripstats.util.DiagLog
import com.byd.tripstats.util.HiddenRadio
import com.byd.tripstats.util.MusicAccess
import com.byd.tripstats.util.OpenOnSwitchOn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What the dashboard's music controls show. */
sealed interface MusicState {
    /** No player to show or open. */
    object Hidden : MusicState

    /** Nothing playing; a tap offers the sources, or opens Spotify where there is no list of them. */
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
        /** Holding previous or next searches for a station ([searchStation]). */
        val canSearchStations: Boolean,
        /** The car's radio, with a list of favourites to open ([openFavourites]). */
        val hasFavourites: Boolean,
        /** Enough of them are known for previous and next to step through ([playFavourite]). */
        val stepsFavourites: Boolean,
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
 * What's playing on the head unit, and its previous, play/pause and next, for the dashboard's top bar.
 * It drives whichever app plays; it plays nothing itself.
 *
 * Two ways in:
 *  - **Android's list of media sessions**, which takes notification access: on DiLink 3 the app
 *    approves a listener for it over the adb channel ([MusicAccess]), in either background mode. It
 *    covers every player.
 *  - **Spotify's own media service**, everywhere that access is missing: on DiLink 5, whose build has
 *    no listener (a relaunch racing the SDK injection), on DiLink 100, and on DiLink 3 until the
 *    access is granted. Spotify only, and Spotify decides whether to let the app in.
 *
 * Watches only while the dashboard is on screen ([start], [stop]), so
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

    private val _sources = MutableStateFlow<List<MusicSource>>(emptyList())

    /** What the car can play, for the source list; empty where the app can't switch (see [select]). */
    val sources: StateFlow<List<MusicSource>> = _sources.asStateFlow()
    private var bydSwitchable = false
    private var spotifyHere = false
    private var switchJob: Job? = null

    /** The car radio's favourites heard so far. */
    private var favourites: Set<RadioStation> = emptySet()
    private var heard: Pair<RadioStation, Boolean>? = null
    private var heardJob: Job? = null
    private var tuningTo: RadioStation? = null
    private var hiddenMisses = 0

    /** BYD's screen covers the dashboard only while the source changes: the floating trip card stays down. */
    @Volatile var switching = false
        private set

    private var coverKey: Any? = null
    private var cover: ImageBitmap? = null
    private var coverJob: Job? = null

    // ── Watching ──────────────────────────────────────────────────────────────

    @MainThread
    fun start(context: Context) {
        if (watchers++ > 0) return
        val ctx = context.applicationContext
        app = ctx
        guarded("start") {
            if (watchSessions(ctx)) return
            connectSpotify(ctx)
            // Not granted yet (first start, or the adb channel was down): asked for now, and used at once.
            scope.launch {
                if (!MusicAccess.sync(ctx) || watchers == 0 || sessionManager != null) return@launch
                guarded("access") {
                    disconnectSpotify()
                    if (!watchSessions(ctx)) connectSpotify(ctx)
                }
            }
        }
    }

    @MainThread
    fun stop() {
        if (watchers == 0 || --watchers > 0) return
        runCatching { sessionManager?.removeOnActiveSessionsChangedListener(sessionsChanged) }
        sessionManager = null
        disconnectSpotify()
        follow(emptyList())
        current = null
        bydSwitchable = false
        _sources.value = emptyList()
        trackSeen = false
        heardJob?.cancel()
        heard = null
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
        }
    }

    /** Every player, through notification access; false where none is held. */
    private fun watchSessions(ctx: Context): Boolean {
        return runCatching {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return false
            val listener = listOf(MusicAccess.COMPONENT, BootAnchor.COMPONENT)
                .mapNotNull(ComponentName::unflattenFromString)
                .firstOrNull(nm::isNotificationListenerAccessGranted) ?: return false
            val msm = ctx.getSystemService(MediaSessionManager::class.java) ?: return false
            val now = msm.getActiveSessions(listener)
            msm.addOnActiveSessionsChangedListener(sessionsChanged, listener, main)
            sessionManager = msm
            bydSwitchable = MusicAccess.canSwitchBydSources && bydScreenIsOpen(ctx)
            spotifyHere = spotifyLauncher(ctx) != null
            if (bydSwitchable) loadFavourites(ctx)
            follow(now)
            // Where the app doesn't switch BYD's sources yet, a tester's log says whether it could.
            val bydScreen = if (MusicAccess.canSwitchBydSources) "" else "; BYD's media screen ${if (bydScreenIsOpen(ctx)) "can" else "can't"} be opened"
            logRoute(ctx, "every player, through the media sessions$bydScreen")
            refresh()
        }.onFailure {
            // Access withdrawn between the check and the call.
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
        runCatching {
            if (bydSwitchable) learnFavourite(ctx)
            publish(ctx)
            _sources.value = if (bydSwitchable) sourcesNow(ctx) else emptyList()
        }.onFailure {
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
            _state.value = if (bydSwitchable || spotifyLauncher(ctx) != null) MusicState.Idle else MusicState.Hidden
            return
        }
        val (controller, playback, metadata) = read[index]
        current = controller
        followed = controller.packageName
        val playing = isActivelyPlaying(playback?.state ?: PlaybackState.STATE_NONE)
        val duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0) ?: 0L
        val actions = playerActions(playback?.actions ?: 0L, playing, duration)
        val bydMode = if (bydSwitchable && controller.packageName == BYD_MEDIA_PACKAGE) metadata?.number(BYD_META_MODE) else null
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
            canSearchStations = searchesStations(bydMode),
            hasFavourites = bydMode == 0L,
            stepsFavourites = bydMode == 0L && favourites.size >= FAVOURITES_TO_STEP_THROUGH,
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

    /**
     * Searches up or down for the next frequency with a signal, on the car's radio: what holding the
     * wheel's button does. That is a key of BYD's own, which its Android lets any app send to a player
     * (read in the dev Seal's firmware, 2026-12-26). One key is one search; any command during it only
     * stops it.
     */
    fun searchStation(up: Boolean) {
        val controller = current ?: return
        val ctx = app ?: return
        runCatching {
            controller.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_DOWN, if (up) BYD_KEY_NEXT_HELD else BYD_KEY_PREVIOUS_HELD))
        }.onSuccess { taken ->
            DiagLog.event(ctx, TAG, "station search ${if (up) "up" else "down"}: ${if (taken) "sent" else "refused"}")
        }.onFailure { DiagLog.event(ctx, TAG, "station search failed: ${it.javaClass.simpleName}") }
    }

    // ── Choosing the source ───────────────────────────────────────────────────
    //
    // DiLink 3 only: it takes the list of media sessions, and BYD's screen as the dev
    // Seal has it (2026-12-24). BYD's own switching service is closed to other apps. Its screen isn't:
    // it takes a source by number, but comes to the front. So a source that is already loaded is just
    // told to play, and BYD's screen is opened only for a change it alone can make, and left again as
    // soon as the source plays (0.6 s there and back on the Seal, about a second the first time).

    /** BYD's screen, where it is there and open to other apps. */
    private fun bydScreenIsOpen(ctx: Context): Boolean = runCatching {
        ctx.packageManager.getActivityInfo(BYD_SCREEN, 0).let { it.exported && it.permission == null }
    }.getOrDefault(false)

    private fun bydScreenIntent(source: BydSource, action: Int = BYD_PLAY): Intent = Intent(BYD_START_MEDIA).setComponent(BYD_SCREEN)
        .putExtra("MediaMode", source.mediaMode)
        .putExtra("MediaAction", action)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** On the car's own display, whichever one BYD's screen was last on ([HiddenRadio]). */
    private fun startBydScreen(ctx: Context, intent: Intent) =
        ctx.startActivity(intent, ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle())

    private fun isOnBydSource(controller: MediaController, wanted: BydSource): Boolean? {
        val m = controller.metadata
        return isBydSource(wanted, m?.number(BYD_META_MODE), m?.number(BYD_META_SOURCE))
    }

    private fun MediaMetadata.number(key: String): Long? = if (containsKey(key)) getLong(key) else null

    /** The one shown, if it's this player's: a restarted player can leave its old session listed. */
    private fun controllerOf(packageName: String): MediaController? =
        current?.takeIf { it.packageName == packageName } ?: controllers.firstOrNull { it.packageName == packageName }

    private fun sourcesNow(ctx: Context): List<MusicSource> {
        val shown = (_state.value as? MusicState.Track)?.packageName
        val byd = controllerOf(BYD_MEDIA_PACKAGE)
        fun player(packageName: String) = MusicSource(
            packageName, byd = null, appName(ctx, packageName),
            current = packageName == shown, needsScreen = false,
        )
        return buildList {
            BydSource.values().forEach { source ->
                val loaded = byd != null && isOnBydSource(byd, source) == true
                add(
                    MusicSource(
                        BYD_MEDIA_PACKAGE, source, appName = "",
                        current = (shown == BYD_MEDIA_PACKAGE && loaded) ||
                            (shown == ANDROID_BLUETOOTH_PACKAGE && source == BydSource.BLUETOOTH),
                        needsScreen = !loaded,
                    )
                )
            }
            if (spotifyHere) add(player(SPOTIFY_PACKAGE))
            otherPlayers(controllers.map(::candidate), ctx.packageName).forEach { add(player(it)) }
        }
    }

    private fun candidate(c: MediaController) = SessionCandidate(
        c.packageName.orEmpty(), c.playbackState?.state ?: PlaybackState.STATE_NONE, c.metadata?.let(::titleOf) != null,
    )

    /**
     * Switches to [source]. True when its app opens to stay, for someone to choose what to play, so
     * the larger view can close behind it.
     */
    @MainThread
    fun select(context: Context, source: MusicSource): Boolean {
        val ctx = context.applicationContext
        if (source.current && (_state.value as? MusicState.Track)?.playing == true) return false
        val hasTrack = controllerOf(source.packageName)?.let { candidate(it).hasTitle } == true
        val step = switchStep(source.byd != null, source.needsScreen, hasTrack)
        onTheWay(ctx, "source ${source.byd?.name?.lowercase() ?: source.packageName}") { switchTo(ctx, source, step) }
        return step == SwitchStep.OPEN_APP
    }

    /** Runs [block], one at a time, with the sessions watched throughout; its answer goes to `diag.log`. */
    private fun onTheWay(ctx: Context, what: String, block: suspend () -> String) {
        val before = switchJob
        switchJob = scope.launch {
            before?.cancelAndJoin()
            // Keeps the sessions watched while BYD's screen covers the dashboard.
            start(ctx)
            try {
                DiagLog.event(ctx, TAG, "$what: ${block()}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DiagLog.event(ctx, TAG, "$what failed: ${e.javaClass.simpleName}")
            } finally {
                switching = false
                stop()
            }
        }
    }

    /** The dashboard watches too, beside the change of source itself. */
    private val dashboardOnScreen get() = watchers > 1

    private suspend fun switchTo(ctx: Context, source: MusicSource, step: SwitchStep): String = when (step) {
        SwitchStep.OPEN_APP -> {
            openApp(ctx, source.packageName)
            "nothing loaded, app opened"
        }
        SwitchStep.BYD_SCREEN -> throughBydScreen(ctx, source)
        SwitchStep.PLAY -> {
            controllerOf(source.packageName)?.transportControls?.play()
            when {
                waitUntilPlaying(source, atLeastMs = 0) -> "plays"
                !dashboardOnScreen -> "didn't answer play"
                source.byd != null -> "didn't answer play; ${throughBydScreen(ctx, source)}"
                else -> {
                    openApp(ctx, source.packageName)
                    "didn't answer play, app opened"
                }
            }
        }
    }

    private suspend fun throughBydScreen(ctx: Context, source: MusicSource): String {
        val from = SystemClock.elapsedRealtime()
        fun took() = "${SystemClock.elapsedRealtime() - from} ms"
        switching = true
        startBydScreen(ctx, bydScreenIntent(source.byd ?: return "not one of BYD's"))
        // No phone connected, say: BYD's screen shows why, and has the buttons for it.
        if (!waitUntilPlaying(source, atLeastMs = BYD_SCREEN_MIN_MS)) return "not playing after ${took()}, BYD's screen left open"
        return "plays, ${comeBack(ctx, CameraScreenWatch(ctx), animate = true, ::took)}"
    }

    /** Back to the front after BYD's screen, unless something else took its place ([mayComeBack]). */
    private suspend fun comeBack(ctx: Context, watch: CameraScreenWatch, animate: Boolean, took: () -> String): String {
        val screen = inFront(watch)
        val gear = AppViewModels.dashboard(ctx as Application).vehicleSnapshot.value?.gear
        if (!mayComeBack(gear, screen, ctx.packageName)) return "not come back after ${took()} (gear $gear, $screen in front)"
        val how = OpenOnSwitchOn.bringToFront(ctx, animate)
        withTimeoutOrNull(COME_BACK_MS) { while (!dashboardOnScreen) delay(POLL_MS) }
        return "back after ${took()}: $how"
    }

    private suspend fun inFront(watch: CameraScreenWatch): String? =
        withContext(Dispatchers.Default) { watch.look(); watch.screenInFront }

    // ── The radio's favourites ────────────────────────────────────────────────
    //
    // BYD keeps its list to itself and has no "next favourite" command. It does mark the station that
    // plays with a heart, and its screen tunes to a frequency. So the app remembers each favourite once
    // it has been heard, and forgets one that comes up without the heart.

    /**
     * Opens BYD's radio at its list of favourites, and stays there. The sessions are watched while it is
     * open, so that every favourite chosen there is known to [playFavourite] afterwards.
     */
    @MainThread
    fun openFavourites(context: Context) {
        val ctx = context.applicationContext
        onTheWay(ctx, "radio favourites") { throughFavourites(ctx) }
    }

    private suspend fun throughFavourites(ctx: Context): String {
        val from = SystemClock.elapsedRealtime()
        fun waited() = SystemClock.elapsedRealtime() - from
        fun known() = "${waited() / 1000} s, ${favourites.size} known"
        val watch = CameraScreenWatch(ctx)
        var opened = false
        startBydScreen(
            ctx,
            bydScreenIntent(BydSource.RADIO, BYD_NAVIGATE)
                .putExtra("MediaParams", Bundle().apply { putString("navigation_dest", "favorites") })
        )
        while (waited() < LIST_WATCH_MS) {
            delay(SCREEN_LOOK_MS)
            if (!dashboardOnScreen) opened = true
            else if (opened) return "closed after ${known()}"
            else if (waited() > SWITCH_WAIT_MS) return "BYD's screen didn't open"
            if (!opened) continue
            val screen = inFront(watch)
            if (screen != null && screen != BYD_MEDIA_PACKAGE) return "left for $screen after ${known()}"
        }
        return "still open after ${known()}"
    }

    /**
     * Tunes the radio to the favourite above the station it is on, or below. Only BYD's screen takes a
     * frequency: the daemon opens it where nobody sees it ([HiddenRadio]). Where that doesn't work it
     * shows for a moment instead or, when it [mayCover] nothing (split screen), the radio goes to the
     * next station.
     */
    @MainThread
    fun playFavourite(up: Boolean, mayCover: Boolean) {
        val ctx = app ?: return
        // A second tap before the first has arrived goes one further.
        val target = favouriteFrom(favourites, tuningTo ?: station(), up) ?: return
        tuningTo = target
        onTheWay(ctx, "favourite ${if (up) "up" else "down"}") {
            try {
                val hidden = tuneHidden(target)
                when {
                    hidden.first -> hidden.second
                    mayCover -> "${hidden.second}; ${tuneTo(ctx, target)}"
                    else -> {
                        if (up) next() else previous()
                        "${hidden.second}; next station instead"
                    }
                }
            } finally {
                if (tuningTo == target) tuningTo = null
            }
        }
    }

    private suspend fun arrivesAt(target: RadioStation, withinMs: Long = TUNE_WAIT_MS) =
        withTimeoutOrNull(withinMs) { while (station() != target) delay(TUNE_POLL_MS) } != null

    /** Whether the station came on, and what to log. */
    private suspend fun tuneHidden(target: RadioStation): Pair<Boolean, String> {
        if (hiddenMisses >= HIDDEN_TRIES) return false to "not hidden"
        val from = SystemClock.elapsedRealtime()
        // Twice, as a search that is running takes the first command as "stop".
        repeat(2) { round ->
            val radio = HiddenRadio()
            try {
                val refused = withContext(Dispatchers.IO) { radio.tune(target.band, target.frequency) }
                if (refused != null) return false to "not hidden: $refused"
                if (arrivesAt(target, HIDDEN_WAIT_MS)) {
                    hiddenMisses = 0
                    val secondTry = if (round > 0) " at the second try" else ""
                    return true to "tuned$secondTry in ${SystemClock.elapsedRealtime() - from} ms, hidden"
                }
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { radio.close() }
            }
        }
        // A car that takes the command and doesn't tune isn't asked, and waited for, at every tap.
        hiddenMisses++
        return false to "hidden, but not tuned"
    }

    private suspend fun tuneTo(ctx: Context, target: RadioStation): String {
        val from = SystemClock.elapsedRealtime()
        fun took() = "${SystemClock.elapsedRealtime() - from} ms"
        val tune = bydScreenIntent(BydSource.RADIO)
            .putExtra("MediaParams", Bundle().apply {
                putInt("radio_band", target.band)
                putInt("radiofreq", target.frequency)
            })
            .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        switching = true
        startBydScreen(ctx, tune)
        var result = "tuned in"
        if (!arrivesAt(target)) {
            // A search was running: the first command only stops it.
            startBydScreen(ctx, tune)
            result = if (arrivesAt(target)) "tuned at the second try in" else "not tuned in"
        }
        return "$result ${took()}, ${comeBack(ctx, CameraScreenWatch(ctx), animate = false, ::took)}"
    }

    /**
     * Learns whether the station that plays is a favourite. The frequency and the heart come one after
     * the other, so a pair counts once it has stood for a moment.
     */
    private fun learnFavourite(ctx: Context) {
        val now = heardStation()
        if (now == heard) return
        heard = now
        heardJob?.cancel()
        if (now == null) return
        heardJob = scope.launch {
            delay(HEARD_MS)
            val (station, favourite) = now
            if (favourite == (station in favourites)) return@launch
            favourites = if (favourite) favourites + station else favourites - station
            favouritePrefs(ctx).edit().putStringSet(KEY_FAVOURITES, favourites.map { it.stored() }.toSet()).apply()
            DiagLog.event(ctx, TAG, "radio favourite ${if (favourite) "learned" else "dropped"}: ${favourites.size} known")
            refresh()
        }
    }

    private fun heardStation(): Pair<RadioStation, Boolean>? {
        val byd = controllerOf(BYD_MEDIA_PACKAGE) ?: return null
        if (isOnBydSource(byd, BydSource.RADIO) != true || byd.playbackState?.extras?.getBoolean("is_search") == true) return null
        val rating = byd.metadata?.getRating(MediaMetadata.METADATA_KEY_USER_RATING)
            ?.takeIf { it.ratingStyle == Rating.RATING_HEART } ?: return null
        return station()?.let { it to rating.hasHeart() }
    }

    private fun favouritePrefs(ctx: Context) = ctx.getSharedPreferences("music_radio", Context.MODE_PRIVATE)

    private fun loadFavourites(ctx: Context) {
        favourites = storedFavourites(ctx).mapNotNull(RadioStation::fromStored).toSet()
    }

    /** For the settings backup, with [restoreFavourites]. */
    fun storedFavourites(context: Context): Set<String> =
        favouritePrefs(context).getStringSet(KEY_FAVOURITES, null).orEmpty().toSet()

    fun restoreFavourites(context: Context, stored: List<String>) {
        val stations = stored.mapNotNull(RadioStation::fromStored).toSet()
        if (stations.isEmpty()) return
        favouritePrefs(context).edit().putStringSet(KEY_FAVOURITES, stations.map { it.stored() }.toSet()).apply()
        main.post {
            if (bydSwitchable) favourites = stations
            refresh()
        }
    }

    /** Whether the arrows have said how favourites are learned, which they do once. */
    fun areFavouritesExplained(context: Context): Boolean = favouritePrefs(context).getBoolean(KEY_EXPLAINED, false)

    fun favouritesExplained(context: Context) = favouritePrefs(context).edit().putBoolean(KEY_EXPLAINED, true).apply()

    private fun station(): RadioStation? = controllerOf(BYD_MEDIA_PACKAGE)?.playbackState?.extras
        ?.takeIf { it.containsKey("radiofreq") }
        ?.let { RadioStation(it.getInt("band"), it.getInt("radiofreq")) }

    private suspend fun waitUntilPlaying(source: MusicSource, atLeastMs: Long): Boolean {
        val from = SystemClock.elapsedRealtime()
        while (true) {
            delay(POLL_MS)
            val waited = SystemClock.elapsedRealtime() - from
            if (waited >= atLeastMs && isPlaying(source)) return true
            if (waited >= SWITCH_WAIT_MS) return false
        }
    }

    private fun isPlaying(source: MusicSource): Boolean = controllers.any { c ->
        val state = c.playbackState?.state
        (state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING) && when {
            source.byd == null -> c.packageName == source.packageName
            c.packageName == ANDROID_BLUETOOTH_PACKAGE -> source.byd == BydSource.BLUETOOTH
            // One that doesn't say what it plays: believed once its screen has taken over.
            c.packageName == BYD_MEDIA_PACKAGE -> isOnBydSource(c, source.byd) ?: !dashboardOnScreen
            else -> false
        }
    }

    private const val BYD_START_MEDIA = "byd.intent.action.START_MEDIA"
    private const val BYD_META_MODE = "com.byd.mediacenter.metadata.MEDIA_MODE"
    private const val BYD_META_SOURCE = "com.byd.mediacenter.metadata.MEDIA_SOURCE"
    private val BYD_SCREEN = ComponentName(BYD_MEDIA_PACKAGE, "com.byd.mediacenter.main.MediaActivity")
    /** BYD's numbers for what its screen should do. */
    private const val BYD_PLAY = 1
    private const val BYD_NAVIGATE = 16
    /** The wheel's next and previous held down: KEYCODE_AUTO_MEDIA_NEXT_LP and _PREVIOUS_LP in BYD's Android. */
    private const val BYD_KEY_NEXT_HELD = 302
    private const val BYD_KEY_PREVIOUS_HELD = 303
    private const val POLL_MS = 100L
    private const val TUNE_POLL_MS = 30L
    private const val TUNE_WAIT_MS = 800L
    private const val HIDDEN_TRIES = 2
    /** Longer than with its screen showing: 0.6 to 0.8 s in all on the dev Seal (2026-12-28). */
    private const val HIDDEN_WAIT_MS = 1_200L
    private const val HEARD_MS = 600L
    private const val KEY_FAVOURITES = "favourites"
    private const val KEY_EXPLAINED = "favourites_explained"
    /** How long the stations chosen in BYD's list are followed. */
    private const val LIST_WATCH_MS = 180_000L
    private const val SCREEN_LOOK_MS = 1_000L
    private const val SWITCH_WAIT_MS = 4_000L
    private const val BYD_SCREEN_MIN_MS = 300L
    private const val COME_BACK_MS = 1_500L

    // ── Opening the player ────────────────────────────────────────────────────

    /** On the car Spotify's icon belongs to BYD's app in front of it; the player itself has none. */
    private fun spotifyLauncher(ctx: Context): Intent? =
        ctx.packageManager.getLaunchIntentForPackage(SPOTIFY_BYD_LAUNCHER)
            ?: ctx.packageManager.getLaunchIntentForPackage(SPOTIFY_PACKAGE)

    /** Opens the app that plays, or Spotify when nothing does. */
    fun openPlayer(context: Context) {
        // The screen the player names for itself; Spotify on the car names none.
        current?.sessionActivity?.let { if (runCatching { it.send() }.isSuccess) return }
        openApp(context, (_state.value as? MusicState.Track)?.packageName ?: SPOTIFY_PACKAGE)
    }

    private fun openApp(context: Context, packageName: String) {
        runCatching {
            val intent = if (packageName == SPOTIFY_PACKAGE) spotifyLauncher(context)
            else context.packageManager.getLaunchIntentForPackage(packageName)
            intent?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }.onFailure { DiagLog.event(context, TAG, "couldn't open $packageName: ${it.javaClass.simpleName}") }
    }
}
