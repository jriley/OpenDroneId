package org.opendroneid.android.log

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opendroneid.android.protocol.OdidFrames
import org.opendroneid.android.protocol.basicIdMessage
import org.opendroneid.android.protocol.bytes
import org.opendroneid.android.protocol.header
import org.opendroneid.android.protocol.locationMessage
import org.opendroneid.android.protocol.messagePack
import org.opendroneid.android.scan.Sighting
import org.opendroneid.android.scan.Transport

class CsvLogFormatTest {

    /** Columns 0-6 are the sighting, 7-12 the two Basic IDs, 13-31 the Location. */
    private fun columns(line: String) = line.split(",")

    private fun bluetooth(vararg messages: ByteArray): Sighting {
        val body = if (messages.size == 1) messages.single() else messagePack(*messages)
        val serviceData = bytes { u8(OdidFrames.APP_CODE); u8(7); bytes(body) }
        return Sighting(Transport.BLUETOOTH_LEGACY, "AA:BB:CC:DD:EE:FF", -61, 123_456_789L, byteArrayOf(0x1E, 0x16), OdidFrames.fromBleServiceData(serviceData))
    }

    @Test
    fun `the header matches the Java receiver's`() {
        val names = columns(CsvLogFormat.header)

        // 7 sighting fields, 2 x 3 Basic ID, 19 Location, 2 Self-ID, 12 System, 2 Operator ID, 16 x 6 auth.
        assertEquals(144, names.size - 1)
        assertEquals("", names.last())
        assertEquals(
            listOf("session", "timestamp (nanos)", "transportType", "macAddress", "msgVersion", "rssi", "payload", "idType"),
            names.take(8),
        )
        assertEquals("distance", names[31])
        assertEquals("authData", names[143])
    }

    @Test
    fun `every row has the header's columns`() {
        val row = CsvLogFormat.row(3, bluetooth(basicIdMessage(), locationMessage()), 12.5f)

        assertEquals(columns(CsvLogFormat.header).size, columns(row).size)
    }

    @Test
    fun `a Basic ID row`() {
        val cols = columns(CsvLogFormat.row(3, bluetooth(basicIdMessage("SERIAL1")), null))

        assertEquals(listOf("3", "123456789", "BT4", "AA:BB:CC:DD:EE:FF", "2", "-61", "1E 16 "), cols.take(7))
        assertEquals(listOf("1", "2", "SERIAL1"), cols.subList(7, 10))
        // The second Basic ID and the Location are empty.
        assertTrue(cols.subList(10, 32).all { it.isEmpty() })
    }

    @Test
    fun `a Location row writes the raw field values`() {
        val cols = columns(CsvLogFormat.row(0, bluetooth(locationMessage()), 1112.5f))
        val location = cols.subList(13, 32)

        assertEquals(
            listOf(
                "2", "1", "1", "0", "10", "40", "-4", "521234567", "-13456789", "2201", "2210", "2100",
                "10", "4", "3", "2", "12345", "5", "1112.5",
            ),
            location,
        )
    }

    @Test
    fun `a sighting that didn't decode has empty message columns`() {
        val sighting = Sighting(Transport.WIFI_NAN, "12345", 0, 5L, byteArrayOf(1, 2), frame = null)

        val cols = columns(CsvLogFormat.row(0, sighting, null))

        assertEquals(listOf("0", "5", "NaN", "12345", "0", "0", "01 02 "), cols.take(7))
        assertTrue(cols.drop(7).all { it.isEmpty() })
        assertEquals(columns(CsvLogFormat.header).size, cols.size)
    }

    @Test
    fun `an authentication page goes in its own slot with its data at its offset`() {
        val page1 = bytes { u8(header(2)); u8((1 shl 4) or 1); bytes(ByteArray(23) { 0x2A }) }
        val cols = columns(CsvLogFormat.row(0, bluetooth(page1), null))

        // Auth slots start after 7 + 6 + 19 + 2 + 12 + 2 = 48 columns, 6 columns each.
        val pageOne = cols.subList(48 + 6, 48 + 12)
        assertEquals(listOf("1", "1", "0", "0", "0"), pageOne.take(5))
        val data = pageOne[5].trim().split(" ")
        assertEquals(362, data.size)
        assertTrue(data.subList(0, 17).all { it == "00" })
        assertTrue(data.subList(17, 40).all { it == "2A" })
        assertTrue(cols.subList(48, 54).all { it.isEmpty() })
    }
}
