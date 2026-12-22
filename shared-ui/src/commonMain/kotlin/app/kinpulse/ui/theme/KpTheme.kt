package app.kinpulse.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Bio-Orb colour tokens (docs/design/design-tokens.md §2). */
@Immutable
data class KpColors(
    val space: Color,
    val deep: Color,
    val text: Color,
    val text2: Color,
    val hairline: Color,
    val panel: Color,
    val teal: Color = Color(0xFF5EEAD4),
    val tealHi: Color = Color(0xFFD1FFF4),
    val tealMid: Color = Color(0xFF0D9488),
    val tealLow: Color = Color(0xFF064E4B),
    // The teal sphere is lighter than the accent colours, so the dark numerals stay readable on it.
    val orbLight: Color = Color(0xFF8FF5E4),
    val orbMid: Color = Color(0xFF4FD9C6),
    val orbLow: Color = Color(0xFF149C90),
    val onTeal: Color = Color(0xFF022C2A),
    val amber: Color = Color(0xFFFCD34D),
    val amberHi: Color = Color(0xFFFFF7D6),
    val amberMid: Color = Color(0xFFD97706),
    val amberLow: Color = Color(0xFF5B3305),
    val idleHi: Color = Color(0xFFE2E8F0),
    val idle: Color = Color(0xFF94A3B8),
    val idleMid: Color = Color(0xFF475569),
    val idleLow: Color = Color(0xFF1E293B),
    val heart: Color = Color(0xFFFB7185),
    val violet: Color = Color(0xFFC4B5FD),
    val isDark: Boolean,
)

val NightColors = KpColors(
    space = Color(0xFF03070C),
    deep = Color(0xFF0C1D2B),
    text = Color(0xFFE6F6F3),
    text2 = Color(0xFFE6F6F3).copy(alpha = 0.62f),
    hairline = Color.White.copy(alpha = 0.08f),
    panel = Color.White.copy(alpha = 0.035f),
    isDark = true,
)

val DawnColors = KpColors(
    space = Color(0xFFF4F1EA),
    deep = Color(0xFFFFFFFF),
    text = Color(0xFF10302D),
    text2 = Color(0xFF10302D).copy(alpha = 0.60f),
    hairline = Color(0xFF10302D).copy(alpha = 0.08f),
    panel = Color.White,
    violet = Color(0xFF6D28D9),
    isDark = false,
)

/** Typography tokens (§5). Swap FontFamily.Default for Sora via compose resources (see README). */
@Immutable
data class KpType(
    val orbValue: TextStyle,
    val display: TextStyle,
    val title: TextStyle,
    val headline: TextStyle,
    val body: TextStyle,
    val label: TextStyle,
    val micro: TextStyle,
)

fun kpType(family: FontFamily = FontFamily.Default) = KpType(
    orbValue = TextStyle(fontFamily = family, fontWeight = FontWeight.ExtraLight, fontSize = 56.sp, letterSpacing = (-1.5).sp),
    display = TextStyle(fontFamily = family, fontWeight = FontWeight.ExtraLight, fontSize = 40.sp),
    title = TextStyle(fontFamily = family, fontWeight = FontWeight.Light, fontSize = 22.sp),
    headline = TextStyle(fontFamily = family, fontWeight = FontWeight.Light, fontSize = 17.sp),
    body = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 14.sp),
    label = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 12.sp),
    micro = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 10.sp, letterSpacing = 1.2.sp),
)

val LocalKpColors = staticCompositionLocalOf { NightColors }
val LocalKpType = staticCompositionLocalOf { kpType() }
val LocalReduceMotion = staticCompositionLocalOf { false }

object Kp {
    val colors: KpColors @Composable get() = LocalKpColors.current
    val type: KpType @Composable get() = LocalKpType.current
    val reduceMotion: Boolean @Composable get() = LocalReduceMotion.current
}

@Composable
fun KpTheme(
    dark: Boolean = isSystemInDarkTheme(),
    reduceMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = if (dark) NightColors else DawnColors
    val material = if (dark) {
        darkColorScheme(primary = colors.teal, onPrimary = colors.onTeal, background = colors.space, onBackground = colors.text, surface = colors.deep, onSurface = colors.text)
    } else {
        lightColorScheme(primary = colors.tealMid, onPrimary = Color.White, background = colors.space, onBackground = colors.text, surface = colors.deep, onSurface = colors.text)
    }
    CompositionLocalProvider(
        LocalKpColors provides colors,
        LocalKpType provides kpType(),
        LocalReduceMotion provides reduceMotion,
    ) {
        MaterialTheme(colorScheme = material, content = content)
    }
}
