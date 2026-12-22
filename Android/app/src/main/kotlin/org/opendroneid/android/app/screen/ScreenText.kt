package org.opendroneid.android.app.screen

import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes

/** The app's strings, for building screen state away from the UI. */
interface ScreenText {
    fun get(@StringRes id: Int, vararg args: Any): String

    fun plural(@PluralsRes id: Int, count: Int, vararg args: Any): String
}

/**
 * Reads [resources] on each call, so the text follows a change of language. The application's
 * resources, unlike an activity's, are safe to read from any thread for the app's lifetime.
 */
class ResourcesScreenText(private val resources: Resources) : ScreenText {
    override fun get(@StringRes id: Int, vararg args: Any): String = resources.getString(id, *args)

    override fun plural(@PluralsRes id: Int, count: Int, vararg args: Any): String = resources.getQuantityString(id, count, *args)
}
