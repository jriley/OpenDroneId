package org.opendroneid.android.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BleClassifierTest {
    private val classifier = BleClassifier()

    private fun classify(ad: BleAdvertisement) = classifier.classify(ad)

    private fun kindAndModel(ad: BleAdvertisement) = classify(ad).let { it.kind to it.model }

    @Test
    fun `Remote ID service data is a drone`() {
        val result = classify(advertisement(serviceData = mapOf(0xFFFA to byteArrayOf(0x0D))))

        assertEquals(BleKind.Drone to BleModel.RemoteId, result.kind to result.model)
    }

    @Test
    fun `Remote ID wins over anything else the advertisement says`() {
        val ad = advertisement(serviceData = mapOf(0xFFFA to byteArrayOf(0x0D)), manufacturerData = appleMessage(0x12))

        assertEquals(BleKind.Drone, classify(ad).kind)
    }

    @Test
    fun `Apple continuity types map to kinds`() {
        assertEquals(BleKind.Earbuds to BleModel.AirPodsOrBeats, kindAndModel(advertisement(manufacturerData = appleMessage(0x07))))
        assertEquals(BleKind.Phone to BleModel.ApplePhoneTabletOrMac, kindAndModel(advertisement(manufacturerData = appleMessage(0x10))))
        assertEquals(BleKind.Tracker to BleModel.AppleFindMy, kindAndModel(advertisement(manufacturerData = appleMessage(0x12))))
        assertEquals(BleKind.Tv to BleModel.AirPlayTarget, kindAndModel(advertisement(manufacturerData = appleMessage(0x09))))
        assertEquals(BleKind.Phone to BleModel.AppleHandoff, kindAndModel(advertisement(manufacturerData = appleMessage(0x0C))))
        assertEquals(BleKind.Phone to BleModel.AppleAirDrop, kindAndModel(advertisement(manufacturerData = appleMessage(0x05))))
        assertEquals(BleKind.Beacon to BleModel.IBeacon, kindAndModel(advertisement(manufacturerData = appleMessage(0x02, length = 0x15))))
    }

    @Test
    fun `an Apple advertisement names the maker and the subtype`() {
        val result = classify(advertisement(manufacturerData = appleMessage(0x10)))

        assertEquals("Apple", result.maker)
        assertEquals(BleClassifier.APPLE, result.companyId)
        assertEquals(0x10, result.subtype)
    }

    @Test
    fun `several Apple messages in one advertisement use the most telling one`() {
        val data = byteArrayOf(0x10, 0x01, 0x00, 0x0C, 0x01, 0x00, 0x12, 0x01, 0x00)

        assertEquals(BleKind.Tracker, classify(advertisement(manufacturerData = mapOf(BleClassifier.APPLE to data))).kind)
    }

    @Test
    fun `unknown Apple data is still Apple but of unknown kind`() {
        val result = classify(advertisement(manufacturerData = appleMessage(0x77)))

        assertEquals(BleKind.Unknown, result.kind)
        assertEquals("Apple", result.maker)
        assertNull(result.subtype)
    }

    @Test
    fun `Apple data with a length that overruns does not fail`() {
        val result = classify(advertisement(manufacturerData = mapOf(BleClassifier.APPLE to byteArrayOf(0x10, 0x7F))))

        assertEquals(BleKind.Phone, result.kind)
    }

    @Test
    fun `Microsoft scenarios`() {
        assertEquals(BleKind.Computer to BleModel.WindowsDevice, kindAndModel(advertisement(manufacturerData = mapOf(BleClassifier.MICROSOFT to byteArrayOf(0x01, 0x09)))))
        assertEquals(BleKind.Accessory to BleModel.SwiftPair, kindAndModel(advertisement(manufacturerData = mapOf(BleClassifier.MICROSOFT to byteArrayOf(0x03, 0x00)))))
        assertEquals("Microsoft", classify(advertisement(manufacturerData = mapOf(BleClassifier.MICROSOFT to byteArrayOf(0x7E)))).maker)
    }

    @Test
    fun `company IDs without a rule name only the maker`() {
        listOf(BleClassifier.SAMSUNG to "Samsung", BleClassifier.GOOGLE to "Google", BleClassifier.GARMIN to "Garmin").forEach { (id, maker) ->
            val result = classify(advertisement(manufacturerData = mapOf(id to byteArrayOf(1))))

            assertEquals(BleKind.Unknown, result.kind)
            assertEquals(maker, result.maker)
        }
    }

    @Test
    fun `listed companies name the maker`() {
        mapOf(
            0x0002 to "Intel", 0x000A to "Qualcomm", 0x0059 to "Nordic Semiconductor", 0x009E to "Bose", 0x00C4 to "LG", 0x012D to "Sony",
            0x0171 to "Amazon", 0x01AB to "Meta", 0x01DA to "Logitech", 0x027D to "Huawei", 0x038F to "Xiaomi", 0x0057 to "Harman (JBL)", 0x006B to "Polar",
        ).forEach { (id, maker) -> assertEquals(maker, classify(advertisement(manufacturerData = mapOf(id to byteArrayOf(1)))).maker) }
    }

    @Test
    fun `an unlisted company has no maker`() {
        val result = classify(advertisement(manufacturerData = mapOf(0x1234 to byteArrayOf(1))))

        assertNull(result.maker)
        assertEquals(0x1234, result.companyId)
    }

    @Test
    fun `tracker services`() {
        assertEquals(BleKind.Tracker to BleModel.Tile, kindAndModel(advertisement(serviceUuids = setOf(0xFEED))))
        assertEquals(BleKind.Tracker to BleModel.Tile, kindAndModel(advertisement(serviceData = mapOf(0xFEEC to byteArrayOf(1)))))
        assertEquals(BleKind.Tracker to BleModel.SamsungSmartTag, kindAndModel(advertisement(serviceData = mapOf(0xFD5A to byteArrayOf(1)))))
        assertEquals("Tile", classify(advertisement(serviceUuids = setOf(0xFEED))).maker)
        assertEquals("Samsung", classify(advertisement(serviceUuids = setOf(0xFD5A))).maker)
    }

    @Test
    fun `Eddystone frames 0x40 and 0x41 are Google's Find My Device network and the others are Eddystone`() {
        assertEquals(BleKind.Tracker to BleModel.GoogleFindMyDevice, kindAndModel(advertisement(serviceData = mapOf(0xFEAA to byteArrayOf(0x40, 1)))))
        assertEquals(BleKind.Tracker to BleModel.GoogleFindMyDevice, kindAndModel(advertisement(serviceData = mapOf(0xFEAA to byteArrayOf(0x41, 1)))))
        assertEquals(BleKind.Beacon to BleModel.Eddystone, kindAndModel(advertisement(serviceData = mapOf(0xFEAA to byteArrayOf(0x00, 1)))))
        assertEquals(BleKind.Beacon to BleModel.Eddystone, kindAndModel(advertisement(serviceUuids = setOf(0xFEAA))))
    }

    @Test
    fun `other services`() {
        assertEquals(BleKind.Accessory to BleModel.FastPair, kindAndModel(advertisement(serviceData = mapOf(0xFE2C to byteArrayOf(1, 2, 3)))))
        assertEquals(BleKind.Phone to BleModel.ExposureNotification, kindAndModel(advertisement(serviceData = mapOf(0xFD6F to byteArrayOf(1)))))
        assertEquals(BleKind.Input to BleModel.InputDevice, kindAndModel(advertisement(serviceUuids = setOf(0x1812))))
        assertEquals(BleKind.Wearable to BleModel.HeartRateSensor, kindAndModel(advertisement(serviceUuids = setOf(0x180D))))
    }

    @Test
    fun `the Battery service alone says nothing about the kind`() {
        assertEquals(BleKind.Unknown, classify(advertisement(serviceUuids = setOf(0x180F))).kind)
    }

    @Test
    fun `appearance categories`() {
        fun kind(appearance: Int) = classify(advertisement(appearance = appearance)).kind

        assertEquals(BleKind.Phone, kind(0x0040))
        assertEquals(BleKind.Computer, kind(0x0080))
        assertEquals(BleKind.Wearable, kind(0x00C1))
        assertEquals(BleKind.Tv, kind(0x0141))
        assertEquals(BleKind.Tracker, kind(0x0200))
        assertEquals(BleKind.Tracker, kind(0x0240))
        assertEquals(BleKind.Wearable, kind(0x0341))
        assertEquals(BleKind.Input, kind(0x03C1))
        assertEquals(BleKind.Earbuds, kind(0x0901))
        assertEquals(BleKind.Unknown, kind(0x0000))
    }

    @Test
    fun `a rule beats the appearance`() {
        val ad = advertisement(manufacturerData = appleMessage(0x12), appearance = 0x0040)

        assertEquals(BleKind.Tracker, classify(ad).kind)
    }

    @Test
    fun `nothing to go on is unknown`() {
        val result = classify(advertisement())

        assertEquals(BleClassification(BleKind.Unknown, null, null, null, null), result)
    }
}
