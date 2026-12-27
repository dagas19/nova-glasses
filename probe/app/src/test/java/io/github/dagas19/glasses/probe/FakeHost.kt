package io.github.dagas19.glasses.probe

import android.content.Context
import java.io.File

/** Remembers what a page asked for. */
class FakeHost : Host {
    val saved = mutableMapOf<String, String>()
    val finished = mutableListOf<String>()
    var restarts = 0

    override val context: Context get() = error("no Android here")
    override val report = Report(File.createTempFile("report", ".jsonl").apply { deleteOnExit() }, { 0 }, { 0 })
    override val onScreen = true
    override var address: String? = "192.168.100.100:8765"

    override fun fontCanShow(text: String) = true
    override fun redraw() = Unit
    override fun finish(summary: String) {
        finished += summary
    }
    override fun startAgain() {
        restarts++
    }
    override fun askForMicrophone() = Unit
    override fun background(owner: Page, work: () -> Unit) = Unit
    override fun ui(owner: Page, work: () -> Unit) = Unit
    override fun load(key: String) = saved[key]
    override fun save(key: String, value: String?) {
        if (value == null) saved.remove(key) else saved[key] = value
    }
}
