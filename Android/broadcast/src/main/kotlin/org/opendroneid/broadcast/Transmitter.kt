package org.opendroneid.broadcast

import kotlinx.coroutines.flow.StateFlow

/**
 * One transport the fake drone broadcasts on, started and stopped on its own. Not sealed, so
 * tests can pass fakes to [FakeDroneBroadcaster].
 */
internal interface Transmitter<S> {
    val isRunning: Boolean

    val status: StateFlow<S>

    fun start()

    /** Takes everything off the air, including anything still starting. */
    fun stop()
}
