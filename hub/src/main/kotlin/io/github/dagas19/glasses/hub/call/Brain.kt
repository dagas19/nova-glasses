package io.github.dagas19.glasses.hub.call

/** Answers what the wearer asks. Calls may come from any thread and never wait. */
interface Brain : AutoCloseable {
    /** A request may come soon. */
    fun getReady()

    /**
     * A request that is still being answered is stopped first, and nothing more comes for it.
     * [out] is called one call at a time. [BrainEvent.Done] or [BrainEvent.Failed] is the last one.
     */
    fun ask(request: String, out: (BrainEvent) -> Unit)

    /** An event that is already on its way may still come. */
    fun stop()
}

sealed interface BrainEvent {
    /** The next piece of the answer. Pieces are joined as they are. */
    data class Words(val text: String) : BrainEvent

    /** What Nova does while the wearer waits. [text] is for the wearer and no part of the answer. */
    data class Busy(val text: String) : BrainEvent

    data object Done : BrainEvent

    /** [text] is for the wearer. */
    data class Failed(val text: String) : BrainEvent
}
