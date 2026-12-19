// /android/app/src/main/java/pt/radarflip/app/ui/theme/Theme.kt
package pt.radarflip.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val DarkColorScheme = darkColorScheme(
    primary = RfGreen,
    onPrimary = RfBackground,
    primaryContainer = RfGreenContainer,
    onPrimaryContainer = RfTextPrimary,
    secondary = RfBlue,
    onSecondary = RfBackground,
    secondaryContainer = RfBlueContainer,
    onSecondaryContainer = RfTextPrimary,
    tertiary = RfYellow,
    onTertiary = RfBackground,
    background = RfBackground,
    onBackground = RfTextPrimary,
    surface = RfSurface,
    onSurface = RfTextPrimary,
    surfaceVariant = RfSurfaceVariant,
    onSurfaceVariant = RfTextSecondary,
    outline = RfOutline,
    error = RfRed,
    onError = RfTextPrimary,
    errorContainer = RfRedContainer,
)

@Composable
fun RadarFlipTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        typography = RadarFlipTypography,
        content = content,
    )
}
