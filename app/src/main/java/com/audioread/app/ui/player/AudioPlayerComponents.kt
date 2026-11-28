package com.audioread.app.ui.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.audioread.app.data.db.AudioChapterEntity
import com.audioread.app.data.prefs.PlayButtonStyle
import com.audioread.app.data.prefs.ReadingMode
import com.audioread.app.playback.SeekHistoryEntry
import com.audioread.app.ui.common.formatDurationMs
import com.audioread.app.ui.theme.GlassBottomSheet
import com.audioread.app.ui.theme.GlassPanel
import com.audioread.app.ui.theme.GlassSectionButton
import com.audioread.app.ui.theme.GlassTokens
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

data class SkipIconGeometry(
    val startAngleDeg: Float,
    val sweepAngleDeg: Float,
    val arrowPointDirection: Int // -1 = left (rewind), +1 = right (forward)
)

fun computeSkipIconGeometry(isForward: Boolean): SkipIconGeometry {
    return if (isForward) {
        SkipIconGeometry(
            startAngleDeg = -90f,
            sweepAngleDeg = -275f,
            arrowPointDirection = +1
        )
    } else {
        SkipIconGeometry(
            startAngleDeg = -90f,
            sweepAngleDeg = +275f,
            arrowPointDirection = -1
        )
    }
}

/**
 * Computes normalized (0f..1f) timeline marker positions for chapter start boundaries inside
 * [currentTrackIndex], collapsing markers closer than [minSpacingFraction] so dots stay crisp.
 */
fun computeChapterDotFractions(
    chapters: List<AudioChapterEntity>,
    totalDurationMs: Long,
    currentTrackIndex: Int = 0,
    minSpacingFraction: Float = 0.014f
): List<Float> {
    if (totalDurationMs <= 0L || chapters.isEmpty()) return emptyList()
    val rawFractions = chapters
        .filter { it.trackIndex == currentTrackIndex && it.startMs > 0L && it.startMs < totalDurationMs }
        .map { (it.startMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f) }
        .filter { it > 0.005f && it < 0.995f }
        .sorted()
    if (rawFractions.isEmpty()) return emptyList()

    val spaced = mutableListOf<Float>()
    for (frac in rawFractions) {
        val last = spaced.lastOrNull()
        if (last == null || frac - last >= minSpacingFraction) {
            spaced += frac
        }
    }
    return spaced
}

@Composable
fun ClearSkipButton(
    isForward: Boolean,
    seconds: Int,
    roundedStyle: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    buttonSize: Dp = 52.dp,
    canvasSize: Dp = 38.dp
) {
    val isDark = GlassTokens.isDarkSurface()
    val contentColor = MaterialTheme.colorScheme.onSurface
    val shape = if (roundedStyle) CircleShape else RoundedCornerShape(15.dp)
    val geom = remember(isForward) { computeSkipIconGeometry(isForward) }
    val compact = canvasSize < 34.dp

    Surface(
        onClick = onClick,
        shape = shape,
        color = GlassTokens.pillFill(isDark),
        border = BorderStroke(1.dp, GlassTokens.specularBorderBrush(isDark)),
        modifier = modifier.size(buttonSize)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.size(canvasSize)) {
                val strokePx = if (compact) 1.75.dp.toPx() else 2.15.dp.toPx()
                val radius = size.minDimension * 0.36f
                val cx = size.width / 2f
                val cy = size.height * 0.54f
                val topLeft = Offset(cx - radius, cy - radius)
                val arcSize = Size(radius * 2f, radius * 2f)

                drawArc(
                    color = contentColor,
                    startAngle = geom.startAngleDeg,
                    sweepAngle = geom.sweepAngleDeg,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )

                // Crisp Material-style arrowhead anchored directly at 12 o'clock pointing cleanly into the open sector
                val apexY = cy - radius
                val dir = geom.arrowPointDirection.toFloat()
                val tipHalfLen = if (compact) 3.4.dp.toPx() else 4.3.dp.toPx()
                val backX = cx - dir * (if (compact) 1.1.dp.toPx() else 1.4.dp.toPx())
                val tipX = cx + dir * tipHalfLen
                val wingHalfH = if (compact) 2.7.dp.toPx() else 3.6.dp.toPx()

                val arrowPath = Path().apply {
                    moveTo(tipX, apexY)
                    lineTo(backX, apexY - wingHalfH)
                    lineTo(backX, apexY + wingHalfH)
                    close()
                }
                drawPath(path = arrowPath, color = contentColor)
                drawPath(
                    path = arrowPath,
                    color = contentColor,
                    style = Stroke(
                        width = strokePx * 0.55f,
                        join = StrokeJoin.Round,
                        cap = StrokeCap.Round
                    )
                )
            }
            Text(
                text = seconds.toString(),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = if (compact) 9.5.sp else 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = contentColor,
                modifier = Modifier.offset(y = 2.dp)
            )
        }
    }
}

@Composable
fun PlayPauseMorphButton(
    isPlaying: Boolean,
    isBuffering: Boolean,
    style: PlayButtonStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sizeDp: Dp = 70.dp
) {
    val cornerRadius by animateDpAsState(
        targetValue = when (style) {
            PlayButtonStyle.CIRCLE -> sizeDp / 2f
            PlayButtonStyle.ROUNDED_SQUARE -> 20.dp
            PlayButtonStyle.MORPHING -> if (isPlaying) 22.dp else sizeDp / 2f
        },
        label = "playCorner"
    )
    val shape = RoundedCornerShape(cornerRadius)
    val primary = MaterialTheme.colorScheme.primary
    val topSheen = lerp(primary, Color.White, 0.16f)

    Surface(
        onClick = onClick,
        shape = shape,
        color = primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.40f), Color.Transparent)
            )
        ),
        modifier = modifier
            .size(sizeDp)
            .shadow(
                elevation = if (isPlaying) 14.dp else 8.dp,
                shape = shape,
                ambientColor = primary,
                spotColor = primary
            )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(topSheen, primary)))
        ) {
            if (isBuffering) {
                CircularProgressIndicator(
                    modifier = Modifier.size(sizeDp * 0.36f),
                    strokeWidth = 3.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    modifier = Modifier.size(sizeDp * 0.50f)
                )
            }
        }
    }
}

@Composable
fun ChapterDottedSeekBar(
    currentFraction: Float,
    chapterDotFractions: List<Float>,
    onScrubFraction: (Float) -> Unit,
    onScrubFinished: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = GlassTokens.isDarkSurface()
    val activeColor = MaterialTheme.colorScheme.primary
    val activeEndColor = lerp(activeColor, Color.White, 0.24f)
    val trackBgColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.14f else 0.12f)
    val pastDotColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.88f)
    val futureDotColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)

    var widthPx by remember { mutableFloatStateOf(1f) }
    var isDragging by remember { mutableStateOf(false) }
    val clamped = currentFraction.coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(widthPx) {
                detectTapGestures { offset ->
                    val frac = (offset.x / widthPx).coerceIn(0f, 1f)
                    onScrubFraction(frac)
                    onScrubFinished(frac)
                }
            }
            .pointerInput(widthPx) {
                var dragFrac = clamped
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        dragFrac = (offset.x / widthPx).coerceIn(0f, 1f)
                        onScrubFraction(dragFrac)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        dragFrac = (change.position.x / widthPx).coerceIn(0f, 1f)
                        onScrubFraction(dragFrac)
                    },
                    onDragEnd = {
                        isDragging = false
                        onScrubFinished(dragFrac)
                    },
                    onDragCancel = {
                        isDragging = false
                        onScrubFinished(dragFrac)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val trackHeight = 5.5.dp.toPx()
            val centerY = size.height / 2f
            val hPad = 8.dp.toPx()
            val usableW = (size.width - hPad * 2f).coerceAtLeast(1f)
            val thumbX = hPad + usableW * clamped

            drawRoundRect(
                color = trackBgColor,
                topLeft = Offset(hPad, centerY - trackHeight / 2f),
                size = Size(usableW, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            )

            val activeW = (thumbX - hPad).coerceAtLeast(0f)
            if (activeW > 0f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(activeColor, activeEndColor),
                        startX = hPad,
                        endX = (hPad + activeW).coerceAtLeast(hPad + 1f)
                    ),
                    topLeft = Offset(hPad, centerY - trackHeight / 2f),
                    size = Size(activeW, trackHeight),
                    cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                )
            }

            val dotRadius = 2.3.dp.toPx()
            for (dotFrac in chapterDotFractions) {
                val dotX = hPad + usableW * dotFrac.coerceIn(0f, 1f)
                val dotColor = if (dotFrac <= clamped) pastDotColor else futureDotColor
                drawCircle(
                    color = dotColor,
                    radius = dotRadius,
                    center = Offset(dotX, centerY)
                )
            }

            // Soft thumb halo + crisp capsule indicator
            drawCircle(
                color = activeColor.copy(alpha = if (isDragging) 0.28f else 0.16f),
                radius = if (isDragging) 14.dp.toPx() else 10.dp.toPx(),
                center = Offset(thumbX, centerY)
            )
            val thumbW = if (isDragging) 5.5.dp.toPx() else 4.dp.toPx()
            val thumbH = if (isDragging) 24.dp.toPx() else 20.dp.toPx()
            drawRoundRect(
                color = activeEndColor,
                topLeft = Offset(thumbX - thumbW / 2f, centerY - thumbH / 2f),
                size = Size(thumbW, thumbH),
                cornerRadius = CornerRadius(thumbW / 2f, thumbW / 2f)
            )
        }
    }
}

/**
 * Borderless Liquid Acoustic Glass wave ribbons driven seamlessly by live PCM energy.
 * Tapers to zero at both viewport edges via sin^2 envelope so it floats without any box.
 */
@Composable
fun LiquidSilkWaveform(
    levels: FloatArray,
    isPlaying: Boolean,
    primaryColor: Color,
    secondaryColor: Color,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val rawAvg = remember(levels) {
        if (levels.isEmpty()) 0f else (levels.sum() / levels.size.toFloat()).coerceIn(0f, 1f)
    }
    val smoothEnergy by animateFloatAsState(
        targetValue = if (isPlaying) rawAvg.coerceIn(0.08f, 1f) else 0f,
        animationSpec = tween(durationMillis = if (isPlaying) 95 else 420),
        label = "silkEnergy"
    )

    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    phase = (phase + dt * 3.6f) % (2f * PI.toFloat() * 120f)
                }
                lastNanos = now
            }
        }
    }

    val highlightColor = remember(accentColor) { lerp(accentColor, Color.White, 0.44f) }

    Canvas(modifier = modifier.fillMaxWidth()) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas
        val centerY = h / 2f
        val maxAmp = h * 0.42f
        val samples = 64

        fun sampleBinEnergy(t: Float): Float {
            if (!isPlaying || levels.isEmpty()) return 0f
            val pos = t.coerceIn(0f, 1f) * (levels.size - 1).coerceAtLeast(1)
            val i0 = pos.toInt().coerceIn(0, levels.lastIndex)
            val i1 = (i0 + 1).coerceAtMost(levels.lastIndex)
            val frac = pos - i0
            return levels[i0] * (1f - frac) + levels[i1] * frac
        }

        val upperPath = Path()
        val lowerPath = Path()
        val secondaryPath = Path()

        var prevX = 0f
        var prevUpY = centerY
        var prevLowY = centerY
        var prevSecY = centerY

        for (i in 0..samples) {
            val t = i.toFloat() / samples.toFloat()
            val x = w * t
            val s = sin(PI * t).toFloat()
            val edgeEnv = s * s // Smooth Gaussian-like edge taper to zero at borders
            val binEnergy = sampleBinEnergy(t)
            val ampDrive = (0.35f * smoothEnergy + 0.65f * binEnergy).coerceIn(0f, 1f)

            val yPrimaryOffset = if (isPlaying) {
                val h1 = sin(t * PI.toFloat() * 3.4f - phase)
                val h2 = 0.46f * sin(t * PI.toFloat() * 6.8f + phase * 1.45f)
                val crest = (h1 + h2) * 0.68f
                crest * maxAmp * edgeEnv * (0.28f + 0.92f * ampDrive)
            } else {
                sin(t * PI.toFloat() * 2.5f) * 2.2.dp.toPx() * edgeEnv
            }

            val ySecOffset = if (isPlaying) {
                val w1 = sin(t * PI.toFloat() * 5.2f + phase * 1.15f + 0.9f)
                val w2 = 0.35f * cos(t * PI.toFloat() * 9.0f - phase * 1.7f)
                (w1 + w2) * 0.56f * maxAmp * 0.72f * edgeEnv * (0.24f + 0.85f * ampDrive)
            } else {
                -sin(t * PI.toFloat() * 2.5f + 0.8f) * 1.6.dp.toPx() * edgeEnv
            }

            val upY = centerY - abs(yPrimaryOffset)
            val lowY = centerY + abs(yPrimaryOffset)
            val secY = centerY + ySecOffset

            if (i == 0) {
                upperPath.moveTo(x, upY)
                lowerPath.moveTo(x, lowY)
                secondaryPath.moveTo(x, secY)
            } else {
                val midX = (prevX + x) / 2f
                upperPath.cubicTo(midX, prevUpY, midX, upY, x, upY)
                lowerPath.cubicTo(midX, prevLowY, midX, lowY, x, lowY)
                secondaryPath.cubicTo(midX, prevSecY, midX, secY, x, secY)
            }
            prevX = x
            prevUpY = upY
            prevLowY = lowY
            prevSecY = secY
        }

        // 1. Translucent mirrored silk ribbon fill
        val ribbonFillPath = Path().apply {
            addPath(upperPath)
            lineTo(w, centerY)
            for (i in samples downTo 0) {
                val t = i.toFloat() / samples.toFloat()
                val x = w * t
                val s = sin(PI * t).toFloat()
                val edgeEnv = s * s
                val binEnergy = sampleBinEnergy(t)
                val ampDrive = (0.35f * smoothEnergy + 0.65f * binEnergy).coerceIn(0f, 1f)
                val off = if (isPlaying) {
                    val h1 = sin(t * PI.toFloat() * 3.4f - phase)
                    val h2 = 0.46f * sin(t * PI.toFloat() * 6.8f + phase * 1.45f)
                    abs((h1 + h2) * 0.68f * maxAmp * edgeEnv * (0.28f + 0.92f * ampDrive))
                } else {
                    abs(sin(t * PI.toFloat() * 2.5f) * 2.2.dp.toPx() * edgeEnv)
                }
                lineTo(x, centerY + off)
            }
            close()
        }
        drawPath(
            path = ribbonFillPath,
            brush = Brush.horizontalGradient(
                0f to Color.Transparent,
                0.2f to accentColor.copy(alpha = if (isPlaying) 0.14f else 0.05f),
                0.5f to highlightColor.copy(alpha = if (isPlaying) 0.24f else 0.08f),
                0.8f to accentColor.copy(alpha = if (isPlaying) 0.14f else 0.05f),
                1f to Color.Transparent
            )
        )

        // 2. Secondary counter-harmonic translucent strand
        drawPath(
            path = secondaryPath,
            brush = Brush.horizontalGradient(
                0f to Color.Transparent,
                0.15f to secondaryColor.copy(alpha = if (isPlaying) 0.45f else 0.20f),
                0.5f to primaryColor.copy(alpha = if (isPlaying) 0.64f else 0.28f),
                0.85f to secondaryColor.copy(alpha = if (isPlaying) 0.45f else 0.20f),
                1f to Color.Transparent
            ),
            style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
        )

        // 3. Soft glow under-pass + crisp primary upper crest strand
        val crestBrush = Brush.horizontalGradient(
            0f to Color.Transparent,
            0.12f to primaryColor.copy(alpha = if (isPlaying) 0.78f else 0.35f),
            0.5f to highlightColor.copy(alpha = if (isPlaying) 0.96f else 0.55f),
            0.88f to primaryColor.copy(alpha = if (isPlaying) 0.78f else 0.35f),
            1f to Color.Transparent
        )
        drawPath(
            path = upperPath,
            brush = crestBrush,
            style = Stroke(width = if (isPlaying) 5.5.dp.toPx() else 3.dp.toPx(), cap = StrokeCap.Round),
            alpha = if (isPlaying) 0.26f else 0.14f
        )
        drawPath(
            path = upperPath,
            brush = crestBrush,
            style = Stroke(width = if (isPlaying) 2.1.dp.toPx() else 1.4.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@Composable
fun InlineMediaVolumeBar(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val isDark = GlassTokens.isDarkSurface()
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var volumeLevel by remember {
        mutableIntStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))
    }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                volumeLevel = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter("android.media.VOLUME_CHANGED_ACTION"),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    Row(
        modifier = modifier.height(34.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.VolumeDown,
            contentDescription = "Decrease volume",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
        Slider(
            value = volumeLevel.toFloat(),
            onValueChange = { raw ->
                val target = raw.roundToInt().coerceIn(0, maxVolume)
                if (target != volumeLevel) {
                    volumeLevel = target
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                }
            },
            valueRange = 0f..maxVolume.toFloat(),
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.90f),
                inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.14f else 0.12f)
            )
        )
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
            contentDescription = "Increase volume",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SleepTimerSheet(
    sleepRemainingMs: Long,
    sleepEndOfChapter: Boolean,
    shakeToExtendSleep: Boolean,
    onDismiss: () -> Unit,
    onSetSleepMinutes: (Int) -> Unit,
    onSetSleepEndOfChapter: () -> Unit,
    onExtendSleep: (Int) -> Unit,
    onCancelSleep: () -> Unit,
    onToggleShakeExtend: (Boolean) -> Unit
) {
    var showCustomSubSheet by remember { mutableStateOf(false) }

    val activeTitle = when {
        sleepEndOfChapter -> "End of Chapter (${formatDurationMs(sleepRemainingMs)})"
        sleepRemainingMs > 0L -> "${formatDurationMs(sleepRemainingMs)} remaining"
        else -> "Sleep Timer"
    }

    GlassBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (sleepRemainingMs > 0L || sleepEndOfChapter) "Sleep Active" else "Sleep Timer",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (sleepRemainingMs > 0L || sleepEndOfChapter) {
                        Text(
                            text = activeTitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                if (sleepRemainingMs > 0L || sleepEndOfChapter) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = { onExtendSleep(10) }) {
                            Text("+10m")
                        }
                        TextButton(onClick = {
                            onCancelSleep()
                            onDismiss()
                        }) {
                            Text("Off", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(10, 15, 30, 45, 60, 120).forEach { mins ->
                    val label = if (mins >= 60 && mins % 60 == 0) "${mins / 60}h" else "${mins}m"
                    FilterChip(
                        selected = false,
                        onClick = {
                            onSetSleepMinutes(mins)
                            onDismiss()
                        },
                        label = { Text(label) }
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    onSetSleepEndOfChapter()
                    onDismiss()
                },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Icon(Icons.Rounded.Bedtime, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("End of Current Chapter")
            }

            GlassSectionButton(
                icon = Icons.Rounded.Schedule,
                title = "Custom Duration",
                subtitle = "Set any hours & minutes up to 24h",
                onClick = { showCustomSubSheet = true }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Shake during fade-out to add +10 min",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(end = 10.dp)
                )
                Switch(
                    checked = shakeToExtendSleep,
                    onCheckedChange = onToggleShakeExtend
                )
            }
        }
    }

    if (showCustomSubSheet) {
        CustomSleepTimerSubSheet(
            onBack = { showCustomSubSheet = false },
            onStartTimer = { totalMins ->
                onSetSleepMinutes(totalMins)
                showCustomSubSheet = false
                onDismiss()
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomSleepTimerSubSheet(
    onBack: () -> Unit,
    onStartTimer: (Int) -> Unit
) {
    var hoursText by remember { mutableStateOf("0") }
    var minsText by remember { mutableStateOf("45") }

    val parsedHours = hoursText.toIntOrNull()?.coerceIn(0, 24) ?: 0
    val parsedMins = minsText.toIntOrNull()?.coerceIn(0, 1440) ?: 0
    val customTotalMins = (parsedHours * 60 + parsedMins).coerceIn(0, 1440)

    val h = customTotalMins / 60
    val m = customTotalMins % 60
    val summary = if (h > 0) "${h}h ${m}m" else "${m}m"

    GlassBottomSheet(onDismissRequest = onBack) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to Sleep Timer")
                }
                Text(
                    text = "Custom Sleep Timer",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = summary,
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = hoursText,
                    onValueChange = { raw ->
                        hoursText = raw.filter { it.isDigit() }.take(2)
                    },
                    label = { Text("Hours (0–24)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = minsText,
                    onValueChange = { raw ->
                        minsText = raw.filter { it.isDigit() }.take(3)
                    },
                    label = { Text("Minutes") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(-15, 5, 15, 30, 60).forEach { delta ->
                    val label = if (delta > 0) "+${delta}m" else "${delta}m"
                    FilterChip(
                        selected = false,
                        onClick = {
                            val nextTotal = (customTotalMins + delta).coerceIn(1, 1440)
                            hoursText = (nextTotal / 60).toString()
                            minsText = (nextTotal % 60).toString()
                        },
                        label = { Text(label) }
                    )
                }
            }

            Button(
                onClick = {
                    if (customTotalMins > 0) onStartTimer(customTotalMins)
                },
                enabled = customTotalMins > 0,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Text("Start Timer ($summary)")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpeedControlSheet(
    playbackSpeed: Float,
    onDismiss: () -> Unit,
    onSpeedChange: (Float) -> Unit
) {
    GlassBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Playback Speed", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    String.format(Locale.US, "%.2fx", playbackSpeed),
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }
            Slider(
                value = playbackSpeed,
                onValueChange = { raw ->
                    val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.5f, 3.0f)
                    onSpeedChange(snapped)
                },
                valueRange = 0.5f..3.0f
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(0.8f, 1.0f, 1.15f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f).forEach { preset ->
                    FilterChip(
                        selected = abs(playbackSpeed - preset) < 0.03f,
                        onClick = { onSpeedChange(preset) },
                        label = { Text("${preset}x") }
                    )
                }
            }
        }
    }
}

@Composable
fun SeekHistorySheet(
    entries: List<SeekHistoryEntry>,
    onDismiss: () -> Unit,
    onRestore: (SeekHistoryEntry) -> Unit
) {
    GlassBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Jump History",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Tap any position below to jump straight back before a skip or scrub.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LazyColumn(modifier = Modifier.height(300.dp)) {
                items(entries, key = { it.id }) { entry ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = {
                            Text(
                                text = entry.chapterTitle ?: "Track ${entry.trackIndex + 1}",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        supportingContent = {
                            Text("Before: ${entry.reason}")
                        },
                        trailingContent = {
                            Text(
                                text = formatDurationMs(entry.positionMs),
                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        modifier = Modifier.clickable { onRestore(entry) }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }
            }
        }
    }
}

@Composable
fun PlayerChaptersSheet(
    chapters: List<AudioChapterEntity>,
    activeChapterIndex: Int,
    showChapterNumbers: Boolean,
    onDismiss: () -> Unit,
    onSelectChapter: (AudioChapterEntity) -> Unit
) {
    val activeIdx = chapters.indexOfFirst { it.chapterIndex == activeChapterIndex }.coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = activeIdx)

    GlassBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 20.dp)
        ) {
            Text(
                text = "Chapters (${chapters.size})",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp)
            ) {
                items(chapters, key = { "${it.chapterIndex}_${it.startMs}" }) { ch ->
                    val isActive = ch.chapterIndex == activeChapterIndex
                    ListItem(
                        colors = ListItemDefaults.colors(
                            containerColor = if (isActive) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.40f)
                            } else {
                                Color.Transparent
                            }
                        ),
                        headlineContent = {
                            val title = if (showChapterNumbers) "${ch.chapterIndex + 1}. ${ch.title}" else ch.title
                            Text(
                                text = title,
                                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingContent = if (isActive) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Current chapter",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        } else null,
                        trailingContent = {
                            Text(
                                text = if (ch.startMs > 0L || chapters.size > 1) {
                                    formatDurationMs(ch.startMs)
                                } else {
                                    "Track ${ch.trackIndex + 1}"
                                },
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        modifier = Modifier.clickable { onSelectChapter(ch) }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
            }
        }
    }
}

@Composable
fun ReadingModeSwitcherPill(
    currentMode: ReadingMode,
    hasEpub: Boolean,
    hasAudio: Boolean,
    onSelectMode: (ReadingMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = GlassTokens.isDarkSurface()
    Surface(
        shape = CircleShape,
        color = GlassTokens.pillFill(isDark),
        border = BorderStroke(1.dp, GlassTokens.specularBorderBrush(isDark)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            val items = buildList {
                if (hasEpub) add(ReadingMode.READ_ONLY to "Read")
                if (hasEpub && hasAudio) add(ReadingMode.READ_AUDIO to "R+A")
                if (hasAudio) add(ReadingMode.AUDIO_ONLY to "Audio")
            }
            items.forEach { (mode, label) ->
                val selected = currentMode == mode
                Surface(
                    shape = CircleShape,
                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onSelectMode(mode) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (mode == ReadingMode.READ_ONLY) {
                            Icon(
                                Icons.Rounded.AutoStories,
                                contentDescription = null,
                                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(12.dp)
                            )
                        } else if (mode == ReadingMode.AUDIO_ONLY) {
                            Icon(
                                Icons.Rounded.Headphones,
                                contentDescription = null,
                                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PlaybackErrorBanner(
    message: String,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onReconnectDrive: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val looksAuthRelated = remember(message) {
        message.contains("401") ||
            message.contains("403") ||
            message.contains("auth", ignoreCase = true) ||
            message.contains("token", ignoreCase = true) ||
            message.contains("drive", ignoreCase = true)
    }

    GlassPanel(
        shape = RoundedCornerShape(18.dp),
        accentTint = MaterialTheme.colorScheme.error,
        fillOverride = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.88f),
        shadowElevation = 10.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (looksAuthRelated && onReconnectDrive != null) {
                    TextButton(onClick = onReconnectDrive) {
                        Text(
                            text = "Reconnect Drive",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(
                        text = "Dismiss",
                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.82f)
                    )
                }
                TextButton(onClick = onRetry) {
                    Text(
                        text = "Retry",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
