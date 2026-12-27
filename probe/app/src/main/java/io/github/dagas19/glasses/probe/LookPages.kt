package io.github.dagas19.glasses.probe

/** A frame and a ruler over the full screen: which part can the eye see? */
class EdgesPage(host: Host) : Page(host, "edges") {
    enum class Step { LOOK, BIGGEST, SMALLEST }

    var step = Step.LOOK
    private var bottom = Scene.HEIGHT
    private var value = 0
    private var biggest = 0

    override val realPixels get() = true
    override val hasFooter get() = false

    override fun enter() {
        step = Step.LOOK
    }

    override fun draw(scene: Scene) {
        val right = scene.width - 1
        bottom = scene.height
        for ((x1, y1, x2, y2) in listOf(
            listOf(1, 1, right, 1), listOf(1, bottom - 1, right, bottom - 1),
            listOf(1, 1, 1, bottom - 1), listOf(right, 1, right, bottom - 1),
        )) scene.line(x1, y1, x2, y2)

        for (y in 0..bottom step STEP) {
            // Numbers take turns left and right, so they can be big enough to read.
            val left = y % (STEP * 2) == 0
            scene.line(0, y, if (left) 20 else 10, y)
            scene.line(right, y, right - if (left) 10 else 20, y)
            val standsOn = (y + 8).coerceIn(20, bottom - 4)
            scene.text(standsOn, y.toString(), x = if (left) 26 else scene.width - 66)
        }
        for (x in 0..scene.width step STEP) {
            for (y in listOf(0, bottom - 10)) scene.line(x, y, x, y + 10)
        }

        val question = when (step) {
            Step.LOOK -> listOf("Look at the numbers", "left and right,", "from top to bottom.", "", "Tap to go on.")
            Step.BIGGEST -> listOf("The BIGGEST number", "you can read?", "", "$value", "", "Swipe to change.", "Tap = this one.")
            Step.SMALLEST -> listOf("The SMALLEST number", "you can read?", "", "$value", "", "Swipe to change.", "Tap = this one.")
        }
        val top = scene.height / 2 - 80
        (question + "5 of 9   Double tap = skip").forEachIndexed { i, row ->
            scene.text(top + i * 28, row, x = scene.width / 2 - 150)
        }
    }

    override fun onMove(move: Move) {
        when (move) {
            Move.FORWARD -> value = minOf(value + STEP, bottom - bottom % STEP)
            Move.BACK -> value = maxOf(value - STEP, 0)
            Move.TAP -> next()
            else -> return
        }
        host.redraw()
    }

    private fun next() {
        when (step) {
            Step.LOOK -> {
                step = Step.BIGGEST
                value = bottom - bottom % STEP
            }
            Step.BIGGEST -> {
                step = Step.SMALLEST
                biggest = value
                value = 0
            }
            Step.SMALLEST -> {
                host.report.add("edges", "smallest" to value, "biggest" to biggest, "height" to bottom)
                host.finish("$value to $biggest")
            }
        }
    }

    private companion object {
        const val STEP = 20
    }
}

/** The same sentence in five sizes. */
class SizesPage(host: Host) : Page(host, "sizes") {
    private var picked = 2

    override fun enter() {
        picked = 2
        val missing = LETTERS.filterNot { host.fontCanShow(it.toString()) }
        host.report.add("letters", "missing" to missing)
    }

    override fun draw(scene: Scene) {
        scene.title("Text sizes")
        var y = 206
        SIZES.forEachIndexed { i, size ->
            y += size + 12
            scene.text(y, SENTENCE, size, x = 42)
            if (i == picked) scene.text(y, ">")
        }
        scene.now("Swipe to the smallest one that is easy to read, then tap.")
    }

    override fun onMove(move: Move) {
        when (move) {
            Move.FORWARD -> picked = minOf(picked + 1, SIZES.lastIndex)
            Move.BACK -> picked = maxOf(picked - 1, 0)
            Move.TAP -> {
                host.report.add("sizes", "smallest_easy" to SIZES[picked])
                host.finish("${SIZES[picked]} px")
                return
            }
            else -> return
        }
        host.redraw()
    }

    private companion object {
        val SIZES = listOf(16, 18, 22, 28, 32)
        const val LETTERS = "ąčęėįšųžæøåñ₱"
        const val SENTENCE = "Bus 9:05 ąčęėįšųž æøå ñ ₱"
    }
}

/** One line high up, then one in the middle: does it show twice? */
class MirrorPage(host: Host) : Page(host, "mirror") {
    var second = false
    private var first = ""

    // Here it is an answer.
    override val doubleTapSkips get() = false

    override fun enter() {
        second = false
    }

    override fun draw(scene: Scene) {
        scene.text(if (second) 292 else 100, "One line of text")
        scene.block(400, "How often do you see this line?")
        scene.now("Tap = twice. Swipe = once. Double tap = not at all.")
    }

    override fun onMove(move: Move) {
        val seen = move.howOften() ?: return
        host.report.add("mirror", "y" to if (second) 292 else 100, "seen" to seen)
        if (second) {
            host.finish("y 100 $first, y 292 $seen")
            return
        }
        first = seen
        second = true
        host.redraw()
    }
}

fun Move.howOften(): String? = when (this) {
    Move.TAP -> "twice"
    Move.FORWARD, Move.BACK -> "once"
    Move.DOUBLE_TAP -> "not at all"
    else -> null
}
