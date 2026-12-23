package com.byd.tripstats.service

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.byd.tripstats.adb.AdbPermissionManager
import com.byd.tripstats.data.config.CarConfig
import com.byd.tripstats.data.entitlement.EntitlementManager
import com.byd.tripstats.data.preferences.DashboardLayout
import com.byd.tripstats.data.preferences.PreferencesManager
import com.byd.tripstats.data.repository.TripRepository
import com.byd.tripstats.data.repository.carOnForDisplay
import com.byd.tripstats.sdk.DiLink5Platform
import com.byd.tripstats.sdk.VehicleTelemetrySnapshot
import com.byd.tripstats.ui.screens.dashboard.FloatingTripBubble
import com.byd.tripstats.ui.screens.dashboard.FloatingTripCardWindow
import com.byd.tripstats.ui.screens.dashboard.floatingTripBubbleWindowSize
import com.byd.tripstats.ui.screens.dashboard.floatingTripCardWindowSize
import com.byd.tripstats.ui.viewmodel.AppViewModels
import com.byd.tripstats.util.DiagLog
import com.byd.tripstats.util.OverlayPermission
import com.byd.tripstats.util.exitReasonName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The floating trip card's settings: off unless the driver turns it on (the pop-out button on the
 * Essentials trip card, or Settings → Preferences → Appearance), full or compact, where it and its
 * bubble sit, and how large each card is drawn. Its own preferences file, read on every tick of
 * [FloatingTripCard].
 */
object FloatingTripCardPrefs {
    private const val PREFS = "floating_trip_card"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_COMPACT = "compact"
    private const val KEY_POS_X = "pos_x"
    private const val KEY_POS_Y = "pos_y"
    private const val KEY_BUBBLE_X = "bubble_x"
    private const val KEY_BUBBLE_Y = "bubble_y"
    private const val KEY_SCALE_FULL = "scale_full"
    private const val KEY_SCALE_COMPACT = "scale_compact"
    private const val KEY_UP_PID = "up_pid"
    private const val KEY_TURNED_OFF_AFTER_CRASH = "turned_off_after_crash"

    /**
     * How far the corner arrow can shrink or grow the card. Below about three quarters the full
     * card's names ("Last 10 km") get too small to read at a glance; the compact card is the
     * smaller choice.
     */
    const val MIN_SCALE = 0.75f
    const val MAX_SCALE = 1.4f

    fun isEnabled(context: Context): Boolean =
        runCatching { prefs(context).getBoolean(KEY_ENABLED, false) }.getOrDefault(false)

    fun isCompact(context: Context): Boolean =
        runCatching { prefs(context).getBoolean(KEY_COMPACT, false) }.getOrDefault(false)

    /** In the app only ([floating] false), or also floating, full or [compact]. */
    fun setChoice(context: Context, floating: Boolean, compact: Boolean) {
        runCatching {
            prefs(context).edit()
                .putBoolean(KEY_ENABLED, floating)
                .putBoolean(KEY_COMPACT, compact)
                // Chosen again: the crash note has been read.
                .remove(KEY_TURNED_OFF_AFTER_CRASH)
                .apply()
        }
    }

    /** The card's own full/compact button: the other card, still floating. */
    fun setCompact(context: Context, compact: Boolean) {
        runCatching { prefs(context).edit().putBoolean(KEY_COMPACT, compact).apply() }
    }

    /**
     * Whether the card turned itself off because the app ended in a crash while it was up
     * ([FloatingTripCard]'s crash guard). Settings → Appearance says so until it is switched on again.
     */
    fun turnedOffAfterCrash(context: Context): Boolean =
        runCatching { prefs(context).getBoolean(KEY_TURNED_OFF_AFTER_CRASH, false) }.getOrDefault(false)

    internal fun turnOffAfterCrash(context: Context) {
        runCatching {
            prefs(context).edit().putBoolean(KEY_ENABLED, false).putBoolean(KEY_TURNED_OFF_AFTER_CRASH, true).commit()
        }
    }

    /**
     * The process the card is up in, for the crash guard; 0 while it isn't. Set before the window
     * goes up and written at once ([upPid]): a crash in its first frame must still find it.
     */
    internal fun upPid(context: Context): Int =
        runCatching { prefs(context).getInt(KEY_UP_PID, 0) }.getOrDefault(0)

    internal fun markUp(context: Context, pid: Int) {
        runCatching { prefs(context).edit().putInt(KEY_UP_PID, pid).commit() }
    }

    internal fun clearUp(context: Context) {
        runCatching { prefs(context).edit().remove(KEY_UP_PID).apply() }
    }

    /** How large the full or the [compact] card is drawn: 1 is its own size. Each keeps its own. */
    fun scale(context: Context, compact: Boolean): Float = clampScale(
        runCatching { prefs(context).getFloat(if (compact) KEY_SCALE_COMPACT else KEY_SCALE_FULL, 1f) }.getOrDefault(1f)
    )

    fun saveScale(context: Context, compact: Boolean, scale: Float) {
        runCatching {
            prefs(context).edit().putFloat(if (compact) KEY_SCALE_COMPACT else KEY_SCALE_FULL, clampScale(scale)).apply()
        }
    }

    fun clampScale(scale: Float): Float = if (scale.isFinite()) scale.coerceIn(MIN_SCALE, MAX_SCALE) else 1f

    /** Saved top-left corner of the card ([bubble] false) or of its bubble, in pixels; null until moved. */
    fun position(context: Context, bubble: Boolean = false): Pair<Int, Int>? = runCatching {
        val p = prefs(context)
        val (keyX, keyY) = if (bubble) KEY_BUBBLE_X to KEY_BUBBLE_Y else KEY_POS_X to KEY_POS_Y
        if (!p.contains(keyX)) null else p.getInt(keyX, 0) to p.getInt(keyY, 0)
    }.getOrNull()

    fun savePosition(context: Context, x: Int, y: Int, bubble: Boolean = false) {
        val (keyX, keyY) = if (bubble) KEY_BUBBLE_X to KEY_BUBBLE_Y else KEY_POS_X to KEY_POS_Y
        runCatching { prefs(context).edit().putInt(keyX, x).putInt(keyY, y).apply() }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * Why the floating card is hidden right now, or null when it shows. Pure, for the tests: the card
 * shows while the car is on and the app's own screen isn't, in P as well as on the move, and never
 * in R, so it can't cover the reversing camera; nor once the driver has closed it ([closed]). Nor
 * while one of the car's camera screens is in front ([camera], asked last as it reads Android's
 * record): the cameras turned on by hand, and the reversing view that stays up for a moment after
 * R. Where the car doesn't report its gear (DiLink 5, some DiLink-3 cars), R can't be told from D,
 * so the camera watch is all that keeps the card off the reversing camera: there the card waits
 * until the watch can see.
 */
/** Why the card is hidden while the app is on screen and nothing else keeps it down: it goes up as the app leaves. */
internal const val HIDDEN_APP_ON_SCREEN = "app on screen"
internal const val HIDDEN_NO_PERMISSION = "no display-over-apps permission"

internal fun floatingTripCardHiddenBecause(
    enabled: Boolean,
    essentialsShown: Boolean,
    canDrawOverlays: Boolean,
    gearReported: Boolean,
    gear: String?,
    carOn: Boolean,
    appOnScreen: Boolean,
    closed: Boolean,
    camera: () -> CameraLook,
): String? = when {
    !enabled -> "off"
    !essentialsShown -> "Essentials isn't the layout"
    !canDrawOverlays -> HIDDEN_NO_PERMISSION
    gear == "R" -> "in R"
    !carOn -> "car off"
    appOnScreen -> HIDDEN_APP_ON_SCREEN
    closed -> "closed by the driver"
    else -> when (camera()) {
        CameraLook.CAMERA -> "camera on screen"
        CameraLook.BLIND -> if (gearReported) null else "no gear reading, and the camera watch can't see yet"
        CameraLook.OTHER -> null
    }
}

/**
 * The card's scale after the corner arrow has been dragged [dx], [dy] pixels from where it was
 * picked up, on a window then [startWidth] × [startHeight] at [startScale]. The top-left corner
 * stays put and the card keeps its shape, so the drag counts along the window's diagonal: the
 * corner follows the finger.
 */
internal fun resizedScale(startScale: Float, startWidth: Int, startHeight: Int, dx: Float, dy: Float): Float {
    val diagonal2 = startWidth.toFloat() * startWidth + startHeight.toFloat() * startHeight
    if (diagonal2 <= 0f) return FloatingTripCardPrefs.clampScale(startScale)
    return FloatingTripCardPrefs.clampScale(startScale * (1f + (dx * startWidth + dy * startHeight) / diagonal2))
}

/**
 * Whether the app's last process ended in a way the card may have caused ([reason]:
 * ApplicationExitInfo.REASON_*): a crash, a native crash or an ANR. A force-stop at switch-off,
 * low memory or an update don't count.
 */
internal fun floatingCardCrashExit(reason: Int): Boolean = reason == 4 || reason == 5 || reason == 6

/**
 * The driver's × and _ on the card, for this drive. × hides it until the app is opened or the car
 * has read off for [offMs] (switched off: a red light doesn't bring it back); _ shows the bubble
 * instead until the bubble is tapped, or the same switch-off. Kept in memory: a new process starts
 * with neither.
 */
internal class CardDismissal(private val offMs: Long) {
    var closed = false
        private set
    var minimised = false
        private set
    private var offSinceMs = 0L

    fun close() { closed = true }
    fun minimise() { minimised = true }
    fun restore() { minimised = false }

    /** The app's pop-out button: the card itself, whatever the driver did to it this drive. */
    fun popOut() {
        closed = false
        minimised = false
    }

    /** Returns what it forgot, for diag.log, or null. */
    fun update(carOn: Boolean, appOnScreen: Boolean, nowMs: Long): String? {
        var forgot: String? = null
        if (appOnScreen && closed) {
            closed = false
            forgot = "× (app opened)"
        }
        if (carOn) {
            offSinceMs = 0L
            return forgot
        }
        if (offSinceMs == 0L) offSinceMs = nowMs
        if (nowMs - offSinceMs >= offMs && (closed || minimised)) {
            forgot = listOfNotNull("×".takeIf { closed }, "_".takeIf { minimised }).joinToString(" and ") + " (car off)"
            closed = false
            minimised = false
        }
        return forgot
    }
}

/**
 * The Essentials trip card in a window over other apps: the tabs, the range and the figures, the
 * same as on the dashboard (AppViewModels: one live engine for both), or the compact card. Shown
 * while the car is on and the app isn't on screen, in P too; gone at once in R, and while the car's
 * camera view is in front ([CameraScreenWatch]: Android can't put it under another app's screen,
 * so it steps aside). It takes touches on the move too, so the driver can get it out of the way of
 * the map or the music: one finger drags it, the arrow in its bottom-right corner resizes it (each
 * card keeps its own size), its trips switch, _ turns it into a bubble at the right, above the
 * launcher's widgets (a tap brings the card back), × closes it until the car is next switched off
 * or the app is opened, the button left of _ swaps the full card for the compact one and back, and
 * a tap elsewhere opens the app. While something plays, the full card has a strip under it with the
 * track and its buttons (MusicControls), and the window grows by just that.
 *
 * Off unless the driver turned it on: the pop-out button at the end of the dashboard trip card's
 * tabs ([popOut]), which also moves the app aside, or its switch in Settings → Preferences →
 * Appearance (shown while Essentials is the layout), which is also where it goes off. Needs "display over other
 * apps", and usage access for the camera watch, which the app grants itself over the adb channel,
 * as for the driving widget. Hosted by the telemetry service, so it shows whether or not the app
 * has been opened since start. Every window operation is guarded: a refused permission hides the
 * card, never the service.
 *
 * Crash guard (Android 11 and later, so DiLink 5 and DiLink 100): the card notes the process it is
 * up in. Should that process end in a crash or an ANR while it is up, the next start turns the card
 * off and Settings → Appearance says why, so a fault in it can't bring the app down on every start.
 */
class FloatingTripCard(
    context: Context,
    private val scope: CoroutineScope,
    private val snapshot: StateFlow<VehicleTelemetrySnapshot>,
    private val carConfig: () -> CarConfig?,
    private val gearIsReported: () -> Boolean,
) {
    private enum class Mode { FULL, COMPACT, BUBBLE }

    private val appContext = context.applicationContext
    private val prefs = PreferencesManager(appContext)
    private val tripRepository = TripRepository.getInstance(appContext)
    private val main = Handler(Looper.getMainLooper())

    private var job: Job? = null
    private var windowManager: WindowManager? = null
    private var root: DragFrame? = null
    private var owner: OverlayOwner? = null
    private var params: WindowManager.LayoutParams? = null
    private var dragStartX = 0
    private var dragStartY = 0
    private var resizeStartScale = 1f
    private var resizeStartWidth = 0
    private var resizeStartHeight = 0
    /** What is up, and how large the card is drawn (the card's composition reads it). */
    private var shown: Mode? = null
    /** The full card has its music row up, and the window the height for it. */
    private var musicRow = false
    /** A finger moves or resizes the card: a music row that comes or goes meanwhile doesn't move it. */
    private var held = false
    private val scale = mutableFloatStateOf(1f)

    private val cameraWatch = CameraScreenWatch(appContext)
    private var lastScreenInFront: String? = null
    private val dismissal = CardDismissal(offMs = FORGET_AFTER_OFF_MS)

    private var lastReason: String? = "start"
    private var failureLogged = false
    private val overlayGrant = AdbGrant("display-over-apps permission", AdbPermissionManager::grantOverlayPermission)
    private val usageGrant = AdbGrant("usage access (camera watch)", AdbPermissionManager::grantUsageAccess)

    fun start() {
        if (job != null) return
        running = this
        runCatching { checkLastExit() }.onFailure { logFailureOnce("crash guard", it) }
        job = scope.launch(Dispatchers.Main) {
            while (isActive) {
                runCatching { tick() }.onFailure { logFailureOnce("tick", it) }
                delay(TICK_MS)
            }
        }
    }

    /** Removes the card. Call before the service's scope is cancelled. */
    fun stop() {
        job?.cancel()
        job = null
        if (running === this) running = null
        hide()
    }

    private fun tick() {
        val enabled = FloatingTripCardPrefs.isEnabled(appContext)
        if (!enabled) {
            // Most drivers never choose it: nothing more to look at, every half second, for them.
            if (lastReason == null) DiagLog.event(appContext, TAG, "🪟 floating trip card hidden: off")
            lastReason = "off"
            hide()
            return
        }
        val canDraw = OverlayPermission.granted(appContext)
        val vehicle = snapshot.value
        val telemetry = vehicle.toTelemetry(carConfig())
        // A switch-off takes the card down anyway: BYD force-stops the app within seconds of it.
        val carOn = carOnForDisplay(
            isCarOn = telemetry.isCarOn,
            isDiLink5 = DiLink5Platform.isDiLink5,
            powerLevel = vehicle.bodyworkPowerLevel,
            standstillHeld = tripRepository.di5StandstillHeld.value,
        )
        val appOnScreen = tripRepository.isUiVisible
        dismissal.update(carOn, appOnScreen, SystemClock.elapsedRealtime())?.let {
            DiagLog.event(appContext, TAG, "🪟 floating trip card: forgot the driver's $it")
        }
        val reason = floatingTripCardHiddenBecause(
            enabled = enabled,
            essentialsShown = prefs.getCachedDashboardLayout().shownWith(EntitlementManager.isPro.value) ==
                DashboardLayout.ESSENTIALS,
            canDrawOverlays = canDraw,
            gearReported = gearIsReported(),
            gear = telemetry.gear,
            carOn = carOn,
            appOnScreen = appOnScreen,
            closed = dismissal.closed,
            camera = { cameraWatch.look() },
        )
        logScreenInFront()
        if (reason != lastReason) {
            // Once per change, so diag.log shows when it came and went, and why.
            DiagLog.event(appContext, TAG, "🪟 floating trip card ${reason?.let { "hidden: $it" } ?: "shown"}")
            lastReason = reason
        }
        if (canDraw) usageGrant.request() else overlayGrant.request()
        if (reason != null) {
            hide()
            return
        }
        val mode = when {
            dismissal.minimised -> Mode.BUBBLE
            FloatingTripCardPrefs.isCompact(appContext) -> Mode.COMPACT
            else -> Mode.FULL
        }
        // The driver chose the other card, or the bubble: put that one up instead.
        if (root != null && shown != mode) hide()
        show(mode)
    }

    // ── The driver's _, × and the bubble ──────────────────────────────────────
    // Posted: they come from a tap on the window they take down, which must finish first.

    private fun minimise() = post("_ (bubble)") { dismissal.minimise() }

    private fun close() = post("× (closed until the car is switched off or the app opened)") { dismissal.close() }

    private fun restore() = post("bubble tapped (card back)") { dismissal.restore() }

    /**
     * The button left of _: the other card. Its top-right corner stays where it was, so the buttons
     * stay under the finger and a second tap brings the first card back where it was.
     */
    private fun toggleCompact() {
        val compact = shown == Mode.COMPACT
        val lp = params
        val frame = root
        post(if (compact) "full card" else "compact card") {
            if (lp != null && frame != null) {
                val (width, _) = windowSizePx(frame.context, !compact, FloatingTripCardPrefs.scale(appContext, !compact))
                FloatingTripCardPrefs.savePosition(appContext, lp.x + lp.width - width, lp.y)
            }
            FloatingTripCardPrefs.setCompact(appContext, !compact)
        }
    }

    /**
     * The app's pop-out button, on the main thread with the app on screen: the card itself rather
     * than its bubble, and why it stays down now. [HIDDEN_APP_ON_SCREEN]: nothing else keeps it
     * down, so it goes up as the app steps aside. A first time asks for the permission over adb
     * again, however often that failed.
     */
    private fun popOutNow(): String? {
        dismissal.popOut()
        overlayGrant.again()
        DiagLog.event(appContext, TAG, "🪟 floating trip card: pop-out button in the app")
        hide()
        runCatching { tick() }.onFailure { logFailureOnce("tick", it) }
        return lastReason
    }

    private fun post(what: String, change: () -> Unit) {
        main.post {
            change()
            DiagLog.event(appContext, TAG, "🪟 floating trip card: $what")
            hide()
            runCatching { tick() }.onFailure { logFailureOnce("tick", it) }
        }
    }

    // ── Window ────────────────────────────────────────────────────────────────

    private fun show(mode: Mode) {
        if (root != null) return
        try {
            val ctx = createWindowContext()
            val wm = windowManager ?: ctx.getSystemService(WindowManager::class.java)?.also { windowManager = it } ?: return
            val bubble = mode == Mode.BUBBLE
            val compact = mode == Mode.COMPACT
            val density = ctx.resources.displayMetrics.density
            val overlayOwner = OverlayOwner()
            val frame = DragFrame(
                ctx,
                handlePx = { if (bubble) 0 else (HANDLE_TOUCH_DP * density * scale.floatValue).roundToInt() },
                onStart = ::onDragStart, onMove = ::onDragBy, onEnd = ::onDragEnd,
                onResizeStart = ::onResizeStart, onResize = ::onResizeBy, onResizeEnd = ::onResizeEnd,
            )
            frame.setViewTreeLifecycleOwner(overlayOwner)
            frame.setViewTreeSavedStateRegistryOwner(overlayOwner)
            val (width, height) = if (bubble) {
                val size = floatingTripBubbleWindowSize()
                (size.width.value * density).roundToInt() to (size.height.value * density).roundToInt()
            } else {
                scale.floatValue = FloatingTripCardPrefs.scale(appContext, compact)
                // The composition asks for the row's height once it knows there is a track.
                musicRow = false
                windowSizePx(ctx, compact, scale.floatValue)
            }
            frame.addView(ComposeView(ctx).apply {
                if (bubble) {
                    setContent { FloatingTripBubble(onRestore = ::restore) }
                } else {
                    val viewModel = AppViewModels.dashboard(appContext as Application)
                    setContent {
                        FloatingTripCardWindow(
                            viewModel = viewModel,
                            compact = compact,
                            scale = scale,
                            onOpenApp = ::openApp,
                            onMinimise = ::minimise,
                            onClose = ::close,
                            onToggleCompact = ::toggleCompact,
                            onMusicRow = ::setMusicRow,
                        )
                    }
                }
            })
            val metrics = ctx.resources.displayMetrics
            val saved = FloatingTripCardPrefs.position(appContext, bubble = true)
            val lp = WindowManager.LayoutParams(
                width,
                height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                BASE_FLAGS,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                if (bubble) {
                    // First time: at the right, above the launcher's row of widgets.
                    x = saved?.first ?: (metrics.widthPixels - width - (BUBBLE_EDGE_DP * density).roundToInt())
                    y = saved?.second ?: (metrics.heightPixels - height - (BUBBLE_BOTTOM_DP * density).roundToInt())
                } else {
                    val (left, top) = cardPosition(ctx)
                    x = left
                    y = top
                }
                title = if (bubble) "BYD Trip Stats trip card bubble" else "BYD Trip Stats trip card"
            }
            // Put up larger than where it was left, or on a smaller screen: still all on screen.
            clampOnScreen(ctx, lp)
            // Crash guard: noted before the window goes up, so a crash in its first frame finds it.
            if (Build.VERSION.SDK_INT >= 30) FloatingTripCardPrefs.markUp(appContext, Process.myPid())
            overlayOwner.start()
            wm.addView(frame, lp)
            root = frame
            owner = overlayOwner
            params = lp
            shown = mode
        } catch (t: Throwable) {
            logFailureOnce("show", t)
            owner?.destroy()
            root = null
            owner = null
            params = null
            shown = null
            if (Build.VERSION.SDK_INT >= 30) FloatingTripCardPrefs.clearUp(appContext)
        }
    }

    private fun hide() {
        val frame = root ?: return
        runCatching { windowManager?.removeViewImmediate(frame) }
        owner?.destroy()
        root = null
        owner = null
        params = null
        shown = null
        held = false
        if (Build.VERSION.SDK_INT >= 30) FloatingTripCardPrefs.clearUp(appContext)
    }

    /** Where the driver left the card's top-left corner; first time, the top left below the status bar. */
    private fun cardPosition(ctx: Context): Pair<Int, Int> = FloatingTripCardPrefs.position(appContext) ?: run {
        val density = ctx.resources.displayMetrics.density
        (DEFAULT_LEFT_DP * density).roundToInt() to (DEFAULT_TOP_DP * density).roundToInt()
    }

    /**
     * The full card's music row came or went: the window grows downwards for it, or up where the
     * screen ends, and goes back to where the driver left it once the row is gone.
     */
    private fun setMusicRow(on: Boolean) {
        val lp = params ?: return
        val frame = root ?: return
        if (shown != Mode.FULL || on == musicRow) return
        musicRow = on
        val (width, height) = windowSizePx(frame.context, compact = false, scale.floatValue)
        lp.width = width
        lp.height = height
        if (!held) {
            val (left, top) = cardPosition(frame.context)
            lp.x = left
            lp.y = top
        }
        clampOnScreen(frame.context, lp)
        runCatching { windowManager?.updateViewLayout(frame, lp) }.onFailure { logFailureOnce("music row", it) }
    }

    private fun onDragStart() {
        val lp = params ?: return
        held = true
        dragStartX = lp.x
        dragStartY = lp.y
    }

    /** [dx], [dy]: how far the finger has moved since the drag began, in screen pixels. */
    private fun onDragBy(dx: Float, dy: Float) {
        val lp = params ?: return
        val frame = root ?: return
        // Held on screen, so it can't be dragged out of reach.
        lp.x = dragStartX + dx.roundToInt()
        lp.y = dragStartY + dy.roundToInt()
        clampOnScreen(frame.context, lp)
        runCatching { windowManager?.updateViewLayout(frame, lp) }
    }

    private fun onDragEnd() {
        held = false
        val lp = params ?: return
        FloatingTripCardPrefs.savePosition(appContext, lp.x, lp.y, bubble = shown == Mode.BUBBLE)
    }

    private fun onResizeStart() {
        val lp = params ?: return
        held = true
        resizeStartScale = scale.floatValue
        resizeStartWidth = lp.width
        resizeStartHeight = lp.height
    }

    /** The corner arrow, [dx], [dy] pixels from where it was picked up. */
    private fun onResizeBy(dx: Float, dy: Float) {
        val next = resizedScale(resizeStartScale, resizeStartWidth, resizeStartHeight, dx, dy)
        if (next == scale.floatValue) return
        scale.floatValue = next
        val lp = params ?: return
        val frame = root ?: return
        val (width, height) = windowSizePx(frame.context, shown == Mode.COMPACT, next)
        lp.width = width
        lp.height = height
        clampOnScreen(frame.context, lp)
        runCatching { windowManager?.updateViewLayout(frame, lp) }
    }

    private fun onResizeEnd() {
        held = false
        FloatingTripCardPrefs.saveScale(appContext, shown == Mode.COMPACT, scale.floatValue)
        // Growing near an edge may have moved it back onto the screen.
        params?.let { FloatingTripCardPrefs.savePosition(appContext, it.x, it.y) }
    }

    /** The window's size in pixels: the card's ([floatingTripCardWindowSize]) times [scale]. */
    private fun windowSizePx(ctx: Context, compact: Boolean, scale: Float): Pair<Int, Int> {
        val size = floatingTripCardWindowSize(compact, musicRow)
        val px = ctx.resources.displayMetrics.density * scale
        return (size.width.value * px).roundToInt() to (size.height.value * px).roundToInt()
    }

    /** Moves [lp] back inside the screen where its size takes it past an edge. */
    private fun clampOnScreen(ctx: Context, lp: WindowManager.LayoutParams) {
        val metrics = ctx.resources.displayMetrics
        lp.x = lp.x.coerceIn(0, (metrics.widthPixels - lp.width).coerceAtLeast(0))
        lp.y = lp.y.coerceIn(0, (metrics.heightPixels - lp.height).coerceAtLeast(0))
    }

    /** A tap on the card: the app, which hides the card as it comes up. */
    private fun openApp() {
        val launch = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName) ?: return
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // "Display over other apps" also allows this from the background.
        runCatching { appContext.startActivity(launch) }
            .onFailure { logFailureOnce("open app", it) }
    }

    /** A context for overlay windows on the main display, as Android 11+ expects. */
    private fun createWindowContext(): Context {
        if (Build.VERSION.SDK_INT < 30) return appContext
        val display = appContext.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY) ?: return appContext
        return appContext.createDisplayContext(display)
            .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    }

    // ── Crash guard ───────────────────────────────────────────────────────────

    /**
     * At start: if the card was up when the last process ended, how it ended (Android 11+ keeps a
     * record). A crash or an ANR turns the card off, once, before it can go up again.
     */
    private fun checkLastExit() {
        val pid = FloatingTripCardPrefs.upPid(appContext)
        if (pid == 0) return
        FloatingTripCardPrefs.clearUp(appContext)
        if (pid == Process.myPid() || Build.VERSION.SDK_INT < 30) return
        val reason = lastExitReason(pid)
        if (reason == null) {
            DiagLog.event(appContext, TAG, "🪟 floating trip card was up when pid $pid ended: no exit record")
            return
        }
        if (floatingCardCrashExit(reason)) {
            FloatingTripCardPrefs.turnOffAfterCrash(appContext)
            DiagLog.event(
                appContext, TAG,
                "🪟 floating trip card turned off: pid $pid ended (${exitReasonName(reason)}) while it was up",
            )
        } else {
            DiagLog.event(appContext, TAG, "🪟 floating trip card was up when pid $pid ended (${exitReasonName(reason)})")
        }
    }

    @RequiresApi(30)
    private fun lastExitReason(pid: Int): Int? {
        val am = appContext.getSystemService(ActivityManager::class.java) ?: return null
        return am.getHistoricalProcessExitReasons(appContext.packageName, pid, 1).firstOrNull()?.reason
    }

    // ── Permission ────────────────────────────────────────────────────────────

    /**
     * One permission the card asks the adb channel for while it is turned on: until it is there, a
     * few times at most per run, minutes apart. [grant] checks first, so a granted one costs no adb.
     */
    private inner class AdbGrant(private val what: String, private val grant: suspend (Context) -> String) {
        @Volatile private var granted = false
        private var attempts = 0
        private var lastMs = 0L

        /**
         * The driver asked for the card: ask at once, even after the attempts ran out or after an
         * earlier grant that has since been taken away ([grant] checks first: no adb if it's there).
         */
        fun again() {
            granted = false
            attempts = 0
            lastMs = 0L
        }

        fun request() {
            if (granted || attempts >= MAX_GRANT_ATTEMPTS) return
            val now = SystemClock.elapsedRealtime()
            if (lastMs != 0L && now - lastMs < GRANT_RETRY_MS) return
            lastMs = now
            val attempt = ++attempts
            scope.launch(Dispatchers.IO) {
                val outcome = runCatching { grant(appContext) }
                    .getOrElse { "failed: ${it.javaClass.simpleName}: ${it.message}" }
                granted = outcome.startsWith("granted")
                DiagLog.event(appContext, TAG, "🪟 floating trip card: $what $outcome (attempt $attempt)")
            }
        }
    }

    /**
     * BYD's own screens as they come to the front, once each, so a tester's diag.log names the camera
     * app of a car this hasn't seen yet. Other apps' names stay out of the log.
     */
    private fun logScreenInFront() {
        val inFront = cameraWatch.screenInFront
        if (inFront == lastScreenInFront) return
        lastScreenInFront = inFront
        if (inFront != null && inFront.startsWith("com.byd.") && inFront != appContext.packageName) {
            DiagLog.event(appContext, TAG, "🪟 in front: $inFront")
        }
    }

    private fun logFailureOnce(where: String, t: Throwable) {
        if (failureLogged) return
        failureLogged = true
        DiagLog.event(appContext, TAG, "🪟 floating trip card $where failed: ${t.javaClass.simpleName}: ${t.message}")
    }

    /**
     * The window's root: hands taps to the card (its trips, _, ×, the tap that opens the app, or the
     * bubble's) and takes over once the finger moves, so the window follows it. A finger that comes
     * down on the corner arrow ([handlePx] square in the bottom-right corner; 0: none) resizes the
     * card instead. Screen coordinates: the window moves and grows under the finger, so positions
     * inside it would chase themselves.
     */
    @SuppressLint("ViewConstructor", "ClickableViewAccessibility")
    private class DragFrame(
        context: Context,
        private val handlePx: () -> Int,
        private val onStart: () -> Unit,
        private val onMove: (Float, Float) -> Unit,
        private val onEnd: () -> Unit,
        private val onResizeStart: () -> Unit,
        private val onResize: (Float, Float) -> Unit,
        private val onResizeEnd: () -> Unit,
    ) : FrameLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var dragging = false
        private var resizing = false

        private fun pastSlop(ev: MotionEvent) = abs(ev.rawX - downX) > slop || abs(ev.rawY - downY) > slop

        private fun onHandle(ev: MotionEvent): Boolean {
            val handle = handlePx()
            return handle > 0 && ev.x >= width - handle && ev.y >= height - handle
        }

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                downX = ev.rawX
                downY = ev.rawY
                dragging = false
                resizing = onHandle(ev)
                if (resizing) onResizeStart()
            }
            return super.dispatchTouchEvent(ev)
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            if (resizing) return true
            if (ev.actionMasked == MotionEvent.ACTION_MOVE && !dragging && pastSlop(ev)) {
                dragging = true
                onStart()
            }
            return dragging
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> when {
                    resizing -> onResize(ev.rawX - downX, ev.rawY - downY)
                    else -> {
                        if (!dragging && pastSlop(ev)) {
                            dragging = true
                            onStart()
                        }
                        if (dragging) onMove(ev.rawX - downX, ev.rawY - downY)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (resizing) onResizeEnd()
                    if (dragging) onEnd()
                    dragging = false
                    resizing = false
                }
            }
            return true
        }
    }

    /** What Compose needs from a window that has no Activity: a lifecycle and saved state. */
    private class OverlayOwner : SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val savedState = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

        fun start() {
            savedState.performRestore(null)
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun destroy() {
            if (registry.currentState != Lifecycle.State.INITIALIZED) {
                registry.currentState = Lifecycle.State.DESTROYED
            }
        }
    }

    companion object {
        /** The card the telemetry service runs, for the app's pop-out button; null while it doesn't run. */
        @Volatile private var running: FloatingTripCard? = null

        /**
         * The app's pop-out button (main thread, the app on screen; the caller has turned the card
         * on): see [popOutNow]. Null when the telemetry service isn't running.
         */
        fun popOut(): String? = running?.popOutNow()

        /** Why the card is down at its last tick, while it waits for a permission; null: up, or no service. */
        fun hiddenBecause(): String? = running?.lastReason

        private const val TAG = "FloatingTripCard"
        private const val TICK_MS = 500L
        private const val GRANT_RETRY_MS = 10 * 60_000L
        private const val MAX_GRANT_ATTEMPTS = 3
        /** The driver's × and _ last until the car has read off this long: switched off, not a red light. */
        private const val FORGET_AFTER_OFF_MS = 30_000L

        private const val BASE_FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        private const val DEFAULT_LEFT_DP = 24
        private const val DEFAULT_TOP_DP = 72
        /** The bubble's distance from the screen's right edge (the window has its own margin too). */
        private const val BUBBLE_EDGE_DP = 8
        /**
         * Its first spot's distance from the bottom of the app area, which ends at the car's own bar:
         * clear of the launcher's row of widgets above that bar, 115 dp tall on the Seal (DiLink 3,
         * 1920×1080 at 1.5×), where the bubble first sat on top of them.
         */
        private const val BUBBLE_BOTTOM_DP = 128
        /** The corner arrow's touch area, a square in the card's bottom-right corner (times the card's scale). */
        private const val HANDLE_TOUCH_DP = 44
    }
}
