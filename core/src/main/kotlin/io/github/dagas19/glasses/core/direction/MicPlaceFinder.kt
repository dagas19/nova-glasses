package io.github.dagas19.glasses.core.direction

import io.github.dagas19.glasses.core.wire.Place
import kotlin.math.abs
import kotlin.math.exp

private const val HOP_MS = HOP * 1000 / RATE
private const val WINDOW_MS = WINDOW * 1000 / RATE
private const val TAG_WINDOWS = 100 / HOP_MS
private const val VOICE_LEVEL = 8f
private const val MIDDLE = 20f
private val KEEP = exp(-HOP_MS / 80f)

/**
 * Finds the places from the delays between the microphones at [mics] (two or more; two must sit left and right).
 * Microphones that cannot tell front from back give only left (-90), middle (0) or right (90) as the turn.
 *
 * Somebody speaks when the sound is [VOICE_LEVEL] dB over the steady noise of the room and one side stands out.
 * A new place needs that from the same side for 0.24 s. One tag without a place says that the talk has stopped.
 */
class MicPlaceFinder(private val mics: List<MicPlace>) : PlaceFinder {
    init {
        require(mics.size >= 2) { "Direction needs two microphones" }
    }

    /** The side scores in the room, smoothed over 80 ms. */
    internal val room = FloatArray(SIDES)

    private val allRound = mics.hearBehind()
    private val scores = SideScores(mics, front = !allRound)
    private val places = PlaceList()
    private val yaws = YawTrack()
    private val roomNow = FloatArray(SIDES)
    private var level = 0f

    private val rings = Array(mics.size) { FloatArray(WINDOW) }
    private var next = 0
    private var filled = 0
    private var expectedAt = 0L

    private val tagMap = FloatArray(SIDES)
    private var tagWindows = 0
    private var tagAt = 0L
    private var tagIndex = -1
    private var toldSpeaker = -1
    private val tags = mutableListOf<PlaceTag>()

    override fun sound(raw: Array<ShortArray>, atMs: Long) {
        require(raw.size == mics.size) { "${raw.size} microphones instead of ${mics.size}" }
        if (abs(atMs - expectedAt) > HOP_MS) {
            closeTag()
            filled = 0
        }
        val samples = raw[0].size
        for (i in 0 until samples) {
            for (mic in rings.indices) rings[mic][next] = raw[mic][i].toFloat()
            next = (next + 1) % WINDOW
            if (++filled == WINDOW) {
                window(atMs + (i + 1) * 1000L / RATE - WINDOW_MS)
                filled -= HOP
            }
        }
        expectedAt = atMs + samples * 1000L / RATE
    }

    override fun head(yaw: Float, atMs: Long) = yaws.add(yaw, atMs)

    override fun take(): List<PlaceTag> = tags.toList().also { tags.clear() }

    private fun window(startMs: Long) {
        scores.hear(rings, next)
        turnMap(scores.map, -yaws.at(startMs + WINDOW_MS / 2), roomNow)
        for (i in room.indices) room[i] = KEEP * room[i] + (1 - KEEP) * roomNow[i]
        level = KEEP * level + (1 - KEEP) * scores.level

        if (tagWindows == 0) tagAt = startMs + (WINDOW_MS - HOP_MS) / 2
        for (i in tagMap.indices) tagMap[i] += roomNow[i]
        tagWindows++
        val speaker = places.hear(room, voice = level > VOICE_LEVEL)
        if (speaker >= 0) tagIndex = speaker
        if (tagWindows == TAG_WINDOWS || (speaker >= 0 && places.id(speaker) != toldSpeaker)) closeTag()
    }

    private fun closeTag() {
        if (tagWindows == 0) return
        if (tagIndex >= 0 || toldSpeaker >= 0) tags += tag()
        toldSpeaker = if (tagIndex >= 0) places.id(tagIndex) else -1
        tagIndex = -1
        tagWindows = 0
        tagMap.fill(0f)
    }

    private fun tag(): PlaceTag {
        val ms = tagWindows * HOP_MS
        if (tagIndex < 0) return PlaceTag(Place(tagAt, ms, null, emptyMap(), own = false), turn = null)
        val share = (0 until places.count).associate { i ->
            places.id(i) to if (places.oneLobe(i, tagIndex)) 0f else (places.score(tagMap, i) / tagWindows).coerceAtLeast(0f)
        }
        return PlaceTag(Place(tagAt, ms, places.id(tagIndex), share, own = false), turn(places.angle(tagIndex)))
    }

    private fun turn(angle: Float): Float {
        val turn = wrap(angle - yaws.newest())
        return when {
            allRound -> turn
            turn > MIDDLE -> 90f
            turn < -MIDDLE -> -90f
            else -> 0f
        }
    }
}
