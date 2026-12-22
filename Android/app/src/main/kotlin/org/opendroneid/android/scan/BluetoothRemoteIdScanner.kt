/*
 * Copyright (C) 2019 Intel Corporation
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 */
package org.opendroneid.android.scan

import android.Manifest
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
import androidx.core.content.ContextCompat
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import org.opendroneid.android.protocol.OdidFrames

private val logger = KotlinLogging.logger {}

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
    fun sightings(): Flow<Sighting> = callbackFlow {
        val scanner = availableScanner()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                toSighting(result)?.let { trySend(it) }
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                logger.debug { "BluetoothRemoteIdScanner.onBatchScanResults: results.size:${results.size}" }
                results.mapNotNull(::toSighting).forEach { trySend(it) }
            }

            override fun onScanFailed(errorCode: Int) {
                logger.error { "BluetoothRemoteIdScanner.onScanFailed: errorCode:${scanFailureName(errorCode)}" }
                close()
            }
        }

        if (scanner == null) {
            logger.warn { "BluetoothRemoteIdScanner.sightings: isEnabled:${adapter?.isEnabled}, hasScanPermission:${hasScanPermission()}" }
            close()
        } else {
            supportsLongRange().let { isLongRangeSupported ->
                logger.info { "BluetoothRemoteIdScanner.sightings: isLongRangeSupported:$isLongRangeSupported" }
                scanner.startScan(listOf(remoteIdFilter()), scanSettings(isLongRangeSupported), callback)
            }
        }

        awaitClose { scanner?.let { stopQuietly(it, callback) } }
    }

    internal fun hasScanPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
            PackageManager.PERMISSION_GRANTED

    internal fun supportsLongRange(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            adapter?.let { it.isLeCodedPhySupported && it.isLeExtendedAdvertisingSupported } == true

    private fun availableScanner(): BluetoothLeScanner? =
        adapter?.takeIf { it.isEnabled && hasScanPermission() }?.bluetoothLeScanner

    /** Service data for UUID 0xFFFA that starts with the Open Drone ID app code. */
    private fun remoteIdFilter(): ScanFilter =
        ScanFilter.Builder().setServiceData(SERVICE_UUID, byteArrayOf(OdidFrames.APP_CODE.toByte())).build()

    private fun scanSettings(longRange: Boolean): ScanSettings =
        ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).apply {
            if (longRange && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                setLegacy(false).setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
            }
        }.build()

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

    private fun stopQuietly(scanner: BluetoothLeScanner, callback: ScanCallback) {
        try {
            logger.info { "BluetoothRemoteIdScanner.stopQuietly:" }
            scanner.stopScan(callback)
        } catch (e: IllegalStateException) {
            // Bluetooth was turned off while scanning; the scan has already stopped.
            logger.debug(e) { "BluetoothRemoteIdScanner.stopQuietly:" }
        } catch (e: SecurityException) {
            logger.warn(e) { "BluetoothRemoteIdScanner.stopQuietly:" }
        }
    }

    /** The error's constant name, or the number when Android adds one this doesn't know. */
    private fun scanFailureName(errorCode: Int): String = when (errorCode) {
        ScanCallback.SCAN_FAILED_ALREADY_STARTED -> "SCAN_FAILED_ALREADY_STARTED"
        ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED -> "SCAN_FAILED_APPLICATION_REGISTRATION_FAILED"
        ScanCallback.SCAN_FAILED_INTERNAL_ERROR -> "SCAN_FAILED_INTERNAL_ERROR"
        ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED -> "SCAN_FAILED_FEATURE_UNSUPPORTED"
        else -> "$errorCode"
    }

    internal companion object {

        /** 0xFFFA as a full 128-bit Bluetooth UUID. */
        val SERVICE_UUID: ParcelUuid = ParcelUuid.fromString("0000fffa-0000-1000-8000-00805f9b34fb")
    }
}
