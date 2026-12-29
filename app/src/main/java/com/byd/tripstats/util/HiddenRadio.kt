package com.byd.tripstats.util

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import java.io.Closeable
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/*
 * Tuning the car's radio without its screen showing (DiLink 3, Android 10).
 *
 * Only BYD's radio screen tunes to a frequency, so it has to open somewhere. The privileged daemon
 * (TelemetryDaemonMain, uid 2000) may open another app's screen on a display of its own that nobody
 * sees; the app itself may not. The dashboard, or both halves of a split screen, stay as they are.
 * Tried on the dev Seal, 2026-12-28.
 *
 * BYD's status and navigation bars turn see-through, so black here, whenever its radio is the app in
 * front, even for the 30 ms until the focus is handed back (dev Seal, 2026-12-29). A screen in a new
 * task always comes to the front, whatever its options say, so the hidden display first gets an empty
 * one of this app's (HiddenScreenActivity), the front goes back to what the driver sees, and BYD's
 * screen opens in the task that is there by then: that moves nothing.
 *
 * One connection is one station: the hidden display lasts as long as the connection does, so it is gone
 * when the app closes it, or dies. Any app on the head unit could connect, and all it could do is tune
 * the radio.
 */

/** Beside the telemetry stream's port, which only sends and evicts its oldest reader. */
private const val HIDDEN_RADIO_PORT = 28202
private const val OK = "ok"

/** What the app asks for, as one line. */
internal fun tuneRequest(band: Int, frequency: Int): String = "tune $band $frequency"

/** The band and frequency asked for, or null for anything BYD's radio couldn't be on: FM or AM, in kHz. */
internal fun parseTuneRequest(line: String?): Pair<Int, Int>? {
    val parts = line?.trim()?.split(' ') ?: return null
    if (parts.size != 3 || parts[0] != "tune") return null
    val band = parts[1].toIntOrNull() ?: return null
    val frequency = parts[2].toIntOrNull() ?: return null
    val range = when (band) {
        1 -> 60_000..110_000
        2 -> 100..2_000
        else -> return null
    }
    return if (frequency in range) band to frequency else null
}

/** The app's side. [tune] waits for BYD's screen to start, [close] for it to go. */
internal class HiddenRadio : Closeable {
    private val socket = Socket()

    /** Null once BYD's screen has been asked, else why not: no daemon, an older one, or refused. */
    fun tune(band: Int, frequency: Int): String? = runCatching {
        socket.connect(InetSocketAddress("127.0.0.1", HIDDEN_RADIO_PORT), 300)
        socket.soTimeout = 2_000
        socket.getOutputStream().write((tuneRequest(band, frequency) + "\n").toByteArray())
        val answer = socket.getInputStream().bufferedReader().readLine() ?: "no answer"
        answer.takeIf { it != OK }
    }.getOrElse { it.javaClass.simpleName }

    /** Returns once the hidden display is gone: BYD's screen asked for before that would open on it. */
    override fun close() {
        runCatching {
            socket.shutdownOutput()
            socket.soTimeout = 1_000
            while (socket.getInputStream().read() >= 0) Unit
        }
        runCatching { socket.close() }
    }
}

/** The daemon's side. Nothing in here may end the daemon: its telemetry matters more. */
internal object HiddenRadioServer {
    private const val MAX_OPEN_MS = 4_000
    private const val WIDTH = 1920
    private const val HEIGHT = 1080
    private const val DENSITY = 240
    /** DisplayManager's OWN_CONTENT_ONLY, and the hidden DESTROY_CONTENT_ON_REMOVAL: without it the screen moves to the car's display when the hidden one goes. */
    private const val DISPLAY_FLAGS = 8 or 256
    private const val SHELL_PACKAGE = "com.android.shell"
    private val BYD_SCREEN = ComponentName("com.byd.mediacenter", "com.byd.mediacenter.main.MediaActivity")
    private val EMPTY_SCREEN = ComponentName("com.byd.tripstats", "com.byd.tripstats.util.HiddenScreenActivity")

    fun start(ctx: Context, log: (String) -> Unit) {
        Thread({
            try {
                val server = ServerSocket(HIDDEN_RADIO_PORT, 4, InetAddress.getByName("127.0.0.1"))
                // Android checks that a display's owner is a package of the caller's.
                val shell = object : ContextWrapper(ctx) {
                    override fun getPackageName(): String = SHELL_PACKAGE
                    override fun getOpPackageName(): String = SHELL_PACKAGE
                }
                val frames = HandlerThread("hidden-radio-frames").apply { start() }
                log("hidden radio: listening on 127.0.0.1:$HIDDEN_RADIO_PORT")
                while (true) {
                    val sock = server.accept()
                    try {
                        sock.use { serve(it, shell, Handler(frames.looper)) }
                    } catch (t: Throwable) {
                        log("hidden radio: ${t.cause ?: t}")
                    }
                }
            } catch (t: Throwable) {
                log("hidden radio off: ${t.javaClass.simpleName}: ${t.message}")
            }
        }, "hidden-radio").apply { isDaemon = true }.start()
    }

    private fun serve(sock: Socket, ctx: Context, frames: Handler) {
        sock.soTimeout = 1_000
        val input = sock.getInputStream().bufferedReader()
        val (band, frequency) = parseTuneRequest(input.readLine()) ?: return
        val out = sock.getOutputStream()
        fun answer(text: String) = out.write("$text\n".toByteArray())

        // Already on the car's screen, beside the app: asked there, as a hidden display would take it away.
        if (isShown()) {
            answer(resultOf(start(radioScreen(band, frequency), options = null)))
            return
        }
        val reader = ImageReader.newInstance(WIDTH, HEIGHT, PixelFormat.RGBA_8888, 2)
        // Nobody looks at the pictures; left lying, they would hold up whoever draws them.
        reader.setOnImageAvailableListener({ r -> runCatching { r.acquireLatestImage()?.close() } }, frames)
        var display: VirtualDisplay? = null
        try {
            display = displayManager(ctx).createVirtualDisplay("tripstats-radio", WIDTH, HEIGHT, DENSITY, reader.surface, DISPLAY_FLAGS)
            val result = startBehind(radioScreen(band, frequency), display.display.displayId)
            answer(resultOf(result))
            if (result < 0) return
            // Until the app hangs up: the station is on, or it gave up.
            sock.soTimeout = MAX_OPEN_MS
            runCatching { input.read() }
        } finally {
            runCatching { display?.release() }
            runCatching { reader.close() }
        }
    }

    private fun resultOf(started: Int) = if (started >= 0) OK else "start refused ($started)"

    private fun displayManager(ctx: Context): DisplayManager =
        DisplayManager::class.java.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }.newInstance(ctx)

    private fun activityTasks(): Any =
        Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null)!!

    private fun stacks(): List<Any> {
        val service = activityTasks()
        return (service.javaClass.getMethod("getAllStackInfos").invoke(service) as List<*>).filterNotNull()
    }

    private fun Any.field(name: String): Any? = javaClass.getField(name).get(this)

    private fun isShown(): Boolean = runCatching {
        stacks().any { it.field("visible") == true && it.field("displayId") == 0 && it.field("topActivity") == BYD_SCREEN }
    }.getOrDefault(false)

    /** Opens [screen] on the hidden display while what the driver sees stays the app in front. */
    private fun startBehind(screen: Intent, displayId: Int): Int {
        val service = activityTasks()
        // The app, or one half of a split screen.
        val front = service.javaClass.getMethod("getFocusedStackInfo").invoke(service)!!.field("stackId") as Int
        val empty = Intent().setComponent(EMPTY_SCREEN)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        val opened = start(empty, ActivityOptions.makeBasic().setLaunchDisplayId(displayId))
        if (opened < 0) return opened
        service.javaClass.getMethod("setFocusedStack", Int::class.javaPrimitiveType).invoke(service, front)
        val task = (stacks().first { it.field("displayId") == displayId }.field("taskIds") as IntArray).first()
        // Without naming the display: its task says so, and SystemUI would put a notice on it.
        val options = ActivityOptions.makeBasic()
        ActivityOptions::class.java.getMethod("setLaunchTaskId", Int::class.javaPrimitiveType).invoke(options, task)
        ActivityOptions::class.java.getMethod("setAvoidMoveToFront").invoke(options)
        return start(screen, options)
    }

    private fun radioScreen(band: Int, frequency: Int) = Intent("byd.intent.action.START_MEDIA").setComponent(BYD_SCREEN)
        .putExtra("MediaMode", 0)
        .putExtra("MediaAction", 1)
        .putExtra("MediaParams", Bundle().apply {
            putInt("radio_band", band)
            putInt("radiofreq", frequency)
        })
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun start(intent: Intent, options: ActivityOptions?): Int {
        val service = activityTasks()
        // Android 10's: caller, package, intent, type, result to, result who, request, flags, profiler, options, user.
        val start = service.javaClass.methods.first { it.name == "startActivityAsUser" && it.parameterTypes.size == 11 }
        return start.invoke(service, null, SHELL_PACKAGE, intent, null, null, null, 0, 0, null, options?.toBundle(), 0) as Int
    }
}
