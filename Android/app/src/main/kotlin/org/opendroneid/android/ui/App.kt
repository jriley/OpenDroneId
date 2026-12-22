package org.opendroneid.android.ui

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import org.opendroneid.android.R
import org.opendroneid.android.app.ScanViewModel
import org.opendroneid.android.ui.drone.DroneDetailScreen
import org.opendroneid.android.ui.map.GoogleMapType
import org.opendroneid.android.ui.map.MapContent
import org.opendroneid.android.ui.map.MapScreen
import org.opendroneid.android.ui.settings.SettingsActions
import org.opendroneid.android.ui.settings.SettingsScreen
import org.opendroneid.android.ui.settings.SettingsState
import org.opendroneid.android.ui.startup.ReadinessBanner
import org.opendroneid.android.ui.startup.StartupViewModel

/**
 * The receiver's screens: a bottom navigation bar over the map and the settings, and each
 * drone's details on top. Scanning follows this screen: on while it shows, off a few seconds
 * after it hides.
 */
@Composable
fun OpenDroneIdApp(scan: ScanViewModel, startup: StartupViewModel) {
    val backStack = rememberSaveable(saver = Destination.BackStackSaver) { SnapshotStateList<Destination>().apply { add(Destination.Map) } }
    var googleMapType by rememberSaveable { mutableStateOf(GoogleMapType.HYBRID) }
    val readiness by startup.readiness.collectAsStateWithLifecycle()
    val requestPermissions = rememberPermissionRequest(startup, onAnswered = scan::onReadyToScan)

    LifecycleResumeEffect(scan) {
        scan.onScreenVisible()
        startup.onScreenResumed()
        onPauseOrDispose { scan.onScreenHidden() }
    }
    LaunchedEffect(Unit) {
        if (startup.readiness.value.permissions.missing.isEmpty()) scan.onReadyToScan() else requestPermissions()
    }
    LaunchedEffect(Unit) { startup.gains.collect { scan.restartScanners() } }

    val current = backStack.lastOrNull()
    Scaffold(
        bottomBar = {
            if (current in Destination.topLevel) {
                NavigationBar {
                    Destination.topLevel.forEach { destination ->
                        NavigationBarItem(
                            selected = current == destination,
                            onClick = { backStack.showTopLevel(destination) },
                            icon = { Icon(destination.icon, contentDescription = null) },
                            label = { Text(stringResource(destination.label)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavDisplay(
            backStack = backStack,
            onBack = { backStack.removeLastOrNull() },
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
            entryProvider = entryProvider {
                entry<Destination.Map> {
                    val drones by scan.drones.collectAsStateWithLifecycle()
                    val tracks by scan.tracks.collectAsStateWithLifecycle()
                    MapScreen(
                        content = MapContent(drones, tracks),
                        googleMapType = googleMapType,
                        onClear = scan::clear,
                        onOpenDetails = { id -> backStack.add(Destination.DroneDetail(id)) },
                        banner = { ReadinessBanner(readiness, onRequestPermissions = requestPermissions) },
                    )
                }
                entry<Destination.Settings> {
                    SettingsScreen(settingsState(scan, googleMapType), settingsActions(scan) { googleMapType = it })
                }
                entry<Destination.DroneDetail> { destination ->
                    val drones by scan.drones.collectAsStateWithLifecycle()
                    DroneDetailScreen(drones.firstOrNull { it.id == destination.droneId }, onBack = { backStack.removeLastOrNull() })
                }
            },
        )
    }
}

/**
 * Asks for every missing permission in one go. Afterwards [onAnswered] runs whatever was granted,
 * and the banner offers the app's Settings page if the system won't ask again.
 */
@Composable
private fun rememberPermissionRequest(startup: StartupViewModel, onAnswered: () -> Unit): () -> Unit {
    val activity = LocalActivity.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val denied = results.filterValues { it.not() }.keys
        startup.onPermissionsAnswered(isDeniedForGood = denied.isNotEmpty() && denied.none { activity.shouldExplain(it) })
        onAnswered()
    }
    return remember(launcher) { { launcher.launch(startup.permissionsToRequest.toTypedArray()) } }
}

private fun Activity?.shouldExplain(permission: String): Boolean = this?.shouldShowRequestPermissionRationale(permission) == true

@Composable
private fun settingsState(scan: ScanViewModel, googleMapType: GoogleMapType): SettingsState {
    val bluetooth by scan.bluetoothEnabled.collectAsStateWithLifecycle()
    val wifiAware by scan.wifiAwareEnabled.collectAsStateWithLifecycle()
    val isCsvLogOn by scan.isCsvLogEnabled.collectAsStateWithLifecycle()
    val csvLog by scan.csvLog.collectAsStateWithLifecycle()
    return SettingsState(bluetooth, wifiAware, isCsvLogOn, csvLog, googleMapType)
}

@Composable
private fun settingsActions(scan: ScanViewModel, onGoogleMapType: (GoogleMapType) -> Unit): SettingsActions =
    remember(scan, onGoogleMapType) {
        object : SettingsActions {
            override fun setBluetoothScan(on: Boolean) = scan.setBluetoothEnabled(on)

            override fun setWifiAwareScan(on: Boolean) = scan.setWifiAwareEnabled(on)

            override fun setCsvLog(on: Boolean) = scan.setCsvLogEnabled(on)

            override fun setGoogleMapType(type: GoogleMapType) = onGoogleMapType(type)
        }
    }

/** Switching tabs keeps the map at the bottom, so Back from Settings returns to it. */
private fun SnapshotStateList<Destination>.showTopLevel(destination: Destination) {
    clear()
    add(Destination.Map)
    if (destination != Destination.Map) add(destination)
}

private val Destination.icon
    get() = if (this == Destination.Settings) Icons.Filled.Settings else Icons.Filled.LocationOn

private val Destination.label: Int
    get() = if (this == Destination.Settings) R.string.settings else R.string.nav_map
