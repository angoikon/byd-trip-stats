package com.byd.tripstats.service

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.byd.tripstats.BuildConfig
import com.byd.tripstats.adb.AdbPermissionManager
import com.byd.tripstats.data.config.CarConfig
import com.byd.tripstats.data.entitlement.EntitlementManager
import com.byd.tripstats.data.preferences.DashboardLayout
import com.byd.tripstats.data.preferences.PreferencesManager
import com.byd.tripstats.data.repository.TripRepository
import com.byd.tripstats.sdk.DiLink5Platform
import com.byd.tripstats.sdk.VehicleTelemetrySnapshot
import com.byd.tripstats.ui.screens.dashboard.FloatingTripCardWindow
import com.byd.tripstats.ui.screens.dashboard.floatingTripCardWindowSize
import com.byd.tripstats.ui.viewmodel.AppViewModels
import com.byd.tripstats.util.DiagLog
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
 * The floating trip card's settings: off unless the driver picks "Also floating" (Essentials → Edit),
 * full or compact, where it sits, and how large each is drawn. Its own preferences file, read on
 * every tick of [FloatingTripCard].
 */
object FloatingTripCardPrefs {
    private const val PREFS = "floating_trip_card"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_COMPACT = "compact"
    private const val KEY_POS_X = "pos_x"
    private const val KEY_POS_Y = "pos_y"
    private const val KEY_SCALE_FULL = "scale_full"
    private const val KEY_SCALE_COMPACT = "scale_compact"

    /**
     * How far a pinch can shrink or grow the card. Below about three quarters the full card's names
     * ("Last 10 km") get too small to read at a glance; the compact card is the smaller choice.
     */
    const val MIN_SCALE = 0.75f
    const val MAX_SCALE = 1.4f

    /**
     * Not on DiLink 5: it has no gear reading, so reversing reads as D there and the card would sit
     * on the reversing camera.
     */
    val buildSupports: Boolean
        get() = BuildConfig.FLAVOR != "dilink5" && !DiLink5Platform.isDiLink5

    /**
     * Whether this car reports its gear (BydVehicleDataSource.gearIsReported), as the service last
     * saw it; null before the service has looked. Where it doesn't, the choice is offered greyed.
     */
    @Volatile var gearReported: Boolean? = null
        internal set

    /** Whether the choice can be made on this car (the card itself also checks on every tick). */
    val isAvailable: Boolean get() = buildSupports && gearReported != false

    fun isEnabled(context: Context): Boolean =
        runCatching { prefs(context).getBoolean(KEY_ENABLED, false) }.getOrDefault(false)

    fun isCompact(context: Context): Boolean =
        runCatching { prefs(context).getBoolean(KEY_COMPACT, false) }.getOrDefault(false)

    /** In the app only ([floating] false), or also floating, full or [compact]. */
    fun setChoice(context: Context, floating: Boolean, compact: Boolean) {
        runCatching { prefs(context).edit().putBoolean(KEY_ENABLED, floating).putBoolean(KEY_COMPACT, compact).apply() }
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

    /** Saved top-left corner, in pixels; null until the driver has moved it. */
    fun position(context: Context): Pair<Int, Int>? = runCatching {
        val p = prefs(context)
        if (!p.contains(KEY_POS_X)) null else p.getInt(KEY_POS_X, 0) to p.getInt(KEY_POS_Y, 0)
    }.getOrNull()

    fun savePosition(context: Context, x: Int, y: Int) {
        runCatching { prefs(context).edit().putInt(KEY_POS_X, x).putInt(KEY_POS_Y, y).apply() }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * Why the floating card is hidden right now, or null when it shows. Pure, for the tests: the card
 * shows while the car is on and the app's own screen isn't, in P as well as on the move, and never
 * in R or where R can't be told from D, so it can't cover the reversing camera. Nor while one of the
 * car's camera screens is in front ([cameraOnScreen], asked last as it reads Android's record): the
 * cameras turned on by hand, and the reversing view that stays up for a moment after R.
 */
internal fun floatingTripCardHiddenBecause(
    enabled: Boolean,
    buildSupports: Boolean,
    essentialsShown: Boolean,
    canDrawOverlays: Boolean,
    gearReported: Boolean,
    gear: String?,
    carOn: Boolean,
    appOnScreen: Boolean,
    cameraOnScreen: () -> Boolean,
): String? = when {
    !enabled -> "off"
    !buildSupports -> "not on this build"
    !essentialsShown -> "Essentials isn't the layout"
    !canDrawOverlays -> "no display-over-apps permission"
    !gearReported -> "gear not reported"
    gear == "R" -> "in R"
    !carOn -> "car off"
    appOnScreen -> "app on screen"
    cameraOnScreen() -> "camera on screen"
    else -> null
}

/**
 * The Essentials trip card in a window over other apps: the tabs, the range and the figures, the
 * same as on the dashboard (AppViewModels: one live engine for both), or the compact card. Shown
 * while the car is on and the app isn't on screen, in P too; gone at once in R, and while the car's
 * camera view is in front ([CameraScreenWatch]: Android can't put it under another app's screen,
 * so it steps aside). While the car moves
 * it lets every touch through; standing still one finger drags it, two pinch it larger or smaller
 * (each card keeps its own size), its trips switch, and a tap elsewhere opens the app.
 *
 * Off unless the driver picked "Also floating" (Essentials → Edit). Needs "display over other
 * apps", and usage access for the camera watch, which the app grants itself over the adb channel,
 * as for the driving widget. Hosted by the
 * telemetry service, so it shows whether or not the app has been opened since start. Every window
 * operation is guarded: a refused permission hides the card, never the service.
 */
class FloatingTripCard(
    context: Context,
    private val scope: CoroutineScope,
    private val snapshot: StateFlow<VehicleTelemetrySnapshot>,
    private val carConfig: () -> CarConfig?,
    private val gearIsReported: () -> Boolean,
) {
    private val appContext = context.applicationContext
    private val prefs = PreferencesManager(appContext)
    private val tripRepository = TripRepository.getInstance(appContext)

    private var job: Job? = null
    private var windowManager: WindowManager? = null
    private var root: DragFrame? = null
    private var owner: OverlayOwner? = null
    private var params: WindowManager.LayoutParams? = null
    private var touchable = false
    private var dragStartX = 0
    private var dragStartY = 0
    /** Which card is up, and how large it is drawn (the card's composition reads it). */
    private var shownCompact = false
    private val scale = mutableFloatStateOf(1f)

    private val cameraWatch = CameraScreenWatch(appContext)
    private var lastScreenInFront: String? = null

    private var lastReason: String? = "start"
    private var failureLogged = false
    private val overlayGrant = AdbGrant("display-over-apps permission", AdbPermissionManager::grantOverlayPermission)
    private val usageGrant = AdbGrant("usage access (camera watch)", AdbPermissionManager::grantUsageAccess)

    fun start() {
        if (job != null) return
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
        hide()
    }

    private fun tick() {
        val gearKnown = gearIsReported()
        FloatingTripCardPrefs.gearReported = gearKnown
        val enabled = FloatingTripCardPrefs.isEnabled(appContext)
        if (!enabled) {
            // Most drivers never choose it: nothing more to look at, every half second, for them.
            if (lastReason == null) DiagLog.event(appContext, TAG, "🪟 floating trip card hidden: off")
            lastReason = "off"
            hide()
            return
        }
        val canDraw = Settings.canDrawOverlays(appContext)
        val telemetry = snapshot.value.toTelemetry(carConfig())
        val reason = floatingTripCardHiddenBecause(
            enabled = enabled,
            buildSupports = FloatingTripCardPrefs.buildSupports,
            essentialsShown = prefs.getCachedDashboardLayout().shownWith(EntitlementManager.isPro.value) ==
                DashboardLayout.ESSENTIALS,
            canDrawOverlays = canDraw,
            gearReported = gearKnown,
            gear = telemetry.gear,
            carOn = telemetry.isCarOn,
            appOnScreen = tripRepository.isUiVisible,
            cameraOnScreen = { cameraWatch.cameraOnScreen() },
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
        // The driver chose the other card: put that one up instead.
        if (root != null && FloatingTripCardPrefs.isCompact(appContext) != shownCompact) hide()
        show()
        // Movable only while it can't distract: the car standing still.
        setTouchable(telemetry.speed < STATIONARY_KMH)
    }

    // ── Window ────────────────────────────────────────────────────────────────

    private fun show() {
        if (root != null) return
        try {
            val ctx = createWindowContext()
            val wm = windowManager ?: ctx.getSystemService(WindowManager::class.java)?.also { windowManager = it } ?: return
            val viewModel = AppViewModels.dashboard(appContext as Application)
            val compact = FloatingTripCardPrefs.isCompact(appContext)
            scale.floatValue = FloatingTripCardPrefs.scale(appContext, compact)
            val overlayOwner = OverlayOwner()
            val frame = DragFrame(ctx, ::onDragStart, ::onDragBy, ::onDragEnd, ::onPinch, ::onPinchEnd)
            frame.setViewTreeLifecycleOwner(overlayOwner)
            frame.setViewTreeSavedStateRegistryOwner(overlayOwner)
            frame.addView(ComposeView(ctx).apply {
                setContent {
                    FloatingTripCardWindow(viewModel = viewModel, compact = compact, scale = scale, onOpenApp = ::openApp)
                }
            })
            val saved = FloatingTripCardPrefs.position(appContext)
            val density = ctx.resources.displayMetrics.density
            val (width, height) = windowSizePx(ctx, compact, scale.floatValue)
            val lp = WindowManager.LayoutParams(
                width,
                height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                BASE_FLAGS or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                // First time: the top left, below the status bar.
                x = saved?.first ?: (DEFAULT_LEFT_DP * density).roundToInt()
                y = saved?.second ?: (DEFAULT_TOP_DP * density).roundToInt()
                title = "BYD Trip Stats trip card"
            }
            // Put up larger than where it was left, or on a smaller screen: still all on screen.
            clampOnScreen(ctx, lp)
            overlayOwner.start()
            wm.addView(frame, lp)
            root = frame
            owner = overlayOwner
            params = lp
            touchable = false
            shownCompact = compact
        } catch (t: Throwable) {
            logFailureOnce("show", t)
            owner?.destroy()
            root = null
            owner = null
            params = null
        }
    }

    private fun hide() {
        val frame = root ?: return
        runCatching { windowManager?.removeViewImmediate(frame) }
        owner?.destroy()
        root = null
        owner = null
        params = null
    }

    private fun setTouchable(on: Boolean) {
        val lp = params ?: return
        if (on == touchable) return
        lp.flags = if (on) BASE_FLAGS else BASE_FLAGS or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        touchable = on
        runCatching { windowManager?.updateViewLayout(root, lp) }
    }

    private fun onDragStart() {
        val lp = params ?: return
        dragStartX = lp.x
        dragStartY = lp.y
    }

    /** Two fingers: [factor] larger (or smaller) since the last step, within the limits. */
    private fun onPinch(factor: Float) {
        val next = FloatingTripCardPrefs.clampScale(scale.floatValue * factor)
        if (next == scale.floatValue) return
        scale.floatValue = next
        val lp = params ?: return
        val frame = root ?: return
        val (width, height) = windowSizePx(frame.context, shownCompact, next)
        lp.width = width
        lp.height = height
        clampOnScreen(frame.context, lp)
        runCatching { windowManager?.updateViewLayout(frame, lp) }
    }

    private fun onPinchEnd() {
        FloatingTripCardPrefs.saveScale(appContext, shownCompact, scale.floatValue)
        // Growing near an edge may have moved it back onto the screen.
        params?.let { FloatingTripCardPrefs.savePosition(appContext, it.x, it.y) }
    }

    /** The window's size in pixels: the card's ([floatingTripCardWindowSize]) times [scale]. */
    private fun windowSizePx(ctx: Context, compact: Boolean, scale: Float): Pair<Int, Int> {
        val size = floatingTripCardWindowSize(compact)
        val px = ctx.resources.displayMetrics.density * scale
        return (size.width.value * px).roundToInt() to (size.height.value * px).roundToInt()
    }

    /** Moves [lp] back inside the screen where its size takes it past an edge. */
    private fun clampOnScreen(ctx: Context, lp: WindowManager.LayoutParams) {
        val metrics = ctx.resources.displayMetrics
        lp.x = lp.x.coerceIn(0, (metrics.widthPixels - lp.width).coerceAtLeast(0))
        lp.y = lp.y.coerceIn(0, (metrics.heightPixels - lp.height).coerceAtLeast(0))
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
        val lp = params ?: return
        FloatingTripCardPrefs.savePosition(appContext, lp.x, lp.y)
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

    // ── Permission ────────────────────────────────────────────────────────────

    /**
     * One permission the card asks the adb channel for while it is turned on: until it is there, a
     * few times at most per run, minutes apart. [grant] checks first, so a granted one costs no adb.
     */
    private inner class AdbGrant(private val what: String, private val grant: suspend (Context) -> String) {
        @Volatile private var granted = false
        private var attempts = 0
        private var lastMs = 0L

        fun request() {
            if (granted || attempts >= MAX_GRANT_ATTEMPTS) return
            val now = android.os.SystemClock.elapsedRealtime()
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
     * The card's root: hands taps to the card (its trips, or the tap that opens the app) and takes
     * over once the finger moves, so the card follows it, or as soon as a second finger comes down,
     * for a pinch. Screen coordinates for the drag: the window moves under the finger, so positions
     * inside it would chase themselves. After a pinch the card stays put until every finger is up,
     * so lifting one finger doesn't jerk it across the screen.
     */
    @SuppressLint("ViewConstructor", "ClickableViewAccessibility")
    private class DragFrame(
        context: Context,
        private val onStart: () -> Unit,
        private val onMove: (Float, Float) -> Unit,
        private val onEnd: () -> Unit,
        private val onPinch: (Float) -> Unit,
        private val onPinchEnd: () -> Unit,
    ) : FrameLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var dragging = false
        private var pinching = false
        private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                onPinch(detector.scaleFactor)
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) = onPinchEnd()
        }).apply {
            // Double-tap-and-slide would resize instead of moving the card.
            isQuickScaleEnabled = false
        }

        private fun pastSlop(ev: MotionEvent) = abs(ev.rawX - downX) > slop || abs(ev.rawY - downY) > slop

        // Every event passes here once, whoever handles it, so the pinch detector sees them all.
        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            pinch.onTouchEvent(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX
                    downY = ev.rawY
                    dragging = false
                    pinching = false
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    if (dragging) onEnd()
                    dragging = false
                    pinching = true
                }
            }
            return super.dispatchTouchEvent(ev)
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            if (pinching) return true
            if (ev.actionMasked == MotionEvent.ACTION_MOVE && !dragging && pastSlop(ev)) {
                dragging = true
                onStart()
            }
            return dragging
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> if (!pinching) {
                    if (!dragging && pastSlop(ev)) {
                        dragging = true
                        onStart()
                    }
                    if (dragging) onMove(ev.rawX - downX, ev.rawY - downY)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) onEnd()
                    dragging = false
                    pinching = false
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

    private companion object {
        const val TAG = "FloatingTripCard"
        const val TICK_MS = 500L
        const val STATIONARY_KMH = 1.0
        const val GRANT_RETRY_MS = 10 * 60_000L
        const val MAX_GRANT_ATTEMPTS = 3

        const val BASE_FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        const val DEFAULT_LEFT_DP = 24
        const val DEFAULT_TOP_DP = 72
    }
}
