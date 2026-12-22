package org.opendroneid.android.ui.map

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.Flow
import org.opendroneid.android.BuildConfig
import org.opendroneid.android.R
import org.opendroneid.android.protocol.LatLon
import org.opendroneid.android.ui.drone.DroneList
import org.opendroneid.android.ui.theme.MinTouchTarget

/** The user's taps on the map screen. */
interface MapScreenActions {
    fun clear()
    fun select(droneId: Long)
    fun openDetails(droneId: Long)
}

/**
 * The start screen: the map, with the drones in a sheet the user drags up from the bottom.
 * [banner] sits above the map, for the startup prompts. The map pans to each of [cameraTargets].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    state: MapScreenState,
    cameraTargets: Flow<LatLon>,
    googleMapType: GoogleMapType,
    actions: MapScreenActions,
    banner: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val maxSheetHeight = with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height * SHEET_MAX_FRACTION).toDp() }
    BottomSheetScaffold(
        modifier = modifier,
        scaffoldState = rememberBottomSheetScaffoldState(),
        sheetPeekHeight = SHEET_PEEK_HEIGHT,
        sheetContent = { Box(Modifier.heightIn(max = maxSheetHeight)) { DroneSheet(state, actions) } },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).windowInsetsPadding(WindowInsets.statusBars)) {
            banner()
            // Above the map, since the sheet covers its bottom edge.
            if (BuildConfig.USE_GOOGLE_MAPS.not()) {
                Text(
                    stringResource(R.string.copyright_osm),
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            DroneMap(state.markers, cameraTargets, googleMapType, onSelect = actions::select, modifier = Modifier.weight(1f))
        }
    }
}

/** The sheet's header, with the drone count and the Clear button, over the drone list. */
@Composable
private fun DroneSheet(state: MapScreenState, actions: MapScreenActions) {
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(state.droneCount, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = actions::clear, enabled = state.canClear, modifier = Modifier.heightIn(min = MinTouchTarget)) { Text(stringResource(R.string.Clear)) }
        }
        DroneList(state.rows, onSelect = actions::select, onOpenDetails = actions::openDetails)
    }
}

/** The sheet's header and its first drone. */
private val SHEET_PEEK_HEIGHT = 200.dp
private const val SHEET_MAX_FRACTION = 0.6f
