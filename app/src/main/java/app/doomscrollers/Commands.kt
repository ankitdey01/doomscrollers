package app.doomscrollers

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

internal enum class Phrase(val text: String, val default: Action) {
    UP("up", Action.UP),
    DOWN("down", Action.DOWN),
    LEFT("left", Action.LEFT),
    RIGHT("right", Action.RIGHT),
    NEXT("next", Action.UP),
    SWIPE("swipe", Action.LEFT),
    SKIP("skip", Action.UP),
    PREVIOUS("previous", Action.DOWN),
    BACK("back", Action.DOWN),
    TAP("tap", Action.TAP),
    PAUSE("pause", Action.TAP),
    RESUME("resume", Action.TAP),
    PLAY("play", Action.TAP),
    DOUBLE_TAP("double tap", Action.DOUBLE_TAP),
    LIKE("like", Action.DOUBLE_TAP),
    TWO_X("2x", Action.HOLD),
    DOUBLE("double", Action.HOLD),
    ONE_X("1x", Action.RELEASE),
    NORMAL("normal", Action.RELEASE),
    MUTE("mute", Action.MUTE),
    HOLD("hold", Action.HOLD),
    SPEED("speed", Action.TOGGLE_SPEED),
    FAST("fast", Action.HOLD),
    FASTER("faster", Action.HOLD),
    SLOW("slow", Action.RELEASE),
    SLOWER("slower", Action.RELEASE);

    fun permits(action: Action) = action != Action.DOUBLE_TAP || default == Action.DOUBLE_TAP
}

internal data class CommandOptions(
    val disabled: Set<Action> = emptySet(),
    val mapping: Map<Phrase, Action> = emptyMap(),
    val gestures: GestureOptions = GestureOptions(),
    val wake: Boolean = false,
) {
    fun actionFor(phrase: Phrase) = mapping[phrase] ?: phrase.default

    // Resolve at dispatch so an expired or interrupted hold never leaves a stale toggle.
    fun gestureFor(action: Action, holding: Boolean): Action? {
        if (action in disabled) return null
        if (action != Action.TOGGLE_SPEED) return action
        val gesture = if (holding) Action.RELEASE else Action.HOLD
        return gesture.takeUnless { it in disabled }
    }

    suspend fun resolve(
        raw: String,
        jev: JevOptions,
        classify: suspend (String, Set<Action>, Double) -> Action?,
    ): Action? {
        val request = if (wake) {
            val prefix = buddy.find(raw) ?: return null
            raw.substring(prefix.range.last + 1)
        } else raw
        val local = local(request)
        if (local != LocalMatch.Unmatched) return local.action
        if (!jev.enabled || jev.sealedKey == null) return null
        val choices = candidates(normalize(request))
        if (choices.isEmpty()) return null
        return try {
            withTimeoutOrNull(MAX_DECISION_MS) {
                classify(request, choices, jev.confidence.coerceIn(80, 99) / 100.0)?.takeIf { it in choices }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private fun candidates(text: String): Set<Action> {
        if (!candidate.matches(text) || !cue.containsMatchIn(text)) return emptySet()
        val named = commands.find(text)?.value?.removePrefix("swipe ")?.removeSuffix(" speed")
        val phrase = when {
            tapTwice.matches(text) -> Phrase.DOUBLE_TAP
            else -> Phrase.entries.find { it.text == named }
        }
        val phrases = if (phrase == null) Phrase.entries else listOf(phrase)
        return phrases.mapNotNullTo(mutableSetOf()) {
            val action = actionFor(it)
            when {
                action in disabled || !it.permits(action) -> null
                action == Action.DOUBLE_TAP && !explicitLike.matches(text) && !tapTwice.matches(text) -> null
                else -> action
            }
        }
    }

    fun local(raw: String): LocalMatch {
        if (raw.length > 180 || raw.any { it == '\n' || it == '\r' }) return LocalMatch.Reject
        val text = normalize(raw)
        if (text.isEmpty() || negated.containsMatchIn(text)) return LocalMatch.Reject
        val phrase = Phrase.entries.find { it.text == text }
        if (phrase == null) {
            // Count whole phrases, longest first so “double tap” never counts twice.
            return if (commands.findAll(text).take(2).count() > 1) LocalMatch.Reject else LocalMatch.Unmatched
        }
        val action = actionFor(phrase)
        if (action in disabled || !phrase.permits(action)) return LocalMatch.Reject
        return LocalMatch.Match(action)
    }
}

internal sealed class LocalMatch(val action: Action? = null) {
    data object Reject : LocalMatch()
    data object Unmatched : LocalMatch()
    class Match(action: Action) : LocalMatch(action)
}

private val buddy = Regex("^ *buddy[,.!?:]* +", RegexOption.IGNORE_CASE)
private const val REQUEST = "(?:(?:can|could|will|would) you |please |kindly )*"
private val candidate = Regex(REQUEST + "(?:show|take|go|move|bring|skip|scroll|swipe|slide|flick|tap|double|like|play|pause|resume|hold|release|mute|silence|speed|slow|next|previous|turn) [a-z0-9 ,'\\-]+")
private val cue = Regex("\\b(tap|like|up|down|left|right|play|pause|resume|next|previous|back|skip|scroll|swipe|move on|hold|mute|microphone|mic|speed|release|faster|slower)\\b")
private val explicitLike = Regex(REQUEST + "like (?:it|this|that|(?:this|that|the) (?:post|reel|video|clip))(?: please)?")
private val tapTwice = Regex(REQUEST + "(?:double tap|tap twice)(?: (?:it|this|the screen))?(?: please)?")
private val spaces = Regex("\\s+")
private val negated = Regex("\\b(no|not|don'?t|never|cannot|can'?t|won'?t|without|stop|cancel|shouldn'?t|wouldn'?t|should not)\\b")
// A directional swipe or an explicit speed is one request for Jev, never two local commands.
private val commands = Regex(Phrase.entries.sortedByDescending { it.text.length }
    .joinToString("|", "\\b(?:swipe (?:up|down|left|right)|(?:double|normal) speed|", ")\\b") { Regex.escape(it.text) })

internal fun normalize(raw: String): String {
    val value = raw.lowercase().trim().trimEnd('.', ',', '!', '?', '…').trimEnd()
        .replace('’', '\'').replace('×', 'x').replace("double-tap", "double tap").replace(spaces, " ")
    return when (value) {
        "2 x", "two x" -> "2x"
        "1 x", "one x" -> "1x"
        else -> value
    }
}

internal const val MAX_DECISION_MS = 2500L

// One gate per recorder. Keep the window observed at speech onset through finalization.
internal class UtteranceGate {
    private var window: Long? = null
    private var began = 0L
    private var lastFinal = -1L
    val speaking get() = window != null

    fun finish(generation: Long, changedAt: Long, captured: Long, now: Long, complete: Boolean): Boolean {
        if (window == null) {
            window = generation
            began = captured
        }
        if (!complete) return false
        val accepted = window == generation && began - changedAt >= 350 &&
            captured > lastFinal && now - captured in 0..MAX_DECISION_MS && captured - began in 0..8000
        window = null
        lastFinal = maxOf(lastFinal, captured)
        return accepted
    }
}
