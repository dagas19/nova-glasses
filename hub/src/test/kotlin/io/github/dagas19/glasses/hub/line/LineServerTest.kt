package io.github.dagas19.glasses.hub.line

import io.github.dagas19.glasses.core.fake.FakeTalkSession
import io.github.dagas19.glasses.core.link.HubEvent
import io.github.dagas19.glasses.core.link.Link
import io.github.dagas19.glasses.core.wire.Answer
import io.github.dagas19.glasses.core.wire.Bye
import io.github.dagas19.glasses.core.wire.Frame
import io.github.dagas19.glasses.core.wire.FrameKind
import io.github.dagas19.glasses.core.wire.Got
import io.github.dagas19.glasses.core.wire.Hello
import io.github.dagas19.glasses.core.wire.Line
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Log
import io.github.dagas19.glasses.core.wire.Nova
import io.github.dagas19.glasses.core.wire.Ping
import io.github.dagas19.glasses.core.wire.Place
import io.github.dagas19.glasses.core.wire.Pong
import io.github.dagas19.glasses.core.wire.Quiet
import io.github.dagas19.glasses.core.wire.State
import io.github.dagas19.glasses.core.wire.Sync
import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.core.wire.Welcome
import io.github.dagas19.glasses.core.wire.WireReader
import io.github.dagas19.glasses.core.wire.toJson
import io.github.dagas19.glasses.hub.LensLinks
import io.github.dagas19.glasses.hub.fake.FakeCards
import io.github.dagas19.glasses.hub.fake.FakeTimer
import io.github.dagas19.glasses.hub.fake.hubWithoutNova
import io.github.dagas19.glasses.hub.pairing.Pairing
import io.github.dagas19.glasses.hub.pairing.openPairing
import io.ktor.server.engine.EmbeddedServer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.ClassRule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Collections
import java.util.Properties
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/** Real sockets on this computer, on a free port. */
class LineServerTest {
    private val recorder = Recorder()
    private val time = HandTime()
    private val log: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val open = mutableListOf<AutoCloseable>()
    private lateinit var server: EmbeddedServer<*, *>

    private fun start(links: LensLinks): EmbeddedServer<*, *> = startLine(links, pairing, log::add, 0, time.line)

    @Before
    fun startServer() {
        server = start(recorder)
    }

    @After
    fun stopAll() {
        open.forEach { it.close() }
        server.stop(0, 500)
    }

    private fun glasses(key: String = pairKey) = Glasses(pairing, portOf(server), key).also { open += it }

    private fun visitor(slow: CountDownLatch? = null) = Visitor(portOf(server), slow).also { open += it }

    private fun linked() = visitor().also {
        it.say(hello(pairKey).toJson())
        assertTrue(it.next() is Welcome)
        eventually("the link") { recorder.links.isNotEmpty() }
    }

    @Test
    fun `glasses with the right key are linked`() {
        val glasses = glasses()
        assertEquals(Welcome(1, "hub", listOf("pcm16", "places", "text")), glasses.next<Welcome>())
        eventually("the link") { recorder.links.size == 1 }
        val link = recorder.links.single()
        assertEquals("g1" to false, link.id to link.local)

        val listen = Listen(true, listOf("tl"), "en", "mic8")
        glasses.line.send(listen)
        glasses.line.sound(shortArrayOf(1, -2, 3), 152_300)
        eventually("the sound") { recorder.sounds.size == 1 }
        assertEquals(listOf(listen), recorder.messages.toList())
        assertEquals(152_300L, recorder.sounds.single().first)
        assertArrayEquals(shortArrayOf(1, -2, 3), recorder.sounds.single().second)

        link.send(Line(1, 1, "", "Hello", 152_300, true))
        assertEquals("Hello", glasses.next<Line>().dst)
    }

    @Test
    fun `glasses with a wrong key are sent away`() {
        val glasses = glasses("0".repeat(64))
        assertEquals("wrong_key", glasses.next<Bye>().why)
        assertTrue(recorder.links.isEmpty())
        val links = glasses.events.filterIsInstance<HubEvent.LinkChanged>().map { it.link }
        assertFalse(Link.CONNECTED in links)
    }

    @Test
    fun `5 wrong tries close the address for a minute, linked glasses stay on`() {
        val inside = linked()
        repeat(5) { assertEquals(Bye("wrong_key"), visitor().ask(hello("wrong"))) }
        assertEquals(Bye("wait"), visitor().ask(hello(pairKey)))

        inside.say(Got("card-7", "shown", 5).toJson())
        eventually("a message of the linked glasses") { recorder.messages.size == 1 }
        assertTrue(recorder.gone.isEmpty())

        time.pass(59_999)
        assertEquals(Bye("wait"), visitor().ask(hello(pairKey)))
        time.pass(1)
        assertTrue(visitor().ask(hello(pairKey)) is Welcome)
    }

    @Test
    fun `what is no hello counts as a wrong try`() {
        listOf("no json", "[1]", """{"t":"hello"}""", """{"t":"dance"}""", example("pair")).forEach {
            val visitor = visitor()
            visitor.say(it)
            assertEquals(Bye("wrong_key"), visitor.next())
        }
        assertEquals(Bye("wait"), visitor().ask(hello(pairKey)))
        assertTrue(recorder.links.isEmpty())
    }

    @Test
    fun `the hub says which side is too old`() {
        assertEquals(Bye("update_glasses"), visitor().ask(hello(pairKey).copy(v = listOf(0, 0))))
        assertEquals(Bye("update_hub"), visitor().ask(hello(pairKey).copy(v = listOf(2, 3))))
        assertEquals(1, (visitor().ask(hello(pairKey).copy(v = listOf(1, 9))) as Welcome).v)
    }

    @Test
    fun `a visitor who says nothing has to leave`() {
        val visitor = visitor()
        eventually("the wait for his hello") { time.left() == listOf(10_000L) }
        time.pass(10_000)
        eventually("cut off", isTrue = visitor::isCutOff)
        assertTrue(recorder.links.isEmpty())
    }

    @Test
    fun `only 20 visitors may stand at the door, those inside do not count`() {
        val inside = linked()
        eventually("the first ping") { time.left() == listOf(15_000L) }
        repeat(20) { visitor() }
        eventually("all of them wait") { time.left().size == 21 }
        eventually("one more is cut off", isTrue = visitor()::isCutOff)

        time.pass(10_000)
        eventually("the door is free again") { time.left().size == 1 }
        assertTrue(visitor().ask(hello(pairKey)) is Welcome)
        assertFalse(inside.isCutOff())
    }

    @Test
    fun `every message that was ever released is still read`() {
        val names = listOf("listen", "place", "quiet", "got", "answer", "state", "log", "pong", "pair")
        assertEquals(names.toSet() + "hello", examples.list().orEmpty().map { it.removeSuffix(".json") }.toSet())
        val released = pairingFor("g1", "<this pair's key>")
        server.stop(0, 500)
        server = startLine(recorder, released, log::add, 0, time.line)

        val old = visitor()
        old.say(example("hello"))
        assertTrue(old.next() is Welcome)
        names.forEach { old.say(example(it)) }
        old.say(Frame(FrameKind.SOUND_PCM, 3805, 152_300, ByteArray(1_280)))
        eventually("the sound") { recorder.sounds.isNotEmpty() }
        assertEquals(
            listOf(Listen::class, Place::class, Quiet::class, Got::class, Answer::class),
            recorder.messages.map { it::class },
        )
        assertEquals(640, recorder.sounds.single().second.size)
        assertTrue(log.toString(), log.any { "battery 64 %" in it } && log.any { "key at 153200 code=66" in it })
        assertFalse(log.any { "broken" in it })
    }

    @Test
    fun `S6 no word that was said gets into the log`() {
        val visitor = linked()
        visitor.say(Log(1, "said mango", JsonObject(mapOf("mango tree" to JsonPrimitive("mango")))).toJson())
        visitor.say("""{"t":"log","at":2,"what":"key","data":{"a":mango,"b":7,"c":{"d":"mango"},"e":["mango"]}}""")
        visitor.say("""{"t":"answer","id":"mango""")
        visitor.say(Answer("mango", "mango", "tap").toJson())
        visitor.say(State(true, 64, 34.5f, false).toJson())
        eventually("the last message") { log.any { "battery" in it } }
        assertFalse(log.toString(), log.any { "mango" in it })
        assertFalse(log.toString(), log.any { pairKey in it })
        assertTrue(log.toString(), log.any { "b=7" in it } && log.any { "broken" in it })
    }

    @Test
    fun `the log shows the loudness and what the glasses say about being worn, and no other text`() {
        val visitor = linked()
        visitor.say("""{"t":"log","at":1,"what":"worn","data":{"name":"glasses_take_state","value":"1","type":"Integer","b":"mango"}}""")
        visitor.say("""{"t":"log","at":2,"what":"mic","data":{"levels":[812,0,30],"sent":240,"name":"mango"}}""")
        visitor.say("""{"t":"log","at":3,"what":"mic","data":{"levels":[812,"mango"],"value":"mango","sent":1}}""")
        eventually("the last one") { log.any { "at 3" in it } }
        assertEquals(
            listOf(
                """g1: worn at 1 name="glasses_take_state", value="1", type="Integer"""",
                "g1: mic at 2 levels=[812, 0, 30], sent=240.0",
                "g1: mic at 3 sent=1.0",
            ),
            log.takeLast(3),
        )
    }

    @Test
    fun `the log shows why the app failed, in one row that cannot steer a terminal`() {
        val visitor = linked()
        val text = JsonPrimitive("java.lang.Error\n\tat Ear.kt:7\u001b[2J\u009b2J")
        visitor.say(Log(5, "crash", JsonObject(mapOf("text" to text))).toJson())
        eventually("the crash") { log.any { "crash" in it } }
        val row = log.single { "crash" in it }
        assertTrue(row, "java.lang.Error" in row && "at Ear.kt:7" in row)
        assertTrue(row, row.all { it in ' '..'~' })
    }

    @Test
    fun `in a talk the hub pings every 5 s, and two silent pings are the end`() {
        val visitor = linked()
        eventually("the first ping") { visitor.pings.size == 1 && time.left() == listOf(15_000L) }
        val listen = Listen(true, listOf("tl"), "en", "mic8")
        visitor.say(listen.copy(captions = false).toJson())
        eventually("the message") { recorder.messages.size == 1 }
        assertEquals("listening for the name alone needs no fast pings", listOf(15_000L), time.left())
        visitor.say(listen.toJson())
        eventually("a ping at once") { visitor.pings.size == 2 && time.left() == listOf(5_000L) }
        time.pass(5_000)
        eventually("a second chance") { visitor.pings.size == 3 && time.left() == listOf(5_000L) }
        assertTrue(recorder.gone.isEmpty())
        time.pass(5_000)
        eventually("gone") { recorder.gone == recorder.links }
    }

    @Test
    fun `B6 the hub pings every 15 s, with the display off every 60 s`() {
        val visitor = linked()
        // The second message only shows when the hub has read the pong.
        fun answer() {
            val before = recorder.messages.size
            visitor.say(Pong(1, visitor.pings.last()).toJson())
            visitor.say(Got("card-7", "shown", 5).toJson())
            eventually("the answer") { recorder.messages.size > before }
        }
        eventually("the first ping") { visitor.pings.size == 1 && time.left() == listOf(15_000L) }
        answer()
        time.pass(15_000)
        eventually("the second ping") { visitor.pings.size == 2 && time.left() == listOf(15_000L) }

        visitor.say(State(false, 64, 34.5f, false).toJson())
        eventually("a ping at once") { visitor.pings.size == 3 && time.left() == listOf(60_000L) }
        answer()
        time.pass(59_999)
        assertEquals(3, visitor.pings.size)
        time.pass(1)
        eventually("the ping after a minute") { visitor.pings.size == 4 && time.left() == listOf(60_000L) }
        assertTrue(recorder.gone.isEmpty())
    }

    @Test
    fun `glasses that do not answer are gone, also when they never say goodbye`() {
        val visitor = linked()
        eventually("the first ping") { visitor.pings.size == 1 && time.left() == listOf(15_000L) }
        time.pass(15_000)
        eventually("gone") { recorder.gone == recorder.links }
        eventually("cut off", isTrue = visitor::isCutOff)
    }

    @Test
    fun `after a Bye the link closes and nothing more is heard`() {
        val visitor = linked()
        recorder.links.single().send(Bye("replaced"))
        recorder.links.single().send(Line(1, 1, "", "Hello", 5, true))
        assertEquals(Bye("replaced"), visitor.next())
        eventually("gone") { recorder.gone == recorder.links }
        visitor.say(Got("card-7", "shown", 5).toJson())
        eventually("cut off", isTrue = visitor::isCutOff)
        assertTrue(recorder.messages.isEmpty())
    }

    @Test
    fun `on a slow line send never waits and only the newest of a line arrives`() {
        val held = CountDownLatch(1)
        val visitor = visitor(slow = held)
        visitor.say(hello(pairKey).toJson())
        eventually("the link") { recorder.links.size == 1 }
        val link = recorder.links.single()
        val long = "word ".repeat(2_000)

        val start = System.nanoTime()
        repeat(5_000) { link.send(Line(1, 1, "", "$long$it", 5, true)) }
        link.send(Line(1, 1, "", "the end", 5, open = false))
        assertTrue("50 MB were handed over without a wait", System.nanoTime() - start < 3_000_000_000)

        held.countDown()
        eventually("the newest") { visitor.lines.lastOrNull()?.dst == "the end" }
        assertTrue("${visitor.lines.size} of 5001 arrived", visitor.lines.size < 2_500)
    }

    @Test
    fun `an answer is heard after its text, and never more than 2 seconds are on the way`() {
        val visitor = linked()
        val link = recorder.links.single()
        val piece = ShortArray(1_280) { 5 }
        link.send(Nova(7, "", "", false))
        repeat(100) { link.sound(7, piece) }
        eventually("2 seconds of sound") { visitor.sounds.size == 25 && time.left().size == 2 }
        assertEquals(Nova(7, "", "", false), visitor.next())
        val first = Frame.read(visitor.sounds.first())!!
        assertEquals(listOf<Any>(FrameKind.SOUND_PCM, 7, 0L), listOf(first.kind, first.number, first.atMs))
        assertArrayEquals(piece, first.pcm())

        link.send(Nova(7, "", "Noon.", true))
        assertEquals(Nova(7, "", "Noon.", true), visitor.next())
        assertEquals(25, visitor.sounds.size)
        time.pass(80)
        eventually("one more piece") { visitor.sounds.size == 26 }

        link.send(Nova(8, "", "", false))
        link.sound(7, piece)
        link.sound(8, ShortArray(0))
        time.pass(80)
        eventually("the end of the new answer") { Frame.read(visitor.sounds.last())!!.number == 8 }
        assertEquals(27, visitor.sounds.size)
        assertEquals(Frame.HEAD, visitor.sounds.last().size)
    }

    @Test
    fun `glasses that drop come back to the same talk`() {
        val timer = FakeTimer()
        val sessions = Collections.synchronizedList(mutableListOf<FakeTalkSession>())
        val hub = hubWithoutNova(FakeCards(), timer) { out -> FakeTalkSession(out).also { sessions += it } }
        server.stop(0, 500)
        server = start(hub)
        val glasses = glasses()
        assertEquals(emptyList<Line>(), glasses.next<Sync>().lines)
        val listen = Listen(true, listOf("tl"), "en", "mic8")
        glasses.line.send(listen)
        eventually("listening") { sessions.single().listens.size == 1 }
        val line = Line(1, 1, "", "Hello", 5, true)
        sessions.single().say(line)
        assertEquals(line, glasses.next<Line>())

        val port = portOf(server)
        server.stop(0, 500)
        server = startLine(hub, pairing, log::add, port, time.line)
        assertEquals(listOf(line), glasses.next<Sync>().lines)
        eventually("listening again") { sessions.single().listens == listOf(listen, listen) }
        assertFalse(sessions.single().closed)
    }

    /** A bare WebSocket that trusts everybody: it plays glasses that behave badly, and strangers. */
    private class Visitor(port: Int, private val slow: CountDownLatch?) : WebSocketListener(), AutoCloseable {
        private val told = LinkedBlockingQueue<ToGlasses>()
        val pings: MutableList<Int> = Collections.synchronizedList(mutableListOf())
        val lines: MutableList<Line> = Collections.synchronizedList(mutableListOf())
        val sounds: MutableList<ByteArray> = Collections.synchronizedList(mutableListOf())

        @Volatile
        private var over = false
        private val client = OkHttpClient.Builder()
            .sslSocketFactory(trustsAll.first.socketFactory, trustsAll.second).hostnameVerifier { _, _ -> true }.build()
        private val socket = client.newWebSocket(Request.Builder().url("https://127.0.0.1:$port/line").build(), this)

        fun say(text: String) = socket.send(text)

        fun say(frame: Frame) = socket.send(frame.toBytes().toByteString())

        fun ask(hello: Hello): ToGlasses {
            say(hello.toJson())
            return next()
        }

        fun next(): ToGlasses = checkNotNull(told.poll(5, TimeUnit.SECONDS)) { "no message came" }

        override fun onMessage(webSocket: WebSocket, text: String) {
            slow?.await()
            when (val m = WireReader.toGlasses(text)!!) {
                is Ping -> pings += m.ping
                is Line -> lines += m
                else -> told += m
            }
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            sounds += bytes.toByteArray()
        }

        /** It never answers a close, so the hub has to cut the connection by itself. Only writing shows that. */
        fun isCutOff(): Boolean {
            say("still here")
            return over
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            over = true
        }

        override fun close() {
            slow?.countDown()
            socket.cancel()
            client.dispatcher.executorService.shutdown()
        }
    }

    companion object {
        @ClassRule
        @JvmField
        val folder = TemporaryFolder()
        private lateinit var pairing: Pairing
        private lateinit var pairKey: String
        private val examples = File(System.getProperty("testdata"), "wire/v1/to-hub")

        private fun example(name: String) = File(examples, "$name.json").readText()

        private fun pairingFor(id: String, key: String): Pairing {
            val hash = MessageDigest.getInstance("SHA-256").digest(key.encodeToByteArray())
            return Pairing(pairing.certificate, mapOf(id to hash.toHexString()))
        }

        @BeforeClass
        @JvmStatic
        fun pair() {
            pairing = openPairing(folder.root, 0, listOf("127.0.0.1"))
            val written = Properties().apply { File(folder.root, "pairing.properties").inputStream().use(::load) }
            pairKey = written.getProperty("key")
        }

        private val trustsAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }.let { all ->
            SSLContext.getInstance("TLS").apply { init(null, arrayOf(all), SecureRandom()) } to all
        }
    }
}
