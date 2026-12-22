package org.opendroneid.android.ui.drone

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.opendroneid.android.R
import org.opendroneid.android.ui.theme.MinTouchTarget

/**
 * The drones heard, one row each. Tapping a row selects its drone on the map; the info button
 * opens its details.
 */
@Composable
fun DroneList(
    rows: List<DroneRowState>,
    onSelect: (Long) -> Unit,
    onOpenDetails: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier) {
        items(rows, key = DroneRowState::id) { row -> DroneRow(row, onSelect, onOpenDetails) }
    }
}

/**
 * One drone. Each slot captures only what it shows, and the text that changes with every update
 * is read through state, so a new summary or signal line recomposes those lines alone, not the
 * whole [ListItem].
 */
@Composable
private fun DroneRow(row: DroneRowState, onSelect: (Long) -> Unit, onOpenDetails: (Long) -> Unit) {
    val id = row.id
    val hasId = row.hasId
    val ids by rememberUpdatedState(row.ids)
    val summary by rememberUpdatedState(row.summary)
    val signal by rememberUpdatedState(row.signal)
    ListItem(
        modifier = Modifier.clickable { onSelect(id) },
        colors = rowColors(row.isSelected),
        leadingContent = {
            // Faded until a Basic ID arrives, as the green tint used to mark.
            Image(
                painterResource(R.mipmap.ic_plane_icon),
                contentDescription = stringResource(R.string.drone_icon_content_description),
                alpha = if (hasId) 1f else NO_ID_ALPHA,
                modifier = Modifier.size(ICON_SIZE),
            )
        },
        headlineContent = {
            Column {
                ids.forEach { line ->
                    Text(line.text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = if (line.isLong) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge)
                }
            }
        },
        supportingContent = {
            Column {
                Text(summary)
                Text(signal, style = MaterialTheme.typography.labelSmall)
            }
        },
        trailingContent = {
            FilledTonalIconButton(onClick = { onOpenDetails(id) }, modifier = Modifier.size(MinTouchTarget)) {
                Icon(Icons.Outlined.Info, contentDescription = stringResource(R.string.info))
            }
        },
    )
}

/** The same colors object each time, so a row whose selection hasn't changed doesn't recompose its [ListItem]. */
@Composable
private fun rowColors(isSelected: Boolean): ListItemColors {
    val defaults = ListItemDefaults.colors()
    val selectedContainer = MaterialTheme.colorScheme.secondaryContainer
    return remember(defaults, selectedContainer, isSelected) { if (isSelected) defaults.copy(containerColor = selectedContainer) else defaults }
}

private const val NO_ID_ALPHA = 0.4f
private val ICON_SIZE = 32.dp
