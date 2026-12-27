package io.github.dagas19.glasses.net.line

import io.github.dagas19.glasses.core.link.HubEvent
import io.github.dagas19.glasses.core.link.HubEvent.LinkChanged
import io.github.dagas19.glasses.core.link.HubEvent.Message
import io.github.dagas19.glasses.core.link.HubEvent.SoundLost
import io.github.dagas19.glasses.core.link.Link
import io.github.dagas19.glasses.core.wire.Bye
import io.github.dagas19.glasses.core.wire.Frame
import io.github.dagas19.glasses.core.wire.Got
import io.github.dagas19.glasses.core.wire.Hello
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Pong
import io.github.dagas19.glasses.core.wire.State
import io.github.dagas19.glasses.core.wire.ToHub
import io.github.dagas19.glasses.core.wire.Welcome
import io.github.dagas19.glasses.core.wire.WireReader
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.ClassRule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.ServerSocket
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Real sockets on this computer, on a free port. Only the time is played. */
class PinnedHubLineTest {
    private val open = mutableListOf<AutoCloseable>()
    private val events = LinkedBlockingQueue<HubEvent>()
    private val time = PlayedTime()
    private val hello = Hello(listOf(1, 1), "g1", "test-key", "0.1.0", listOf("pcm16"), listOf(480, 640))

    private val threads = ConcurrentHashMap.newKeySet<String>()

    @After
    fun closeAll() {
        open.asReversed().forEach { it.close() }
        assertTrue("all events come on the one thread: $threads", threads.all { it == "hub-line" })
    }

    private fun hub(
        identity: KeyStore = right,
        address: String = "127.0.0.1",
        port: Int = 0,
        greeting: String? = """{"t":"welcome","v":1,"hub":"test","can":[]}""",
    ) = TestHub(identity, address, port, greeting).also { open += it }

    private fun line(port: Int, vararg addresses: String = arrayOf("127.0.0.1")): PinnedHubLine {
        val hub = PairedHub(addresses.toList(), port, right.fingerprint())
        val line = PinnedHubLine(hub, hello, time::now, time::after) {
            threads += Thread.currentThread().name
            events += it
        }
        open += AutoCloseable(line::close)
        return line
    }

    private fun next(): HubEvent = checkNotNull(events.poll(5, TimeUnit.SECONDS)) { "no event came" }

    private fun expectLinked() {
        do {
            val event = next()
        } while (event != LinkChanged(Link.CONNECTED))
        assertTrue((next() as Message).message is Welcome)
    }

    private fun TestHub.heard(): ToHub = WireReader.toHub(nextText())!!

    @Test
    fun `it says hello, then tells what the hub says`() {
        val hub = hub()
        line(hub.port)
        assertEquals(hello, hub.heard())
        assertEquals(LinkChanged(Link.SEARCHING), next())
        assertEquals(LinkChanged(Link.CONNECTED), next())
        assertEquals(Message(Welcome(1, "test", emptyList())), next())
    }

    @Test
    fun `every message that was ever released is still read`() {
        val hub = hub()
        line(hub.port)
        expectLinked()
        val socket = hub.nextSocket()
        val examples = File(System.getProperty("testdata"), "wire/v1/to-glasses").listFiles().orEmpty()
            .filter { it.name !in setOf("ping.json", "bye.json") }.map { it.readText() }
        socket.send("""{"t":"dance"}""")
        socket.send("no json")
        examples.forEach(socket::send)
        assertTrue(examples.size >= 10)
        examples.forEach { assertEquals(Message(WireReader.toGlasses(it)!!), next()) }
    }

    @Test
    fun `a spoken answer comes through, and a broken piece of it is skipped`() {
        val hub = hub()
        line(hub.port)
        expectLinked()
        val socket = hub.nextSocket()
        socket.send(byteArrayOf(1, 0, 3).toByteString())
        socket.send(Frame.sound(7, 0, shortArrayOf(5, -5)).toBytes().toByteString())
        socket.send(Frame.sound(7, 0, ShortArray(0)).toBytes().toByteString())
        val (first, end) = List(2) { next() as HubEvent.Sound }
        assertEquals(listOf(7, 7), listOf(first.number, end.number))
        assertEquals(listOf<Short>(5, -5), first.pcm.toList())
        assertTrue(end.pcm.isEmpty())
    }

    @Test
    fun `S3 a hub with another key is closed before hello`() {
        val stranger = hub(wrong)
        line(stranger.port)
        time.expect(500)
        assertEquals("not even the address of the line was asked for", 0, stranger.requests)
        assertNull(stranger.texts.poll())
        assertEquals(listOf(LinkChanged(Link.SEARCHING)), events.toList())
    }

    @Test
    fun `S3 a stranger who sends the hub's certificate along is closed before hello`() {
        val stranger = hub(wrong.withCertificateOf(right))
        line(stranger.port)
        time.expect(500)
        assertEquals(0, stranger.requests)
        assertNull(stranger.texts.poll())
    }

    @Test
    fun `S3 of two addresses the one with the right key wins, in any order`() {
        val real = hub(right, "127.0.0.1")
        val stranger = hub(wrong, "::1", real.port)
        line(real.port, "::1", "127.0.0.1")
        expectLinked()
        line(real.port, "127.0.0.1", "::1")
        expectLinked()
        assertEquals(0, stranger.requests)
        assertEquals(listOf(hello, hello), List(2) { real.heard() })
    }

    @Test
    fun `when the hub answers on two addresses it hears one hello`() {
        val one = hub(right, "127.0.0.1")
        val two = hub(right, "::1", one.port)
        line(one.port, "::1", "127.0.0.1")
        expectLinked()
        Thread.sleep(200)
        assertEquals(1, one.texts.size + two.texts.size)
    }

    @Test
    fun `it tries again after 0,5 1 2 5 10 30 60 s, and at once at a tap`() {
        val nobody = ServerSocket(0).use { it.localPort }
        val line = line(nobody)
        listOf(500L, 1_000, 2_000, 5_000, 10_000, 30_000, 60_000, 60_000).forEach {
            time.expect(it)
            time.pass(it)
        }
        time.expect(60_000)
        line.retryNow()
        time.expect(500)
    }

    @Test
    fun `after a drop it is back at once and says again what is still true`() {
        val hub = hub()
        val line = line(hub.port)
        expectLinked()
        assertEquals(hello, hub.heard())
        val listen = Listen(true, listOf("tl"), "en", "mic8")
        line.send(listen)
        assertEquals(listen, hub.heard())
        time.pass(PinnedHubLine.STEADY_MS)
        hub.nextSocket().close(1001, null)
        assertEquals(LinkChanged(Link.SEARCHING), next())
        expectLinked()
        assertEquals(hello, hub.heard())
        assertEquals(listen, hub.heard())
    }

    @Test
    fun `a new network changes nothing while there is a connection`() {
        val hub = hub()
        val line = line(hub.port)
        expectLinked()
        assertEquals(hello, hub.heard())
        line.retryNow()
        line.send(Got("card-7", "shown", 5))
        assertEquals(Got("card-7", "shown", 5), hub.heard())
        assertEquals(1, hub.requests)
        assertTrue(events.isEmpty())
    }

    @Test
    fun `after a Bye it asks again only after a minute`() {
        val hub = hub(greeting = """{"t":"bye","why":"wrong_key"}""")
        line(hub.port)
        assertEquals(LinkChanged(Link.SEARCHING), next())
        assertEquals(Message(Bye("wrong_key")), next())
        assertEquals(LinkChanged(Link.NOT_PAIRED), next())
        time.expect(PinnedHubLine.SILENT_MS)
        time.expect(60_000)
    }

    @Test
    fun `B6 pings are answered, and at rest no timer is shorter than a minute`() {
        val hub = hub()
        val line = line(hub.port)
        expectLinked()
        hub.heard()
        val state = State(false, 64, 34.5f, false)
        line.send(state)
        assertEquals(state, hub.heard())
        val socket = hub.nextSocket()
        time.asked.clear()
        repeat(10) {
            time.pass(60_000)
            socket.send("""{"t":"ping","ping":$it}""")
            assertEquals(Pong(time.now(), it), hub.heard())
        }
        assertTrue("${time.asked}", time.asked.isNotEmpty() && time.asked.all { it >= 60_000 })
    }

    @Test
    fun `a hub that is silent for too long is given up`() {
        val hub = hub()
        line(hub.port)
        expectLinked()
        time.pass(PinnedHubLine.SILENT_MS - 1)
        assertNull(events.poll(100, TimeUnit.MILLISECONDS))
        time.pass(1)
        assertEquals(LinkChanged(Link.SEARCHING), next())
        expectLinked()
    }

    @Test
    fun `in a talk a silent hub is given up much sooner, counted from the start of the talk`() {
        val hub = hub()
        val line = line(hub.port)
        expectLinked()
        hub.heard()
        time.pass(PinnedHubLine.SILENT_MS - 1)
        val listen = Listen(true, listOf("tl"), "en", "mic8")
        line.send(listen)
        assertEquals(listen, hub.heard())
        time.pass(PinnedHubLine.SILENT_IN_TALK_MS - 1)
        assertNull(events.poll(100, TimeUnit.MILLISECONDS))
        time.pass(1)
        assertEquals(LinkChanged(Link.SEARCHING), next())
        expectLinked()
    }

    @Test
    fun `on a slow line the oldest sound goes, and every sound arrives or is told as lost`() {
        val hub = hub().apply { hold = CountDownLatch(1) }
        val paired = PairedHub(listOf("127.0.0.1"), hub.port, right.fingerprint())
        val line = PinnedHubLine(paired, hello, time::now, out = events::add)
        open += AutoCloseable(line::close)
        expectLinked()
        val count = 10_000
        val cards = List(500) { Got("card-$it", "shown", 5) }
        val start = System.nanoTime()
        val main = thread { cards.forEach(line::send) }
        repeat(count) { line.sound(ShortArray(640), it * 40L) }
        main.join()
        assertTrue("nobody waited for the hub", System.nanoTime() - start < 3_000_000_000)
        hub.hold?.countDown()

        val arrived = mutableListOf<Long>()
        while (arrived.lastOrNull() != (count - 1) * 40L) {
            val bytes = checkNotNull(hub.sounds.poll(10, TimeUnit.SECONDS)) { "the sound stopped at ${arrived.lastOrNull()}" }
            arrived += Frame.read(bytes.toByteArray())!!.atMs
        }
        val gaps = events.filterIsInstance<SoundLost>()
        val lost = gaps.flatMap { it.fromMs until it.toMs step 40 }
        assertTrue("some was lost", lost.isNotEmpty())
        assertEquals(List(count) { it * 40L }, (arrived + lost).sorted())
        assertEquals("the newest 2 s are there", 50, arrived.count { it >= (count - 50) * 40L })
        assertEquals(listOf(hello) + cards, List(501) { hub.heard() })
    }

    /** A clock and timers that move only when a test says so. */
    private class PlayedTime {
        private val waiting = mutableListOf<Pair<Long, () -> Unit>>()
        private var now = 1_000L
        val asked = LinkedBlockingQueue<Long>()

        fun now(): Long = synchronized(this) { now }

        fun after(ms: Long, work: () -> Unit) {
            synchronized(this) { waiting += now + ms to work }
            asked += ms
        }

        fun pass(ms: Long) = synchronized(this) {
            now += ms
            val due = waiting.filter { it.first <= now }
            waiting -= due.toSet()
            due
        }.forEach { it.second() }

        /** The next timer that is set has to be this one. */
        fun expect(ms: Long) = assertEquals(ms, asked.poll(8, TimeUnit.SECONDS))
    }

    companion object {
        @ClassRule
        @JvmField
        val folder = TemporaryFolder()
        private lateinit var right: KeyStore
        private lateinit var wrong: KeyStore

        @BeforeClass
        @JvmStatic
        fun makeKeys() {
            right = newIdentity(folder.root, "right")
            wrong = newIdentity(folder.root, "wrong")
        }
    }
}
