/*
 * Copyright (C) 2019 Intel Corporation
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 */
package org.opendroneid.android.scan

import android.content.Context
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.opendroneid.android.BuildConfig
import org.opendroneid.android.log.LogWriter
import org.opendroneid.android.protocol.LatLon
import org.opendroneid.android.store.Drone
import org.opendroneid.android.store.DroneStore

private val logger = KotlinLogging.logger {}

/**
 * Runs the Bluetooth, Wi-Fi beacon and Wi-Fi Aware scanners into one [DroneStore], and writes
 * every sighting to the CSV log when one is set. Everything runs on the main thread.
 * Debug builds log every sighting, and every build logs a count per transport every 10 s.
 *
 * Call [start] when the screen is visible and [stop] when it isn't, then [close] when done.
 */
class RemoteIdReceiver @JvmOverloads constructor(
    context: Context,
    /** Also runs [BluetoothDiagnosticScanner], an unfiltered scan for troubleshooting. */
    runDiagnosticScan: Boolean = BuildConfig.DEBUG,
) {
    private val bluetooth = BluetoothRemoteIdScanner(context)
    private val diagnostic = if (runDiagnosticScan) BluetoothDiagnosticScanner(bluetooth) else null
    private val wifiBeacon = WifiBeaconScanner(context)
    private val wifiAware = WifiAwareScanner(context)
    private val store = DroneStore(System::currentTimeMillis)
    private val scope = MainScope()
    private var scanning: Job? = null

    /** Sightings per transport since the last summary line. */
    private val heard = IntArray(Transport.entries.size)

    /** Every drone in range. */
    val drones: StateFlow<List<Drone>> = store.state

    /** The phone's last position, for the distance to each drone. Null until known. */
    @Volatile
    var receiverPosition: LatLon? = null

    /** Where sightings are logged; null for no log. */
    var csvLog: LogWriter? = null

    val bluetoothAdapter get() = bluetooth.adapter

    /** Starts scanning. Each scanner checks its own permissions and radio, and logs when it can't run. */
    fun start() {
        if (scanning?.isActive != true) {
            scanning = scope.launch {
                launch {
                    merge(bluetooth.sightings(), wifiBeacon.sightings(), wifiAware.sightings())
                        .collect(::onSighting)
                }
                launch {
                    while (isActive) {
                        delay(EXPIRE_CHECK_MILLIS)
                        store.expire()
                    }
                }
                diagnostic?.let { launch { it.run() } }
                launch {
                    while (isActive) {
                        delay(SUMMARY_MILLIS)
                        logSummary()
                    }
                }
            }
        }
    }

    fun stop() {
        scanning?.cancel()
        scanning = null
    }

    /** Forgets every drone. */
    fun clear() = store.clear()

    fun close() {
        stop()
        scope.cancel()
    }

    private fun onSighting(sighting: Sighting) {
        heard[sighting.transport.ordinal]++
        logger.debug { sighting.summary() }
        val drone = store.onSighting(sighting, receiverPosition)
        csvLog?.log(sighting, drone?.distanceM)
    }

    /** One line per period, so a quiet log still shows that scanning runs and hears nothing. */
    private fun logSummary() {
        logger.info {
            "Last ${SUMMARY_MILLIS / 1000} s: " +
                Transport.entries.joinToString { "${it.logName} ${heard[it.ordinal]}" } +
                "; ${store.state.value.size} drones"
        }
        heard.fill(0)
    }

    private companion object {
        const val EXPIRE_CHECK_MILLIS = 5_000L
        const val SUMMARY_MILLIS = 10_000L
    }
}
