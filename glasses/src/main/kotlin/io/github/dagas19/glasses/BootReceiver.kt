package io.github.dagas19.glasses

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Opens the app after a restart. The system may refuse that without a word; then the wearer opens it by hand. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
