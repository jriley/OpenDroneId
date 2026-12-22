package org.opendroneid.transmitter

/** One transport the fake drone broadcasts on, started and stopped on its own. */
sealed interface Transmitter {
    val isRunning: Boolean

    fun start()

    /** Takes everything off the air, including anything still starting. */
    fun stop()
}
