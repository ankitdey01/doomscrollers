package app.doomscrollers

import org.junit.Assert.assertEquals
import org.junit.Test

class SessionTest {
    @Test
    fun lateCaptureCannotResumeANewAttempt() {
        val session = Session()
        session.start()
        val first = session.state.value
        session.listening(first.input!!)
        session.toggleMute()
        session.toggleMute()
        val resumed = session.state.value
        session.listening(first.input)
        assertEquals(Mode.STARTING, session.mode)
        session.listening(resumed.input!!)
        assertEquals(Mode.LISTENING, session.mode)
        session.stop()
        session.start()
        session.listening(resumed.input)
        assertEquals(Mode.STARTING, session.mode)
        assertEquals(first.run + 1, session.state.value.run)
    }

    @Test
    fun suspendResumesOnlyAnActiveUnmutedSession() {
        val session = Session()
        for (before in Mode.entries.filterNot { it == Mode.SUSPENDED }) {
            session.stop()
            if (before != Mode.STOPPED) session.start()
            if (before == Mode.LISTENING || before == Mode.MUTED) session.listening(session.state.value.input ?: -1)
            if (before == Mode.MUTED) session.toggleMute()
            session.suspendForLock()
            session.suspendForLock()
            session.listening(session.state.value.input ?: -1)
            session.toggleMute()
            assertEquals(if (before == Mode.STOPPED) Mode.STOPPED else Mode.SUSPENDED, session.mode)
            session.unlock()
            assertEquals(if (before == Mode.LISTENING) Mode.STARTING else before, session.mode)
            session.suspendForLock()
            session.stop()
            session.unlock()
            assertEquals(Mode.STOPPED, session.mode)
        }
    }

    @Test
    fun muteRequiresAnActiveSessionAndResumeWaitsForCapture() {
        val session = Session()
        session.toggleMute()
        assertEquals(Mode.STOPPED, session.mode)
        session.start()
        session.listening(session.state.value.input ?: -1)
        session.reaction.value = Pose.THINKING
        session.toggleMute()
        assertEquals(Mode.MUTED, session.mode)
        assertEquals(Pose.IDLE, session.reaction.value)
        session.toggleMute()
        assertEquals(Mode.STARTING, session.mode)
        session.stop()
        session.listening(session.state.value.input ?: -1)
        assertEquals(Mode.STOPPED, session.mode)
    }
}
