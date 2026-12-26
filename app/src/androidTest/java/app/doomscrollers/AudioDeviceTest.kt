package app.doomscrollers

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.NotificationManager
import android.app.UiAutomation
import android.media.AudioManager
import android.media.audiofx.AcousticEchoCanceler
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class AudioDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.app
    private val audio = app.getSystemService(AudioManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val session = app.session

    @Test
    fun foregroundCaptureNotificationPauseLockAndStop() = runBlocking {
        assumeTrue(Build.HARDWARE.startsWith("ranchu"))
        assumeTrue(InstrumentationRegistry.getArguments().getString("targets") == "true")
        val automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        withTimeout(60_000) { app.gestures.filterNotNull().first() }
        automation.grantTestMic(app)
        if (Build.VERSION.SDK_INT >= 33) automation.grantRuntimePermission(app.packageName, POST_NOTIFICATIONS)
        fun shell(command: String) {
            ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use { it.readBytes() }
        }
        suspend fun await(mode: Mode) {
            repeat(120) {
                val configs = audio.activeRecordingConfigurations
                val correct = if (mode == Mode.LISTENING) {
                    configs.any { it.clientFormat.sampleRate == SAMPLE_RATE && it.clientFormat.channelCount == 1 }
                } else configs.isEmpty()
                val expectedMode = if (mode == Mode.LISTENING) AudioManager.MODE_IN_COMMUNICATION else AudioManager.MODE_NORMAL
                if (session.mode == mode && correct && audio.mode == expectedMode &&
                    notifications.activeNotifications.isEmpty() == (mode == Mode.STOPPED)) return
                delay(100)
            }
            fail("Wanted $mode, got ${session.mode}, ${session.error.value}, recordings=${audio.activeRecordingConfigurations.size}")
        }
        fun action(name: String) {
            notifications.activeNotifications.single().notification.actions.single { it.title == name }.actionIntent.send()
        }
        suspend fun lockAndReturn(expected: Mode) {
            shell("input keyevent KEYCODE_SLEEP")
            await(Mode.SUSPENDED)
            shell("input keyevent KEYCODE_WAKEUP")
            delay(1200)
            if (!app.unlocked()) shell("input swipe 540 1950 540 300 350")
            await(expected)
        }
        val original = app.preferences.settings.filterNotNull().first().getOrThrow().speech
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            try {
                scenario.onActivity { it.startListening() }
                await(Mode.LISTENING)
                assertNotNull(session.audio.value)
                if (!AcousticEchoCanceler.isAvailable()) assertEquals(EffectState.UNAVAILABLE, session.audio.value?.echo)
                val previousInput = session.state.value.input
                app.preferences.disableGain(!original.disableGain)
                withTimeout(12_000) { session.state.first { it.input != previousInput } }
                await(Mode.LISTENING)
                val before = audio.activeRecordingConfigurations.single().clientAudioSessionId
                instrumentation.runOnMainSync { session.toggleMute(); session.toggleMute() }
                await(Mode.LISTENING)
                assertNotEquals(before, audio.activeRecordingConfigurations.single().clientAudioSessionId)
                scenario.onActivity { session.stop(); it.startListening() }
                await(Mode.LISTENING)
                shell("input keyevent HOME")
                delay(750)
                await(Mode.LISTENING)
                action("Mute")
                await(Mode.MUTED)
                lockAndReturn(Mode.MUTED)
                action("Resume")
                await(Mode.LISTENING)
                lockAndReturn(Mode.LISTENING)
                action("Stop")
                await(Mode.STOPPED)
            } finally {
                instrumentation.runOnMainSync { session.stop() }
                app.preferences.disableGain(original.disableGain)
                shell("input keyevent KEYCODE_WAKEUP")
            }
        }
    }
}

internal fun UiAutomation.grantTestMic(app: Doomscrollers) {
    val pipe = executeShellCommand("pm grant ${app.packageName} android.permission.RECORD_AUDIO")
    ParcelFileDescriptor.AutoCloseInputStream(pipe).use { it.readBytes() }
    check(app.hasMic())
}
