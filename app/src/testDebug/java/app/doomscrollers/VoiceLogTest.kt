package app.doomscrollers

import org.junit.Assert.*
import org.junit.Test

class VoiceLogTest {
    private val session = Session()
    private val log = checkNotNull(session.voiceLog)

    @Test
    fun preservesRawTextBeforeFilteringAndDoesNotCountEmptyOnsets() {
        log.observe("", complete = false, selected = true)
        log.observe("Background", complete = true, selected = false)
        log.observe("NEXT!", complete = true, selected = true)
        log.observe("Back.", complete = true, selected = true)
        assertNull(log.finalTurn(""))
        assertEquals(listOf("Background", "NEXT!", "Back."), log.turns.map { it.text })
        assertTrue(log.turns.all { it.outcome.startsWith("No action") })
    }

    @Test
    fun repeatedTextAndLateResultsKeepSeparateOutcomes() {
        fun next(): VoiceLog.Turn {
            log.observe("next", complete = true, selected = true)
            return checkNotNull(log.finalTurn("next"))
        }
        val first = next()
        val second = next()
        second.outcome = "Blocked"
        first.outcome = "Completed"
        assertEquals(listOf("Completed", "Blocked"), log.turns.map { it.outcome })
        log.clear()
        val third = next()
        first.outcome = "Late callback"
        assertEquals(listOf(third), log.turns.toList())
    }

    @Test
    fun muteRestartAndStopKeepHistoryUntilTheNextRun() {
        session.start()
        session.listening(checkNotNull(session.state.value.input))
        log.observe("next", complete = true, selected = true)
        session.toggleMute()
        assertTrue(log.turns.single().outcome.startsWith("No action"))
        session.toggleMute()
        session.restartInput()
        session.stop()
        assertEquals("next", log.turns.single().text)
        session.start()
        assertTrue(log.turns.isEmpty())
    }
}
