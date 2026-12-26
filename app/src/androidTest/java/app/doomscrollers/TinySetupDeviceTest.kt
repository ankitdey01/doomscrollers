package app.doomscrollers

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

// Voice and Home suites can run on a fresh, connected install or a prepared offline device.
internal fun awaitTiny() {
    val app = InstrumentationRegistry.getInstrumentation().targetContext.app
    val ready = runBlocking {
        withTimeout(360_000) {
            app.models.tiny.state.first { it == ModelState.Installed || it == ModelState.Failed }
        }
    }
    assertEquals("Finish the Tiny download on Home before testing offline", ModelState.Installed, ready)
}

class TinySetupDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    // Run individually with -e setup true on a clean emulator with network access.
    @Test
    fun firstLaunchCancelRecreateRetryAndOpen() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("setup") == "true")
        val app = ui.activity.app
        val state = app.models.tiny.state
        ui.waitUntil(15_000) { state.value is ModelState.Downloading }
        ui.onNodeWithText("Downloading Tiny").assertIsDisplayed()
        ui.onNodeWithText("Start listening").assertDoesNotExist()
        ui.onNodeWithText("Cancel download").performScrollTo().performClick()
        ui.waitUntil(40_000) { state.value == ModelState.Absent }
        assertFalse(File(app.noBackupFilesDir, "tiny-partial").exists())
        ui.activityRule.scenario.recreate()
        ui.onNodeWithText("Download Tiny · 45.4 MB").performScrollTo().performClick()
        awaitTiny()
        ui.onNodeWithText("Start listening").assertExists()
        assertTrue(tinyFiles.all { it.matches(File(app.noBackupFilesDir, "tiny/" + it.name)) })
        runBlocking {
            app.models.open(SpeechOptions()).use { assertNull(it.accept(FloatArray(1024))) }
        }
    }
}
