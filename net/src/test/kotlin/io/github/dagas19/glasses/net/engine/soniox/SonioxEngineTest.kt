package io.github.dagas19.glasses.net.engine.soniox

import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.speech.EngineEvent.Failed
import io.github.dagas19.glasses.core.speech.EngineEvent.Finished
import io.github.dagas19.glasses.core.speech.EngineEvent.Words
import io.github.dagas19.glasses.core.speech.EngineSetup
import io.github.dagas19.glasses.core.speech.Word
import io.github.dagas19.glasses.core.speech.WordKind
import io.github.dagas19.glasses.net.engine.EngineTrouble
import io.github.dagas19.glasses.net.engine.HandWorker
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.PrintStream

class SonioxEngineTest {
    private val soniox = FakeSoniox()
    private val client = OkHttpClient()
    private val worker = HandWorker()
    private val heard = mutableListOf<EngineEvent>()
    private val engine = SonioxEngine(KEY, client, worker, soniox.url())

    @After
    fun stop() {
        client.dispatcher.cancelAll()
        client.dispatcher.executorService.shutdown()
        soniox.close()
    }

    private fun open() = engine.open(EngineSetup(listOf("tl", "en"), "en"), heard::add)

    private fun connection(number: Int): FakeSoniox.Connection {
        worker.until("connection $number with its first message") {
            soniox.connections.size >= number && soniox.connections[number - 1].texts.isNotEmpty()
        }
        return soniox.connections[number - 1]
    }

    private fun FakeSoniox.Connection.offerReconnect() {
        val before = pings.size
        say("""{"type":"reconnect","reconnect_token":"token-1","reconnect_url":"${soniox.url("?reconnect=true&r=abc")}"}""")
        worker.until("the first ping") { pings.size > before }
    }

    private fun FakeSoniox.Connection.takeUp(token: String, lastRequest: Int) {
        val before = pings.size
        say("""{"type":"reconnected","reconnect_token":"$token","last_request":$lastRequest}""")
        worker.until("a ping after the reconnect") { pings.size > before }
    }

    private fun FakeSoniox.Connection.pong(id: Int) = say("""{"type":"pong","id":$id}""")

    private fun FakeSoniox.Connection.word(seq: Int, text: String) =
        say("""{"tokens":[{"text":"$text","start_ms":0,"end_ms":40,"is_final":true}],"seq":$seq}""")

    /** A piece of 40 ms. All its samples have the value [number], so that it can be found again. */
    private fun piece(number: Int) = ShortArray(640) { number.toShort() }

    private fun texts() = heard.filterIsInstance<Words>().flatMap { it.words }.map { it.text }

    @Test
    fun `the start request asks for speaker marks, one-way translation and reconnect`() {
        open()
        val first = connection(1)

        assertEquals("Bearer $KEY", first.authorization)
        val expected = """
            {"model":"stt-rt-v6","audio_format":"pcm_s16le","sample_rate":16000,"num_channels":1,
            "language_hints":["tl","en"],"context":{"terms":["Nova"]},"enable_language_identification":true,"enable_speaker_diarization":true,
            "enable_endpoint_detection":false,"enable_reconnect":true,
            "translation":{"type":"one_way","target_language":"en"}}
        """
        assertEquals(Json.parseToJsonElement(expected), Json.parseToJsonElement(first.texts.first()))
    }

    @Test
    fun `a normal talk`() {
        val stream = open()
        val line = connection(1)
        line.offerReconnect()
        stream.sound(piece(-2), 7_000)
        worker.until("the sound") { line.sounds == listOf(-2) }

        line.say(
            """{"tokens":[
            {"text":"Kain","start_ms":10,"end_ms":20,"confidence":0.9,"is_final":true,"speaker":"1","translation_status":"original","language":"tl"},
            {"text":" na","start_ms":20,"end_ms":30,"is_final":false,"speaker":"1","translation_status":"original","language":"tl"},
            {"text":"Eat","is_final":true,"speaker":"1","translation_status":"translation","language":"en","source_language":"tl"},
            {"text":"Okay","start_ms":30,"end_ms":40,"is_final":true,"speaker":"2","translation_status":"none","language":"en"},
            {"text":"<end>","is_final":true}],
            "final_audio_proc_ms":20,"total_audio_proc_ms":40,"seq":1}""",
        )
        worker.until("the words") { heard.size == 1 }
        val words = listOf(
            Word("Kain", 7_010, 7_020, "1", true, WordKind.ORIGINAL, "tl"),
            Word("Eat", null, null, "1", true, WordKind.TRANSLATION, "en"),
            Word("Okay", 7_030, 7_040, "2", true, WordKind.AS_IS, "en"),
            Word(" na", 7_020, 7_030, "1", false, WordKind.ORIGINAL, "tl"),
        )
        assertEquals(Words(words), heard.last())

        stream.finishNow()
        stream.keepAlive()
        worker.until("both requests") { """{"type":"keepalive"}""" in line.texts }
        assertTrue("""{"type":"finalize"}""" in line.texts)

        line.say("""{"tokens":[{"text":"<fin>","is_final":true}],"seq":2}""")
        worker.until("the answer to finalize") { heard.size == 3 }
        assertEquals(listOf(Words(emptyList()), Finished), heard.drop(1))
    }

    @Test
    fun `a cut line comes back and nothing is lost or sent twice`() {
        val stream = open()
        val first = connection(1)
        first.offerReconnect()
        (1..3).forEach { stream.sound(piece(it), it * 40L) }
        worker.until("three pieces") { first.sounds.size == 3 }
        first.word(1, "one")
        worker.until("the first word") { texts() == listOf("one") }

        first.cut()
        val second = connection(2)
        assertEquals("reconnect=true&r=abc", second.query)
        assertEquals("Bearer $KEY", second.authorization)
        assertEquals("""{"type":"reconnect","reconnect_token":"token-1","last_seq":1}""", second.texts.single())

        stream.sound(piece(4), 160)
        stream.finishNow()
        worker.settle()
        assertEquals("nothing before the server's answer", 1, second.all.size)

        second.takeUp("token-2", lastRequest = 2)
        stream.sound(piece(5), 200)
        worker.until("the rest of the sound") { second.sounds.size == 3 }
        assertEquals(listOf(3, 4, 5), second.sounds)
        assertEquals("""{"type":"finalize"}""", second.all[3])
        second.word(2, "two")
        worker.until("the second word") { texts() == listOf("one", "two") }

        second.cut()
        val third = connection(3)
        assertEquals("""{"type":"reconnect","reconnect_token":"token-2","last_seq":2}""", third.texts.single())
        third.takeUp("token-3", lastRequest = 6)
        stream.sound(piece(6), 240)
        worker.until("only the new piece") { third.sounds.isNotEmpty() }
        assertEquals(listOf(6), third.sounds)
        assertTrue(heard.none { it is Failed })
    }

    @Test
    fun `sound a pong has confirmed is not kept`() {
        val stream = open()
        val first = connection(1)
        stream.sound(piece(1), 40)
        worker.until("the piece") { first.sounds.size == 1 }
        first.offerReconnect()
        first.pong(1)
        first.word(1, "after the pong")
        worker.until("the pong") { texts().isNotEmpty() }
        stream.sound(piece(2), 80)

        first.cut()
        val second = connection(2)
        second.takeUp("token-2", lastRequest = 0)
        assertEquals(listOf(2), second.sounds)
    }

    @Test
    fun `a silent line is found by its late pong and is never closed in the normal way`() {
        open()
        val first = connection(1)
        first.offerReconnect()
        first.pong(1)
        first.word(1, "alive")
        worker.until("the pong") { texts().isNotEmpty() }

        worker.forward(5_000)
        worker.until("the second ping") { first.pings.size == 2 }
        assertEquals(1, soniox.connections.size)
        worker.forward(5_000)
        connection(2).takeUp("token-2", lastRequest = 0)
        assertNull(first.closeCode)
    }

    @Test
    fun `when nobody answers, tries go on with the same token until the window closes`() {
        open()
        connection(1).offerReconnect()
        connection(1).cut()
        assertTrue("token-1" in connection(2).texts.single())
        worker.forward(5_500)
        assertTrue("token-1" in connection(3).texts.single())
        assertTrue(heard.isEmpty())

        worker.forward(20_000)
        assertEquals(listOf(Failed(EngineTrouble.OFFLINE, retry = true)), heard)
    }

    @Test
    fun `a refused reconnect ends this stream and a new one may work`() {
        open()
        connection(1).offerReconnect()
        connection(1).cut()
        connection(2).say("""{"tokens":[],"error_code":400,"error_type":"reconnect_failed","error_message":"The stream has ended. Start a new stream."}""")
        worker.until("the end") { heard.isNotEmpty() }
        assertEquals(listOf(Failed(EngineTrouble.OFFLINE, retry = true)), heard)
    }

    @Test
    fun `without an offer to reconnect a cut line ends the stream`() {
        val stream = open()
        val line = connection(1)
        line.word(1, "hello")
        worker.until("the word") { texts().isNotEmpty() }
        line.cut()
        worker.until("the end") { heard.size == 2 }
        assertEquals(Failed(EngineTrouble.OFFLINE, retry = true), heard.last())

        stream.sound(piece(1), 40)
        stream.finishNow()
        stream.close()
        worker.forward(60_000)
        assertEquals(2, heard.size)
        assertEquals(1, soniox.connections.size)
    }

    @Test
    fun `an engine that never answers is given up after ten seconds`() {
        open()
        connection(1)
        worker.forward(9_999)
        assertTrue(heard.isEmpty())
        worker.forward(1)
        assertEquals(listOf(Failed(EngineTrouble.OFFLINE, retry = true)), heard)
    }

    @Test
    fun `each error gets its code`() {
        val expected = listOf(
            Triple(400, "invalid_request", Failed(EngineTrouble.REFUSED, retry = false)),
            Triple(401, "unauthenticated", Failed(EngineTrouble.KEY, retry = false)),
            Triple(402, "organization_balance_exhausted", Failed(EngineTrouble.LIMIT, retry = false)),
            Triple(403, "permission_denied", Failed(EngineTrouble.KEY, retry = false)),
            Triple(408, "request_timeout", Failed(EngineTrouble.OFFLINE, retry = true)),
            Triple(413, "max_duration_reached", Failed(EngineTrouble.TOO_LONG, retry = true)),
            Triple(429, "limit_exceeded", Failed(EngineTrouble.BUSY, retry = true)),
            Triple(503, "service_unavailable", Failed(EngineTrouble.DOWN, retry = true)),
        )
        expected.forEachIndexed { i, (code, type, failed) ->
            heard.clear()
            open()
            connection(i + 1).say("""{"tokens":[],"error_code":$code,"error_type":"$type","error_message":"Something about your account"}""")
            worker.until("$code") { heard.isNotEmpty() }
            assertEquals("$code", listOf(failed), heard)
        }
    }

    @Test
    fun `after a pause the words are still on the glasses' clock`() {
        val stream = open()
        val line = connection(1)
        repeat(25) { stream.sound(piece(it), 10_000L + it * 40) }
        repeat(25) { stream.sound(piece(it), 95_000L + it * 40) }
        worker.until("the sound") { line.sounds.size == 50 }

        line.say("""{"tokens":[{"text":"one","start_ms":600,"end_ms":1000,"is_final":true},{"text":" two","start_ms":1200,"end_ms":1500,"is_final":true}],"seq":1}""")
        worker.until("the words") { heard.isNotEmpty() }
        val words = (heard.single() as Words).words
        assertEquals(listOf(10_600L to 11_000L, 95_200L to 95_500L), words.map { it.fromMs to it.toMs })
    }

    @Test
    fun `after close the last words still come, then the line ends`() {
        val stream = open()
        val line = connection(1)
        line.offerReconnect()
        stream.sound(piece(1), 40)
        stream.close()
        worker.until("the end mark") { "" in line.texts }
        line.word(1, "bye")
        line.say("""{"tokens":[],"finished":true,"seq":2}""")
        worker.until("a normal end") { line.closeCode == 1000 }
        assertEquals(listOf("bye"), texts())
        assertTrue(heard.none { it is Failed })
    }

    @Test
    fun `S1 the key is in no event, no message, no text and no exception`() {
        val console = ByteArrayOutputStream()
        val (outBefore, errBefore) = System.out to System.err
        PrintStream(console).let {
            System.setOut(it)
            System.setErr(it)
        }
        val seen = mutableListOf<String>()
        try {
            val stream = open()
            seen += listOf(engine, stream).map { it.toString() }
            connection(1).offerReconnect()
            connection(1).cut()
            connection(2).say("""{"tokens":[],"error_code":401,"error_type":"unauthenticated","error_message":"Incorrect API key provided: $KEY"}""")
            worker.until("the error") { heard.isNotEmpty() }
            seen += assertThrows(IllegalArgumentException::class.java) { SonioxEngine("$KEY\n", client, worker) }.stackTraceToString()
        } finally {
            System.setOut(outBefore)
            System.setErr(errBefore)
        }
        seen += heard.map { it.toString() }
        seen += soniox.connections.flatMap { it.texts }
        seen += console.toString()

        assertNotEquals(0, heard.size)
        seen.forEach { assertFalse(it, KEY in it) }
    }

    private companion object {
        const val KEY = "marked-test-key-7f3a"
    }
}
