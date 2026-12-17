package org.opendroneid.android.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OdidFramesTest {

    /** Service data as `ScanRecord.getServiceData(0xFFFA)` returns it: app code, counter, message. */
    private fun serviceData(counter: Int, message: ByteArray) =
        bytes { u8(OdidFrames.APP_CODE); u8(counter); bytes(message) }

    /** One AD structure holding Remote ID service data. */
    private fun remoteIdAdStructure(counter: Int, message: ByteArray) = bytes {
        u8(1 + 2 + 1 + 1 + message.size) // AD type, UUID, app code, counter, message
        u8(OdidFrames.AD_TYPE_SERVICE_DATA_16)
        u16(OdidFrames.SERVICE_UUID_16)
        u8(OdidFrames.APP_CODE)
        u8(counter)
        bytes(message)
    }

    private val flagsAdStructure = byteArrayOf(0x02, 0x01, 0x06)

    @Test
    fun `service data with a single message`() {
        val frame = OdidFrames.fromBleServiceData(serviceData(7, basicIdMessage()))!!

        assertEquals(7, frame.counter)
        assertEquals("1596F1234567890ABC", (frame.messages.single() as BasicId).uasId)
    }

    @Test
    fun `service data with a message pack from Bluetooth 5 extended advertising`() {
        val frame = OdidFrames.fromBleServiceData(
            serviceData(9, messagePack(basicIdMessage(), locationMessage())),
        )!!

        assertEquals(9, frame.counter)
        assertEquals(2, frame.messages.size)
    }

    @Test
    fun `service data with another app code is not Remote ID`() {
        val data = serviceData(1, basicIdMessage()).also { it[0] = 0x0E }

        assertNull(OdidFrames.fromBleServiceData(data))
    }

    @Test
    fun `advertisement with Remote ID first`() {
        val frame = OdidFrames.fromBleAdvertisement(remoteIdAdStructure(3, basicIdMessage()))!!

        assertEquals(3, frame.counter)
        assertTrue(frame.messages.single() is BasicId)
    }

    /**
     * The Java receiver parsed from byte 6 of the advertisement, so a flags item in front of the
     * Remote ID data broke decoding. Walking the AD structures finds it.
     */
    @Test
    fun `advertisement with a flags item before Remote ID`() {
        val advertisement = flagsAdStructure + remoteIdAdStructure(4, basicIdMessage())

        val frame = OdidFrames.fromBleAdvertisement(advertisement)!!

        assertEquals(4, frame.counter)
        assertEquals("1596F1234567890ABC", (frame.messages.single() as BasicId).uasId)
    }

    @Test
    fun `advertisement with other service data before Remote ID`() {
        val eddystone = bytes { u8(5); u8(OdidFrames.AD_TYPE_SERVICE_DATA_16); u16(0xFEAA); u8(0x10); u8(0x00) }
        val advertisement = flagsAdStructure + eddystone + remoteIdAdStructure(6, basicIdMessage())

        assertEquals(6, OdidFrames.fromBleAdvertisement(advertisement)!!.counter)
    }

    @Test
    fun `advertisement with trailing zero padding`() {
        val advertisement = flagsAdStructure + remoteIdAdStructure(4, basicIdMessage()) + ByteArray(10)

        assertTrue(OdidFrames.fromBleAdvertisement(advertisement)!!.messages.single() is BasicId)
    }

    @Test
    fun `advertisement without Remote ID`() {
        val other = bytes { u8(3); u8(OdidFrames.AD_TYPE_SERVICE_DATA_16); u16(0xFEAA) }

        assertNull(OdidFrames.fromBleAdvertisement(flagsAdStructure + other))
    }

    @Test
    fun `advertisement whose length runs past the end`() {
        val truncated = remoteIdAdStructure(1, basicIdMessage()).copyOf(20)

        assertNull(OdidFrames.fromBleAdvertisement(truncated))
    }

    @Test
    fun `Wi-Fi vendor element with a message pack`() {
        val element = bytes {
            u8(0xFA); u8(0x0B); u8(0xBC); u8(OdidFrames.WIFI_VENDOR_TYPE)
            u8(12)
            bytes(messagePack(basicIdMessage(), locationMessage()))
        }

        val frame = OdidFrames.fromWifiVendorElement(element)!!

        assertEquals(12, frame.counter)
        assertEquals(2, frame.messages.size)
    }

    @Test
    fun `Wi-Fi vendor element from another vendor`() {
        val element = bytes {
            u8(0x00); u8(0x50); u8(0xF2); u8(OdidFrames.WIFI_VENDOR_TYPE)
            u8(1); bytes(messagePack(basicIdMessage()))
        }

        assertNull(OdidFrames.fromWifiVendorElement(element))
    }

    @Test
    fun `Wi-Fi Aware service info with a message pack`() {
        val info = bytes { u8(5); bytes(messagePack(basicIdMessage())) }

        val frame = OdidFrames.fromNanServiceInfo(info)!!

        assertEquals(5, frame.counter)
        assertTrue(frame.messages.single() is BasicId)
    }

    @Test
    fun `empty inputs`() {
        assertNull(OdidFrames.fromBleServiceData(ByteArray(0)))
        assertNull(OdidFrames.fromBleAdvertisement(ByteArray(0)))
        assertNull(OdidFrames.fromWifiVendorElement(ByteArray(0)))
        assertNull(OdidFrames.fromNanServiceInfo(ByteArray(0)))
    }
}
