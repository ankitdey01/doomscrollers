package app.doomscrollers

import android.app.UiAutomation
import android.content.Intent
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.math.roundToInt

class OverlayDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.app

    @Test
    fun dragHoldMuteResizeAndDrop() = runBlocking {
        assumeTrue(Build.HARDWARE.startsWith("ranchu"))
        assumeTrue(InstrumentationRegistry.getArguments().getString("targets") == "true")
        val automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val service = withTimeout(60_000) { app.gestures.filterNotNull().first() }
        fun shell(command: String): String =
            ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))
                .bufferedReader().use { it.readText() }
        suspend fun input(command: String) {
            shell("input $command")
            delay(450)
        }
        val saved = app.preferences.settings.filterNotNull().first().getOrThrow()
        val session = app.session
        fun dp(i: Int) = (i * app.resources.displayMetrics.density).roundToInt()
        val area = withContext(Dispatchers.Main) { service.usableArea() }
        val size = dp(56)
        val placement = Placement(area, size)
        val start = placement.position(Anchor())
        val x = start.x + size / 2
        val y = start.y + size / 2
        try {
            app.preferences.position(Anchor())
            app.preferences.resize(56)
            app.startActivity(Intent().setClassName("test.touch.first", "test.gestures.TouchActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            delay(1200)
            withContext(Dispatchers.Main) {
                session.start()
                session.listening(session.state.value.input ?: -1)
            }
            delay(800)
            shell("screencap -p /data/local/tmp/pet.png")
            input("tap $x $y")
            assertEquals(Mode.MUTED, session.mode)
            input("swipe $x $y $x $y 800")
            assertEquals(Mode.MUTED, session.mode)
            shell("screencap -p /data/local/tmp/controls.png")
            input("tap ${area.left + dp(30)} $y")
            input("tap ${start.x - dp(132)} $y")
            assertEquals(Mode.MUTED, session.mode)
            input("swipe $x $y $x $y 800")
            input("tap ${start.x - dp(84)} $y")
            fun AccessibilityNodeInfo.hasCloseButton(): Boolean =
                contentDescription == "Close settings" || (0 until childCount).any { getChild(it)?.hasCloseButton() == true }
            withTimeout(7000) {
                while (automation.rootInActiveWindow?.hasCloseButton() != true) {
                    delay(150)
                }
            }
            shell("input keyevent BACK")
            delay(800)
            input("swipe $x $y $x $y 800")
            input("tap ${start.x - dp(132)} $y")
            assertEquals(Mode.STARTING, session.mode)
            withContext(Dispatchers.Main) { session.listening(session.state.value.input ?: -1) }
            val y2 = area.top + area.height / 2
            input("swipe $x $y ${area.left + dp(42)} $y2 370")
            assertEquals(Mode.LISTENING, session.mode)
            val anchor = app.preferences.settings.value!!.getOrThrow().anchor
            assertFalse(anchor.right)
            val leftX = area.left + size / 2
            val down = SystemClock.uptimeMillis()
            fun inject(action: Int, px: Int) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, px.toFloat(), y2.toFloat(), 0)
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                assertTrue(automation.injectInputEvent(event, true))
                event.recycle()
            }
            inject(MotionEvent.ACTION_DOWN, leftX)
            inject(MotionEvent.ACTION_MOVE, x)
            inject(MotionEvent.ACTION_CANCEL, x)
            delay(350)
            assertEquals(anchor, app.preferences.settings.value!!.getOrThrow().anchor)
            input("tap $leftX $y2")
            assertEquals(Mode.MUTED, session.mode)
            assertTrue(automation.setRotation(UiAutomation.ROTATION_FREEZE_90))
            delay(1400)
            val landscape = withContext(Dispatchers.Main) { service.usableArea() }
            assertTrue(landscape.width > landscape.height)
            val rotated = Placement(landscape, size).position(anchor)
            input("tap ${rotated.x + size / 2} ${rotated.y + size / 2}")
            assertEquals(Mode.STARTING, session.mode)
            withContext(Dispatchers.Main) { session.listening(session.state.value.input ?: -1) }
            assertTrue(automation.setRotation(UiAutomation.ROTATION_FREEZE_0))
            delay(1300)
            app.preferences.resize(88)
            delay(450)
            val bigger = Placement(area, dp(88)).position(anchor)
            val bx = bigger.x + dp(44)
            val by = bigger.y + dp(44)
            input("tap $bx $by")
            assertEquals(Mode.MUTED, session.mode)
            input("swipe $bx $by ${area.left + area.width/2} ${area.bottom - dp(46)} 390")
            assertEquals(Mode.STOPPED, session.mode)
        } finally {
            withContext(Dispatchers.Main) { session.stop() }
            automation.setRotation(UiAutomation.ROTATION_UNFREEZE)
            app.preferences.position(saved.anchor)
            app.preferences.resize(saved.widthDp)
        }
    }
}
