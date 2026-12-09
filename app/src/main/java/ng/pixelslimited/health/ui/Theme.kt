package ng.pixelslimited.health.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import ng.pixelslimited.health.R
import androidx.compose.ui.unit.sp

// Golden-ratio palette from one hue: Main (S80 B70), Accent (hue -137.5, S80 B95), Light (S31 B81), Dark (S80 B27).
// Dark and Light are the two base tones; Accent is the one splash.
private val Main = Color(0xFFB22426)
private val MainOnDark = Color(0xFFF26164)
private val Accent = Color(0xFF306DF2)
private val Tone = Color(0xFFCF8F90)
private val Ink = Color(0xFF450E0F)
private val Paper = oklch(0.960f, 0.011f, 88f)

private val Light = lightColorScheme(
    primary = Main, onPrimary = Paper, secondary = Ink, onSecondary = Paper, tertiary = Accent, onTertiary = Paper,
    background = Paper, onBackground = Ink, surface = Paper, onSurface = Ink,
    surfaceVariant = lerp(Paper, Tone, 0.30f), onSurfaceVariant = lerp(Ink, Paper, 0.30f),
    secondaryContainer = Tone.copy(alpha = 0.40f), onSecondaryContainer = Ink,
    surfaceContainer = lerp(Paper, Tone, 0.30f), surfaceContainerHigh = lerp(Paper, Tone, 0.12f),
    outline = Ink.copy(alpha = 0.35f), outlineVariant = Ink.copy(alpha = 0.13f), error = Main, onError = Paper,
)

// Dark depth: each raised layer is a step lighter (page, card, dialog) instead of relying on shadows.
private val Dark = darkColorScheme(
    primary = MainOnDark, onPrimary = Ink, secondary = Tone, onSecondary = Ink, tertiary = Accent, onTertiary = Paper,
    background = Ink, onBackground = Paper, surface = Ink, onSurface = Paper,
    surfaceVariant = lerp(Ink, Tone, 0.14f), onSurfaceVariant = lerp(Paper, Tone, 0.35f),
    secondaryContainer = Main.copy(alpha = 0.40f), onSecondaryContainer = Paper,
    surfaceContainer = lerp(Ink, Tone, 0.14f), surfaceContainerHigh = lerp(Ink, Tone, 0.22f),
    outline = Paper.copy(alpha = 0.35f), outlineVariant = Paper.copy(alpha = 0.11f), error = MainOnDark, onError = Ink,
)

// Inter for text, Inter Display for headings and numerals (bundled, SIL Open Font License).
val Brand = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_display_bold, FontWeight.Bold),
    Font(R.font.inter_display_black, FontWeight.Black),
)

// Nothing smaller than 16sp; tight, heavy headings.
private val Base = Typography()
private fun TextStyle.brand() = copy(fontFamily = Brand)
private val Type = Typography(
    displayLarge = Base.displayLarge.brand().copy(fontWeight = FontWeight.Bold),
    displayMedium = Base.displayMedium.brand().copy(fontWeight = FontWeight.Bold),
    displaySmall = Base.displaySmall.brand().copy(fontWeight = FontWeight.Bold, letterSpacing = (-1).sp),
    headlineLarge = Base.headlineLarge.brand().copy(fontWeight = FontWeight.Bold),
    headlineMedium = Base.headlineMedium.brand().copy(fontSize = 40.sp, lineHeight = 46.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp),
    headlineSmall = Base.headlineSmall.brand().copy(fontWeight = FontWeight.Bold),
    titleLarge = Base.titleLarge.brand().copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = Base.titleMedium.brand().copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    titleSmall = Base.titleSmall.brand().copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = Base.bodyLarge.brand().copy(fontSize = 18.sp, lineHeight = 26.sp, letterSpacing = 0.sp),
    bodyMedium = Base.bodyMedium.brand().copy(fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.sp),
    bodySmall = Base.bodySmall.brand().copy(fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.sp),
    labelLarge = Base.labelLarge.brand().copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = Base.labelMedium.brand().copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal),
    labelSmall = Base.labelSmall.brand().copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
)

@Composable
fun AppTheme(mode: Int, content: @Composable () -> Unit) {
    val dark = when (mode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    val scheme = if (dark) Dark else Light
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        window.statusBarColor = scheme.background.toArgb()
        window.navigationBarColor = scheme.background.toArgb()
        val bars = WindowCompat.getInsetsController(window, view)
        bars.isAppearanceLightStatusBars = !dark
        bars.isAppearanceLightNavigationBars = !dark
    }
    MaterialTheme(colorScheme = scheme, typography = Type, content = content)
}
