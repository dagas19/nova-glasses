package io.github.dagas19.glasses

import java.io.File

/** Keeps where the last crash happened until the hub was told. */
class CrashNote(private val file: File) {
    /** The system's own handler still ends the app. */
    fun keepNext() {
        val system = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            try {
                file.writeText(crashText(e))
            } finally {
                system?.uncaughtException(thread, e)
            }
        }
    }

    fun take(): String? {
        if (!file.exists()) return null
        return file.readText().also { file.delete() }
    }
}

/** Types and places in the code only: a message could hold words from a talk. */
fun crashText(e: Throwable): String = generateSequence(e) { it.cause }.take(3).joinToString("\n") { cause ->
    (listOf(cause.javaClass.name) + cause.stackTrace.take(6)).joinToString("\n  ")
}
