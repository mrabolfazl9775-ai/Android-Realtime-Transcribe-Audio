package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.data.model.AccentPalette
import com.example.data.model.ThemeMode
import com.example.data.model.UiLanguage

private val AppShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun SedaTunnelTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    accentPalette: AccentPalette = AccentPalette.CYAN,
    uiLanguage: UiLanguage = UiLanguage.FA,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> systemDark
    }

    val primary = Color(accentPalette.primaryHex)
    val secondary = Color(accentPalette.secondaryHex)

    val colorScheme = if (themeMode == ThemeMode.SYSTEM && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val context = LocalContext.current
        if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if (useDark) {
        darkColorScheme(
            primary = primary,
            onPrimary = Color(0xFF04101A),
            primaryContainer = primary.copy(alpha = 0.18f),
            onPrimaryContainer = primary,
            secondary = secondary,
            onSecondary = Color(0xFF041410),
            secondaryContainer = secondary.copy(alpha = 0.18f),
            onSecondaryContainer = secondary,
            background = StudioDarkBg,
            onBackground = StudioDarkOnBg,
            surface = StudioDarkSurface,
            onSurface = StudioDarkOnBg,
            surfaceVariant = StudioDarkSurfaceElevated,
            onSurfaceVariant = StudioDarkOnSurfaceMuted,
            surfaceContainerHigh = StudioDarkSurfaceHigh,
            surfaceContainer = StudioDarkSurfaceSolid,
            outline = StudioDarkOutline,
            outlineVariant = Color.White.copy(alpha = 0.10f),
            error = StatusErrorRose,
            onError = Color.White
        )
    } else {
        lightColorScheme(
            primary = primary,
            onPrimary = Color.White,
            primaryContainer = primary.copy(alpha = 0.15f),
            onPrimaryContainer = Color(0xFF082F49),
            secondary = secondary,
            onSecondary = Color.White,
            secondaryContainer = secondary.copy(alpha = 0.15f),
            onSecondaryContainer = Color(0xFF064E3B),
            background = StudioLightBg,
            onBackground = StudioLightOnBg,
            surface = StudioLightSurface,
            onSurface = StudioLightOnBg,
            surfaceVariant = StudioLightSurfaceElevated,
            onSurfaceVariant = StudioLightOnSurfaceMuted,
            surfaceContainerHigh = StudioLightSurfaceHigh,
            surfaceContainer = Color.White,
            outline = StudioLightOutline,
            outlineVariant = StudioLightOutline.copy(alpha = 0.75f),
            error = StatusErrorRose,
            onError = Color.White
        )
    }

    val layoutDirection = if (uiLanguage == UiLanguage.FA) LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = buildAppTypography(uiLanguage == UiLanguage.FA),
            shapes = AppShapes,
            content = content
        )
    }
}
