package org.opendroneid.transmitter

import android.Manifest
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.opendroneid.broadcast.BroadcastState
import org.opendroneid.broadcast.Transport

/**
 * Debug tool: makes this phone broadcast a fake drone's Remote ID over Bluetooth and Wi-Fi
 * Aware, each started and stopped on its own, to test the receiver app on another phone.
 * Keep the screen on while it runs. The broadcast lives in [TransmitterViewModel], so it keeps
 * going through a rotation.
 */
class TransmitterActivity : ComponentActivity() {
    private val viewModel: TransmitterViewModel by viewModels { TransmitterViewModel.Factory }
    private lateinit var status: TextView
    private lateinit var toggles: Map<Transport, Button>

    private val Transport.startLabel: Int
        @StringRes get() = when (this) {
            Transport.BLUETOOTH -> R.string.start_bluetooth
            Transport.WIFI_AWARE -> R.string.start_wifi_aware
        }

    private val Transport.stopLabel: Int
        @StringRes get() = when (this) {
            Transport.BLUETOOTH -> R.string.stop_bluetooth
            Transport.WIFI_AWARE -> R.string.stop_wifi_aware
        }

    private val Transport.needsPermission: Int
        @StringRes get() = when (this) {
            Transport.BLUETOOTH -> R.string.needs_bluetooth_permission
            Transport.WIFI_AWARE -> R.string.needs_wifi_aware_permission
        }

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
                viewModel.broadcast.combine(viewModel.notice, ::render).collect {}
            }
        }
    }

    /** A start/stop button with its own permission request, so the result knows which transport asked. */
    private fun toggle(transport: Transport): Button {
        val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            viewModel.start(transport)
        }
        return Button(this).apply {
            setOnClickListener {
                if (isRunning(transport)) {
                    viewModel.stop(transport)
                } else {
                    // Location too, for the drone's position, even where the transport doesn't need it.
                    permissionRequest.launch((transport.requiredPermissions + Manifest.permission.ACCESS_FINE_LOCATION).distinct().toTypedArray())
                }
            }
        }
    }

    private fun render(broadcast: BroadcastState, notice: TransmitterViewModel.Notice) {
        val text = statusText(broadcast)
        status.text = when (notice) {
            is TransmitterViewModel.Notice.NeedsPermission -> "${getString(notice.transport.needsPermission)}\n\n$text"
            TransmitterViewModel.Notice.None -> text
        }
        updateToggles(broadcast)
    }

    private fun isRunning(transport: Transport): Boolean =
        (viewModel.broadcast.value as? BroadcastState.Active)?.running?.contains(transport) == true

    /** Called on every status change (several a second), so it only touches a button whose label changes. */
    private fun updateToggles(broadcast: BroadcastState) {
        val running = (broadcast as? BroadcastState.Active)?.running.orEmpty()
        toggles.forEach { (transport, button) ->
            val label = getString(if (transport in running) transport.stopLabel else transport.startLabel)
            if (button.text != label) button.text = label
        }
    }

    private fun statusText(broadcast: BroadcastState): String = when (broadcast) {
        BroadcastState.Idle -> getString(R.string.not_transmitting)
        is BroadcastState.Active -> getString(
            R.string.status,
            broadcast.serial,
            getString(if (broadcast.hasPosition) R.string.circling else R.string.no_position),
            broadcast.bluetooth.legacy,
            broadcast.bluetooth.longRange,
            broadcast.bluetooth.advertisements,
            broadcast.wifiAware.state,
            broadcast.wifiAware.publishes,
        )
    }
}
