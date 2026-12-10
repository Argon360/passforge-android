package com.passforge.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.passforge.app.data.ThemeMode
import com.passforge.core.domain.ItemCategory

val ProtonViolet = Color(0xFF6D4AFF)
val ProtonVioletLight = Color(0xFFA792FF)
val CyanAurora = Color(0xFF38E2F4)
val IndigoDeep = Color(0xFF3C2FA8)
val ObsidianBg = Color(0xFF090812)
val ObsidianSurface = Color(0xFF141225)
val ObsidianSurfaceHigh = Color(0xFF1E1A33)
val DangerRed = Color(0xFFFF5C6C)
val WarningAmber = Color(0xFFFFB020)
val SuccessGreen = Color(0xFF2EE58A)

val LocalIsDarkTheme = staticCompositionLocalOf { true }

private val DarkColors = darkColorScheme(
    primary = ProtonVioletLight,
    onPrimary = Color(0xFF120B2E),
    primaryContainer = Color(0xCC3B2896),
    onPrimaryContainer = Color(0xFFEDE8FF),
    secondary = CyanAurora,
    onSecondary = Color(0xFF04222B),
    secondaryContainer = Color(0x99164A5B),
    onSecondaryContainer = Color(0xFFCFF8FF),
    background = ObsidianBg,
    onBackground = Color(0xFFF5F3FF),
    surface = ObsidianSurface,
    onSurface = Color(0xFFF5F3FF),
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = Color(0xFFC2BDD8),
    surfaceContainerLowest = Color(0xFF0D0B18),
    surfaceContainerLow = Color(0xCC151326),
    surfaceContainer = Color(0xCC1B1830),
    surfaceContainerHigh = Color(0xD9231F3D),
    surfaceContainerHighest = Color(0xE02C274B),
    outline = Color(0x45FFFFFF),
    outlineVariant = Color(0x22FFFFFF),
    error = DangerRed
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF613BFF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE7E0FF),
    onPrimaryContainer = Color(0xFF1E0D63),
    secondary = Color(0xFF008B9E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD2F5FA),
    onSecondaryContainer = Color(0xFF00323B),
    background = Color(0xFFEEF1FB),
    onBackground = Color(0xFF151322),
    surface = Color(0xFFF7F8FD),
    onSurface = Color(0xFF151322),
    surfaceVariant = Color(0xFFE3E7F7),
    onSurfaceVariant = Color(0xFF524E68),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xCCFFFFFF),
    surfaceContainer = Color(0xD9F8F9FE),
    surfaceContainerHigh = Color(0xE6F1F4FD),
    surfaceContainerHighest = Color(0xECE7ECFA),
    outline = Color(0x44635C8A),
    outlineVariant = Color(0x22635C8A),
    error = Color(0xFFD32F2F)
)

fun categoryColor(category: ItemCategory): Color = when (category) {
    ItemCategory.Login -> Color(0xFF7B5CFF)
    ItemCategory.Alias -> Color(0xFF22C7B8)
    ItemCategory.CreditCard -> Color(0xFF42A5F5)
    ItemCategory.Note -> Color(0xFFFFB72B)
    ItemCategory.Identity -> Color(0xFFF05592)
    ItemCategory.WifiNetwork -> Color(0xFF32C5FF)
    ItemCategory.SshKey -> Color(0xFF4CD97B)
    ItemCategory.Custom -> Color(0xFFC264FF)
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
    CompositionLocalProvider(LocalIsDarkTheme provides isDark) {
        MaterialTheme(
            colorScheme = if (isDark) DarkColors else LightColors,
            content = content
        )
    }
}
