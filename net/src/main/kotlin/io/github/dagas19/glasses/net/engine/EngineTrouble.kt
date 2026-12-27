package io.github.dagas19.glasses.net.engine

/** The codes for `EngineEvent.Failed.why`. They go to the glasses as `Trouble.what`. */
object EngineTrouble {
    /** The key is wrong or may not do this. */
    const val KEY = "engine_key"

    /** No credit left. */
    const val LIMIT = "engine_limit"

    /** Too many requests or streams at once. */
    const val BUSY = "engine_busy"

    /** One stream may not run longer. */
    const val TOO_LONG = "engine_too_long"

    /** The connection is gone and could not be taken up again. */
    const val OFFLINE = "engine_offline"

    /** The engine itself has a problem. */
    const val DOWN = "engine_down"

    /** The engine does not accept what we ask, for example a language. */
    const val REFUSED = "engine_refused"
}
