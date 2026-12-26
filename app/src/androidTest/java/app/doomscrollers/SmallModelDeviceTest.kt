package app.doomscrollers

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class SmallModelDeviceTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.app
    private val models get() = app.models.small
    private fun emulatorOnly() {
        assumeTrue(Build.HARDWARE.startsWith("ranchu"))
        assumeTrue(InstrumentationRegistry.getArguments().getString("download") == "true")
    }

    @Test
    fun cancelRetryAndInstall() = runBlocking {
        emulatorOnly()
        val state = models.state
        withTimeout(10_000) { state.first { it != ModelState.Checking } }
        if (state.value == ModelState.Installed) {
            withContext(Dispatchers.Main) { models.remove() }
            withTimeout(8000) { state.first { it == ModelState.Absent } }
        }
        withContext(Dispatchers.Main) { models.download() }
        withTimeout(60_000) {
            state.first { it is ModelState.Downloading && it.percent > 0 || it == ModelState.Failed }
        }
        assertTrue("Download did not start", state.value is ModelState.Downloading)
        withContext(Dispatchers.Main) { models.cancel() }
        withTimeout(40_000) { state.first { it == ModelState.Absent } }
        assertFalse(File(app.noBackupFilesDir, "small-partial").exists())
        withContext(Dispatchers.Main) { models.download() }
        withTimeout(360_000) {
            state.first { it == ModelState.Installed || it == ModelState.Failed }
        }
        assertEquals(ModelState.Installed, state.value)
        app.models.open(SpeechOptions(small = true)).use { assertNull(it.accept(FloatArray(1024))) }
        app.preferences.chooseSmall(true)
        withTimeout(4000) { app.preferences.settings.first { it?.getOrNull()?.speech?.small == true } }
        Unit
    }

    @Test
    fun missingNetworkLeavesTinyReady() = runBlocking {
        emulatorOnly()
        assumeTrue(android.provider.Settings.Global.getInt(app.contentResolver, "airplane_mode_on", 0) == 1)
        val state = withTimeout(10000) { models.state.first { it != ModelState.Checking } }
        assumeTrue(state == ModelState.Absent)
        withContext(Dispatchers.Main) { models.download() }
        withTimeout(5000) {
            app.models.open(SpeechOptions(small = true)).use { assertNull(it.accept(FloatArray(1024))) }
        }
        withTimeout(40000) { models.state.first { it == ModelState.Failed } }
        assertFalse(File(app.noBackupFilesDir, "small-partial").exists())
        assertFalse(File(app.noBackupFilesDir, "small").exists())
    }

    @Test
    fun removeInstalledModel() = runBlocking {
        emulatorOnly()
        val initial = withTimeout(10000) { models.state.first { it != ModelState.Checking } }
        if (initial != ModelState.Installed) {
            withContext(Dispatchers.Main) { models.download() }
            withTimeout(360_000) {
                models.state.first { it == ModelState.Installed || it == ModelState.Failed }
            }
            assertEquals(ModelState.Installed, models.state.value)
        }
        withContext(Dispatchers.Main) { models.remove() }
        withTimeout(8000) { models.state.first { it == ModelState.Absent } }
        assertFalse(File(app.noBackupFilesDir, "small").exists())
        assertFalse(app.preferences.settings.value!!.getOrThrow().speech.small)
        app.models.open(SpeechOptions()).use { assertNull(it.accept(FloatArray(1024))) }
    }

    @Test
    fun brokenSmallCannotReplaceTinyOrSurviveCanceledRetry() = runBlocking {
        emulatorOnly()
        val dir = File(app.noBackupFilesDir, "small")
        assumeTrue("Requires the disposable installed copy", dir.isDirectory)
        withTimeout(10000) { models.state.first { it == ModelState.Installed } }
        val config = File(dir, "streaming_config.json")
        val copy = config.readBytes()
        try {
            config.writeBytes(ByteArray(copy.size))
            app.models.open(SpeechOptions(small = true)).use { assertNull(it.accept(FloatArray(1024))) }
            assertEquals(ModelState.Failed, models.state.value)
            withContext(Dispatchers.Main) { models.download(); models.cancel() }
            withTimeout(40000) { models.state.first { it == ModelState.Failed } }
            withTimeout(4000) { app.preferences.settings.first { it?.getOrNull()?.speech?.small == false } }
        } finally {
            if (dir.isDirectory) config.writeBytes(copy)
        }
        Unit
    }
}
