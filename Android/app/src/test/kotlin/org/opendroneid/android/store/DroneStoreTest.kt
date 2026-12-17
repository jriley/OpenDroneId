package org.opendroneid.android.store

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opendroneid.android.protocol.LatLon
import org.opendroneid.android.protocol.OdidFrames
import org.opendroneid.android.protocol.basicIdMessage
import org.opendroneid.android.protocol.bytes
import org.opendroneid.android.protocol.header
import org.opendroneid.android.protocol.locationMessage
import org.opendroneid.android.protocol.messagePack
import org.opendroneid.android.scan.Sighting
import org.opendroneid.android.scan.Transport

class DroneStoreTest {
    private var now = 1_000_000L
    private val store = DroneStore(clockMillis = { now }, expireAfterMillis = 60_000)
    private var nanos = 1L

    private fun sighting(
        address: String,
        vararg messages: ByteArray,
        transport: Transport = Transport.BLUETOOTH_LEGACY,
    ): Sighting {
        val body = if (messages.size == 1) messages.single() else messagePack(*messages)
        val serviceData = bytes { u8(OdidFrames.APP_CODE); u8(1); bytes(body) }
        return Sighting(transport, address, -60, nanos++, serviceData, OdidFrames.fromBleServiceData(serviceData))
    }

    private fun drones() = store.state.value

    @Test
    fun `a sighting with a Basic ID adds a drone known by that ID`() {
        store.onSighting(sighting("AA", basicIdMessage("SERIAL1")), null)

        val drone = drones().single()
        assertEquals("SERIAL1", drone.primaryUasId)
        assertEquals(setOf("AA"), drone.addresses)
    }

    @Test
    fun `messages from the same address build up one drone`() {
        store.onSighting(sighting("AA", basicIdMessage("SERIAL1")), null)
        store.onSighting(sighting("AA", locationMessage()), null)

        val drone = drones().single()
        assertEquals("SERIAL1", drone.primaryUasId)
        assertEquals(52.1234567, drone.location!!.message.position!!.latitude, 1e-9)
    }

    @Test
    fun `a drone that changes its Bluetooth address is merged back by its ID`() {
        store.onSighting(sighting("AA", basicIdMessage("SERIAL1")), null)
        // The address changes; a Location arrives before the next Basic ID.
        store.onSighting(sighting("BB", locationMessage()), null)
        assertEquals(2, drones().size)

        store.onSighting(sighting("BB", basicIdMessage("SERIAL1")), null)

        val drone = drones().single()
        assertEquals(setOf("AA", "BB"), drone.addresses)
        assertEquals("BB", drone.lastAddress)
        assertTrue(drone.location != null)
    }

    @Test
    fun `the same drone heard over Bluetooth and Wi-Fi is one drone`() {
        store.onSighting(sighting("AA", basicIdMessage("SERIAL1")), null)
        store.onSighting(
            sighting("11:22:33:44:55:66", basicIdMessage("SERIAL1"), locationMessage(), transport = Transport.WIFI_BEACON),
            null,
        )

        val drone = drones().single()
        assertEquals(Transport.WIFI_BEACON, drone.lastTransport)
        assertEquals(setOf("AA", "11:22:33:44:55:66"), drone.addresses)
    }

    @Test
    fun `different IDs are different drones`() {
        store.onSighting(sighting("AA", basicIdMessage("SERIAL1")), null)
        store.onSighting(sighting("BB", basicIdMessage("SERIAL2")), null)

        assertEquals(listOf("SERIAL1", "SERIAL2"), drones().map { it.primaryUasId })
    }

    @Test
    fun `a drone keeps two Basic IDs of different types and matches on either`() {
        val caa = bytes { u8(header(0)); u8((2 shl 4) or 2); text("CAA-REG-9", 20); zeros(3) }
        val utm = bytes { u8(header(0)); u8((3 shl 4) or 2); zeros(20); zeros(3) }
        store.onSighting(sighting("AA", basicIdMessage("SERIAL1")), null)
        store.onSighting(sighting("AA", caa), null)
        store.onSighting(sighting("AA", utm), null)
        store.onSighting(sighting("CC", caa, locationMessage()), null)

        val drone = drones().single()
        assertEquals(listOf("SERIAL1", "CAA-REG-9"), drone.uasIds)
        assertEquals(setOf("AA", "CC"), drone.addresses)
    }

    @Test
    fun `drones not heard for the expiry time are dropped`() {
        store.onSighting(sighting("AA", basicIdMessage("SERIAL1")), null)
        now += 30_000
        store.onSighting(sighting("BB", basicIdMessage("SERIAL2")), null)

        now += 31_000
        store.expire()

        assertEquals(listOf("SERIAL2"), drones().map { it.primaryUasId })
    }

    @Test
    fun `an expired drone's address starts a new drone`() {
        store.onSighting(sighting("AA", basicIdMessage("SERIAL1")), null)
        val firstId = drones().single().id
        now += 61_000
        store.expire()

        store.onSighting(sighting("AA", locationMessage()), null)

        assertTrue(drones().single().id != firstId)
        assertNull(drones().single().primaryUasId)
    }

    @Test
    fun `a sighting that didn't decode adds nothing`() {
        val result = store.onSighting(
            Sighting(Transport.BLUETOOTH_LEGACY, "AA", -60, 1, ByteArray(3), frame = null),
            null,
        )

        assertNull(result)
        assertTrue(drones().isEmpty())
    }

    @Test
    fun `distance to the drone uses the receiver's position`() {
        // The test Location is at 52.1234567, -1.3456789; 0.01 degrees of latitude is about 1112 m.
        val receiver = LatLon(52.1134567, -1.3456789)

        store.onSighting(sighting("AA", locationMessage()), receiver)

        assertEquals(1112f, drones().single().distanceM!!, 2f)
    }

    @Test
    fun `time between broadcasts is tracked`() {
        store.onSighting(sighting("AA", basicIdMessage("SERIAL1")), null)
        now += 250
        store.onSighting(sighting("AA", locationMessage()), null)

        assertEquals(250L, drones().single().msgDeltaMillis)
    }

    @Test
    fun `authentication pages are put together at their offsets`() {
        val page0 = bytes { u8(header(2)); u8(1 shl 4); u8(1); u8(30); u32(99L); bytes(ByteArray(17) { 1 }) }
        val page1 = bytes { u8(header(2)); u8((1 shl 4) or 1); bytes(ByteArray(23) { 2 }) }

        store.onSighting(sighting("AA", page0), null)
        store.onSighting(sighting("AA", page1), null)

        val auth = drones().single().authentication!!
        assertEquals(1, auth.lastPageIndex)
        assertEquals(30, auth.length)
        assertEquals(99L, auth.timestamp)
        assertArrayEquals(ByteArray(17) { 1 }, auth.data.copyOfRange(0, 17))
        assertArrayEquals(ByteArray(23) { 2 }, auth.data.copyOfRange(17, 40))
        assertEquals(1, auth.latest.message.pageNumber)
    }

    @Test
    fun `clear forgets every drone`() {
        store.onSighting(sighting("AA", basicIdMessage("SERIAL1")), null)

        store.clear()
        store.onSighting(sighting("AA", locationMessage()), null)

        assertNull(drones().single().primaryUasId)
    }
}
