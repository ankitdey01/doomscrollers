package app.doomscrollers

import android.app.UiAutomation
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

// Uninterrupted synthetic media leakage. The last clip contains a literal command.
class PlaybackDeviceTest {
    @Test
    fun backgroundPlayback() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(Build.HARDWARE.startsWith("ranchu") && args.getString("corpus") == "true")
        val runner = InstrumentationRegistry.getInstrumentation()
        val automation = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val app = runner.targetContext.app
        val rules = CommandOptions()
        val guard = rules.copy(wake = true)
        val expected = listOf(Action.UP, Action.DOWN, Action.DOUBLE_TAP, Action.MUTE, null, null)
        val buddyStart = Phrase.entries.size + 20
        val clips = (Phrase.entries.size until buddyStart).toList() + Phrase.NEXT.ordinal +
            expected.indices.map { buddyStart + it }
        for (small in listOf(false, true)) {
            app.models.open(SpeechOptions(small = small)).use { model ->
                assertTrue(!small || app.models.small.state.value == ModelState.Installed)
                var seconds = 0.0
                var unrelated = 0
                var literal = 0
                var protectedHits = 0
                val hits = mutableMapOf<Action, Int>()
                for (voice in listOf("Heera", "Ravi", "Zira")) {
                    for (index in clips) {
                        val media = index < buddyStart
                        val file = if (media) "commands/$voice-$index" else "buddy/$voice-${index - buddyStart}"
                        val pipe = automation.executeShellCommand("cat /data/local/tmp/$file-16000.pcm")
                        val pcm = ParcelFileDescriptor.AutoCloseInputStream(pipe).use { it.readBytes() }
                        assertTrue(pcm.size > SAMPLE_RATE)
                        val samples = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        while (samples.remaining() >= 1024) {
                            val frame = FloatArray(1024) { samples.get() / 32768f * (if (media) .25f else 1f) }
                            if (media) seconds += frame.size.toDouble() / SAMPLE_RATE
                            val line = model.accept(frame) ?: continue
                            if (!line.isComplete) continue
                            val result = guard.resolve(line.text, JevOptions()) { _, _, _ -> throw AssertionError() }
                            if (media && result != null) protectedHits++
                            if (!media && result != null) {
                                assertEquals(expected[index - buddyStart], result)
                                hits[result] = (hits[result] ?: 0) + 1
                            }
                            if (media && rules.resolve(line.text, JevOptions()) { _, _, _ -> throw AssertionError() } != null) {
                                if (index == Phrase.NEXT.ordinal) literal++ else unrelated++
                            }
                        }
                    }
                }
                println("Media simulation small=$small seconds=$seconds unrelated=$unrelated literal=$literal protectedHits=$protectedHits hits=$hits")
                assertEquals(0, protectedHits)
                assertTrue("No direct-mode control hit", literal > 0)
                assertEquals(expected.filterNotNull().toSet(), hits.keys)
                assertTrue(hits.values.sum() >= 6)
            }
        }
    }
}
