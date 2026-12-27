package io.github.dagas19.glasses.power

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import io.github.dagas19.glasses.core.lens.LensEvent

/** Hears from the system when the battery or the heat changes. It never asks by itself. */
class BatteryWatch(
    private val context: Context,
    private val battery: (LensEvent.Battery) -> Unit,
    private val severe: (Boolean) -> Unit,
) {
    private val manager = context.getSystemService(BatteryManager::class.java)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = battery(read(intent))
    }

    fun start() {
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        context.getSystemService(PowerManager::class.java).addThermalStatusListener(context.mainExecutor) {
            severe(it >= PowerManager.THERMAL_STATUS_SEVERE)
        }
    }

    fun counters(): Counters {
        val charge = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val current = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        return Counters(
            chargeUah = charge.takeIf { it > 0 },
            currentUa = current.takeIf { it != 0 && it != Int.MIN_VALUE },
            sentBytes = TrafficStats.getUidTxBytes(Process.myUid()),
            receivedBytes = TrafficStats.getUidRxBytes(Process.myUid()),
        )
    }

    private fun read(intent: Intent): LensEvent.Battery {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        return LensEvent.Battery(
            percent = level * 100 / scale,
            temp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f,
            charging = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
            atMs = SystemClock.elapsedRealtime(),
        )
    }
}
