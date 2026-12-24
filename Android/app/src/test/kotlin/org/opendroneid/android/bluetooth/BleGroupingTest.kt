package org.opendroneid.android.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BleGroupingTest {
    private val classifier = BleClassifier()

    private fun record(
        serial: Int,
        first: Long,
        last: Long,
        firstRssi: Int = -60,
        rssi: Int = -60,
        ad: BleAdvertisement = advertisement(address = "addr-$serial", manufacturerData = appleMessage(0x10)),
    ): BleRecord {
        val classification = classifier.classify(ad)
        return BleRecord(serial, ad, classification, BleFingerprint.of(ad, classification), first, last, firstRssi, rssi)
    }

    /** Grouped as of long after every record, so none is still being heard. */
    private fun group(records: List<BleRecord>, now: Long = 1_000_000) = BleGrouping.group(records, now)

    private fun serials(chains: List<List<BleRecord>>) = chains.map { chain -> chain.map { it.serial } }

    @Test
    fun `an address that follows another after a short gap is the same device`() {
        val chains = group(listOf(record(1, 0, 100_000), record(2, 110_000, 200_000)))

        assertEquals(listOf(listOf(1, 2)), serials(chains))
    }

    @Test
    fun `an address still being heard is not replaced by a new one`() {
        val records = listOf(record(1, 0, 100_000), record(2, 100_000, 100_000))

        assertEquals(2, group(records, now = 100_000 + BleGrouping.MIN_SILENCE_MILLIS - 1).size)
        assertEquals(1, group(records, now = 100_000 + BleGrouping.MIN_SILENCE_MILLIS).size)
    }

    @Test
    fun `addresses first heard together are two devices`() {
        assertEquals(2, group(listOf(record(1, 0, 0), record(2, 0, 0)), now = 0).size)
    }

    @Test
    fun `addresses heard at the same time are two devices`() {
        val chains = group(listOf(record(1, 0, 100_000), record(2, 50_000, 150_000)))

        assertEquals(listOf(listOf(1), listOf(2)), serials(chains))
    }

    @Test
    fun `a gap longer than the maximum starts a new device`() {
        val chains = group(listOf(record(1, 0, 10_000), record(2, 10_000 + BleGrouping.MAX_GAP_MILLIS + 1, 80_000)))

        assertEquals(2, chains.size)
    }

    @Test
    fun `a small overlap at the change is allowed`() {
        val chains = group(listOf(record(1, 0, 10_000), record(2, 10_000 - BleGrouping.MAX_OVERLAP_MILLIS, 80_000)))

        assertEquals(1, chains.size)
    }

    @Test
    fun `a very different signal is another device`() {
        val chains = group(listOf(record(1, 0, 10_000, rssi = -45), record(2, 12_000, 80_000, firstRssi = -45 - BleGrouping.MAX_RSSI_DIFFERENCE_DB - 1)))

        assertEquals(2, chains.size)
    }

    @Test
    fun `a similar signal is the same device`() {
        val chains = group(listOf(record(1, 0, 10_000, rssi = -45), record(2, 12_000, 80_000, firstRssi = -45 - BleGrouping.MAX_RSSI_DIFFERENCE_DB)))

        assertEquals(1, chains.size)
    }

    @Test
    fun `different fingerprints are never joined`() {
        val phone = advertisement(manufacturerData = appleMessage(0x10))
        val earbuds = advertisement(manufacturerData = appleMessage(0x07))

        val chains = group(listOf(record(1, 0, 10_000, ad = phone), record(2, 12_000, 80_000, ad = earbuds)))

        assertEquals(2, chains.size)
    }

    @Test
    fun `the name is part of the fingerprint`() {
        val a = advertisement(manufacturerData = appleMessage(0x10), name = "Alpha")
        val b = advertisement(manufacturerData = appleMessage(0x10), name = "Beta")

        assertEquals(2, group(listOf(record(1, 0, 10_000, ad = a), record(2, 12_000, 80_000, ad = b))).size)
    }

    @Test
    fun `advertisements with nothing identifying are never joined`() {
        val bare = advertisement()

        assertTrue(BleFingerprint.of(bare, classifier.classify(bare)).isEmpty)
        assertEquals(2, group(listOf(record(1, 0, 10_000, ad = bare), record(2, 12_000, 80_000, ad = bare))).size)
    }

    @Test
    fun `the chain a record joins is the one that ended closest before it`() {
        val chains = group(
            listOf(
                record(1, 0, 10_000),
                record(2, 1_000, 20_000),
                record(3, 25_000, 90_000),
            ),
        )

        assertEquals(listOf(listOf(1), listOf(2, 3)), serials(chains))
    }

    @Test
    fun `addresses broadcasting the same UAS ID are one drone even when heard together at the same signal`() {
        val a = advertisement(address = "legacy", serviceData = mapOf(0xFFFA to byteArrayOf(0x0D)), uasId = "DRONE-1")
        val b = advertisement(address = "long-range", serviceData = mapOf(0xFFFA to byteArrayOf(0x0D)), uasId = "DRONE-1")

        val chains = group(listOf(record(1, 0, 100_000, ad = a), record(2, 5_000, 100_000, ad = b)), now = 100_000)

        assertEquals(listOf(listOf(1, 2)), serials(chains))
    }

    @Test
    fun `different UAS IDs are different drones`() {
        val a = advertisement(address = "a", uasId = "DRONE-1")
        val b = advertisement(address = "b", uasId = "DRONE-2")

        assertEquals(2, group(listOf(record(1, 0, 100_000, ad = a), record(2, 0, 100_000, ad = b)), now = 100_000).size)
    }

    @Test
    fun `a drone address that has not sent its ID yet is still chained as before`() {
        val withoutId = advertisement(serviceData = mapOf(0xFFFA to byteArrayOf(0x0D)))

        val chains = group(listOf(record(1, 0, 10_000, ad = withoutId), record(2, 20_000, 80_000, ad = withoutId)))

        assertEquals(listOf(listOf(1, 2)), serials(chains))
    }

    @Test
    fun `a chain of three rotations is one device`() {
        val chains = group(listOf(record(3, 220_000, 300_000), record(1, 0, 100_000), record(2, 110_000, 210_000)))

        assertEquals(listOf(listOf(1, 2, 3)), serials(chains))
    }

    @Test
    fun `a services set is part of the fingerprint`() {
        val a = advertisement(serviceUuids = setOf(0x180D))
        val b = advertisement(serviceUuids = setOf(0x1812))

        assertFalse(BleFingerprint.of(a, classifier.classify(a)) == BleFingerprint.of(b, classifier.classify(b)))
    }
}
