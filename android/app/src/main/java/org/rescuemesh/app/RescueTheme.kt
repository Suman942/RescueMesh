package org.rescuemesh.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = Color(0xFF175B50),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEFE9),
    onPrimaryContainer = Color(0xFF123E36),
    secondaryContainer = Color(0xFFE8EEE6),
    onSecondaryContainer = Color(0xFF233A33),
    background = Color(0xFFF7F7F0),
    onBackground = Color(0xFF172724),
    surface = Color(0xFFFCFCF7),
    onSurface = Color(0xFF172724),
    surfaceVariant = Color(0xFFE5EBE3),
    onSurfaceVariant = Color(0xFF455A51),
    outline = Color(0xFF667B70),
    outlineVariant = Color(0xFFD1DDD3),
    error = Color(0xFFAF3C24),
    onError = Color.White,
    errorContainer = Color(0xFFFCE4D9),
    onErrorContainer = Color(0xFF632517),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF99D5C6),
    onPrimary = Color(0xFF0B392F),
    primaryContainer = Color(0xFF214B41),
    onPrimaryContainer = Color(0xFFCBF3E7),
    secondaryContainer = Color(0xFF2F443D),
    onSecondaryContainer = Color(0xFFD9EAE3),
    background = Color(0xFF121B18),
    onBackground = Color(0xFFE3EEE8),
    surface = Color(0xFF19241F),
    onSurface = Color(0xFFE3EEE8),
    surfaceVariant = Color(0xFF33463E),
    onSurfaceVariant = Color(0xFFBDCEC5),
    outline = Color(0xFF9AAC9F),
    outlineVariant = Color(0xFF45574F),
    error = Color(0xFFFFB5A3),
    onError = Color(0xFF521909),
    errorContainer = Color(0xFF673020),
    onErrorContainer = Color(0xFFFFDBD1),
)

private val RescueTypography = Typography(
    headlineLarge = TextStyle(fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.7).sp),
    headlineSmall = TextStyle(fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
)

@Composable
fun RescueMeshTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, typography = RescueTypography, content = content)
}
