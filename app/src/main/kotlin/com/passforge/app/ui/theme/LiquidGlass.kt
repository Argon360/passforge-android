package com.passforge.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

val LocalGlassBackdropHaze = compositionLocalOf<HazeState?> { null }
val LocalGlassContentHaze = compositionLocalOf<HazeState?> { null }
val LocalBottomDockPadding = compositionLocalOf { 0.dp }

data class GlassNavDestination(
    val label: String,
    val icon: ImageVector
)

/**
 * Root atmospheric aurora backdrop + Haze layer orchestration so scrolling cards
 * and floating chrome refract live depth without feedback loops.
 */
@Composable
fun LiquidGlassRoot(
    modifier: Modifier = Modifier,
    bottomDockPadding: Dp = 0.dp,
    overlay: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val backdropHaze = rememberHazeState()
    val contentHaze = rememberHazeState()
    val isDark = LocalIsDarkTheme.current

    CompositionLocalProvider(
        LocalGlassBackdropHaze provides backdropHaze,
        LocalGlassContentHaze provides contentHaze,
        LocalBottomDockPadding provides bottomDockPadding
    ) {
        Box(modifier = modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(state = contentHaze)
            ) {
                LiquidGlassBackdrop(
                    isDark = isDark,
                    modifier = Modifier
                        .matchParentSize()
                        .hazeSource(state = backdropHaze)
                )
                content()
            }
            overlay?.invoke(this)
        }
    }
}

@Composable
fun LiquidGlassBackdrop(
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "aurora")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16_000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "auroraDrift"
    )

    val baseBg = if (isDark) Color(0xFF070611) else Color(0xFFEDF1FC)
    val orbViolet = if (isDark) Color(0x886D4AFF) else Color(0x55987EFF)
    val orbCyan = if (isDark) Color(0x7026D0E8) else Color(0x5575DDF4)
    val orbIndigo = if (isDark) Color(0x664A33B8) else Color(0x45B9A7FF)
    val orbMagenta = if (isDark) Color(0x42D946EF) else Color(0x38F2B8FF)

    Canvas(modifier = modifier.background(baseBg)) {
        val w = size.width
        val h = size.height

        val c1 = Offset(w * (0.14f + 0.10f * drift), h * (0.12f + 0.06f * drift))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(orbViolet, orbIndigo.copy(alpha = 0.25f), Color.Transparent),
                center = c1,
                radius = w * 0.92f
            ),
            radius = w * 0.92f,
            center = c1
        )

        val c2 = Offset(w * (0.88f - 0.12f * drift), h * (0.42f + 0.10f * drift))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(orbCyan, orbCyan.copy(alpha = 0.16f), Color.Transparent),
                center = c2,
                radius = w * 0.84f
            ),
            radius = w * 0.84f,
            center = c2
        )

        val c3 = Offset(w * (0.30f + 0.16f * drift), h * (0.86f - 0.08f * drift))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(orbMagenta, orbViolet.copy(alpha = 0.18f), Color.Transparent),
                center = c3,
                radius = w * 0.88f
            ),
            radius = w * 0.88f,
            center = c3
        )
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(22.dp),
    accentColor: Color? = null,
    useLiveBlur: Boolean = true,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val isDark = LocalIsDarkTheme.current
    val hazeState = if (useLiveBlur) LocalGlassBackdropHaze.current else null
    val interactionSource = remember { MutableInteractionSource() }

    val glassTint = when {
        isDark && accentColor != null -> Color(0xFF18152C).copy(alpha = 0.56f)
        isDark -> Color(0xFF171429).copy(alpha = 0.52f)
        accentColor != null -> Color(0xFFFFFFFF).copy(alpha = 0.72f)
        else -> Color(0xFFFFFFFF).copy(alpha = 0.66f)
    }

    val fillBrush = remember(isDark, accentColor) {
        if (isDark) {
            Brush.linearGradient(
                colors = listOf(
                    (accentColor ?: Color.White).copy(alpha = if (accentColor != null) 0.14f else 0.10f),
                    Color(0xFF1B1833).copy(alpha = 0.62f),
                    Color(0xFF110F22).copy(alpha = 0.72f)
                )
            )
        } else {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.88f),
                    (accentColor ?: Color(0xFFE7ECFB)).copy(alpha = 0.60f),
                    Color(0xFFF3F6FF).copy(alpha = 0.76f)
                )
            )
        }
    }

    val rimBrush = remember(isDark, accentColor) {
        if (isDark) {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.34f),
                    (accentColor ?: ProtonVioletLight).copy(alpha = 0.24f),
                    CyanAurora.copy(alpha = 0.12f),
                    Color.White.copy(alpha = 0.06f)
                )
            )
        } else {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.95f),
                    (accentColor ?: ProtonViolet).copy(alpha = 0.24f),
                    Color.White.copy(alpha = 0.45f)
                )
            )
        }
    }

    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (onClick != null && isPressed) 0.985f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "glassCardScale"
    )

    val glassStyle = remember(isDark, accentColor, glassTint) {
        val bgColor = if (isDark) Color(0xFF0E0C1D) else Color(0xFFEFF2FC)
        val fallbackTint = if (isDark) Color(0xD618152C) else Color(0xE0FFFFFF)
        HazeStyle(
            backgroundColor = bgColor,
            tint = HazeTint(glassTint),
            blurRadius = 20.dp,
            noiseFactor = 0.04f,
            fallbackTint = HazeTint(fallbackTint)
        )
    }

    val baseMod = modifier
        .graphicsLayer {
            scaleX = pressScale
            scaleY = pressScale
        }
        .shadow(
            elevation = if (isDark) 10.dp else 6.dp,
            shape = shape,
            ambientColor = (accentColor ?: ProtonViolet).copy(alpha = 0.18f),
            spotColor = (accentColor ?: CyanAurora).copy(alpha = 0.16f)
        )
        .clip(shape)
        .then(
            if (hazeState != null) {
                Modifier.hazeEffect(state = hazeState, style = glassStyle)
            } else {
                Modifier
            }
        )
        .background(fillBrush, shape)
        .border(width = 1.dp, brush = rimBrush, shape = shape)
        .then(
            if (onClick != null) {
                Modifier.clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick
                )
            } else {
                Modifier
            }
        )

    Box(modifier = baseMod) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Column(content = content)
        }
    }
}

@Composable
fun GlassIconOrb(
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    shape: Shape = RoundedCornerShape(14.dp)
) {
    val isDark = LocalIsDarkTheme.current
    val fill = Brush.linearGradient(
        colors = listOf(
            accent.copy(alpha = if (isDark) 0.34f else 0.22f),
            accent.copy(alpha = if (isDark) 0.14f else 0.10f)
        )
    )
    val rim = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = if (isDark) 0.42f else 0.85f),
            accent.copy(alpha = 0.35f)
        )
    )
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(fill)
            .border(1.dp, rim, shape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isDark) Color.White else accent,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
fun FloatingGlassDock(
    destinations: List<GlassNavDestination>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    val contentHaze = LocalGlassContentHaze.current
    val pillShape = RoundedCornerShape(34.dp)

    val dockTint = if (isDark) Color(0xFF141128).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.62f)
    val dockRim = remember(isDark) {
        if (isDark) {
            Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = 0.42f),
                    ProtonVioletLight.copy(alpha = 0.28f),
                    CyanAurora.copy(alpha = 0.24f),
                    Color.White.copy(alpha = 0.10f)
                )
            )
        } else {
            Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = 0.98f),
                    ProtonViolet.copy(alpha = 0.24f),
                    Color.White.copy(alpha = 0.65f)
                )
            )
        }
    }

    val dockGlassStyle = remember(isDark, dockTint) {
        val bgColor = if (isDark) Color(0xFF0A0816) else Color(0xFFF3F6FF)
        val fallbackTint = if (isDark) Color(0xE0141128) else Color(0xE6FFFFFF)
        HazeStyle(
            backgroundColor = bgColor,
            tint = HazeTint(dockTint),
            blurRadius = 26.dp,
            noiseFactor = 0.05f,
            fallbackTint = HazeTint(fallbackTint)
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.foundation.layout.BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(66.dp)
                .shadow(
                    elevation = if (isDark) 20.dp else 14.dp,
                    shape = pillShape,
                    ambientColor = ProtonViolet.copy(alpha = 0.28f),
                    spotColor = CyanAurora.copy(alpha = 0.22f)
                )
                .clip(pillShape)
                .then(
                    if (contentHaze != null) {
                        Modifier.hazeEffect(state = contentHaze, style = dockGlassStyle)
                    } else {
                        Modifier.background(dockTint, pillShape)
                    }
                )
                .background(
                    Brush.verticalGradient(
                        if (isDark) {
                            listOf(Color.White.copy(alpha = 0.08f), Color(0xFF0E0C1D).copy(alpha = 0.36f))
                        } else {
                            listOf(Color.White.copy(alpha = 0.56f), Color(0xFFEAEFFA).copy(alpha = 0.36f))
                        }
                    ),
                    pillShape
                )
                .border(1.1.dp, dockRim, pillShape)
                .padding(4.dp)
        ) {
            val slotWidth = maxWidth / destinations.size.coerceAtLeast(1)
            val indicatorOffset by animateDpAsState(
                targetValue = slotWidth * selectedIndex,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMediumLow
                ),
                label = "glassDockIndicator"
            )

            val indicatorShape = RoundedCornerShape(28.dp)
            Box(
                modifier = Modifier
                    .offset(x = indicatorOffset)
                    .size(width = slotWidth, height = 58.dp)
                    .padding(2.dp)
                    .clip(indicatorShape)
                    .background(
                        Brush.linearGradient(
                            if (isDark) {
                                listOf(
                                    ProtonVioletLight.copy(alpha = 0.36f),
                                    CyanAurora.copy(alpha = 0.22f)
                                )
                            } else {
                                listOf(
                                    ProtonViolet.copy(alpha = 0.18f),
                                    CyanAurora.copy(alpha = 0.16f)
                                )
                            }
                        )
                    )
                    .border(
                        width = 0.9.dp,
                        brush = Brush.linearGradient(
                            listOf(
                                Color.White.copy(alpha = if (isDark) 0.45f else 0.90f),
                                Color.Transparent
                            )
                        ),
                        shape = indicatorShape
                    )
            )

            Row(modifier = Modifier.fillMaxSize()) {
                destinations.forEachIndexed { idx, dest ->
                    val selected = idx == selectedIndex
                    val tintColor by animateColorAsState(
                        targetValue = when {
                            selected && isDark -> Color.White
                            selected -> ProtonViolet
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        label = "dockItemTint"
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(indicatorShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onSelect(idx) }
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = dest.icon,
                            contentDescription = null,
                            tint = tintColor,
                            modifier = Modifier.size(21.dp)
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = dest.label,
                            color = tintColor,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FloatingGlassFab(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    val shape = RoundedCornerShape(20.dp)
    val rim = Brush.linearGradient(
        listOf(
            Color.White.copy(alpha = if (isDark) 0.55f else 0.90f),
            CyanAurora.copy(alpha = 0.45f)
        )
    )
    Box(
        modifier = modifier
            .size(58.dp)
            .shadow(
                elevation = 16.dp,
                shape = shape,
                ambientColor = ProtonViolet.copy(alpha = 0.45f),
                spotColor = CyanAurora.copy(alpha = 0.40f)
            )
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(ProtonViolet, Color(0xFF4F46E5), Color(0xFF1BB7D4))
                ),
                shape
            )
            .border(1.2.dp, rim, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(26.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun glassTopAppBarColors(): TopAppBarColors = TopAppBarDefaults.topAppBarColors(
    containerColor = Color.Transparent,
    scrolledContainerColor = Color.Transparent,
    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
    titleContentColor = MaterialTheme.colorScheme.onSurface,
    actionIconContentColor = MaterialTheme.colorScheme.onSurface
)

@Composable
fun glassTextFieldColors(): TextFieldColors {
    val isDark = LocalIsDarkTheme.current
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = if (isDark) Color(0x661E1A35) else Color(0xCCFFFFFF),
        unfocusedContainerColor = if (isDark) Color(0x4D171429) else Color(0x99FFFFFF),
        disabledContainerColor = if (isDark) Color(0x33171429) else Color(0x66FFFFFF),
        focusedBorderColor = if (isDark) CyanAurora.copy(alpha = 0.72f) else ProtonViolet.copy(alpha = 0.75f),
        unfocusedBorderColor = if (isDark) Color.White.copy(alpha = 0.22f) else Color(0x38585080)
    )
}

@Composable
fun glassChipColors(): SelectableChipColors {
    val isDark = LocalIsDarkTheme.current
    return FilterChipDefaults.filterChipColors(
        containerColor = if (isDark) Color(0x551B1830) else Color(0xA6FFFFFF),
        selectedContainerColor = if (isDark) ProtonVioletLight.copy(alpha = 0.28f) else ProtonViolet.copy(alpha = 0.18f),
        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        selectedLabelColor = if (isDark) Color.White else ProtonViolet
    )
}

@Composable
fun GlassBanner(
    text: String,
    accent: Color = MaterialTheme.colorScheme.secondary,
    modifier: Modifier = Modifier
) {
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        accentColor = accent,
        useLiveBlur = false
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
