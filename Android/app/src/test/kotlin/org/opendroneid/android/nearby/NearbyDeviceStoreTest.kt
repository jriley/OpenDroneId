package org.opendroneid.android.nearby

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbyDeviceStoreTest {
    private var now = 1_000L
    private val store = NearbyDeviceStore(clockMillis = { now }, maxAgeMillis = 90_000L)

    @Test
    fun `a router's networks become one device with the strongest signal, the bands and the visible names`() {
        store.onObservations(
            listOf(
                network("a0:68:7e:11:22:30", ssid = "Home", frequencyMhz = 2412, rssiDbm = -70),
                network("a0:68:7e:11:22:31", ssid = "Home", frequencyMhz = 5180, rssiDbm = -55),
                network("a6:68:7e:11:22:30", ssid = "", frequencyMhz = 5180, rssiDbm = -80),
            ),
        )

        val device = store.devices.single()
        assertEquals("a0:68:7e:11:22:30", device.id)
        assertEquals(listOf("Home"), device.names)
        assertEquals(-55, device.strongestRssiDbm)
        assertEquals(listOf(WifiBand.Band2_4Ghz, WifiBand.Band5Ghz), device.bands)
        assertEquals(WifiDeviceKind.Gateway, device.kind)
        assertEquals(1_000L, device.lastSeenMillis)
    }

    @Test
    fun `a device lists its addresses in band order, then address order`() {
        store.onObservations(
            listOf(
                network("a0:68:7e:11:22:31", frequencyMhz = 5180),
                network("a6:68:7e:11:22:30", frequencyMhz = 5180),
                network("a0:68:7e:11:22:32", frequencyMhz = 2412),
            ),
        )

        assertEquals(
            listOf("a0:68:7e:11:22:32", "a0:68:7e:11:22:31", "a6:68:7e:11:22:30"),
            store.devices.single().addresses.map { it.toString() },
        )
    }

    @Test
    fun `a device is dropped once not seen for the maximum age`() {
        store.onObservations(listOf(network("00:11:22:33:44:55")))

        now += 89_999
        store.expire()
        assertEquals(1, store.devices.size)

        now += 1
        store.expire()
        assertTrue(store.devices.isEmpty())
    }

    @Test
    fun `a new sighting renews a device, and an unseen sibling ages out alone`() {
        store.onObservations(listOf(network("a0:68:7e:11:22:30", rssiDbm = -50), network("a0:68:7e:11:22:31", ssid = "Guest", rssiDbm = -40)))
        now += 60_000
        store.onObservations(listOf(network("a0:68:7e:11:22:30", rssiDbm = -65)))
        now += 40_000
        store.expire()

        val device = store.devices.single()
        assertEquals(-65, device.strongestRssiDbm)
        assertEquals(listOf("TestNet"), device.names)
        assertEquals(61_000L, device.lastSeenMillis)
    }

    @Test
    fun `a device with only hidden networks has no names`() {
        store.onObservations(listOf(network("00:11:22:33:44:55", ssid = "")))

        assertEquals(emptyList<String>(), store.devices.single().names)
    }

    @Test
    fun `the toy drone is classified as a probable drone`() {
        store.onObservations(listOf(toyDrone))

        assertTrue(store.devices.single().kind is WifiDeviceKind.ProbableDrone)
    }
}
