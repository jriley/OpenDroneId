package org.opendroneid.android.ui.drone

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.opendroneid.android.R
import org.opendroneid.android.app.HeardAgo
import org.opendroneid.android.protocol.HeightType
import org.opendroneid.android.store.Drone

/**
 * The drones heard, one row each. Tapping a row selects its drone on the map; the info button
 * opens its details.
 */
@Composable
fun DroneList(
    drones: List<Drone>,
    selectedId: Long?,
    onSelect: (Long) -> Unit,
    onOpenDetails: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val now = rememberNowMillis()
    val text = remember { DroneText() }
    LazyColumn(modifier) {
        items(drones, key = Drone::id) { drone ->
            DroneRow(drone, drone.id == selectedId, now.value, text, { onSelect(drone.id) }, { onOpenDetails(drone.id) })
        }
    }
}

@Composable
private fun DroneRow(
    drone: Drone,
    isSelected: Boolean,
    nowMillis: Long,
    text: DroneText,
    onClick: () -> Unit,
    onOpenDetails: () -> Unit,
) {
    val unknown = stringResource(R.string.unknown)
    val resources = LocalResources.current
    val location = drone.location?.message
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        colors = if (isSelected) ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer) else ListItemDefaults.colors(),
        leadingContent = {
            // Faded until a Basic ID arrives, as the green tint used to mark.
            Image(
                painterResource(R.mipmap.ic_plane_icon),
                contentDescription = stringResource(R.string.drone_icon_content_description),
                alpha = if (drone.primaryUasId == null) NO_ID_ALPHA else 1f,
                modifier = Modifier.size(ICON_SIZE),
            )
        },
        headlineContent = {
            Column {
                drone.uasIds.ifEmpty { listOf(unknown) }.forEach { id ->
                    Text(id, maxLines = 1, overflow = TextOverflow.Ellipsis, style = if (id.length > LONG_ID) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge)
                }
            }
        },
        supportingContent = {
            Text(
                stringResource(
                    R.string.drone_summary,
                    text.roundMetres(location?.heightM) ?: unknown,
                    stringResource(if (location?.heightType == HeightType.ABOVE_GROUND) R.string.height_over_ground else R.string.height_over_takeoff),
                    text.roundSpeed(location?.speedHorizontalMps) ?: unknown,
                    text.distance(drone.distanceM) ?: unknown,
                ),
            )
        },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End) {
                val heardAgo = HeardAgo.of(drone.lastSeenMillis, nowMillis).text(resources)
                Text(
                    text.rssi(drone.rssi, drone.lastTransport)?.let { stringResource(R.string.last_heard, it, heardAgo) } ?: heardAgo,
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.End,
                )
                IconButton(onClick = onOpenDetails) {
                    Icon(Icons.Outlined.Info, contentDescription = stringResource(R.string.info))
                }
            }
        },
    )
}

/** The wall clock, ticking once a second, so "heard 3 s ago" stays current. */
@Composable
internal fun rememberNowMillis(): State<Long> = produceState(System.currentTimeMillis()) {
    while (true) {
        value = System.currentTimeMillis()
        delay(TICK_MILLIS)
    }
}

private const val LONG_ID = 20
private const val NO_ID_ALPHA = 0.4f
private val ICON_SIZE = 32.dp
private const val TICK_MILLIS = 1_000L
