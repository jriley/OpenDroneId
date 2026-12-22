package org.opendroneid.android.app

import java.util.concurrent.TimeUnit

/** How long ago a drone was last heard, in the unit the drone list shows: now, seconds, then whole minutes. */
sealed interface HeardAgo {
    data object Now : HeardAgo

    data class Seconds(val count: Int) : HeardAgo

    data class Minutes(val count: Int) : HeardAgo

    companion object {
        /** "Now" for the first two seconds, and when the clock puts [lastSeenMillis] after [nowMillis]. */
        @JvmStatic
        fun of(lastSeenMillis: Long, nowMillis: Long): HeardAgo =
            TimeUnit.MILLISECONDS.toSeconds(nowMillis - lastSeenMillis).let { seconds ->
                when {
                    seconds < 2 -> Now
                    seconds < 60 -> Seconds(seconds.toInt())
                    else -> Minutes((seconds / 60).toInt())
                }
            }
    }
}
