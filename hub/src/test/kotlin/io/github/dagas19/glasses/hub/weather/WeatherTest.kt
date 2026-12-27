package io.github.dagas19.glasses.hub.weather

import com.sun.net.httpserver.HttpServer
import io.github.dagas19.glasses.core.wire.Weather
import io.github.dagas19.glasses.hub.call.TestWorker
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Collections

class WeatherTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val worker = TestWorker()
    private val told = mutableListOf<Weather>()
    private var reads = 0
    private var temp: Int? = 27
    private var lens = true
    private val news = WeatherNews(worker, { worker.now }, { reads++; temp }, { lens }, told::add)

    private val asked: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val answers = mutableMapOf(
        "/cities" to """{"results":[{"name":"A","latitude":1.5,"longitude":2.5,"timezone":"America/Lima"},
            {"name":"A","latitude":14.6,"longitude":-3.25,"timezone":"Asia/Tokyo"}]}""",
        "/forecast" to """{"current":{"time":"2026-12-27T04:00","temperature_2m":-2.6}}""",
    )
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") {
            asked += "${it.requestURI} ${it.requestHeaders.getFirst("User-Agent")}"
            val answer = answers[it.requestURI.path]?.toByteArray()
            it.sendResponseHeaders(if (answer == null) 500 else 200, answer?.size?.toLong() ?: -1)
            answer?.let(it.responseBody::write)
            it.close()
        }
        start()
    }

    @After
    fun stop() = server.stop(0)

    private fun source(zone: String = "Asia/Tokyo"): OpenMeteo {
        val url = "http://127.0.0.1:${server.address.port}"
        return OpenMeteo(OkHttpClient(), "New York", zone, "$url/cities".toHttpUrl(), "$url/forecast".toHttpUrl())
    }

    @Test
    fun `every 15 minutes while a lens is there, and again when one comes`() {
        assertNull(news.forNewLens())
        worker.settle()
        assertEquals(listOf(Weather(27)), told)
        assertEquals(Weather(27), news.forNewLens())
        worker.forward(WeatherNews.EVERY_MS * 2)
        assertEquals(3, reads)

        lens = false
        worker.forward(WeatherNews.EVERY_MS * 4)
        assertEquals(3, reads)
        lens = true
        news.forNewLens()
        worker.settle()
        assertEquals(4, reads)
    }

    @Test
    fun `without an answer the last value stays for 2 hours`() {
        news.forNewLens()
        worker.settle()
        temp = null
        worker.forward(WeatherNews.KEEP_MS)
        assertEquals(Weather(27), news.forNewLens())
        worker.forward(1)
        assertNull(news.forNewLens())
        assertEquals(1, told.size)
        temp = 5
        worker.forward(WeatherNews.AGAIN_MS)
        assertEquals(Weather(5), told.last())
    }

    @Test
    fun `only the city and then its place are sent, and the city is looked up once`() {
        val source = source()
        assertEquals(-3, source.temperature())
        source.temperature()
        assertEquals(
            listOf(
                "/cities?name=New%20York&count=10 nova-glasses",
                "/forecast?latitude=14.6&longitude=-3.25&current=temperature_2m nova-glasses",
                "/forecast?latitude=14.6&longitude=-3.25&current=temperature_2m nova-glasses",
            ),
            asked.toList(),
        )
        source("Europe/Oslo").temperature()
        assertTrue(asked.last().startsWith("/forecast?latitude=1.5&"))
    }

    @Test
    fun `a strange answer or none is no temperature`() {
        answers["/forecast"] = """{"error":true}"""
        assertNull(source().temperature())
        answers["/forecast"] = "<html>"
        assertNull(source().temperature())
        answers.remove("/forecast")
        assertNull(source().temperature())
        answers["/cities"] = """{"generationtime_ms":0.1}"""
        assertNull(source().temperature())
        server.stop(0)
        assertNull(source().temperature())
    }

    @Test
    fun `the city comes from the file, else from the time zone`() {
        val file = folder.root.toPath().resolve("city")
        assertEquals("Oslo", homeCity(file, "Europe/Oslo"))
        assertEquals("Buenos Aires", homeCity(file, "America/Argentina/Buenos_Aires"))
        listOf("UTC", "GMT", "Etc/GMT+1").forEach { assertNull(it, homeCity(file, it)) }
        file.toFile().writeText("\n")
        assertEquals("Oslo", homeCity(file, "Europe/Oslo"))
        file.toFile().writeText(" New York \n")
        assertEquals("New York", homeCity(file, "Europe/Oslo"))
        assertFalse(asked.any())
    }
}
