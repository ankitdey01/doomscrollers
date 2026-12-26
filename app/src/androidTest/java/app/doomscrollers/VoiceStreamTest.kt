package app.doomscrollers

import android.app.UiAutomation
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class VoiceStreamTest {
    @org.junit.Before fun prepareModel() = awaitTiny()

    @Test
    fun speechOpensAndCompletesOneSegment() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("samples") == "true")
        val runner = InstrumentationRegistry.getInstrumentation()
        val automation = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val pipe = automation.executeShellCommand("cat /data/local/tmp/command.pcm")
        val data = ParcelFileDescriptor.AutoCloseInputStream(pipe).use { it.readBytes() }
        val samples = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        var started = false
        var completed = 0
        runner.targetContext.app.models.open(SpeechOptions()).use { stream ->
            while (samples.remaining() >= 1024) {
                val line = stream.accept(FloatArray(1024) { samples.get() / 32768f }) ?: continue
                if (line.isComplete) {
                    completed++
                    assertTrue(line.text.isNotBlank())
                } else {
                    started = true
                    assertTrue(line.text.isEmpty())
                }
            }
        }
        assertTrue("Missing speech onset", started)
        assertEquals(1, completed)
    }

    @Test
    fun sileroDoesNotOpenASegmentForSilence() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.app.models.open(SpeechOptions()).use { stream ->
            repeat(40) { assertNull(stream.accept(FloatArray(1024))) }
            stream.reset()
            repeat(16) { assertNull(stream.accept(FloatArray(1024))) }
        }
    }
}
