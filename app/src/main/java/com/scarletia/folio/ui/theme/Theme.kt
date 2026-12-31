package com.scarletia.folio.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

data class FolioColors(
    val background: Color,
    val card: Color,
    val ink: Color,
    val secondary: Color,
    val hairline: Color,
    val accent: Color,
    val chip: Color,
    val tabBar: Color,
    val overlay: Color,
)

val LightFolio = FolioColors(
    background = Color(0xFFFAF8F5),
    card = Color(0xFFFFFFFF),
    ink = Color(0xFF1C1C1E),
    secondary = Color(0xFF8E8E93),
    hairline = Color(0x1A1C1C1E),
    accent = Color(0xFFC43B4A),
    chip = Color(0xFFF2EFEA),
    tabBar = Color(0xE6FFFFFF),
    overlay = Color(0xCCFFFFFF),
)

val DarkFolio = FolioColors(
    background = Color(0xFF000000),
    card = Color(0xFF1C1C1E),
    ink = Color(0xFFF2F2F7),
    secondary = Color(0xFF8E8E93),
    hairline = Color(0x33F2F2F7),
    accent = Color(0xFFFF6B7A),
    chip = Color(0xFF2C2C2E),
    tabBar = Color(0xE61C1C1E),
    overlay = Color(0xCC1C1C1E),
)

val LocalFolioColors = staticCompositionLocalOf { LightFolio }

val SerifTitle = TextStyle(
    fontFamily = FontFamily.Serif,
    fontWeight = FontWeight.SemiBold,
    fontSize = 28.sp,
    lineHeight = 34.sp,
)

val SerifBook = TextStyle(
    fontFamily = FontFamily.Serif,
    fontWeight = FontWeight.Medium,
    fontSize = 18.sp,
    lineHeight = 24.sp,
)

@Composable
fun FolioTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val folio = if (darkTheme) DarkFolio else LightFolio
    val scheme = if (darkTheme) {
        darkColorScheme(
            primary = folio.accent,
            background = folio.background,
            surface = folio.card,
            onBackground = folio.ink,
            onSurface = folio.ink,
        )
    } else {
        lightColorScheme(
            primary = folio.accent,
            background = folio.background,
            surface = folio.card,
            onBackground = folio.ink,
            onSurface = folio.ink,
        )
    }
    CompositionLocalProvider(LocalFolioColors provides folio) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
