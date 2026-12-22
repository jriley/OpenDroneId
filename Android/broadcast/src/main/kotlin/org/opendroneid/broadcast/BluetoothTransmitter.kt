package org.opendroneid.broadcast

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.bluetooth.le.BluetoothLeAdvertiser
import android.os.Build
import android.os.ParcelUuid
import androidx.annotation.RequiresApi
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private val logger = KotlinLogging.logger {}

/**
 * Advertises [drone] as Remote ID over Bluetooth: one message per legacy (BT4) advertisement,
 * changed every [rotateMillis], and, where the phone supports it, every message in one pack on
 * the LE Coded PHY (BT5 long range), refreshed every [packMillis].
 *
 * The caller checks BLUETOOTH_ADVERTISE before [start]. After [stop] nothing stays on the air:
 * each start gets its own callbacks, and a set that only starts after [stop] is stopped at once.
 */
@RequiresApi(Build.VERSION_CODES.O)
internal class BluetoothTransmitter(
    private val adapter: BluetoothAdapter?,
    private val drone: FakeDrone,
    private val scope: CoroutineScope,
    private val rotateMillis: Long = 200,
    private val packMillis: Long = 1_000,
) : Transmitter<BluetoothStatus> {
    private val _status = MutableStateFlow(BluetoothStatus())
    override val status: StateFlow<BluetoothStatus> = _status.asStateFlow()

    /** The current start; null when stopped. */
    private var attempt: Attempt? = null
    private var counter = 0

    private val supportsLongRange: Boolean
        get() = adapter?.let { it.isLeCodedPhySupported && it.isLeExtendedAdvertisingSupported } == true

    override val isRunning: Boolean
        get() = attempt != null

    override fun start() {
        val advertiser = adapter?.takeIf { it.isEnabled }?.bluetoothLeAdvertiser
        when {
            advertiser == null -> update { copy(legacy = "Bluetooth is off", longRange = "Bluetooth is off") }
            isRunning -> Unit
            else -> {
                update { copy(legacy = "starting", longRange = if (supportsLongRange) "starting" else "not supported on this phone") }
                attempt = Attempt(advertiser).also { it.start() }
            }
        }
    }

    override fun stop() {
        attempt?.close()
        attempt = null
        update { BluetoothStatus() }
    }

    private fun BluetoothStatus.labeled(slot: Slot, label: String): BluetoothStatus = when (slot) {
        Slot.LEGACY -> copy(legacy = label)
        Slot.LONG_RANGE -> copy(longRange = label)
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

    private fun update(change: BluetoothStatus.() -> BluetoothStatus) {
        _status.value = _status.value.change()
    }

    private fun failureName(status: Int): String = when (status) {
        AdvertisingSetCallback.ADVERTISE_FAILED_DATA_TOO_LARGE -> "data too large"
        AdvertisingSetCallback.ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "too many advertisers"
        AdvertisingSetCallback.ADVERTISE_FAILED_ALREADY_STARTED -> "already started"
        AdvertisingSetCallback.ADVERTISE_FAILED_INTERNAL_ERROR -> "internal error"
        AdvertisingSetCallback.ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "feature unsupported"
        else -> "status $status"
    }

    /** One start: its advertising sets, their callbacks and the rotation, until [close]. */
    @SuppressLint("MissingPermission") // The caller checks BLUETOOTH_ADVERTISE.
    private inner class Attempt(private val advertiser: BluetoothLeAdvertiser) {
        private val callbacks = mutableListOf<AdvertisingSetCallback>()
        private val sets = mutableMapOf<Slot, AdvertisingSet>()
        private var job: Job? = null
        private val current get() = this === attempt

        fun start() {
            startSet(Slot.LEGACY, nextLegacyData(drone.basicIdOnly()))
            if (supportsLongRange) startSet(Slot.LONG_RANGE, nextPackData())
            job = scope.launch { rotate() }
        }

        fun close() {
            job?.cancel()
            callbacks.forEach(advertiser::stopAdvertisingSet)
        }

        private fun startSet(slot: Slot, data: AdvertiseData) {
            val callback = object : AdvertisingSetCallback() {
                override fun onAdvertisingSetStarted(set: AdvertisingSet?, txPower: Int, status: Int) {
                    when {
                        current.not() -> {
                            logger.info { "BluetoothTransmitter.onAdvertisingSetStarted: isCurrent:false, slot:$slot" }
                            advertiser.stopAdvertisingSet(this)
                        }
                        set != null && status == ADVERTISE_SUCCESS -> {
                            logger.info { "BluetoothTransmitter.onAdvertisingSetStarted: txPower:$txPower, isCurrent:true, slot:$slot" }
                            sets[slot] = set
                            update { labeled(slot, "advertising") }
                        }
                        else -> {
                            logger.error { "BluetoothTransmitter.onAdvertisingSetStarted: status:${failureName(status)}, slot:$slot" }
                            if (slot == Slot.LEGACY) end()
                            update { labeled(slot, "failed: ${failureName(status)}") }
                        }
                    }
                }

                override fun onAdvertisingSetStopped(set: AdvertisingSet?) {
                    logger.info { "BluetoothTransmitter.onAdvertisingSetStopped: isCurrent:$current, slot:$slot" }
                }

                override fun onAdvertisingDataSet(set: AdvertisingSet?, status: Int) {
                    if (status != ADVERTISE_SUCCESS) logger.warn { "BluetoothTransmitter.onAdvertisingDataSet: status:${failureName(status)}, slot:$slot" }
                }
            }
            callbacks += callback
            advertiser.startAdvertisingSet(slot.parameters, data, null, null, null, callback)
        }

        /** Without the legacy set the transport can't run: stop the rest, so the toggle reads Start again. */
        private fun end() {
            close()
            attempt = null
            update { copy(longRange = "stopped") }
        }

        private suspend fun rotate() {
            var sincePack = 0L
            while (true) { // Ends when close() cancels the job, at the next delay.
                drone.messageCycle().forEach { message ->
                    delay(rotateMillis)
                    sets[Slot.LEGACY]?.setAdvertisingData(nextLegacyData(message))
                    sincePack += rotateMillis
                    if (sincePack >= packMillis) {
                        sincePack = 0
                        sets[Slot.LONG_RANGE]?.setAdvertisingData(nextPackData())
                    }
                }
            }
        }
    }

    /** The two advertising sets: one message at a time on legacy BT4, and the pack on BT5 long range. */
    private enum class Slot(val parameters: AdvertisingSetParameters) {
        LEGACY(
            AdvertisingSetParameters.Builder()
                .setLegacyMode(true)
                .setConnectable(false)
                .setScannable(false)
                .setInterval(AdvertisingSetParameters.INTERVAL_LOW)
                .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
                .build(),
        ),
        LONG_RANGE(
            AdvertisingSetParameters.Builder()
                .setLegacyMode(false)
                .setConnectable(false)
                .setScannable(false)
                .setPrimaryPhy(BluetoothDevice.PHY_LE_CODED)
                .setSecondaryPhy(BluetoothDevice.PHY_LE_CODED)
                .setInterval(AdvertisingSetParameters.INTERVAL_LOW)
                .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
                .build(),
        ),
    }

    private companion object {
        val SERVICE_UUID: ParcelUuid = ParcelUuid.fromString("0000fffa-0000-1000-8000-00805f9b34fb")
    }
}
