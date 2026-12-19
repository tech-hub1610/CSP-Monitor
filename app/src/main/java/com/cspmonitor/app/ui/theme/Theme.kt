package com.cspmonitor.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

enum class AppThemePalette(
    val id: String,
    val label: String,
    val primary: Color,
    val deep: Color,
    val vibrant: Color,
    val accent: Color,
    val softContainer: Color,
    val surfaceTint: Color,
    val borderTint: Color
) {
    EMERALD_LUXE(
        id = "EMERALD_LUXE",
        label = "Emerald Luxe",
        primary = Color(0xFF065F46),
        deep = Color(0xFF064E3B),
        vibrant = Color(0xFF059669),
        accent = Color(0xFF10B981),
        softContainer = Color(0xFFD1FAE5),
        surfaceTint = Color(0xFFECFDF5),
        borderTint = Color(0xFFA7F3D0)
    ),
    ROYAL_SAPPHIRE(
        id = "ROYAL_SAPPHIRE",
        label = "Royal Sapphire",
        primary = Color(0xFF1E40AF),
        deep = Color(0xFF1E3A8A),
        vibrant = Color(0xFF2563EB),
        accent = Color(0xFF60A5FA),
        softContainer = Color(0xFFDBEAFE),
        surfaceTint = Color(0xFFEFF6FF),
        borderTint = Color(0xFF93C5FD)
    ),
    SOVEREIGN_GOLD(
        id = "SOVEREIGN_GOLD",
        label = "Sovereign Slate & Gold",
        primary = Color(0xFF92400E),
        deep = Color(0xFF1E293B),
        vibrant = Color(0xFFB45309),
        accent = Color(0xFFF59E0B),
        softContainer = Color(0xFFFEF3C7),
        surfaceTint = Color(0xFFFFFBEB),
        borderTint = Color(0xFFFCD34D)
    ),
    TEAL_HORIZON(
        id = "TEAL_HORIZON",
        label = "Teal Horizon",
        primary = Color(0xFF0F766E),
        deep = Color(0xFF134E4A),
        vibrant = Color(0xFF0D9488),
        accent = Color(0xFF2DD4BF),
        softContainer = Color(0xFFCCFBF1),
        surfaceTint = Color(0xFFF0FDFA),
        borderTint = Color(0xFF99F6E4)
    );

    companion object {
        fun fromId(id: String): AppThemePalette =
            entries.firstOrNull { it.id == id } ?: EMERALD_LUXE
    }
}

@Composable
fun CspMonitorTheme(
    darkTheme: Boolean = false,
    paletteId: String = "EMERALD_LUXE",
    displayScale: String = "STANDARD",
    content: @Composable () -> Unit
) {
    val palette = AppThemePalette.fromId(paletteId)
    val baseDensity = LocalDensity.current
    val multiplier = when (displayScale) {
        "COMPACT" -> 0.92f
        "COMFORTABLE" -> 1.08f
        else -> 1.0f
    }
    val tunedDensity = Density(
        density = baseDensity.density,
        fontScale = (baseDensity.fontScale * multiplier).coerceIn(0.88f, 1.25f)
    )
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.deep,
            primaryContainer = palette.primary,
            onPrimaryContainer = palette.softContainer,
            secondary = palette.vibrant,
            onSecondary = Color.White,
            secondaryContainer = DarkCard,
            onSecondaryContainer = palette.softContainer,
            tertiary = StatusInfo,
            onTertiary = Color.White,
            background = DarkBg,
            onBackground = DarkTextPrimary,
            surface = DarkSurface,
            onSurface = DarkTextPrimary,
            surfaceVariant = DarkCard,
            onSurfaceVariant = DarkTextMuted,
            outline = DarkBorder,
            outlineVariant = DarkBorder,
            error = StatusDanger,
            onError = Color.White,
            errorContainer = Color(0xFF450A0A),
            onErrorContainer = Color(0xFFFCA5A5)
        )
    } else {
        lightColorScheme(
            primary = palette.primary,
            onPrimary = Color.White,
            primaryContainer = palette.softContainer,
            onPrimaryContainer = palette.deep,
            secondary = palette.primary,
            onSecondary = Color.White,
            secondaryContainer = palette.surfaceTint,
            onSecondaryContainer = palette.deep,
            tertiary = StatusInfo,
            onTertiary = Color.White,
            background = SurfaceNeutral,
            onBackground = SlateDark,
            surface = SurfaceCard,
            onSurface = SlateDark,
            surfaceVariant = SurfaceSubtle,
            onSurfaceVariant = SlateMuted,
            outline = SlateBorder,
            outlineVariant = MinimalBorder,
            error = StatusDanger,
            onError = Color.White,
            errorContainer = StatusDangerBg,
            onErrorContainer = StatusDanger
        )
    }

    val shapes = Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(10.dp),
        medium = RoundedCornerShape(14.dp),
        large = RoundedCornerShape(18.dp),
        extraLarge = RoundedCornerShape(24.dp)
    )

    CompositionLocalProvider(LocalDensity provides tunedDensity) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CspTypography,
            shapes = shapes,
            content = content
        )
    }
}
