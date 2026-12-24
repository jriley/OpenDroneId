package org.opendroneid.android.ui.nearby

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.opendroneid.android.R
import org.opendroneid.android.ui.ScanningOffMessage
import org.opendroneid.android.ui.theme.MinTouchTarget

/** The Wi-Fi networks around the phone, one row per device, or why there are none to show. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NearbyDevicesScreen(state: NearbyScreenState, onTurnScanOn: () -> Unit, modifier: Modifier = Modifier) {
    Scaffold(modifier = modifier, topBar = { TopAppBar(title = { Text(stringResource(R.string.nav_wifi)) }) }) { padding ->
        when (state) {
            NearbyScreenState.Searching -> Message(R.string.nearby_searching, Modifier.padding(padding))
            NearbyScreenState.ScanningOff -> ScanningOffMessage(R.string.nearby_scanning_off, onTurnScanOn, Modifier.padding(padding))
            NearbyScreenState.NeedsLocationPermission -> Message(R.string.nearby_needs_location_permission, Modifier.padding(padding))
            NearbyScreenState.WifiOff -> Message(R.string.nearby_wifi_off, Modifier.padding(padding))
            NearbyScreenState.Unsupported -> Message(R.string.nearby_unsupported, Modifier.padding(padding))
            is NearbyScreenState.Showing -> DeviceList(state, Modifier.padding(padding))
        }
    }
}

/**
 * A lazy list keeps its first visible row in place when rows are added above it, even at the top,
 * which would leave a new drone row out of view. So the list stays at the top while it is there,
 * and scrolls back up when a probable drone takes the first row.
 */
@Composable
private fun DeviceList(state: NearbyScreenState.Showing, modifier: Modifier) {
    val listState = rememberLazyListState()
    SideEffect { if (listState.isScrollInProgress.not() && listState.isAtTop) listState.requestScrollToItem(0) }
    LaunchedEffect(state.leadingDroneId) { if (state.leadingDroneId.isNotEmpty()) listState.animateScrollToItem(0) }
    LazyColumn(modifier, listState) {
        items(state.rows, key = NearbyRowState::id) { row -> NearbyRow(row) }
    }
}

private val LazyListState.isAtTop: Boolean
    get() = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0

@Composable
private fun Message(@StringRes text: Int, modifier: Modifier) {
    Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(stringResource(text), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }
}

/** One device. A probable drone has the error container color, so it stands out from the rest. */
@Composable
private fun NearbyRow(row: NearbyRowState) {
    ListItem(
        modifier = Modifier.heightIn(min = MinTouchTarget),
        colors = rowColors(row.isProbableDrone),
        headlineContent = { Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                Text(row.kindLabel, fontWeight = if (row.isProbableDrone) FontWeight.Bold else null)
                if (row.makerLine.isNotEmpty()) Text(row.makerLine)
                Text(row.addresses, style = MaterialTheme.typography.labelSmall)
                Text(row.bands + " · " + row.signal, style = MaterialTheme.typography.labelSmall)
                if (row.clueSummary.isNotEmpty()) Text(row.clueSummary, style = MaterialTheme.typography.bodySmall)
            }
        },
    )
}

@Composable
private fun rowColors(isProbableDrone: Boolean): ListItemColors {
    val defaults = ListItemDefaults.colors()
    val droneContainer = MaterialTheme.colorScheme.errorContainer
    return remember(defaults, droneContainer, isProbableDrone) { if (isProbableDrone) defaults.copy(containerColor = droneContainer) else defaults }
}
