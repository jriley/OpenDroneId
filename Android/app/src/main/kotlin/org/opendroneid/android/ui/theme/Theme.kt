package org.opendroneid.android.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Indigo = Color(0xFF3F51B5)
private val IndigoLight = Color(0xFFB8C4FF)
private val Pink = Color(0xFFFF4081)

private val LightColors = lightColorScheme(primary = Indigo, secondary = Pink)
private val DarkColors = darkColorScheme(primary = IndigoLight, secondary = Pink)

/** Material 3 with the phone's wallpaper colours on Android 12 and later, and the app's indigo before that. */
@Composable
fun OpenDroneIdTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> LocalContext.current.let { context ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = colors, content = content)
}
