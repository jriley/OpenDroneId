package org.opendroneid.android.ui.drone

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import org.opendroneid.android.R
import org.opendroneid.android.app.HeardAgo
import org.opendroneid.android.store.Drone
import org.opendroneid.android.ui.theme.MinTouchTarget

/** Everything a drone has broadcast, one card per message type. [drone] is null once the drone is gone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DroneDetailScreen(drone: Drone?, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val resources = LocalResources.current
    val now = rememberNowMillis().value
    val text = remember { DroneText() }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(drone?.primaryUasId ?: stringResource(R.string.unknown), maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(MinTouchTarget)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
            )
        },
    ) { padding ->
        if (drone == null) {
            Text(
                stringResource(R.string.detail_drone_gone),
                modifier = Modifier.padding(padding).padding(16.dp),
            )
        } else {
            val sections = detailSections(
                drone,
                text,
                DroneText.ReceiveClock(System.currentTimeMillis(), SystemClock.elapsedRealtimeNanos()),
            ) { millis -> HeardAgo.of(millis, now).text(resources) }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(sections, key = DetailSection::title) { SectionCard(it) }
            }
        }
    }
}

@Composable
private fun SectionCard(section: DetailSection) {
    val unknown = stringResource(R.string.unknown)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(section.title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                listOfNotNull(section.counter?.let { "#$it" }, section.receivedAt).forEach {
                    Text(it, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 8.dp))
                }
            }
            section.rows.forEach { row ->
                Row {
                    Text(
                        stringResource(row.label),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(LABEL_WEIGHT),
                    )
                    Text(
                        row.value ?: unknown,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = if (row.label == R.string.Auth_Data) FontFamily.Monospace else null,
                        color = if (row.isWarning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(VALUE_WEIGHT),
                    )
                }
            }
        }
    }
}

private const val LABEL_WEIGHT = 0.4f
private const val VALUE_WEIGHT = 0.6f
