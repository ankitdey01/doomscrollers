package app.doomscrollers

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.animation.DecelerateInterpolator
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.math.hypot
import kotlin.math.roundToInt

internal class FloatingPet(
    private val service: GestureService,
    private val toggleMute: () -> Unit,
    private val stop: () -> Unit,
) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private fun dp(value: Int) = (value * service.resources.displayMetrics.density).roundToInt()
    private var settings = Settings()
    private var mode = Mode.STOPPED
    private var showing = false
    private var yielding = false
    private var reaction = Pose.IDLE
    private var area = service.usableArea()
    private var layout = Placement(area, dp(settings.widthDp))
    private var position = layout.position(settings.anchor)
    private var snap: ValueAnimator? = null
    private var touch: Pose? = null
    private var origin = position
    private var downX = 0f
    private var downY = 0f
    private val slop = ViewConfiguration.get(service).scaledTouchSlop
    private val longPress = Runnable { if (touch == Pose.PRESSED) pet.performLongClick() }
    // handleTouch routes single taps and holds through the same performClick/LongClick
    // methods that accessibility services use without a raw touch sequence.
    @SuppressLint("ClickableViewAccessibility")
    private val pet = PetView(service).apply {
        setOnClickListener {
            hideMenu()
            toggleMute()
        }
        setOnLongClickListener {
            if (touch == Pose.PRESSED) touch = Pose.HELD
            render()
            showMenu()
            true
        }
        setOnTouchListener { _, event -> handleTouch(event) }
    }
    private val params = window(layout.size, layout.size)
    private var menu: View? = null
    val interacting get() = touch != null || menu != null
    private val target = ImageView(service).apply {
        setImageResource(R.drawable.ic_close)
        background = background(Color.rgb(170, 35, 45))
        setPadding(dp(16), dp(16), dp(16), dp(16))
        contentDescription = "Drop to stop"
    }
    private val targetSize = dp(68)
    private val targetBounds = window(targetSize, targetSize).apply { flags = flags or LayoutParams.FLAG_NOT_TOUCHABLE }

    @Suppress("RtlHardcoded")
    private fun window(width: Int, height: Int) = LayoutParams(
        width, height, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        if (android.os.Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
        title = "Doomscrollers pet"
    }

    fun show(options: Settings, mode: Mode, pose: Pose) {
        showing = true
        val changed = options.widthDp != settings.widthDp || options.anchor != settings.anchor
        settings = options
        this.mode = mode
        reaction = pose
        if (changed || pet.parent == null) relayout()
        if (!yielding && pet.parent == null) wm.addView(pet, params)
        render()
    }

    fun relayout() {
        cancelTouch()
        snap?.cancel()
        area = service.usableArea()
        layout = Placement(area, dp(settings.widthDp))
        params.width = layout.size
        params.height = layout.size
        move(layout.position(settings.anchor))
    }

    fun hide() {
        showing = false
        snap?.cancel()
        cancelTouch()
        if (pet.parent != null) wm.removeViewImmediate(pet)
    }

    private fun render() {
        val pose = touch ?: when (mode) {
            Mode.MUTED -> Pose.SLEEPING
            Mode.STARTING -> Pose.THINKING
            else -> reaction
        }
        pet.show(settings.pet, pose, !settings.reduceMotion)
        val label = when (mode) {
            Mode.MUTED -> "Microphone muted. Resume"
            Mode.LISTENING -> "Listening. Mute microphone"
            else -> mode.label
        }
        pet.contentDescription = "${settings.pet.name}. $label. Hold for controls."
    }

    private fun handleTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                service.interrupt()
                snap?.takeIf { it.isRunning }?.end()
                hideMenu()
                downX = event.rawX
                downY = event.rawY
                origin = position
                touch = Pose.PRESSED
                pet.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                render()
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> cancelTouch()
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                if (touch == null) return true
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (touch != Pose.DRAGGED && hypot(dx, dy) > slop) {
                    pet.removeCallbacks(longPress)
                    hideMenu()
                    touch = Pose.DRAGGED
                    render()
                    targetBounds.x = area.left + (area.width - targetSize) / 2
                    targetBounds.y = area.bottom - targetSize - dp(12)
                    wm.addView(target, targetBounds)
                }
                if (touch == Pose.DRAGGED) {
                    move(layout.clamp(origin.x + dx.roundToInt(), origin.y + dy.roundToInt()))
                    target.alpha = if (overTarget()) 1f else 0.72f
                }
                if (event.actionMasked != MotionEvent.ACTION_UP) return true
                pet.removeCallbacks(longPress)
                val previous = touch
                touch = null
                render()
                when (previous) {
                    Pose.PRESSED -> pet.performClick()
                    Pose.DRAGGED -> {
                        hideTarget()
                        if (overTarget()) stop() else snapToEdge()
                    }
                    else -> Unit
                }
            }
        }
        return true
    }

    private fun overTarget() = hypot(
        position.x + layout.size / 2f - targetBounds.x - targetSize / 2f,
        position.y + layout.size / 2f - targetBounds.y - targetSize / 2f,
    ) <= targetSize / 2f

    private fun cancelTouch() {
        pet.removeCallbacks(longPress)
        if (touch == Pose.DRAGGED) move(layout.position(settings.anchor))
        touch = null
        hideTarget()
        hideMenu()
        render()
    }

    private fun hideTarget() {
        if (target.parent != null) wm.removeViewImmediate(target)
    }

    private fun move(to: Position) {
        position = to
        params.x = to.x
        params.y = to.y
        if (pet.parent != null) wm.updateViewLayout(pet, params)
    }

    // Only the initial down chooses the receiver. On overlapping starts, remove
    // the small window before dispatch so the pet can never tap itself.
    fun overlaps(stroke: Stroke) = pet.parent != null &&
        stroke.x >= position.x && stroke.x < position.x + layout.size &&
        stroke.y >= position.y && stroke.y < position.y + layout.size

    fun yieldTouch(enabled: Boolean) {
        yielding = enabled
        if (enabled) {
            wm.removeViewImmediate(pet)
        } else if (showing && pet.parent == null && service.unlocked()) {
            wm.addView(pet, params)
        }
    }

    private fun snapToEdge() {
        val anchor = layout.nearest(position)
        settings = settings.copy(anchor = anchor)
        service.app.save { position(anchor) }
        val to = layout.position(anchor)
        if (settings.reduceMotion || !ValueAnimator.areAnimatorsEnabled()) {
            move(to)
            return
        }
        snap = ValueAnimator.ofInt(position.x, to.x).apply {
            duration = 170
            interpolator = DecelerateInterpolator()
            addUpdateListener { move(Position(it.animatedValue as Int, to.y)) }
            start()
        }
    }

    private fun background(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(32).toFloat()
        setStroke(dp(1), Color.DKGRAY)
    }

    private fun showMenu() {
        hideMenu()
        val controls = object : LinearLayout(service) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.action == MotionEvent.ACTION_OUTSIDE) hideMenu()
                return super.dispatchTouchEvent(event)
            }
        }.apply {
            background = background(Color.rgb(26, 26, 26))
            gravity = Gravity.CENTER
        }
        fun control(icon: Int, label: String, action: () -> Unit) {
            val button = ImageButton(service).apply {
                setImageResource(icon)
                contentDescription = label
                setBackgroundResource(android.R.drawable.list_selector_background)
                setOnClickListener { hideMenu(); action() }
            }
            controls.addView(button, dp(48), dp(48))
        }
        if (mode == Mode.MUTED) control(R.drawable.ic_mic, "Resume listening", toggleMute)
        else control(R.drawable.ic_mic_off, "Mute microphone", toggleMute)
        control(R.drawable.ic_gear, "Settings") {
            service.startActivity(Intent(service, MainActivity::class.java).apply {
                action = SHOW_SETTINGS
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
        control(R.drawable.ic_stop, "Stop listening", stop)
        val menuParams = window(dp(156), dp(56))
        val anchor = layout.menu(position, menuParams.width, menuParams.height, dp(6))
        menuParams.x = anchor.x
        menuParams.y = anchor.y
        menuParams.flags = menuParams.flags or LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        menu = controls
        wm.addView(controls, menuParams)
    }

    private fun hideMenu() {
        menu?.let { if (it.parent != null) wm.removeViewImmediate(it) }
        menu = null
    }
}
