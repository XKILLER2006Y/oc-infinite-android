package ai.ocinfinity.mobile.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

data class Accent(val name: String, val dark: Color, val light: Color, val secondary: Color)

val Accents = listOf(
    Accent("Infinite", Color(0xFFB8FF3C), Color(0xFF3F6B00), Color(0xFF38E1B0)),
    Accent("Cyan", Color(0xFF67E8F9), Color(0xFF00677A), Color(0xFF7C9CFF)),
    Accent("Violet", Color(0xFFC4A5FF), Color(0xFF5B3BA8), Color(0xFF8EE7C4)),
    Accent("Ember", Color(0xFFFFA26B), Color(0xFF9A3D00), Color(0xFFFFD166)),
)

private val DarkBackground = Color(0xFF0B0D0C)
private val DarkSurface = Color(0xFF101412)
private val DarkSurfaceVariant = Color(0xFF1A201C)
private val DarkOnSurface = Color(0xFFE8EEE9)
private val DarkOnVariant = Color(0xFFA9B5AC)
private val DarkOutline = Color(0xFF2C352F)

private val LightBackground = Color(0xFFF6FAF3)
private val LightSurface = Color(0xFFFFFFFF)
private val LightSurfaceVariant = Color(0xFFEDF3E9)
private val LightOnSurface = Color(0xFF10150F)
private val LightOnVariant = Color(0xFF4C574E)
private val LightOutline = Color(0xFFC9D4C6)

@Composable
fun OcTheme(
    themeMode: Int,
    accent: Int,
    dynamic: Boolean,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    val palette = Accents[accent.coerceIn(0, Accents.lastIndex)]
    val context = LocalContext.current

    val scheme = when {
        dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

        dark -> darkColorScheme(
            primary = palette.dark,
            onPrimary = Color(0xFF0A0F00),
            primaryContainer = palette.dark.copy(alpha = 0.18f),
            onPrimaryContainer = palette.dark,
            secondary = palette.secondary,
            onSecondary = Color(0xFF00110B),
            secondaryContainer = palette.secondary.copy(alpha = 0.18f),
            onSecondaryContainer = palette.secondary,
            background = DarkBackground,
            onBackground = DarkOnSurface,
            surface = DarkSurface,
            onSurface = DarkOnSurface,
            surfaceVariant = DarkSurfaceVariant,
            onSurfaceVariant = DarkOnVariant,
            surfaceContainer = Color(0xFF141917),
            surfaceContainerHigh = Color(0xFF181E1B),
            surfaceContainerHighest = Color(0xFF1C2320),
            outline = DarkOutline,
            outlineVariant = Color(0xFF1F2622),
            error = Color(0xFFFF6B6B),
            onError = Color(0xFF2A0000),
            errorContainer = Color(0xFF3A0F0F),
            onErrorContainer = Color(0xFFFFB4B4),
        )

        else -> lightColorScheme(
            primary = palette.light,
            onPrimary = Color.White,
            primaryContainer = palette.light.copy(alpha = 0.14f),
            onPrimaryContainer = palette.light,
            secondary = palette.secondary,
            onSecondary = Color.White,
            secondaryContainer = palette.secondary.copy(alpha = 0.14f),
            onSecondaryContainer = Color(0xFF00382A),
            background = LightBackground,
            onBackground = LightOnSurface,
            surface = LightSurface,
            onSurface = LightOnSurface,
            surfaceVariant = LightSurfaceVariant,
            onSurfaceVariant = LightOnVariant,
            surfaceContainer = Color(0xFFF0F6EC),
            surfaceContainerHigh = Color(0xFFEAF1E6),
            surfaceContainerHighest = Color(0xFFE3ECDE),
            outline = LightOutline,
            outlineVariant = Color(0xFFE0E8DC),
            error = Color(0xFFB3261E),
            onError = Color.White,
            errorContainer = Color(0xFFFFDAD6),
            onErrorContainer = Color(0xFF410002),
        )
    }

    MaterialTheme(colorScheme = scheme, typography = ocTypography(), content = content)
}

@Composable
private fun ocTypography(): Typography {
    val base = Typography()
    return base.copy(
        headlineSmall = base.headlineSmall.copy(
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.4).sp,
        ),
        titleLarge = base.titleLarge.copy(
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.2).sp,
        ),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            letterSpacing = 0.6.sp,
            fontWeight = FontWeight.Medium,
        ),
    )
}
