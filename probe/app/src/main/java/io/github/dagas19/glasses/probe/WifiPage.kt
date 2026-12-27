package io.github.dagas19.glasses.probe

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.SystemClock
import java.util.Locale

/** Can the app switch Wi-Fi on by itself, and how long until there is internet? No network name is read. */
class WifiPage(host: Host) : Page(host, "wifi") {
    private enum class Goal(val label: String) {
        ON("Wi-Fi on"),
        JOINED("In a network"),
        INTERNET("Internet"),
    }

    private val reached = mutableMapOf<Goal, Long>()
    private var startedAt = 0L
    private var wasOn = false
    private var done = false

    override fun enter() {
        reached.clear()
        done = false
        wasOn = wifi().isWifiEnabled
        startedAt = SystemClock.elapsedRealtime()
        val accepted = wifi().setWifiEnabled(true)
        host.report.add("wifi_start", "was_on" to wasOn, "call_accepted" to accepted)
    }

    override fun draw(scene: Scene) {
        scene.title("Wi-Fi")
        scene.block(230, if (wasOn) "Wi-Fi was already on." else "Wi-Fi was off. We switch it on.")
        Goal.entries.forEachIndexed { i, goal ->
            val ms = reached[goal]
            val value = if (ms != null) "after ${seconds(ms)} s" else if (done) "no" else "..."
            scene.text(280 + i * 32, "${goal.label}: $value")
        }
        scene.now(if (done) "Tap to go on." else "Wait, at most 20 seconds.")
    }

    override fun tick() {
        if (done) return
        val passed = SystemClock.elapsedRealtime() - startedAt
        val connectivity = host.context.getSystemService(ConnectivityManager::class.java)
        val network = connectivity.wifiNetwork()?.let(connectivity::getNetworkCapabilities)
        if (wifi().isWifiEnabled) reach(Goal.ON, passed)
        if (network != null) reach(Goal.JOINED, passed)
        if (network?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true) reach(Goal.INTERNET, passed)
        done = Goal.INTERNET in reached || passed > LIMIT_MS
        if (done) {
            host.report.add("wifi_result", "was_on" to wasOn, *Goal.entries.map {
                it.name.lowercase(Locale.US) + "_ms" to reached[it]
            }.toTypedArray())
        }
        host.redraw()
    }

    override fun onMove(move: Move) {
        if (!done || move != Move.TAP) return
        val internet = reached[Goal.INTERNET]
        host.finish(if (internet == null) "no internet" else if (wasOn) "was on, internet" else "internet in ${seconds(internet)} s")
    }

    private fun reach(goal: Goal, passed: Long) {
        reached.putIfAbsent(goal, passed)
    }

    private fun wifi() = host.context.getSystemService(WifiManager::class.java)

    private fun seconds(ms: Long) = "%.1f".format(Locale.US, ms / 1000.0)

    private companion object {
        const val LIMIT_MS = 20_000
    }
}
