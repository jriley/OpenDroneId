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
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
        items(rows, key = DroneRowState::id) { row ->
            DroneRow(row, { onSelect(row.id) }, { onOpenDetails(row.id) })
        }
    }
}

@Composable
private fun DroneRow(row: DroneRowState, onClick: () -> Unit, onOpenDetails: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        colors = if (row.isSelected) ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer) else ListItemDefaults.colors(),
        leadingContent = {
            // Faded until a Basic ID arrives, as the green tint used to mark.
            Image(
                painterResource(R.mipmap.ic_plane_icon),
                contentDescription = stringResource(R.string.drone_icon_content_description),
                alpha = if (row.hasId) 1f else NO_ID_ALPHA,
                modifier = Modifier.size(ICON_SIZE),
            )
        },
        headlineContent = {
            Column {
                row.ids.forEach { id ->
                    Text(id.text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = if (id.isLong) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge)
                }
            }
        },
        supportingContent = {
            Column {
                Text(row.summary)
                Text(row.signal, style = MaterialTheme.typography.labelSmall)
            }
        },
        trailingContent = {
            FilledTonalIconButton(onClick = onOpenDetails, modifier = Modifier.size(MinTouchTarget)) {
                Icon(Icons.Outlined.Info, contentDescription = stringResource(R.string.info))
            }
        },
    )
}

private const val NO_ID_ALPHA = 0.4f
private val ICON_SIZE = 32.dp
