package app.doomscrollers

import ai.moonshine.voice.TranscriptLine
import android.os.SystemClock
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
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
        if (session.state.value.input != input) return
        val turn = if (line.isComplete) session.voiceLog?.finalTurn(line.text) else null
        val service = app.gestures.value
        if (service == null || !current()) {
            turn?.outcome = "No action · service unavailable or listening paused"
            return
        }
        if (!gate.speaking) {
            session.interrupt()
            session.reaction.value = Pose.LISTENING
        }
        val generation = service.generation
        if (!gate.finish(generation, service.changedAt, captured, SystemClock.elapsedRealtime(), line.isComplete)) {
            turn?.outcome = "No action · window or timing check failed"
            if (line.isComplete) session.interrupt()
            return
        }
        val settings = app.preferences.settings.value?.getOrNull() ?: run {
            turn?.outcome = "No action · settings unavailable"
            return session.interrupt()
        }
        session.respond(app.scope) {
            session.reaction.value = Pose.THINKING
            val options = settings.commands
            val command = try {
                options.resolve(line.text, settings.jev) { text, choices, threshold ->
                    if (service.canAct()) jev.classify(settings, text, choices, threshold) else null
                }
            } catch (cancelled: CancellationException) {
                turn?.outcome = "No action · interrupted"
                throw cancelled
            }
            val latest = app.preferences.settings.value?.getOrNull()
            if (!current() || service.generation != generation ||
                latest?.commands != options || latest.jev != settings.jev ||
                SystemClock.elapsedRealtime() - captured > MAX_DECISION_MS) {
                turn?.outcome = "No action · context changed or decision expired"
                session.reaction.value = Pose.IDLE
                return@respond
            }
            val action = command?.let { options.gestureFor(it, service.holding) }
            when {
                action == null -> {
                    turn?.outcome = "No action · no accepted command"
                    session.reaction.value = Pose.CONFUSED
                }
                action == Action.MUTE -> {
                    session.toggleMute()
                    turn?.outcome = "${action.label} · completed"
                    return@respond
                }
                !service.canAct() -> {
                    turn?.outcome = "${action.label} · blocked"
                    session.reaction.value = Pose.SURPRISED
                }
                else -> {
                    session.reaction.value = action.pose()
                    turn?.outcome = "${action.label} · pending"
                    val success = suspendCancellableCoroutine { continuation ->
                        service.execute(action, options.gestures) { completed ->
                            turn?.outcome = if (completed) "${action.label} · completed"
                                else "${action.label} · rejected or cancelled"
                            continuation.resume(completed)
                        }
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
