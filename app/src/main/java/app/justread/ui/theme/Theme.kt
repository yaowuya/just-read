package app.justread.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val PageGutter = 22.dp
val CardRadius = 21.dp
val WideBreakpoint = 760.dp
val LocalNightAppearance = staticCompositionLocalOf { false }

private val LightColors = lightColorScheme(
    primary = Color(0xFF565852),
    onPrimary = Color(0xFFFCFCF6),
    primaryContainer = Color(0xFFE7E7E1),
    onPrimaryContainer = Color(0xFF30312D),
    secondary = Color(0xFF686960),
    secondaryContainer = Color(0xFFE7E7E1),
    onSecondaryContainer = Color(0xFF30312D),
    background = Color(0xFFF7F6F2),
    onBackground = Color(0xFF30312D),
    surface = Color(0xFFFDFCF8),
    onSurface = Color(0xFF30312D),
    surfaceVariant = Color(0xFFEEEDE7),
    onSurfaceVariant = Color(0xFF686960),
    surfaceContainerLow = Color(0xFFF7F6F2),
    surfaceContainerHigh = Color(0xFFEEEDE7),
    surfaceContainer = Color(0xFFFDFCF8),
    surfaceContainerHighest = Color(0xFFE7E7E1),
    outline = Color(0xFF86877B),
    outlineVariant = Color(0xFFDEDED6),
    error = Color(0xFF9A5651),
)

private val WhiteColors = LightColors.copy(
    background = Color.White,
    surface = Color.White,
    surfaceBright = Color.White,
    surfaceVariant = Color(0xFFF4F5F4),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFF5F6F5),
    surfaceContainerHighest = Color(0xFFE9ECE9),
    onBackground = Color(0xFF242621),
    onSurface = Color(0xFF242621),
    onSurfaceVariant = Color(0xFF62645B),
    secondaryContainer = Color(0xFFE9ECE9),
    outlineVariant = Color(0xFFE1E4E1),
    surfaceTint = Color.Transparent,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFCFCEC3),
    onPrimary = Color(0xFF30322B),
    primaryContainer = Color(0xFF44463D),
    onPrimaryContainer = Color(0xFFE5E5DC),
    secondary = Color(0xFFADB0A3),
    secondaryContainer = Color(0xFF44463D),
    onSecondaryContainer = Color(0xFFE5E5DC),
    background = Color(0xFF222320),
    onBackground = Color(0xFFE5E5DC),
    surface = Color(0xFF2C2D29),
    onSurface = Color(0xFFE5E5DC),
    surfaceVariant = Color(0xFF34352F),
    onSurfaceVariant = Color(0xFFADB0A3),
    surfaceContainerLow = Color(0xFF282925),
    surfaceContainer = Color(0xFF2C2D29),
    surfaceContainerHigh = Color(0xFF34352F),
    surfaceContainerHighest = Color(0xFF44463D),
    outline = Color(0xFF898C80),
    outlineVariant = Color(0xFF45463E),
    error = Color(0xFFD8A39C),
)

private val AppType = Typography(
    headlineLarge = TextStyle(fontSize = 36.sp, lineHeight = 41.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1.2).sp),
    headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 33.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun JustReadTheme(appearance: String = "system", content: @Composable () -> Unit) {
    val night = when (appearance) {
        "dark" -> true
        "light", "white" -> false
        else -> isSystemInDarkTheme()
    }
    CompositionLocalProvider(LocalNightAppearance provides night) {
        val colors = when {
            night -> DarkColors
            appearance == "white" -> WhiteColors
            else -> LightColors
        }
        MaterialTheme(colorScheme = colors, typography = AppType, content = content)
    }
}
