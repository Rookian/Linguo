package app.linguo.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Colours from the v1 mockups: warm off-white, ink navy, amber for the one main action. */
@Immutable
data class Extra(
    val amber: Color,
    val onAmber: Color,
    val amberSoft: Color,
    val der: Color,
    val die: Color,
    val das: Color,
    val good: Color,
    val goodSoft: Color,
    val muted: Color,
    val line: Color,
    val again: Color,
)

private val LightExtra = Extra(
    amber = Color(0xFFF2C14E), onAmber = Color(0xFF3D2A00), amberSoft = Color(0xFFFDF3DC),
    der = Color(0xFF1D4ED8), die = Color(0xFFB4410C), das = Color(0xFF157F3B),
    good = Color(0xFF157F3B), goodSoft = Color(0xFFE4F3E9), muted = Color(0xFF5B616E), line = Color(0xFFE4E1D8),
    again = Color(0xFFB4410C),
)

private val DarkExtra = Extra(
    amber = Color(0xFFF2C14E), onAmber = Color(0xFF2A1D00), amberSoft = Color(0xFF3A3020),
    der = Color(0xFF8AB4FF), die = Color(0xFFFF9F6E), das = Color(0xFF6FD39A),
    good = Color(0xFF6FD39A), goodSoft = Color(0xFF1E3528), muted = Color(0xFFA8AEBB), line = Color(0xFF2E323C),
    again = Color(0xFFFF9F6E),
)

val LocalExtra = staticCompositionLocalOf { LightExtra }

private val Light = lightColorScheme(
    primary = Color(0xFF23409A), onPrimary = Color.White,
    primaryContainer = Color(0xFFEEF1FA), onPrimaryContainer = Color(0xFF1A3078),
    secondary = Color(0xFF6B4A00), secondaryContainer = Color(0xFFFDF3DC), onSecondaryContainer = Color(0xFF3D2A00),
    background = Color(0xFFF7F5F0), onBackground = Color(0xFF1B1F2A),
    surface = Color(0xFFF7F5F0), onSurface = Color(0xFF1B1F2A),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF1EEE7), surfaceContainerHighest = Color(0xFFECE9E1),
    surfaceVariant = Color(0xFFECE9E1), onSurfaceVariant = Color(0xFF5B616E),
    outline = Color(0xFFD9D5CA), outlineVariant = Color(0xFFE4E1D8),
    error = Color(0xFFB4410C), errorContainer = Color(0xFFFBE3DA),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFAFC1FF), onPrimary = Color(0xFF0F1F5C),
    primaryContainer = Color(0xFF22305E), onPrimaryContainer = Color(0xFFDCE3FF),
    secondary = Color(0xFFF2C14E), secondaryContainer = Color(0xFF3A3020), onSecondaryContainer = Color(0xFFFDF3DC),
    background = Color(0xFF14161C), onBackground = Color(0xFFE8E9EE),
    surface = Color(0xFF14161C), onSurface = Color(0xFFE8E9EE),
    surfaceContainerLowest = Color(0xFF1B1E26), surfaceContainerLow = Color(0xFF1B1E26), surfaceContainer = Color(0xFF1E212A),
    surfaceContainerHigh = Color(0xFF262A34), surfaceContainerHighest = Color(0xFF2E323C),
    surfaceVariant = Color(0xFF2E323C), onSurfaceVariant = Color(0xFFA8AEBB),
    outline = Color(0xFF454A56), outlineVariant = Color(0xFF2E323C),
    error = Color(0xFFFF9F6E),
)

val Headword = FontFamily.Serif

private val base = Typography()
private val AppTypography = Typography(
    displaySmall = base.displaySmall.copy(fontFamily = Headword, fontWeight = FontWeight.SemiBold),
    headlineLarge = base.headlineLarge.copy(fontFamily = Headword, fontWeight = FontWeight.SemiBold),
    headlineMedium = base.headlineMedium.copy(fontFamily = Headword, fontWeight = FontWeight.SemiBold),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
)

val HeadwordStyle = TextStyle(fontFamily = Headword, fontWeight = FontWeight.SemiBold, fontSize = 20.sp)

@Composable
fun LinguoTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    androidx.compose.runtime.CompositionLocalProvider(LocalExtra provides if (dark) DarkExtra else LightExtra) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, typography = AppTypography, content = content)
    }
}

object X {
    val c: Extra @Composable get() = LocalExtra.current
}
