package app.doomscrollers

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Path
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Surface
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

internal fun Context.unlocked(): Boolean =
    getSystemService(PowerManager::class.java).isInteractive &&
        !getSystemService(KeyguardManager::class.java).isKeyguardLocked

@Suppress("DEPRECATION")
internal fun Context.usableArea(): Area {
    val wm = getSystemService(WindowManager::class.java)
    if (Build.VERSION.SDK_INT >= 30) {
        val metrics = wm.currentWindowMetrics
        val bounds = metrics.bounds
        val bars = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        return Area(bars.left, bars.top, bounds.width() - bars.right, bounds.height() - bars.bottom)
    }
    val display = wm.defaultDisplay
    val size = Point().also(display::getRealSize)
    val available = Point().also(display::getSize)
    val sideBar = (size.x - available.x).coerceAtLeast(0)
    val left = if (display.rotation == Surface.ROTATION_270) sideBar else 0
    val margin = (48 * resources.displayMetrics.density).toInt()
    val bars = Rect(left, margin, sideBar - left, maxOf(margin, size.y - available.y))
    if (Build.VERSION.SDK_INT >= 29) display.cutout?.let {
        bars.left = maxOf(bars.left, it.safeInsetLeft)
        bars.top = maxOf(bars.top, it.safeInsetTop)
        bars.right = maxOf(bars.right, it.safeInsetRight)
        bars.bottom = maxOf(bars.bottom, it.safeInsetBottom)
    }
    return Area(bars.left, bars.top, size.x - bars.right, size.y - bars.bottom)
}

class GestureService : AccessibilityService() {
    private var overlay: FloatingPet? = null
    private var observing: Job? = null
    private val handler = Handler(Looper.getMainLooper())
    private var held: StrokeDescription? = null
    internal val holding get() = held != null
    private var pendingRelease: ((Boolean) -> Unit)? = null
    private val timeout = Runnable { release() }
    private var lastDispatch = -10_000L
    private var target: Int? = null
    private var busy = false
    internal var generation = 0L
        private set
    internal var changedAt = SystemClock.elapsedRealtime()
        private set
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            target = null
            app.session.suspendForLock()
            interrupt()
            overlay?.hide()
        }
    }

    override fun onCreate() {
        super.onCreate()
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
    }

    override fun onServiceConnected() {
        app.gestures.value = this
        val session = app.session
        observing?.cancel()
        observing = app.scope.launch {
            combine(session.state, session.reaction, app.preferences.settings) { phase, pose, settings ->
                Triple(phase.mode, pose, settings?.getOrNull())
            }.collect { (mode, pose, settings) ->
                if (mode != Mode.LISTENING) release()
                if (mode == Mode.STOPPED || mode == Mode.SUSPENDED) target = null
                if (mode == Mode.STOPPED || mode == Mode.SUSPENDED || settings == null || !unlocked()) {
                    overlay?.hide()
                    return@collect
                }
                val pet = overlay ?: FloatingPet(this@GestureService, session::toggleMute, session::stop)
                    .also { overlay = it }
                pet.show(settings, mode, pose)
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        interrupt()
        overlay?.relayout()
    }

    // Android can withhold permission-dialog events. A stale app event is never
    // enough to act. Only compare window metadata, never request roots or nodes.
    @Suppress("DEPRECATION")
    private fun focusedApp(checkBounds: Boolean = false): Int? {
        val visible = windows
        try {
            val window = visible.singleOrNull { it.isFocused } ?: return null
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) return null
            // Focus can arrive during the launch animation, before the window settles.
            if (checkBounds) {
                if (visible.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }) return null
                val bounds = Rect().also(window::getBoundsInScreen)
                val safe = usableArea()
                if (!bounds.contains(safe.left, safe.top, safe.right, safe.bottom)) return null
            }
            return window.id.takeIf { it >= 0 }
        } finally {
            if (Build.VERSION.SDK_INT < 33) visible.forEach { it.recycle() }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (app.session.mode == Mode.STOPPED || app.session.mode == Mode.SUSPENDED) return
        val focused = focusedApp()
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && event.windowId == focused) {
            target = focused.takeUnless { isProtectedWindow(event.packageName?.toString(), event.className?.toString()) }
            interrupt()
        } else if (target != null && target != focused) {
            target = null
            interrupt()
        }
    }

    internal fun canAct() = target != null && unlocked() && app.gestures.value === this &&
        overlay?.interacting != true && target == focusedApp(checkBounds = true)

    internal fun execute(
        action: Action,
        options: GestureOptions,
        done: (Boolean) -> Unit,
    ) {
        if (action == Action.RELEASE) {
            release(done)
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (!canAct() || busy || held != null || now - lastDispatch < options.cooldownMs) {
            done(false)
            return
        }
        val strokes = usableArea().strokes(action, options)
        if (strokes.isEmpty()) {
            done(false)
            return
        }
        val hold = action == Action.HOLD
        val first = strokes.first()
        val path = Path().apply {
            moveTo(first.x, first.y)
            if (first.endX != first.x || first.endY != first.y) lineTo(first.endX, first.endY)
        }
        val stroke = StrokeDescription(path, 0, first.duration, hold)
        val token = generation
        val phase = app.session.state.value
        val covered = overlay?.takeIf { it.overlaps(first) }
        fun stillAllowed() = token == generation && app.session.state.value == phase && canAct()
        fun finish(success: Boolean) {
            covered?.yieldTouch(false)
            done(success && token == generation)
        }
        fun send() {
            lastDispatch = SystemClock.elapsedRealtime()
            if (hold) return startHold(stroke, options.holdSeconds, ::finish)
            dispatch(stroke) { success ->
                if (success && strokes.size == 2 && generation == token) {
                    // The first tap can open a different window. Recheck before the second down.
                    busy = true
                    handler.postDelayed({
                        busy = false
                        if (stillAllowed()) {
                            dispatch(stroke, ::finish)
                        } else finish(false)
                    }, strokes.last().start - first.duration)
                } else {
                    finish(success)
                }
            }
        }
        if (covered == null) return send()
        busy = true
        covered.yieldTouch(true)
        // Android can retain a removed input target briefly in the compositor.
        handler.postDelayed({
            busy = false
            if (stillAllowed()) send() else finish(false)
        }, 120)
    }

    private fun startHold(stroke: StrokeDescription, seconds: Int, done: (Boolean) -> Unit) {
        held = stroke
        handler.postDelayed(timeout, seconds.coerceIn(1, 10) * 1000L)
        dispatch(stroke) { success ->
            if (!success) {
                held = null
                handler.removeCallbacks(timeout)
            }
            pendingRelease?.let {
                pendingRelease = null
                release(it)
            }
            done(success)
        }
    }

    private fun dispatch(stroke: StrokeDescription, done: (Boolean) -> Unit) {
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        busy = true
        val callback = object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription) = finish(true)
            override fun onCancelled(gestureDescription: GestureDescription) = finish(false)
            fun finish(success: Boolean) {
                busy = false
                done(success)
            }
        }
        val accepted = try {
            dispatchGesture(gesture, callback, handler)
        } catch (_: SecurityException) {
            false
        }
        if (!accepted) callback.finish(false)
    }

    internal fun release(done: (Boolean) -> Unit = {}) {
        val stroke = held
        if (stroke == null || pendingRelease != null) {
            done(false)
            return
        }
        if (busy) {
            pendingRelease = done
            return
        }
        held = null
        handler.removeCallbacks(timeout)
        val end = stroke.continueStroke(stroke.path, 0, 1, false)
        dispatch(end, done)
    }

    internal fun interrupt() {
        generation++
        changedAt = SystemClock.elapsedRealtime()
        app.session.interrupt()
        release()
    }

    override fun onInterrupt() = interrupt()

    private fun disconnect() {
        observing?.cancel()
        overlay?.hide()
        overlay = null
        interrupt()
        if (app.gestures.value === this) {
            app.gestures.value = null
            app.session.stop()
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        unregisterReceiver(screenOff)
        super.onDestroy()
    }
}
