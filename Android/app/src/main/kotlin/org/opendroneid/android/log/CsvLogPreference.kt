package org.opendroneid.android.log

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** Whether the user wants the CSV log written. On by default, as it always was. */
interface CsvLogPreference {
    var isEnabled: Boolean
}

/** Kept in the file and key the Java `DebugActivity` used, so an existing choice carries over. */
class SharedCsvLogPreference(private val preferences: SharedPreferences) : CsvLogPreference {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))

    override var isEnabled: Boolean
        get() = preferences.getBoolean(KEY, true)
        set(value) = preferences.edit { putBoolean(KEY, value) }

    private companion object {
        const val FILE = "DebugActivity"
        const val KEY = "EnableLog"
    }
}
