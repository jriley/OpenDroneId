package org.opendroneid.android.ui.scanindicator

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow

private val BarHeight = 3.dp

/** The strip's height whether or not it is scanning, so the layout never jumps; screens pad for it. */
val ScanIndicatorStripHeight = 18.dp

/**
 * A strip of fixed height, [ScanIndicatorStripHeight], painted in [containerColor]. While the
 * phone's own radios scan it holds a thin indeterminate bar with a small label above it. It
 * collects [indicator] itself, so a toggle recomposes only this and not the screens. Not
 * focusable or clickable; a screen reader reads [ScanIndicatorState.description].
 */
@Composable
fun ScanIndicator(indicator: StateFlow<ScanIndicatorState>, containerColor: Color, modifier: Modifier = Modifier) {
    val state by indicator.collectAsStateWithLifecycle()
    Column(modifier.fillMaxWidth().height(ScanIndicatorStripHeight).background(containerColor), verticalArrangement = Arrangement.Bottom) {
        if (state.isVisible) {
            Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = state.description }) {
                Text(
                    text = state.label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 13.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.End).padding(end = 8.dp),
                )
                LinearProgressIndicator(Modifier.fillMaxWidth().height(BarHeight))
            }
        }
    }
}
