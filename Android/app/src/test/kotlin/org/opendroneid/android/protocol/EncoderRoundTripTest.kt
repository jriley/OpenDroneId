package org.opendroneid.android.protocol

import org.junit.Assert.assertEquals
import org.junit.Test
import org.opendroneid.broadcast.OdidEncoder
import org.opendroneid.broadcast.Position

/** What the test transmitter (`:broadcast`) encodes, the receiver decodes to the same values. */
class EncoderRoundTripTest {
    private val position = Position(latitude = 47.123_456_7, longitude = -122.765_432_1, altitudeM = 120.0)

    @Test
    fun `a Basic ID sent over Bluetooth legacy reads back`() {
        val frame = OdidFrames.fromBleServiceData(OdidEncoder.bluetoothServiceData(7, OdidEncoder.basicId(SERIAL)))

        val basicId = frame?.messages?.single() as BasicId
        assertEquals(7, frame.counter)
        assertEquals(IdType.SERIAL_NUMBER, basicId.idType)
        assertEquals(SERIAL, basicId.uasId)
    }

    @Test
    fun `a Location reads back its position, direction, speed and height`() {
        val message = OdidEncoder.location(position, directionDegrees = 200.0, speedMps = 5.0, verticalSpeedMps = 0.0, heightAboveTakeoffM = 30.0, timeMillis = 0)

        val location = OdidFrames.fromBleServiceData(OdidEncoder.bluetoothServiceData(1, message))?.messages?.single() as Location

        val decoded = checkNotNull(location.position)
        assertEquals(position.latitude, decoded.latitude, 1e-7)
        assertEquals(position.longitude, decoded.longitude, 1e-7)
        assertEquals(200.0, checkNotNull(location.directionDegrees), 1.0)
        assertEquals(5.0, checkNotNull(location.speedHorizontalMps), 0.25)
        assertEquals(30.0, checkNotNull(location.heightM), 0.5)
    }

    @Test
    fun `a pack of every message reads back over Bluetooth long range and Wi-Fi Aware`() {
        val pack = OdidEncoder.pack(
            listOf(
                OdidEncoder.basicId(SERIAL),
                OdidEncoder.location(position, 90.0, 5.0, 0.0, 30.0, 0),
                OdidEncoder.selfId("ODID test transmitter"),
                OdidEncoder.system(position, 0),
            ),
        )

        listOf(
            OdidFrames.fromBleServiceData(OdidEncoder.bluetoothServiceData(3, pack)),
            OdidFrames.fromNanServiceInfo(OdidEncoder.nanServiceInfo(3, pack)),
        ).forEach { frame ->
            val messages = frame?.messages.orEmpty()
            assertEquals(listOf(BasicId::class, Location::class, SelfId::class, SystemInfo::class), messages.map { it::class })
            assertEquals("ODID test transmitter", (messages[2] as SelfId).description)
            assertEquals(position.latitude, checkNotNull((messages[3] as SystemInfo).operatorPosition).latitude, 1e-7)
        }
    }

    private companion object {
        const val SERIAL = "TEST-ODID-TX-01"
    }
}
