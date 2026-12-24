/*
 * Copyright (C) 2021 Skydio Inc
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *  http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.opendroneid.android.scan

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.opendroneid.android.protocol.OdidFrames

private val logger = KotlinLogging.logger {}

/**
 * Scans for Remote ID in Wi-Fi beacons (vendor-specific element, OUI FA:0B:BC). It reads the
 * results of the one Wi-Fi scan in [scans], which also feeds the nearby-devices feature, and asks
 * for nothing itself.
 *
 * Android limits a foreground app to 4 Wi-Fi scans every 2 minutes unless scan throttling is
 * turned off in Developer options, so beacon-only drones update every 30 seconds or so.
 */
class WifiBeaconScanner(private val scans: WifiScanSource) : SightingSource {
    val isSupported: Boolean
        get() = scans.isSupported

    /**
     * Sightings while collected. Wi-Fi must be on, ACCESS_FINE_LOCATION granted and Location
     * switched on, or the scan results are empty. The results are read and parsed in the
     * collector's context, not on the main thread the broadcast arrives on.
     */
    override fun sightings(): Flow<Sighting> = flow {
        // A cached result comes back in later scans; only report each beacon once.
        val lastSeenMicros = HashMap<String, Long>()
        scans.batches().collect { batch ->
            val results = batch.networks
            val fresh = results.filter { (lastSeenMicros[it.bssid] ?: Long.MIN_VALUE) < it.timestampMicros }
            fresh.forEach { lastSeenMicros[it.bssid] = it.timestampMicros }
            fresh.forEach { logger.trace { describe(it) } }
            val sightings = fresh.flatMap(::toSightings)
            logger.debug { "WifiBeaconScanner.sightings: results.size:${results.size}, fresh.size:${fresh.size}, sightings.size:${sightings.size}" }
            sightings.forEach { emit(it) }
        }
    }

    private fun toSightings(result: ScannedNetwork): List<Sighting> =
        result.vendorElements
            .filter(OdidFrames::isWifiRemoteIdElement)
            .map { element ->
                Sighting(
                    transport = Transport.WIFI_BEACON,
                    address = result.bssid,
                    rssi = result.rssiDbm,
                    timestampNanos = result.timestampMicros * 1000,
                    payload = element.copyOfRange(OdidFrames.WIFI_COUNTER_INDEX, element.size),
                    frame = OdidFrames.fromWifiVendorElement(element),
                )
            }

    /** One network for the trace log: name, BSSID, band, signal and each vendor element's OUI and type. */
    private fun describe(result: ScannedNetwork): String {
        val vendors = result.vendorElements.map { element ->
            element.take(4).joinToString(":") { "%02X".format(it.toInt() and 0xFF) }
        }
        return "Network \"${result.ssid}\" ${result.bssid} ${result.frequencyMhz} MHz ${result.rssiDbm} dBm, vendor elements (OUI:type) $vendors"
    }
}
