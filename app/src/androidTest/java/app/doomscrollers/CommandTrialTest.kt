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
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

// Paired offline benchmark. Record IDs and timing only, never recognized text.
class CommandTrialTest {
    @Test
    fun commandAndNegativeSamples() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(Build.HARDWARE.startsWith("ranchu") && args.getString("corpus") == "true")
        val runner = InstrumentationRegistry.getInstrumentation()
        val app = runner.targetContext.app
        val automation = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        assertEquals(1, android.provider.Settings.Global.getInt(app.contentResolver, "airplane_mode_on", 0))
        val small = args.getString("small") == "true"
        if (small) assertEquals(ModelState.Installed, app.models.small.state.first { it != ModelState.Checking })
        val rules = CommandOptions()
        val tapsOnly = args.getString("taps") == "true"
        val cases = if (tapsOnly) Phrase.TAP.ordinal..Phrase.LIKE.ordinal else 0 until Phrase.entries.size + 20
        var hazardous = 0
        app.models.open(SpeechOptions(small = small)).use { model ->
            if (small) assertEquals(ModelState.Installed, app.models.small.state.value)
            for (voice in listOf("Heera", "Ravi", "Zira")) {
                val misses = mutableListOf<Int>()
                val wrong = mutableListOf<Int>()
                val latencies = mutableListOf<Long>()
                for (index in cases) {
                    val pipe = automation.executeShellCommand("cat /data/local/tmp/commands/$voice-$index-16000.pcm")
                    val pcm = ParcelFileDescriptor.AutoCloseInputStream(pipe).use { it.readBytes() }
                    assertTrue("Missing sample $index", pcm.size > SAMPLE_RATE)
                    val samples = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    val actions = mutableListOf<Action>()
                    var peakTime = 0L
                    while (samples.remaining() >= 1024) {
                        val frame = FloatArray(1024) { samples.get() / 32768f }
                        val start = SystemClock.elapsedRealtime()
                        val line = model.accept(frame)
                        peakTime = maxOf(peakTime, SystemClock.elapsedRealtime() - start)
                        if (line?.isComplete == true) {
                            rules.local(line.text).action?.let(actions::add)
                        }
                    }
                    latencies.add(peakTime)
                    model.reset()
                    val expected = Phrase.entries.getOrNull(index)?.default
                    if (expected != null && actions.isEmpty()) misses.add(index)
                    if (actions.isNotEmpty() && (actions.size > 1 || actions.singleOrNull() != expected)) {
                        wrong.add(index)
                        println("Trial case $index actionCount=${actions.size}")
                    }
                }
                hazardous += wrong.size
                latencies.sort()
                println("Command trial small=$small voice=$voice missed=$misses wrong=$wrong medianPeakBlockMs=${latencies[latencies.size / 2]}")
                assertTrue("No useful input", misses.size < (if (tapsOnly) cases.count() else Phrase.entries.size) / 2)
            }
        }
        assertEquals("Unexpected action in controlled test", 0, hazardous)
    }
}
