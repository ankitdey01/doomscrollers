package app.doomscrollers

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn

internal val Context.settingsStore by preferencesDataStore(name = "settings")

internal data class Settings(
    val pet: Pet = Pet.Doomcat,
    val reduceMotion: Boolean = false,
    val widthDp: Int = 56,
    val anchor: Anchor = Anchor(),
    val disclosed: Boolean = false,
    val speech: SpeechOptions = SpeechOptions(),
    val commands: CommandOptions = CommandOptions(),
    val jev: JevOptions = JevOptions(),
)

internal data class JevOptions(
    val sealedKey: String? = null,
    val enabled: Boolean = false,
    val confidence: Int = 90,
)

internal data class SpeechOptions(
    val small: Boolean = false,
    val threshold: Float = 0.5f,
    val disableGain: Boolean = false,
)

internal class AppPreferences(
    private val store: DataStore<Preferences>,
    scope: CoroutineScope,
) {
    private val reduceMotionKey = booleanPreferencesKey("reduce_motion")
    private val disclosed = booleanPreferencesKey("listening_disclosed")
    private val sealedKey = stringPreferencesKey("jev_sealed")
    private val jev = booleanPreferencesKey("jev_enabled")
    private val confidence = intPreferencesKey("jev_confidence")
    private val sensitivity = intPreferencesKey("sensitivity")
    private val wake = booleanPreferencesKey("wake_buddy")
    private val disableGain = booleanPreferencesKey("disable_gain")
    private val oldProfile = stringPreferencesKey("mic_profile")
    private val oldEcho = booleanPreferencesKey("echo")
    private val small = booleanPreferencesKey("small_model")
    private val disabled = stringSetPreferencesKey("disabled_actions")
    private val mappings = Phrase.entries.associateWith { stringPreferencesKey("map_${it.name}") }
    private val petKey = stringPreferencesKey("pet")
    private val width = intPreferencesKey("width_dp")
    private val right = booleanPreferencesKey("anchor_right")
    private val height = floatPreferencesKey("anchor_height")
    private val retry = Channel<Unit>()

    val settings: StateFlow<Result<Settings>?> = store.data
        .map { values ->
            Result.success(Settings(
                pet = values.pet(),
                disclosed = values[disclosed] == true,
                speech = SpeechOptions(
                    small = values[small] == true,
                    threshold = (100 - (values[sensitivity] ?: 50).coerceIn(20, 80)) / 100f,
                    // Only an explicitly selected, enabled 0.5 profile E opts out of system gain.
                    disableGain = values[disableGain] ?: (values[oldProfile] == "FixedGain" && values[oldEcho] != false),
                ),
                jev = JevOptions(
                    sealedKey = values[sealedKey],
                    enabled = values[jev] == true && values[sealedKey] != null,
                    confidence = (values[confidence] ?: 90).coerceIn(80, 99),
                ),
                commands = CommandOptions(
                    wake = values[wake] == true,
                    gestures = GestureOptions(
                        distance = GestureSetting.Distance.read(values),
                        durationMs = GestureSetting.Duration.read(values),
                        cooldownMs = GestureSetting.Cooldown.read(values),
                        tapX = GestureSetting.TapX.read(values),
                        tapY = GestureSetting.TapY.read(values),
                        holdSeconds = GestureSetting.Hold.read(values),
                    ),
                    disabled = Action.entries.filterTo(mutableSetOf()) { it.name in values[disabled].orEmpty() },
                    mapping = mappings.mapNotNull { (phrase, key) ->
                        val name = values[key] ?: return@mapNotNull null
                        val action = Action.entries.find { it.name == name } ?: return@mapNotNull null
                        phrase to action
                    }.toMap(),
                ),
                reduceMotion = values[reduceMotionKey] ?: false,
                widthDp = (values[width] ?: 56).coerceIn(48, 120),
                anchor = Anchor(
                    right = values[right] ?: true,
                    fraction = values[height]?.takeIf { it in 0f..1f } ?: Anchor().fraction,
                ),
            ))
        }
        .retryWhen { error, _ ->
            if (error !is IOException) return@retryWhen false
            emit(Result.failure(error))
            retry.receive()
            true
        }
        .stateIn(scope, SharingStarted.Eagerly, null)

    fun retryRead() {
        retry.trySend(Unit)
    }

    suspend fun storeJevKey(encrypted: String?) {
        store.edit {
            if (encrypted == null) it.remove(sealedKey) else it[sealedKey] = encrypted
            it[jev] = false
        }
    }

    suspend fun enableJev(enabled: Boolean) {
        store.edit { it[jev] = enabled && it[sealedKey] != null }
    }

    suspend fun setConfidence(percent: Int) {
        store.edit { it[confidence] = percent.coerceIn(80, 99) }
    }

    suspend fun sensitivity(value: Int) {
        store.edit { it[sensitivity] = value.coerceIn(20, 80) }
    }

    suspend fun wake(enabled: Boolean) {
        store.edit { it[wake] = enabled }
    }

    suspend fun disableGain(disabled: Boolean) {
        store.edit {
            it[disableGain] = disabled
            it.remove(oldProfile)
            it.remove(oldEcho)
        }
    }

    suspend fun gesture(setting: GestureSetting, value: Int) {
        store.edit { it[setting.key] = value.coerceIn(setting.range) }
    }

    suspend fun chooseSmall(use: Boolean) {
        store.edit { it[small] = use }
    }

    suspend fun enable(action: Action, enabled: Boolean) {
        store.edit {
            val off = it[disabled].orEmpty()
            it[disabled] = if (enabled) off - action.name else off + action.name
        }
    }

    suspend fun mapPhrase(phrase: Phrase, action: Action) {
        require(phrase.permits(action))
        val key = mappings.getValue(phrase)
        store.edit {
            if (action == phrase.default) it.remove(key) else it[key] = action.name
        }
    }

    suspend fun acknowledgeListening() {
        store.edit { it[disclosed] = true }
    }

    suspend fun toggleReduceMotion() {
        store.edit { it[reduceMotionKey] = it[reduceMotionKey] != true }
    }

    suspend fun selectPet(pet: Pet) {
        store.edit { it[petKey] = pet.id }
    }

    suspend fun resize(dp: Int) {
        store.edit { it[width] = dp.coerceIn(48, 120) }
    }

    suspend fun position(anchor: Anchor) {
        store.edit {
            it[right] = anchor.right
            it[height] = anchor.fraction
        }
    }

    suspend fun stepPet(direction: Int) {
        store.edit { values ->
            val index = (values.pet().ordinal + direction).mod(Pet.entries.size)
            values[petKey] = Pet.entries[index].id
        }
    }

    private fun Preferences.pet() = Pet.entries.find { it.id == this[petKey] } ?: Pet.Doomcat
}

internal enum class GestureSetting(
    val label: String,
    val unit: String,
    val range: IntRange,
    val step: Int,
    val get: (GestureOptions) -> Int,
) {
    Distance("Swipe distance", "%", 20..80, 5, GestureOptions::distance),
    Duration("Swipe duration", " ms", 100..800, 20, GestureOptions::durationMs),
    Cooldown("Cooldown", " ms", 0..2000, 100, GestureOptions::cooldownMs),
    TapX("Tap from left", "%", 10..90, 5, GestureOptions::tapX),
    TapY("Tap from top", "%", 10..90, 5, GestureOptions::tapY),
    Hold("Hold limit", " s", 1..10, 1, GestureOptions::holdSeconds);

    val key = intPreferencesKey("gesture_$name")
    fun read(values: Preferences) = (values[key] ?: get(GestureOptions())).coerceIn(range)
}
