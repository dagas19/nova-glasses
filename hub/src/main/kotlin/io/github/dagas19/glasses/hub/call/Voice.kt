package io.github.dagas19.glasses.hub.call

import io.github.dagas19.glasses.core.wire.Frame
import io.github.dagas19.glasses.core.wire.FrameKind
import io.github.dagas19.glasses.net.engine.Waiting
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.UnsupportedAudioFileException

/** Turns text into sound, 16 kHz, one channel. */
interface Voice {
    /** Never waits. [done] is called once, from any thread, also after a cancel. It gets no samples when there is no sound. */
    fun say(text: String, done: (ShortArray) -> Unit): Waiting
}

/** For a computer without a voice. */
object NoVoice : Voice {
    override fun say(text: String, done: (ShortArray) -> Unit): Waiting {
        done(ShortArray(0))
        return Waiting {}
    }
}

/**
 * The voice of macOS. The text goes in through standard input, because everybody on the computer can see arguments.
 * `say` cannot write to a pipe, so the sound takes the way over a file.
 */
class MacVoice : Voice {
    override fun say(text: String, done: (ShortArray) -> Unit): Waiting {
        var file: File? = null
        val process = try {
            file = Files.createTempFile("nova-voice-", ".wav").toFile()
            ProcessBuilder(PROGRAM, "-o", "$file", "--file-format=WAVE", "--data-format=LEI16@16000")
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
        } catch (_: IOException) {
            file?.delete()
            return NoVoice.say(text, done)
        }
        process.onExit().orTimeout(LONGEST_S, TimeUnit.SECONDS).whenComplete { ended, _ ->
            process.destroy()
            val sound = if (ended?.exitValue() == 0) samplesOf(file) else ShortArray(0)
            file.delete()
            done(sound)
        }
        try {
            // `say` takes what stands in [[ ]] as an order.
            process.outputWriter(Charsets.UTF_8).use { it.write(text.replace(BRACKETS, " ")) }
        } catch (_: IOException) {
            // It ended already, and that is handled above.
        }
        return Waiting(process::destroy)
    }

    private fun samplesOf(file: File): ShortArray = try {
        AudioSystem.getAudioInputStream(file).use { Frame(FrameKind.SOUND_PCM, 0, 0, it.readAllBytes()).pcm() }
    } catch (_: IOException) {
        ShortArray(0)
    } catch (_: UnsupportedAudioFileException) {
        ShortArray(0)
    }

    companion object {
        private const val PROGRAM = "/usr/bin/say"
        private const val LONGEST_S = 20L
        private val BRACKETS = Regex("""[\[\]]""")

        fun isHere(): Boolean = Files.isExecutable(Path.of(PROGRAM))
    }
}
