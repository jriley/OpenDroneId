package org.opendroneid.android.bluetooth

import kotlinx.coroutines.flow.Flow
import org.opendroneid.android.scan.BluetoothAvailability

/**
 * Where the Bluetooth inventory gets its advertisements: the phone's own Bluetooth LE scan, or
 * later an external scanner. Nothing past it sees an Android type.
 */
interface BluetoothObservationSource {
    /** Each window of advertisements heard, while collected. */
    fun observations(): Flow<List<BleAdvertisement>>

    /** Whether the source can hear anything, and why not. */
    fun availability(): Flow<BluetoothAvailability>
}
