package org.opendroneid.android.ui.settings

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** Which Remote ID transports this phone's hardware can receive. */
data class PhoneSupport(
    val isCodedPhySupported: Boolean = false,
    val isExtendedAdvertisingSupported: Boolean = false,
    val isWifiAwareSupported: Boolean = false,
) {
    companion object {
        fun of(context: Context): PhoneSupport {
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            val isOreo = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            return PhoneSupport(
                isCodedPhySupported = isOreo && adapter?.isLeCodedPhySupported == true,
                isExtendedAdvertisingSupported = isOreo && adapter?.isLeExtendedAdvertisingSupported == true,
                isWifiAwareSupported = isOreo && context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_AWARE),
            )
        }
    }
}
