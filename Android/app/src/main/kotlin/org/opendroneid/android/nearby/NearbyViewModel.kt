package org.opendroneid.android.nearby

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import org.opendroneid.android.app.OpenDroneIdApplication
import org.opendroneid.android.app.screen.ResourcesScreenText
import org.opendroneid.android.scan.ScanKind
import org.opendroneid.android.scan.ScanSwitches
import org.opendroneid.android.scan.WifiAvailability
import org.opendroneid.android.ui.nearby.NearbyScreenState

/**
 * The Wi-Fi devices screen's state. The Wi-Fi scan runs from the start of the view model while the
 * "Wi-Fi devices" switch is on and the app shows, whichever tab is open, so the list is current when
 * the tab is opened; it is the one scan the Remote ID beacon scanner shares, so the scan runs while either
 * switch is on. The devices are built on [backgroundDispatcher]: the store is used from that one collector only.
 */
class NearbyViewModel(
    private val source: WifiObservationSource,
    private val store: NearbyDeviceStore,
    private val presenter: NearbyPresenter,
    private val switches: ScanSwitches,
    private val backgroundDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val expireCheckMillis: Long = EXPIRE_CHECK_MILLIS,
) : ViewModel() {
    /** The store changes only in the collector after the merge, one change at a time. */
    private val devices: Flow<List<NearbyDevice>> = merge(
        whileScanning { source.observations() }.map<List<WifiNetwork>, Change> { Change.Observed(it) },
        expireTicks().map { Change.Tick },
    )
        .map { change ->
            when (change) {
                is Change.Observed -> store.onObservations(change.networks)
                Change.Tick -> store.expire()
            }
            store.devices
        }
        .onStart { emit(store.devices) }

    val screen: StateFlow<NearbyScreenState> = combine(
        switches.state.map { it.wifiDevices }.distinctUntilChanged(),
        whileScanning { source.availability() }.onStart { emit(WifiAvailability.Ready) },
        devices,
    ) { isOn, availability, devices -> if (isOn) presenter.screen(availability, devices) else NearbyScreenState.ScanningOff }
        .flowOn(backgroundDispatcher)
        .stateIn(viewModelScope, SharingStarted.Eagerly, NearbyScreenState.Searching)

    /** Switches the scan back on, from the screen that says it is off. */
    fun turnScanOn() = switches.set(ScanKind.WifiDevices, true)

    /** [flow] while the scan runs; switching it off cancels it, and the shared scan stops once nothing else needs it. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun <T> whileScanning(flow: () -> Flow<T>): Flow<T> =
        switches.active.map { it.wifiDevices }.distinctUntilChanged().flatMapLatest { on -> if (on) flow() else emptyFlow() }

    private fun expireTicks(): Flow<Unit> = flow {
        while (true) {
            delay(expireCheckMillis)
            emit(Unit)
        }
    }

    private sealed interface Change {
        class Observed(val networks: List<WifiNetwork>) : Change

        data object Tick : Change
    }

    companion object {
        private const val EXPIRE_CHECK_MILLIS = 10_000L

        /** Builds it from the application, with the phone's own Wi-Fi scan. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = checkNotNull(this[APPLICATION_KEY]) as OpenDroneIdApplication
                NearbyViewModel(
                    source = PhoneWifiObservationSource(application.wifiScans),
                    store = NearbyDeviceStore(),
                    presenter = NearbyPresenter(ResourcesScreenText(application.resources)),
                    switches = application.scanSwitches,
                )
            }
        }
    }
}
