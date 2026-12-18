package org.opendroneid.android.logging

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.pattern.ClassicConverter
import ch.qos.logback.classic.spi.ILoggingEvent

/**
 * The `%tag` conversion word: a level prefix and the short logger name, such as
 * `@@ DroneStore` or `@@@@ BluetoothRemoteIdScanner`. Filtering logcat on `@@` shows the app's
 * debug, info, warning and error lines and nothing else; `@@@` shows only warnings and errors.
 */
class FilterableTagConverter : ClassicConverter() {

    override fun convert(event: ILoggingEvent): String =
        "${event.level.eyeballs()} ${event.loggerName.substringAfterLast('.')}"

    private fun Level.eyeballs(): String = when (this) {
        Level.ERROR -> "@@@@"
        Level.WARN -> "@@@"
        Level.INFO, Level.DEBUG -> "@@"
        else -> "@"
    }

    internal companion object {
        const val CONVERSION_WORD = "tag"
    }
}
