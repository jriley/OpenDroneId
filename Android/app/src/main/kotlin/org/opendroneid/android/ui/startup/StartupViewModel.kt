package org.opendroneid.android.ui.startup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

private val logger = KotlinLogging.logger {}

/**
 * Step 3's startup checks: every permission asked for in one go, and the app carries on with
 * whatever was granted; Location and Bluetooth watched, with a prompt while either is off.
 */
class StartupViewModel(private val phone: PhoneSettings) : ViewModel() {
    private val permissions = MutableStateFlow(Permissions(missing = phone.missingPermissions()))

    val readiness: StateFlow<Readiness> =
        combine(permissions, phone.locationOn(), phone.bluetoothOn(), ::Readiness)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), Readiness(permissions.value))

    /** The permissions to ask for: the missing ones, or all of them before the first ask. */
    val permissionsToRequest: List<String>
        get() = permissions.value.missing.ifEmpty { phone.requiredPermissions }

    /**
     * Each time the phone gets more ready: a permission granted, or Location or Bluetooth turned on.
     * Scanners that couldn't start before don't retry by themselves, so the app restarts them.
     */
    val gains: Flow<Unit> = readiness
        .runningFold(Pair<Readiness?, Readiness?>(null, null)) { (_, previous), next -> previous to next }
        .filter { (previous, next) -> previous != null && next != null && next.isMoreReadyThan(previous) }
        .map { }

    /** After the permission dialog. [isDeniedForGood] says the system won't show it again. */
    fun onPermissionsAnswered(isDeniedForGood: Boolean) {
        refreshPermissions(isDeniedForGood)
    }

    /** When the screen comes back: the user may have changed a permission in Settings. */
    fun onScreenResumed() {
        refreshPermissions(permissions.value.isDeniedForGood)
    }

    private fun refreshPermissions(isDeniedForGood: Boolean) {
        val missing = phone.missingPermissions()
        logger.info { "StartupViewModel.refreshPermissions: isDeniedForGood:$isDeniedForGood, missing.size:${missing.size}" }
        permissions.update { Permissions(missing, isDeniedForGood = isDeniedForGood && missing.isNotEmpty()) }
    }

    /**
     * The permissions still missing. When [isDeniedForGood], only the app's page in Settings can
     * grant them.
     */
    data class Permissions(val missing: List<String> = emptyList(), val isDeniedForGood: Boolean = false)

    /** What stands between the receiver and hearing every transport. */
    data class Readiness(
        val permissions: Permissions = Permissions(),
        val isLocationOn: Boolean = true,
        val isBluetoothOn: Boolean = true,
    ) {
        val isReady: Boolean get() = permissions.missing.isEmpty() && isLocationOn && isBluetoothOn

        internal fun isMoreReadyThan(other: Readiness): Boolean =
            permissions.missing.size < other.permissions.missing.size ||
                (isLocationOn && other.isLocationOn.not()) ||
                (isBluetoothOn && other.isBluetoothOn.not())
    }

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { StartupViewModel(AndroidPhoneSettings(checkNotNull(this[APPLICATION_KEY]))) }
        }
    }
}
