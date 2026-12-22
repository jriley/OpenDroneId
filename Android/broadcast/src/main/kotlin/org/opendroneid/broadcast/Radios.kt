package org.opendroneid.broadcast

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.wifi.aware.WifiAwareManager
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope

/** What [FakeDroneBroadcaster] needs from the phone. Tests pass fakes. */
internal interface Radios {
    fun isGranted(permission: String): Boolean

    /** The phone's newest last-known fix, or null without permission or a fix. */
    fun lastKnownPosition(): Position?

    fun bluetooth(drone: FakeDrone, scope: CoroutineScope): Transmitter<BluetoothStatus>

    fun wifiAware(drone: FakeDrone, scope: CoroutineScope): Transmitter<WifiAwareStatus>
}

/** The phone's own radios. Keeps only the application context. */
@RequiresApi(Build.VERSION_CODES.O)
internal class PhoneRadios(context: Context) : Radios {
    private val context = context.applicationContext

    override fun isGranted(permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission") // isGranted(ACCESS_FINE_LOCATION) is checked first.
    override fun lastKnownPosition(): Position? =
        context.getSystemService(LocationManager::class.java)
            ?.takeIf { isGranted(Manifest.permission.ACCESS_FINE_LOCATION) }
            ?.let { manager -> manager.allProviders.mapNotNull(manager::getLastKnownLocation).maxByOrNull(Location::getTime) }
            ?.let { Position(it.latitude, it.longitude, it.altitude.takeIf { _ -> it.hasAltitude() }) }

    override fun bluetooth(drone: FakeDrone, scope: CoroutineScope): Transmitter<BluetoothStatus> =
        BluetoothTransmitter(context.getSystemService(BluetoothManager::class.java)?.adapter, drone, scope)

    override fun wifiAware(drone: FakeDrone, scope: CoroutineScope): Transmitter<WifiAwareStatus> =
        WifiAwareTransmitter(
            context.getSystemService(WifiAwareManager::class.java)
                ?.takeIf { context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_AWARE) },
            drone,
            scope,
        )
}
