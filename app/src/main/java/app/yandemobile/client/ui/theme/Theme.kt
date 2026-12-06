package app.yandemobile.client.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import app.yandemobile.client.core.data.ThemeMode

private val LightColors = lightColorScheme(
    primary = Brand,
    onPrimary = Color.White,
    primaryContainer = BrandSurface,
    onPrimaryContainer = Ink,
    secondary = BrandMuted,
    onSecondary = Color.White,
    background = Surface,
    onBackground = Ink,
    surface = Surface,
    onSurface = Ink,
    surfaceVariant = Color(0xFFF5F5F5),
    onSurfaceVariant = InkMuted,
    outline = InkFaint,
    outlineVariant = InkFaint,
    error = Color(0xFFD32F2F),
    onError = Color.White,
)

private val DarkColors = darkColorScheme(
    primary = BrandDark,
    onPrimary = Color.Black,
    primaryContainer = BrandSurfaceDark,
    onPrimaryContainer = InkDark,
    secondary = BrandMuted,
    onSecondary = Color.Black,
    background = SurfaceDark,
    onBackground = InkDark,
    surface = SurfaceDarkElevated,
    onSurface = InkDark,
    surfaceVariant = SurfaceDarkElevated,
    onSurfaceVariant = InkMutedDark,
    outline = InkFaintDark,
    outlineVariant = InkFaintDark,
    error = Color(0xFFEF5350),
    onError = Color.Black,
)

private val AmoledColors = DarkColors.copy(
    background = SurfaceAmoled,
    surface = SurfaceAmoled,
    surfaceVariant = SurfaceAmoledElevated,
)

/**
 * App theme.
 *
 * [themeMode] overrides the system setting. [dynamicColor] is only honoured on Android 12+
 * and defaults to off: the brand accent is part of the identity, and wallpaper-derived
 * palettes would repaint every selected tab and filter row in an unrelated colour.
 */
@Composable
fun YandeTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
    }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        themeMode == ThemeMode.AMOLED -> AmoledColors
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
    ) {
        // The theme paints the window background, and it is not decoration.
        //
        // Without a Surface here the window's own background shows through - which is the
        // platform default, plain white, in both themes. That only became visible when the
        // screens started drawing their top bars *over* the grid instead of above it: the
        // strip the header vacated, and the margin a shifted list leaves behind, are not
        // covered by any tile, so the raw window colour appeared as white bands above and
        // between content. Painting it here fixes every screen at once, in the right colour
        // for the current theme, instead of each screen patching its own corners.
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            content()
        }
    }
}
