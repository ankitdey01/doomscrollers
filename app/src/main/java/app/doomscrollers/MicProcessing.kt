package app.doomscrollers

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecord
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build

internal data class MicStatus(
    val echo: EffectState = EffectState.UNAVAILABLE,
    val noise: EffectState = EffectState.UNAVAILABLE,
    val gain: EffectState = EffectState.UNAVAILABLE,
    val communication: Boolean = false,
    val speaker: Boolean = false,
    val mediaVolume: Int = 0,
    val speakerPlayback: Boolean = false,
    val playbackSeconds: Long = 0,
    val speechPercent: Int = 0,
    val playbackPeak: Int = -96,
    val level: Int = -96,
)

// Per recording, in memory only. Keep the result visible after the player pauses.
internal class PlaybackReadings {
    var samples = 0L
        private set
    private var speech = 0L
    var peak = -96
        private set
    val speechPercent get() = (speech * 100 / samples.coerceAtLeast(1)).toInt()

    fun observe(playing: Boolean, speaking: Boolean, level: Int, count: Int) {
        if (!playing) return
        samples += count
        if (speaking) speech += count
        peak = maxOf(peak, level)
    }
}

internal fun useCommunication(idle: Boolean, external: Boolean) = idle && !external

private fun AudioManager.hasExternalOutput() = getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
    when (it.type) {
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_HEARING_AID, AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST -> true
        else -> false
    }
}

// Android routing belongs to this recording only. Never take over an existing call.
@Suppress("DEPRECATION")
internal class MicProcessing(private val audio: AudioManager) : AutoCloseable {
    private var requestedMode = false
    private var selectedSpeaker = false
    private var aec: AudioEffect? = null
    private var ns: AudioEffect? = null
    private var agc: AudioEffect? = null

    fun configure() {
        if (!useCommunication(audio.mode == AudioManager.MODE_NORMAL, audio.hasExternalOutput())) return
        try {
            audio.mode = AudioManager.MODE_IN_COMMUNICATION
            requestedMode = true
            if (Build.VERSION.SDK_INT >= 31) {
                val speaker = audio.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                } ?: return
                selectedSpeaker = audio.setCommunicationDevice(speaker)
            } else if (!audio.isSpeakerphoneOn) {
                audio.isSpeakerphoneOn = true
                selectedSpeaker = true
            }
        } catch (_: RuntimeException) {
            // Some devices reject communication routing. Keep microphone capture available.
            restoreRoute()
        }
    }

    fun attach(session: Int, options: SpeechOptions) {
        aec = effect(true) { AcousticEchoCanceler.create(session) }
        ns = effect(true) { NoiseSuppressor.create(session) }
        if (options.disableGain) agc = effect(false) { AutomaticGainControl.create(session) }
    }

    private fun effect(enable: Boolean, create: () -> AudioEffect?): AudioEffect? {
        val effect = try { create() } catch (_: RuntimeException) { null } ?: return null
        if (runCatching { effect.setEnabled(enable) }.getOrNull() == AudioEffect.SUCCESS) return effect
        runCatching { effect.release() }
        return null
    }

    fun status(recorder: AudioRecord, level: Int): MicStatus {
        if (requestedMode && audio.hasExternalOutput()) restoreRoute()
        val active = if (Build.VERSION.SDK_INT >= 29) recorder.activeRecordingConfiguration?.effects else null
        fun state(type: java.util.UUID, handle: AudioEffect?): EffectState = when {
            active?.any { it.type == type } == true -> EffectState.ON
            handle == null -> if (type == AudioEffect.EFFECT_TYPE_AEC) EffectState.UNAVAILABLE else EffectState.UNKNOWN
            active == null && runCatching { handle.enabled }.getOrDefault(false) -> EffectState.ON
            else -> EffectState.OFF
        }
        return MicStatus(
            state(AudioEffect.EFFECT_TYPE_AEC, aec), state(AudioEffect.EFFECT_TYPE_NS, ns),
            state(AudioEffect.EFFECT_TYPE_AGC, agc),
            audio.mode == AudioManager.MODE_IN_COMMUNICATION,
            if (Build.VERSION.SDK_INT >= 31) audio.communicationDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            else audio.isSpeakerphoneOn,
            mediaVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC),
            speakerPlayback = audio.speakerPlayback(),
            level = level,
        )
    }

    private fun restoreRoute() {
        if (selectedSpeaker) runCatching {
            if (Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice()
            else audio.isSpeakerphoneOn = false
        }
        if (requestedMode) runCatching { audio.mode = AudioManager.MODE_NORMAL }
        selectedSpeaker = false
        requestedMode = false
    }

    override fun close() {
        for (handle in listOf(aec, ns, agc)) runCatching { handle?.release() }
        restoreRoute()
    }
}
