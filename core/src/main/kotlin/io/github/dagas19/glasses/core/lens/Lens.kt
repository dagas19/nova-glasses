package io.github.dagas19.glasses.core.lens

import io.github.dagas19.glasses.core.direction.PlaceTag
import io.github.dagas19.glasses.core.link.HubEvent
import io.github.dagas19.glasses.core.wire.ToHub

/** All screens and all moves. Events go in, effects and a picture come out. */
interface Lens {
    /** The caller carries out the effects, then draws [scene] if it is not equal to the one before. */
    fun on(e: LensEvent): List<LensEffect>

    fun scene(): Scene
}

enum class Move { TAP, DOUBLE_TAP, FORWARD, BACK, LONG_PRESS }

/** What happened. [atMs] = when, on the glasses' clock; it never goes back. */
sealed interface LensEvent {
    val atMs: Long

    /** Comes first, once: what [LensEffect.Save] kept, empty on the first run. */
    data class Started(val saved: Map<String, String>, override val atMs: Long) : LensEvent

    data class Moved(val move: Move, override val atMs: Long) : LensEvent

    data class FromHub(val event: HubEvent, override val atMs: Long) : LensEvent

    data class Heard(val tag: PlaceTag, override val atMs: Long) : LensEvent

    /** The microphone is open or closed now. [trouble] = why it could not open. */
    data class Microphone(val open: Boolean, val trouble: String?, override val atMs: Long) : LensEvent

    /** The system switched the display, or [LensEffect.LightUp] did. */
    data class Display(val on: Boolean, override val atMs: Long) : LensEvent

    /** [percent] = charge left, [temp] in degrees Celsius. */
    data class Battery(val percent: Int, val temp: Float, val charging: Boolean, override val atMs: Long) : LensEvent

    /** The glasses are on the head and open. */
    data class Worn(val on: Boolean, override val atMs: Long) : LensEvent

    /** The answer [id] of Nova begins to be heard, or ends: played to the end or stopped. */
    data class Speaking(val id: Int, val on: Boolean, override val atMs: Long) : LensEvent

    /** The time of day as the wearer reads it, like "09:14". */
    data class TimeOfDay(val text: String, override val atMs: Long) : LensEvent

    /** The time asked for with [LensEffect.TickAt] has come. */
    data class Tick(override val atMs: Long) : LensEvent
}

/** What the lens wants done. */
sealed interface LensEffect {
    data class Send(val message: ToHub) : LensEffect

    data class Microphone(val open: Boolean) : LensEffect

    /** Switch a dark display on. Nothing here switches it off. */
    data object LightUp : LensEffect

    /** Nobody wants to hear the answer [id] any more. Comes back as [LensEvent.Speaking] when it was heard. */
    data class StopSpeaking(val id: Int) : LensEffect

    /** [level] from 0 to 1. */
    data class Brightness(val level: Float) : LensEffect

    /** Keep this for the next start. */
    data class Save(val name: String, val value: String) : LensEffect

    /** Send one [LensEvent.Tick] at this time. It takes the place of the one asked for before; null = none. */
    data class TickAt(val atMs: Long?) : LensEffect
}
