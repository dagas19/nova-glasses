package io.github.dagas19.glasses.probe

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import kotlin.concurrent.thread

class ReportTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { folder.root.resolve("report.jsonl") }
    private fun report() = Report(file, { 5000 }, { 70 })

    @Test
    fun `each event is one line of json`() {
        val report = report()
        report.add("one", "text" to "a \"b\"\nc", "yes" to true, "nothing" to null)
        report.add("two", "list" to listOf(0.5, null, 3))
        val lines = String(report.bytes()).lines()
        assertEquals(3, lines.size)
        assertEquals("", lines[2])
        val first = JSONObject(lines[0])
        assertEquals(5000, first.getLong("t"))
        assertEquals(70, first.getLong("up"))
        assertEquals("a \"b\"\nc", first.getString("text"))
        assertTrue(first.getBoolean("yes"))
        assertTrue(first.has("nothing") && first.isNull("nothing"))
        val list = JSONObject(lines[1]).getJSONArray("list")
        assertEquals(0.5, list.getDouble(0), 0.0)
        assertTrue(list.isNull(1))
    }

    @Test
    fun `numbers json cannot hold become null`() {
        report().add("bad", "a" to Double.NEGATIVE_INFINITY, "b" to Double.NaN)
        val line = JSONObject(file.readText())
        assertTrue(line.isNull("a") && line.isNull("b"))
    }

    @Test
    fun `a line torn by a kill does not spoil the next one`() {
        report().add("beat")
        file.appendText("{\"t\":1,\"e\":\"be")
        val again = report()
        again.add("beat")
        again.add("other")
        assertEquals(2, again.lines("beat").size)
        assertEquals(1, again.lines("other").size)
    }

    @Test
    fun `a full disk is remembered and does not throw`() {
        val report = Report(folder.root, { 0 }, { 0 })
        report.add("x")
        assertNotNull(report.problem)
        assertNull(report().problem)
    }

    @Test
    fun `only the report path is served`() {
        assertTrue(isReportRequest("GET /report HTTP/1.1"))
        assertTrue(isReportRequest("GET /report HTTP/1.0"))
        for (line in listOf(
            "", "GET / HTTP/1.1", "GET /report/ HTTP/1.1", "GET /report/../x HTTP/1.1", "GET /report?x=1 HTTP/1.1",
            "GET /reports HTTP/1.1", "GET //report HTTP/1.1", "POST /report HTTP/1.1", "HEAD /report HTTP/1.1",
            "PUT /report HTTP/1.1", "get /report HTTP/1.1", "GET /%72eport HTTP/1.1", "GET /report",
        )) assertFalse(line, isReportRequest(line))
    }

    @Test
    fun `over a real connection the report comes back and other paths do not`() {
        val report = report().apply { add("hello") }
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val replies = listOf("/report", "/other").map { path ->
                val worker = thread { server.accept().use { answer(it, report) } }
                val connection = URL("http://127.0.0.1:${server.localPort}$path").openConnection() as HttpURLConnection
                val code = connection.responseCode
                val body = (if (code == 200) connection.inputStream else connection.errorStream).readBytes()
                worker.join()
                code to String(body)
            }
            assertEquals(listOf(200 to file.readText(), 404 to "Not found\n"), replies)
        }
    }

    @Test
    fun `the request line is read and a huge request is cut off`() {
        val request = "GET /report HTTP/1.1\r\nHost: x\r\n\r\nrest"
        val input = request.byteInputStream()
        assertEquals("GET /report HTTP/1.1", readRequestLine(input))
        assertEquals("rest", input.bufferedReader().readText())
        assertEquals(100, readRequestLine("a".repeat(9000).byteInputStream(), maxBytes = 100).length)
        assertEquals("", readRequestLine("GET".byteInputStream()) { false })
    }
}
