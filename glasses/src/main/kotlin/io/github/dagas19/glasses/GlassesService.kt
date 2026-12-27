package io.github.dagas19.glasses

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder

/** Does no work itself. It tells the system to keep the app, its line and its microphone alive. */
class GlassesService : Service() {
    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel(CHANNEL, getString(R.string.running), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        startForeground(
            1, Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.icon)
                .setContentTitle(getString(R.string.running)).build(),
        )
        // After a kill the system brings back only the service, and the line has to come back with it.
        (application as GlassesApp).glasses
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    private companion object {
        const val CHANNEL = "running"
    }
}
