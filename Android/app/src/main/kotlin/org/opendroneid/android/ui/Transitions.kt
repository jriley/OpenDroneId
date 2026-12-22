package org.opendroneid.android.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.IntOffset
import androidx.navigation3.scene.Scene

/**
 * How every screen moves when the back stack changes.
 *
 * - Going deeper: the new screen slides in from the end edge (the right, in a left-to-right
 *   language) over the one it covers, and slides back out to that edge on Back, whether from the
 *   system button, the back gesture or an up arrow.
 * - Switching bottom-navigation tabs: the slide follows the tabs' order in the bar, not the
 *   stack. A tab further along slides in from the end edge, one further back from the start edge.
 *
 * The covered screen shifts a third of the way, so the two read as one sideways move.
 */
object ScreenTransitions {
    private const val DURATION_MILLIS = 350
    private const val COVERED_SHIFT_FRACTION = 3
    private const val TAB_INDEX = "org.opendroneid.android.ui.TabIndex"

    private val motion = tween<IntOffset>(DURATION_MILLIS, easing = FastOutSlowInEasing)

    /** Entry metadata marking a destination as the bottom-navigation tab at [index], counted from the start. */
    fun tab(index: Int): Map<String, Any> = mapOf(TAB_INDEX to index)

    fun <T : Any> push(): AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform = {
        if (isTabSwitch(towardsEnd = false)) backward() else forward()
    }

    fun <T : Any> pop(): AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform = {
        if (isTabSwitch(towardsEnd = true)) forward() else backward()
    }

    /** The back gesture drives [pop]'s slide with the finger, from whichever edge it starts. */
    fun <T : Any> predictivePop(): AnimatedContentTransitionScope<Scene<T>>.(Int) -> ContentTransform = { _ ->
        pop<T>()()
    }

    private fun AnimatedContentTransitionScope<*>.forward(): ContentTransform =
        slideIntoContainer(SlideDirection.Start, motion) togetherWith
            slideOutOfContainer(SlideDirection.Start, motion) { it / COVERED_SHIFT_FRACTION }

    private fun AnimatedContentTransitionScope<*>.backward(): ContentTransform =
        slideIntoContainer(SlideDirection.End, motion) { it / COVERED_SHIFT_FRACTION } togetherWith
            slideOutOfContainer(SlideDirection.End, motion)

    /** True when both screens are tabs, and the new one sits towards the end of the bar if [towardsEnd], else towards the start. */
    private fun <T : Any> AnimatedContentTransitionScope<Scene<T>>.isTabSwitch(towardsEnd: Boolean): Boolean {
        val from = initialState.metadata[TAB_INDEX] as? Int
        val to = targetState.metadata[TAB_INDEX] as? Int
        return from != null && to != null && (to > from) == towardsEnd && to != from
    }
}
