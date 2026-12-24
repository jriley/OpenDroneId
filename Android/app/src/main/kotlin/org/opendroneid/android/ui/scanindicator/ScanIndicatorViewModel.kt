package org.opendroneid.android.ui.scanindicator

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.opendroneid.android.app.OpenDroneIdApplication
import org.opendroneid.android.app.screen.ResourcesScreenText
import org.opendroneid.android.scan.LocalRadioActivity

/** Turns what the phone's own radios are scanning into the indicator, formatted on [backgroundDispatcher]. */
class ScanIndicatorViewModel(
    radios: LocalRadioActivity,
    presenter: ScanIndicatorPresenter,
    backgroundDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    val indicator: StateFlow<ScanIndicatorState> = radios.state
        .map(presenter::indicator)
        .distinctUntilChanged()
        .flowOn(backgroundDispatcher)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_SHARING_MILLIS), ScanIndicatorState())

    companion object {
        private const val STOP_SHARING_MILLIS = 5_000L

        /** Builds it from the application, with the phone's own scanners' activity. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = checkNotNull(this[APPLICATION_KEY]) as OpenDroneIdApplication
                ScanIndicatorViewModel(
                    radios = application.radioActivity,
                    presenter = ScanIndicatorPresenter(ResourcesScreenText(application.resources)),
                )
            }
        }
    }
}
