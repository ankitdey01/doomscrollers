package app.doomscrollers

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class Mode(val label: String) {
    STOPPED("Stopped"),
    STARTING("Starting microphone…"),
    LISTENING("Listening"),
    MUTED("Microphone muted"),
    SUSPENDED("Paused until you unlock"),
}
internal enum class EffectState(val label: String) { ON("active"), OFF("inactive"), UNAVAILABLE("unavailable"), UNKNOWN("unknown") }

internal data class Phase(val mode: Mode = Mode.STOPPED, val run: Long = 0, val input: Long? = null)

internal class Session {
    val voiceLog = if (BuildConfig.DEBUG) VoiceLog() else null
    private val current = MutableStateFlow(Phase())
    val state = current.asStateFlow()
    val mode get() = state.value.mode
    val reaction = MutableStateFlow(Pose.IDLE)
    private var response: Job? = null
    val error = MutableStateFlow<String?>(null)
    val audio = MutableStateFlow<MicStatus?>(null)
    private var wasMuted = false
    private var nextInput = 0L

    fun interrupt() {
        response?.cancel()
        response = null
        reaction.value = Pose.IDLE
    }

    fun respond(scope: CoroutineScope, block: suspend CoroutineScope.() -> Unit) {
        interrupt()
        val job = scope.launch(start = CoroutineStart.LAZY, block = block)
        response = job
        job.start()
    }

    // New identifiers survive StateFlow conflation even for pause/resume in the same frame.
    private fun change(mode: Mode) {
        val run = current.value.run + if (this.mode == Mode.STOPPED && mode == Mode.STARTING) 1 else 0
        interrupt()
        voiceLog?.endInput()
        audio.value = null
        current.value = Phase(mode, run, if (mode == Mode.STARTING) ++nextInput else null)
    }

    fun start() {
        if (mode == Mode.STOPPED) {
            voiceLog?.clear()
            error.value = null
            change(Mode.STARTING)
        }
    }

    fun listening(input: Long) {
        if (current.value.input == input && mode == Mode.STARTING) {
            current.value = current.value.copy(mode = Mode.LISTENING)
        }
    }

    fun restartInput() {
        if (state.value.input != null) change(Mode.STARTING)
    }

    fun toggleMute() {
        when (mode) {
            Mode.LISTENING -> change(Mode.MUTED)
            Mode.MUTED -> change(Mode.STARTING)
            else -> Unit
        }
    }

    fun suspendForLock() {
        if (mode == Mode.STOPPED || mode == Mode.SUSPENDED) return
        wasMuted = mode == Mode.MUTED
        change(Mode.SUSPENDED)
    }

    fun unlock() {
        if (mode == Mode.SUSPENDED) change(if (wasMuted) Mode.MUTED else Mode.STARTING)
    }

    fun fail(message: String) {
        error.value = message
        stop()
    }

    fun stop() = change(Mode.STOPPED)
}
