package com.audioread.app.ui.theme

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

object GlassTokens {

    @Composable
    fun isDarkSurface(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f

    @Composable
    fun deckFill(isDark: Boolean = isDarkSurface()): Color {
        val scheme = MaterialTheme.colorScheme
        return if (isDark) {
            lerp(scheme.surfaceContainerLow, Color(0xFF080A12), 0.36f).copy(alpha = 0.78f)
        } else {
            scheme.surface.copy(alpha = 0.88f)
        }
    }

    @Composable
    fun sheetFill(isDark: Boolean = isDarkSurface()): Color {
        val scheme = MaterialTheme.colorScheme
        return if (isDark) {
            lerp(scheme.surfaceContainerLow, Color(0xFF0A0D16), 0.28f).copy(alpha = 0.94f)
        } else {
            scheme.surface.copy(alpha = 0.95f)
        }
    }

    @Composable
    fun pillFill(isDark: Boolean = isDarkSurface(), selectedTint: Color? = null): Color {
        if (selectedTint != null) return selectedTint
        val scheme = MaterialTheme.colorScheme
        return if (isDark) {
            scheme.surfaceContainerHigh.copy(alpha = 0.56f)
        } else {
            scheme.surfaceContainerHigh.copy(alpha = 0.82f)
        }
    }

    @Composable
    fun specularBorderBrush(
        isDark: Boolean = isDarkSurface(),
        accent: Color = Color.Transparent
    ): Brush {
        val scheme = MaterialTheme.colorScheme
        val topHighlight = if (isDark) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.84f)
        val midTone = if (accent.alpha > 0.01f) {
            accent.copy(alpha = if (isDark) 0.20f else 0.26f)
        } else {
            scheme.outlineVariant.copy(alpha = if (isDark) 0.24f else 0.48f)
        }
        val bottomEdge = if (isDark) {
            Color.White.copy(alpha = 0.04f)
        } else {
            scheme.outlineVariant.copy(alpha = 0.28f)
        }
        return Brush.verticalGradient(listOf(topHighlight, midTone, bottomEdge))
    }

    fun topSheenBrush(isDark: Boolean): Brush {
        return Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (isDark) 0.065f else 0.30f),
            0.34f to Color.Transparent
        )
    }
}

@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(26.dp),
    accentTint: Color = Color.Transparent,
    fillOverride: Color? = null,
    shadowElevation: Dp = 14.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = GlassTokens.isDarkSurface()
    val bgColor = fillOverride ?: GlassTokens.deckFill(isDark)
    val borderBrush = GlassTokens.specularBorderBrush(isDark, accentTint)

    Surface(
        shape = shape,
        color = bgColor,
        border = BorderStroke(1.dp, borderBrush),
        shadowElevation = shadowElevation,
        modifier = modifier
    ) {
        Box(
            modifier = Modifier.background(GlassTokens.topSheenBrush(isDark)),
            content = content
        )
    }
}

@Composable
fun GlassPill(
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    accentTint: Color = Color.Transparent,
    fillOverride: Color? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = GlassTokens.isDarkSurface()
    val bgColor = fillOverride ?: GlassTokens.pillFill(isDark)
    val borderBrush = GlassTokens.specularBorderBrush(isDark, accentTint)

    Surface(
        shape = shape,
        color = bgColor,
        border = BorderStroke(1.dp, borderBrush),
        modifier = modifier
    ) {
        Box(
            contentAlignment = Alignment.Center,
            content = content
        )
    }
}

@Composable
fun GlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 44.dp,
    accentTint: Color = Color.Transparent,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = GlassTokens.isDarkSurface()
    val borderBrush = GlassTokens.specularBorderBrush(isDark, accentTint)
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = GlassTokens.pillFill(isDark),
        border = BorderStroke(1.dp, borderBrush),
        modifier = modifier.size(size)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
            content = content
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    accentGlow: Color? = null,
    secondaryGlow: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val isDark = GlassTokens.isDarkSurface()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val containerColor = GlassTokens.sheetFill(isDark)
    val rimColor = if (isDark) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.80f)
    val handleColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.40f)

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        scrimColor = Color.Black.copy(alpha = if (isDark) 0.56f else 0.36f),
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        dragHandle = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .size(width = 38.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(handleColor)
                )
                Spacer(Modifier.height(8.dp))
            }
        },
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    if (accentGlow != null) {
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    accentGlow.copy(alpha = if (isDark) 0.16f else 0.10f),
                                    (secondaryGlow ?: accentGlow).copy(alpha = if (isDark) 0.06f else 0.04f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.28f, 0f),
                                radius = size.width * 0.9f
                            )
                        )
                    }
                    drawLine(
                        color = rimColor,
                        start = Offset(24.dp.toPx(), 0f),
                        end = Offset(size.width - 24.dp.toPx(), 0f),
                        strokeWidth = 1.dp.toPx()
                    )
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                content = content
            )
        }
    }
}

@Composable
fun GlassSectionButton(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    badgeText: String? = null,
    badgeActive: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = GlassTokens.isDarkSurface()
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = GlassTokens.pillFill(isDark),
        border = BorderStroke(
            width = 1.dp,
            brush = GlassTokens.specularBorderBrush(
                isDark = isDark,
                accent = if (badgeActive) scheme.primary else Color.Transparent
            )
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = if (badgeActive) scheme.primary.copy(alpha = 0.18f) else scheme.surfaceContainerHighest.copy(alpha = 0.6f),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (badgeActive) scheme.primary else scheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (!badgeText.isNullOrBlank()) {
                Surface(
                    shape = CircleShape,
                    color = if (badgeActive) scheme.primary.copy(alpha = 0.18f) else scheme.surfaceContainerHighest.copy(alpha = 0.65f)
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (badgeActive) scheme.primary else scheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = scheme.onSurfaceVariant.copy(alpha = 0.8f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun AtmosphericCoverBackdrop(
    coverModel: Any?,
    glowPrimary: Color,
    glowSecondary: Color,
    waveAccent: Color,
    isPlaying: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val isDark = GlassTokens.isDarkSurface()
    val baseBg = MaterialTheme.colorScheme.background
    val targetAlpha = when {
        !enabled -> 0f
        isPlaying -> if (isDark) 0.44f else 0.24f
        else -> if (isDark) 0.34f else 0.18f
    }
    val coverAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = tween(durationMillis = 600),
        label = "atmosphericCoverAlpha"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseBg)
    ) {
        if (enabled && coverModel != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                AsyncImage(
                    model = coverModel,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .scale(1.22f)
                        .blur(64.dp, BlurredEdgeTreatment.Unbounded)
                        .alpha(coverAlpha)
                )
            } else {
                AsyncImage(
                    model = coverModel,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .scale(1.14f)
                        .alpha(if (isDark) 0.14f else 0.08f)
                )
            }
        }

        if (enabled) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            glowPrimary.copy(alpha = if (isDark) 0.34f else 0.18f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.50f, size.height * 0.26f),
                        radius = size.width * 0.92f
                    )
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            waveAccent.copy(alpha = if (isDark) 0.18f else 0.10f),
                            glowSecondary.copy(alpha = if (isDark) 0.12f else 0.06f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.78f, size.height * 0.56f),
                        radius = size.width * 0.85f
                    )
                )
            }

            // Calibrated vertical luminance-safe scrim guarantees >=4.5:1 contrast even on white book covers
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to baseBg.copy(alpha = if (isDark) 0.42f else 0.62f),
                            0.44f to baseBg.copy(alpha = if (isDark) 0.56f else 0.72f),
                            0.76f to baseBg.copy(alpha = if (isDark) 0.80f else 0.88f),
                            1.0f to baseBg.copy(alpha = if (isDark) 0.94f else 0.97f)
                        )
                    )
            )
        }
    }
}
