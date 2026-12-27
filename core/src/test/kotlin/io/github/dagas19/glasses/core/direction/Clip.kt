package io.github.dagas19.glasses.core.direction

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

const val START_MS = 5_000L
private const val WAV_HEAD = 44

/** What the Python model of the same method makes of the same samples. */
@Serializable
data class Reference(val near: Float?, val right: Float?, val people: Int)

/** [sideEach20Ms] = where the only voice of that window comes from, null for no voice or several. */
@Serializable
data class Truth(
    val mics: List<List<Float>>,
    val yawEach10Ms: List<Float>,
    val sideEach20Ms: List<Float?>,
) {
    fun yawAt(ms: Long): Float = yawEach10Ms[(ms / 10).toInt().coerceIn(yawEach10Ms.indices)]
}

/** Four modelled microphones with computed voices, made by testdata/direction/make.py. */
class Clip(val truth: Truth, val model: Reference, val channels: Array<ShortArray>) {
    val mics = truth.mics.map { (x, y, z) -> MicPlace(x, y, z) }

    fun with(sound: Array<ShortArray>) = Clip(truth, model, sound)

    fun only(vararg wanted: Int) =
        Clip(truth.copy(mics = wanted.map { truth.mics[it] }), model, Array(wanted.size) { channels[wanted[it]] })

    companion object {
        fun read(folder: File, name: String): Clip {
            val bytes = ByteBuffer.wrap(File(folder, "$name.wav").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            val count = bytes.getShort(22).toInt()
            val samples = (bytes.capacity() - WAV_HEAD) / 2 / count
            val channels = Array(count) { mic -> ShortArray(samples) { bytes.getShort(WAV_HEAD + 2 * (it * count + mic)) } }
            val models = Json.decodeFromString<Map<String, Reference>>(File(folder, "finder-py.json").readText())
            return Clip(Json.decodeFromString<Truth>(File(folder, "$name.json").readText()), models.getValue(name), channels)
        }

        fun read(name: String): Clip = read(File(System.getProperty("testdata"), "direction"), name)
    }
}

/** [near] = windows with one voice whose strongest side is within 15 degrees. [right] = those given to the right person. */
class Heard(clip: Clip) {
    val tags = mutableListOf<PlaceTag>()
    val takenAt = mutableListOf<Long>()
    val near: Float
    val right: Float
    val tagged: Float
    val people: Int

    init {
        val finder = MicPlaceFinder(clip.mics)
        val sides = clip.truth.sideEach20Ms
        var good = 0
        for (piece in 0 until clip.channels[0].size / HOP) {
            val at = piece * 20L
            for (ms in at until at + 20 step 10) finder.head(clip.truth.yawAt(ms), START_MS + ms)
            finder.sound(Array(clip.channels.size) { clip.channels[it].copyOfRange(piece * HOP, (piece + 1) * HOP) }, START_MS + at)
            finder.take().forEach {
                tags += it
                takenAt += START_MS + at + 20
            }
            val side = sides.getOrNull(piece - 3) ?: continue
            if (abs(wrap(sideOf(finder.room.indices.maxBy { finder.room[it] }) - side)) <= 15) good++
        }
        val voiced = sides.indices.filter { sides[it] != null }
        near = good.toFloat() / voiced.size
        people = tags.mapNotNull { it.place.now }.distinct().size

        val picks = voiced.mapNotNull { window -> winner(START_MS + 22 + window / 5 * 100)?.let { it to sides[window]!! } }
        tagged = picks.size.toFloat() / voiced.size
        right = picks.groupBy({ it.first }, { it.second }).values
            .sumOf { truths -> truths.groupingBy { it }.eachCount().values.max() }.toFloat() / picks.size
    }

    /** The place with most of the 100 ms from [from] on: the model votes in the same steps, our tags may be shorter. */
    private fun winner(from: Long): Int? {
        val votes = mutableMapOf<Int, Float>()
        for (place in tags.map { it.place }) {
            val ms = minOf(from + 100, place.at + place.ms) - maxOf(from, place.at)
            if (ms > 0) place.share.forEach { (id, share) -> votes[id] = (votes[id] ?: 0f) + share * ms }
        }
        return votes.maxByOrNull { it.value }?.key
    }
}
