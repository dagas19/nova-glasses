package io.github.dagas19.glasses

import android.app.Application

class GlassesApp : Application() {
    private val crash by lazy { CrashNote(filesDir.resolve("crash.txt")) }

    /** Lives as long as the app, so the line and the lens go on when the activity is made anew. */
    val glasses by lazy { Glasses(this, crash) }

    override fun onCreate() {
        super.onCreate()
        crash.keepNext()
    }
}
