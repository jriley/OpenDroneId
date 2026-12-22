package org.opendroneid.android.app.screen

/** Spells each string as its resource id and its arguments, so tests can tell which string was used. */
class FakeScreenText : ScreenText {
    override fun get(id: Int, vararg args: Any): String = listOf(id, *args).joinToString("|")

    override fun plural(id: Int, count: Int, vararg args: Any): String = listOf(id, count, *args).joinToString("|")
}
