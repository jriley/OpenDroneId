package org.opendroneid.android.ui.startup

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.opendroneid.android.R
import org.opendroneid.android.ui.theme.MinTouchTarget

/**
 * One row for each thing stopping the receiver from hearing every transport, each with the button
 * that fixes it. Shows nothing once the phone is ready.
 */
@Composable
fun ReadinessBanner(
    readiness: StartupViewModel.Readiness,
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    if (readiness.isReady.not()) {
        Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                if (readiness.permissions.missing.isNotEmpty()) {
                    if (readiness.permissions.isDeniedForGood) {
                        BannerRow(R.string.startup_permissions_missing, R.string.startup_open_settings) {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                            )
                        }
                    } else {
                        BannerRow(R.string.startup_permissions_missing, R.string.startup_grant, onRequestPermissions)
                    }
                }
                if (readiness.isLocationOn.not()) {
                    BannerRow(R.string.startup_location_off, R.string.startup_turn_on) {
                        context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                    }
                }
                if (readiness.isBluetoothOn.not()) {
                    BannerRow(R.string.startup_bluetooth_off, R.string.startup_turn_on) {
                        context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                    }
                }
            }
        }
    }
}

@Composable
private fun BannerRow(message: Int, action: Int, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            stringResource(message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onClick, modifier = Modifier.heightIn(min = MinTouchTarget)) { Text(stringResource(action)) }
    }
}
