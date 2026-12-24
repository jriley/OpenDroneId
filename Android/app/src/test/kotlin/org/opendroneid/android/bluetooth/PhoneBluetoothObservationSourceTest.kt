package org.opendroneid.android.bluetooth

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.opendroneid.android.scan.BluetoothAvailability
import org.opendroneid.android.scan.BluetoothScanBatch
import org.opendroneid.android.scan.BluetoothScanSource
import org.opendroneid.android.scan.ScannedAdvertisement

class PhoneBluetoothObservationSourceTest {
    private fun source(vararg batches: BluetoothScanBatch) = PhoneBluetoothObservationSource(
        object : BluetoothScanSource {
            override fun batches(): Flow<BluetoothScanBatch> = flowOf(*batches)
        },
    )

    @Test
    fun `it parses each window and skips windows that only report availability`() = runTest {
        val record = manufacturer(0x004C, 0x10, 0x01, 0x00) + structure(0x09, 'X'.code)
        val source = source(
            BluetoothScanBatch(BluetoothAvailability.Ready, emptyList()),
            BluetoothScanBatch(BluetoothAvailability.Ready, listOf(ScannedAdvertisement("AA:BB:CC:DD:EE:01", -42, true, record))),
        )

        val windows = source.observations().toList()

        assertEquals(1, windows.size)
        val ad = windows.single().single()
        assertEquals("AA:BB:CC:DD:EE:01", ad.address)
        assertEquals(-42, ad.rssiDbm)
        assertEquals(true, ad.isConnectable)
        assertEquals("X", ad.localName)
        assertEquals(setOf(0x004C), ad.manufacturerData.keys)
    }

    @Test
    fun `availability changes are reported once`() = runTest {
        val source = source(
            BluetoothScanBatch(BluetoothAvailability.NeedsPermission, emptyList()),
            BluetoothScanBatch(BluetoothAvailability.NeedsPermission, emptyList()),
            BluetoothScanBatch(BluetoothAvailability.Ready, emptyList()),
        )

        assertEquals(listOf(BluetoothAvailability.NeedsPermission, BluetoothAvailability.Ready), source.availability().toList())
    }
}
