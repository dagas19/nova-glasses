package io.github.dagas19.glasses.hub

import io.github.dagas19.glasses.core.fake.FakeEngine
import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.speech.EngineSetup
import io.github.dagas19.glasses.hub.browser.COMPUTER
import io.github.dagas19.glasses.hub.browser.SAMPLE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

class EnginesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val sample = FakeEngine(emptyList())
    private val live = FakeEngine(emptyList())
    private val heard = mutableListOf<EngineEvent>()

    private fun Engines.open(mic: String?) = open(EngineSetup(emptyList(), "en", mic), heard::add)

    @Test
    fun `only the sample talk goes to the sample engine`() {
        val engines = Engines(sample, live)
        engines.open(SAMPLE)
        engines.open(COMPUTER)
        engines.open(null)
        assertEquals(1, sample.streams.size)
        assertEquals(2, live.streams.size)
    }

    @Test
    fun `without a key the sample talk still plays and live captions say why not`() {
        val engines = Engines(sample, null)
        engines.open(SAMPLE)
        assertEquals(emptyList<EngineEvent>(), heard)
        engines.open("mic8")
        assertEquals(listOf(EngineEvent.Failed("engine_key", retry = false)), heard)
    }

    @Test
    fun `the key comes from the environment, else from the file`() {
        val file = folder.newFile().toPath()
        val missing = folder.root.toPath().resolve("missing")
        assertNull(engineKey(emptyMap(), missing))
        assertNull(engineKey(emptyMap(), file))
        file.toFile().writeText("# mine\nSONIOX_API_KEY=\n")
        assertNull(engineKey(emptyMap(), file))
        file.toFile().writeText("OTHER=1\nSONIOX_API_KEY=\"from-file\"\n")
        assertEquals("from-file", engineKey(emptyMap(), file))
        assertEquals("from-environment", engineKey(mapOf("SONIOX_API_KEY" to "from-environment"), file))
    }

    @Test
    fun `S1 a key file that others could read is closed to them`() {
        val file = folder.newFile().toPath()
        file.toFile().writeText("SONIOX_API_KEY=mine\n")
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"))
        assertEquals("mine", engineKey(emptyMap(), file))
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)))
    }
}
