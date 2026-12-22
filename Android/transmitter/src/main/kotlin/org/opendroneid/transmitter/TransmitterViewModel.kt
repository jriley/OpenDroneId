package org.opendroneid.transmitter

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.opendroneid.broadcast.BroadcastState
import org.opendroneid.broadcast.FakeDroneBroadcaster
import org.opendroneid.broadcast.StartOutcome
import org.opendroneid.broadcast.Transport

/**
 * Owns the broadcast, so it keeps going through a rotation, and stops it in [onCleared], when the
 * screen is closed for good.
 */
class TransmitterViewModel(private val broadcaster: FakeDroneBroadcaster) : ViewModel() {
    private val _notice = MutableStateFlow<Notice>(Notice.None)

    val broadcast: StateFlow<BroadcastState> = broadcaster.state

    /** Why the last start didn't happen, shown until the next start. */
    val notice: StateFlow<Notice> = _notice.asStateFlow()

    fun start(transport: Transport) {
        _notice.value = when (broadcaster.start(transport)) {
            is StartOutcome.MissingPermissions -> Notice.NeedsPermission(transport)
            StartOutcome.AlreadyRunning, StartOutcome.Started -> Notice.None
        }
    }

    fun stop(transport: Transport) = broadcaster.stop(transport)

    override fun onCleared() {
        broadcaster.close()
    }

    sealed interface Notice {
        data object None : Notice

        data class NeedsPermission(val transport: Transport) : Notice
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { TransmitterViewModel(FakeDroneBroadcaster(checkNotNull(this[APPLICATION_KEY]))) }
        }
    }
}
