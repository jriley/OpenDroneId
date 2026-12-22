package org.opendroneid.android.scan

import kotlinx.coroutines.flow.Flow

/** A scanner as [RemoteIdReceiver] uses it: it scans while [sightings] is collected. */
interface SightingSource {
    fun sightings(): Flow<Sighting>
}
