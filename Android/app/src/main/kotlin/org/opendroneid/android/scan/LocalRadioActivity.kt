package org.opendroneid.android.scan

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Which of this phone's own radios are scanning right now. */
data class LocalRadioState(val isBluetoothScanning: Boolean = false, val isWifiScanning: Boolean = false) {
    val isScanning: Boolean get() = isBluetoothScanning || isWifiScanning
}

/**
 * What the phone's own radios are doing, reported by the scanners in this package. A source that
 * brings observations from elsewhere, such as an external Wi-Fi scanner, never reports here.
 *
 * Bluetooth is scanning from the start of a scan to its stop; several scans can overlap. Wi-Fi is
 * scanning from a [wifiScanStarted] until [wifiResultsArrived], or [wifiTimeoutMillis] after the
 * last start if no results come. Thread-safe: the scanners call from the main thread and others.
 */
class LocalRadioActivity(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val wifiTimeoutMillis: Long = DEFAULT_WIFI_TIMEOUT_MILLIS,
) {
    private val lock = Any()
    private val _state = MutableStateFlow(LocalRadioState())
    private var bluetoothScans = 0
    private var wifiTimeout: Job? = null
    private var wifiGeneration = 0

    val state: StateFlow<LocalRadioState> = _state.asStateFlow()

    fun bluetoothScanStarted() = synchronized(lock) {
        bluetoothScans++
        publish()
    }

    fun bluetoothScanStopped() = synchronized(lock) {
        bluetoothScans = (bluetoothScans - 1).coerceAtLeast(0)
        publish()
    }

    /** A `startScan` that Android accepted; a refused one is not reported. */
    fun wifiScanStarted() = synchronized(lock) {
        wifiTimeout?.cancel()
        val generation = ++wifiGeneration
        wifiTimeout = scope.launch {
            delay(wifiTimeoutMillis)
            wifiTimedOut(generation)
        }
        publish()
    }

    fun wifiResultsArrived() = synchronized(lock) {
        wifiTimeout?.cancel()
        wifiTimeout = null
        publish()
    }

    private fun wifiTimedOut(generation: Int) = synchronized(lock) {
        if (generation == wifiGeneration) wifiTimeout = null
        publish()
    }

    private fun publish() {
        _state.value = LocalRadioState(isBluetoothScanning = bluetoothScans > 0, isWifiScanning = wifiTimeout != null)
    }

    companion object {
        /** A scan takes a few seconds; the next request comes 5 s after the last. */
        const val DEFAULT_WIFI_TIMEOUT_MILLIS = 10_000L
    }
}
