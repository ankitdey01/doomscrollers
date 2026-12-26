package app.doomscrollers

import android.app.Application
import android.content.Context
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

internal val Context.app: Doomscrollers get() = applicationContext as Doomscrollers

class Doomscrollers : Application() {
    internal val session = Session()
    internal val gestures = MutableStateFlow<GestureService?>(null)
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val preferences by lazy { AppPreferences(settingsStore, scope) }
    internal val jev by lazy { Jev() }
    internal val models by lazy { SpeechModels(this) }
    internal val saveFailed = MutableStateFlow(false)

    internal fun save(change: suspend AppPreferences.() -> Unit) {
        scope.launch {
            saveFailed.value = try {
                preferences.change()
                false
            } catch (_: IOException) {
                true
            }
        }
    }
}
