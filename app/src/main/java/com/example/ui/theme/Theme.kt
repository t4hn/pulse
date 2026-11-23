package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.model.ThemeMode

private val PulseDarkColorScheme = darkColorScheme(
    primary = PulseEmerald,
    onPrimary = PulseOnEmerald,
    primaryContainer = PulseEmeraldContainer,
    onPrimaryContainer = PulseOnEmeraldContainer,
    secondary = PulseSageSecondary,
    onSecondary = PulseOnEmerald,
    secondaryContainer = PulseSageContainer,
    onSecondaryContainer = PulseTextUnreadDark,
    tertiary = PulseBookmarkAmber,
    onTertiary = Color(0xFF1D1504),
    background = PulseDarkBackground,
    onBackground = PulseTextUnreadDark,
    surface = PulseDarkSurface,
    onSurface = PulseTextUnreadDark,
    surfaceVariant = PulseDarkSurfaceVariant,
    onSurfaceVariant = PulseTextReadDark,
    surfaceContainerLow = PulseDarkSurface,
    surfaceContainer = PulseDarkSurfaceVariant,
    surfaceContainerHigh = PulseDarkSurfaceElevated,
    outline = PulseDarkOutline,
    outlineVariant = PulseDarkOutlineSubtle,
    error = PulseErrorDark,
    onError = Color(0xFF28060B),
    errorContainer = PulseErrorContainerDark,
    onErrorContainer = Color(0xFFFFDAD6)
)

private val PulseLightColorScheme = lightColorScheme(
    primary = PulseEmeraldLight,
    onPrimary = Color.White,
    primaryContainer = PulseEmeraldLightContainer,
    onPrimaryContainer = PulseOnEmeraldLightContainer,
    secondary = Color(0xFF476455),
    onSecondary = Color.White,
    secondaryContainer = PulseLightSurfaceVariant,
    onSecondaryContainer = PulseTextUnreadLight,
    tertiary = Color(0xFF9C7216),
    onTertiary = Color.White,
    background = PulseLightBackground,
    onBackground = PulseTextUnreadLight,
    surface = PulseLightSurface,
    onSurface = PulseTextUnreadLight,
    surfaceVariant = PulseLightSurfaceVariant,
    onSurfaceVariant = PulseTextReadLight,
    surfaceContainerLow = PulseLightSurface,
    surfaceContainer = PulseLightSurfaceVariant,
    surfaceContainerHigh = Color(0xFFE1E5E2),
    outline = PulseLightOutline,
    outlineVariant = PulseLightOutlineSubtle,
    error = PulseErrorLight,
    onError = Color.White,
    errorContainer = PulseErrorContainerLight,
    onErrorContainer = Color(0xFF410E0B)
)

private val PulseShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(10.dp),
    extraLarge = RoundedCornerShape(12.dp)
)

@Composable
fun PulseTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (useDark) PulseDarkColorScheme else PulseLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = PulseTypography,
        shapes = PulseShapes,
        content = content
    )
}
