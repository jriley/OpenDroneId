package org.opendroneid.android.ui.startup

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf

/** The phone settings the receiver needs: its permissions, and whether Location and Bluetooth are on. */
interface PhoneSettings {
    /** Every runtime permission the receiver asks for on this Android version, asked for in one go. */
    val requiredPermissions: List<String>

    fun missingPermissions(): List<String>

    fun locationOn(): Flow<Boolean>

    /** False also on a phone without Bluetooth. */
    fun bluetoothOn(): Flow<Boolean>
}

class AndroidPhoneSettings(
    context: Context,
    private val locationManager: LocationManager? = context.applicationContext.getSystemService(LocationManager::class.java),
    private val bluetoothAdapter: BluetoothAdapter? = context.applicationContext.getSystemService(BluetoothManager::class.java)?.adapter,
) : PhoneSettings {
    private val context = context.applicationContext

    override val requiredPermissions: List<String> = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(Manifest.permission.BLUETOOTH_SCAN)
            add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.NEARBY_WIFI_DEVICES)
    }

    override fun missingPermissions(): List<String> =
        requiredPermissions.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }

    override fun locationOn(): Flow<Boolean> = locationManager?.let { manager ->
        broadcasts(LocationManager.PROVIDERS_CHANGED_ACTION) { LocationManagerCompat.isLocationEnabled(manager) }
    } ?: flowOf(false)

    override fun bluetoothOn(): Flow<Boolean> = bluetoothAdapter?.let { adapter ->
        broadcasts(BluetoothAdapter.ACTION_STATE_CHANGED) { adapter.isEnabled }
    } ?: flowOf(false)

    /** [read] now, then again each time the system sends [action]. */
    private fun broadcasts(action: String, read: () -> Boolean): Flow<Boolean> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(read())
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        trySend(read())
        awaitClose { context.unregisterReceiver(receiver) }
    }.conflate().distinctUntilChanged()
}
