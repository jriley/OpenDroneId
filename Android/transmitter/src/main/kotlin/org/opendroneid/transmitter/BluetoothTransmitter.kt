package org.opendroneid.transmitter

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.os.ParcelUuid
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val logger = KotlinLogging.logger {}

/**
 * Advertises [drone] as Remote ID over Bluetooth: one message per legacy (BT4) advertisement,
 * changed every [rotateMillis], and, where the phone supports it, every message in one pack on
 * the LE Coded PHY (BT5 long range), refreshed every [packMillis].
 *
 * The caller checks BLUETOOTH_ADVERTISE before [start].
 */
class BluetoothTransmitter(
    private val adapter: BluetoothAdapter?,
    private val drone: FakeDrone,
    private val scope: CoroutineScope,
    private val rotateMillis: Long = 200,
    private val packMillis: Long = 1_000,
) {
    data class Status(val legacy: String = "stopped", val longRange: String = "stopped", val advertisements: Int = 0)

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    private var legacySet: AdvertisingSet? = null
    private var longRangeSet: AdvertisingSet? = null
    private var job: Job? = null
    private var counter = 0

    private val legacyCallback = callback(
        onStarted = { set -> legacySet = set; update { copy(legacy = "advertising") } },
        onFailed = { reason -> update { copy(legacy = "failed: $reason") } },
    )
    private val longRangeCallback = callback(
        onStarted = { set -> longRangeSet = set; update { copy(longRange = "advertising") } },
        onFailed = { reason -> update { copy(longRange = "failed: $reason") } },
    )

    val supportsLongRange: Boolean
        get() = adapter?.let { it.isLeCodedPhySupported && it.isLeExtendedAdvertisingSupported } == true

    @SuppressLint("MissingPermission") // The caller checks BLUETOOTH_ADVERTISE.
    fun start() {
        val advertiser = adapter?.takeIf { it.isEnabled }?.bluetoothLeAdvertiser
        if (advertiser == null) {
            update { copy(legacy = "Bluetooth is off", longRange = "Bluetooth is off") }
        } else if (job == null) {
            val legacyParameters = AdvertisingSetParameters.Builder()
                .setLegacyMode(true)
                .setConnectable(false)
                .setScannable(false)
                .setInterval(AdvertisingSetParameters.INTERVAL_LOW)
                .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
                .build()
            advertiser.startAdvertisingSet(legacyParameters, nextLegacyData(drone.basicIdOnly()), null, null, null, legacyCallback)
            if (supportsLongRange) {
                val longRangeParameters = AdvertisingSetParameters.Builder()
                    .setLegacyMode(false)
                    .setConnectable(false)
                    .setScannable(false)
                    .setPrimaryPhy(BluetoothDevice.PHY_LE_CODED)
                    .setSecondaryPhy(BluetoothDevice.PHY_LE_CODED)
                    .setInterval(AdvertisingSetParameters.INTERVAL_LOW)
                    .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
                    .build()
                advertiser.startAdvertisingSet(longRangeParameters, nextPackData(), null, null, null, longRangeCallback)
            } else {
                update { copy(longRange = "not supported on this phone") }
            }
            job = scope.launch { rotate() }
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        job?.cancel()
        job = null
        adapter?.bluetoothLeAdvertiser?.let { advertiser ->
            advertiser.stopAdvertisingSet(legacyCallback)
            if (supportsLongRange) advertiser.stopAdvertisingSet(longRangeCallback)
        }
        legacySet = null
        longRangeSet = null
        update { Status() }
    }

    @SuppressLint("MissingPermission")
    private suspend fun rotate() {
        var sincePack = 0L
        while (scope.isActive) {
            drone.messageCycle().forEach { message ->
                delay(rotateMillis)
                legacySet?.setAdvertisingData(nextLegacyData(message))
                sincePack += rotateMillis
                if (sincePack >= packMillis) {
                    sincePack = 0
                    longRangeSet?.setAdvertisingData(nextPackData())
                }
            }
        }
    }

    private fun nextLegacyData(message: ByteArray): AdvertiseData = serviceData(message)

    private fun nextPackData(): AdvertiseData = serviceData(OdidEncoder.pack(drone.allMessages()))

    private fun serviceData(payload: ByteArray): AdvertiseData {
        counter = (counter + 1) and 0xFF
        update { copy(advertisements = advertisements + 1) }
        return AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addServiceData(SERVICE_UUID, OdidEncoder.bluetoothServiceData(counter, payload))
            .build()
    }

    private fun update(change: Status.() -> Status) {
        _status.value = _status.value.change()
    }

    private fun callback(onStarted: (AdvertisingSet) -> Unit, onFailed: (String) -> Unit) =
        object : AdvertisingSetCallback() {
            override fun onAdvertisingSetStarted(set: AdvertisingSet?, txPower: Int, status: Int) {
                if (set != null && status == ADVERTISE_SUCCESS) {
                    logger.info { "Advertising set started, tx power $txPower dBm" }
                    onStarted(set)
                } else {
                    logger.error { "Advertising set failed: ${failureName(status)}" }
                    onFailed(failureName(status))
                }
            }

            override fun onAdvertisingDataSet(set: AdvertisingSet?, status: Int) {
                if (status != ADVERTISE_SUCCESS) logger.warn { "Setting advertising data failed: ${failureName(status)}" }
            }
        }

    private fun failureName(status: Int): String = when (status) {
        AdvertisingSetCallback.ADVERTISE_FAILED_DATA_TOO_LARGE -> "data too large"
        AdvertisingSetCallback.ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "too many advertisers"
        AdvertisingSetCallback.ADVERTISE_FAILED_ALREADY_STARTED -> "already started"
        AdvertisingSetCallback.ADVERTISE_FAILED_INTERNAL_ERROR -> "internal error"
        AdvertisingSetCallback.ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "feature unsupported"
        else -> "status $status"
    }

    private companion object {
        val SERVICE_UUID: ParcelUuid = ParcelUuid.fromString("0000fffa-0000-1000-8000-00805f9b34fb")
    }
}
