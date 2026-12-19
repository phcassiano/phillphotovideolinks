package br.cardex.app.core.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import br.cardex.app.domain.model.Rarity

/*
 * Identidade visual original do CarDex BR: "asfalto à noite" com amarelo de
 * faixa de sinalização e ciano de farol. Fontes do sistema (sem assets de terceiros).
 */
object CarDexColors {
    val Asphalt = Color(0xFF101318)
    val AsphaltRaised = Color(0xFF181C23)
    val AsphaltHigh = Color(0xFF222833)
    val Outline = Color(0xFF343C4A)
    val LaneYellow = Color(0xFFFFC629)
    val OnLaneYellow = Color(0xFF231A00)
    val HeadlightCyan = Color(0xFF34D1C4)
    val BrakeCoral = Color(0xFFFF6B5B)
    val TextPrimary = Color(0xFFF1F3F6)
    val TextSecondary = Color(0xFFA9B1BE)
    val Success = Color(0xFF4CC38A)
}

fun Rarity.color(): Color = when (this) {
    Rarity.COMUM -> Color(0xFF9AA3AE)
    Rarity.INCOMUM -> Color(0xFF4CC38A)
    Rarity.RARO -> Color(0xFF3A8DFF)
    Rarity.EPICO -> Color(0xFFB06CFF)
    Rarity.LENDARIO -> Color(0xFFFF9F1C)
}

private val scheme = darkColorScheme(
    primary = CarDexColors.LaneYellow,
    onPrimary = CarDexColors.OnLaneYellow,
    primaryContainer = Color(0xFF4A3B00),
    onPrimaryContainer = Color(0xFFFFE08A),
    secondary = CarDexColors.HeadlightCyan,
    onSecondary = Color(0xFF00201D),
    secondaryContainer = Color(0xFF0F3D39),
    onSecondaryContainer = Color(0xFFA6F2EA),
    tertiary = CarDexColors.BrakeCoral,
    onTertiary = Color(0xFF3B0904),
    background = CarDexColors.Asphalt,
    onBackground = CarDexColors.TextPrimary,
    surface = CarDexColors.Asphalt,
    onSurface = CarDexColors.TextPrimary,
    surfaceVariant = CarDexColors.AsphaltHigh,
    onSurfaceVariant = CarDexColors.TextSecondary,
    surfaceContainerLowest = Color(0xFF0B0D11),
    surfaceContainerLow = Color(0xFF14181E),
    surfaceContainer = CarDexColors.AsphaltRaised,
    surfaceContainerHigh = CarDexColors.AsphaltHigh,
    surfaceContainerHighest = Color(0xFF2A313D),
    outline = CarDexColors.Outline,
    outlineVariant = Color(0xFF272D38),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF410002),
)

private val base = Typography()
private val typography = Typography(
    displaySmall = base.displaySmall.copy(fontWeight = FontWeight.Black, letterSpacing = (-0.5).sp),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp),
)

val MonoLabel = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.2.sp)

@Composable
fun CarDexTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typography, content = content)
}
