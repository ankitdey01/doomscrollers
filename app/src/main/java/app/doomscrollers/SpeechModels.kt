package app.doomscrollers

import ai.moonshine.voice.JNI
import android.os.storage.StorageManager
import java.io.File
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class SpeechModels(private val app: Doomscrollers) {
    val tiny = ModelDownload(app, "tiny", tinyFiles, JNI.MOONSHINE_MODEL_ARCH_TINY_STREAMING)
    val small = ModelDownload(app, "small", smallFiles, JNI.MOONSHINE_MODEL_ARCH_SMALL_STREAMING)

    suspend fun open(options: SpeechOptions): VoiceStream {
        if (options.small) {
            small.open(options.threshold)?.let { return it }
            app.save { chooseSmall(false) }
        }
        return tiny.open(options.threshold) ?: throw IOException("Tiny is not ready")
    }
}

internal class ModelDownload(
    private val app: Doomscrollers,
    private val name: String,
    private val parts: List<ModelFile>,
    private val architecture: Int,
) {
    private val dir = File(app.noBackupFilesDir, name)
    private val staging = File(app.noBackupFilesDir, "$name-partial")
    private val lock = Mutex()
    private val current = MutableStateFlow<ModelState>(ModelState.Checking)
    val state = current.asStateFlow()
    private var transfer: Job? = null

    private val inspection = app.scope.launch(Dispatchers.IO) {
        staging.deleteRecursively()
        val found = inspectModel(dir, parts)
        withContext(Dispatchers.Main) {
            current.value = found
            if (name == "tiny" && found == ModelState.Absent) download()
        }
    }

    suspend fun open(threshold: Float): VoiceStream? {
        inspection.join()
        return lock.withLock {
            if (state.value != ModelState.Installed) return@withLock null
            val stream = if (inspectModel(dir, parts) == ModelState.Installed) {
                currentCoroutineContext().ensureActive()
                try {
                    VoiceStream(dir, architecture, threshold)
                } catch (_: IllegalStateException) {
                    null
                }
            } else null
            if (stream == null) current.compareAndSet(ModelState.Installed, ModelState.Failed)
            stream
        }
    }

    fun download() {
        val previous = current.value
        if (previous != ModelState.Absent && previous != ModelState.Failed) return
        current.value = ModelState.Downloading(0)
        transfer = app.scope.launch {
            var installed = false
            try {
                withContext(Dispatchers.IO) {
                    install()
                    installed = true
                }
                current.value = ModelState.Installed
            } catch (_: CancellationException) {
                current.value = if (installed) ModelState.Installed else previous
            } catch (_: IOException) {
                current.value = ModelState.Failed
            }
        }
    }

    private suspend fun install() {
        val total = parts.sumOf { it.bytes }
        val storage = app.getSystemService(StorageManager::class.java)
        lock.withLock {
            if (!dir.deleteRecursively()) throw IOException("Can’t replace $name")
        }
        if (storage.getAllocatableBytes(storage.getUuidForPath(app.noBackupFilesDir)) < total) {
            throw IOException("Insufficient space")
        }
        var done = 0L
        installModel(staging, dir, parts) { part, file ->
            downloadPart(part, file) { bytes ->
                val percent = ((done + bytes) * 100 / total).toInt()
                current.update { if (it is ModelState.Downloading) ModelState.Downloading(percent) else it }
            }
            done += part.bytes
        }
    }

    private suspend fun downloadPart(part: ModelFile, file: File, progress: (Long) -> Unit) {
        val base = "https://download.moonshine.ai/model/$name-streaming-en/quantized_26_11_02/"
        val connection = URL(base + part.name).openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.useCaches = false
            connection.instanceFollowRedirects = false
            if (connection.responseCode != 200) throw IOException("Download unavailable")
            connection.inputStream.use { part.write(file, it, progress) }
        } finally {
            connection.disconnect()
        }
    }

    fun cancel() {
        if (current.value !is ModelState.Downloading) return
        current.value = ModelState.Canceling
        transfer?.cancel()
    }

    fun remove() {
        check(name == "small")
        if (current.value != ModelState.Installed) return
        current.value = ModelState.Checking
        app.scope.launch {
            try {
                app.preferences.chooseSmall(false)
                val deleted = withContext(Dispatchers.IO) { lock.withLock { dir.deleteRecursively() } }
                current.value = if (deleted) ModelState.Absent else ModelState.Failed
            } catch (_: IOException) {
                app.saveFailed.value = true
                current.value = ModelState.Installed
            }
        }
    }
}
