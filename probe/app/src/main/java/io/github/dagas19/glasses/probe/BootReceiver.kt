package io.github.dagas19.glasses.probe

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** After a restart: writes the time and tries to open the app. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val report = MainActivity.openReport(context.applicationContext)
        val triedAt = SystemClock.elapsedRealtime()
        report.add("boot")
        try {
            context.startActivity(
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (e: RuntimeException) {
            report.add("boot_open", "opened" to false, "why" to e)
            return
        }
        // Android refuses this without an error, so the only proof is our screen itself.
        val pending = goAsync()
        Handler(Looper.getMainLooper()).postDelayed({
            val opened = MainActivity.shownAt >= triedAt
            report.add("boot_open", "opened" to opened, "why" to if (opened) null else "refused without a message")
            pending.finish()
        }, 6000)
    }
}
