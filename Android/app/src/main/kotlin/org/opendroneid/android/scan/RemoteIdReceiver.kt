/*
 * Copyright (C) 2019 Intel Corporation
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 */
package org.opendroneid.android.scan

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.opendroneid.android.log.CsvLogState
import org.opendroneid.android.log.LogWriter
import org.opendroneid.android.protocol.LatLon
import org.opendroneid.android.store.Drone
import org.opendroneid.android.store.DroneStore

private val logger = KotlinLogging.logger {}

/**
 * Runs the Bluetooth, Wi-Fi beacon and Wi-Fi Aware scanners into one [DroneStore], and writes
 * every sighting to the CSV log when one is set. Sightings are handled in [scope], one at a
 * time, off the main thread by default. Debug builds log every sighting, and every build logs
 * a count per transport every 10 s.
 *
 * Call [start] when the screen is visible and [stop] when it isn't. The application holds one for
 * the whole process, so the scanning and the screens share it.
 * Bluetooth and Wi-Fi Aware scanning can each be switched off on their own while it runs.
 */
class RemoteIdReceiver(
    private val scanners: RemoteIdScanners,
    private val store: DroneStore = DroneStore(),
    /** Must run one coroutine at a time: [DroneStore] isn't thread-safe. */
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1)),
) {
    private var scanning: Job? = null

    /** Sightings per transport since the last summary line. */
    private val heard = IntArray(Transport.entries.size)

    private val _bluetoothEnabled = MutableStateFlow(true)
    private val _wifiAwareEnabled = MutableStateFlow(true)

    /** Whether the Bluetooth scans (and the diagnostic scan) run; on by default. */
    val bluetoothEnabled: StateFlow<Boolean> = _bluetoothEnabled.asStateFlow()

    /** Whether the Wi-Fi Aware subscription runs; on by default. */
    val wifiAwareEnabled: StateFlow<Boolean> = _wifiAwareEnabled.asStateFlow()

    /** Every drone in range. */
    val drones: StateFlow<List<Drone>> = store.state

    /** The phone's last position, for the distance to each drone. Null until known. */
    @Volatile
    var receiverPosition: LatLon? = null

    /** Where sightings are logged; null for no log. */
    @Volatile
    private var csvWriter: LogWriter? = null

    private val _csvLog = MutableStateFlow<CsvLogState>(CsvLogState.Off)

    /** Whether sightings are written to a CSV log, and where. */
    val csvLog: StateFlow<CsvLogState> = _csvLog.asStateFlow()

    /** Writes every sighting to [writer] from now on, or to nothing when it's null. */
    fun logTo(state: CsvLogState, writer: LogWriter? = null) {
        csvWriter = writer
        _csvLog.value = state
    }

    fun setBluetoothEnabled(enabled: Boolean) {
        logger.info { "RemoteIdReceiver.setBluetoothEnabled: enabled:$enabled" }
        _bluetoothEnabled.value = enabled
    }

    fun setWifiAwareEnabled(enabled: Boolean) {
        logger.info { "RemoteIdReceiver.setWifiAwareEnabled: enabled:$enabled" }
        _wifiAwareEnabled.value = enabled
    }

    /** Starts scanning. Each scanner checks its own permissions and radio, and logs when it can't run. */
    fun start() {
        if (scanning?.isActive != true) {
            scanning = scope.launch {
                launch {
                    merge(
                        _bluetoothEnabled.whileOn { scanners.bluetooth.sightings() },
                        scanners.wifiBeacon.sightings(),
                        _wifiAwareEnabled.whileOn { scanners.wifiAware.sightings() },
                    ).collect(::onSighting)
                }
                launch {
                    while (isActive) {
                        delay(EXPIRE_CHECK_MILLIS)
                        store.expire()
                    }
                }
                scanners.diagnostic?.let { scan -> launch { _bluetoothEnabled.collectLatest { on -> if (on) scan.run() } } }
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
    fun clear() {
        scope.launch { store.clear() }
    }

    fun close() {
        stop()
        scope.cancel()
    }

    private fun onSighting(sighting: Sighting) {
        heard[sighting.transport.ordinal]++
        logger.debug { sighting.summary() }
        val drone = store.onSighting(sighting, receiverPosition)
        csvWriter?.log(sighting, drone?.distanceM)
    }

    /** [sightings] while this is true; switching it off cancels the scan underneath. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun StateFlow<Boolean>.whileOn(sightings: () -> Flow<Sighting>): Flow<Sighting> =
        flatMapLatest { on -> if (on) sightings() else emptyFlow() }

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
