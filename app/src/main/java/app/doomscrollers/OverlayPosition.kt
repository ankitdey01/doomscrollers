package app.doomscrollers

import kotlin.math.roundToInt

internal data class Anchor(val right: Boolean = true, val fraction: Float = 0.35f)

internal data class Position(val x: Int, val y: Int)

internal class Placement(private val bounds: Area, val size: Int) {
    private val maxX = (bounds.right - size).coerceAtLeast(bounds.left)
    private val maxY = (bounds.bottom - size).coerceAtLeast(bounds.top)

    fun clamp(x: Int, y: Int) = Position(x.coerceIn(bounds.left, maxX), y.coerceIn(bounds.top, maxY))

    fun position(anchor: Anchor) = clamp(
        if (anchor.right) maxX else bounds.left,
        bounds.top + ((maxY - bounds.top) * anchor.fraction).roundToInt(),
    )

    fun nearest(point: Position) = Anchor(
        right = point.x - bounds.left >= maxX - point.x,
        fraction = ((point.y - bounds.top).toFloat() / (maxY - bounds.top).coerceAtLeast(1)).coerceIn(0f, 1f),
    )

    fun menu(point: Position, width: Int, height: Int, gap: Int): Position {
        val rightOfPet = point.x + size + gap
        val x = if (rightOfPet + width <= bounds.right) rightOfPet else point.x - gap - width
        return Position(
            x.coerceIn(bounds.left, (bounds.right - width).coerceAtLeast(bounds.left)),
            (point.y + (size - height) / 2).coerceIn(bounds.top, (bounds.bottom - height).coerceAtLeast(bounds.top)),
        )
    }
}
