package io.github.dagas19.glasses.hub

import io.github.dagas19.glasses.core.wire.Answer
import io.github.dagas19.glasses.core.wire.Card
import io.github.dagas19.glasses.core.wire.Got

/** Everything that was sent to the lens from outside. */
interface Cards {
    /**
     * The cards to show now. The hub holds its lock during this call, so never call [Hub.sendToAll]
     * while holding a lock that this needs. Add a card first, then send it: so no lens misses it.
     */
    fun valid(): List<Card>

    fun got(link: LensLink, g: Got)

    fun answer(link: LensLink, a: Answer)
}
