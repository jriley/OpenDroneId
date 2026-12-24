package org.opendroneid.android.ui

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import kotlinx.coroutines.flow.StateFlow
import org.opendroneid.android.R
import org.opendroneid.android.app.ScanViewModel
import org.opendroneid.android.app.screen.ScreenViewModel
import org.opendroneid.android.bluetooth.BluetoothViewModel
import org.opendroneid.android.nearby.NearbyViewModel
import org.opendroneid.android.scan.ScanKind
import org.opendroneid.android.ui.bluetooth.BluetoothScreen
import org.opendroneid.android.ui.drone.DetailScreenState
import org.opendroneid.android.ui.drone.DroneDetailScreen
import org.opendroneid.android.ui.map.GoogleMapType
import org.opendroneid.android.ui.map.MapScreenActions
import org.opendroneid.android.ui.map.MapLayer
import org.opendroneid.android.ui.map.MapLayerState
import org.opendroneid.android.ui.map.MapScreen
import org.opendroneid.android.ui.map.MapSlot
import org.opendroneid.android.ui.nearby.NearbyDevicesScreen
import org.opendroneid.android.ui.settings.SettingsActions
import org.opendroneid.android.ui.settings.SettingsScreen
import org.opendroneid.android.ui.scanindicator.ScanIndicator
import org.opendroneid.android.ui.scanindicator.ScanIndicatorStripHeight
import org.opendroneid.android.ui.scanindicator.ScanIndicatorState
import org.opendroneid.android.ui.startup.ReadinessBanner
import org.opendroneid.android.ui.startup.StartupViewModel

/**
 * The receiver's screens: a bottom navigation bar over the map, the Wi-Fi and Bluetooth inventories and the settings, and each
 * drone's details on top. Scanning follows this screen: on while it shows, off a few seconds
 * after it hides.
 */
@Composable
fun OpenDroneIdApp(scan: ScanViewModel, screens: ScreenViewModel, nearby: NearbyViewModel, bluetooth: BluetoothViewModel, startup: StartupViewModel, scanIndicator: StateFlow<ScanIndicatorState>) {
    val backStack = rememberSaveable(saver = Destination.BackStackSaver) { SnapshotStateList<Destination>().apply { add(Destination.Map) } }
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

    // The bar's measured height, kept while it slides away, so the screens under it don't jump.
    var barHeight by remember { mutableStateOf(0.dp) }
    val mapLayer = remember { MapLayerState() }
    Surface(color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize()) {
            // A top-level screen sits above the bar, and the bar handles the navigation-bar inset.
            val aboveBar = Modifier.padding(bottom = barHeight).consumeWindowInsets(WindowInsets.navigationBars)
            // Under the screens, so switching tabs doesn't rebuild the map; the Map tab's entry is its slot.
            MapLayer(mapLayer) {
                val state by screens.mapScreen.collectAsStateWithLifecycle()
                val settings by screens.settings.collectAsStateWithLifecycle()
                MapScreen(
                    state = state,
                    cameraTargets = screens.cameraTargets,
                    googleMapType = settings.googleMapType,
                    actions = mapScreenActions(scan, screens) { id -> backStack.add(Destination.DroneDetail(id)) },
                    banner = { ReadinessBanner(readiness, onRequestPermissions = requestPermissions) },
                    modifier = aboveBar,
                )
            }
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeLastOrNull() },
                entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
                transitionSpec = ScreenTransitions.push(),
                popTransitionSpec = ScreenTransitions.pop(),
                predictivePopTransitionSpec = ScreenTransitions.predictivePop(),
                entryProvider = entryProvider {
                    entry<Destination.Map>(metadata = ScreenTransitions.tab(Destination.topLevel.indexOf(Destination.Map))) {
                        MapSlot(mapLayer)
                    }
                    entry<Destination.Wifi>(metadata = ScreenTransitions.tab(Destination.topLevel.indexOf(Destination.Wifi))) {
                        val state by nearby.screen.collectAsStateWithLifecycle()
                        Opaque { NearbyDevicesScreen(state, onTurnScanOn = nearby::turnScanOn, modifier = aboveBar) }
                    }
                    entry<Destination.Bluetooth>(metadata = ScreenTransitions.tab(Destination.topLevel.indexOf(Destination.Bluetooth))) {
                        val state by bluetooth.screen.collectAsStateWithLifecycle()
                        Opaque { BluetoothScreen(state, onTurnScanOn = bluetooth::turnScanOn, modifier = aboveBar) }
                    }
                    entry<Destination.Settings>(metadata = ScreenTransitions.tab(Destination.topLevel.indexOf(Destination.Settings))) {
                        val settings by screens.settings.collectAsStateWithLifecycle()
                        Opaque { SettingsScreen(settings, settingsActions(scan, screens), aboveBar) }
                    }
                    entry<Destination.DroneDetail> { destination ->
                        val details = remember(destination.droneId) { screens.details(destination.droneId) }
                        val state by details.collectAsStateWithLifecycle(DetailScreenState.Loading)
                        Opaque { DroneDetailScreen(state, onBack = { backStack.removeLastOrNull() }, Modifier.padding(bottom = ScanIndicatorStripHeight)) }
                    }
                },
            )
            BottomBar(backStack, scanIndicator, onHeightChanged = { barHeight = it }, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** Every screen but the map's is opaque, since the map stays underneath them. */
@Composable
private fun Opaque(content: @Composable () -> Unit) = Surface(color = MaterialTheme.colorScheme.background, content = content)

/**
 * The tabs. It reads the back stack itself, so a tab switch recomposes the bar and the screens,
 * not the whole app. Slides away with the screens that cover it, rather than vanishing. The
 * scanning indicator sits on top of the bar; where the bar is hidden it sits above the system
 * navigation area instead.
 */
@Composable
private fun BottomBar(
    backStack: SnapshotStateList<Destination>,
    scanIndicator: StateFlow<ScanIndicatorState>,
    onHeightChanged: (Dp) -> Unit,
    modifier: Modifier,
) {
    val current = backStack.lastOrNull()
    val isTopLevel = current in Destination.topLevel
    val density = LocalDensity.current
    Box(modifier) {
        AnimatedVisibility(
            visible = isTopLevel,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(Modifier.onSizeChanged { size -> if (size.height > 0) onHeightChanged(with(density) { size.height.toDp() }) }) {
                ScanIndicator(scanIndicator, NavigationBarDefaults.containerColor)
                NavigationBar {
                    Destination.topLevel.forEach { destination ->
                        NavigationBarItem(
                            selected = current == destination,
                            onClick = { backStack.showTopLevel(destination) },
                            icon = { Icon(destination.icon(), contentDescription = null) },
                            label = { Text(stringResource(destination.label)) },
                        )
                    }
                }
            }
        }
        if (isTopLevel.not()) {
            Column(Modifier.align(Alignment.BottomCenter).background(MaterialTheme.colorScheme.background).navigationBarsPadding()) {
                ScanIndicator(scanIndicator, MaterialTheme.colorScheme.background)
            }
        }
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
private fun mapScreenActions(scan: ScanViewModel, screens: ScreenViewModel, onOpenDetails: (Long) -> Unit): MapScreenActions =
    remember(scan, screens, onOpenDetails) {
        object : MapScreenActions {
            override fun clear() = scan.clear()

            override fun select(droneId: Long) = screens.selectDrone(droneId)

            override fun openDetails(droneId: Long) = onOpenDetails(droneId)
        }
    }

@Composable
private fun settingsActions(scan: ScanViewModel, screens: ScreenViewModel): SettingsActions =
    remember(scan, screens) {
        object : SettingsActions {
            override fun setScan(kind: ScanKind, on: Boolean) = scan.setScan(kind, on)

            override fun setCsvLog(on: Boolean) = scan.setCsvLogEnabled(on)

            override fun setGoogleMapType(type: GoogleMapType) = screens.setGoogleMapType(type)
        }
    }

/** Switching tabs keeps the map at the bottom, so Back from any other tab returns to it. */
private fun SnapshotStateList<Destination>.showTopLevel(destination: Destination) {
    clear()
    add(Destination.Map)
    if (destination != Destination.Map) add(destination)
}

@Composable
private fun Destination.icon(): Painter = when (this) {
    Destination.Settings -> rememberVectorPainter(Icons.Filled.Settings)
    Destination.Wifi -> painterResource(R.drawable.ic_wifi)
    Destination.Bluetooth -> painterResource(R.drawable.ic_bluetooth)
    else -> rememberVectorPainter(Icons.Filled.LocationOn)
}

private val Destination.label: Int
    get() = when (this) {
        Destination.Settings -> R.string.settings
        Destination.Wifi -> R.string.nav_wifi
        Destination.Bluetooth -> R.string.nav_bluetooth
        else -> R.string.nav_map
    }
