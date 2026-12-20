package dev.gavenda.yuuka.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.materialkolor.MaterialKolors
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.dynamiccolor.DynamicScheme
import com.materialkolor.ktx.DynamicScheme

private val LightColorScheme: ColorScheme by lazy { buildColorScheme(isDark = false) }
private val DarkColorScheme: ColorScheme by lazy { buildColorScheme(isDark = true) }

private fun buildColorScheme(isDark: Boolean): ColorScheme {
    val scheme: DynamicScheme = DynamicScheme(
        seedColor = SeedColor,
        isDark = isDark,
        secondary = SecondarySeed,
        tertiary = TertiarySeed,
        style = PaletteStyle.TonalSpot,
        specVersion = ColorSpec.SpecVersion.SPEC_2026,
    )
    val c = MaterialKolors(scheme)
    return ColorScheme(
        primary = c.primary(),
        onPrimary = c.onPrimary(),
        primaryContainer = c.primaryContainer(),
        onPrimaryContainer = c.onPrimaryContainer(),
        inversePrimary = c.inversePrimary(),
        secondary = c.secondary(),
        onSecondary = c.onSecondary(),
        secondaryContainer = c.secondaryContainer(),
        onSecondaryContainer = c.onSecondaryContainer(),
        tertiary = c.tertiary(),
        onTertiary = c.onTertiary(),
        tertiaryContainer = c.tertiaryContainer(),
        onTertiaryContainer = c.onTertiaryContainer(),
        background = c.background(),
        onBackground = c.onBackground(),
        surface = c.surface(),
        onSurface = c.onSurface(),
        surfaceVariant = c.surfaceVariant(),
        onSurfaceVariant = c.onSurfaceVariant(),
        surfaceTint = c.surfaceTint(),
        inverseSurface = c.inverseSurface(),
        inverseOnSurface = c.inverseOnSurface(),
        error = c.error(),
        onError = c.onError(),
        errorContainer = c.errorContainer(),
        onErrorContainer = c.onErrorContainer(),
        outline = c.outline(),
        outlineVariant = c.outlineVariant(),
        scrim = c.scrim(),
        surfaceBright = c.surfaceBright(),
        surfaceDim = c.surfaceDim(),
        surfaceContainer = c.surfaceContainer(),
        surfaceContainerHigh = c.surfaceContainerHigh(),
        surfaceContainerHighest = c.surfaceContainerHighest(),
        surfaceContainerLow = c.surfaceContainerLow(),
        surfaceContainerLowest = c.surfaceContainerLowest(),
        primaryFixed = c.primaryFixed(),
        primaryFixedDim = c.primaryFixedDim(),
        onPrimaryFixed = c.onPrimaryFixed(),
        onPrimaryFixedVariant = c.onPrimaryFixedVariant(),
        secondaryFixed = c.secondaryFixed(),
        secondaryFixedDim = c.secondaryFixedDim(),
        onSecondaryFixed = c.onSecondaryFixed(),
        onSecondaryFixedVariant = c.onSecondaryFixedVariant(),
        tertiaryFixed = c.tertiaryFixed(),
        tertiaryFixedDim = c.tertiaryFixedDim(),
        onTertiaryFixed = c.onTertiaryFixed(),
        onTertiaryFixedVariant = c.onTertiaryFixedVariant(),
    )
}

/** Brand theme built from Yuuka's fixed seed palette (never dynamic wallpaper colors). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun YuukaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialExpressiveTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        motionScheme = MotionScheme.expressive(),
        typography = Typography,
        content = content,
    )
}
