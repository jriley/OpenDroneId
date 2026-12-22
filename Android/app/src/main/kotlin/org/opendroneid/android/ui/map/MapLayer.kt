package org.opendroneid.android.ui.map

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Where the map tab shows, so one map screen can stay composed for the whole app instead of being
 * rebuilt each time its tab comes back. The tab's navigation entry is a [MapSlot], an empty
 * placeholder that slides like any screen; the [MapLayer] under the screens follows it.
 */
@Stable
class MapLayerState {
    /** The slots composed: one while the tab shows, sometimes two while it slides. */
    internal var slots by mutableIntStateOf(0)

    /** Where the slot sits on the screen, as it slides in and out. */
    internal var offset by mutableStateOf(Offset.Zero)

    internal val isShown: Boolean get() = slots > 0
}

/** The map tab's navigation entry: an empty placeholder that the [MapLayer] follows. */
@Composable
fun MapSlot(state: MapLayerState, modifier: Modifier = Modifier) {
    DisposableEffect(state) {
        state.slots++
        onDispose { state.slots-- }
    }
    Box(modifier.fillMaxSize().onPlaced { state.offset = it.positionInRoot() })
}

/**
 * Keeps [content] composed for the whole app, under the screens, and moves it with the [MapSlot].
 * While no slot shows it isn't drawn, and its lifecycle drops to created, so its flows stop
 * collecting and the map view pauses.
 */
@Composable
fun MapLayer(state: MapLayerState, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val lifecycleOwner = rememberShownLifecycleOwner(state.isShown)
    Box(
        modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) { if (state.isShown) placeable.place(0, 0) }
            }
            // Read when drawing, so following the slide moves the layer without recomposing or relaying it out.
            .graphicsLayer {
                translationX = state.offset.x
                translationY = state.offset.y
            },
    ) {
        CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner, content = content)
    }
}

/** The screen's lifecycle while [isShown], and at most created while not. */
@Composable
private fun rememberShownLifecycleOwner(isShown: Boolean): LifecycleOwner {
    val parent = LocalLifecycleOwner.current
    val owner = remember(parent) { ShownLifecycleOwner(parent) }
    SideEffect { owner.isShown = isShown }
    DisposableEffect(owner) {
        owner.follow()
        onDispose { owner.stopFollowing() }
    }
    return owner
}

private class ShownLifecycleOwner(private val parent: LifecycleOwner) : LifecycleOwner {
    private val registry = LifecycleRegistry(this)
    private val observer = LifecycleEventObserver { _, _ -> update() }

    var isShown = false
        set(value) {
            field = value
            update()
        }

    override val lifecycle: Lifecycle get() = registry

    fun follow() = parent.lifecycle.addObserver(observer)

    fun stopFollowing() = parent.lifecycle.removeObserver(observer)

    /** Never leaves destroyed, which the registry doesn't allow, and never goes back to initialized. */
    private fun update() {
        val parentState = parent.lifecycle.currentState
        val target = if (isShown) parentState else minOf(parentState, Lifecycle.State.CREATED)
        if (registry.currentState != Lifecycle.State.DESTROYED && target != Lifecycle.State.INITIALIZED) registry.currentState = target
    }
}
