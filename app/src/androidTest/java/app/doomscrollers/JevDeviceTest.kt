package app.doomscrollers

import androidx.datastore.preferences.core.edit
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class JevDeviceTest {
    private val input = "Could you show me the next reel?"
    private val allowed = setOf(Action.UP)
    private val response = """
        {"model":"jev-1.16.0","usage":{"input_tokens":160,"output_tokens":0},"answers":{
          "intent":{"type":"noul","noul":0.98},
          "action":{"type":"choice","choice":"UP","confidence":0.97,"probabilities":{"SKIP":0.04,"UP":0.96}}
        }}""".trimIndent()

    @Test
    fun checkExactRequestAndRejectInvalidAnswers() {
        val json = JSONObject(jevRequest(input, allowed, CommandOptions()))
        assertEquals("jev-1.16.0", json.getString("model"))
        val state = json.getJSONObject("state")
        assertEquals(1, state.length())
        assertTrue(json.getJSONObject("questions").getJSONObject("intent").getString("instructions").contains("next reel"))
        assertEquals(input, state.getString("transcript"))
        val questions = json.getJSONObject("questions")
        assertEquals("noul", questions.getJSONObject("intent").getString("type"))
        val criteria = questions.getJSONObject("action").getJSONObject("criteria")
        assertEquals(setOf("SKIP", "UP"), criteria.keys().asSequence().toSet())
        assertEquals(Action.UP, jevAnswer(response, allowed, .9))
        assertNull(jevAnswer(response, allowed, .99))
        assertNull(jevAnswer(response, setOf(Action.TAP), .9))
        val invalid = listOf(
            response.replace("UP", "DOUBLE_TAP"),
            response.replace("0.98", "0.02"),
            response.replace("0.97", "0.5"),
            response.replace("0.96", "1.7"),
            response.replace("0.97", "\"0.97\""),
            response.replace("0.97", "0.01,\"confidence\":0.99"),
            response.replace("0.97", "0.97,\"coordinates\":{}"),
            response.replace("0.04", "0.9"),
            response.replace("0.98", "NaN"),
            response.replace("jev-1.16.0", "other"),
            response.replace("\"choice\":\"UP\"", "\"choice\":\"SKIP\""),
            response.replace("\"choice\":\"UP\"", "\"choice\":\"run command\""),
            response + "{}",
            "[]", "not-json", "{}", "",
        )
        invalid.forEachIndexed { index, raw ->
            assertNull("Rejected response $index", runCatching { jevAnswer(raw, allowed, .9) }.getOrNull())
        }
    }

    @Test
    fun keystoreAndFakeTransport() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.app
        val store = app.preferences
        val states = store.settings.filterNotNull()
        assumeTrue(states.first().getOrThrow().jev.sealedKey == null)
        val token = UUID.randomUUID().toString()
        val vault = JevKey("test-${UUID.randomUUID()}")
        var calls = 0
        val client = Jev(vault) { bearer, request ->
            assertTrue(token == bearer)
            calls++
            if (request == null) """{"models":[{"name":"jev-1.16.0"}]}""" else response
        }
        try {
            client.save(store, token)
            val saved = states.first { it.getOrThrow().jev.sealedKey != null }.getOrThrow()
            val ciphertext = checkNotNull(saved.jev.sealedKey)
            assertFalse(saved.jev.enabled)
            assertFalse(ciphertext.contains(token))
            assertTrue(token == vault.open(ciphertext))
            assertNotEquals(ciphertext, vault.seal(token))
            assertTrue(runCatching { vault.open(ciphertext.dropLast(5) + "AAAAA") }.isFailure)
            assertNull(client.classify(saved, input, allowed, .9))
            assertEquals(0, calls)
            assertEquals("Key accepted", client.test(ciphertext))
            val aliasOnly = Jev(vault) { _, _ -> """{"models":[{"name":"jev-latest"}]}""" }
            assertTrue(aliasOnly.test(ciphertext).contains("unconfirmed"))
            client.share(store, true)
            val settings = states.first { it.getOrThrow().jev.enabled }.getOrThrow()
            assertEquals(Action.UP, client.classify(settings, input, allowed, .9))
            assertEquals(2, calls)
            val release = CompletableDeferred<Unit>()
            val writing = CompletableDeferred<Unit>()
            val queued = launch {
                app.settingsStore.edit {
                    writing.complete(Unit)
                    release.await()
                }
            }
            writing.await()
            val disable = launch(start = CoroutineStart.UNDISPATCHED) { client.share(store, false) }
            try {
                assertTrue(states.first().getOrThrow().jev.enabled)
                assertNull(client.classify(settings, input, allowed, .9))
                assertEquals(2, calls)
            } finally {
                release.complete(Unit)
                queued.join()
                disable.join()
            }
            assertNull(client.classify(settings, input, allowed, .9))
            client.share(store, true)
            val offline = Jev(vault) { _, _ -> throw IOException() }
            assertTrue(offline.test(ciphertext).contains("connection"))
            val invalid = Jev(vault) { _, _ -> throw KeyRejected() }
            assertTrue(invalid.test(ciphertext).contains("rejected"))
            client.remove(store)
            assertFalse(states.first { it.getOrThrow().jev.sealedKey == null }.getOrThrow().jev.enabled)
            assertTrue(runCatching { vault.open(ciphertext) }.isFailure)
        } finally {
            client.remove(store)
        }
    }
}
