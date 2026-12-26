package app.doomscrollers

import android.content.Intent
import android.app.UiAutomation
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

// Explicit opt-in on an emulator with the two isolated touch targets installed.
class GestureDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.app

    @Test
    fun twoTargetsAndSystemLockout() = runBlocking {
        assumeTrue(Build.FINGERPRINT.contains("generic") || Build.HARDWARE.startsWith("ranchu"))
        assumeTrue(InstrumentationRegistry.getArguments().getString("targets") == "true")
        val automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val service = withTimeout(60_000) { app.gestures.filterNotNull().first() }
        suspend fun send(action: Action, cooldown: Int = 0): Boolean {
            val completed = CompletableDeferred<Boolean>()
            withContext(Dispatchers.Main) {
                service.execute(action, GestureOptions(cooldownMs = cooldown, holdSeconds = 1)) {
                    completed.complete(it)
                }
            }
            return withTimeout(2500) { completed.await() }
        }
        withContext(Dispatchers.Main) {
            app.session.start()
            app.session.listening(checkNotNull(app.session.state.value.input))
        }
        for (name in listOf("first", "second")) {
            app.startActivity(Intent().setClassName("test.touch.$name", "test.gestures.TouchActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            withTimeout(8_000) {
                while (automation.rootInActiveWindow?.packageName != "test.touch.$name" ||
                    !withContext(Dispatchers.Main) { service.canAct() }) delay(100)
            }
            for (action in listOf(Action.UP, Action.DOWN, Action.LEFT, Action.RIGHT, Action.TAP, Action.DOUBLE_TAP)) {
                assertTrue(action.name, send(action))
                delay(350)
            }
            assertFalse(send(Action.TAP, 2000))
            assertTrue(send(Action.HOLD))
            delay(600)
            assertFalse(send(Action.TAP))
            assertTrue(send(Action.RELEASE))
            assertFalse(send(Action.RELEASE))
            assertTrue(send(Action.HOLD))
            delay(1500)
            assertFalse(send(Action.RELEASE))
            assertTrue(send(Action.HOLD))
            delay(100)
            withContext(Dispatchers.Main) { service.interrupt() }
            delay(200)
            assertFalse(send(Action.RELEASE))
            val interrupted = CompletableDeferred<Boolean>()
            withContext(Dispatchers.Main) {
                service.execute(Action.DOUBLE_TAP, GestureOptions(cooldownMs = 0)) { interrupted.complete(it) }
                service.interrupt()
            }
            assertFalse(withTimeout(2000) { interrupted.await() })
            delay(350)
            val log = automation.executeShellCommand("logcat -d -v raw -s test.touch.$name:I")
            val touches = ParcelFileDescriptor.AutoCloseInputStream(log).bufferedReader().use { reader ->
                reader.readLines().filter { it.startsWith("ACTION_") }.takeLast(22)
            }
            assertEquals(touches.toString(), 22, touches.size)
            val pairs = touches.chunked(2).map { (start, end) ->
                assertTrue(start, start.startsWith("ACTION_DOWN"))
                assertTrue(end, end.startsWith("ACTION_UP"))
                start.split(" ").drop(1).map { it.toInt() } to end.split(" ").drop(1).map { it.toInt() }
            }
            assertTrue(pairs[0].first[1] > pairs[0].second[1])
            assertTrue(pairs[1].first[1] < pairs[1].second[1])
            assertTrue(pairs[2].first[0] > pairs[2].second[0])
            assertTrue(pairs[3].first[0] < pairs[3].second[0])
            for (index in listOf(4, 5, 6, 10)) assertEquals(pairs[4].first, pairs[index].first)
            assertTrue(pairs[7].first[0] > pairs[4].first[0])
            assertTrue(pairs[7].second[2] in 500..950)
            assertTrue(pairs[8].second[2] in 950..1500)
            assertTrue(pairs[9].second[2] in 60..650)
        }
        app.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        withTimeout(8_000) {
            while (automation.rootInActiveWindow?.packageName != "com.android.settings") delay(100)
        }
        assertFalse(withContext(Dispatchers.Main) { service.canAct() })
        assertFalse(send(Action.TAP))
        withContext(Dispatchers.Main) { app.session.stop() }
    }
}
