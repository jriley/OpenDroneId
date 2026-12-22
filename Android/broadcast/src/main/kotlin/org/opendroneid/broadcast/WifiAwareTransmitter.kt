package org.opendroneid.broadcast

import android.annotation.SuppressLint
import android.net.wifi.aware.AttachCallback
import android.net.wifi.aware.DiscoverySessionCallback
import android.net.wifi.aware.PublishConfig
import android.net.wifi.aware.PublishDiscoverySession
import android.net.wifi.aware.WifiAwareManager
import android.net.wifi.aware.WifiAwareSession
import android.os.Build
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
 * Publishes [drone] as Remote ID over Wi-Fi Aware (NaN): an unsolicited publish of the
 * `org.opendroneid.remoteid` service whose service-specific info is a counter and a message
 * pack, refreshed every [packMillis]. [manager] is null on phones without Wi-Fi Aware.
 *
 * The caller checks ACCESS_FINE_LOCATION, and NEARBY_WIFI_DEVICES on Android 13, before [start].
 * After [stop] nothing stays on the air: each start gets its own callbacks, and a session or
 * publish that only arrives after [stop] is closed at once.
 */
@RequiresApi(Build.VERSION_CODES.O)
internal class WifiAwareTransmitter(
    private val manager: WifiAwareManager?,
    private val drone: FakeDrone,
    private val scope: CoroutineScope,
    private val packMillis: Long = 1_000,
) : Transmitter<WifiAwareStatus> {
    private val _status = MutableStateFlow(WifiAwareStatus())
    override val status: StateFlow<WifiAwareStatus> = _status.asStateFlow()

    /** The current start's callbacks; null when stopped. */
    private var attempt: Attempt? = null
    private var counter = 0

    override val isRunning: Boolean
        get() = attempt != null

    override fun start() {
        when {
            manager == null -> update { copy(state = "not supported on this phone") }
            manager.isAvailable.not() -> update { copy(state = "not available (Wi-Fi off or hotspot on?)") }
            isRunning -> Unit
            else -> {
                update { copy(state = "attaching") }
                manager.attach(Attempt().also { attempt = it }, null)
            }
        }
    }

    override fun stop() {
        attempt?.close()
        attempt = null
        update { WifiAwareStatus() }
    }

    private suspend fun refresh(publish: PublishDiscoverySession) {
        while (true) { // Ends when close() cancels the job, at the next delay.
            delay(packMillis)
            publish.updatePublish(config())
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

    private fun update(change: WifiAwareStatus.() -> WifiAwareStatus) {
        _status.value = _status.value.change()
    }

    /** One start: attach, publish, refresh until [close]. */
    private inner class Attempt : AttachCallback() {
        private var session: WifiAwareSession? = null
        private var publish: PublishDiscoverySession? = null
        private var job: Job? = null
        private val current get() = this === attempt

        private val discovery = object : DiscoverySessionCallback() {
            override fun onPublishStarted(started: PublishDiscoverySession) {
                publish = started
                logger.info { "WifiAwareTransmitter.onPublishStarted: isCurrent:$current" }
                if (current) {
                    update { copy(state = "publishing") }
                    job = scope.launch { refresh(started) }
                } else {
                    close()
                }
            }

            override fun onSessionConfigFailed() {
                logger.error { "WifiAwareTransmitter.onSessionConfigFailed: isCurrent:$current" }
                end("publish failed")
            }

            /** Also called after close(); only an unexpected end changes the status. */
            override fun onSessionTerminated() {
                logger.info { "WifiAwareTransmitter.onSessionTerminated: isCurrent:$current" }
                end("publish ended")
            }
        }

        @SuppressLint("MissingPermission") // The caller checks before start().
        override fun onAttached(attached: WifiAwareSession) {
            session = attached
            if (current) {
                attached.publish(config(), discovery, null)
            } else {
                logger.info { "WifiAwareTransmitter.onAttached: isCurrent:false" }
                close()
            }
        }

        override fun onAttachFailed() {
            logger.error { "WifiAwareTransmitter.onAttachFailed: isCurrent:$current" }
            end("attach failed")
        }

        /** Every caller drops this attempt afterwards, so the fields needn't be cleared. */
        fun close() {
            job?.cancel()
            publish?.close()
            session?.close()
        }

        /** The framework ended this start: close it and show [reason], so the toggle reads Start again. */
        private fun end(reason: String) {
            if (current) {
                close()
                attempt = null
                update { copy(state = reason) }
            }
        }
    }

    private companion object {
        const val SERVICE_NAME = "org.opendroneid.remoteid"
    }
}
