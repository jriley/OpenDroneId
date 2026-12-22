package org.opendroneid.android.app.screen

import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import org.opendroneid.android.protocol.REMOTE_ID_EPOCH_UNIX_SECONDS
import org.opendroneid.android.scan.Transport

/**
 * Display text for a drone's values, moved here from the Java `data/` classes. Every function
 * returns null for an unknown value, and the screen shows `@string/unknown` in its place.
 */
class DroneText(
    private val locale: Locale = Locale.getDefault(),
    private val timeZone: TimeZone = TimeZone.getDefault(),
) {

    fun metres(value: Double?): String? = value?.let { format("%.1f m", it) }

    fun speed(mps: Double?): String? = mps?.let { format("%.2f m/s", it) }

    /** Whole metres a second, for the drone list. */
    fun roundSpeed(mps: Double?): String? = mps?.let { format("%.0f m/s", it) }

    /** Whole metres, for the drone list. */
    fun roundMetres(value: Double?): String? = value?.let { format("%.0f m", it) }

    fun direction(degrees: Double?): String? = degrees?.let { format("%.0f°", it) }

    fun coordinate(degrees: Double?): String? = degrees?.let { format("%.7f", it) }

    fun distance(metres: Float?): String? = metres?.let { format("~%.0f m", it) }

    /** Wi-Fi Aware discoveries carry no signal strength, so a NaN sighting has none to show. */
    fun rssi(rssi: Int, transport: Transport): String? = rssi.takeIf { transport != Transport.WIFI_NAN }?.toString()

    fun signal(rssi: Int, transport: Transport): String =
        rssi(rssi, transport)?.let { "$it dBm, ${transport.logName}" } ?: transport.logName

    fun interval(millis: Long): String =
        if (millis < MILLIS_PER_SECOND) format("%d ms", millis) else format("%.1f s", millis / MILLIS_PER_SECOND.toDouble())

    /** An accuracy bound: "< 18.52 km", "< 30 m". */
    fun lengthBound(metres: Double?): String? = metres?.let {
        if (it >= METRES_PER_KM) "< ${plain(it / METRES_PER_KM)} km" else "< ${plain(it)} m"
    }

    fun speedBound(mps: Double?): String? = mps?.let { "< ${plain(it)} m/s" }

    fun timeBound(seconds: Double?): String? = seconds?.takeIf { it > 0 }?.let { format("≤ %.1f s", it) }

    /** Minutes and seconds past the hour, from the tenths of a second Location messages carry. */
    fun pastTheHour(deciseconds: Int?): String? = deciseconds?.let {
        val seconds = (it + DECISECONDS_PER_SECOND / 2) / DECISECONDS_PER_SECOND
        format("%02d:%02d", seconds / SECONDS_PER_MINUTE % MINUTES_PER_HOUR, seconds % SECONDS_PER_MINUTE)
    }

    /** A Remote ID timestamp, in seconds since 2019-01-01 00:00 UTC, as local date and time. */
    fun remoteIdTime(seconds: Long?): String? = seconds?.takeIf { it > 0 }?.let {
        dateFormat("yyyy-MM-dd HH:mm:ss").format(Date((it + REMOTE_ID_EPOCH_UNIX_SECONDS) * MILLIS_PER_SECOND))
    }

    /** When a message arrived, as local time of day, from its elapsed-realtime [timestampNanos]. */
    fun receivedAt(timestampNanos: Long, clock: ReceiveClock): String =
        dateFormat("HH:mm:ss.SSS").format(Date(clock.nowMillis - (clock.elapsedNanos - timestampNanos) / NANOS_PER_MILLI))

    fun hex(bytes: ByteArray, length: Int): String =
        bytes.take(length.coerceIn(0, bytes.size)).joinToString(" ") { format("%02X", it) }

    /** An enum value as words: `HELICOPTER_OR_MULTIROTOR` becomes "Helicopter or multirotor". */
    fun words(value: Enum<*>): String =
        value.name.lowercase(Locale.ROOT).replace('_', ' ').replaceFirstChar { it.titlecase(locale) }

    /** A new one each time: [SimpleDateFormat] isn't thread-safe, and java.time needs API 26. */
    private fun dateFormat(pattern: String) = SimpleDateFormat(pattern, locale).apply { timeZone = this@DroneText.timeZone }

    private fun format(pattern: String, vararg args: Any): String = String.format(locale, pattern, *args)

    private fun plain(value: Double): String = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()

    /** The wall clock and the elapsed-realtime clock read at the same moment. */
    data class ReceiveClock(val nowMillis: Long, val elapsedNanos: Long)

    private companion object {
        const val MILLIS_PER_SECOND = 1_000L
        const val NANOS_PER_MILLI = 1_000_000L
        const val METRES_PER_KM = 1_000.0
        const val DECISECONDS_PER_SECOND = 10
        const val SECONDS_PER_MINUTE = 60
        const val MINUTES_PER_HOUR = 60
    }
}
