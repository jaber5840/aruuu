package com.example.ui.theme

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

private val DarkColorScheme = darkColorScheme(
    primary = SkyGlowPrimary,
    onPrimary = PearlWhite,
    primaryContainer = ObsidianElevated,
    onPrimaryContainer = SkyGlowLight,
    secondary = RoseSilk,
    onSecondary = ObsidianDeep,
    secondaryContainer = ObsidianSurfaceVariant,
    onSecondaryContainer = PearlWhite,
    tertiary = AuroraTeal,
    onTertiary = ObsidianDeep,
    background = ObsidianDeep,
    onBackground = PearlWhite,
    surface = ObsidianSurface,
    onSurface = PearlWhite,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = SilverMuted,
    outline = HairlineBorder,
    error = CrimsonSoft,
    onError = ObsidianDeep
)

private val LightColorScheme = lightColorScheme(
    primary = SkyGlowDeep,
    onPrimary = Color.White,
    secondary = RoseSilk,
    onSecondary = WarmSlate,
    tertiary = AuroraViolet,
    background = IvoryLight,
    onBackground = WarmSlate,
    surface = Color.White,
    onSurface = WarmSlate
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
