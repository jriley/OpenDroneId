package org.opendroneid.android.app

import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** Flow collection for the Java screens, until step 4 moves them to Compose. */
object LifecycleFlows {

    /** Hands each value of [flow] to [consumer] on the main thread while [owner] is at least started. */
    @JvmStatic
    fun <T> collectWhileStarted(owner: LifecycleOwner, flow: Flow<T>, consumer: Consumer<T>) {
        owner.lifecycleScope.launch {
            owner.repeatOnLifecycle(Lifecycle.State.STARTED) { flow.collect { consumer.accept(it) } }
        }
    }
}
