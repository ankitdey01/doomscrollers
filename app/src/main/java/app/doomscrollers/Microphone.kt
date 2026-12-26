package app.doomscrollers

import android.Manifest.permission.RECORD_AUDIO
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

internal fun Context.hasMic() = checkSelfPermission(RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

private val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()

internal fun AudioManager.speakerPlayback(): Boolean {
    if (!isMusicActive) return false
    // Older Android versions don't expose the media route.
    return Build.VERSION.SDK_INT < 33 || getAudioDevicesForAttributes(media).any {
        it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE
    }
}

internal suspend fun Context.record(
    options: SpeechOptions,
    consume: suspend (FloatArray, MicStatus, Long) -> Unit,
) {
    check(checkSelfPermission(RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    val mono = AudioFormat.CHANNEL_IN_MONO
    val pcm = AudioFormat.ENCODING_PCM_16BIT
    val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, mono, pcm)
    check(min > 0)
    fun open(source: Int) = AudioRecord(source, SAMPLE_RATE, mono, pcm, maxOf(min, SAMPLE_RATE * 2))
    val processing = MicProcessing(getSystemService(AudioManager::class.java))
    try {
        processing.configure()
        val communication = try {
            open(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
        } catch (_: RuntimeException) { null }
        val recorder = if (communication?.state == AudioRecord.STATE_INITIALIZED) communication else {
            communication?.release()
            open(MediaRecorder.AudioSource.VOICE_RECOGNITION)
        }
        try {
            check(recorder.state == AudioRecord.STATE_INITIALIZED)
            processing.attach(recorder.audioSessionId, options)
            val started = SystemClock.elapsedRealtime()
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            var status = MicStatus()
            var peak = 0
            var nextReport = 0L
            val shorts = ShortArray(1024)
            val samples = FloatArray(shorts.size)
            var offset = 0
            var frames = 0L
            val timestamp = AudioTimestamp()
            var waitingSince = SystemClock.elapsedRealtime()
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = recorder.read(shorts, offset, shorts.size - offset, AudioRecord.READ_NON_BLOCKING)
                check(count >= 0)
                offset += count
                if (offset < shorts.size) {
                    // Keep cancellation responsive even when the input device stops supplying data.
                    check(SystemClock.elapsedRealtime() - waitingSince < 2500)
                    delay(32)
                    continue
                }
                if (Build.VERSION.SDK_INT >= 29) check(recorder.activeRecordingConfiguration?.isClientSilenced != true)
                for (i in shorts.indices) {
                    samples[i] = shorts[i] / 32768f
                    peak = maxOf(peak, kotlin.math.abs(shorts[i].toInt()))
                }
                frames += shorts.size
                // Timestamp the consumed frames rather than the moment inference catches up.
                val end = if (recorder.getTimestamp(timestamp, AudioTimestamp.TIMEBASE_BOOTTIME) == AudioRecord.SUCCESS) {
                    timestamp.nanoTime / 1_000_000 + (frames - timestamp.framePosition) * 1000 / SAMPLE_RATE
                } else started + frames * 1000 / SAMPLE_RATE
                val now = SystemClock.elapsedRealtime()
                check(now - end <= MAX_DECISION_MS)
                if (now >= nextReport) {
                    status = processing.status(recorder, (20 * kotlin.math.log10(peak.coerceAtLeast(1) / 32768.0)).toInt())
                    peak = 0
                    nextReport = now + 500
                }
                consume(samples, status, minOf(now, end))
                offset = 0
                waitingSince = SystemClock.elapsedRealtime()
            }
        } finally {
            recorder.release()
        }
    } finally {
        processing.close()
    }
}
