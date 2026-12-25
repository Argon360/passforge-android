package com.passforge.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.passforge.app.data.ThemeMode
import com.passforge.app.data.ThemePalette
import com.passforge.app.data.UiStyle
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

val TesseractCore = Color(0xFFE0FAFF)
val TesseractCyan = Color(0xFF5CE8FF)
val TesseractBlue = Color(0xFF2D9CFF)
val TesseractVoid = Color(0xFF030712)
val TesseractSurface = Color(0xFF0B152B)
val TesseractSurfaceHigh = Color(0xFF11203D)
val TesseractSurfaceHighest = Color(0xFF182C52)

val LocalIsDarkTheme = staticCompositionLocalOf { true }
val LocalUiStyle = staticCompositionLocalOf { UiStyle.LiquidGlass }
val LocalThemePalette = staticCompositionLocalOf { ThemePalette.Tesseract }

private fun buildDarkPaletteScheme(
    primary: Color,
    secondary: Color,
    primaryContainer: Color,
    secondaryContainer: Color,
    bg: Color = Color(0xFF090812),
    surface: Color = Color(0xFF141224),
    surfaceHigh: Color = Color(0xFF221E38),
    surfaceHighest: Color = Color(0xFF2C2747)
): ColorScheme = darkColorScheme(
    primary = primary,
    onPrimary = Color(0xFF0E0824),
    primaryContainer = primaryContainer,
    onPrimaryContainer = Color(0xFFF3EEFF),
    secondary = secondary,
    onSecondary = Color(0xFF042029),
    secondaryContainer = secondaryContainer,
    onSecondaryContainer = Color(0xFFE0FAFF),
    background = bg,
    onBackground = Color(0xFFF5F3FF),
    surface = surface,
    onSurface = Color(0xFFF5F3FF),
    surfaceVariant = surfaceHigh,
    onSurfaceVariant = Color(0xFFC9C4DF),
    surfaceContainerLowest = Color(0xFF070610),
    surfaceContainerLow = Color(0xFF121020),
    surfaceContainer = surface,
    surfaceContainerHigh = surfaceHigh,
    surfaceContainerHighest = surfaceHighest,
    outline = Color(0x4DFFFFFF),
    outlineVariant = Color(0x29FFFFFF),
    error = DangerRed,
    onError = Color(0xFF2B0007)
)

private fun buildLightPaletteScheme(
    primary: Color,
    secondary: Color,
    primaryContainer: Color,
    secondaryContainer: Color,
    bg: Color = Color(0xFFEEF2FC),
    surface: Color = Color(0xFFF9FAFF),
    surfaceHigh: Color = Color(0xFFEAEFFA),
    surfaceHighest: Color = Color(0xFFDFE6F7)
): ColorScheme = lightColorScheme(
    primary = primary,
    onPrimary = Color.White,
    primaryContainer = primaryContainer,
    onPrimaryContainer = Color(0xFF1A0E4D),
    secondary = secondary,
    onSecondary = Color.White,
    secondaryContainer = secondaryContainer,
    onSecondaryContainer = Color(0xFF002B36),
    background = bg,
    onBackground = Color(0xFF131120),
    surface = surface,
    onSurface = Color(0xFF131120),
    surfaceVariant = Color(0xFFE3E7F6),
    onSurfaceVariant = Color(0xFF4D4964),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF4F6FD),
    surfaceContainer = surface,
    surfaceContainerHigh = surfaceHigh,
    surfaceContainerHighest = surfaceHighest,
    outline = Color(0x4A585080),
    outlineVariant = Color(0x28585080),
    error = Color(0xFFD32F2F),
    onError = Color.White
)

fun palettePreviewColor(palette: ThemePalette): Color = when (palette) {
    ThemePalette.Tesseract -> Color(0xFF38DCFF)
    ThemePalette.AuroraViolet -> Color(0xFF7B5CFF)
    ThemePalette.MaterialHue3 -> Color(0xFF8E9EFF)
    ThemePalette.CobaltIce -> Color(0xFF3B82F6)
    ThemePalette.EmeraldJade -> Color(0xFF10B981)
    ThemePalette.CrimsonEmber -> Color(0xFFF43F5E)
    ThemePalette.MonochromeSlate -> Color(0xFF94A3B8)
}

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

private val ExpressiveTypography = Typography(
    headlineLarge = TextStyle(
        fontSize = 30.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.4).sp
    ),
    headlineMedium = TextStyle(
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.25).sp
    ),
    titleLarge = TextStyle(
        fontSize = 21.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.Bold
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.2.sp
    )
)

@Composable
fun PassForgeTheme(
    themeMode: ThemeMode = ThemeMode.Dark,
    uiStyle: UiStyle = UiStyle.LiquidGlass,
    themePalette: ThemePalette = ThemePalette.Tesseract,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val isDark = when (themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
    }

    val colorScheme = when (themePalette) {
        ThemePalette.Tesseract -> if (isDark) {
            darkColorScheme(
                primary = TesseractCyan,
                onPrimary = Color(0xFF021320),
                primaryContainer = Color(0xFF0C3357),
                onPrimaryContainer = TesseractCore,
                secondary = TesseractBlue,
                onSecondary = Color(0xFF021226),
                secondaryContainer = Color(0xFF082442),
                onSecondaryContainer = Color(0xFFC2EFFF),
                background = TesseractVoid,
                onBackground = Color(0xFFEBF8FF),
                surface = TesseractSurface,
                onSurface = Color(0xFFEBF8FF),
                surfaceVariant = TesseractSurfaceHigh,
                onSurfaceVariant = Color(0xFF8EB3CC),
                surfaceContainerLowest = Color(0xFF02050D),
                surfaceContainerLow = Color(0xFF070E1F),
                surfaceContainer = TesseractSurface,
                surfaceContainerHigh = TesseractSurfaceHigh,
                surfaceContainerHighest = TesseractSurfaceHighest,
                outline = Color(0x664CE0FF),
                outlineVariant = Color(0x3838BDF8),
                error = DangerRed,
                onError = Color(0xFF2B0007)
            )
        } else {
            lightColorScheme(
                primary = Color(0xFF0068B8),
                onPrimary = Color.White,
                primaryContainer = Color(0xFFC8ECFF),
                onPrimaryContainer = Color(0xFF002B4D),
                secondary = Color(0xFF0093C4),
                onSecondary = Color.White,
                secondaryContainer = Color(0xFFD4F3FF),
                onSecondaryContainer = Color(0xFF003147),
                background = Color(0xFFECF6FF),
                onBackground = Color(0xFF06182A),
                surface = Color(0xFFE8F4FE),
                onSurface = Color(0xFF06182A),
                surfaceVariant = Color(0xFFD4E9FA),
                onSurfaceVariant = Color(0xFF3A5A75),
                surfaceContainerLowest = Color.White,
                surfaceContainerLow = Color(0xFFF2F9FF),
                surfaceContainer = Color(0xFFE8F4FE),
                surfaceContainerHigh = Color(0xFFDBEEFC),
                surfaceContainerHighest = Color(0xFFCBE4FA),
                outline = Color(0x520077C2),
                outlineVariant = Color(0x2B0077C2),
                error = Color(0xFFD32F2F),
                onError = Color.White
            )
        }
        ThemePalette.MaterialHue3 -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else {
                if (isDark) {
                    buildDarkPaletteScheme(
                        primary = Color(0xFFB5BFFF),
                        secondary = Color(0xFF8ADBF2),
                        primaryContainer = Color(0xFF333D75),
                        secondaryContainer = Color(0xFF164A5B),
                        bg = Color(0xFF0B0E17),
                        surface = Color(0xFF131824),
                        surfaceHigh = Color(0xFF1E2538),
                        surfaceHighest = Color(0xFF28314A)
                    )
                } else {
                    buildLightPaletteScheme(
                        primary = Color(0xFF4255BD),
                        secondary = Color(0xFF007A8C),
                        primaryContainer = Color(0xFFDDE3FF),
                        secondaryContainer = Color(0xFFCDEFF7),
                        bg = Color(0xFFF0F3FC),
                        surface = Color(0xFFFAFBFD)
                    )
                }
            }
        }
        ThemePalette.AuroraViolet -> if (isDark) {
            buildDarkPaletteScheme(
                primary = ProtonVioletLight,
                secondary = CyanAurora,
                primaryContainer = Color(0xFF3E299E),
                secondaryContainer = Color(0xFF124657)
            )
        } else {
            buildLightPaletteScheme(
                primary = Color(0xFF613BFF),
                secondary = Color(0xFF008B9E),
                primaryContainer = Color(0xFFE7E0FF),
                secondaryContainer = Color(0xFFD2F5FA)
            )
        }
        ThemePalette.CobaltIce -> if (isDark) {
            buildDarkPaletteScheme(
                primary = Color(0xFF7CB4FF),
                secondary = Color(0xFF2BE2F7),
                primaryContainer = Color(0xFF1D468C),
                secondaryContainer = Color(0xFF0D4E5E),
                bg = Color(0xFF070B14),
                surface = Color(0xFF101728),
                surfaceHigh = Color(0xFF1A2540),
                surfaceHighest = Color(0xFF223052)
            )
        } else {
            buildLightPaletteScheme(
                primary = Color(0xFF2563EB),
                secondary = Color(0xFF0891B2),
                primaryContainer = Color(0xFFDBEAFE),
                secondaryContainer = Color(0xFFCFFAFE),
                bg = Color(0xFFEEF4FE),
                surface = Color(0xFFF8FAFF)
            )
        }
        ThemePalette.EmeraldJade -> if (isDark) {
            buildDarkPaletteScheme(
                primary = Color(0xFF56EEAD),
                secondary = Color(0xFF5CE1E6),
                primaryContainer = Color(0xFF0F573B),
                secondaryContainer = Color(0xFF134E52),
                bg = Color(0xFF06110D),
                surface = Color(0xFF0E1D17),
                surfaceHigh = Color(0xFF172E25),
                surfaceHighest = Color(0xFF1F3D31)
            )
        } else {
            buildLightPaletteScheme(
                primary = Color(0xFF059669),
                secondary = Color(0xFF0D9488),
                primaryContainer = Color(0xFFD1FAE5),
                secondaryContainer = Color(0xFFCCFBF1),
                bg = Color(0xFFECF8F3),
                surface = Color(0xFFF7FCFA)
            )
        }
        ThemePalette.CrimsonEmber -> if (isDark) {
            buildDarkPaletteScheme(
                primary = Color(0xFFFF8599),
                secondary = Color(0xFFFFB266),
                primaryContainer = Color(0xFF6B1E32),
                secondaryContainer = Color(0xFF5E3A17),
                bg = Color(0xFF13080D),
                surface = Color(0xFF211017),
                surfaceHigh = Color(0xFF331924),
                surfaceHighest = Color(0xFF42212E)
            )
        } else {
            buildLightPaletteScheme(
                primary = Color(0xFFE11D48),
                secondary = Color(0xFFD97706),
                primaryContainer = Color(0xFFFFE4E6),
                secondaryContainer = Color(0xFFFEF3C7),
                bg = Color(0xFFFDF0F3),
                surface = Color(0xFFFFF8FA)
            )
        }
        ThemePalette.MonochromeSlate -> if (isDark) {
            buildDarkPaletteScheme(
                primary = Color(0xFFE2E8F0),
                secondary = Color(0xFF94A3B8),
                primaryContainer = Color(0xFF334155),
                secondaryContainer = Color(0xFF1E293B),
                bg = Color(0xFF090B0E),
                surface = Color(0xFF13171E),
                surfaceHigh = Color(0xFF1E242E),
                surfaceHighest = Color(0xFF28303D)
            )
        } else {
            buildLightPaletteScheme(
                primary = Color(0xFF1E293B),
                secondary = Color(0xFF475569),
                primaryContainer = Color(0xFFE2E8F0),
                secondaryContainer = Color(0xFFF1F5F9),
                bg = Color(0xFFF1F5F9),
                surface = Color(0xFFF8FAFC)
            )
        }
    }

    CompositionLocalProvider(
        LocalIsDarkTheme provides isDark,
        LocalUiStyle provides uiStyle,
        LocalThemePalette provides themePalette
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ExpressiveTypography
        ) {
            CompositionLocalProvider(
                LocalContentColor provides colorScheme.onBackground,
                content = content
            )
        }
    }
}
