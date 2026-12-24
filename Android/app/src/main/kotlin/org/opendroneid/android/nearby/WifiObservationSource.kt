package org.opendroneid.android.nearby

import kotlinx.coroutines.flow.Flow
import org.opendroneid.android.scan.WifiAvailability

/**
 * Where the nearby-devices feature gets its networks: the phone's own Wi-Fi scan, or later an
 * external scanner. Nothing past it sees an Android type.
 */
interface WifiObservationSource {
    /** Each batch of networks heard, while collected. */
    fun observations(): Flow<List<WifiNetwork>>

    /** Whether the source can hear anything, and why not. */
    fun availability(): Flow<WifiAvailability>
}
