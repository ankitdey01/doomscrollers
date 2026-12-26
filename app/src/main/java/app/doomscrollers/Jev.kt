package app.doomscrollers

import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

internal class KeyRejected : IOException()

internal class Jev(
    private val key: JevKey = JevKey(),
    private val exchange: suspend (String, String?) -> String = ::request,
) {
    val editing = MutableStateFlow(false)
    val editError = MutableStateFlow<String?>(null)
    private val edits = Mutex()
    // Close the gap between a disable tap and the next DataStore emission.
    private var blocked = false

    suspend fun share(store: AppPreferences, enable: Boolean) {
        if (!enable) blocked = true
        edits.withLock {
            store.enableJev(enable)
            if (enable) blocked = false
        }
    }

    suspend fun save(store: AppPreferences, token: String) = edits.withLock {
        val encrypted = withContext(Dispatchers.IO) { key.seal(token.trim()) }
        store.storeJevKey(encrypted)
    }

    suspend fun remove(store: AppPreferences) {
        blocked = true
        edits.withLock {
            store.storeJevKey(null)
            withContext(Dispatchers.IO) { key.delete() }
        }
    }

    suspend fun test(sealed: String): String = try {
        withTimeoutOrNull(5_000) {
            val token = withContext(Dispatchers.IO) { key.open(sealed) }
            val models = JSONObject(exchange(token, null)).getJSONArray("models")
            val listed = (0 until models.length()).map { models.getJSONObject(it).getString("name") }
            check(listed.isNotEmpty())
            if (JEV_MODEL in listed) "Key accepted"
            else "Key accepted. $JEV_MODEL wasn’t listed, so model access is unconfirmed."
        } ?: "Test timed out. Try again."
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: KeyRejected) {
        "Key rejected. Remove it and add a valid key."
    } catch (_: Exception) {
        "Couldn’t verify the key. Check your connection and try again."
    }

    suspend fun classify(settings: Settings, text: String, allowed: Set<Action>, threshold: Double): Action? {
        if (blocked || !settings.jev.enabled) return null
        val sealed = settings.jev.sealedKey ?: return null
        val token = withContext(Dispatchers.IO) { key.open(sealed) }
        if (blocked) return null
        val body = jevRequest(text, allowed, settings.commands)
        return jevAnswer(exchange(token, body), allowed, threshold)
    }
}

private suspend fun request(token: String, body: String?): String = withContext(Dispatchers.IO) {
    val path = if (body == null) "models" else "systemone"
    val connection = URL("https://api.typesafe.ai/v1/$path").openConnection() as HttpsURLConnection
    suspendCancellableCoroutine { pending ->
        pending.invokeOnCancellation {
            Dispatchers.IO.dispatch(EmptyCoroutineContext) { connection.disconnect() }
        }
        try {
            connection.apply {
                instanceFollowRedirects = false
                useCaches = false
                connectTimeout = 1200
                readTimeout = 1800
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/json")
                if (body != null) {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    val data = body.toByteArray()
                    setFixedLengthStreamingMode(data.size)
                    ensureActive()
                    outputStream.use {
                        ensureActive()
                        it.write(data)
                    }
                }
            }
            ensureActive()
            when (connection.responseCode) {
                401, 403 -> throw KeyRejected()
                200 -> Unit
                else -> throw IOException()
            }
            val data = ByteArray(16 * 1024)
            var size = 0
            connection.inputStream.use { input ->
                while (true) {
                    ensureActive()
                    if (size == data.size) throw IOException()
                    val count = input.read(data, size, data.size - size)
                    if (count < 0) break
                    size += count
                }
            }
            pending.resumeWith(Result.success(data.decodeToString(0, size, throwOnInvalidSequence = true)))
        } catch (error: Exception) {
            pending.resumeWith(Result.failure(error))
        } finally {
            connection.disconnect()
        }
    }
}
