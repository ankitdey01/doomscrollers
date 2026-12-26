package app.doomscrollers

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

// Moonshine v0.1.6 English streaming weights, quantized_26_11_02.
internal data class ModelFile(val name: String, val bytes: Long, val sha256: String) {
    suspend fun write(file: File, source: InputStream, progress: (Long) -> Unit) {
        var count = 0L
        file.outputStream().use { output ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val length = source.read(buf)
                if (length == -1) break
                count += length
                if (count > bytes) throw IOException("Model file too large")
                output.write(buf, 0, length)
                progress(count)
            }
        }
        if (!matches(file)) throw IOException("Model verification failed")
    }

    fun matches(file: File): Boolean {
        if (!file.isFile || file.length() != bytes) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val length = input.read(buf)
                if (length == -1) break
                digest.update(buf, 0, length)
            }
        }
        return digest.digest().toHexString() == sha256
    }
}

internal val tinyFiles = listOf(
    ModelFile("adapter.ort", 1319616L, "c5f9f7cc98c27a965d8e200816f7e5c07b892712bb30cf07444bbde4ffd38199"),
    ModelFile("cross_kv.ort", 1287504L, "5f68900da4ea20f40fbe67bbec36399f0d47faedbd7198b29abd9dc5f472ef9f"),
    ModelFile("decoder_kv.ort", 32748720L, "6564f2c9a19de44195a53e336e07d05108f14babab57105d623bb68b79572d75"),
    ModelFile("encoder.ort", 7675392L, "617e403b2aae48f2474e0b148bf835deb9510bc8692efeabfe27203959a3256e"),
    ModelFile("frontend.model.ort", 23392L, "5662679f0e5758646d8eade3bc4b5d9ebda875feb6e696c0cc5f1a08fea2219e"),
    ModelFile("frontend.weights.ort", 2093416L, "55c91d7efab9f7506d7d753131cba72145ff016be3447319fe414a31e13f25b4"),
    ModelFile("streaming_config.json", 509L, "74fe5ddebd63b17caf59e8a3b18c17547ff7bce1642050edbb1c3962674f8950"),
    ModelFile("tokenizer.bin", 249974L, "6884b35fd6377d4c4d32336a0bc152f36b64d1e45b6503683cdc238250a8472d"),
)

internal val smallFiles = listOf(
    ModelFile("adapter.ort", 2870320L, "100d4806a3ba19b739fa9ae5c952e4d5267983090eea4a085e08d3e0bfd6875b"),
    ModelFile("cross_kv.ort", 5356496L, "aa0ed033b7065ef744c36dce00228c708b43f2f2410e8ec782a960105c8595f7"),
    ModelFile("decoder_kv.ort", 82043616L, "e4fae3869851b861177b5e1619c77ec9262365b2747ec322298d11753e88b38d"),
    ModelFile("encoder.ort", 44148536L, "f61486dc7b017cee99196366dcc977a173f45f2f387b0b7977695d0f0565d234"),
    ModelFile("frontend.model.ort", 26992L, "4a8d5ef7e99a5e3011dbf09ffac4176056587f2aec20f885d606b9f55fbed408"),
    ModelFile("frontend.weights.ort", 7769416L, "5379f3dfebe849c6cbacf84f0aa7441956f9572efe1720d44aa267e7dff93056"),
    ModelFile("streaming_config.json", 512L, "26f02b6afb22d60871a5efd85c3d38e569cc0ddb6c5eb6e93d3260152ae8a47a"),
    ModelFile("tokenizer.bin", 249974L, "6884b35fd6377d4c4d32336a0bc152f36b64d1e45b6503683cdc238250a8472d"),
)

internal sealed interface ModelState {
    data object Checking : ModelState
    data object Absent : ModelState
    data object Installed : ModelState
    data class Downloading(val percent: Int) : ModelState
    data object Canceling : ModelState
    data object Failed : ModelState
}

// Claim the one automatic attempt before going online. A canceled, failed or
// interrupted download must wait for an explicit retry, even across restarts.
internal fun inspectModel(dir: File, parts: List<ModelFile>): ModelState = try {
    when {
        dir.isDirectory -> if (parts.all { it.matches(File(dir, it.name)) }) {
            ModelState.Installed
        } else ModelState.Failed
        dir.exists() -> ModelState.Failed
        dir.name == "tiny" && !File(dir.parentFile, "tiny-requested").createNewFile() -> ModelState.Failed
        else -> ModelState.Absent
    }
} catch (_: IOException) {
    ModelState.Failed
}

internal suspend fun installModel(
    staging: File,
    ready: File,
    parts: List<ModelFile>,
    download: suspend (ModelFile, File) -> Unit,
) {
    staging.deleteRecursively()
    if (!staging.mkdirs()) throw IOException("Storage unavailable")
    try {
        for (part in parts) {
            currentCoroutineContext().ensureActive()
            download(part, File(staging, part.name))
        }
        currentCoroutineContext().ensureActive()
        Files.move(staging.toPath(), ready.toPath(), ATOMIC_MOVE)
    } finally {
        staging.deleteRecursively()
    }
}
