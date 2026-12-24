package org.opendroneid.android.scan

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The phone's own scans the user can switch on and off in Settings. */
enum class ScanKind { BluetoothRemoteId, WifiRemoteId, WifiAwareRemoteId, WifiDevices, BluetoothDevices }

/** Which scans are switched on. All are on by default. */
data class ScanSwitchState(
    val bluetoothRemoteId: Boolean = true,
    val wifiRemoteId: Boolean = true,
    val wifiAwareRemoteId: Boolean = true,
    val wifiDevices: Boolean = true,
    val bluetoothDevices: Boolean = true,
) {
    fun isOn(kind: ScanKind): Boolean = when (kind) {
        ScanKind.BluetoothRemoteId -> bluetoothRemoteId
        ScanKind.WifiRemoteId -> wifiRemoteId
        ScanKind.WifiAwareRemoteId -> wifiAwareRemoteId
        ScanKind.WifiDevices -> wifiDevices
        ScanKind.BluetoothDevices -> bluetoothDevices
    }

    fun with(kind: ScanKind, on: Boolean): ScanSwitchState = when (kind) {
        ScanKind.BluetoothRemoteId -> copy(bluetoothRemoteId = on)
        ScanKind.WifiRemoteId -> copy(wifiRemoteId = on)
        ScanKind.WifiAwareRemoteId -> copy(wifiAwareRemoteId = on)
        ScanKind.WifiDevices -> copy(wifiDevices = on)
        ScanKind.BluetoothDevices -> copy(bluetoothDevices = on)
    }

    companion object {
        val AllOff = ScanSwitchState(false, false, false, false, false)
    }
}

/** Where the switches are kept between runs. */
interface ScanSwitchPreference {
    fun load(): ScanSwitchState

    fun save(kind: ScanKind, on: Boolean)
}

class SharedScanSwitchPreference(private val preferences: SharedPreferences) : ScanSwitchPreference {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))

    override fun load(): ScanSwitchState =
        ScanKind.entries.fold(ScanSwitchState()) { state, kind -> state.with(kind, preferences.getBoolean(kind.name, true)) }

    override fun save(kind: ScanKind, on: Boolean) = preferences.edit { putBoolean(kind.name, on) }

    private companion object {
        const val FILE = "ScanSwitches"
    }
}

/**
 * The user's scan switches, and whether the app is in the foreground. A scan runs while its switch is
 * on and the app shows, from the application's start until it is switched off: not only while a screen
 * looks at it. Collect [active] to run a scan, and [state] to show the switches. Thread-safe.
 */
class ScanSwitches(private val preference: ScanSwitchPreference) {
    private val lock = Any()
    private var isForeground = false
    private val _state = MutableStateFlow(preference.load())
    private val _active = MutableStateFlow(ScanSwitchState.AllOff)

    /** What the user has switched on, whether or not the app shows. */
    val state: StateFlow<ScanSwitchState> = _state.asStateFlow()

    /** [state] while the app is in the foreground, and everything off while it is not. */
    val active: StateFlow<ScanSwitchState> = _active.asStateFlow()

    fun set(kind: ScanKind, on: Boolean) = synchronized(lock) {
        preference.save(kind, on)
        _state.value = _state.value.with(kind, on)
        publish()
    }

    fun setForeground(isForeground: Boolean) = synchronized(lock) {
        this.isForeground = isForeground
        publish()
    }

    private fun publish() {
        _active.value = if (isForeground) _state.value else ScanSwitchState.AllOff
    }
}
