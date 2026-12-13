package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = TerracottaPrimary,
    onPrimary = WarmPaper,
    primaryContainer = TerracottaContainer,
    onPrimaryContainer = OnTerracottaContainer,
    secondary = SageSecondary,
    onSecondary = WarmPaper,
    secondaryContainer = SageContainer,
    onSecondaryContainer = OnSageContainer,
    tertiary = MarigoldGold,
    onTertiary = EspressoInk,
    tertiaryContainer = MarigoldContainer,
    onTertiaryContainer = OnMarigoldContainer,
    background = WarmAlabaster,
    onBackground = EspressoInk,
    surface = WarmPaper,
    onSurface = EspressoInk,
    surfaceVariant = SoftParchment,
    onSurfaceVariant = WarmStone,
    outline = SubtleSandBorder,
    outlineVariant = Color(0xFFEDE8DF)
)

private val DarkColorScheme = darkColorScheme(
    primary = LuminousCoral,
    onPrimary = DeepWarmInk,
    primaryContainer = DarkCoralContainer,
    onPrimaryContainer = OnDarkCoralContainer,
    secondary = SoftSageDark,
    onSecondary = DeepWarmInk,
    secondaryContainer = DarkSageContainer,
    onSecondaryContainer = OnDarkSageContainer,
    tertiary = SoftAmberGold,
    onTertiary = DeepWarmInk,
    tertiaryContainer = DarkAmberContainer,
    onTertiaryContainer = OnDarkAmberContainer,
    background = DeepWarmInk,
    onBackground = SoftCreamText,
    surface = SmokedCharcoal,
    onSurface = SoftCreamText,
    surfaceVariant = SoftUmber,
    onSurfaceVariant = WarmAshText,
    outline = DarkStoneBorder,
    outlineVariant = Color(0xFF2F2B26)
)

data class EditorialCardPalette(
    val blush: Color,
    val sage: Color,
    val sand: Color,
    val mist: Color,
    val indigo: Color,
    val isDark: Boolean
) {
    fun tintForKey(key: String): Color = when (key.uppercase()) {
        "BLUSH" -> blush
        "SAGE" -> sage
        "SAND" -> sand
        "MIST" -> mist
        "INDIGO" -> indigo
        else -> sand
    }
}

val LocalEditorialPalette = staticCompositionLocalOf {
    EditorialCardPalette(
        blush = CardTintBlushLight,
        sage = CardTintSageLight,
        sand = CardTintSandLight,
        mist = CardTintMistLight,
        indigo = CardTintIndigoLight,
        isDark = false
    )
}

private val CadenceShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

enum class ThemeModePreference {
    SYSTEM, LIGHT, DARK;

    companion object {
        fun fromRaw(raw: String?): ThemeModePreference =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SYSTEM
    }
}

@Composable
fun CadenceTheme(
    themeMode: ThemeModePreference = ThemeModePreference.SYSTEM,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeModePreference.SYSTEM -> isSystemInDarkTheme()
        ThemeModePreference.LIGHT -> false
        ThemeModePreference.DARK -> true
    }

    val colorScheme = if (useDark) DarkColorScheme else LightColorScheme
    val editorialPalette = if (useDark) {
        EditorialCardPalette(
            blush = CardTintBlushDark,
            sage = CardTintSageDark,
            sand = CardTintSandDark,
            mist = CardTintMistDark,
            indigo = CardTintIndigoDark,
            isDark = true
        )
    } else {
        EditorialCardPalette(
            blush = CardTintBlushLight,
            sage = CardTintSageLight,
            sand = CardTintSandLight,
            mist = CardTintMistLight,
            indigo = CardTintIndigoLight,
            isDark = false
        )
    }

    CompositionLocalProvider(LocalEditorialPalette provides editorialPalette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = CadenceShapes,
            content = content
        )
    }
}
