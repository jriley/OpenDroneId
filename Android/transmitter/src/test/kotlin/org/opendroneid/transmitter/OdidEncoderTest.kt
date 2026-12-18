package org.opendroneid.transmitter

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class OdidEncoderTest {

    @Test
    fun `basic ID carries the header, types and zero-padded serial`() {
        val message = OdidEncoder.basicId("ABC123")

        assertEquals(25, message.size)
        assertEquals(0x02, message.u8(0)) // type 0, version 2
        assertEquals(0x12, message.u8(1)) // serial number, multirotor
        assertArrayEquals("ABC123".toByteArray() + ByteArray(14), message.copyOfRange(2, 22))
    }

    @Test
    fun `location encodes position little-endian in 1e-7 degrees`() {
        val message = location(Position(12.3456789, -98.7654321, 200.0))

        assertEquals(0x12, message.u8(0)) // type 1, version 2
        assertEquals(123_456_789, message.int(5))
        assertEquals(-987_654_321, message.int(9))
        assertEquals(2400, message.u16(15)) // (200 + 1000) * 2
    }

    @Test
    fun `location without a position sends zeros and unknown altitude`() {
        val message = location(null)

        assertEquals(0, message.int(5))
        assertEquals(0, message.int(9))
        assertEquals(0, message.u16(15))
    }

    @Test
    fun `airborne status and a direction under 180 leave the east-west bit clear`() {
        val message = location(Position(1.0, 1.0), directionDegrees = 90.0)

        assertEquals(0x20, message.u8(1))
        assertEquals(90, message.u8(2))
    }

    @Test
    fun `a direction of 180 or more sets the east-west bit`() {
        val message = location(Position(1.0, 1.0), directionDegrees = 270.0)

        assertEquals(0x22, message.u8(1))
        assertEquals(90, message.u8(2))
    }

    @Test
    fun `fast speeds use the multiplier`() {
        val slow = location(Position(1.0, 1.0), speedMps = 5.0)
        val fast = location(Position(1.0, 1.0), speedMps = 66.75)

        assertEquals(20, slow.u8(3)) // 5 / 0.25
        assertEquals(0, slow.u8(1) and 0x01)
        assertEquals(4, fast.u8(3)) // (66.75 - 63.75) / 0.75
        assertEquals(1, fast.u8(1) and 0x01)
    }

    @Test
    fun `timestamp is tenths of a second since the hour`() {
        val message = location(Position(1.0, 1.0), timeMillis = 7_200_000L + 754_300L)

        assertEquals(7543, message.u16(21))
    }

    @Test
    fun `system counts seconds since 2019`() {
        val message = OdidEncoder.system(Position(1.0, 2.0), timeMillis = (1_546_300_800L + 1_000L) * 1000)

        assertEquals(0x42, message.u8(0))
        assertEquals(10_000_000, message.int(2))
        assertEquals(20_000_000, message.int(6))
        assertEquals(1, message.u16(10))
        assertEquals(1_000, message.int(20))
    }

    @Test
    fun `pack has a header, size, count and the messages in order`() {
        val first = OdidEncoder.basicId("A")
        val second = OdidEncoder.selfId("B")

        val pack = OdidEncoder.pack(listOf(first, second))

        assertEquals(3 + 50, pack.size)
        assertEquals(0xF2, pack.u8(0))
        assertEquals(25, pack.u8(1))
        assertEquals(2, pack.u8(2))
        assertArrayEquals(first, pack.copyOfRange(3, 28))
        assertArrayEquals(second, pack.copyOfRange(28, 53))
    }

    @Test
    fun `bluetooth service data starts with the app code and counter`() {
        val data = OdidEncoder.bluetoothServiceData(counter = 300, payload = byteArrayOf(7))

        assertArrayEquals(byteArrayOf(0x0D, 44, 7), data) // 300 wraps to 44
    }

    @Test
    fun `wi-fi aware service info is the counter then the pack`() {
        val pack = OdidEncoder.pack(listOf(OdidEncoder.basicId("X")))

        val info = OdidEncoder.nanServiceInfo(counter = 257, pack = pack)

        assertEquals(1, info.u8(0)) // 257 wraps to 1
        assertArrayEquals(pack, info.copyOfRange(1, info.size))
    }

    @Test
    fun `a legacy advertisement fits in 31 bytes`() {
        // AD length + type (2), UUID (2), app code + counter (2), message (25).
        val adStructure = 2 + 2 + OdidEncoder.bluetoothServiceData(0, OdidEncoder.basicId("X")).size

        assertEquals(31, adStructure)
    }

    @Test
    fun `fake drone circles its center at the given radius`() {
        val center = Position(10.0, 20.0, 100.0)
        val drone = FakeDrone(center, radiusM = 50.0, clockMillis = { 0L })

        val location = drone.allMessages()[1]

        // At angle 0 the drone is due east of the center.
        assertEquals(100_000_000, location.int(5))
        assertEquals(20.0 + 50.0 / (111_320.0 * Math.cos(Math.toRadians(10.0))), location.int(9) * 1e-7, 1e-6)
        assertEquals(0, location.u8(2)) // heading north
    }

    private fun location(
        position: Position?,
        directionDegrees: Double = 0.0,
        speedMps: Double = 0.0,
        timeMillis: Long = 0L,
    ) = OdidEncoder.location(position, directionDegrees, speedMps, 0.0, 30.0, timeMillis)

    private fun ByteArray.u8(index: Int) = this[index].toInt() and 0xFF

    private fun ByteArray.u16(index: Int) = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN).getShort(index).toInt() and 0xFFFF

    private fun ByteArray.int(index: Int) = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN).getInt(index)
}
