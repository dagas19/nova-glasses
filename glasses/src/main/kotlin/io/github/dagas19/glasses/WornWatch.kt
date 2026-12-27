package io.github.dagas19.glasses

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Hears from the system when the glasses are put on or taken off, opened or folded. That these messages come is not
 * proven, so until the first one they count as worn, and each one goes to [log] as it is.
 */
class WornWatch(private val context: Context, private val worn: (Boolean) -> Unit, private val log: (JsonObject) -> Unit) {
    private val state = WornState()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val name = extras[intent.action] ?: return
            @Suppress("DEPRECATION") // Its type is not sure.
            val value = intent.extras?.get(name)
            log(buildJsonObject {
                put("name", name)
                put("value", value?.toString())
                put("type", value?.javaClass?.simpleName)
            })
            worn(state.now(name, value))
        }
    }

    fun start() {
        context.registerReceiver(receiver, IntentFilter().apply { extras.keys.forEach(::addAction) })
    }

    private companion object {
        val extras = mapOf(
            "com.rokid.sprite.ACTION_TAKE_STATUS_CHANGED" to "glasses_take_state",
            "com.rokid.sprite.ACTION_LEG_STATUS_CHANGED" to "glasses_leg_state",
        )
    }
}

/** Worn = on the head and open. What was never told counts as yes. */
class WornState {
    private val known = mutableMapOf<String, Boolean>()

    fun now(name: String, value: Any?): Boolean {
        if (value != null) known[name] = value.toString() == "1"
        return known.values.all { it }
    }
}
