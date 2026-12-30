package app.doomscrollers

import ai.moonshine.voice.JNI
import ai.moonshine.voice.TranscriberOption
import ai.moonshine.voice.TranscriptLine
import java.io.Closeable
import java.io.File

internal const val SAMPLE_RATE = 16_000

// One owner on the capture coroutine. Moonshine runs Silero before its streaming encoder.
internal class VoiceStream(
    folder: File,
    arch: Int = JNI.MOONSHINE_MODEL_ARCH_TINY_STREAMING,
    threshold: Float = 0.5f,
) : Closeable {
    private val model: Int
    private var stream = -1
    private var pending: TranscriptLine? = null
    private var quietSamples = 0
    private var multiple = false
    var debugUpdates: List<TranscriptLine> = emptyList()
        private set
    var speaking = false
        private set

    init {
        JNI.ensureLibraryLoaded()
        val tiny = arch == JNI.MOONSHINE_MODEL_ARCH_TINY_STREAMING
        model = JNI.moonshineLoadTranscriberFromFiles(folder.absolutePath, arch, arrayOf(
            TranscriberOption("vad_threshold", threshold.toString()),
            TranscriberOption("vad_window_duration", "0.32"),
            // Keep a little more of the onset on Tiny for short commands like "pause".
            TranscriberOption("vad_look_behind_sample_count", if (tiny) "4480" else "4096"),
            TranscriberOption("keyterm_boost", if (tiny) "2.5" else "2.0"),
            TranscriberOption("transcription_interval", "0.12"),
            TranscriberOption("decode_incomplete_lines", "false"),
            TranscriberOption("return_audio_data", "false"),
            // The decoder uses distinct tokens for sentence-initial capitalization.
            TranscriberOption("keyterms", Phrase.entries.flatMap {
                listOf(it.text, it.text.replaceFirstChar(Char::uppercase))
            }.distinct().joinToString(",")),
        ))
        check(model >= 0) { "Speech model unavailable" }
    }

    fun accept(audio: FloatArray): TranscriptLine? {
        if (stream < 0) {
            stream = JNI.moonshineCreateStream(model, 0)
            check(stream >= 0 && JNI.moonshineStartStream(model, stream) == 0)
        }
        check(JNI.moonshineAddAudioToStream(model, stream, audio, SAMPLE_RATE, 0) == 0)
        val result = checkNotNull(JNI.moonshineTranscribeStream(model, stream, 0))
        val line = result.lines.lastOrNull { it.isUpdated || it.isNew }
        if (BuildConfig.DEBUG) {
            debugUpdates = if (line == null) emptyList() else result.lines.filter { it.isUpdated || it.isNew }
        }
        if (line == null) {
            val final = pending ?: return null
            quietSamples += audio.size
            if (quietSamples < SAMPLE_RATE / 2) return null
            pending = null
            if (multiple) final.text = ""
            multiple = false
            return final
        }
        // A short pause can split a repeated or conflicting request into two
        // Silero segments. Wait for a quiet boundary before releasing either.
        if (pending != null) multiple = true
        pending = null
        speaking = !line.isComplete
        if (speaking) return line
        pending = line
        quietSamples = 0
        freeStream()
        return null
    }

    fun reset() {
        debugUpdates = emptyList()
        speaking = false
        pending = null
        multiple = false
        freeStream()
    }

    private fun freeStream() {
        if (stream >= 0) JNI.moonshineFreeStream(model, stream)
        stream = -1
    }

    override fun close() {
        reset()
        JNI.moonshineFreeTranscriber(model)
    }
}
