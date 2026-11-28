package com.audioread.app.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.audioread.app.data.prefs.AccentSwatch
import com.audioread.app.data.prefs.AppSkin
import com.audioread.app.data.prefs.AppThemeMode

private fun buildDarkScheme(
    bg: Color,
    surface: Color,
    surfaceContainerLow: Color,
    surfaceContainer: Color,
    surfaceContainerHigh: Color,
    surfaceVariant: Color,
    onSurface: Color,
    onSurfaceVariant: Color,
    outline: Color,
    outlineVariant: Color,
    primary: Color,
    onPrimary: Color,
    primaryContainer: Color,
    onPrimaryContainer: Color,
    secondary: Color,
    onSecondary: Color,
    secondaryContainer: Color,
    onSecondaryContainer: Color,
    tertiary: Color
): ColorScheme = darkColorScheme(
    primary = primary,
    onPrimary = onPrimary,
    primaryContainer = primaryContainer,
    onPrimaryContainer = onPrimaryContainer,
    secondary = secondary,
    onSecondary = onSecondary,
    secondaryContainer = secondaryContainer,
    onSecondaryContainer = onSecondaryContainer,
    tertiary = tertiary,
    background = bg,
    onBackground = onSurface,
    surface = surface,
    onSurface = onSurface,
    surfaceVariant = surfaceVariant,
    onSurfaceVariant = onSurfaceVariant,
    surfaceContainerLowest = bg,
    surfaceContainerLow = surfaceContainerLow,
    surfaceContainer = surfaceContainer,
    surfaceContainerHigh = surfaceContainerHigh,
    surfaceContainerHighest = lerp(surfaceContainerHigh, onSurface, 0.05f),
    outline = outline,
    outlineVariant = outlineVariant
)

private fun buildLightScheme(
    bg: Color,
    surface: Color,
    surfaceContainerLow: Color,
    surfaceContainer: Color,
    surfaceContainerHigh: Color,
    surfaceVariant: Color,
    onSurface: Color,
    onSurfaceVariant: Color,
    outline: Color,
    outlineVariant: Color,
    primary: Color,
    onPrimary: Color,
    primaryContainer: Color,
    onPrimaryContainer: Color,
    secondary: Color,
    onSecondary: Color,
    secondaryContainer: Color,
    onSecondaryContainer: Color,
    tertiary: Color
): ColorScheme = lightColorScheme(
    primary = primary,
    onPrimary = onPrimary,
    primaryContainer = primaryContainer,
    onPrimaryContainer = onPrimaryContainer,
    secondary = secondary,
    onSecondary = onSecondary,
    secondaryContainer = secondaryContainer,
    onSecondaryContainer = onSecondaryContainer,
    tertiary = tertiary,
    background = bg,
    onBackground = onSurface,
    surface = surface,
    onSurface = onSurface,
    surfaceVariant = surfaceVariant,
    onSurfaceVariant = onSurfaceVariant,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = surfaceContainerLow,
    surfaceContainer = surfaceContainer,
    surfaceContainerHigh = surfaceContainerHigh,
    surfaceContainerHighest = lerp(surfaceContainerHigh, onSurface, 0.04f),
    outline = outline,
    outlineVariant = outlineVariant
)

private val ObsidianOledDark = buildDarkScheme(
    bg = Color(0xFF000000),
    surface = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0A0C10),
    surfaceContainer = Color(0xFF11131A),
    surfaceContainerHigh = Color(0xFF191D26),
    surfaceVariant = Color(0xFF1F232E),
    onSurface = Color(0xFFF0EDE7),
    onSurfaceVariant = Color(0xFFA7ABB8),
    outline = Color(0xFF474D5C),
    outlineVariant = Color(0xFF232733),
    primary = Color(0xFFF0A68B),
    onPrimary = Color(0xFF2C1007),
    primaryContainer = Color(0xFF5D2716),
    onPrimaryContainer = Color(0xFFFFDBD0),
    secondary = Color(0xFF8CD2D8),
    onSecondary = Color(0xFF00363A),
    secondaryContainer = Color(0xFF13444A),
    onSecondaryContainer = Color(0xFFC2ECEF),
    tertiary = Color(0xFFE6C28F)
)

private val ObsidianOledLight = buildLightScheme(
    bg = Color(0xFFFAF8F5),
    surface = Color(0xFFFAF8F5),
    surfaceContainerLow = Color(0xFFF4F1EC),
    surfaceContainer = Color(0xFFEDE8E1),
    surfaceContainerHigh = Color(0xFFE5DFD5),
    surfaceVariant = Color(0xFFE8E1D6),
    onSurface = Color(0xFF17181C),
    onSurfaceVariant = Color(0xFF525663),
    outline = Color(0xFF848896),
    outlineVariant = Color(0xFFD6D0C5),
    primary = Color(0xFFB34D2A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDBD0),
    onPrimaryContainer = Color(0xFF3B1205),
    secondary = Color(0xFF1F4E52),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFC2E8EB),
    onSecondaryContainer = Color(0xFF052427),
    tertiary = Color(0xFF7B5B2E)
)

private val ClothboundEspressoDark = buildDarkScheme(
    bg = Color(0xFF161210),
    surface = Color(0xFF161210),
    surfaceContainerLow = Color(0xFF1E1815),
    surfaceContainer = Color(0xFF251E1A),
    surfaceContainerHigh = Color(0xFF302722),
    surfaceVariant = Color(0xFF372D27),
    onSurface = Color(0xFFF1E8DF),
    onSurfaceVariant = Color(0xFFC7B8AB),
    outline = Color(0xFF6B5C51),
    outlineVariant = Color(0xFF3D3129),
    primary = Color(0xFFF2B29A),
    onPrimary = Color(0xFF3D1609),
    primaryContainer = Color(0xFF70301B),
    onPrimaryContainer = Color(0xFFFFDBD0),
    secondary = Color(0xFFD9BC95),
    onSecondary = Color(0xFF362712),
    secondaryContainer = Color(0xFF543F22),
    onSecondaryContainer = Color(0xFFF9E5C9),
    tertiary = Color(0xFF9FB89C)
)

private val ClothboundEspressoLight = buildLightScheme(
    bg = Color(0xFFFAF4EC),
    surface = Color(0xFFFAF4EC),
    surfaceContainerLow = Color(0xFFF4ECE1),
    surfaceContainer = Color(0xFFEDE2D4),
    surfaceContainerHigh = Color(0xFFE5D8C7),
    surfaceVariant = Color(0xFFE6D9C9),
    onSurface = Color(0xFF241A14),
    onSurfaceVariant = Color(0xFF5E4E43),
    outline = Color(0xFF8C7A6D),
    outlineVariant = Color(0xFFD8C9B7),
    primary = Color(0xFF8A422B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDBD0),
    onPrimaryContainer = Color(0xFF351106),
    secondary = Color(0xFF665136),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF0DCC0),
    onSecondaryContainer = Color(0xFF231807),
    tertiary = Color(0xFF476146)
)

private val MidnightInkDark = buildDarkScheme(
    bg = Color(0xFF0D1118),
    surface = Color(0xFF0D1118),
    surfaceContainerLow = Color(0xFF131822),
    surfaceContainer = Color(0xFF19202D),
    surfaceContainerHigh = Color(0xFF212A3B),
    surfaceVariant = Color(0xFF252F42),
    onSurface = Color(0xFFE8ECF4),
    onSurfaceVariant = Color(0xFFA7B2C6),
    outline = Color(0xFF525E76),
    outlineVariant = Color(0xFF2A3447),
    primary = Color(0xFFE4BE74),
    onPrimary = Color(0xFF312203),
    primaryContainer = Color(0xFF5B420E),
    onPrimaryContainer = Color(0xFFFFE6B8),
    secondary = Color(0xFF93B7EC),
    onSecondary = Color(0xFF0A264D),
    secondaryContainer = Color(0xFF214275),
    onSecondaryContainer = Color(0xFFD6E4FF),
    tertiary = Color(0xFF8CD2C7)
)

private val MidnightInkLight = buildLightScheme(
    bg = Color(0xFFF6F8FC),
    surface = Color(0xFFF6F8FC),
    surfaceContainerLow = Color(0xFFEEF2F8),
    surfaceContainer = Color(0xFFE5EAF3),
    surfaceContainerHigh = Color(0xFFDCE3EF),
    surfaceVariant = Color(0xFFE0E6F1),
    onSurface = Color(0xFF141B29),
    onSurfaceVariant = Color(0xFF4B556B),
    outline = Color(0xFF77829B),
    outlineVariant = Color(0xFFCBD4E4),
    primary = Color(0xFF274D8D),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD8E3FF),
    onPrimaryContainer = Color(0xFF09224D),
    secondary = Color(0xFF835B1A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFDE3B4),
    onSecondaryContainer = Color(0xFF2B1B02),
    tertiary = Color(0xFF21625A)
)

private val ForestFolioDark = buildDarkScheme(
    bg = Color(0xFF0D1411),
    surface = Color(0xFF0D1411),
    surfaceContainerLow = Color(0xFF121C18),
    surfaceContainer = Color(0xFF18241F),
    surfaceContainerHigh = Color(0xFF202F29),
    surfaceVariant = Color(0xFF24342E),
    onSurface = Color(0xFFE6EFEA),
    onSurfaceVariant = Color(0xFFA2B8AD),
    outline = Color(0xFF4D655A),
    outlineVariant = Color(0xFF293B33),
    primary = Color(0xFF8ED3B2),
    onPrimary = Color(0xFF063320),
    primaryContainer = Color(0xFF185339),
    onPrimaryContainer = Color(0xFFC2F5DC),
    secondary = Color(0xFFE0B48A),
    onSecondary = Color(0xFF39210B),
    secondaryContainer = Color(0xFF5A3718),
    onSecondaryContainer = Color(0xFFFFDFC2),
    tertiary = Color(0xFF9AC5D8)
)

private val ForestFolioLight = buildLightScheme(
    bg = Color(0xFFF3F8F5),
    surface = Color(0xFFF3F8F5),
    surfaceContainerLow = Color(0xFFEBF2EE),
    surfaceContainer = Color(0xFFE2ECE6),
    surfaceContainerHigh = Color(0xFFD9E5DE),
    surfaceVariant = Color(0xFFDCE7E0),
    onSurface = Color(0xFF122019),
    onSurfaceVariant = Color(0xFF42594E),
    outline = Color(0xFF70887C),
    outlineVariant = Color(0xFFC5D5CB),
    primary = Color(0xFF1E6143),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC2F0D8),
    onPrimaryContainer = Color(0xFF062919),
    secondary = Color(0xFF7D4F28),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFDEC2),
    onSecondaryContainer = Color(0xFF2E1805),
    tertiary = Color(0xFF295E72)
)

private val NordicSlateDark = buildDarkScheme(
    bg = Color(0xFF1B1F27),
    surface = Color(0xFF1B1F27),
    surfaceContainerLow = Color(0xFF222731),
    surfaceContainer = Color(0xFF282E3A),
    surfaceContainerHigh = Color(0xFF313847),
    surfaceVariant = Color(0xFF353D4D),
    onSurface = Color(0xFFECEFF4),
    onSurfaceVariant = Color(0xFFB4BDCF),
    outline = Color(0xFF5F697D),
    outlineVariant = Color(0xFF384050),
    primary = Color(0xFF88C0D0),
    onPrimary = Color(0xFF082D37),
    primaryContainer = Color(0xFF1C4C5B),
    onPrimaryContainer = Color(0xFFC9EEF8),
    secondary = Color(0xFF8CAAD3),
    onSecondary = Color(0xFF0F2647),
    secondaryContainer = Color(0xFF26446E),
    onSecondaryContainer = Color(0xFFD4E5FF),
    tertiary = Color(0xFFA3BE8C)
)

private val NordicSlateLight = buildLightScheme(
    bg = Color(0xFFF5F7FB),
    surface = Color(0xFFF5F7FB),
    surfaceContainerLow = Color(0xFFECEFF6),
    surfaceContainer = Color(0xFFE3E8F1),
    surfaceContainerHigh = Color(0xFFD9DFEB),
    surfaceVariant = Color(0xFFDCE2EE),
    onSurface = Color(0xFF1B212D),
    onSurfaceVariant = Color(0xFF4F596C),
    outline = Color(0xFF7C879C),
    outlineVariant = Color(0xFFC9D1E1),
    primary = Color(0xFF2E5C88),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD1E5F8),
    onPrimaryContainer = Color(0xFF0B2742),
    secondary = Color(0xFF3B6678),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCDE9F5),
    onSecondaryContainer = Color(0xFF0D2833),
    tertiary = Color(0xFF4C6B43)
)

private val TerracottaClayDark = buildDarkScheme(
    bg = Color(0xFF1A1311),
    surface = Color(0xFF1A1311),
    surfaceContainerLow = Color(0xFF221916),
    surfaceContainer = Color(0xFF291F1C),
    surfaceContainerHigh = Color(0xFF352824),
    surfaceVariant = Color(0xFF3B2C28),
    onSurface = Color(0xFFF3E9E4),
    onSurfaceVariant = Color(0xFFCBB8B0),
    outline = Color(0xFF715C55),
    outlineVariant = Color(0xFF42322D),
    primary = Color(0xFFEE9A78),
    onPrimary = Color(0xFF3C1405),
    primaryContainer = Color(0xFF6F2B13),
    onPrimaryContainer = Color(0xFFFFDBD0),
    secondary = Color(0xFFD7C297),
    onSecondary = Color(0xFF34280D),
    secondaryContainer = Color(0xFF52401E),
    onSecondaryContainer = Color(0xFFF6E4BE),
    tertiary = Color(0xFFA7C4A8)
)

private val TerracottaClayLight = buildLightScheme(
    bg = Color(0xFFFCF5F0),
    surface = Color(0xFFFCF5F0),
    surfaceContainerLow = Color(0xFFF5ECE5),
    surfaceContainer = Color(0xFFEEE1D8),
    surfaceContainerHigh = Color(0xFFE6D6CB),
    surfaceVariant = Color(0xFFE7D7CC),
    onSurface = Color(0xFF261915),
    onSurfaceVariant = Color(0xFF624D46),
    outline = Color(0xFF907971),
    outlineVariant = Color(0xFFDBC8BE),
    primary = Color(0xFF9D4527),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDBD0),
    onPrimaryContainer = Color(0xFF3A1003),
    secondary = Color(0xFF6B5834),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF5E2BD),
    onSecondaryContainer = Color(0xFF251C05),
    tertiary = Color(0xFF436447)
)

private fun applyCustomAccent(
    scheme: ColorScheme,
    accentArgb: Long?,
    isDark: Boolean
): ColorScheme {
    if (accentArgb == null) return scheme
    val accent = Color(accentArgb)
    val lum = accent.luminance()
    val adjustedPrimary = if (!isDark && lum > 0.48f) {
        lerp(accent, Color(0xFF141414), 0.38f)
    } else if (isDark && lum < 0.22f) {
        lerp(accent, Color.White, 0.35f)
    } else {
        accent
    }
    val onPrimary = if (adjustedPrimary.luminance() > 0.34f) Color(0xFF141210) else Color.White
    val primaryContainer = if (isDark) {
        lerp(adjustedPrimary, scheme.surfaceContainerHigh, 0.72f)
    } else {
        lerp(adjustedPrimary, Color.White, 0.78f)
    }
    val onPrimaryContainer = if (isDark) {
        lerp(adjustedPrimary, Color.White, 0.75f)
    } else {
        lerp(adjustedPrimary, Color(0xFF141210), 0.72f)
    }
    return scheme.copy(
        primary = adjustedPrimary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer
    )
}

@Composable
fun AudioReadTheme(
    appSkin: AppSkin = AppSkin.OBSIDIAN_OLED,
    themeMode: AppThemeMode = AppThemeMode.DARK,
    accentSwatch: AccentSwatch = AccentSwatch.SKIN_DEFAULT,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) {
        AppThemeMode.SYSTEM -> systemDark
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    val context = LocalContext.current
    val baseScheme = when (appSkin) {
        AppSkin.OBSIDIAN_OLED -> if (darkTheme) ObsidianOledDark else ObsidianOledLight
        AppSkin.CLOTHBOUND_ESPRESSO -> if (darkTheme) ClothboundEspressoDark else ClothboundEspressoLight
        AppSkin.MIDNIGHT_INK -> if (darkTheme) MidnightInkDark else MidnightInkLight
        AppSkin.FOREST_FOLIO -> if (darkTheme) ForestFolioDark else ForestFolioLight
        AppSkin.NORDIC_SLATE -> if (darkTheme) NordicSlateDark else NordicSlateLight
        AppSkin.TERRACOTTA_CLAY -> if (darkTheme) TerracottaClayDark else TerracottaClayLight
        AppSkin.MATERIAL_YOU -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else {
                if (darkTheme) ObsidianOledDark else ObsidianOledLight
            }
        }
    }

    val finalScheme = applyCustomAccent(baseScheme, accentSwatch.colorArgb, darkTheme)

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = finalScheme,
        content = content
    )
}
