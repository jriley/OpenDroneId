package org.opendroneid.android.ui.bluetooth

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.opendroneid.android.R
import org.opendroneid.android.ui.ScanningOffMessage
import org.opendroneid.android.ui.theme.MinTouchTarget

/** The Bluetooth devices around the phone: the counts by kind, then one row per device, or why there are none to show. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BluetoothScreen(state: BluetoothScreenState, onTurnScanOn: () -> Unit, modifier: Modifier = Modifier) {
    Scaffold(modifier = modifier, topBar = { TopAppBar(title = { Text(stringResource(R.string.nav_bluetooth)) }) }) { padding ->
        when (state) {
            BluetoothScreenState.Searching -> Message(R.string.ble_searching, Modifier.padding(padding))
            BluetoothScreenState.ScanningOff -> ScanningOffMessage(R.string.ble_scanning_off, onTurnScanOn, Modifier.padding(padding))
            BluetoothScreenState.NeedsPermission -> Message(R.string.ble_needs_permission, Modifier.padding(padding))
            BluetoothScreenState.BluetoothOff -> Message(R.string.ble_bluetooth_off, Modifier.padding(padding))
            BluetoothScreenState.Unsupported -> Message(R.string.ble_unsupported, Modifier.padding(padding))
            is BluetoothScreenState.Showing -> DeviceList(state, Modifier.padding(padding))
        }
    }
}

/** Stays at the top while it is there, and scrolls back up when a drone takes the first row, as the Wi-Fi list does. */
@Composable
private fun DeviceList(state: BluetoothScreenState.Showing, modifier: Modifier) {
    val listState = rememberLazyListState()
    var isUnknownOpen by rememberSaveable { mutableStateOf(false) }
    SideEffect { if (listState.isScrollInProgress.not() && listState.isAtTop) listState.requestScrollToItem(0) }
    LaunchedEffect(state.leadingDroneId) { if (state.leadingDroneId.isNotEmpty()) listState.animateScrollToItem(0) }
    LazyColumn(modifier, listState) {
        item(key = SUMMARY_KEY) {
            Text(
                state.summary,
                modifier = Modifier.fillMaxWidth().heightIn(min = MinTouchTarget).padding(PaddingValues(horizontal = 16.dp, vertical = 8.dp)),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        items(state.rows, key = BluetoothRowState::id) { row -> BluetoothRow(row) }
        if (state.unknownRows.isNotEmpty()) {
            item(key = UNKNOWN_GROUP_KEY) { UnknownGroupRow(state.unknownTitle, isUnknownOpen) { isUnknownOpen = isUnknownOpen.not() } }
            if (isUnknownOpen) items(state.unknownRows, key = BluetoothRowState::id) { row -> BluetoothRow(row) }
        }
    }
}

private const val SUMMARY_KEY = "summary"
private const val UNKNOWN_GROUP_KEY = "unknown-group"

/** The devices of unknown kind in one row: tap to open or close the list. Whether it is open survives a rotation. */
@Composable
private fun UnknownGroupRow(title: String, isOpen: Boolean, onToggle: () -> Unit) {
    ListItem(
        modifier = Modifier.heightIn(min = MinTouchTarget).clickable(role = Role.Button, onClick = onToggle),
        headlineContent = { Text(title) },
        trailingContent = { Icon(if (isOpen) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null) },
    )
}

private val LazyListState.isAtTop: Boolean
    get() = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0

@Composable
private fun Message(@StringRes text: Int, modifier: Modifier) {
    Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(stringResource(text), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }
}

/** One device. A drone has the error container color, like the Wi-Fi drone row, and a tracker the tertiary one. */
@Composable
private fun BluetoothRow(row: BluetoothRowState) {
    ListItem(
        modifier = Modifier.heightIn(min = MinTouchTarget),
        colors = rowColors(row),
        headlineContent = { Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (row.isDrone || row.isTracker) FontWeight.Bold else null) },
        supportingContent = {
            Column {
                if (row.kindLine.isNotEmpty()) Text(row.kindLine)
                Text(row.address, style = MaterialTheme.typography.labelSmall)
                Text(row.signal, style = MaterialTheme.typography.labelSmall)
                if (row.note.isNotEmpty()) Text(row.note, style = MaterialTheme.typography.bodySmall)
            }
        },
    )
}

@Composable
private fun rowColors(row: BluetoothRowState): ListItemColors {
    val defaults = ListItemDefaults.colors()
    val droneContainer = MaterialTheme.colorScheme.errorContainer
    val trackerContainer = MaterialTheme.colorScheme.tertiaryContainer
    return remember(defaults, droneContainer, trackerContainer, row.isDrone, row.isTracker) {
        when {
            row.isDrone -> defaults.copy(containerColor = droneContainer)
            row.isTracker -> defaults.copy(containerColor = trackerContainer)
            else -> defaults
        }
    }
}
