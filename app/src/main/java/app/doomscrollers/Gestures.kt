package app.doomscrollers

internal enum class Action(val label: String) {
    UP("Swipe up"), DOWN("Swipe down"), LEFT("Swipe left"), RIGHT("Swipe right"),
    TAP("Tap"), DOUBLE_TAP("Double tap"), HOLD("Hold right edge"), RELEASE("Release"),
    TOGGLE_SPEED("Toggle speed"), MUTE("Mute mic"),
}

internal data class GestureOptions(
    val distance: Int = 50,
    val durationMs: Int = 280,
    val cooldownMs: Int = 600,
    val tapX: Int = 50,
    val tapY: Int = 50,
    val holdSeconds: Int = 5,
)

internal data class Area(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}

internal data class Stroke(
    val x: Float, val y: Float,
    val endX: Float = x, val endY: Float = y,
    val duration: Long = 60, val start: Long = 0,
)

internal fun Area.strokes(action: Action, options: GestureOptions): List<Stroke> {
    if (width < 2 || height < 2) return emptyList()
    val cx = left + width / 2f
    val cy = top + height / 2f
    val span = options.distance.coerceIn(20, 80) / 200f
    val x = width * span
    val y = height * span
    val time = options.durationMs.coerceIn(100, 800).toLong()
    return when (action) {
        Action.UP -> listOf(Stroke(cx, cy + y, cx, cy - y, time))
        Action.DOWN -> listOf(Stroke(cx, cy - y, cx, cy + y, time))
        Action.LEFT -> listOf(Stroke(cx + x, cy, cx - x, cy, time))
        Action.RIGHT -> listOf(Stroke(cx - x, cy, cx + x, cy, time))
        Action.TAP, Action.DOUBLE_TAP -> {
            val tap = Stroke(
                left + width * options.tapX.coerceIn(10, 90) / 100f,
                top + height * options.tapY.coerceIn(10, 90) / 100f,
            )
            if (action == Action.DOUBLE_TAP) listOf(tap, tap.copy(start = 150)) else listOf(tap)
        }
        Action.HOLD -> listOf(Stroke(left + width * 0.9f, cy, duration = 40))
        Action.MUTE, Action.RELEASE, Action.TOGGLE_SPEED -> emptyList()
    }
}

// Restrict system surfaces without accessing the view hierarchy or keeping an app history.
internal fun isProtectedWindow(owner: String?, type: String?): Boolean {
    if (owner.isNullOrBlank() || type.isNullOrBlank() || owner == "android" || owner == "app.doomscrollers") return true
    return owner == "com.android.settings" || owner == "com.android.systemui" ||
        owner.contains("permissioncontroller", true) || owner.contains("packageinstaller", true) ||
        type.contains("GrantPermissions", true)
}
