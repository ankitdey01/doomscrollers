package app.doomscrollers

import android.app.UiAutomation
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class SpeechTrialTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val app = runner.targetContext.app

    @Test
    fun offlineEnglishAcrossVoices() = runBlocking {
        assumeTrue(Build.HARDWARE.startsWith("ranchu"))
        assumeTrue(InstrumentationRegistry.getArguments().getString("trials") == "true")
        val automation = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val airplane = automation.executeShellCommand("settings get global airplane_mode_on")
        assertEquals("Enable airplane mode for offline trials", "1",
            ParcelFileDescriptor.AutoCloseInputStream(airplane).bufferedReader().use { it.readText().trim() })
        val expected = listOf("next reel", "go back", "double tap", "mute mic", "please show me the next reel", "the sky is blue today")
        val installed = withTimeout(15000) { app.models.small.state.first { it != ModelState.Checking } }
        assertEquals(ModelState.Installed, installed)
        val failures = mutableListOf<String>()
        for (small in listOf(false, true)) {
            app.models.open(SpeechOptions(small = small)).use { stream ->
                assertEquals(ModelState.Installed, app.models.small.state.value)
                for (voice in listOf("Heera", "Ravi", "Zira")) {
                    var exact = 0
                    var complete = 0
                    var compute = 0L
                    val passed = mutableListOf<Int>()
                    for ((index, target) in expected.withIndex()) {
                        val pipe = automation.executeShellCommand("cat /data/local/tmp/samples/$voice-$index-16000.pcm")
                        val pcm = ParcelFileDescriptor.AutoCloseInputStream(pipe).use { it.readBytes() }
                        assertTrue("Missing synthetic input", pcm.size > SAMPLE_RATE)
                        val samples = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val start = SystemClock.elapsedRealtime()
                        var results = 0
                        var matched = false
                        while (samples.remaining() >= 1024) {
                            val line = stream.accept(FloatArray(1024) { samples.get() / 32768f }) ?: continue
                            if (line.isComplete && line.text.isNotBlank()) {
                                results++
                                matched = line.text.lowercase().replace(Regex("[^a-z ]"), "").trim() == target
                            }
                        }
                        compute += SystemClock.elapsedRealtime() - start
                        stream.reset()
                        if (results == 1) complete++
                        if (results == 1 && matched) {
                            exact++
                            passed.add(index)
                        }
                    }
                    println("Offline speech small=$small voice=$voice unique=$complete exact=$exact/6 computeMs=$compute ids=$passed")
                    if (complete != expected.size || exact < 4) failures.add("small=$small, $voice")
                }
            }
        }
        assertTrue("Insufficient recognition for $failures", failures.isEmpty())
    }
}
