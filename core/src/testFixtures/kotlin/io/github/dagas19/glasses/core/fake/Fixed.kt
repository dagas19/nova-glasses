package io.github.dagas19.glasses.core.fake

import io.github.dagas19.glasses.core.lens.FontWidths

/** A clock that stands still until a test moves it. */
class FixedClock(var now: Long = 0) : () -> Long {
    override fun invoke() = now
}

/** Every letter is half as wide as it is high. */
val fixedWidths = FontWidths { text, size -> text.length * size / 2 }
