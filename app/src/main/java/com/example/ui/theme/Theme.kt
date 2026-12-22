package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val MerlotDarkColorScheme = darkColorScheme(
    primary = MerlotWinePrimary,
    onPrimary = MerlotOnPrimary,
    primaryContainer = MerlotPrimaryContainer,
    onPrimaryContainer = MerlotOnPrimaryContainer,
    secondary = MerlotCopperSecondary,
    onSecondary = MerlotOnSecondary,
    secondaryContainer = MerlotSecondaryContainer,
    onSecondaryContainer = MerlotOnSecondaryContainer,
    tertiary = MerlotAmberTertiary,
    onTertiary = MerlotOnTertiary,
    tertiaryContainer = MerlotTertiaryContainer,
    onTertiaryContainer = MerlotOnTertiaryContainer,
    background = MerlotObsidian,
    onBackground = MerlotTextPrimary,
    surface = MerlotObsidian,
    onSurface = MerlotTextPrimary,
    surfaceVariant = MerlotSurfaceHigh,
    onSurfaceVariant = MerlotTextSecondary,
    surfaceContainerLowest = MerlotSurfaceLowest,
    surfaceContainerLow = MerlotSurfaceLow,
    surfaceContainer = MerlotSurface,
    surfaceContainerHigh = MerlotSurfaceHigh,
    surfaceContainerHighest = MerlotSurfaceHighest,
    outline = MerlotOutline,
    outlineVariant = MerlotOutlineSubtle,
    error = MerlotError,
    onError = MerlotOnError,
    errorContainer = MerlotErrorContainer,
    onErrorContainer = MerlotOnErrorContainer
)

private val MerlotLightColorScheme = lightColorScheme(
    primary = MerlotLightPrimary,
    onPrimary = MerlotLightBg,
    background = MerlotLightBg,
    onBackground = MerlotLightText,
    surface = MerlotLightSurface,
    onSurface = MerlotLightText
)

val MerlotShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun MerlotTheme(
    darkTheme: Boolean = true,
    useDynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && darkTheme -> {
            dynamicDarkColorScheme(LocalContext.current)
        }
        darkTheme -> MerlotDarkColorScheme
        else -> MerlotLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = MerlotTypography,
        shapes = MerlotShapes,
        content = content
    )
}
