package app.doomscrollers

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BlinkTest {
    @Test
    fun idlePauseThenBriefBlink() = runTest {
        val frames = mutableListOf(Pose.IDLE)
        val times = mutableListOf<Long>()
        backgroundScope.launch {
            blinkWhileIdle {
                frames += it
                times += currentTime
            }
        }
        advanceTimeBy(14_500)
        assertEquals(listOf(0, 1, 2, 1, 0), frames.take(5).map { it.ordinal })
        assertTrue(times.first() in 3000L..7000L)
        assertEquals(160L, times[3] - times.first())
        assertTrue(times[4] - times[3] in 3000L..7000L)
    }

    @Test
    fun interruptingABlinkNeverOverwritesInput() = runTest {
        var frame = Pose.IDLE
        val job = launch { blinkWhileIdle { frame = it } }
        while (frame != Pose.BLINK && currentTime < 7_200) advanceTimeBy(10)
        assertEquals(Pose.BLINK, frame)
        job.cancelAndJoin()
        frame = Pose.PRESSED
        advanceTimeBy(10_000)
        assertEquals(Pose.PRESSED, frame)
    }
}
