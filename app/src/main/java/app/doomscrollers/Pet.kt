package app.doomscrollers

import kotlin.random.Random
import kotlinx.coroutines.delay

internal enum class Pet {
    Doomcat, Void, Mochi, Byte, Ember, Boo;

    val id = name.lowercase()
}

internal enum class Pose {
    IDLE, HALF_BLINK, BLINK, LISTENING,
    THINKING, HAPPY, CONFUSED, SLEEPING,
    LEFT, RIGHT, UP, DOWN,
    PRESSED, HELD, DRAGGED, SURPRISED,
}

internal suspend fun blinkWhileIdle(draw: (Pose) -> Unit) {
    while (true) {
        delay(Random.nextLong(3_000, 7_001))
        draw(Pose.HALF_BLINK)
        delay(45)
        draw(Pose.BLINK)
        delay(70)
        draw(Pose.HALF_BLINK)
        delay(45)
        draw(Pose.IDLE)
    }
}
