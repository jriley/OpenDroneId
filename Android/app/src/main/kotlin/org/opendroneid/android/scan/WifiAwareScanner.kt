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
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import org.opendroneid.android.protocol.OdidFrames

private val logger = KotlinLogging.logger {}

/**
 * Scans for Remote ID over Wi-Fi Aware (NaN) by subscribing to the `org.opendroneid.remoteid`
 * service. Needs Android 8.0 and a phone with Wi-Fi Aware.
 */
class WifiAwareScanner(context: Context) : SightingSource {
    private val context = context.applicationContext

    val isSupported: Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            this.context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_AWARE)

    /**
     * Sightings while collected; empty on phones without Wi-Fi Aware. When Wi-Fi Aware stops
     * being available (Wi-Fi off, hotspot on), the session closes and a new one starts when it
     * becomes available again. A failed attach or subscribe is retried the same way. Each
     * discovery is decoded in the collector's context.
     */
    override fun sightings(): Flow<Sighting> =
        if (isSupported) discoveries().map(::toSighting) else emptyFlow()

    @RequiresApi(Build.VERSION_CODES.O)
    @SuppressLint("MissingPermission") // hasPermissions() is checked before attaching.
    /**
     * The session's state is touched only on its own background thread: every Wi-Fi Aware and
     * broadcast callback is delivered there, and starting and closing are posted to it.
     * Nothing runs on the main thread, and the collector's context is left alone.
     */
    private fun discoveries(): Flow<Discovery> = callbackFlow {
        val thread = HandlerThread(THREAD_NAME).apply { start() }
        val handler = Handler(thread.looper)
        val manager = context.getSystemService(WifiAwareManager::class.java)
        var session: WifiAwareSession? = null
        var attaching = false
        var closed = false

        fun closeSession() {
            session?.close()
            session = null
        }

        /** Attaches, subscribes, and subscribes again at once when the framework ends the live subscription. */
        val attacher = object : AttachCallback() {
            override fun onAttached(attached: WifiAwareSession) {
                attaching = false
                if (closed) {
                    logger.info { "WifiAwareScanner.onAttached: closed:true" }
                    attached.close()
                } else {
                    session = attached
                    attached.subscribe(SubscribeConfig.Builder().setServiceName(SERVICE_NAME).build(), discovery(attached), handler)
                }
            }

            override fun onAttachFailed() {
                attaching = false
                logger.warn { "WifiAwareScanner.onAttachFailed:" }
            }

            fun attachIfAvailable() {
                when {
                    closed -> Unit
                    manager == null || manager.isAvailable.not() -> logger.info { "WifiAwareScanner.attachIfAvailable: isAvailable:${manager?.isAvailable}" }
                    hasPermissions().not() -> logger.warn { "WifiAwareScanner.attachIfAvailable: hasPermissions:false" }
                    session == null && attaching.not() -> {
                        attaching = true
                        manager.attach(this, handler)
                    }
                }
            }

            /** One subscription's callbacks; [owner] tells a live subscription from one already replaced. */
            private fun discovery(owner: WifiAwareSession) = object : DiscoverySessionCallback() {
                override fun onSubscribeStarted(session: SubscribeDiscoverySession) {
                    logger.info { "WifiAwareScanner.onSubscribeStarted: $SERVICE_NAME" }
                }

                /** The same config would likely fail again, so wait for the next state change, as a failed attach does. */
                override fun onSessionConfigFailed() {
                    logger.warn { "WifiAwareScanner.onSessionConfigFailed: isCurrent:${session === owner}" }
                    if (session === owner) closeSession()
                }

                override fun onSessionTerminated() {
                    logger.info { "WifiAwareScanner.onSessionTerminated: isCurrent:${session === owner}" }
                    if (session === owner) {
                        closeSession()
                        attachIfAvailable()
                    }
                }

                override fun onServiceDiscovered(peer: PeerHandle, serviceInfo: ByteArray, matchFilter: List<ByteArray>) {
                    trySend(Discovery(peer.hashCode().toString(), SystemClock.elapsedRealtimeNanos(), serviceInfo))
                }
            }
        }

        val stateReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (manager?.isAvailable == true) {
                    attacher.attachIfAvailable()
                } else {
                    logger.info { "WifiAwareScanner.onReceive: isAvailable:false" }
                    closeSession()
                }
            }
        }

        ContextCompat.registerReceiver(
            context, stateReceiver, IntentFilter(WifiAwareManager.ACTION_WIFI_AWARE_STATE_CHANGED),
            null, handler, ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        handler.post { attacher.attachIfAvailable() }
        awaitClose {
            handler.post {
                closed = true
                context.unregisterReceiver(stateReceiver)
                closeSession()
                thread.quitSafely()
            }
        }
    }

    private fun hasPermissions(): Boolean =
        listOfNotNull(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.NEARBY_WIFI_DEVICES.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU },
        ).all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    private fun toSighting(discovery: Discovery): Sighting =
        Sighting(
            transport = Transport.WIFI_NAN,
            address = discovery.address,
            rssi = 0,
            timestampNanos = discovery.timestampNanos,
            payload = discovery.serviceInfo,
            frame = OdidFrames.fromNanServiceInfo(discovery.serviceInfo),
        )

    /** A service discovery as it arrived, before decoding. */
    private class Discovery(val address: String, val timestampNanos: Long, val serviceInfo: ByteArray)

    private companion object {
        const val SERVICE_NAME = "org.opendroneid.remoteid"
        const val THREAD_NAME = "wifi-aware-scanner"
    }
}
