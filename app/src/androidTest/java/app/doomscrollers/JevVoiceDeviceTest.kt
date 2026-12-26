package app.doomscrollers

import ai.moonshine.voice.TranscriptLine
import android.app.UiAutomation
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class JevVoiceDeviceTest {
    @Test
    fun pendingClassificationsAreCancelledBeforeActing() = runBlocking {
        val runner = InstrumentationRegistry.getInstrumentation()
        assumeTrue(Build.HARDWARE.startsWith("ranchu"))
        assumeTrue(InstrumentationRegistry.getArguments().getString("targets") == "true")
        val app = runner.targetContext.app
        val automation = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val service = withTimeout(60_000) { app.gestures.filterNotNull().first() }
        val states = app.preferences.settings.filterNotNull()
        assumeTrue(states.first().getOrThrow().jev.sealedKey == null)
        automation.grantTestMic(app)
        val keys = JevKey("test-${UUID.randomUUID()}")
        val pending = kotlinx.coroutines.channels.Channel<Unit>(1)
        val cancelled = kotlinx.coroutines.channels.Channel<Unit>(1)
        val client = Jev(keys) { _, _ ->
            try {
                pending.send(Unit)
                awaitCancellation()
            } finally {
                cancelled.trySend(Unit)
            }
        }
        suspend fun startTarget(name: String) {
            app.startActivity(Intent().setClassName("test.touch.$name", "test.gestures.TouchActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            withTimeout(10_000) {
                while (automation.rootInActiveWindow?.packageName != "test.touch.$name" ||
                    !withContext(Dispatchers.Main) { service.canAct() }) delay(100)
            }
            delay(600)
        }
        suspend fun begin() {
            withTimeout(10_000) { app.session.state.first { it.mode == Mode.LISTENING } }
            val input = checkNotNull(app.session.state.value.input)
            withContext(Dispatchers.Main) {
                VoiceCommands(app, input, client).receive(TranscriptLine().apply {
                    text = "Could you show me the next reel?"
                    isComplete = true
                }, SystemClock.elapsedRealtime())
            }
            withTimeout(1800) { pending.receive() }
            assertEquals(Pose.THINKING, app.session.reaction.value)
        }
        suspend fun checkCancelled() {
            withTimeout(1800) { cancelled.receive() }
            assertEquals(Pose.IDLE, app.session.reaction.value)
            assertTrue(automation.rootInActiveWindow.findAccessibilityNodeInfosByText("ACTION_DOWN").isEmpty())
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            try {
                client.save(app.preferences, UUID.randomUUID().toString())
                client.share(app.preferences, true)
                states.first { it.getOrThrow().jev.enabled }
                scenario.onActivity { it.startListening() }
                withTimeout(12_000) { app.session.state.first { it.mode == Mode.LISTENING } }
                startTarget("first")
                begin()
                startTarget("second")
                checkCancelled()
                begin()
                client.share(app.preferences, false)
                checkCancelled()
                client.share(app.preferences, true)
                states.first { it.getOrThrow().jev.enabled }
                delay(300)
                begin()
                runner.runOnMainSync { app.session.toggleMute() }
                checkCancelled()
                runner.runOnMainSync { app.session.toggleMute() }
                begin()
                client.remove(app.preferences)
                checkCancelled()
            } finally {
                runner.runOnMainSync { app.session.stop() }
                client.remove(app.preferences)
            }
        }
    }
}
