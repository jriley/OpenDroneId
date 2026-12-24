package org.opendroneid.android.bluetooth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import org.opendroneid.android.app.OpenDroneIdApplication
import org.opendroneid.android.app.screen.ResourcesScreenText
import org.opendroneid.android.scan.BluetoothAvailability
import org.opendroneid.android.ui.bluetooth.BluetoothScreenState

/**
 * The Bluetooth screen's state. The Bluetooth LE scan runs while [screen] has a collector (the
 * screen showing, with a few seconds of grace for a rotation). The devices are built on
 * [backgroundDispatcher]: the store is used from that one collector only.
 */
class BluetoothViewModel(
    private val source: BluetoothObservationSource,
    private val store: BluetoothDeviceStore,
    private val presenter: BluetoothPresenter,
    private val backgroundDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val expireCheckMillis: Long = EXPIRE_CHECK_MILLIS,
) : ViewModel() {
    /** The store changes only in the collector after the merge, one change at a time. */
    private val devices: Flow<List<BleDevice>> = merge(
        source.observations().map<List<BleAdvertisement>, Change> { Change.Observed(it) },
        expireTicks().map { Change.Tick },
    )
        .map { change ->
            when (change) {
                is Change.Observed -> store.onObservations(change.advertisements)
                Change.Tick -> store.expire()
            }
            store.devices
        }
        .onStart { emit(store.devices) }

    val screen: StateFlow<BluetoothScreenState> = combine(
        source.availability().onStart { emit(BluetoothAvailability.Ready) },
        devices,
        presenter::screen,
    )
        .flowOn(backgroundDispatcher)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_SHARING_MILLIS), BluetoothScreenState.Searching)

    private fun expireTicks(): Flow<Unit> = flow {
        while (true) {
            delay(expireCheckMillis)
            emit(Unit)
        }
    }

    private sealed interface Change {
        class Observed(val advertisements: List<BleAdvertisement>) : Change

        data object Tick : Change
    }

    companion object {
        private const val EXPIRE_CHECK_MILLIS = 10_000L
        private const val STOP_SHARING_MILLIS = 5_000L

        /** Builds it from the application, with the phone's own Bluetooth LE scan. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = checkNotNull(this[APPLICATION_KEY]) as OpenDroneIdApplication
                BluetoothViewModel(
                    source = PhoneBluetoothObservationSource(application.bluetoothScans),
                    store = BluetoothDeviceStore(),
                    presenter = BluetoothPresenter(ResourcesScreenText(application.resources)),
                )
            }
        }
    }
}
