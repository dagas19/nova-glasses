package io.github.dagas19.glasses.probe

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** Only this exact request gets the report. */
fun isReportRequest(requestLine: String) =
    requestLine == "GET /report HTTP/1.1" || requestLine == "GET /report HTTP/1.0"

/** Reads up to the empty line that ends the request, then returns its first line. */
fun readRequestLine(input: InputStream, maxBytes: Int = 4096, timeLeft: () -> Boolean = { true }): String {
    val head = StringBuilder()
    while (head.length < maxBytes && !head.endsWith("\r\n\r\n") && timeLeft()) {
        val byte = input.read()
        if (byte < 0) break
        head.append(byte.toChar())
    }
    return head.toString().substringBefore("\r\n")
}

/** One request, one answer. A slow client is dropped after about 5 seconds. */
fun answer(client: Socket, report: Report) {
    client.soTimeout = 2000
    val end = System.nanoTime() + 5_000_000_000
    val found = isReportRequest(readRequestLine(client.getInputStream()) { System.nanoTime() < end })
    val body = if (found) report.bytes() else "Not found\n".toByteArray()
    val status = if (found) "200 OK" else "404 Not Found"
    val type = if (found) "application/x-ndjson" else "text/plain"
    val head = "HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
    client.getOutputStream().apply {
        write(head.toByteArray())
        write(body)
        flush()
    }
}

/** Serves the report, read only, one request at a time, and tells the local network where it is. */
class ReportServer(private val context: Context, private val report: Report, private val onChange: () -> Unit) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val multicast = context.getSystemService(WifiManager::class.java).createMulticastLock("report")

    @Volatile
    private var socket: ServerSocket? = null
    private var announcement: NsdManager.RegistrationListener? = null

    private val wifiWatch = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            try {
                announce()
            } catch (e: RuntimeException) {
                // The address on the result page still works without the announcement.
                report.add("announced", "ok" to false, "why" to e)
            }
            onChange()
        }
        override fun onLost(network: Network) = onChange()
    }

    val address: String?
        get() {
            val port = socket?.localPort ?: return null
            val ip = connectivity.wifiAddress() ?: return null
            return "$ip:$port"
        }

    fun start() {
        val server = try {
            ServerSocket(PORT)
        } catch (e: IOException) {
            ServerSocket(0)
        }
        socket = server
        thread(name = "report-server", isDaemon = true) { serve(server) }
        multicast.acquire()
        val wifi = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        // Also fires at once when Wi-Fi is there already, so this is the only place that announces.
        connectivity.registerNetworkCallback(wifi, wifiWatch)
    }

    fun stop() {
        val server = socket ?: return
        socket = null
        // First, so nothing below can leave the report reachable.
        server.close()
        if (multicast.isHeld) multicast.release()
        silence()
        connectivity.unregisterNetworkCallback(wifiWatch)
    }

    private fun serve(server: ServerSocket) {
        while (!server.isClosed) {
            try {
                server.accept().use { answer(it, report) }
            } catch (e: IOException) {
                // A broken client must not end the server; a closed socket ends the loop.
            }
        }
    }

    @Synchronized
    private fun announce() {
        silence()
        val port = socket?.localPort ?: return
        val info = NsdServiceInfo().apply {
            serviceName = "Glasses Test"
            serviceType = "_glassestest._tcp"
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = report.add("announced", "ok" to true)
            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) =
                report.add("announced", "ok" to false, "error" to error)
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) = Unit
        }
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        announcement = listener
    }

    @Synchronized
    private fun silence() {
        val old = announcement ?: return
        announcement = null
        try {
            nsd.unregisterService(old)
        } catch (e: IllegalArgumentException) {
            report.add("announce_stop_failed", "why" to e)
        }
    }

    private companion object {
        const val PORT = 8765
    }
}

fun ConnectivityManager.wifiNetwork(): Network? = allNetworks.firstOrNull {
    getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
}

private fun ConnectivityManager.wifiAddress(): String? = wifiNetwork()?.let { getLinkProperties(it) }
    ?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address }?.hostAddress
