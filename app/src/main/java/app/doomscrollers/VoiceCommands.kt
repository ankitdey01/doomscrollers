package app.doomscrollers

import ai.moonshine.voice.TranscriptLine
import android.os.SystemClock
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine

internal class VoiceCommands(
    private val app: Doomscrollers,
    private val input: Long,
    private val jev: Jev = app.jev,
) {
    private val gate = UtteranceGate()
    private val session = app.session

    // Called on Main. Incomplete lines drive the pose only, never the classifier.
    fun receive(line: TranscriptLine, captured: Long) {
        val service = app.gestures.value ?: return
        if (!current()) return
        if (!gate.speaking) {
            session.interrupt()
            session.reaction.value = Pose.LISTENING
        }
        val generation = service.generation
        if (!gate.finish(generation, service.changedAt, captured, SystemClock.elapsedRealtime(), line.isComplete)) {
            if (line.isComplete) session.interrupt()
            return
        }
        val settings = app.preferences.settings.value?.getOrNull() ?: return session.interrupt()
        session.respond(app.scope) {
            session.reaction.value = Pose.THINKING
            val options = settings.commands
            val command = options.resolve(line.text, settings.jev) { text, choices, threshold ->
                if (service.canAct()) jev.classify(settings, text, choices, threshold) else null
            }
            val latest = app.preferences.settings.value?.getOrNull()
            if (!current() || service.generation != generation ||
                latest?.commands != options || latest.jev != settings.jev ||
                SystemClock.elapsedRealtime() - captured > MAX_DECISION_MS) {
                session.reaction.value = Pose.IDLE
                return@respond
            }
            val action = command?.let { options.gestureFor(it, service.holding) }
            when {
                action == null -> session.reaction.value = Pose.CONFUSED
                action == Action.MUTE -> {
                    session.toggleMute()
                    return@respond
                }
                !service.canAct() -> session.reaction.value = Pose.SURPRISED
                else -> {
                    session.reaction.value = action.pose()
                    val success = suspendCancellableCoroutine { continuation ->
                        service.execute(action, options.gestures) { continuation.resume(it) }
                    }
                    if (!success) session.reaction.value = Pose.SURPRISED
                }
            }
            delay(650)
            session.reaction.value = Pose.IDLE
        }
    }

    private fun current() = session.state.value.input == input && session.mode == Mode.LISTENING && app.unlocked()
}

private fun Action.pose() = when (this) {
    Action.LEFT -> Pose.LEFT
    Action.RIGHT -> Pose.RIGHT
    Action.UP -> Pose.UP
    Action.DOWN -> Pose.DOWN
    Action.HOLD -> Pose.HELD
    Action.MUTE -> Pose.SLEEPING
    else -> Pose.HAPPY
}
