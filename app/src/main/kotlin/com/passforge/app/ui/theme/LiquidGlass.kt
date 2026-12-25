package com.passforge.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.passforge.app.data.ThemePalette
import com.passforge.app.data.UiStyle
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

val LocalGlassBackdropHaze = compositionLocalOf<HazeState?> { null }
val LocalGlassContentHaze = compositionLocalOf<HazeState?> { null }
val LocalBottomDockPadding = compositionLocalOf { 0.dp }

data class GlassNavDestination(
    val label: String,
    val icon: ImageVector
)

/**
 * Root backdrop + Haze orchestration adapting cleanly across Liquid Glass,
 * Android 18 Expressive, and Minimal Flat UI styles.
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
    val uiStyle = LocalUiStyle.current

    CompositionLocalProvider(
        LocalGlassBackdropHaze provides backdropHaze,
        LocalGlassContentHaze provides contentHaze,
        LocalBottomDockPadding provides bottomDockPadding,
        LocalContentColor provides MaterialTheme.colorScheme.onBackground
    ) {
        Box(modifier = modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(state = contentHaze)
            ) {
                PassForgeBackdrop(
                    isDark = isDark,
                    uiStyle = uiStyle,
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

private val TESSERACT_VERTICES: List<FloatArray> = buildList {
    for (x in intArrayOf(-1, 1)) {
        for (y in intArrayOf(-1, 1)) {
            for (z in intArrayOf(-1, 1)) {
                for (w in intArrayOf(-1, 1)) {
                    add(floatArrayOf(x.toFloat(), y.toFloat(), z.toFloat(), w.toFloat()))
                }
            }
        }
    }
}

private val TESSERACT_EDGES: List<Pair<Int, Int>> = buildList {
    for (i in TESSERACT_VERTICES.indices) {
        for (j in i + 1 until TESSERACT_VERTICES.size) {
            val a = TESSERACT_VERTICES[i]
            val b = TESSERACT_VERTICES[j]
            var diff = 0
            for (k in 0..3) if (a[k] != b[k]) diff++
            if (diff == 1) add(i to j)
        }
    }
}

private fun DrawScope.drawTesseractHypercube(
    center: Offset,
    radius: Float,
    angleXW: Float,
    angleZW: Float,
    coreColor: Color,
    edgeColor: Color,
    deepColor: Color,
    alphaScale: Float,
    strokeWidthPx: Float
) {
    val cosXW = cos(angleXW)
    val sinXW = sin(angleXW)
    val cosZW = cos(angleZW)
    val sinZW = sin(angleZW)
    // Gentle fixed tilt so both inner and outer cubes always read clearly in 3D space
    val cosY = cos(0.55f)
    val sinY = sin(0.55f)
    val cosX = cos(0.38f)
    val sinX = sin(0.38f)

    val projected = Array(16) { Offset.Zero }
    val depths = FloatArray(16)

    for (i in TESSERACT_VERTICES.indices) {
        val v = TESSERACT_VERTICES[i]
        // 4D rotation in XW plane
        val x1 = v[0] * cosXW - v[3] * sinXW
        val w1 = v[0] * sinXW + v[3] * cosXW
        val y1 = v[1]
        val z1 = v[2]

        // 4D rotation in ZW plane
        val z2 = z1 * cosZW - w1 * sinZW
        val w2 = z1 * sinZW + w1 * cosZW

        // Perspective 4D -> 3D
        val persp4 = 1f / (3.2f - w2)
        val x3 = x1 * persp4
        val y3 = y1 * persp4
        val z3 = z2 * persp4

        // Fixed 3D tilt (Y then X)
        val rx = x3 * cosY + z3 * sinY
        val rz = -x3 * sinY + z3 * cosY
        val ry = y3 * cosX - rz * sinX
        val rz2 = y3 * sinX + rz * cosX

        val persp3 = 1f / (2.6f - rz2)
        projected[i] = Offset(
            center.x + rx * persp3 * radius * 3.0f,
            center.y + ry * persp3 * radius * 3.0f
        )
        depths[i] = ((w2 + 1.5f) / 3f).coerceIn(0f, 1f)
    }

    // Sort edges back-to-front by average depth for subtle refractive layering
    val sortedEdges = TESSERACT_EDGES.sortedBy { (a, b) -> (depths[a] + depths[b]) * 0.5f }
    for ((a, b) in sortedEdges) {
        val depth = (depths[a] + depths[b]) * 0.5f
        val edgeAlpha = (0.28f + 0.72f * depth) * alphaScale
        val color = if (depth > 0.62f) edgeColor else deepColor
        drawLine(
            color = color.copy(alpha = edgeAlpha),
            start = projected[a],
            end = projected[b],
            strokeWidth = strokeWidthPx * (0.75f + 0.55f * depth),
            cap = StrokeCap.Round
        )
    }

    // Incandescent corner vertices
    for (i in projected.indices) {
        val d = depths[i]
        drawCircle(
            color = coreColor.copy(alpha = (0.25f + 0.75f * d) * alphaScale),
            radius = strokeWidthPx * (1.2f + 1.1f * d),
            center = projected[i]
        )
    }
}

/**
 * Compact geometric Tesseract icon mark for Settings / previews.
 */
@Composable
fun TesseractGlyph(
    modifier: Modifier = Modifier,
    isDark: Boolean = LocalIsDarkTheme.current
) {
    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension * 0.44f
        val core = if (isDark) TesseractCore else Color(0xFF005AA3)
        val edge = if (isDark) TesseractCyan else Color(0xFF0077C2)
        val deep = if (isDark) TesseractBlue else Color(0xFF0099D6)

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(edge.copy(alpha = if (isDark) 0.55f else 0.30f), Color.Transparent),
                center = center,
                radius = size.minDimension * 0.56f
            ),
            radius = size.minDimension * 0.56f,
            center = center
        )
        drawTesseractHypercube(
            center = center,
            radius = r,
            angleXW = 0.52f,
            angleZW = 0.34f,
            coreColor = core,
            edgeColor = edge,
            deepColor = deep,
            alphaScale = 0.95f,
            strokeWidthPx = (size.minDimension * 0.048f).coerceAtLeast(1.1f)
        )
    }
}

@Composable
fun PassForgeBackdrop(
    isDark: Boolean,
    uiStyle: UiStyle,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val baseBg = MaterialTheme.colorScheme.background
    val palette = LocalThemePalette.current

    if (palette == ThemePalette.Tesseract) {
        when (uiStyle) {
            UiStyle.Minimal -> {
                Box(modifier = modifier.background(baseBg))
            }
            UiStyle.Android18 -> {
                val topGlow = primary.copy(alpha = if (isDark) 0.16f else 0.10f)
                val midGlow = secondary.copy(alpha = if (isDark) 0.07f else 0.05f)
                Canvas(
                    modifier = modifier
                        .background(baseBg)
                        .background(Brush.verticalGradient(listOf(topGlow, midGlow, Color.Transparent)))
                ) {
                    val center = Offset(size.width * 0.78f, size.height * 0.18f)
                    drawTesseractHypercube(
                        center = center,
                        radius = size.minDimension * 0.28f,
                        angleXW = 0.48f,
                        angleZW = 0.28f,
                        coreColor = if (isDark) TesseractCore else primary,
                        edgeColor = primary,
                        deepColor = secondary,
                        alphaScale = if (isDark) 0.16f else 0.10f,
                        strokeWidthPx = 1.4.dp.toPx()
                    )
                }
            }
            UiStyle.LiquidGlass -> {
                val transition = rememberInfiniteTransition(label = "tesseract")
                val spin by transition.animateFloat(
                    initialValue = 0f,
                    targetValue = (2.0 * PI).toFloat(),
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 36_000, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart
                    ),
                    label = "tesseractSpin"
                )
                val pulse by transition.animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 7_500, easing = FastOutSlowInEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "tesseractPulse"
                )

                val coreGlow = (if (isDark) TesseractCore else Color(0xFFFFFFFF)).copy(alpha = if (isDark) 0.18f + 0.06f * pulse else 0.55f)
                val cyanHalo = (if (isDark) TesseractCyan else primary).copy(alpha = if (isDark) 0.30f + 0.08f * pulse else 0.18f)
                val deepMist = (if (isDark) TesseractBlue else secondary).copy(alpha = if (isDark) 0.26f else 0.14f)

                Canvas(modifier = modifier.background(baseBg)) {
                    val w = size.width
                    val h = size.height
                    val cubeCenter = Offset(w * 0.5f, h * 0.30f)

                    // Space Stone incandescent energy core behind the hypercube
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(coreGlow, cyanHalo, deepMist.copy(alpha = deepMist.alpha * 0.5f), Color.Transparent),
                            center = cubeCenter,
                            radius = w * (0.78f + 0.08f * pulse)
                        ),
                        radius = w * (0.78f + 0.08f * pulse),
                        center = cubeCenter
                    )

                    // Secondary deep-space refraction glow at bottom corner
                    val lowerCenter = Offset(w * (0.18f + 0.08f * pulse), h * 0.88f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(deepMist, Color.Transparent),
                            center = lowerCenter,
                            radius = w * 0.85f
                        ),
                        radius = w * 0.85f,
                        center = lowerCenter
                    )

                    // Rotating 4D Tesseract hypercube wireframe
                    drawTesseractHypercube(
                        center = cubeCenter,
                        radius = size.minDimension * 0.40f,
                        angleXW = spin,
                        angleZW = spin * 0.5f + 0.35f,
                        coreColor = if (isDark) TesseractCore else primary,
                        edgeColor = if (isDark) TesseractCyan else primary,
                        deepColor = if (isDark) TesseractBlue else secondary,
                        alphaScale = if (isDark) 0.26f else 0.16f,
                        strokeWidthPx = 1.4.dp.toPx()
                    )
                }
            }
        }
        return
    }

    when (uiStyle) {
        UiStyle.Minimal -> {
            Box(modifier = modifier.background(baseBg))
        }
        UiStyle.Android18 -> {
            val topTint = if (isDark) primary.copy(alpha = 0.14f) else primary.copy(alpha = 0.10f)
            val midTint = if (isDark) secondary.copy(alpha = 0.06f) else secondary.copy(alpha = 0.06f)
            Box(
                modifier = modifier
                    .background(baseBg)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(topTint, midTint, Color.Transparent)
                        )
                    )
            )
        }
        UiStyle.LiquidGlass -> {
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

            val orb1 = primary.copy(alpha = if (isDark) 0.42f else 0.28f)
            val orb2 = secondary.copy(alpha = if (isDark) 0.36f else 0.24f)
            val orb3 = MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDark) 0.44f else 0.32f)

            Canvas(modifier = modifier.background(baseBg)) {
                val w = size.width
                val h = size.height

                val c1 = Offset(w * (0.14f + 0.10f * drift), h * (0.12f + 0.06f * drift))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(orb1, orb3.copy(alpha = 0.18f), Color.Transparent),
                        center = c1,
                        radius = w * 0.92f
                    ),
                    radius = w * 0.92f,
                    center = c1
                )

                val c2 = Offset(w * (0.88f - 0.12f * drift), h * (0.42f + 0.10f * drift))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(orb2, orb2.copy(alpha = 0.12f), Color.Transparent),
                        center = c2,
                        radius = w * 0.84f
                    ),
                    radius = w * 0.84f,
                    center = c2
                )

                val c3 = Offset(w * (0.30f + 0.16f * drift), h * (0.86f - 0.08f * drift))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(orb3, orb1.copy(alpha = 0.14f), Color.Transparent),
                        center = c3,
                        radius = w * 0.88f
                    ),
                    radius = w * 0.88f,
                    center = c3
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape? = null,
    accentColor: Color? = null,
    useLiveBlur: Boolean = true,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val isDark = LocalIsDarkTheme.current
    val uiStyle = LocalUiStyle.current
    val isTesseract = LocalThemePalette.current == ThemePalette.Tesseract
    val hazeState = LocalGlassBackdropHaze.current
    val interactionSource = remember { MutableInteractionSource() }
    val resolvedShape = shape ?: when {
        isTesseract && uiStyle == UiStyle.LiquidGlass -> RoundedCornerShape(14.dp)
        isTesseract && uiStyle == UiStyle.Android18 -> RoundedCornerShape(18.dp)
        isTesseract -> RoundedCornerShape(10.dp)
        uiStyle == UiStyle.Android18 -> RoundedCornerShape(28.dp)
        uiStyle == UiStyle.LiquidGlass -> RoundedCornerShape(22.dp)
        else -> RoundedCornerShape(16.dp)
    }

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val surfaceHigh = MaterialTheme.colorScheme.surfaceContainerHigh
    val surfaceLow = MaterialTheme.colorScheme.surfaceContainerLow
    val outlineVar = MaterialTheme.colorScheme.outlineVariant

    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (onClick != null && isPressed) 0.985f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "glassCardScale"
    )

    val fillBrush = remember(isDark, uiStyle, isTesseract, accentColor, surfaceHigh, surfaceLow) {
        when (uiStyle) {
            UiStyle.LiquidGlass -> if (isDark) {
                if (isTesseract) {
                    Brush.linearGradient(
                        colors = listOf(
                            (accentColor ?: TesseractCyan).copy(alpha = if (accentColor != null) 0.10f else 0.08f),
                            surfaceHigh.copy(alpha = 0.78f),
                            surfaceLow.copy(alpha = 0.92f)
                        )
                    )
                } else {
                    Brush.linearGradient(
                        colors = listOf(
                            (accentColor ?: Color.White).copy(alpha = if (accentColor != null) 0.08f else 0.06f),
                            surfaceHigh.copy(alpha = 0.80f),
                            surfaceLow.copy(alpha = 0.90f)
                        )
                    )
                }
            } else {
                Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.94f),
                        (accentColor ?: surfaceHigh).copy(alpha = if (accentColor != null) 0.08f else 0.74f),
                        Color.White.copy(alpha = 0.86f)
                    )
                )
            }
            UiStyle.Android18 -> {
                Brush.verticalGradient(
                    colors = listOf(
                        surfaceHigh,
                        surfaceLow
                    )
                )
            }
            UiStyle.Minimal -> Brush.verticalGradient(listOf(surfaceLow, surfaceLow))
        }
    }

    val rimBrush = remember(isDark, uiStyle, isTesseract, accentColor, primary, secondary, outlineVar) {
        when (uiStyle) {
            UiStyle.LiquidGlass -> if (isDark) {
                if (isTesseract) {
                    Brush.linearGradient(
                        colors = listOf(
                            TesseractCore.copy(alpha = 0.42f),
                            primary.copy(alpha = 0.34f),
                            secondary.copy(alpha = 0.16f),
                            Color.Transparent
                        )
                    )
                } else {
                    Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.20f),
                            outlineVar.copy(alpha = 0.55f),
                            Color.White.copy(alpha = 0.06f)
                        )
                    )
                }
            } else {
                if (isTesseract) {
                    Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.96f),
                            primary.copy(alpha = 0.32f),
                            secondary.copy(alpha = 0.18f)
                        )
                    )
                } else {
                    Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.88f),
                            outlineVar.copy(alpha = 0.55f),
                            Color.White.copy(alpha = 0.45f)
                        )
                    )
                }
            }
            UiStyle.Android18 -> Brush.linearGradient(
                listOf(
                    if (isTesseract) primary.copy(alpha = 0.30f) else outlineVar.copy(alpha = 0.75f),
                    outlineVar.copy(alpha = 0.45f)
                )
            )
            UiStyle.Minimal -> Brush.linearGradient(
                listOf(
                    outlineVar,
                    outlineVar
                )
            )
        }
    }

    val glassStyle = remember(isDark, surfaceLow, surfaceHigh, uiStyle) {
        HazeStyle(
            backgroundColor = surfaceLow,
            tint = HazeTint(surfaceHigh.copy(alpha = if (isDark) 0.45f else 0.65f)),
            blurRadius = 20.dp,
            noiseFactor = 0.03f,
            fallbackTint = if (uiStyle == UiStyle.LiquidGlass) {
                HazeTint(surfaceHigh.copy(alpha = if (isDark) 0.85f else 0.90f))
            } else {
                HazeTint.Unspecified
            }
        )
    }

    val elevation = when (uiStyle) {
        UiStyle.LiquidGlass -> if (isDark) 4.dp else 3.dp
        UiStyle.Android18 -> if (isDark) 2.dp else 1.dp
        UiStyle.Minimal -> 0.dp
    }

    val baseMod = modifier
        .graphicsLayer {
            scaleX = pressScale
            scaleY = pressScale
        }
        .shadow(
            elevation = elevation,
            shape = resolvedShape,
            ambientColor = (accentColor ?: primary).copy(alpha = 0.16f),
            spotColor = (accentColor ?: secondary).copy(alpha = 0.16f)
        )
        .clip(resolvedShape)
        .then(
            if (hazeState != null) {
                Modifier.hazeEffect(state = hazeState, style = glassStyle) {
                    blurEnabled = useLiveBlur && uiStyle == UiStyle.LiquidGlass
                }
            } else {
                Modifier
            }
        )
        .background(fillBrush, resolvedShape)
        .then(
            if (uiStyle == UiStyle.Android18 && accentColor != null) {
                Modifier.background(accentColor.copy(alpha = if (isDark) 0.07f else 0.04f), resolvedShape)
            } else {
                Modifier
            }
        )
        .border(width = 1.dp, brush = rimBrush, shape = resolvedShape)
        .then(
            when {
                onLongClick != null -> Modifier.combinedClickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = { onClick?.invoke() },
                    onLongClick = onLongClick
                )
                onClick != null -> Modifier.clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick
                )
                else -> Modifier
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
    val uiStyle = LocalUiStyle.current
    val isTesseract = LocalThemePalette.current == ThemePalette.Tesseract
    val resolvedShape = if (isTesseract && shape == RoundedCornerShape(14.dp)) RoundedCornerShape(10.dp) else shape
    val fill = Brush.linearGradient(
        colors = listOf(
            accent.copy(alpha = if (isDark) 0.36f else 0.22f),
            accent.copy(alpha = if (isDark) 0.16f else 0.10f)
        )
    )
    val rim = Brush.linearGradient(
        colors = listOf(
            (if (isTesseract && isDark) TesseractCore else Color.White).copy(alpha = if (isDark && uiStyle == UiStyle.LiquidGlass) 0.48f else 0.72f),
            accent.copy(alpha = if (isTesseract) 0.48f else 0.35f)
        )
    )
    Box(
        modifier = modifier
            .size(size)
            .clip(resolvedShape)
            .background(fill)
            .border(1.dp, rim, resolvedShape),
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
    val uiStyle = LocalUiStyle.current
    val isTesseract = LocalThemePalette.current == ThemePalette.Tesseract
    val contentHaze = LocalGlassContentHaze.current
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val outlineVar = MaterialTheme.colorScheme.outlineVariant
    val pillShape = when {
        isTesseract -> RoundedCornerShape(20.dp)
        uiStyle == UiStyle.Minimal -> RoundedCornerShape(20.dp)
        else -> RoundedCornerShape(34.dp)
    }

    val dockSurface = when (uiStyle) {
        UiStyle.LiquidGlass -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.62f else 0.72f)
        UiStyle.Android18 -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.96f)
        UiStyle.Minimal -> MaterialTheme.colorScheme.surfaceContainer
    }
    val dockRim = remember(isDark, uiStyle, isTesseract, primary, secondary, outlineVar) {
        when (uiStyle) {
            UiStyle.LiquidGlass -> if (isDark) {
                Brush.linearGradient(
                    listOf(
                        (if (isTesseract) TesseractCore else Color.White).copy(alpha = if (isTesseract) 0.50f else 0.42f),
                        primary.copy(alpha = if (isTesseract) 0.38f else 0.30f),
                        secondary.copy(alpha = 0.24f),
                        Color.White.copy(alpha = 0.12f)
                    )
                )
            } else {
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.98f),
                        primary.copy(alpha = 0.24f),
                        Color.White.copy(alpha = 0.70f)
                    )
                )
            }
            UiStyle.Android18 -> Brush.linearGradient(
                listOf(primary.copy(alpha = 0.25f), outlineVar)
            )
            UiStyle.Minimal -> Brush.linearGradient(
                listOf(outlineVar, outlineVar)
            )
        }
    }

    val surfaceLowest = MaterialTheme.colorScheme.surfaceContainerLowest
    val dockGlassStyle = remember(isDark, dockSurface, uiStyle, surfaceLowest) {
        val bgColor = if (isDark) surfaceLowest else Color(0xFFF3F8FF)
        HazeStyle(
            backgroundColor = bgColor,
            tint = HazeTint(dockSurface),
            blurRadius = 26.dp,
            noiseFactor = 0.05f,
            fallbackTint = if (uiStyle == UiStyle.LiquidGlass) {
                HazeTint(dockSurface.copy(alpha = 0.92f))
            } else {
                HazeTint.Unspecified
            }
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(66.dp)
                .shadow(
                    elevation = if (uiStyle == UiStyle.Minimal) 4.dp else 18.dp,
                    shape = pillShape,
                    ambientColor = primary.copy(alpha = 0.25f),
                    spotColor = secondary.copy(alpha = 0.22f)
                )
                .clip(pillShape)
                .then(
                    if (contentHaze != null) {
                        Modifier.hazeEffect(state = contentHaze, style = dockGlassStyle) {
                            blurEnabled = uiStyle == UiStyle.LiquidGlass
                        }
                    } else {
                        Modifier.background(dockSurface, pillShape)
                    }
                )
                .background(
                    Brush.verticalGradient(
                        if (isDark) {
                            listOf(Color.White.copy(alpha = 0.06f), dockSurface)
                        } else {
                            listOf(Color.White.copy(alpha = 0.56f), dockSurface)
                        }
                    ),
                    pillShape
                )
                .border(1.dp, dockRim, pillShape)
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

            val indicatorShape = if (isTesseract || uiStyle == UiStyle.Minimal) RoundedCornerShape(16.dp) else RoundedCornerShape(28.dp)
            Box(
                modifier = Modifier
                    .offset { IntOffset(indicatorOffset.roundToPx(), 0) }
                    .size(width = slotWidth, height = 58.dp)
                    .padding(2.dp)
                    .clip(indicatorShape)
                    .background(
                        Brush.linearGradient(
                            if (uiStyle == UiStyle.Android18) {
                                listOf(
                                    MaterialTheme.colorScheme.primaryContainer,
                                    MaterialTheme.colorScheme.primaryContainer
                                )
                            } else {
                                listOf(
                                    primary.copy(alpha = if (isDark) 0.34f else 0.20f),
                                    secondary.copy(alpha = if (isDark) 0.22f else 0.16f)
                                )
                            }
                        )
                    )
                    .border(
                        width = 0.9.dp,
                        brush = Brush.linearGradient(
                            listOf(
                                Color.White.copy(alpha = if (isDark) 0.38f else 0.85f),
                                Color.Transparent
                            )
                        ),
                        shape = indicatorShape
                    )
            )

            Row(modifier = Modifier.fillMaxSize()) {
                destinations.forEachIndexed { idx, dest ->
                    val selected = idx == selectedIndex
                    val selectedTint = when {
                        uiStyle == UiStyle.Android18 -> MaterialTheme.colorScheme.onPrimaryContainer
                        isDark -> Color.White
                        else -> primary
                    }
                    val tintColor by animateColorAsState(
                        targetValue = if (selected) selectedTint else MaterialTheme.colorScheme.onSurfaceVariant,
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
    val uiStyle = LocalUiStyle.current
    val isTesseract = LocalThemePalette.current == ThemePalette.Tesseract
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val shape = if (isTesseract) RoundedCornerShape(14.dp) else RoundedCornerShape(20.dp)
    val rim = Brush.linearGradient(
        listOf(
            (if (isTesseract) TesseractCore else Color.White).copy(alpha = if (isDark) 0.62f else 0.90f),
            secondary.copy(alpha = if (isTesseract) 0.55f else 0.40f)
        )
    )
    val bgBrush = when {
        uiStyle == UiStyle.Android18 -> Brush.linearGradient(
            listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primaryContainer)
        )
        isTesseract && isDark -> Brush.linearGradient(listOf(TesseractCore.copy(alpha = 0.95f), primary, secondary))
        else -> Brush.linearGradient(listOf(primary, secondary))
    }
    val fgTint = if (uiStyle == UiStyle.Android18) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onPrimary
    }

    Box(
        modifier = modifier
            .size(58.dp)
            .shadow(
                elevation = 14.dp,
                shape = shape,
                ambientColor = primary.copy(alpha = 0.40f),
                spotColor = secondary.copy(alpha = 0.35f)
            )
            .clip(shape)
            .background(bgBrush, shape)
            .border(1.2.dp, rim, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = fgTint,
            modifier = Modifier.size(26.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun glassTopAppBarColors(): TopAppBarColors = TopAppBarDefaults.topAppBarColors(
    containerColor = Color.Transparent,
    scrolledContainerColor = Color.Transparent,
    navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
    titleContentColor = MaterialTheme.colorScheme.onBackground,
    actionIconContentColor = MaterialTheme.colorScheme.onBackground
)

@Composable
fun glassTextFieldColors(): TextFieldColors {
    val isDark = LocalIsDarkTheme.current
    val uiStyle = LocalUiStyle.current
    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVar = MaterialTheme.colorScheme.onSurfaceVariant

    val focusedBg = when (uiStyle) {
        UiStyle.LiquidGlass -> if (isDark) {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
        } else {
            Color(0xE6FFFFFF)
        }
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val unfocusedBg = when (uiStyle) {
        UiStyle.LiquidGlass -> if (isDark) {
            MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.62f)
        } else {
            Color(0xC2FFFFFF)
        }
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }

    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = onSurface,
        unfocusedTextColor = onSurface,
        disabledTextColor = onSurface.copy(alpha = 0.45f),
        cursorColor = primary,
        focusedLabelColor = primary,
        unfocusedLabelColor = onSurfaceVar,
        focusedPlaceholderColor = onSurfaceVar,
        unfocusedPlaceholderColor = onSurfaceVar,
        focusedLeadingIconColor = primary,
        unfocusedLeadingIconColor = onSurfaceVar,
        focusedTrailingIconColor = onSurfaceVar,
        unfocusedTrailingIconColor = onSurfaceVar,
        focusedContainerColor = focusedBg,
        unfocusedContainerColor = unfocusedBg,
        disabledContainerColor = unfocusedBg.copy(alpha = 0.5f),
        focusedBorderColor = primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outline
    )
}

@Composable
fun glassChipColors(): SelectableChipColors {
    val isDark = LocalIsDarkTheme.current
    val primary = MaterialTheme.colorScheme.primary
    return FilterChipDefaults.filterChipColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.72f else 0.88f),
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        selectedLabelColor = if (isDark) MaterialTheme.colorScheme.onPrimaryContainer else primary,
        iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        selectedLeadingIconColor = if (isDark) MaterialTheme.colorScheme.onPrimaryContainer else primary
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
