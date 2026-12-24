package org.opendroneid.android.bluetooth

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import org.opendroneid.android.scan.BluetoothAvailability
import org.opendroneid.android.scan.BluetoothScanSource

/** The phone's Bluetooth LE scan, as advertisements. */
class PhoneBluetoothObservationSource(private val scans: BluetoothScanSource) : BluetoothObservationSource {
    override fun observations(): Flow<List<BleAdvertisement>> =
        scans.batches()
            .filter { it.advertisements.isNotEmpty() }
            .map { batch -> batch.advertisements.map { BleAdvertisementParser.parse(it.address, it.rssiDbm, it.isConnectable, it.record) } }

    override fun availability(): Flow<BluetoothAvailability> = scans.batches().map { it.availability }.distinctUntilChanged()
}
