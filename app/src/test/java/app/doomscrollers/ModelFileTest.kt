package app.doomscrollers

import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelFileTest {
    @get:Rule val folder = TemporaryFolder()
    private val part = ModelFile("example", 3L, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")

    @Test
    fun tinyIsAutomaticOnlyOnceAndReusesAnExistingInstall() {
        val dir = File(folder.root, "tiny")
        val parts = listOf(part)
        assertEquals(ModelState.Absent, inspectModel(dir, parts))
        assertEquals(ModelState.Failed, inspectModel(dir, parts))
        assertTrue(dir.mkdir())
        File(dir, part.name).writeText("abc")
        assertEquals(ModelState.Installed, inspectModel(dir, parts))
        File(dir, part.name).writeText("abc".reversed())
        assertEquals(ModelState.Failed, inspectModel(dir, parts))
    }

    @Test
    fun upgradeKeepsVerifiedTinyAndLeavesOptionalSmallAlone() {
        val dir = folder.newFolder("tiny")
        File(dir, part.name).writeText("abc")
        assertEquals(ModelState.Installed, inspectModel(dir, listOf(part)))
        assertFalse(File(folder.root, "tiny-requested").exists())
        val small = File(folder.root, "small")
        repeat(2) { assertEquals(ModelState.Absent, inspectModel(small, listOf(part))) }
    }

    @Test
    fun partialExtraAndCorruptFilesAreNeverSelected() = runTest {
        for (bytes in listOf("a", "abcde", "abd")) {
            val file = File(folder.root, "example")
            val error = runCatching { part.write(file, bytes.byteInputStream()) {} }.exceptionOrNull()
            assertTrue(error is IOException)
            assertFalse(part.matches(file))
        }
    }

    @Test
    fun cancellationNeverPromotesPartialModelAndRetryRechecksContents() = runTest {
        val staging = File(folder.root, "partial")
        val ready = File(folder.root, "ready")
        val parts = listOf(part, part.copy(name = "other"))
        val aborted = runCatching {
            installModel(staging, ready, parts) { spec, to ->
                if (spec == parts.last()) throw CancellationException()
                spec.write(to, "abc".byteInputStream()) {}
            }
        }.exceptionOrNull()
        assertTrue(aborted is CancellationException)
        assertFalse(ready.exists())
        assertFalse(staging.exists())
        installModel(staging, ready, parts) { spec, to -> spec.write(to, "abc".byteInputStream()) {} }
        assertTrue(parts.all { it.matches(File(ready, it.name)) })
        assertFalse(staging.exists())
    }

    @Test
    fun interruptedConnectionLeavesNoReadyDirectory() = runTest {
        val staging = File(folder.root, "partial")
        val ready = File(folder.root, "ready")
        val error = runCatching {
            installModel(staging, ready, listOf(part)) { spec, to ->
                spec.write(to, object : InputStream() {
                    override fun read(): Int = throw IOException("Connection lost")
                }) {}
            }
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertFalse(staging.exists())
        assertFalse(ready.exists())
    }
}
