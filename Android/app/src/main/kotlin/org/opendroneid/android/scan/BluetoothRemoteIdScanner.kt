/*
 * Copyright (C) 2019 Intel Corporation
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 */
package org.opendroneid.android.scan

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import org.opendroneid.android.protocol.OdidFrames

/**
 * Scans for Remote ID over Bluetooth: legacy advertising, and extended advertising on the
 * 1M and LE Coded (long range) PHYs where the phone supports them.
 */
class BluetoothRemoteIdScanner(private val context: Context) {

    /** Null when the phone has no Bluetooth. */
    val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter

    /**
     * Sightings while collected. Completes at once, after logging why, when Bluetooth is off or
     * BLUETOOTH_SCAN is not granted; collect again once that changes.
     */
    @SuppressLint("MissingPermission") // availableScanner() checks BLUETOOTH_SCAN.
    fun sightings(): Flow<Sighting> = callbackFlow {
        val scanner = availableScanner()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                toSighting(result)?.let { trySend(it) }
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.mapNotNull(::toSighting).forEach { trySend(it) }
            }

            override fun onScanFailed(errorCode: Int) {
                Log.e(TAG, "Bluetooth scan failed, error $errorCode")
                close()
            }
        }
        if (scanner == null) {
            Log.w(TAG, "Not scanning Bluetooth: adapter missing or off, or BLUETOOTH_SCAN not granted")
            close()
        } else {
            scanner.startScan(listOf(remoteIdFilter()), scanSettings(), callback)
        }
        awaitClose { scanner?.let { stopQuietly(it, callback) } }
    }

    private fun availableScanner(): BluetoothLeScanner? =
        adapter?.takeIf { it.isEnabled && hasScanPermission() }?.bluetoothLeScanner

    private fun hasScanPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
            PackageManager.PERMISSION_GRANTED

    /** Service data for UUID 0xFFFA that starts with the Open Drone ID app code. */
    private fun remoteIdFilter(): ScanFilter =
        ScanFilter.Builder().setServiceData(SERVICE_UUID, byteArrayOf(OdidFrames.APP_CODE.toByte())).build()

    private fun scanSettings(): ScanSettings {
        val builder = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
        if (supportsLongRange()) {
            builder.setLegacy(false).setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
        }
        return builder.build()
    }

    private fun supportsLongRange(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            adapter?.let { it.isLeCodedPhySupported && it.isLeExtendedAdvertisingSupported } == true

    /**
     * Reads the service data Android has already split out, so the Remote ID data is found
     * wherever it sits in the packet. Falls back to walking the raw packet.
     */
    private fun toSighting(result: ScanResult): Sighting? =
        result.scanRecord?.let { record ->
            val frame = record.getServiceData(SERVICE_UUID)?.let(OdidFrames::fromBleServiceData)
                ?: record.bytes?.let(OdidFrames::fromBleAdvertisement)
            Sighting(
                transport = transportOf(result),
                address = result.device.address,
                rssi = result.rssi,
                timestampNanos = result.timestampNanos,
                payload = record.bytes ?: ByteArray(0),
                frame = frame,
            )
        }

    private fun transportOf(result: ScanResult): Transport =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && result.primaryPhy == BluetoothDevice.PHY_LE_CODED) {
            Transport.BLUETOOTH_LONG_RANGE
        } else {
            Transport.BLUETOOTH_LEGACY
        }

    @SuppressLint("MissingPermission")
    private fun stopQuietly(scanner: BluetoothLeScanner, callback: ScanCallback) {
        try {
            scanner.stopScan(callback)
        } catch (e: IllegalStateException) {
            // Bluetooth was turned off while scanning; the scan has already stopped.
            Log.d(TAG, "stopScan after Bluetooth turned off", e)
        } catch (e: SecurityException) {
            Log.w(TAG, "stopScan without BLUETOOTH_SCAN", e)
        }
    }

    private companion object {
        const val TAG = "BluetoothRemoteId"

        /** 0xFFFA as a full 128-bit Bluetooth UUID. */
        val SERVICE_UUID: ParcelUuid = ParcelUuid.fromString("0000fffa-0000-1000-8000-00805f9b34fb")
    }
}
