package org.opendroneid.android.ui.map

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.opendroneid.android.BuildConfig
import org.opendroneid.android.R
import org.opendroneid.android.ui.drone.DroneList
import org.opendroneid.android.ui.theme.MinTouchTarget

/**
 * The start screen: the map, with the drones in a sheet the user drags up from the bottom.
 * [banner] sits above the map, for the startup prompts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    content: MapContent,
    googleMapType: GoogleMapType,
    onClear: () -> Unit,
    onOpenDetails: (Long) -> Unit,
    banner: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }
    val maxSheetHeight = with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height * SHEET_MAX_FRACTION).toDp() }
    BottomSheetScaffold(
        modifier = modifier,
        scaffoldState = rememberBottomSheetScaffoldState(),
        sheetPeekHeight = SHEET_PEEK_HEIGHT,
        sheetContent = {
            Column(Modifier.heightIn(max = maxSheetHeight)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        pluralStringResource(R.plurals.drone_count, content.drones.size, content.drones.size),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onClear, enabled = content.drones.isNotEmpty(), modifier = Modifier.heightIn(min = MinTouchTarget)) { Text(stringResource(R.string.Clear)) }
                }
                DroneList(
                    drones = content.drones,
                    selectedId = selectedId,
                    onSelect = { selectedId = it },
                    onOpenDetails = onOpenDetails,
                )
            }
        },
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
            DroneMap(content.copy(selectedId = selectedId), googleMapType, onSelect = { selectedId = it }, modifier = Modifier.weight(1f))
        }
    }
}

/** The sheet's header and its first drone. */
private val SHEET_PEEK_HEIGHT = 200.dp
private const val SHEET_MAX_FRACTION = 0.6f
