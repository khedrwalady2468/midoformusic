package com.music.bitchord.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.music.bitchord.R
import com.music.bitchord.data.settings.AppFont

// Apple Music's signature red, retained for artwork-independent Replay accents.
val AccentRed = Color(0xFFFA2D48)

private val DarkColors = darkColorScheme(
    primary = Color.White,
    onPrimary = Color.Black,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color(0xFF0D0D0F),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF1C1C1E),
    onSurfaceVariant = Color(0xFF8E8E93),
    outline = Color(0xFF2C2C2E),
)

private val LightColors = lightColorScheme(
    primary = Color.Black,
    onPrimary = Color.White,
    background = Color.White,
    onBackground = Color.Black,
    surface = Color(0xFFF7F7F9),
    onSurface = Color.Black,
    surfaceVariant = Color(0xFFF2F2F7),
    onSurfaceVariant = Color(0xFF6E6E73),
    outline = Color(0xFFE5E5EA),
)

/** Cold teal-black glass with pale blue accents, matching the desktop Lain skin. */
private val LainColors = darkColorScheme(
    primary = Color(0xFFE4F0F0),
    onPrimary = Color(0xFF060909),
    primaryContainer = Color(0xFF243434),
    onPrimaryContainer = Color(0xFFE4F0F0),
    secondary = Color(0xFF8BC8D6),
    onSecondary = Color(0xFF060909),
    secondaryContainer = Color(0xFF182424),
    onSecondaryContainer = Color(0xFFACC8C6),
    tertiary = Color(0xFF98BEA0),
    onTertiary = Color(0xFF060909),
    background = Color(0xFF0E1414),
    onBackground = Color(0xFFE4F0F0),
    surface = Color(0xFF060909),
    onSurface = Color(0xFFE4F0F0),
    surfaceVariant = Color(0xFF182424),
    onSurfaceVariant = Color(0xFFACC8C6),
    surfaceContainerLowest = Color(0xFF060909),
    surfaceContainerLow = Color(0xFF0A1010),
    surfaceContainer = Color(0xFF0E1414),
    surfaceContainerHigh = Color(0xFF182424),
    surfaceContainerHighest = Color(0xFF243434),
    outline = Color(0xFF324646),
    outlineVariant = Color(0xFF243434),
    error = Color(0xFFB07870),
    onError = Color(0xFF060909),
)

/** Lain sharpens the Material shape scale; every other theme keeps the stock corners. */
private val LainShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(3.dp),
    medium = RoundedCornerShape(4.dp),
    large = RoundedCornerShape(6.dp),
    extraLarge = RoundedCornerShape(8.dp),
)

/**
 * Upstream's logical-to-physical mapping. Shift in the family, not at individual Text calls:
 * Heavy draws Bold, Bold draws Semibold, Semibold draws Medium, Medium draws Regular.
 * Regular remains Regular. Explicit inline weights therefore follow the selected profile too.
 */
val SFProDisplay = FontFamily(
    Font(R.font.sf_pro_display_regular, FontWeight.W400),
    Font(R.font.sf_pro_display_regular, FontWeight.W500),
    Font(R.font.sf_pro_display_medium, FontWeight.W600),
    Font(R.font.sf_pro_display_semibold, FontWeight.W700),
    Font(R.font.sf_pro_display_bold, FontWeight.W800),
)

/** The original one-cut-per-weight family, including the Heavy file. */
val SFProDisplayLegacy = FontFamily(
    Font(R.font.sf_pro_display_regular, FontWeight.W400),
    Font(R.font.sf_pro_display_medium, FontWeight.W500),
    Font(R.font.sf_pro_display_semibold, FontWeight.W600),
    Font(R.font.sf_pro_display_bold, FontWeight.W700),
    Font(R.font.sf_pro_display_heavy, FontWeight.W800),
)

/** Lain: Departure Mono body with the Pixelify Sans bold cut for headings, both OFL. */
val LainFontFamily = FontFamily(
    Font(R.font.lain_departure_mono, FontWeight.W400),
    Font(R.font.lain_departure_mono, FontWeight.W500),
    Font(R.font.lain_departure_mono, FontWeight.W600),
    Font(R.font.lain_pixelify_sans_bold, FontWeight.W700),
    Font(R.font.lain_pixelify_sans_bold, FontWeight.W800),
)

// Both hosts now consume the same upstream role metrics instead of maintaining two scales.
private val BitChordTypography = bitChordTypography(SFProDisplay, legacy = false)
private val LegacyTypography = bitChordTypography(SFProDisplayLegacy, legacy = true)
private val LainTypography = bitChordTypography(LainFontFamily, legacy = false)

@Composable
fun BitChordTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    font: AppFont = AppFont.DEFAULT,
    lainTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (lainTheme) LainColors else if (darkTheme) DarkColors else LightColors,
        typography = when (font) {
            AppFont.DEFAULT -> BitChordTypography
            AppFont.LEGACY -> LegacyTypography
            AppFont.LAIN -> LainTypography
        },
        shapes = if (lainTheme) LainShapes else Shapes(),
        content = content,
    )
}

/** System bar glyphs follow the effective in-app theme, not merely the OS preference. */
@Composable
fun SystemBarIcons(dark: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    val window = findWindow(view) ?: return
    SideEffect {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = dark
            isAppearanceLightNavigationBars = dark
        }
    }
}
