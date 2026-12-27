package io.github.dagas19.glasses.probe

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock

/** Writes a time stamp every second, so holes show when the glasses slept or stopped us. */
class BeatService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var report: Report

    private val listener = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action.orEmpty().substringAfterLast(".")
            val value = intent.getStringOrNumber(WEAR_EXTRA) ?: intent.getStringOrNumber(FOLD_EXTRA)
            report.add("glasses", "what" to action, "value" to value)
            lastChange = if (value == null) action else "$action $value"
        }
    }

    private val beat = object : Runnable {
        override fun run() {
            writeBeat(report)
            if (SystemClock.elapsedRealtime() - startedAt > LIMIT_MS) {
                report.add("beats_stopped", "why" to "time limit")
                stopSelf()
            } else {
                handler.postDelayed(this, 1000)
            }
        }
    }
    private var startedAt = 0L

    override fun onCreate() {
        super.onCreate()
        report = MainActivity.openReport(this)
        startedAt = SystemClock.elapsedRealtime()
        val channel = NotificationChannel(CHANNEL, "Test is running", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        startForeground(1, Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.icon)
            .setContentTitle("Glasses Test is running").build())
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction("com.rokid.sprite.ACTION_TAKE_STATUS_CHANGED")
            addAction("com.rokid.sprite.ACTION_LEG_STATUS_CHANGED")
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(listener, filter, RECEIVER_EXPORTED)
        } else {
            registerReceiver(listener, filter)
        }
        handler.post(beat)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // No intent means the system brought the service back after a kill.
        report.add("beats_started", "by_system" to (intent == null), "pid" to Process.myPid())
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        unregisterReceiver(listener)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** The type of the value differs between sources, so both are read. */
    private fun Intent.getStringOrNumber(key: String): String? =
        getStringExtra(key) ?: getIntExtra(key, -1).takeIf { it >= 0 }?.toString()

    companion object {
        private const val CHANNEL = "test"
        private const val LIMIT_MS = 20 * 60_000L
        private const val WEAR_EXTRA = "glasses_take_state"
        private const val FOLD_EXTRA = "glasses_leg_state"

        /** Last wear, fold or screen message, for the page. */
        var lastChange = "none yet"
            private set

        fun writeBeat(report: Report) =
            report.add("beat", "pid" to Process.myPid(), "awake_ms" to SystemClock.uptimeMillis())

        fun readBeats(report: Report, sinceClock: Long): List<Beat> = report.lines("beat")
            .map { Beat(it.getLong("up"), it.getLong("t"), it.getInt("pid")) }
            .dropWhile { it.clock < sinceClock }
    }
}
