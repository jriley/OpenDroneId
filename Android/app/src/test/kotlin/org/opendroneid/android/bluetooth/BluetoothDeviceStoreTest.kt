package org.opendroneid.android.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BluetoothDeviceStoreTest {
    private var now = 0L
    private val store = BluetoothDeviceStore(clockMillis = { now })

    private fun phone(address: String, rssi: Int = -60) = advertisement(address = address, rssi = rssi, manufacturerData = appleMessage(0x10))

    @Test
    fun `it starts empty`() {
        assertTrue(store.devices.isEmpty())
    }

    @Test
    fun `an address is one device, classified and merged with what it sent before`() {
        store.onObservations(listOf(phone("A")))
        now = 1_000
        store.onObservations(listOf(advertisement(address = "A", rssi = -50, name = "Handset", manufacturerData = appleMessage(0x10))))

        val device = store.devices.single()
        assertEquals(BleKind.Phone, device.classification.kind)
        assertEquals("Handset", device.name)
        assertEquals("A", device.address)
        assertEquals(1, device.addressCount)
        assertEquals(1_000, device.lastSeenMillis)
    }

    @Test
    fun `the signal is smoothed`() {
        store.onObservations(listOf(phone("A", rssi = -60)))
        store.onObservations(listOf(phone("A", rssi = -40)))

        assertEquals(-55, store.devices.single().rssiDbm)
    }

    @Test
    fun `an unavailable signal keeps the signal heard before`() {
        store.onObservations(listOf(phone("A", rssi = -69)))
        repeat(5) { store.onObservations(listOf(phone("A", rssi = 127))) }

        assertEquals(-69, store.devices.single().rssiDbm)
    }

    @Test
    fun `a device first heard with an unavailable signal counts as the weakest`() {
        store.onObservations(listOf(phone("A", rssi = 127)))

        assertEquals(-127, store.devices.single().rssiDbm)
    }

    @Test
    fun `two devices heard together stay two`() {
        store.onObservations(listOf(phone("A"), phone("B")))

        assertEquals(2, store.devices.size)
    }

    @Test
    fun `a rotated address joins the device it replaces`() {
        store.onObservations(listOf(phone("A")))
        now = 60_000
        store.onObservations(listOf(phone("A")))
        now = 70_000
        store.onObservations(listOf(phone("B")))

        val device = store.devices.single()
        assertEquals("B", device.address)
        assertEquals(2, device.addressCount)
    }

    @Test
    fun `the row id follows the first address, not the current one`() {
        store.onObservations(listOf(phone("A")))
        val before = store.devices.single().id
        now = 20_000
        store.onObservations(listOf(phone("B")))

        assertEquals(before, store.devices.single().id)
    }

    @Test
    fun `an address is forgotten after the maximum age, and a device with its last one`() {
        store.onObservations(listOf(phone("A")))

        now = BluetoothDeviceStore.DEFAULT_MAX_AGE_MILLIS - 1
        store.expire()
        assertEquals(1, store.devices.size)

        now = BluetoothDeviceStore.DEFAULT_MAX_AGE_MILLIS
        store.expire()
        assertTrue(store.devices.isEmpty())
    }

    @Test
    fun `expiring drops the old address of a device and keeps the device`() {
        store.onObservations(listOf(phone("A")))
        now = 20_000
        store.onObservations(listOf(phone("B")))
        assertEquals(2, store.devices.single().addressCount)
        now = 100_000
        store.onObservations(listOf(phone("B")))
        store.expire()

        val device = store.devices.single()
        assertEquals(1, device.addressCount)
        assertEquals("B", device.address)
    }

    @Test
    fun `one drone on two advertising sets is one device with its UAS ID`() {
        store.onObservations(
            listOf(
                advertisement(address = "legacy", rssi = -27, serviceData = mapOf(0xFFFA to byteArrayOf(0x0D)), uasId = "DRONE-1"),
                advertisement(address = "coded", rssi = -27, serviceData = mapOf(0xFFFA to byteArrayOf(0x0D)), uasId = "DRONE-1"),
            ),
        )

        val device = store.devices.single()
        assertEquals("DRONE-1", device.uasId)
        assertEquals(2, device.addressCount)
        assertEquals(BleKind.Drone, device.classification.kind)
    }

    @Test
    fun `a probable drone is classified as one`() {
        store.onObservations(listOf(advertisement(address = "D", serviceData = mapOf(0xFFFA to byteArrayOf(0x0D)))))

        assertEquals(BleKind.Drone, store.devices.single().classification.kind)
    }
}
