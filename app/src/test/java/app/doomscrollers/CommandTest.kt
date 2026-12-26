package app.doomscrollers

import org.junit.Assert.*
import org.junit.Test

class CommandTest {
    private val defaults = CommandOptions()

    @Test
    fun allPhrasesMapToOnePhysicalAction() {
        val expected = mapOf(
            Action.UP to listOf("up", "next", "skip"),
            Action.DOWN to listOf("down", "previous", "back"),
            Action.LEFT to listOf("left", "swipe"),
            Action.RIGHT to listOf("right"),
            Action.TAP to listOf("tap", "pause", "resume", "play"),
            Action.DOUBLE_TAP to listOf("double tap", "like"),
            Action.HOLD to listOf("2x", "hold", "double", "fast", "faster"),
            Action.RELEASE to listOf("1x", "normal", "slow", "slower"),
            Action.TOGGLE_SPEED to listOf("speed"),
            Action.MUTE to listOf("mute"),
        )
        assertEquals(expected.values.flatten().toSet(), Phrase.entries.map { it.text }.toSet())
        for ((action, phrases) in expected) for (phrase in phrases) {
            assertEquals(phrase, action, defaults.local("  ${phrase.uppercase()}!  ").action)
        }
    }

    @Test
    fun punctuationWhitespaceAndSpelledOutSpeeds() {
        assertEquals(Action.DOUBLE_TAP, defaults.local("Double-tap.").action)
        assertEquals(Action.DOUBLE_TAP, defaults.local("Double   tap…").action)
        for (spoken in listOf("2 X", "Two x.", "2×")) assertEquals(Action.HOLD, defaults.local(spoken).action)
        for (spoken in listOf("1X", "one x", "1 ×")) assertEquals(Action.RELEASE, defaults.local(spoken).action)
    }

    @Test
    fun speedUsesTheCurrentHoldAndRespectsDisabledActions() {
        val toggle = requireNotNull(defaults.local("speed").action)
        assertEquals(Action.HOLD, defaults.gestureFor(toggle, holding = false))
        assertEquals(Action.RELEASE, defaults.gestureFor(toggle, holding = true))
        assertNull(defaults.copy(disabled = setOf(Action.HOLD)).gestureFor(toggle, holding = false))
        assertNull(defaults.copy(disabled = setOf(Action.RELEASE)).gestureFor(toggle, holding = true))
        assertEquals(Action.RELEASE, defaults.copy(disabled = setOf(Action.HOLD)).gestureFor(toggle, holding = true))
        assertEquals(Action.HOLD, defaults.gestureFor(Action.HOLD, holding = true))
        assertEquals(Action.RELEASE, defaults.gestureFor(Action.RELEASE, holding = false))
    }

    @Test
    fun localCommandsRequireOneCompletePhrase() {
        for (text in listOf("next reel", "skip this", "go back", "double speed", "normal speed", "mute mic",
            "tap twice", "double tap tap", "swipe right", "please play", "hold on", "don't skip")) {
            assertNull(text, defaults.local(text).action)
        }
    }

    @Test
    fun unsafeOrRepeatedInputIsNeverAnActionOrCloudCandidate() {
        for (spoken in listOf("", " ", "SKIP SKIP", "skip next", "don't go back", "Do NOT pause", "don’t like",
            "never play", "no next", "next, next", "Go back and next", "up down", "next or previous",
            "play; pause", "double tap and like", "play\nnext", "a".repeat(230))) {
            assertEquals(spoken, LocalMatch.Reject, defaults.local(spoken))
        }
        for (spoken in listOf("I like chocolate", "upright", "the next appointment", "tap here", "2", "go")) {
            assertNull(defaults.local(spoken).action)
        }
        assertEquals(LocalMatch.Unmatched, defaults.local("Could you show me the next reel?"))
    }

    @Test
    fun disabledAndSensitiveActionsCannotBeForcedWithAMapping() {
        val changed = defaults.copy(mapping = mapOf(Phrase.NEXT to Action.LEFT, Phrase.PLAY to Action.DOUBLE_TAP))
        assertEquals(Action.LEFT, changed.local("next").action)
        assertEquals(LocalMatch.Reject, changed.local("play"))
        assertEquals(LocalMatch.Reject, changed.copy(disabled = setOf(Action.LEFT)).local("next"))
        for (action in Action.entries) {
            val off = defaults.copy(disabled = setOf(action))
            Phrase.entries.filter { it.default == action }.forEach {
                assertEquals(LocalMatch.Reject, off.local(it.text))
            }
        }
    }

    @Test
    fun onlyFreshFinalsFromOneWindowCanRunOnce() {
        val guard = UtteranceGate()
        assertFalse(guard.finish(1, 0, 500, 500, false))
        assertTrue(guard.finish(1, 0, 1000, 1020, true))
        assertFalse(guard.finish(1, 0, 1000, 1050, true))
        assertFalse(guard.finish(1, 0, 1001, 4000, true))
        assertFalse(guard.finish(2, 3000, 3150, 3250, true))
        assertFalse(guard.finish(3, 4800, 5320, 5350, false))
        assertFalse(guard.finish(4, 5400, 6600, 6650, true))
        assertTrue(guard.finish(4, 5400, 7500, 7540, true))
    }
}
