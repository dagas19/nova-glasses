package io.github.dagas19.glasses.probe

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile

/** One JSON object a line. Every line is written at once, so a kill loses at most the last one. */
class Report(private val file: File, private val clock: () -> Long, private val sinceBoot: () -> Long) {
    @Volatile
    var problem: String? = null
        private set

    init {
        guard { closeTornLine() }
    }

    @Synchronized
    fun add(event: String, vararg values: Pair<String, Any?>) {
        val line = JSONObject()
        line.put("t", clock())
        line.put("up", sinceBoot())
        line.put("e", event)
        for ((key, value) in values) line.put(key, clean(value))
        guard {
            FileOutputStream(file, true).use { it.write((line.toString() + "\n").toByteArray()) }
        }
    }

    @Synchronized
    fun bytes(): ByteArray = if (file.exists()) file.readBytes() else ByteArray(0)

    @Synchronized
    fun lines(event: String): List<JSONObject> {
        if (!file.exists()) return emptyList()
        return file.readLines().mapNotNull { text ->
            try {
                JSONObject(text).takeIf { it.optString("e") == event }
            } catch (e: JSONException) {
                null
            }
        }
    }

    private fun clean(value: Any?): Any = when (value) {
        null -> JSONObject.NULL
        is Double -> if (value.isFinite()) Math.round(value * 100_000) / 100_000.0 else JSONObject.NULL
        is List<*> -> JSONArray(value.map { clean(it) })
        is Boolean, is Int, is Long -> value
        else -> value.toString()
    }

    private fun closeTornLine() {
        if (!file.exists() || file.length() == 0L) return
        RandomAccessFile(file, "rw").use {
            it.seek(it.length() - 1)
            if (it.read() != '\n'.code) it.write('\n'.code)
        }
    }

    private fun guard(work: () -> Unit) {
        try {
            work()
        } catch (e: IOException) {
            problem = e.toString()
        }
    }
}
