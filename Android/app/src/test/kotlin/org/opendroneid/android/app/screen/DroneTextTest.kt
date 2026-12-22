package org.opendroneid.android.app.screen

import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.opendroneid.android.protocol.UaType
import org.opendroneid.android.scan.Transport

class DroneTextTest {
    private val text = DroneText(Locale.US, TimeZone.getTimeZone("UTC"))

    @Test
    fun `unknown values stay null, so the screen shows its unknown mark`() {
        assertNull(text.metres(null))
        assertNull(text.speed(null))
        assertNull(text.distance(null))
        assertNull(text.lengthBound(null))
        assertNull(text.timeBound(0.0))
        assertNull(text.remoteIdTime(0))
    }

    @Test
    fun `accuracy bounds read as the standard writes them`() {
        assertEquals("< 18.52 km", text.lengthBound(18_520.0))
        assertEquals("< 926 m", text.lengthBound(926.0))
        assertEquals("< 0.3 m/s", text.speedBound(0.3))
        assertEquals("≤ 1.5 s", text.timeBound(1.5))
    }

    @Test
    fun `the Location timestamp is minutes and seconds past the hour`() {
        assertEquals("01:05", text.pastTheHour(650))
        assertEquals("00:00", text.pastTheHour(35_999))
    }

    @Test
    fun `Remote ID timestamps count from 2019`() {
        assertEquals("2019-01-01 00:01:00", text.remoteIdTime(60))
    }

    @Test
    fun `receive time comes from the elapsed-realtime clock`() {
        val clock = DroneText.ReceiveClock(nowMillis = 10_000, elapsedNanos = 5_000_000_000)

        assertEquals("00:00:09.000", text.receivedAt(timestampNanos = 4_000_000_000, clock = clock))
    }

    @Test
    fun `short and long intervals, signal, hex and enum words`() {
        assertEquals("250 ms", text.interval(250))
        assertEquals("1.5 s", text.interval(1_500))
        assertEquals("-70 dBm, BT5", text.signal(-70, Transport.BLUETOOTH_LONG_RANGE))
        assertEquals("NaN", text.signal(0, Transport.WIFI_NAN))
        assertNull(text.rssi(0, Transport.WIFI_NAN))
        assertEquals("01 FF", text.hex(byteArrayOf(1, -1, 7), length = 2))
        assertEquals("01 FF 07", text.hex(byteArrayOf(1, -1, 7), length = 9))
        assertEquals("Helicopter or multirotor", text.words(UaType.HELICOPTER_OR_MULTIROTOR))
    }
}
