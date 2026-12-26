package app.doomscrollers

import androidx.datastore.core.DataStore
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppPreferencesTest {
    @get:Rule val folder = TemporaryFolder()
    private val key = booleanPreferencesKey("reduce_motion")

    @Test
    fun failedReadCanRetryAndKeepObservingChanges() = runTest {
        val store = openStore(backgroundScope)
        store.edit { it[key] = true }
        var reads = 0
        val flaky = object : DataStore<Preferences> by store {
            override val data = store.data.onStart {
                if (reads++ == 0) throw IOException("Read failed")
            }
        }
        val preferences = AppPreferences(flaky, backgroundScope)
        val states = preferences.settings.filterNotNull()
        assertTrue(states.first().exceptionOrNull() is IOException)
        preferences.retryRead()
        assertTrue(states.first { it.isSuccess }.getOrThrow().reduceMotion)
        preferences.toggleReduceMotion()
        states.first { !it.getOrThrow().reduceMotion }
    }

    @Test
    fun twoTapsBeforeRedrawCancelEachOther() = runTest {
        val store = openStore(backgroundScope)
        val preferences = AppPreferences(store, backgroundScope)
        coroutineScope {
            repeat(2) { launch { preferences.toggleReduceMotion() } }
        }
        assertFalse(store.data.first()[key]!!)
    }

    @Test
    fun freshStoreDefaultsToMotionAllowedAndPublishesChanges() = runTest {
        val preferences = openPreferences(backgroundScope)
        val states = preferences.settings.filterNotNull()
        assertEquals(Settings(), states.first().getOrThrow())
        preferences.toggleReduceMotion()
        states.first { it.getOrThrow().reduceMotion }
        preferences.toggleReduceMotion()
        states.first { !it.getOrThrow().reduceMotion }
    }

    @Test
    fun petMotionDisclosureAndSpeechSurviveClosingAndReopeningStore() = runTest {
        val storeJob = Job(coroutineContext.job)
        val firstScope = CoroutineScope(coroutineContext + storeJob)
        try {
            val preferences = openPreferences(firstScope)
            preferences.toggleReduceMotion()
            preferences.selectPet(Pet.Byte)
            preferences.acknowledgeListening()
            preferences.chooseSmall(true)
        } finally {
            storeJob.cancelAndJoin()
        }

        val reopened = openPreferences(backgroundScope)
        assertEquals(
            Settings(Pet.Byte, true, disclosed = true, speech = SpeechOptions(small = true)),
            reopened.settings.filterNotNull().first().getOrThrow(),
        )
    }

    @Test
    fun queuedSwipesAdvanceTwiceAcrossTheBoundary() = runTest {
        val store = openStore(backgroundScope)
        val preferences = AppPreferences(store, backgroundScope)
        preferences.selectPet(Pet.Boo)
        coroutineScope {
            repeat(2) { launch { preferences.stepPet(1) } }
        }
        assertEquals("void", store.data.first()[stringPreferencesKey("pet")])
    }

    @Test
    fun commandOverridesPersistIndependentlyAndCanReset() = runTest {
        val preferences = openPreferences(backgroundScope)
        val states = preferences.settings.filterNotNull()
        preferences.mapPhrase(Phrase.NEXT, Action.RIGHT)
        preferences.enable(Action.RIGHT, false)
        val blocked = states.first { Action.RIGHT in it.getOrThrow().commands.disabled }.getOrThrow().commands
        assertEquals(LocalMatch.Reject, blocked.local("next"))
        assertEquals(Action.UP, blocked.local("skip").action)
        preferences.enable(Action.RIGHT, true)
        val enabled = states.first { Action.RIGHT !in it.getOrThrow().commands.disabled }.getOrThrow().commands
        assertEquals(Action.RIGHT, enabled.local("next").action)
        preferences.mapPhrase(Phrase.NEXT, Action.UP)
        val reset = states.first { it.getOrThrow().commands.mapping.isEmpty() }.getOrThrow().commands
        assertEquals(CommandOptions(), reset)
    }

    @Test
    fun jevAlwaysRequiresExplicitOptInAndResetsOnKeyChange() = runTest {
        val store = openStore(backgroundScope)
        val preferences = AppPreferences(store, backgroundScope)
        val states = preferences.settings.filterNotNull()
        preferences.enableJev(true)
        assertFalse(store.data.first()[booleanPreferencesKey("jev_enabled")]!!)
        preferences.storeJevKey("sealed")
        assertFalse(states.first { it.getOrThrow().jev.sealedKey != null }.getOrThrow().jev.enabled)
        preferences.enableJev(true)
        preferences.setConfidence(96)
        val saved = states.first { it.getOrThrow().jev.confidence == 96 }.getOrThrow().jev
        assertEquals(JevOptions("sealed", enabled = true, confidence = 96), saved)
        preferences.storeJevKey(null)
        assertFalse(states.first { it.getOrThrow().jev.sealedKey == null }.getOrThrow().jev.enabled)
    }

    @Test
    fun defaultGainUnlessFixedGainWasSelected() = runTest {
        val store = openStore(backgroundScope)
        suspend fun saved() = AppPreferences(store, backgroundScope).settings.filterNotNull().first().getOrThrow().speech
        assertFalse(saved().disableGain)
        store.edit { it[stringPreferencesKey("mic_profile")] = "FixedGain" }
        assertTrue(saved().disableGain)
        AppPreferences(store, backgroundScope).disableGain(false)
        assertFalse(saved().disableGain)
    }

    @Test
    fun retiredMicChoicesCannotDisableProcessing() = runTest {
        val store = openStore(backgroundScope)
        store.edit {
            it[booleanPreferencesKey("echo")] = false
            it[stringPreferencesKey("mic_profile")] = "Basic"
        }
        val saved = AppPreferences(store, backgroundScope).settings.filterNotNull().first().getOrThrow()
        assertEquals(SpeechOptions(), saved.speech)
    }

    @Test
    fun gestureAndSpeechSettingsPersistWithSafeLimits() = runTest {
        val store = openStore(backgroundScope)
        val preferences = AppPreferences(store, backgroundScope)
        preferences.sensitivity(100)
        preferences.disableGain(true)
        GestureSetting.entries.forEach { preferences.gesture(it, Int.MAX_VALUE) }
        val read = AppPreferences(store, backgroundScope).settings.filterNotNull().first().getOrThrow()
        assertEquals(SpeechOptions(threshold = .2f, disableGain = true), read.speech)
        assertEquals(GestureOptions(80, 800, 2000, 90, 90, 10), read.commands.gestures)
        GestureSetting.entries.forEach { preferences.gesture(it, Int.MIN_VALUE) }
        val minimum = AppPreferences(store, backgroundScope).settings.filterNotNull().first().getOrThrow()
        assertEquals(GestureOptions(20, 100, 0, 10, 10, 1), minimum.commands.gestures)
    }

    @Test
    fun unknownPetDefaultsToDoomcat() = runTest {
        val store = openStore(backgroundScope)
        store.edit { it[stringPreferencesKey("pet")] = "missing" }
        val preferences = AppPreferences(store, backgroundScope)
        assertEquals(Pet.Doomcat, preferences.settings.filterNotNull().first().getOrThrow().pet)
    }

    private fun openPreferences(scope: CoroutineScope) = AppPreferences(openStore(scope), scope)

    private fun openStore(scope: CoroutineScope): DataStore<Preferences> {
        // Android's File.renameTo cannot replace an existing preferences file on Windows.
        val storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) {
            folder.root.resolve("settings.preferences_pb").toOkioPath()
        }
        return PreferenceDataStoreFactory.create(storage = storage, scope = scope)
    }
}
