package org.opendroneid.android.app.screen

import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.stateIn
import org.opendroneid.android.app.OpenDroneIdApplication
import org.opendroneid.android.log.CsvLogState
import org.opendroneid.android.protocol.LatLon
import org.opendroneid.android.scan.RemoteIdReceiver
import org.opendroneid.android.scan.ScanSwitchState
import org.opendroneid.android.store.Drone
import org.opendroneid.android.ui.drone.DetailScreenState
import org.opendroneid.android.ui.map.GoogleMapType
import org.opendroneid.android.ui.map.MapScreenState
import org.opendroneid.android.ui.settings.PhoneSupport
import org.opendroneid.android.ui.settings.SettingsState

/**
 * Builds what the screens show from what the receiver hears, on [backgroundDispatcher], so the
 * screens only lay it out: the map and its drone list, each drone's details, and the settings.
 * Keeps each drone's track for the map, and the selected drone.
 *
 * @param phoneSupport what the phone's radios can receive, for the settings screen; read once.
 * @param savedState keeps the selected drone and the Google map type when the app is stopped.
 * @param clock the wall clock and the elapsed-realtime clock, read together, for "heard 3 s ago".
 */
class ScreenViewModel(
    private val receiver: RemoteIdReceiver,
    private val presenter: DronePresenter,
    private val phoneSupport: () -> PhoneSupport,
    private val savedState: SavedStateHandle,
    private val scanSwitches: StateFlow<ScanSwitchState> = MutableStateFlow(ScanSwitchState()),
    private val clock: () -> DroneText.ReceiveClock = ::systemClock,
    private val backgroundDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    /**
     * The drones at most every [SCREEN_REFRESH_MILLIS], with their tracks. The store changes with
     * every radio message, often 10 times a second per drone, more often than anyone can read.
     * The tracks keep growing while no screen shows them.
     */
    @OptIn(FlowPreview::class)
    private val sightings: StateFlow<Sightings> = receiver.drones
        .sample(SCREEN_REFRESH_MILLIS)
        .runningFold(Sightings()) { last, drones -> Sightings(drones, last.tracks.followed(drones)) }
        .flowOn(backgroundDispatcher)
        .stateIn(viewModelScope, SharingStarted.Eagerly, Sightings())

    /** The clocks, once a second, for "heard 3 s ago". */
    private val ticks: Flow<DroneText.ReceiveClock> = flow {
        while (true) {
            emit(clock())
            delay(TICK_MILLIS)
        }
    }

    private val selectedId: StateFlow<Long?> = savedState.getStateFlow(SELECTED_ID, null)

    private val googleMapType: StateFlow<GoogleMapType> = savedState.getStateFlow(GOOGLE_MAP_TYPE, GoogleMapType.HYBRID)

    private val support: PhoneSupport by lazy { phoneSupport() }

    private val _cameraTargets = MutableSharedFlow<LatLon>(extraBufferCapacity = 1)

    /** The map screen: the drone list and the markers. */
    val mapScreen: StateFlow<MapScreenState> = combine(sightings, selectedId, ticks) { sightings, selectedId, clock ->
        presenter.mapScreen(sightings.drones, sightings.tracks, selectedId, clock.nowMillis)
    }
        .flowOn(backgroundDispatcher)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_SHARING_MILLIS), MapScreenState())

    /** Where the map should pan to: each drone the user selects, when it has a position. */
    val cameraTargets: Flow<LatLon> = _cameraTargets.asSharedFlow()

    /** The settings screen. */
    val settings: StateFlow<SettingsState> = combine(
        scanSwitches,
        receiver.csvLog,
        googleMapType,
    ) { scans, csvLog, mapType ->
        SettingsState(scans, csvLog != CsvLogState.Off, presenter.csvLog(csvLog), mapType, support)
    }
        .flowOn(backgroundDispatcher)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_SHARING_MILLIS), SettingsState())

    /** One drone's detail screen, refreshed with the drones and once a second. */
    fun details(droneId: Long): Flow<DetailScreenState> =
        combine(sightings, ticks) { sightings, clock -> presenter.details(sightings.drones.firstOrNull { it.id == droneId }, clock) }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)

    /** Highlights the drone, and pans the map to it. */
    fun selectDrone(droneId: Long) {
        savedState[SELECTED_ID] = droneId
        sightings.value.drones.firstOrNull { it.id == droneId }?.location?.message?.position?.let(_cameraTargets::tryEmit)
    }

    fun setGoogleMapType(type: GoogleMapType) {
        savedState[GOOGLE_MAP_TYPE] = type
    }

    /** The drones as last refreshed for the screens, and where each has been. */
    private data class Sightings(val drones: List<Drone> = emptyList(), val tracks: Map<Long, List<LatLon>> = emptyMap())

    companion object {
        private const val SCREEN_REFRESH_MILLIS = 250L
        private const val TICK_MILLIS = 1_000L
        private const val STOP_SHARING_MILLIS = 5_000L
        private const val SELECTED_ID = "selectedDroneId"
        private const val GOOGLE_MAP_TYPE = "googleMapType"

        /** Builds it from the application, with the receiver it shares with the scanning. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = checkNotNull(this[APPLICATION_KEY]) as OpenDroneIdApplication
                ScreenViewModel(
                    receiver = application.receiver,
                    presenter = DronePresenter(ResourcesScreenText(application.resources)),
                    phoneSupport = { PhoneSupport.of(application) },
                    savedState = createSavedStateHandle(),
                    scanSwitches = application.scanSwitches.state,
                )
            }
        }
    }
}

/** Adds each drone's latest position to its track, unless it hasn't moved, and drops drones that are gone. */
internal fun Map<Long, List<LatLon>>.followed(drones: List<Drone>, maxPoints: Int = 1_000): Map<Long, List<LatLon>> =
    drones.associate { drone ->
        val track = this[drone.id].orEmpty()
        drone.id to (drone.location?.message?.position?.takeIf { it != track.lastOrNull() }?.let { (track + it).takeLast(maxPoints) } ?: track)
    }

private fun systemClock() = DroneText.ReceiveClock(System.currentTimeMillis(), SystemClock.elapsedRealtimeNanos())
