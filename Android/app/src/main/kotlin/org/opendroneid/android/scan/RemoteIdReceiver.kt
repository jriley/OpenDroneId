/*
 * Copyright (C) 2019 Intel Corporation
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 */
package org.opendroneid.android.scan

import android.content.Context
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.opendroneid.android.log.LogWriter
import org.opendroneid.android.protocol.LatLon
import org.opendroneid.android.store.Drone
import org.opendroneid.android.store.DroneStore

/**
 * Runs the Bluetooth, Wi-Fi beacon and Wi-Fi Aware scanners into one [DroneStore], and writes
 * every sighting to the CSV log when one is set. Everything runs on the main thread.
 *
 * Call [start] when the screen is visible and [stop] when it isn't, then [close] when done.
 */
class RemoteIdReceiver(context: Context) {
    private val bluetooth = BluetoothRemoteIdScanner(context)
    private val wifiBeacon = WifiBeaconScanner(context)
    private val wifiAware = WifiAwareScanner(context)
    private val store = DroneStore(System::currentTimeMillis)
    private val scope = MainScope()
    private var scanning: Job? = null

    /** Every drone in range. */
    val drones: StateFlow<List<Drone>> = store.state

    /** The phone's last position, for the distance to each drone. Null until known. */
    @Volatile
    var receiverPosition: LatLon? = null

    /** Where sightings are logged; null for no log. */
    var logger: LogWriter? = null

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
        val drone = store.onSighting(sighting, receiverPosition)
        logger?.log(sighting, drone?.distanceM)
    }

    private companion object {
        const val EXPIRE_CHECK_MILLIS = 5_000L
    }
}
