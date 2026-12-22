package org.opendroneid.android.scan

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class BluetoothScanLimiterTest {

    @Test
    fun `the first five starts go at once`() = runTest {
        val limiter = limiter()
        repeat(5) { limiter.awaitTurn() }
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test
    fun `the sixth start waits until the first leaves the window`() = runTest {
        val limiter = limiter()
        repeat(5) { limiter.awaitTurn() }
        advanceTimeBy(10_000)

        limiter.awaitTurn()

        assertEquals(30_000L, testScheduler.currentTime)
    }

    @Test
    fun `starts spread over more than the window never wait`() = runTest {
        val limiter = limiter()
        repeat(12) {
            limiter.awaitTurn()
            advanceTimeBy(7_000)
        }
        assertEquals(12 * 7_000L, testScheduler.currentTime)
    }

    @Test
    fun `a start cancelled while waiting is not counted`() = runTest {
        val limiter = limiter()
        repeat(5) { limiter.awaitTurn() }
        val waiting = launch { limiter.awaitTurn() }
        runCurrent()
        waiting.cancel()
        advanceTimeBy(30_000)

        repeat(5) { limiter.awaitTurn() }

        assertEquals(30_000L, testScheduler.currentTime)
    }

    private fun TestScope.limiter() =
        BluetoothScanLimiter(clockMillis = { testScheduler.currentTime }, maxStarts = 5, windowMillis = 30_000)
}
