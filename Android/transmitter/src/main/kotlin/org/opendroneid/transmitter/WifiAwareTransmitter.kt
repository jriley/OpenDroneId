package org.opendroneid.transmitter

import android.annotation.SuppressLint
import android.net.wifi.aware.AttachCallback
import android.net.wifi.aware.DiscoverySessionCallback
import android.net.wifi.aware.PublishConfig
import android.net.wifi.aware.PublishDiscoverySession
import android.net.wifi.aware.WifiAwareManager
import android.net.wifi.aware.WifiAwareSession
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
 * Publishes [drone] as Remote ID over Wi-Fi Aware (NaN): an unsolicited publish of the
 * `org.opendroneid.remoteid` service whose service-specific info is a counter and a message
 * pack, refreshed every [packMillis]. [manager] is null on phones without Wi-Fi Aware.
 *
 * The caller checks ACCESS_FINE_LOCATION, and NEARBY_WIFI_DEVICES on Android 13, before [start].
 */
class WifiAwareTransmitter(
    private val manager: WifiAwareManager?,
    private val drone: FakeDrone,
    private val scope: CoroutineScope,
    private val packMillis: Long = 1_000,
) {
    data class Status(val state: String = "stopped", val publishes: Int = 0)

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    private var session: WifiAwareSession? = null
    private var publish: PublishDiscoverySession? = null
    private var job: Job? = null
    private var counter = 0

    private val discovery = object : DiscoverySessionCallback() {
        override fun onPublishStarted(started: PublishDiscoverySession) {
            logger.info { "Wi-Fi Aware publishing $SERVICE_NAME" }
            publish = started
            update { copy(state = "publishing") }
            job = scope.launch { refresh() }
        }

        override fun onSessionConfigFailed() {
            logger.error { "Wi-Fi Aware publish config failed" }
            update { copy(state = "publish failed") }
        }

        /** Also called after [stop] closes the session; only an unexpected end changes the status. */
        override fun onSessionTerminated() {
            logger.info { "Wi-Fi Aware publish session ended" }
            if (publish != null) {
                publish = null
                update { copy(state = "publish ended") }
            }
        }
    }

    private val attachCallback = object : AttachCallback() {
        @SuppressLint("MissingPermission") // The caller checks before start().
        override fun onAttached(attached: WifiAwareSession) {
            session = attached
            attached.publish(config(), discovery, null)
        }

        override fun onAttachFailed() {
            logger.error { "Wi-Fi Aware attach failed" }
            update { copy(state = "attach failed") }
        }
    }

    @SuppressLint("MissingPermission") // The caller checks before start().
    fun start() {
        when {
            manager == null -> update { copy(state = "not supported on this phone") }
            manager.isAvailable.not() -> update { copy(state = "not available (Wi-Fi off or hotspot on?)") }
            session == null -> {
                update { copy(state = "attaching") }
                manager.attach(attachCallback, null)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        publish?.close()
        publish = null
        session?.close()
        session = null
        update { Status() }
    }

    private suspend fun refresh() {
        while (scope.isActive) {
            delay(packMillis)
            publish?.updatePublish(config())
        }
    }

    private fun config(): PublishConfig {
        counter = (counter + 1) and 0xFF
        update { copy(publishes = publishes + 1) }
        return PublishConfig.Builder()
            .setServiceName(SERVICE_NAME)
            .setPublishType(PublishConfig.PUBLISH_TYPE_UNSOLICITED)
            .setServiceSpecificInfo(OdidEncoder.nanServiceInfo(counter, OdidEncoder.pack(drone.allMessages())))
            .build()
    }

    private fun update(change: Status.() -> Status) {
        _status.value = _status.value.change()
    }

    private companion object {
        const val SERVICE_NAME = "org.opendroneid.remoteid"
    }
}
