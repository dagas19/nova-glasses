package io.github.dagas19.glasses.hub.cards

import io.github.dagas19.glasses.core.wire.Saving
import io.github.dagas19.glasses.hub.browser.browser
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

class SendingTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val cards = TextCards({ 0 }) { 0 }
    private lateinit var keyFile: Path
    private lateinit var key: SendKey

    @Before
    fun makeKey() {
        keyFile = folder.root.toPath().resolve("own/send-key")
        key = SendKey.from(keyFile)
    }

    private val savings = mutableListOf<Saving>()

    private fun saveBy(how: Saving): Int {
        savings += how
        return 1
    }

    private fun header() = Files.readString(keyFile).trim().removePrefix("Authorization: ")

    private fun sent() = cards.valid().map { it.text }

    private suspend fun ApplicationTestBuilder.send(text: Any, more: HttpRequestBuilder.() -> Unit = {}): HttpResponse =
        browser().post("/send") {
            header("Authorization", header())
            setBody(text)
            more()
        }

    private fun withSending(test: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application { routing { sending(cards, key, ::saveBy) } }
        test()
    }

    @Test
    fun `a text is taken and the answer is honest`() = withSending {
        val answer = send("Dinner is ready")
        assertEquals(HttpStatusCode.OK to Delivery.WAITING.say, answer.status to answer.bodyAsText())
        assertEquals(listOf("Dinner is ready"), sent())
    }

    @Test
    fun `S5 without the key, from a foreign page or by a foreign name nothing is sent`() = withSending {
        assertEquals(HttpStatusCode.Unauthorized, browser().post("/send") { setBody("x") }.status)
        assertEquals(HttpStatusCode.Forbidden, send("x") { header("Origin", "http://evil.example") }.status)
        assertEquals(HttpStatusCode.Forbidden, send("x") { header("Origin", "null") }.status)
        assertEquals(HttpStatusCode.Forbidden, send("x") { header("Host", "evil.example") }.status)
        assertEquals(HttpStatusCode.Forbidden, send("x") { header("Host", "127.0.0.1.evil.example") }.status)
        assertTrue(sent().isEmpty())
    }

    @Test
    fun `empty and too long texts are refused`() = withSending {
        assertEquals(HttpStatusCode.BadRequest, send(" \u0007 ").status)
        assertEquals(HttpStatusCode.PayloadTooLarge, send("a".repeat(2_001)).status)
        assertEquals(HttpStatusCode.PayloadTooLarge, send("\u0000".repeat(1_000_000)).status)
        assertTrue(sent().isEmpty())
        assertEquals(HttpStatusCode.OK, send("\uD83D\uDE00".repeat(2_000)).status)
    }

    @Test
    fun `S5 only this user can read the key, and the same key stays`() {
        assumeTrue(posix())
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(keyFile)))
        assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(keyFile.parent)))
        assertTrue(SendKey.from(keyFile).opens(header()))
        assertFalse(key.opens(null) || key.opens("") || key.opens(header().dropLast(1)))

        Files.setPosixFilePermissions(keyFile, PosixFilePermissions.fromString("rw-r--r--"))
        assertThrows(IllegalStateException::class.java) { SendKey.from(keyFile) }
    }

    @Test
    fun `a broken key file is refused`() {
        Files.writeString(keyFile, "")
        assertThrows(IllegalStateException::class.java) { SendKey.from(keyFile) }
    }

    @Test
    fun `the command sends a text as it is and tells the state`() = onRealPort { port ->
        val text = """Say "hi" & it's 5 % \n off $(date) ąč"""
        assertEquals(0 to Delivery.WAITING.say, nova(port, "send", text))
        assertEquals(listOf(text), sent())
        val (code, status) = nova(port, "status")
        assertEquals(0, code)
        assertTrue(status, status.contains("running") && status.contains(Delivery.WAITING.say))
    }

    @Test
    fun `the command changes how the glasses save power, and what is missing is as usual`() = onRealPort { port ->
        assertEquals(0, nova(port, "power", "awake=true", "together=5", "mic=mic1").first)
        assertEquals(0, nova(port, "power").first)
        assertEquals(listOf(Saving(true, 5, "mic1"), Saving()), savings)
        for (wrong in listOf("awake=yes", "together=0", "together=26", "mic=", "mic=mci1", "loud=true")) {
            assertEquals(wrong, 1, nova(port, "power", wrong).first)
        }
        assertEquals(2, savings.size)
    }

    @Test
    fun `S5 without the key the way to save power stays`() = withSending {
        assertEquals(HttpStatusCode.Unauthorized, browser().post("/power") { setBody("awake=true") }.status)
        assertTrue(savings.isEmpty())
    }

    @Test
    fun `the command says plainly what went wrong`() {
        val unused = ServerSocket(0).use { it.localPort }
        assertEquals(1 to "The hub is not running on this computer.", nova(unused, "send", "Hi"))
        assertEquals(1, nova(unused, "send").first)
        assertEquals(1, nova(unused).first)
        onRealPort { port ->
            assertEquals(1 to "The text is too long. The most is 2000 letters.", nova(port, "send", "a".repeat(2_001)))
        }
    }

    @Test
    fun `S5 the command does not show key or text in the list of running programs`() {
        val tools = folder.newFolder("tools")
        val seen = File(tools, "seen")
        File(tools, "curl").apply {
            writeText("#!/bin/sh\necho \"$@\" > '$seen'\ncat > /dev/null\nprintf 'ok\\n200'\n".replace("$@", "\$@"))
            setExecutable(true)
        }
        assertEquals(0 to "ok", nova(1, "send", "a private text", path = "$tools:"))
        assertFalse(seen.readText().contains(header().removePrefix("Bearer ")))
        assertFalse(seen.readText().contains("private"))
    }

    private fun nova(port: Int, vararg words: String, path: String = ""): Pair<Int, String> {
        val command = ProcessBuilder("sh", "../cli/nova", *words).redirectErrorStream(true)
        command.environment().apply {
            put("NOVA_KEY_FILE", keyFile.toString())
            put("NOVA_PORT", port.toString())
            put("PATH", path + getValue("PATH"))
        }
        val run = command.start().also { it.outputStream.close() }
        val said = run.inputStream.bufferedReader().readText().trim()
        return run.waitFor() to said
    }

    private fun onRealPort(test: (Int) -> Unit) {
        val server: EmbeddedServer<*, *> = embeddedServer(Netty, port = 0, host = "127.0.0.1") {
            routing { sending(cards, key, ::saveBy) }
        }.start()
        try {
            test(runBlocking { server.engine.resolvedConnectors().single().port })
        } finally {
            server.stop(0, 0)
        }
    }

    private fun posix() = "posix" in keyFile.fileSystem.supportedFileAttributeViews()
}
