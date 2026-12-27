package io.github.dagas19.glasses.net.session

import io.github.dagas19.glasses.core.fake.FakeEngine
import io.github.dagas19.glasses.core.fake.FakeLineBuilder
import io.github.dagas19.glasses.core.fake.SavedAnswer
import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.speech.EngineSetup
import io.github.dagas19.glasses.core.speech.Word
import io.github.dagas19.glasses.core.speech.WordKind
import io.github.dagas19.glasses.core.wire.Hears
import io.github.dagas19.glasses.core.wire.Line
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Place
import io.github.dagas19.glasses.core.wire.Quiet
import io.github.dagas19.glasses.core.wire.Settings
import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.core.wire.Trouble
import io.github.dagas19.glasses.net.engine.EngineTrouble
import io.github.dagas19.glasses.net.engine.HandWorker
import io.github.dagas19.glasses.net.engine.replay.ReplayEngine
import io.github.dagas19.glasses.net.engine.replay.SavedTalk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EngineTalkSessionTest {
    private val worker = HandWorker()
    private val lines = FakeLineBuilder()
    private val told = mutableListOf<ToGlasses>()
    private val on = Listen(true, listOf("tl", "en"), "en", "mic8")

    private fun word(text: String) = EngineEvent.Words(listOf(Word(text, 0, 40, "1", true, WordKind.ORIGINAL, "tl")))

    private fun session(engine: FakeEngine) = EngineTalkSession(engine, lines, worker, worker, told::add)

    private fun EngineTalkSession.hears(atMs: Long = 0) {
        sound(ShortArray(640), atMs)
        worker.settle()
    }

    private fun EngineTalkSession.speaks(place: Int?, own: Boolean = false) {
        place(Place(worker(), 100, place, emptyMap(), own))
        worker.settle()
    }

    private fun EngineTalkSession.isQuiet(at: Long, ms: Int) {
        quiet(Quiet(at, ms))
        worker.settle()
    }

    private fun troubles() = told.filterIsInstance<Trouble>().map { it.what }

    @Test
    fun `listening opens one stream and stopping closes it`() {
        val engine = FakeEngine(emptyList())
        val session = session(engine)
        session.hears()
        assertTrue(engine.streams.isEmpty())

        session.listen(on)
        session.listen(on)
        session.hears(40)
        assertEquals(EngineSetup(listOf("tl", "en"), "en", "mic8"), engine.streams.single().setup)
        assertEquals(listOf(40L), engine.streams.single().soundTimes)

        session.listen(Listen(false))
        session.hears(80)
        assertTrue(engine.streams.single().closed)

        session.listen(on.copy(from = listOf("no")))
        worker.settle()
        assertEquals(EngineSetup(listOf("no"), "en", "mic8"), engine.streams[1].setup)
        assertTrue(told.isEmpty())
    }

    @Test
    fun `without captions the words are heard but give no lines, and captions go on with the same stream`() {
        val engine = FakeEngine(listOf(SavedAnswer(40, word("Nova")), SavedAnswer(80, word("isa"))))
        val heard = mutableListOf<EngineEvent.Words>()
        val session = EngineTalkSession(engine, lines, worker, worker, told::add, heard::add)
        session.listen(on.copy(captions = false))
        session.hears(40)
        assertEquals(listOf(word("Nova")), heard)
        assertTrue(lines.words.isEmpty())
        assertEquals(0, lines.talks)

        session.listen(on)
        session.hears(80)
        assertEquals(2, heard.size)
        assertEquals(1, lines.words.size)
        assertEquals(1, lines.talks)
        assertFalse(engine.streams.single().closed)
    }

    @Test
    fun `after the captions are switched off the last words still give a line`() {
        val engine = FakeEngine(listOf(SavedAnswer(80, word("dalawa"))), rest = word("isa"))
        val session = session(engine)
        session.listen(on)
        session.hears(40)
        session.listen(on.copy(captions = false))
        worker.forward(500)
        session.hears(80)
        assertEquals(1, engine.streams.single().finishes)
        assertEquals(listOf("isa"), lines.words.flatMap { it.words }.map { it.text })
    }

    @Test
    fun `what was said before the captions started gives no line, also when its translation comes late`() {
        fun said(text: String, toMs: Long?, kind: WordKind) = Word(text, toMs?.minus(40), toMs, "1", true, kind, "tl")
        val late = EngineEvent.Words(
            listOf(
                said("Nova, translate.", 900, WordKind.ORIGINAL),
                said("Nova, translate.", null, WordKind.TRANSLATION),
                said("Oo", 1_200, WordKind.ORIGINAL),
                said("Yes", null, WordKind.TRANSLATION),
            ),
        )
        val session = session(FakeEngine(listOf(SavedAnswer(1_300, late))))
        session.listen(on.copy(captions = false))
        session.hears(1_000)
        session.listen(on)
        session.hears(1_300)
        assertEquals(listOf("Oo", "Yes"), lines.words.flatMap { it.words }.map { it.text })
    }

    @Test
    fun `the last words are not waited for longer than 3 s`() {
        val engine = FakeEngine(listOf(SavedAnswer(80, word("isa")), SavedAnswer(120, word("dalawa"))))
        val session = session(engine)
        session.listen(on)
        session.speaks(1)
        session.speaks(2)
        session.listen(on.copy(captions = false))
        session.hears(80)
        worker.forward(3_000)
        session.hears(120)
        assertEquals(listOf("isa"), lines.words.flatMap { it.words }.map { it.text })
    }

    @Test
    fun `words are told as a sign of life, at most every 5 s, and at once after a trouble`() {
        val engine = FakeEngine(listOf(SavedAnswer(40, word("Oo")), SavedAnswer(80, word("Oo")), SavedAnswer(120, word("Oo"))))
        val session = session(engine)
        session.listen(on)
        session.hears(40)
        session.hears(80)
        assertEquals(1, told.count { it == Hears })
        worker.forward(5_000)
        session.hears(120)
        assertEquals(2, told.count { it == Hears })

        worker.forward(120_000)
        session.listen(on.copy(captions = false))
        session.hears(40)
        assertEquals(listOf(Trouble("engine_quiet", "Nobody has spoken for 2 minutes. Translation goes on when somebody speaks."), Hears), told.takeLast(2))
    }

    @Test
    fun `a trouble that lasts is told again when the captions start`() {
        val engine = FakeEngine(listOf(SavedAnswer(0, EngineEvent.Failed(EngineTrouble.BUSY, retry = true))))
        val session = session(engine)
        session.listen(on.copy(captions = false))
        session.hears()
        worker.forward(500)
        session.listen(on)
        session.hears()
        assertEquals(List(2) { "engine_busy" }, troubles())
    }

    @Test
    fun `another language to read opens a new stream, no language is told`() {
        val engine = FakeEngine(emptyList())
        val session = session(engine)
        session.listen(on)
        session.listen(on.copy(to = "lt"))
        session.listen(Listen(true))
        worker.settle()

        assertEquals(listOf(true, false), engine.streams.map { it.closed })
        assertEquals(listOf("no_language"), troubles())
    }

    @Test
    fun `a new talk forgets the old one, but not after another language, an error or a long quiet`() {
        val engine = FakeEngine(listOf(SavedAnswer(40, EngineEvent.Failed(EngineTrouble.OFFLINE, retry = true))))
        val session = session(engine)
        session.listen(on)
        session.listen(on.copy(to = "lt"))
        session.hears(40)
        worker.forward(500)
        assertEquals(3, engine.streams.size)
        worker.forward(120_000)
        session.hears(0)
        assertEquals(4, engine.streams.size)
        assertEquals(1, lines.talks)

        session.listen(Listen(false))
        session.listen(on)
        worker.settle()
        assertEquals(2, lines.talks)
    }

    @Test
    fun `words and places go to the line builder and its messages come out`() {
        val session = session(FakeEngine(listOf(SavedAnswer(40, word("Oo")))))
        val line = Line(1, null, "Oo", "", 40, true)
        session.listen(on)
        lines.next = listOf(line)
        session.hears(40)
        session.speaks(2)

        assertEquals(listOf("Oo"), lines.words.single().words.map { it.text })
        assertEquals(2, lines.places.single().now)
        assertEquals(listOf(Hears, line), told)
    }

    @Test
    fun `finalize comes when the place changes, but not for the first one`() {
        val engine = FakeEngine(emptyList())
        val session = session(engine)
        session.listen(on)
        session.speaks(1)
        session.speaks(1)
        session.speaks(null)
        session.speaks(1)
        assertEquals(0, engine.streams.single().finishes)
        session.speaks(2)
        assertEquals(1, engine.streams.single().finishes)
        worker.forward(2_000)
        session.speaks(null, own = true)
        assertEquals(2, engine.streams.single().finishes)
    }

    @Test
    fun `finalize comes once in each pause, when it is long enough`() {
        val engine = FakeEngine(emptyList())
        val session = session(engine)
        session.listen(on)
        session.isQuiet(at = 500, ms = 199)
        worker.forward(5_000)
        assertEquals(0, engine.streams.single().finishes)
        session.isQuiet(at = 500, ms = 200)
        assertEquals(1, engine.streams.single().finishes)

        worker.forward(3_000)
        session.isQuiet(at = 500, ms = 1_800)
        assertEquals(1, engine.streams.single().finishes)
        session.isQuiet(at = 9_000, ms = 200)
        assertEquals(2, engine.streams.single().finishes)
    }

    @Test
    fun `ruling 6 one floor for all calls, a pause that lasts gets over it and a change is skipped`() {
        val engine = FakeEngine(emptyList())
        val session = session(engine)
        session.listen(on)
        session.speaks(1)
        session.speaks(2)
        worker.forward(1_000)
        session.speaks(1)
        assertEquals(1, engine.streams.single().finishes)

        worker.forward(900)
        session.isQuiet(at = 500, ms = 200)
        worker.forward(5_000)
        assertEquals("the pause was over before the floor", 1, engine.streams.single().finishes)
        session.isQuiet(at = 6_000, ms = 200)
        worker.forward(1_900)
        session.isQuiet(at = 7_900, ms = 200)
        worker.forward(200)
        session.isQuiet(at = 7_900, ms = 400)
        assertEquals(3, engine.streams.single().finishes)
    }

    @Test
    fun `in steady noise the open words are finished when nothing new is heard, inside the floor a little later`() {
        fun open(text: String) = EngineEvent.Words(listOf(Word(text, 0, 40, "1", false, WordKind.ORIGINAL, "tl")))
        val engine = FakeEngine(listOf(SavedAnswer(0, open("Oo")), SavedAnswer(40, open("Oo na")), SavedAnswer(80, open("Oo na")), SavedAnswer(120, open("isa"))))
        val session = session(engine)
        session.listen(on)
        session.hears(0)
        worker.forward(500)
        session.hears(40)
        worker.forward(700)
        session.hears(80)
        assertEquals(0, engine.streams.single().finishes)
        worker.forward(100)
        assertEquals(1, engine.streams.single().finishes)

        session.hears(120)
        worker.forward(1_999)
        assertEquals(1, engine.streams.single().finishes)
        worker.forward(1)
        assertEquals(2, engine.streams.single().finishes)
        worker.forward(60_000)
        assertEquals(2, engine.streams.single().finishes)
    }

    @Test
    fun `the pause and the floor are settings`() {
        val engine = FakeEngine(emptyList())
        val session = session(engine)
        session.listen(on)
        session.set(Settings(pauseMs = 100, finalizeFloorMs = 1_000))
        session.set(Settings(captionSize = 28))
        session.isQuiet(at = 500, ms = 100)
        assertEquals(1, engine.streams.single().finishes)
        session.isQuiet(at = 900, ms = 100)
        assertEquals(1, engine.streams.single().finishes)
        worker.forward(1_000)
        session.isQuiet(at = 900, ms = 1_100)
        assertEquals(2, engine.streams.single().finishes)
    }

    @Test
    fun `the stream is kept alive while no sound comes`() {
        val engine = FakeEngine(emptyList())
        val session = session(engine)
        session.listen(on)
        repeat(3) {
            worker.forward(9_000)
            session.hears()
        }
        assertEquals(0, engine.streams.single().keepAlives)
        worker.forward(30_000)
        assertEquals(3, engine.streams.single().keepAlives)
    }

    @Test
    fun `B7 two quiet minutes close the stream, one line says so, the next sound opens it again`() {
        val engine = FakeEngine(emptyList())
        val session = session(engine)
        session.listen(on)
        worker.forward(60_000)
        session.hears(60_000)
        worker.forward(119_999)
        assertFalse(engine.streams.single().closed)
        worker.forward(1)
        assertTrue(engine.streams.single().closed)
        worker.forward(600_000)
        assertEquals(listOf("engine_quiet"), troubles())
        assertEquals(1, engine.streams.size)

        session.hears(780_000)
        assertEquals(listOf(780_000L), engine.streams[1].soundTimes)
    }

    @Test
    fun `an error that can pass is told once and tried again with growing waits`() {
        val engine = FakeEngine(listOf(SavedAnswer(0, EngineEvent.Failed(EngineTrouble.BUSY, retry = true))))
        val session = session(engine)
        session.listen(on)
        for (wait in listOf(500L, 1_000L, 2_000L, 5_000L, 10_000L, 30_000L, 60_000L, 60_000L)) {
            session.hears()
            val before = engine.streams.size
            session.hears()
            worker.forward(wait - 1)
            assertEquals(before, engine.streams.size)
            worker.forward(1)
            assertEquals(before + 1, engine.streams.size)
        }
        assertEquals(listOf(Trouble("engine_busy", "The translation service is busy. Trying again.")), told)
    }

    @Test
    fun `after new words the waits start small again`() {
        val answers = listOf(
            SavedAnswer(40, word("Oo")),
            SavedAnswer(80, EngineEvent.Failed(EngineTrouble.OFFLINE, retry = true)),
        )
        val engine = FakeEngine(answers)
        val session = session(engine)
        session.listen(on)
        repeat(3) {
            session.hears(40)
            session.hears(80)
            worker.forward(500)
        }
        assertEquals(4, engine.streams.size)
        assertEquals(List(3) { "engine_offline" }, troubles())
        assertEquals("a new stream may give the same mark to somebody else", 3, lines.words.flatMap { it.words }.map { it.mark }.toSet().size)
    }

    @Test
    fun `an error that stays is told and not tried again until the wearer asks`() {
        val engine = FakeEngine(listOf(SavedAnswer(0, EngineEvent.Failed(EngineTrouble.LIMIT, retry = false))))
        val session = session(engine)
        session.listen(on)
        session.hears()
        worker.forward(600_000)
        session.hears()
        assertEquals(1, engine.streams.size)
        assertEquals(listOf(Trouble("engine_limit", "Translation is out of credit.")), told)

        session.listen(on)
        worker.settle()
        assertEquals(2, engine.streams.size)
    }

    @Test
    fun `stopping also stops the next try`() {
        val engine = FakeEngine(listOf(SavedAnswer(0, EngineEvent.Failed(EngineTrouble.DOWN, retry = true))))
        val session = session(engine)
        session.listen(on)
        session.hears()
        session.listen(Listen(false))
        worker.forward(600_000)
        assertEquals(1, engine.streams.size)
    }

    @Test
    fun `a closed session says nothing more`() {
        val engine = FakeEngine(listOf(SavedAnswer(0, word("Oo"))))
        val session = session(engine)
        session.listen(on)
        worker.settle()
        session.sound(ShortArray(640), 0)
        session.close()
        worker.forward(600_000)
        assertTrue(engine.streams.single().closed)
        assertTrue(lines.words.isEmpty() && told.isEmpty())
    }

    @Test
    fun `the example talk plays through a session without any sound`() {
        val talk = SavedTalk.read(File(System.getProperty("testdata"), "engine/where-to-eat.jsonl").readText())
        val session = EngineTalkSession(ReplayEngine(talk, worker, worker), lines, worker, worker, told::add)
        session.listen(on)
        worker.forward(talk.last().atMs)

        assertEquals(talk.count { it.event is EngineEvent.Words }, lines.words.size)
        assertEquals(3, lines.words.flatMap { it.words }.map { it.mark }.toSet().size)
        assertTrue(told.all { it == Hears })
    }
}
