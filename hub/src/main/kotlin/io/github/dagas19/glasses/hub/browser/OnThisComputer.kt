package io.github.dagas19.glasses.hub.browser

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.application.install
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RouteSelector
import io.ktor.server.routing.RouteSelectorEvaluation
import io.ktor.server.routing.RoutingResolveContext
import java.net.InetAddress

private val ownNames = Regex("""(127\.0\.0\.1|localhost|\[::1])(:\d+)?""")

/** The routes inside answer only to programs and pages of this computer. Routes beside them are not touched. */
fun Route.onThisComputer(build: Route.() -> Unit) {
    val inside = createChild(object : RouteSelector() {
        override suspend fun evaluate(context: RoutingResolveContext, segmentIndex: Int) =
            RouteSelectorEvaluation.Transparent
    })
    inside.install(OnThisComputer)
    inside.build()
}

private val OnThisComputer = createRouteScopedPlugin("OnThisComputer") {
    onCall { call ->
        val request = call.request
        val here = isFromHere(
            request.local.remoteAddress, request.headers[HttpHeaders.Host], request.headers[HttpHeaders.Origin],
        )
        if (!here) call.respondText("Only for this computer.", status = HttpStatusCode.Forbidden)
    }
}

/** A foreign page can reach this port through the browser, so the address alone is not enough: Host and Origin count too. */
internal fun isFromHere(address: String, host: String?, origin: String?): Boolean =
    InetAddress.getByName(address).isLoopbackAddress &&
        host != null && ownNames.matches(host) &&
        (origin == null || origin == "http://$host")
