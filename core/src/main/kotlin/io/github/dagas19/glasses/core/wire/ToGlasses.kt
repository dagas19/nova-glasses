package io.github.dagas19.glasses.core.wire

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** Every message from the hub to the glasses. [SerialName] is the `t` field. `at` = milliseconds on the glasses' clock. */
@Serializable
sealed interface ToGlasses

@Serializable
@SerialName("paired")
data class Paired(val id: String, val key: String) : ToGlasses

@Serializable
@SerialName("welcome")
data class Welcome(val v: Int, val hub: String, val can: List<String>) : ToGlasses

/**
 * One line of captions, always whole. [who] = id of a [Person], null when we are not sure ("?").
 * [src] = the original words, empty when they need no translation. [dst] = what to read; it only grows.
 * [at] = when its last word was spoken. [open] false = finished, it never changes again.
 */
@Serializable
@SerialName("line")
data class Line(
    val id: Int,
    val who: Int? = null,
    val src: String,
    val dst: String,
    val at: Long,
    val open: Boolean,
) : ToGlasses

@Serializable
@SerialName("who")
data class Who(val people: List<Person>) : ToGlasses

/** [place] is null when only the engine's mark tells this person apart. */
@Serializable
data class Person(val id: Int, val label: String, val place: Int? = null, val sure: Boolean)

@Serializable
@SerialName("put")
data class Put(val card: Card) : ToGlasses

/** [ttl] = seconds until the card goes away by itself. */
@Serializable
data class Card(
    val id: String,
    val kind: String,
    val title: String? = null,
    val text: String? = null,
    val priority: String,
    val ttl: Int,
)

/** [set] = the fields of the card that change. */
@Serializable
@SerialName("patch")
data class Patch(val id: String, val set: JsonObject) : ToGlasses

@Serializable
@SerialName("clear")
data class Clear(val id: String) : ToGlasses

/** Everything that is valid now. The glasses forget what is not in it. */
@Serializable
@SerialName("sync")
data class Sync(val people: List<Person>, val lines: List<Line>, val cards: List<Card>) : ToGlasses

/** Only the settings that change. */
@Serializable
@SerialName("set")
data class Settings(
    val captionSize: Int? = null,
    val pauseMs: Int? = null,
    val finalizeFloorMs: Int? = null,
) : ToGlasses

/** [say] = the sentence for the wearer. */
@Serializable
@SerialName("trouble")
data class Trouble(val what: String, val say: String) : ToGlasses

/** Somebody speaks and the engine works, also when no line comes because the wearer understands the words. */
@Serializable
@SerialName("hears")
data object Hears : ToGlasses

/** [temp] = whole degrees Celsius outside. */
@Serializable
@SerialName("weather")
data class Weather(val temp: Int) : ToGlasses

/**
 * One request to Nova, always whole. [ask] = what was heard. [say] = the answer so far; it only grows.
 * A failure is an answer too. The spoken answer comes beside it as sound frames with [id] as their number.
 */
@Serializable
@SerialName("nova")
data class Nova(val id: Int, val ask: String, val say: String, val done: Boolean) : ToGlasses

/**
 * The wearer said it instead of tapping. [what] = `translate` or `stop`, and for the picture `up`, `down`, `bigger`,
 * `smaller`, `brighter` or `darker`.
 */
@Serializable
@SerialName("do")
data class Do(val what: String) : ToGlasses

/**
 * How the glasses save power while they listen. The hub can change it, so each way can be measured in real use.
 * [awake] = the radio never rests while sound goes out. [together] = pieces of 40 ms that go out at once.
 * [mic] = the way to open the microphone that is tried first, null = the usual one.
 */
@Serializable
@SerialName("saving")
data class Saving(val awake: Boolean = false, val together: Int = 1, val mic: String? = null) : ToGlasses

@Serializable
@SerialName("ping")
data class Ping(val ping: Int) : ToGlasses

@Serializable
@SerialName("bye")
data class Bye(val why: String) : ToGlasses
