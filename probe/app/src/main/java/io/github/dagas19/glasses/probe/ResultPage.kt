package io.github.dagas19.glasses.probe

import android.content.Intent
import android.net.wifi.WifiManager

class ResultPage(host: Host) : Page(host, "result") {
    var askingToRestart = false

    override val hasFooter get() = false
    override val doubleTapSkips get() = false

    /** Ends the pages before for good, also if they stopped with an error. */
    override fun enter() {
        askingToRestart = false
        host.context.stopService(Intent(host.context, BeatService::class.java))
        host.save(WearPage.KEY_START, null)
        host.save(TouchPage.KEY_STEP, null)
        switchWifiOn()
    }

    override fun onShown() = switchWifiOn()

    override fun tick() = host.redraw()

    /** The glasses are said to switch Wi-Fi off when they are taken off, and the report needs it. */
    private fun switchWifiOn() {
        val wifi = host.context.getSystemService(WifiManager::class.java)
        val wasOn = wifi.isWifiEnabled
        host.report.add("result_wifi", "was_on" to wasOn, "call_accepted" to wifi.setWifiEnabled(true))
    }

    override fun draw(scene: Scene) {
        scene.title("Result")
        if (askingToRestart) {
            scene.block(230, "Start again from page 1?", Scene.TITLE)
            scene.now("Swipe = yes. Tap = no.")
            return
        }
        val problem = host.report.problem
        val rows = LABELS.mapIndexed { i, label -> "$label: ${host.load(MainActivity.KEY_SUMMARY + i) ?: "-"}" }
        scene.rows(212, if (problem == null) rows else listOf("The report could not be saved:", problem), 23)
        scene.line(Scene.LEFT, 404, Scene.RIGHT, 404)
        val address = host.address
        scene.text(426, "Address: ${address ?: "none yet"}")
        scene.block(
            452,
            if (address != null) {
                "Keep the glasses on. Tell Claude: finished. Wait for his OK."
            } else {
                "No Wi-Fi yet. Join the Wi-Fi of the Mac in Hi Rokid."
            },
        )
        scene.text(506, "Swipe = start again. Double tap = close.")
    }

    override fun onMove(move: Move) {
        when (move) {
            Move.FORWARD, Move.BACK -> if (askingToRestart) host.startAgain() else askingToRestart = true
            Move.TAP -> askingToRestart = false
            Move.DOUBLE_TAP -> host.finish("closed")
            else -> Unit
        }
        host.redraw()
    }

    private companion object {
        val LABELS = listOf("Glasses", "Mic", "Speaker", "Touch", "Edges", "Text", "Mirror", "Wi-Fi", "Wear")
    }
}
