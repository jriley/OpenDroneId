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

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.opendroneid.android.protocol.OdidFrames

private val logger = KotlinLogging.logger {}

/**
 * Scans for Remote ID in Wi-Fi beacons (vendor-specific element, OUI FA:0B:BC).
 *
 * Android limits a foreground app to 4 Wi-Fi scans every 2 minutes unless scan throttling is
 * turned off in Developer options, so beacon-only drones update every 30 seconds or so. Asking
 * more often costs nothing: a throttled request is refused, and results from scans other apps
 * start are picked up too.
 */
class WifiBeaconScanner(
    context: Context,
    private val wifiManager: WifiManager? = context.applicationContext.getSystemService(WifiManager::class.java),
    private val scanIntervalMillis: Long = DEFAULT_SCAN_INTERVAL_MILLIS,
) : SightingSource {
    private val context = context.applicationContext

    val isSupported: Boolean
        get() = wifiManager != null && context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI)

    /**
     * Sightings while collected. Wi-Fi must be on, ACCESS_FINE_LOCATION granted and Location
     * switched on, or the scan results are empty. The results are read and parsed in the
     * collector's context, not on the main thread the broadcast arrives on.
     */
    override fun sightings(): Flow<Sighting> = flow {
        // A cached result comes back in later scans; only report each beacon once.
        val lastSeenMicros = HashMap<String, Long>()
        resultsUpdated().collect {
            val results = scanResults()
            val fresh = results.filter { (lastSeenMicros[it.BSSID] ?: Long.MIN_VALUE) < it.timestamp }
            fresh.forEach { lastSeenMicros[it.BSSID] = it.timestamp }
            fresh.forEach { logger.trace { describe(it) } }
            val sightings = fresh.flatMap(::toSightings)
            logger.debug { "WifiBeaconScanner.sightings: results.size:${results.size}, fresh.size:${fresh.size}, sightings.size:${sightings.size}" }
            sightings.forEach { emit(it) }
        }
    }

    /** Emits each time a Wi-Fi scan brings new results, and requests a scan every [scanIntervalMillis]. */
    private fun resultsUpdated(): Flow<Unit> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val updated = intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false)
                logger.trace { "WifiBeaconScanner.onReceive: updated:$updated" }
                if (updated) trySend(Unit)
            }
        }
        if (isSupported) {
            ContextCompat.registerReceiver(
                context, receiver, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            launch {
                while (isActive) {
                    requestScan()
                    delay(scanIntervalMillis)
                }
            }
        } else {
            logger.warn { "WifiBeaconScanner.resultsUpdated: isSupported:false" }
            close()
        }
        awaitClose { if (isSupported) context.unregisterReceiver(receiver) }
    }.conflate()

    @Suppress("DEPRECATION") // startScan is deprecated but still the only way to request a scan.
    private fun requestScan() {
        val started = wifiManager?.startScan() == true
        logger.trace { if (started) "Wi-Fi scan started" else "Wi-Fi scan refused (throttled or Wi-Fi off)" }
    }

    @SuppressLint("MissingPermission") // Checked first.
    private fun scanResults(): List<ScanResult> =
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            wifiManager?.scanResults.orEmpty()
        } else {
            logger.warn { "Wi-Fi scan results need ACCESS_FINE_LOCATION" }
            emptyList()
        }

    private fun toSightings(result: ScanResult): List<Sighting> =
        vendorElements(result)
            .filter(OdidFrames::isWifiRemoteIdElement)
            .map { element ->
                Sighting(
                    transport = Transport.WIFI_BEACON,
                    address = result.BSSID,
                    rssi = result.level,
                    timestampNanos = result.timestamp * 1000,
                    payload = element.copyOfRange(OdidFrames.WIFI_COUNTER_INDEX, element.size),
                    frame = OdidFrames.fromWifiVendorElement(element),
                )
            }

    /** One network for the trace log: name, BSSID, band, signal and each vendor element's OUI and type. */
    private fun describe(result: ScanResult): String {
        val vendors = vendorElements(result).map { element ->
            element.take(4).joinToString(":") { "%02X".format(it.toInt() and 0xFF) }
        }
        @Suppress("DEPRECATION") // SSID is deprecated for wifiSsid on API 33+, but fine for a log line.
        return "Network \"${result.SSID}\" ${result.BSSID} ${result.frequency} MHz ${result.level} dBm, vendor elements (OUI:type) $vendors"
    }

    /** The bodies of the result's vendor-specific information elements. */
    private fun vendorElements(result: ScanResult): List<ByteArray> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            result.informationElements
                .filter { it.id == OdidFrames.WIFI_VENDOR_SPECIFIC_ELEMENT_ID }
                .map { element -> element.bytes.let { buffer -> ByteArray(buffer.remaining()).also { buffer.get(it) } } }
        } else {
            hiddenVendorElements(result)
        }

    /**
     * Before Android 11 the information elements are a hidden field; read them by reflection,
     * as the Java receiver did. Returns nothing if the field isn't there.
     */
    private fun hiddenVendorElements(result: ScanResult): List<ByteArray> =
        try {
            (ScanResult::class.java.getField("informationElements").get(result) as? Array<*>)
                .orEmpty()
                .filterNotNull()
                .filter { it.javaClass.getField("id").getInt(it) == OdidFrames.WIFI_VENDOR_SPECIFIC_ELEMENT_ID }
                .mapNotNull { it.javaClass.getField("bytes").get(it) as? ByteArray }
        } catch (e: ReflectiveOperationException) {
            logger.warn(e) { "Can't read Wi-Fi information elements on this Android version" }
            emptyList()
        }

    private companion object {
        const val DEFAULT_SCAN_INTERVAL_MILLIS = 5_000L
    }
}
