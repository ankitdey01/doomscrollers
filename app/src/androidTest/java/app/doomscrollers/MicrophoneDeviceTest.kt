package app.doomscrollers

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaRecorder.AudioSource
import android.os.Build
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

// Inject synthetic speech via the dedicated emulator's injectAudio RPC during this test.
class MicrophoneDeviceTest {
    @Test
    fun activeMediaOnTheEmulatorSpeakerIsDetected() = runBlocking {
        assumeTrue(Build.HARDWARE.startsWith("ranchu") && InstrumentationRegistry.getArguments().getString("targets") == "true")
        val audio = InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(AudioManager::class.java)
        assertFalse(audio.speakerPlayback())
        val silence = ByteArray(SAMPLE_RATE * 4)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(silence.size)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        try {
            assertEquals(silence.size, track.write(silence, 0, silence.size))
            track.play()
            kotlinx.coroutines.delay(350)
            assertTrue(audio.speakerPlayback())
        } finally {
            track.release()
        }
    }

    @Test
    fun echoModeUsesCommunicationCaptureWithoutChangingPlayback() = runBlocking {
        val runner = InstrumentationRegistry.getInstrumentation()
        assumeTrue(Build.HARDWARE.startsWith("ranchu") && InstrumentationRegistry.getArguments().getString("targets") == "true")
        val app = runner.targetContext.app
        runner.uiAutomation.grantTestMic(app)
        val audio = app.getSystemService(AudioManager::class.java)
        val mode = audio.mode
        val volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        ActivityScenario.launch(MainActivity::class.java).use {
            for (options in listOf(SpeechOptions(), SpeechOptions(disableGain = true))) {
                var source: Int? = null
                var liveMode: Int? = null
                withTimeoutOrNull(1500) {
                    app.record(options) { _, status, _ ->
                        assertTrue(status.speaker)
                        liveMode = audio.mode
                        source = audio.activeRecordingConfigurations.singleOrNull()?.clientAudioSource
                    }
                }
                assertEquals(AudioSource.VOICE_COMMUNICATION, source)
                assertEquals(AudioManager.MODE_IN_COMMUNICATION, liveMode)
                kotlinx.coroutines.delay(400)
                assertEquals(mode, audio.mode)
                assertEquals(volume, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
            }
        }
    }

    @Test
    fun deliveredSpeechIsAudibleAndDetected() = runBlocking {
        assumeTrue(Build.HARDWARE.startsWith("ranchu"))
        assumeTrue(InstrumentationRegistry.getArguments().getString("inject") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.app
        ActivityScenario.launch(MainActivity::class.java).use {
            app.models.open(SpeechOptions()).use { stream ->
                var onset = false
                var completed = false
                var frames = 0
                var peak = 0f
                withTimeoutOrNull(11500) {
                    app.record(SpeechOptions()) { audio, _, timestamp ->
                        assertTrue(android.os.SystemClock.elapsedRealtime() - timestamp in 0..MAX_DECISION_MS)
                        frames++
                        peak = maxOf(peak, audio.maxOf { abs(it) })
                        val line = stream.accept(audio) ?: return@record
                        if (line.isComplete) completed = line.text.isNotBlank() else onset = true
                    }
                }
                assertTrue("Frames=$frames, peak=$peak, VAD=$onset, final=$completed", onset && completed)
            }
        }
    }
}
