package org.opendroneid.broadcast

import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

private val logger = KotlinLogging.logger {}

/**
 * Broadcasts one fake drone, [serial], over Bluetooth and Wi-Fi Aware, each started and stopped on
 * its own. The drone circles the phone's last-known position, taken when the first transport
 * starts; once every transport has stopped, the next start takes a fresh one.
 *
 * Runs on [scope], on the main thread by default, where the radios' callbacks arrive. Call [close]
 * when done: it stops everything and cancels [scope].
 */
@RequiresApi(Build.VERSION_CODES.O)
class FakeDroneBroadcaster internal constructor(
    private val radios: Radios,
    private val scope: CoroutineScope,
    private val serial: String,
) {
    constructor(
        context: Context,
        scope: CoroutineScope = MainScope(),
        serial: String = FakeDrone.DEFAULT_SERIAL,
    ) : this(PhoneRadios(context), scope, serial)

    /** The drone being broadcast; null when no transport is running. */
    private val session = MutableStateFlow<Session?>(null)

    /** What is on the air. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<BroadcastState> =
        session
            .flatMapLatest { current -> current?.let(::activeState) ?: flowOf(BroadcastState.Idle) }
            .stateIn(scope, SharingStarted.Eagerly, BroadcastState.Idle)

    /** Starts [transport], unless a permission it needs is missing or it already runs. */
    fun start(transport: Transport): StartOutcome {
        val missing = transport.requiredPermissions.filterNot(radios::isGranted)
        val outcome = when {
            missing.isNotEmpty() -> StartOutcome.MissingPermissions(missing)
            session.value?.get(transport)?.isRunning == true -> StartOutcome.AlreadyRunning
            else -> {
                // A session whose transports all ended on their own is replaced too, for a fresh position.
                val current = session.value?.takeIf { it.isActive } ?: newSession().also { session.value = it }
                current[transport].start()
                StartOutcome.Started
            }
        }
        logger.info { "FakeDroneBroadcaster.start: transport:$transport, outcome:${outcome.javaClass.simpleName}, missing.size:${missing.size}" }
        return outcome
    }

    /** Stops [transport]; once every transport has stopped, the next start takes a fresh position. */
    fun stop(transport: Transport) {
        logger.info { "FakeDroneBroadcaster.stop: transport:$transport" }
        session.value?.let { current ->
            current[transport].stop()
            if (current.isActive.not()) session.value = null
        }
    }

    fun stopAll() {
        Transport.entries.forEach(::stop)
    }

    /** Stops everything and cancels the scope; don't use it afterwards. */
    fun close() {
        stopAll()
        scope.cancel()
    }

    private fun newSession(): Session {
        val center = radios.lastKnownPosition()
        val drone = FakeDrone(center, serial)
        logger.info { "FakeDroneBroadcaster.newSession: hasPosition:${center != null}" }
        return Session(center, radios.bluetooth(drone, scope), radios.wifiAware(drone, scope))
    }

    private fun activeState(current: Session) =
        combine(current.bluetooth.status, current.wifiAware.status) { bluetooth, wifiAware ->
            BroadcastState.Active(
                serial = serial,
                hasPosition = current.center != null,
                running = Transport.entries.filter { current[it].isRunning }.toSet(),
                bluetooth = bluetooth,
                wifiAware = wifiAware,
            )
        }

    /** One fake drone and its two transmitters, made when the first transport starts. */
    private class Session(
        val center: Position?,
        val bluetooth: Transmitter<BluetoothStatus>,
        val wifiAware: Transmitter<WifiAwareStatus>,
    ) {
        val isActive: Boolean
            get() = Transport.entries.any { this[it].isRunning }

        operator fun get(transport: Transport): Transmitter<*> = when (transport) {
            Transport.BLUETOOTH -> bluetooth
            Transport.WIFI_AWARE -> wifiAware
        }
    }
}

/** What [FakeDroneBroadcaster.start] did. */
sealed interface StartOutcome {
    data object Started : StartOutcome

    data object AlreadyRunning : StartOutcome

    data class MissingPermissions(val permissions: List<String>) : StartOutcome
}

/** What a [FakeDroneBroadcaster] has on the air. */
sealed interface BroadcastState {
    data object Idle : BroadcastState

    /**
     * @property hasPosition whether the drone circles a real position; without a fix it reports none.
     * @property running the transports on the air now; one can end on its own, such as a Wi-Fi Aware session.
     */
    data class Active(
        val serial: String,
        val hasPosition: Boolean,
        val running: Set<Transport>,
        val bluetooth: BluetoothStatus,
        val wifiAware: WifiAwareStatus,
    ) : BroadcastState
}
