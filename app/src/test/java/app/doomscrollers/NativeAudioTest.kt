package app.doomscrollers

import org.junit.Assert.*
import org.junit.Test

class NativeAudioTest {
    @Test fun modeIsNotClaimedForCallsOrHeadphones() {
        assertTrue(useCommunication(idle = true, external = false))
        assertFalse(useCommunication(idle = false, external = false))
        assertFalse(useCommunication(idle = true, external = true))
    }

    @Test fun muteStopAndRestartClearLiveReadings() {
        val session = Session()
        session.start()
        session.listening(session.state.value.input!!)
        session.audio.value = MicStatus()
        session.toggleMute()
        assertNull(session.audio.value)
        session.toggleMute()
        assertNull(session.audio.value)
        session.audio.value = MicStatus()
        session.restartInput()
        assertNull(session.audio.value)
        session.audio.value = MicStatus()
        session.stop()
        assertNull(session.audio.value)
    }

    @Test fun onlySpeakerPlaybackCountsTowardTheLeakageCheck() {
        val readings = PlaybackReadings()
        readings.observe(false, true, -3, 1024)
        assertEquals(0L, readings.samples)
        readings.observe(true, false, -42, 1024)
        readings.observe(true, true, -30, 1024)
        readings.observe(false, true, -1, 1024)
        assertEquals(2048L, readings.samples)
        assertEquals(-30, readings.peak)
        assertEquals(50, readings.speechPercent)
    }
}
