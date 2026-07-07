package moe.shizuku.manager.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.dynamicColorScheme
import moe.shizuku.manager.ShizukuSettings


@Composable
fun WearAppTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val isBlack = ShizukuSettings.isBlackNightTheme
    val useSystemColor = ShizukuSettings.isUsingSystemColor

    var colorScheme = if (useSystemColor) {
        dynamicColorScheme(context) ?: wearColorScheme
    } else {
        wearColorScheme
    }

    if (isBlack) {
        colorScheme = colorScheme.toBlack()
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = androidx.wear.compose.material3.Typography(),
        // For shapes, we generally recommend using the default Material Wear shapes which are
        // optimized for round and non-round devices.
        content = content
    )
}

internal fun ColorScheme.toBlack(): ColorScheme = this.copy(
    background = Color.Black,
    surfaceContainerLow = Color.Black,
    surfaceContainer = Color.Black,
    surfaceContainerHigh = Color(0xFF111111)
)


