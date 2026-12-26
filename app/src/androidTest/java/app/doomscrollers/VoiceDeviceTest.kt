package app.doomscrollers

import ai.moonshine.voice.TranscriptLine
import android.app.UiAutomation
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class VoiceDeviceTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val app = runner.targetContext.app
    private val session = app.session

    @Test
    fun commandsOnlyOnceWithinTheSameWindow() = runBlocking {
        assumeTrue(Build.HARDWARE.startsWith("ranchu"))
        assumeTrue(InstrumentationRegistry.getArguments().getString("targets") == "true")
        val automation = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val service = withTimeout(60_000) { app.gestures.filterNotNull().first() }
        automation.grantTestMic(app)
        suspend fun ready() {
            withTimeout(10_000) { session.state.first { it.mode == Mode.LISTENING } }
            delay(4000)
            assertTrue("Window guard blocked the target", withContext(Dispatchers.Main) { service.canAct() })
        }
        suspend fun shade(command: String) {
            val descriptor = automation.executeShellCommand("cmd statusbar $command")
            ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
            delay(1600)
        }
        suspend fun launchTarget(name: String) {
            val previous = service.generation
            app.startActivity(Intent().setClassName("test.touch.$name", "test.gestures.TouchActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            withTimeout(10_000) {
                while (automation.rootInActiveWindow?.packageName != "test.touch.$name" ||
                    !withContext(Dispatchers.Main) {
                        service.generation != previous && service.canAct() &&
                            SystemClock.elapsedRealtime() - service.changedAt >= 450
                    }) delay(100)
            }
        }
        fun touches() = automation.rootInActiveWindow?.findAccessibilityNodeInfosByText("ACTION_DOWN")
            ?.sumOf { node -> node.text?.toString()?.lines()?.count { it.startsWith("ACTION_DOWN") } ?: 0 } ?: 0

        val saved = app.preferences.settings.filterNotNull().first().getOrThrow()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            try {
                scenario.onActivity { it.startListening() }
                withTimeout(10000) { session.state.first { it.mode == Mode.LISTENING } }
                delay(600)
                launchTarget("first")
                ready()
                for (mode in listOf(Mode.MUTED, Mode.STARTING)) {
                    withContext(Dispatchers.Main) { session.toggleMute() }
                    assertEquals(mode, session.mode)
                    delay(600)
                }
                ready()
                shade("expand-notifications")
                assertFalse("Notification shade", withContext(Dispatchers.Main) { service.canAct() })
                shade("collapse")
                assertTrue("Underlying app", withContext(Dispatchers.Main) { service.canAct() })
                val input = session.state.value.input!!
                val voice = VoiceCommands(app, input)
                suspend fun send(
                    text: String,
                    final: Boolean = true,
                    captured: Long = SystemClock.elapsedRealtime(),
                ) = withContext(Dispatchers.Main) {
                    voice.receive(TranscriptLine().apply {
                        this.text = text
                        this.isComplete = final
                    }, captured)
                }
                app.preferences.wake(true)
                app.preferences.settings.filterNotNull().first { it.getOrThrow().commands.wake }
                delay(200)
                send("next")
                delay(750)
                assertEquals(0, touches())
                send("Buddy, next")
                delay(1100)
                assertEquals(1, touches())
                app.preferences.wake(false)
                app.preferences.settings.filterNotNull().first { !it.getOrThrow().commands.wake }
                launchTarget("first")
                val initialWindow = service.generation
                val stable = SystemClock.elapsedRealtime() - service.changedAt
                send("next", final = false)
                assertEquals(Pose.LISTENING, session.reaction.value)
                delay(500)
                assertEquals(0, touches())
                val stamp = SystemClock.elapsedRealtime()
                send("next", captured = stamp)
                delay(100)
                assertEquals("stable $stable, window $initialWindow → ${service.generation}, phase ${session.mode}",
                    Pose.UP, session.reaction.value)
                delay(1050)
                send("next", captured = stamp)
                delay(500)
                assertEquals(1, touches())
                send("not next")
                delay(75)
                assertEquals(Pose.CONFUSED, session.reaction.value)
                send("up down")
                send("I like cats")
                send("like", captured = SystemClock.elapsedRealtime() - 5000)
                delay(750)
                assertEquals(1, touches())
                send("play", final = false)
                launchTarget("second")
                send("play")
                delay(450)
                assertEquals(0, touches())
                send("double tap")
                delay(1050)
                assertEquals(2, touches())
                app.preferences.resize(112)
                app.preferences.position(Anchor(true, 0.5f))
                delay(800)
                assertTrue("Target before overlap", withContext(Dispatchers.Main) { service.canAct() })
                val tapped = CompletableDeferred<Boolean>()
                val before = service.generation
                withContext(Dispatchers.Main) {
                    service.execute(Action.TAP, GestureOptions(tapX = 90)) { tapped.complete(it) }
                }
                val ok = withTimeout(2000) { tapped.await() }
                delay(400)
                assertTrue("Overlap window $before → ${service.generation}, phase ${session.mode} count ${touches()}", ok)
                assertEquals(3, touches())
                assertEquals(Mode.LISTENING, session.mode)
                delay(500)
                send("2x")
                delay(900)
                assertEquals("Covered hold", 4, touches())
                send("1x")
                delay(500)
                val lastUp = automation.rootInActiveWindow.findAccessibilityNodeInfosByText("ACTION_UP")
                    .first().text.toString().trim().substringAfterLast(" ").toInt()
                assertTrue("Covered hold ended at $lastUp ms", lastUp in 600..1400)
                for ((index, word) in listOf("tap", "pause", "resume", "play").withIndex()) {
                    send(word)
                    delay(850)
                    assertEquals("Single touch for $word", 5 + index, touches())
                }
                send("speed")
                delay(900)
                assertTrue(withContext(Dispatchers.Main) { service.holding })
                assertEquals(9, touches())
                send("speed")
                delay(500)
                assertFalse(withContext(Dispatchers.Main) { service.holding })
                assertEquals("Release must not start another touch", 9, touches())
                if (Build.VERSION.SDK_INT >= 33) {
                    val beforeDialog = service.generation
                    app.startActivity(Intent().setClassName("test.touch.first", "test.gestures.TouchActivity")
                        .putExtra("permission", true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                    withTimeout(8000) {
                        while (!automation.rootInActiveWindow?.packageName.toString().contains("permissioncontroller")) delay(100)
                    }
                    delay(500)
                    val allowed = withContext(Dispatchers.Main) { service.canAct() }
                    runner.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                    withTimeout(8000) {
                        while (!withContext(Dispatchers.Main) { service.canAct() }) delay(100)
                    }
                    delay(500)
                    assertFalse("Permission dialog", allowed)
                    assertTrue(service.generation > beforeDialog)
                    assertTrue("Permission dismissed", withContext(Dispatchers.Main) { service.canAct() })
                }
                val count = touches()
                send("mute")
                delay(75)
                assertEquals(Mode.MUTED, session.mode)
                send("next")
                delay(500)
                assertEquals(count, touches())
            } finally {
                runner.runOnMainSync { session.stop() }
                app.preferences.wake(saved.commands.wake)
                app.preferences.position(saved.anchor)
                app.preferences.resize(saved.widthDp)
            }
        }
    }
}
