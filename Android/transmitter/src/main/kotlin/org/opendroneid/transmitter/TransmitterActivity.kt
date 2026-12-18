package org.opendroneid.transmitter

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch

/**
 * Debug tool: makes this phone broadcast a fake drone's Remote ID over Bluetooth, to test the
 * receiver app on another phone. Keep the screen on while it runs.
 */
class TransmitterActivity : ComponentActivity() {
    private var transmitter: BluetoothTransmitter? = null
    private lateinit var status: TextView
    private lateinit var toggle: Button

    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasAdvertisePermission()) start() else status.text = getString(R.string.needs_permission)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        status = TextView(this).apply { textSize = 16f }
        toggle = Button(this).apply {
            text = getString(R.string.start)
            setOnClickListener { if (transmitter == null) requestAndStart() else stop() }
        }
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(48, 160, 48, 48)
                addView(TextView(this@TransmitterActivity).apply { text = getString(R.string.intro); textSize = 18f })
                addView(toggle)
                addView(status)
            },
        )
    }

    override fun onDestroy() {
        stop()
        super.onDestroy()
    }

    private fun requestAndStart() {
        val permissions = listOfNotNull(
            Manifest.permission.BLUETOOTH_ADVERTISE.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S },
            Manifest.permission.ACCESS_FINE_LOCATION,
        )
        permissionRequest.launch(permissions.toTypedArray())
    }

    private fun start() {
        val center = lastKnownPosition()
        val drone = FakeDrone(center)
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        transmitter = BluetoothTransmitter(adapter, drone, lifecycleScope).also { started ->
            started.start()
            toggle.text = getString(R.string.stop)
            lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    started.status.collect { show(it, center) }
                }
            }
        }
    }

    private fun stop() {
        transmitter?.stop()
        transmitter = null
        toggle.text = getString(R.string.start)
    }

    private fun show(state: BluetoothTransmitter.Status, center: Position?) {
        status.text = getString(
            R.string.status,
            FakeDrone.DEFAULT_SERIAL,
            center?.let { getString(R.string.circling) } ?: getString(R.string.no_position),
            state.legacy,
            state.longRange,
            state.advertisements,
        )
    }

    private fun hasAdvertisePermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED

    /** The newest last-known fix from any provider, or null without permission or a fix. */
    @SuppressLint("MissingPermission") // Checked first.
    private fun lastKnownPosition(): Position? =
        getSystemService(LocationManager::class.java)
            ?.takeIf { ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED }
            ?.let { manager -> manager.allProviders.mapNotNull(manager::getLastKnownLocation).maxByOrNull(Location::getTime) }
            ?.let { Position(it.latitude, it.longitude, it.altitude.takeIf { _ -> it.hasAltitude() }) }
}
