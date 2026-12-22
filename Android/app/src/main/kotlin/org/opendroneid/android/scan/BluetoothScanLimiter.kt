package org.opendroneid.android.scan

import android.os.SystemClock
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val logger = KotlinLogging.logger {}

/**
 * Keeps the app under Android's Bluetooth scan limit: more than [maxStarts] scan starts in
 * [windowMillis] and Android silently blocks the scan, with no results and no `onScanFailed`.
 * Every scan start in the app goes through [awaitTurn], which waits until a start is allowed.
 * Android counts per app, so the app's scanners share [shared].
 */
class BluetoothScanLimiter(
    private val clockMillis: () -> Long = SystemClock::elapsedRealtime,
    private val maxStarts: Int = ANDROID_MAX_STARTS,
    private val windowMillis: Long = ANDROID_WINDOW_MILLIS + MARGIN_MILLIS,
) {
    private val mutex = Mutex()
    private val starts = ArrayDeque<Long>()

    /** Returns once a scan may start, and counts that start. Waits up to [windowMillis]. */
    suspend fun awaitTurn() = mutex.withLock {
        waitMillis().let { wait ->
            if (wait > 0) {
                logger.info { "BluetoothScanLimiter.awaitTurn: waitMillis:$wait" }
                delay(wait)
            }
        }
        prune()
        starts.addLast(clockMillis())
    }

    private fun waitMillis(): Long {
        prune()
        return starts.takeIf { it.size >= maxStarts }?.first()?.let { it + windowMillis - clockMillis() } ?: 0
    }

    private fun prune() {
        val cutoff = clockMillis() - windowMillis
        while (starts.firstOrNull()?.let { it <= cutoff } == true) starts.removeFirst()
    }

    companion object {
        private const val ANDROID_MAX_STARTS = 5
        private const val ANDROID_WINDOW_MILLIS = 30_000L

        /** Android stamps a start a little after this does, so wait a little longer than it would. */
        private const val MARGIN_MILLIS = 1_000L

        /** The one limiter for the app's Bluetooth scans. */
        val shared = BluetoothScanLimiter()
    }
}
