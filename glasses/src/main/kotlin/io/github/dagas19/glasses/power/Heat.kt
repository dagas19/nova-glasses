package io.github.dagas19.glasses.power

/** What the glasses may still do. Our own first limits, not numbers from the maker. */
enum class Heat {
    FINE,

    /** Captions and cards go on, nothing heavier. */
    TEXT_ONLY,

    STOP;

    companion object {
        /** [temp] = the battery in degrees Celsius. [severe] = the system itself gives the alarm. */
        fun of(temp: Float?, severe: Boolean) = when {
            severe || temp != null && temp >= 45f -> STOP
            temp != null && temp >= 42f -> TEXT_ONLY
            else -> FINE
        }
    }
}
