package io.github.dagas19.glasses.core.wire

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** Every message from the glasses to the hub. [SerialName] is the `t` field. `at` = milliseconds on the glasses' clock. */
@Serializable
sealed interface ToHub

/** [v] = oldest and newest wire version the glasses speak. */
@Serializable
@SerialName("pair")
data class PairRequest(val v: List<Int>, val secret: String, val name: String) : ToHub

/** [lens] = width and height. [last] = id of the last line the glasses have, null when they have none. */
@Serializable
@SerialName("hello")
data class Hello(
    val v: List<Int>,
    val id: String,
    val key: String,
    val app: String,
    val can: List<String>,
    val lens: List<Int>,
    val last: Int? = null,
) : ToHub

/**
 * With [on] false the rest may be missing. [captions] false = only "Nova" is listened for, and no lines come back.
 * [nova] false = nobody listens for the name.
 */
@Serializable
@SerialName("listen")
data class Listen(
    val on: Boolean,
    val from: List<String> = emptyList(),
    val to: String? = null,
    val mic: String? = null,
    val captions: Boolean = true,
    val nova: Boolean = true,
) : ToHub

/**
 * Who spoke in the [ms] that start at [at]. [now] = the place that speaks, null when nobody does.
 * [share] = how much each place had of this time. [own] = it was the wearer.
 */
@Serializable
@SerialName("place")
data class Place(val at: Long, val ms: Int, val now: Int? = null, val share: Map<Int, Float>, val own: Boolean) : ToHub

/** Nobody has spoken since [at], for [ms] by now. */
@Serializable
@SerialName("quiet")
data class Quiet(val at: Long, val ms: Int) : ToHub

/** [battery] in percent, [temp] in degrees Celsius. */
@Serializable
@SerialName("state")
data class State(val display: Boolean, val battery: Int, val temp: Float, val charging: Boolean) : ToHub

/** For the spoken answer "nova-<id>" [how] is "spoken" when it was played to its end, and "stopped" when the wearer ended it. */
@Serializable
@SerialName("got")
data class Got(val id: String, val how: String, val at: Long) : ToHub

@Serializable
@SerialName("answer")
data class Answer(val id: String, val choice: String, val by: String) : ToHub

@Serializable
@SerialName("log")
data class Log(val at: Long, val what: String, val data: JsonObject) : ToHub

@Serializable
@SerialName("pong")
data class Pong(val at: Long, val ping: Int) : ToHub
