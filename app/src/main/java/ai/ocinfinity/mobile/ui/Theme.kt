package ai.ocinfinity.mobile.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class Accent(
    val name: String,
    val primary: Color,
    val secondary: Color,
    val lightPrimary: Color,
    val lightSecondary: Color,
)

val Accents = listOf(
    Accent("Infinite", Color(0xFFC6FF4A), Color(0xFF4FE3B0), Color(0xFF356F00), Color(0xFF00795F)),
    Accent("Aurora", Color(0xFF7DEBFF), Color(0xFFA78BFA), Color(0xFF00616F), Color(0xFF5B3BA8)),
    Accent("Solar", Color(0xFFFFB86B), Color(0xFFFF7A9E), Color(0xFF8A4300), Color(0xFF9C1E45)),
    Accent("Mono", Color(0xFFE8F0EA), Color(0xFF9FB0A6), Color(0xFF20282A), Color(0xFF5A675F)),
)

data class Spacing(
    val hair: Int = 2,
    val xxs: Int = 4,
    val xs: Int = 8,
    val sm: Int = 12,
    val md: Int = 16,
    val lg: Int = 22,
    val xl: Int = 30,
    val xxl: Int = 42,
)

val LocalSpacing = staticCompositionLocalOf { Spacing() }

private val DarkBackground = Color(0xFF070908)
private val DarkSurface = Color(0xFF0C100E)
private val DarkSurfaceContainer = Color(0xFF111714)
private val DarkSurfaceHigh = Color(0xFF16201B)
private val DarkSurfaceHighest = Color(0xFF1B2721)
private val DarkOnSurface = Color(0xFFEAF2EC)
private val DarkOnVariant = Color(0xFF9FB0A6)
private val DarkOutline = Color(0xFF2A3830)
private val DarkOutlineVariant = Color(0xFF1C2621)

private val LightBackground = Color(0xFFF7FAF5)
private val LightSurface = Color(0xFFFFFFFF)
private val LightSurfaceContainer = Color(0xFFF1F6EE)
private val LightSurfaceHigh = Color(0xFFEAF1E6)
private val LightSurfaceHighest = Color(0xFFE3ECDE)
private val LightOnSurface = Color(0xFF0D1410)
private val LightOnVariant = Color(0xFF4A574F)
private val LightOutline = Color(0xFFD3DFD3)
private val LightOutlineVariant = Color(0xFFE6EEE3)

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
            primary = palette.primary,
            onPrimary = Color(0xFF0A1200),
            primaryContainer = palette.primary.copy(alpha = 0.16f),
            onPrimaryContainer = palette.primary,
            secondary = palette.secondary,
            onSecondary = Color(0xFF00120C),
            secondaryContainer = palette.secondary.copy(alpha = 0.16f),
            onSecondaryContainer = palette.secondary,
            tertiary = Color(0xFF8FB6FF),
            onTertiary = Color(0xFF00182E),
            background = DarkBackground,
            onBackground = DarkOnSurface,
            surface = DarkSurface,
            onSurface = DarkOnSurface,
            surfaceVariant = DarkSurfaceContainer,
            onSurfaceVariant = DarkOnVariant,
            surfaceContainerLowest = Color(0xFF070A09),
            surfaceContainerLow = DarkSurface,
            surfaceContainer = DarkSurfaceContainer,
            surfaceContainerHigh = DarkSurfaceHigh,
            surfaceContainerHighest = DarkSurfaceHighest,
            outline = DarkOutline,
            outlineVariant = DarkOutlineVariant,
            error = Color(0xFFFF7B7B),
            onError = Color(0xFF2A0000),
            errorContainer = Color(0xFF3B1414),
            onErrorContainer = Color(0xFFFFC9C9),
            inverseSurface = DarkOnSurface,
            inverseOnSurface = Color(0xFF111714),
        )

        else -> lightColorScheme(
            primary = palette.lightPrimary,
            onPrimary = Color.White,
            primaryContainer = palette.lightPrimary.copy(alpha = 0.12f),
            onPrimaryContainer = palette.lightPrimary,
            secondary = palette.lightSecondary,
            onSecondary = Color.White,
            secondaryContainer = palette.lightSecondary.copy(alpha = 0.12f),
            onSecondaryContainer = Color(0xFF00352A),
            tertiary = Color(0xFF2F5FB3),
            background = LightBackground,
            onBackground = LightOnSurface,
            surface = LightSurface,
            onSurface = LightOnSurface,
            surfaceVariant = LightSurfaceContainer,
            onSurfaceVariant = LightOnVariant,
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = Color(0xFFFBFDF9),
            surfaceContainer = LightSurfaceContainer,
            surfaceContainerHigh = LightSurfaceHigh,
            surfaceContainerHighest = LightSurfaceHighest,
            outline = LightOutline,
            outlineVariant = LightOutlineVariant,
            error = Color(0xFFB3261E),
            onError = Color.White,
            errorContainer = Color(0xFFFFDAD6),
            onErrorContainer = Color(0xFF410002),
            inverseSurface = Color(0xFF171C18),
            inverseOnSurface = Color(0xFFF1F6EE),
        )
    }

    CompositionLocalProvider(LocalSpacing provides Spacing()) {
        MaterialTheme(
            colorScheme = scheme,
            typography = ocTypography(),
            shapes = ocShapes,
            content = content,
        )
    }
}

private val ocShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
private fun ocTypography(): Typography {
    val base = Typography()
    return base.copy(
        displayLarge = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 48.sp,
            lineHeight = 52.sp,
            letterSpacing = (-1.6).sp,
        ),
        displayMedium = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 40.sp,
            lineHeight = 46.sp,
            letterSpacing = (-1.4).sp,
        ),
        displaySmall = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 34.sp,
            lineHeight = 40.sp,
            letterSpacing = (-1.2).sp,
        ),
        headlineLarge = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 30.sp,
            lineHeight = 36.sp,
            letterSpacing = (-0.8).sp,
        ),
        headlineMedium = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 26.sp,
            lineHeight = 32.sp,
            letterSpacing = (-0.6).sp,
        ),
        headlineSmall = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 22.sp,
            lineHeight = 28.sp,
            letterSpacing = (-0.4).sp,
        ),
        titleLarge = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 20.sp,
            lineHeight = 26.sp,
            letterSpacing = (-0.3).sp,
        ),
        titleMedium = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Medium,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            letterSpacing = (-0.1).sp,
        ),
        titleSmall = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        ),
        bodyLarge = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Normal,
            fontSize = 16.sp,
            lineHeight = 24.sp,
        ),
        bodyMedium = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Normal,
            fontSize = 15.sp,
            lineHeight = 22.sp,
        ),
        bodySmall = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Normal,
            fontSize = 13.sp,
            lineHeight = 18.sp,
        ),
        labelLarge = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 18.sp,
        ),
        labelMedium = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.1.sp,
        ),
        labelSmall = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            lineHeight = 14.sp,
            letterSpacing = 1.0.sp,
            fontWeight = FontWeight.Medium,
        ),
    )
}
