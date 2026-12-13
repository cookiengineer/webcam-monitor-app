package engineer.cookie.webcammonitor.ui.theme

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

private val LightColors = lightColorScheme(
    primary = MonitorTeal,
    onPrimary = Color.White,
    primaryContainer = MonitorTealContainer,
    onPrimaryContainer = DeepTeal,
    surface = CoolSurface,
)

private val DarkColors = darkColorScheme(
    primary = MonitorTealDark,
    onPrimary = DeepTeal,
    primaryContainer = MonitorTealContainerDark,
    onPrimaryContainer = MonitorTealContainer,
    surface = CoolSurfaceDark,
)

@Composable
fun WebcamMonitorTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
