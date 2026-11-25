package space.breixopd.atn.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val AtnColorScheme = darkColorScheme(
    primary = AtnRed,
    onPrimary = AtnCream,
    primaryContainer = AtnRedDark,
    onPrimaryContainer = AtnCream,
    secondary = AtnCream,
    onSecondary = AtnBlack,
    secondaryContainer = AtnSurfaceRaised,
    onSecondaryContainer = AtnCream,
    tertiary = AtnAmber,
    onTertiary = AtnBlack,
    background = AtnBlack,
    onBackground = AtnCream,
    surface = AtnNearBlack,
    onSurface = AtnCream,
    surfaceVariant = AtnSurface,
    onSurfaceVariant = AtnMuted,
    surfaceContainer = AtnSurface,
    surfaceContainerHigh = AtnSurfaceRaised,
    surfaceContainerHighest = AtnSurfaceRaised,
    outline = AtnMuted,
    outlineVariant = AtnSurfaceRaised,
    error = AtnRed,
    onError = AtnCream,
)

@Composable
fun AtnTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AtnColorScheme,
        typography = AtnTypography,
        content = content,
    )
}
