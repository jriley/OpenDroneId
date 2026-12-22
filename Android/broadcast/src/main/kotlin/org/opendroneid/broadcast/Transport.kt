package org.opendroneid.broadcast

import android.Manifest
import android.os.Build

/** A radio the fake drone can broadcast on, and the permissions it can't run without. */
enum class Transport(val requiredPermissions: List<String>) {
    BLUETOOTH(
        listOfNotNull(Manifest.permission.BLUETOOTH_ADVERTISE.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }),
    ),
    WIFI_AWARE(
        listOfNotNull(
            Manifest.permission.NEARBY_WIFI_DEVICES.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU },
            Manifest.permission.ACCESS_FINE_LOCATION,
        ),
    ),
}
