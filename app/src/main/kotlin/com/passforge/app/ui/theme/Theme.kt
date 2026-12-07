package com.passforge.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.passforge.app.data.ThemeMode
import com.passforge.core.domain.ItemCategory

val ProtonViolet = Color(0xFF6D4AFF)
val ProtonVioletLight = Color(0xFF9E87FF)
val ObsidianBg = Color(0xFF131218)
val ObsidianSurface = Color(0xFF1D1B24)
val ObsidianSurfaceHigh = Color(0xFF282532)
val DangerRed = Color(0xFFFF5C5C)
val WarningAmber = Color(0xFFFFB020)
val SuccessGreen = Color(0xFF2ECC71)

private val DarkColors = darkColorScheme(
    primary = ProtonVioletLight,
    onPrimary = Color(0xFF120B2E),
    primaryContainer = Color(0xFF3E299E),
    onPrimaryContainer = Color(0xFFEBE6FF),
    secondary = Color(0xFF26C6DA),
    background = ObsidianBg,
    onBackground = Color(0xFFF3F1F8),
    surface = ObsidianSurface,
    onSurface = Color(0xFFF3F1F8),
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = Color(0xFFB7B3C7),
    error = DangerRed
)

private val LightColors = lightColorScheme(
    primary = ProtonViolet,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE9E2FF),
    onPrimaryContainer = Color(0xFF210F66),
    secondary = Color(0xFF00838F),
    background = Color(0xFFF7F6FB),
    onBackground = Color(0xFF171520),
    surface = Color.White,
    onSurface = Color(0xFF171520),
    surfaceVariant = Color(0xFFECE9F5),
    onSurfaceVariant = Color(0xFF565267),
    error = Color(0xFFD32F2F)
)

fun categoryColor(category: ItemCategory): Color = when (category) {
    ItemCategory.Login -> Color(0xFF6D4AFF)
    ItemCategory.Alias -> Color(0xFF26A69A)
    ItemCategory.CreditCard -> Color(0xFF42A5F5)
    ItemCategory.Note -> Color(0xFFFFB300)
    ItemCategory.Identity -> Color(0xFFEC407A)
    ItemCategory.WifiNetwork -> Color(0xFF29B6F6)
    ItemCategory.SshKey -> Color(0xFF66BB6A)
    ItemCategory.Custom -> Color(0xFFAB47BC)
}

@Composable
fun PassForgeTheme(
    themeMode: ThemeMode = ThemeMode.Dark,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
    }
    MaterialTheme(
        colorScheme = if (isDark) DarkColors else LightColors,
        content = content
    )
}
