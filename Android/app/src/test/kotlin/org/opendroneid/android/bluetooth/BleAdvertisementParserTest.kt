package org.opendroneid.android.bluetooth

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opendroneid.android.protocol.bytes

class BleAdvertisementParserTest {
    @Test
    fun `it reads the manufacturer data by company ID, without the ID`() {
        val ad = parse(manufacturer(0x004C, 0x10, 0x05, 0x01))

        assertEquals(setOf(0x004C), ad.manufacturerData.keys)
        assertArrayEquals(byteArrayOf(0x10, 0x05, 0x01), ad.manufacturerData.getValue(0x004C))
    }

    @Test
    fun `it reads listed 16-bit service UUIDs, shortened and complete`() {
        val ad = parse(structure(0x02, 0x0D, 0x18), structure(0x03, 0x12, 0x18, 0x2C, 0xFE))

        assertEquals(setOf(0x180D, 0x1812, 0xFE2C), ad.serviceUuids)
    }

    @Test
    fun `it reads service data with its UUID`() {
        val ad = parse(serviceDataStructure(0xFFFA, 0x0D, 0x01))

        assertArrayEquals(byteArrayOf(0x0D, 0x01), ad.serviceData.getValue(0xFFFA))
        assertEquals(setOf(0xFFFA), ad.services)
    }

    @Test
    fun `it reads the complete name over the shortened one`() {
        val ad = parse(structure(0x08, 'a'.code), structure(0x09, 'B'.code, 'u'.code, 'd'.code, 's'.code))

        assertEquals("Buds", ad.localName)
    }

    @Test
    fun `it uses the shortened name when there is no complete one, and ignores a blank name`() {
        assertEquals("ab", parse(structure(0x08, 'a'.code, 'b'.code)).localName)
        assertNull(parse(structure(0x09, 0x20, 0x00)).localName)
    }

    @Test
    fun `it reads the appearance, the transmit power and the flags passed in`() {
        val ad = parse(structure(0x19, 0xC1, 0x03), structure(0x0A, 0xF8), isConnectable = true, rssi = -71)

        assertEquals(0x03C1, ad.appearance)
        assertEquals(-8, ad.txPowerDbm)
        assertTrue(ad.isConnectable)
        assertEquals(-71, ad.rssiDbm)
    }

    @Test
    fun `fields that are absent are null or empty`() {
        val ad = parse(structure(0x01, 0x06))

        assertNull(ad.localName)
        assertNull(ad.appearance)
        assertNull(ad.txPowerDbm)
        assertTrue(ad.manufacturerData.isEmpty())
        assertTrue(ad.services.isEmpty())
        assertFalse(ad.isConnectable)
    }

    @Test
    fun `a zero length ends the record, and padding after it is ignored`() {
        val ad = parse(structure(0x02, 0x0D, 0x18), byteArrayOf(0, 0, 0), structure(0x02, 0x12, 0x18))

        assertEquals(setOf(0x180D), ad.serviceUuids)
    }

    @Test
    fun `a structure that runs past the end is dropped`() {
        val truncated = byteArrayOf(0x09, 0xFF.toByte(), 0x4C, 0x00, 0x10)
        val ad = parse(structure(0x02, 0x0D, 0x18), truncated)

        assertEquals(setOf(0x180D), ad.serviceUuids)
        assertTrue(ad.manufacturerData.isEmpty())
    }

    @Test
    fun `an empty record and an odd-sized UUID list do not fail`() {
        assertTrue(parse().services.isEmpty())
        assertEquals(setOf(0x180D), parse(structure(0x03, 0x0D, 0x18, 0x99)).serviceUuids)
    }

    @Test
    fun `it reads the UAS ID of a Remote ID Basic ID message`() {
        val ad = parse(remoteIdStructure("SERIAL-ONE"))

        assertEquals("SERIAL-ONE", ad.remoteIdUasId)
        assertEquals(BleKind.Drone, BleClassifier().classify(ad).kind)
    }

    @Test
    fun `a Remote ID broadcast without a Basic ID has no UAS ID, and neither has other service data`() {
        val location = bytes { u8(0x0D); u8(1); bytes(org.opendroneid.android.protocol.locationMessage()) }.map { it.toInt() and 0xFF }.toIntArray()

        assertNull(parse(serviceDataStructure(0xFFFA, *location)).remoteIdUasId)
        assertNull(parse(serviceDataStructure(0xFE2C, 1, 2, 3)).remoteIdUasId)
        assertNull(parse(serviceDataStructure(0xFFFA, 0x00)).remoteIdUasId)
    }

    @Test
    fun `merging keeps the UAS ID once it has been heard`() {
        val withId = advertisement(uasId = "ID-1")

        assertEquals("ID-1", withId.mergedWith(advertisement()).remoteIdUasId)
        assertEquals("ID-1", advertisement().mergedWith(withId).remoteIdUasId)
    }

    @Test
    fun `merging keeps what each part had, with the later signal and name`() {
        val first = advertisement(rssi = -70, manufacturerData = mapOf(0x004C to byteArrayOf(1)), serviceUuids = setOf(0x180D), name = "old")
        val later = advertisement(rssi = -55, serviceData = mapOf(0xFE2C to byteArrayOf(2)), name = "new")

        val merged = first.mergedWith(later)

        assertEquals(-55, merged.rssiDbm)
        assertEquals("new", merged.localName)
        assertEquals(setOf(0x180D, 0xFE2C), merged.services)
        assertEquals(setOf(0x004C), merged.manufacturerData.keys)
        assertEquals("new", later.mergedWith(advertisement(name = null)).localName)
    }
}
