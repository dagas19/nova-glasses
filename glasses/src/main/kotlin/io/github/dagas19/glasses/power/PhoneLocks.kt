package io.github.dagas19.glasses.power

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.PowerManager

/** The real lock for each [Hold]. Only [Power] takes them. */
class PhoneLocks(context: Context) {
    private val wifi = context.getSystemService(WifiManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)

    fun lockFor(hold: Hold): SystemLock {
        val tag = "glasses:" + hold.name.lowercase()
        return when (hold.kind) {
            LockKind.WIFI -> {
                val lock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, tag)
                systemLock({ lock.acquire() }, { lock.release() })
            }
            LockKind.WAKE -> {
                @Suppress("DEPRECATION") // The only way for a plain app to light the display.
                val lock = power.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, tag,
                )
                // The system's own limit may come first, and a second release would crash.
                systemLock({ lock.acquire(hold.limitMs) }, { if (lock.isHeld) lock.release() })
            }
        }
    }

    private fun systemLock(take: () -> Unit, release: () -> Unit) = object : SystemLock {
        override fun take() = take()

        override fun release() = release()
    }
}

/** Runs work on the thread of this handler. */
fun Handler.later() = Later { ms, work ->
    val job = Runnable { work() }
    postDelayed(job, ms)
    val stop: () -> Unit = { removeCallbacks(job) }
    stop
}
