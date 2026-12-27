package io.github.dagas19.glasses.core.direction

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sign

private const val MOST_PLACES = 12
private const val SAME_PLACE = 14f
private const val SAME_VOICE = 7f
private const val NEAR = 6f
private const val NEW_AFTER = 240 / 20
private const val LOOK_BACK = NEW_AFTER * 3 / 2
private const val LEAST_SCORE = 0.035f
private const val SWITCH = 1.15f
private const val DRIFT_PULL = 0.05f

/** 10 degrees a minute: more than a gyroscope drifts, far less than a person walks. */
private const val MOST_DRIFT = 10f / 60 / 50

/** A voice that goes on takes its place along when it is this many degrees ahead of it. */
private const val LEASH = 4f
private const val VOICE_PULL = 0.2f
private const val VOICE_REST = 600 / 20
private const val VOICE_BACK = 1000 / 20
private const val ONE_LOBE = 10f

/** The places where people sit, as angles in the room, and which of them speaks now. */
internal class PlaceList {
    var count = 0
        private set

    private val ids = IntArray(MOST_PLACES)
    private val angles = FloatArray(MOST_PLACES)
    private val seen = IntArray(MOST_PLACES)
    private val lastHeard = LongArray(MOST_PLACES)
    private var given = 0
    private var last = -1

    /** How far the zero of the gyroscope has moved, learned from people who keep their seats. */
    private var drift = 0f
    private val map = FloatArray(SIDES)
    private val recent = FloatArray(LOOK_BACK) { Float.NaN }
    private var step = 0L

    /** The voice that goes on without a jump: its side, how long it has done so, and the place it belongs to. */
    private var voice = 0f
    private var voiceSteps = 0
    private var voiceHeard = -1_000L
    private var voicePlace = -1

    /** How many degrees the voice has taken its place along, more = to the right. */
    private var walked = 0f

    fun id(index: Int): Int = ids[index]

    /** The angle of a place in the room as the gyroscope sees it now. */
    fun angle(index: Int): Float = wrap(angles[index] + drift)

    /** How strongly [room] points at a place. */
    fun score(room: FloatArray, index: Int): Float = scoreAt(room, angle(index))

    /** Two places so near that one voice gives both the same score: somebody walks past the other. */
    fun oneLobe(a: Int, b: Int): Boolean = a != b && abs(wrap(angles[a] - angles[b])) < ONE_LOBE

    /** Takes the scores of one step in the room, gives the index of the place that speaks, or -1. */
    fun hear(room: FloatArray, voice: Boolean): Int {
        step++
        turnMap(room, drift, map)
        val peak = strongest()
        val clear = voice && map[peak] > LEAST_SCORE
        val angle = between(peak)
        recent[(step % LOOK_BACK).toInt()] = if (clear) angle else Float.NaN
        if (!clear) return -1
        if (goesOn(angle)) follow(angle) else place(angle)
        return speaker()
    }

    private fun strongest(): Int {
        var best = 0
        for (i in 1 until SIDES) if (map[i] > map[best]) best = i
        return best
    }

    private fun between(peak: Int): Float {
        val a = map[(peak + SIDES - 1) % SIDES]
        val b = map[peak]
        val c = map[(peak + 1) % SIDES]
        val bend = a - 2 * b + c
        return if (bend < 0) wrap(sideOf(peak) + STEP * 0.5f * (a - c) / bend) else sideOf(peak)
    }

    /**
     * True while the voice moves in small steps only. A jump is another voice, and counts once the first one rests.
     * Who walks may take a longer step the way he goes: between two words he gets on.
     */
    private fun goesOn(angle: Float): Boolean {
        val silent = step - voiceHeard
        val off = wrap(angle - voice)
        val longest = if (abs(walked) > SAME_VOICE && walked * off > 0) SAME_PLACE else SAME_VOICE
        if (abs(off) < longest && silent <= VOICE_BACK) {
            voice = wrap(voice + VOICE_PULL * off)
            voiceSteps++
            voiceHeard = step
        } else if (silent > VOICE_REST) {
            voice = angle
            voiceSteps = 1
            voiceHeard = step
            voicePlace = -1
            walked = 0f
        }
        return voiceHeard == step && voicePlace >= 0
    }

    private fun follow(angle: Float) {
        val off = wrap(voice - angles[voicePlace])
        if (voiceSteps > NEW_AFTER && abs(off) > LEASH) {
            val pull = off - LEASH * sign(off)
            walked += pull
            angles[voicePlace] = wrap(angles[voicePlace] + pull)
            seen[voicePlace]++
            lastHeard[voicePlace] = step
        } else {
            settle(voicePlace, angle)
        }
    }

    private fun place(angle: Float) {
        var near = -1
        for (i in 0 until count) {
            if (near < 0 || abs(wrap(angle - angles[i])) < abs(wrap(angle - angles[near]))) near = i
        }
        if (near < 0 || abs(wrap(angle - angles[near])) > SAME_PLACE) near = found(angle) else settle(near, angle)
        if (voiceHeard == step) voicePlace = near
    }

    private fun settle(index: Int, angle: Float) {
        val off = wrap(angle - angles[index])
        seen[index]++
        lastHeard[index] = step
        angles[index] = wrap(angles[index] + off * max(0.004f, 0.3f / seen[index]))
        drift = wrap(drift + (DRIFT_PULL * off).coerceIn(-MOST_DRIFT, MOST_DRIFT))
    }

    /** The index of the new place, or -1 when the voice has not been there long enough. */
    private fun found(angle: Float): Int {
        var times = 0
        var off = 0f
        for (other in recent) {
            val away = wrap(other - angle)
            if (abs(away) < SAME_VOICE) {
                times++
                off += away
            }
        }
        if (times < NEW_AFTER) return -1
        val index = if (count < MOST_PLACES) count++ else longestUnheard()
        ids[index] = ++given
        angles[index] = wrap(angle + off / times)
        seen[index] = 0
        lastHeard[index] = step
        return index
    }

    private fun longestUnheard(): Int {
        var oldest = 0
        for (i in 1 until count) if (lastHeard[i] < lastHeard[oldest]) oldest = i
        return oldest
    }

    private fun speaker(): Int {
        val now = if (voiceHeard == step) voicePlace else -1
        if (now >= 0 && last >= 0 && oneLobe(now, last)) last = now
        var best = -1
        for (i in 0 until count) {
            if (now >= 0 && oneLobe(now, i)) continue
            if (best < 0 || scoreAt(map, angles[i]) > scoreAt(map, angles[best])) best = i
        }
        if (best < 0) return -1
        val score = scoreAt(map, angles[best])
        if (score > LEAST_SCORE && (last < 0 || score > SWITCH * scoreAt(map, angles[last]))) last = best
        return last
    }

    private fun scoreAt(scores: FloatArray, angle: Float): Float {
        val middle = ((angle + 180) / STEP).toInt()
        var best = Float.NEGATIVE_INFINITY
        for (i in middle - 1..middle + 2) {
            val side = (i + SIDES) % SIDES
            if (abs(wrap(sideOf(side) - angle)) <= NEAR) best = max(best, scores[side])
        }
        return best
    }
}
