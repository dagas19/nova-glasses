package io.github.dagas19.glasses.probe

import android.app.ActivityManager
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import android.webkit.WebView

class AboutPage(host: Host) : Page(host, "about") {
    var rows = listOf<String>()

    override fun enter() {
        val context = host.context
        val memory = ActivityManager.MemoryInfo()
        val activities = context.getSystemService(ActivityManager::class.java)
        activities.getMemoryInfo(memory)
        val freeBytes = StatFs(context.filesDir.path).availableBytes
        val screen = context.resources.displayMetrics
        val bounds = context.getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds
        val webView = WebView.getCurrentWebViewPackage()?.versionName
        val google = isInstalled("com.google.android.gms")
        val battery = context.getSystemService(BatteryManager::class.java)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val typeId = systemProperty("ro.boot.devicetypeid")

        host.report.add(
            "about",
            "model" to Build.MODEL, "android" to Build.VERSION.RELEASE, "api" to Build.VERSION.SDK_INT,
            "build" to Build.DISPLAY, "type_id" to typeId, "ram_bytes" to memory.totalMem,
            "low_ram" to activities.isLowRamDevice, "free_bytes" to freeBytes,
            "width" to bounds.width(), "height" to bounds.height(), "dpi" to screen.densityDpi,
            "webview" to webView, "google" to google, "battery" to battery,
        )
        rows = listOf(
            "Model: ${Build.MODEL}",
            "Android: ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}",
            "Build: ${Build.DISPLAY}",
            "Type id: ${typeId.ifEmpty { "not readable" }}",
            "RAM: ${tenths(memory.totalMem)} GB, free disk: ${tenths(freeBytes)} GB",
            "Screen: ${bounds.width()} x ${bounds.height()}, ${screen.densityDpi} dpi",
            "WebView: ${webView ?: "none"}",
            "Google services: ${if (google) "yes" else "no"}",
            "Battery: $battery %",
        )
    }

    override fun draw(scene: Scene) {
        scene.title("About these glasses")
        scene.rows(220, rows)
        scene.now("Tap to go on.")
    }

    override fun onMove(move: Move) {
        if (move == Move.TAP) host.finish("${Build.MODEL}, API ${Build.VERSION.SDK_INT}")
    }

    private fun isInstalled(name: String) = try {
        host.context.packageManager.getPackageInfo(name, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    private fun systemProperty(name: String): String =
        ProcessBuilder("getprop", name).start().inputStream.bufferedReader().use { it.readText().trim() }

    private fun tenths(bytes: Long) = "%.1f".format(java.util.Locale.US, bytes / 1e9)
}
