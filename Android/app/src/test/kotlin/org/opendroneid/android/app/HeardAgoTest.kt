package org.opendroneid.android.app

import org.junit.Assert.assertEquals
import org.junit.Test

class HeardAgoTest {
    private val now = 1_000_000L

    private fun heardAgo(millisAgo: Long) = HeardAgo.of(lastSeenMillis = now - millisAgo, nowMillis = now)

    @Test
    fun `now for the first two seconds`() {
        assertEquals(HeardAgo.Now, heardAgo(0))
        assertEquals(HeardAgo.Now, heardAgo(1_999))
    }

    @Test
    fun `seconds from two up to a minute`() {
        assertEquals(HeardAgo.Seconds(2), heardAgo(2_000))
        assertEquals(HeardAgo.Seconds(59), heardAgo(59_999))
    }

    @Test
    fun `whole minutes from a minute on`() {
        assertEquals(HeardAgo.Minutes(1), heardAgo(60_000))
        assertEquals(HeardAgo.Minutes(1), heardAgo(119_999))
        assertEquals(HeardAgo.Minutes(2), heardAgo(120_000))
    }

    @Test
    fun `now when the clock puts the sighting in the future`() {
        assertEquals(HeardAgo.Now, heardAgo(-5_000))
    }
}
