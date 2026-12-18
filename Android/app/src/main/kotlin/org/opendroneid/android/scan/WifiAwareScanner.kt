/*
 * Copyright (C) 2020 Intel Corporation
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 */
package org.opendroneid.android.scan

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.aware.AttachCallback
import android.net.wifi.aware.DiscoverySessionCallback
import android.net.wifi.aware.PeerHandle
import android.net.wifi.aware.SubscribeConfig
import android.net.wifi.aware.SubscribeDiscoverySession
import android.net.wifi.aware.WifiAwareManager
import android.net.wifi.aware.WifiAwareSession
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import org.opendroneid.android.protocol.OdidFrames

private val logger = KotlinLogging.logger {}

/**
 * Scans for Remote ID over Wi-Fi Aware (NaN) by subscribing to the `org.opendroneid.remoteid`
 * service. Needs Android 8.0 and a phone with Wi-Fi Aware.
 */
class WifiAwareScanner(context: Context) {
    private val context = context.applicationContext

    val isSupported: Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            this.context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_AWARE)

    /**
     * Sightings while collected; empty on phones without Wi-Fi Aware. When Wi-Fi Aware stops
     * being available (Wi-Fi off, hotspot on), the session closes and a new one starts when it
     * becomes available again. A failed attach is retried the same way.
     */
    fun sightings(): Flow<Sighting> =
        if (isSupported) awareSightings() else emptyFlow()

    @RequiresApi(Build.VERSION_CODES.O)
    @SuppressLint("MissingPermission") // hasPermissions() is checked before attaching.
    private fun awareSightings(): Flow<Sighting> = callbackFlow {
        val manager = context.getSystemService(WifiAwareManager::class.java)
        var session: WifiAwareSession? = null
        var attaching = false

        val discovery = object : DiscoverySessionCallback() {
            override fun onSubscribeStarted(session: SubscribeDiscoverySession) {
                logger.info { "Wi-Fi Aware subscribed to $SERVICE_NAME" }
            }

            override fun onServiceDiscovered(peer: PeerHandle, serviceInfo: ByteArray, matchFilter: List<ByteArray>) {
                trySend(
                    Sighting(
                        transport = Transport.WIFI_NAN,
                        address = peer.hashCode().toString(),
                        rssi = 0,
                        timestampNanos = SystemClock.elapsedRealtimeNanos(),
                        payload = serviceInfo,
                        frame = OdidFrames.fromNanServiceInfo(serviceInfo),
                    ),
                )
            }

            override fun onSessionTerminated() {
                logger.info { "Wi-Fi Aware subscribe session ended" }
            }
        }

        val attachCallback = object : AttachCallback() {
            override fun onAttached(attached: WifiAwareSession) {
                attaching = false
                session = attached
                attached.subscribe(SubscribeConfig.Builder().setServiceName(SERVICE_NAME).build(), discovery, null)
            }

            override fun onAttachFailed() {
                attaching = false
                logger.warn { "Wi-Fi Aware attach failed; trying again when it next becomes available" }
            }
        }

        fun attachIfAvailable() {
            when {
                manager == null || manager.isAvailable.not() -> logger.info { "Wi-Fi Aware not available yet" }
                hasPermissions().not() -> logger.warn { "Wi-Fi Aware needs NEARBY_WIFI_DEVICES and ACCESS_FINE_LOCATION" }
                session == null && attaching.not() -> {
                    attaching = true
                    manager.attach(attachCallback, null)
                }
            }
        }

        fun closeSession() {
            session?.close()
            session = null
        }

        val stateReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (manager?.isAvailable == true) {
                    attachIfAvailable()
                } else {
                    logger.info { "Wi-Fi Aware became unavailable; closing the session" }
                    closeSession()
                }
            }
        }

        ContextCompat.registerReceiver(
            context, stateReceiver, IntentFilter(WifiAwareManager.ACTION_WIFI_AWARE_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        attachIfAvailable()
        awaitClose {
            context.unregisterReceiver(stateReceiver)
            closeSession()
        }
    }

    private fun hasPermissions(): Boolean =
        listOfNotNull(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.NEARBY_WIFI_DEVICES.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU },
        ).all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    private companion object {
        const val SERVICE_NAME = "org.opendroneid.remoteid"
    }
}
