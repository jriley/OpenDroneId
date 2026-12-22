package org.opendroneid.transmitter

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.wifi.aware.WifiAwareManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * Debug tool: makes this phone broadcast a fake drone's Remote ID over Bluetooth and Wi-Fi
 * Aware, each started and stopped on its own, to test the receiver app on another phone.
 * Keep the screen on while it runs.
 */
class TransmitterActivity : ComponentActivity() {
    /** The drone being transmitted; null when no transport is running. */
    private val session = MutableStateFlow<Session?>(null)

    /** Why the last start didn't happen, shown above the status until the next start. */
    private val notice = MutableStateFlow<String?>(null)
    private lateinit var status: TextView
    private lateinit var toggles: Map<Transport, Button>

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        status = TextView(this).apply { textSize = 16f }
        toggles = Transport.entries.associateWith(::toggle)
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(48, 160, 48, 48)
                addView(TextView(this@TransmitterActivity).apply { text = getString(R.string.intro); textSize = 18f })
                toggles.values.forEach(::addView)
                addView(status)
            },
        )
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                session
                    .flatMapLatest { current ->
                        current?.let { combine(it.bluetooth.status, it.wifiAware.status) { bt, aware -> statusText(current, bt, aware) } }
                            ?: flowOf(getString(R.string.not_transmitting))
                    }
                    .combine(notice) { text, message -> message?.let { "$it\n\n$text" } ?: text }
                    .collect { text ->
                        status.text = text
                        // Here too, because a transport can end on its own (Wi-Fi Aware session ended).
                        updateToggles()
                    }
            }
        }
    }

    override fun onDestroy() {
        session.value?.let { current -> Transport.entries.forEach { current[it].stop() } }
        super.onDestroy()
    }

    /** A start/stop button with its own permission request, so the result knows which transport asked. */
    private fun toggle(transport: Transport): Button {
        val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { start(transport) }
        return Button(this).apply {
            setOnClickListener {
                if (isRunning(transport)) {
                    stop(transport)
                } else {
                    // Location too, for the drone's position, even where the transport doesn't need it.
                    permissionRequest.launch((transport.requiredPermissions + Manifest.permission.ACCESS_FINE_LOCATION).distinct().toTypedArray())
                }
            }
        }
    }

    private fun isRunning(transport: Transport): Boolean = session.value?.get(transport)?.isRunning == true

    private fun start(transport: Transport) {
        if (transport.requiredPermissions.all(::isGranted)) {
            notice.value = null
            // A session whose transports all ended on their own is replaced too, for a fresh position.
            (session.value?.takeIf { it.isActive } ?: newSession().also { session.value = it })[transport].start()
        } else {
            notice.value = getString(transport.needsPermission)
        }
        updateToggles()
    }

    /** Stops one transport; once both are stopped, the next start takes a fresh position. */
    private fun stop(transport: Transport) {
        session.value?.let { current ->
            current[transport].stop()
            if (current.isActive.not()) session.value = null
        }
        updateToggles()
    }

    private fun newSession(): Session {
        val center = lastKnownPosition()
        val drone = FakeDrone(center)
        val awareManager = getSystemService(WifiAwareManager::class.java)
            ?.takeIf { packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_AWARE) }
        return Session(
            center = center,
            bluetooth = BluetoothTransmitter(getSystemService(BluetoothManager::class.java)?.adapter, drone, lifecycleScope),
            wifiAware = WifiAwareTransmitter(awareManager, drone, lifecycleScope),
        )
    }

    /** Called on every status change (several a second), so it only touches a button whose label changes. */
    private fun updateToggles() {
        toggles.forEach { (transport, button) ->
            val label = getString(if (isRunning(transport)) transport.stop else transport.start)
            if (button.text != label) button.text = label
        }
    }

    private fun statusText(current: Session, bluetooth: BluetoothTransmitter.Status, aware: WifiAwareTransmitter.Status): String =
        getString(
            R.string.status,
            FakeDrone.DEFAULT_SERIAL,
            current.center?.let { getString(R.string.circling) } ?: getString(R.string.no_position),
            bluetooth.legacy,
            bluetooth.longRange,
            bluetooth.advertisements,
            aware.state,
            aware.publishes,
        )

    private fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    /** The newest last-known fix from any provider, or null without permission or a fix. */
    @SuppressLint("MissingPermission") // Checked first.
    private fun lastKnownPosition(): Position? =
        getSystemService(LocationManager::class.java)
            ?.takeIf { isGranted(Manifest.permission.ACCESS_FINE_LOCATION) }
            ?.let { manager -> manager.allProviders.mapNotNull(manager::getLastKnownLocation).maxByOrNull(Location::getTime) }
            ?.let { Position(it.latitude, it.longitude, it.altitude.takeIf { _ -> it.hasAltitude() }) }

    private enum class Transport(
        @StringRes val start: Int,
        @StringRes val stop: Int,
        @StringRes val needsPermission: Int,
        /** What the transport can't run without. */
        val requiredPermissions: List<String>,
    ) {
        BLUETOOTH(
            R.string.start_bluetooth,
            R.string.stop_bluetooth,
            R.string.needs_bluetooth_permission,
            listOfNotNull(Manifest.permission.BLUETOOTH_ADVERTISE.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }),
        ),
        WIFI_AWARE(
            R.string.start_wifi_aware,
            R.string.stop_wifi_aware,
            R.string.needs_wifi_aware_permission,
            listOfNotNull(
                Manifest.permission.NEARBY_WIFI_DEVICES.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU },
                Manifest.permission.ACCESS_FINE_LOCATION,
            ),
        ),
    }

    /** One fake drone and its two transmitters, made when the first transport starts. */
    private class Session(val center: Position?, val bluetooth: BluetoothTransmitter, val wifiAware: WifiAwareTransmitter) {
        val isActive: Boolean
            get() = Transport.entries.any { this[it].isRunning }

        operator fun get(transport: Transport): Transmitter = when (transport) {
            Transport.BLUETOOTH -> bluetooth
            Transport.WIFI_AWARE -> wifiAware
        }
    }
}
