package io.github.dagas19.glasses.hub

import io.github.dagas19.glasses.core.fake.FakeLens
import io.github.dagas19.glasses.hub.browser.browser
import io.github.dagas19.glasses.hub.browser.browserLens
import io.github.dagas19.glasses.hub.browser.settings
import io.github.dagas19.glasses.hub.fake.FakeLinks
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.server.websocket.WebSockets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PagesTest {
    private val links = FakeLinks()

    private fun ApplicationTestBuilder.pages() = application {
        install(WebSockets)
        routing {
            browserLens(links, settings()) { FakeLens() }
            get("/beside") { call.respondText("open") }
        }
    }

    @Test
    fun `the page and all its parts are there`() = testApplication {
        pages()
        val client = browser()
        val page = client.get("/")
        assertTrue(page.headers["Content-Security-Policy"]!!.contains("frame-ancestors 'none'"))
        val parts = Regex("""(?:src|href)="([^"]+)"""").findAll(page.bodyAsText()).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("lens.js", "lens.css"), parts)
        (parts + "microphone.js").forEach { assertEquals(it, HttpStatusCode.OK, client.get("/$it").status) }
    }

    @Test
    fun `S5 a foreign page or name gets neither the page nor its line`() = testApplication {
        pages()
        val client = browser()
        suspend fun opens(origin: String) =
            runCatching { client.webSocket("/lens", { header("Origin", origin) }) {} }.isSuccess

        assertEquals(HttpStatusCode.OK, client.get("/").status)
        assertEquals(HttpStatusCode.Forbidden, client.get("/") { header("Host", "evil.example") }.status)
        assertEquals(HttpStatusCode.Forbidden, client.get("/") { header("Origin", "http://evil.example") }.status)
        assertEquals(HttpStatusCode.OK, client.get("/beside") { header("Host", "evil.example") }.status)
        assertTrue(opens("http://127.0.0.1:8480"))
        assertFalse(opens("http://evil.example"))
    }
}
