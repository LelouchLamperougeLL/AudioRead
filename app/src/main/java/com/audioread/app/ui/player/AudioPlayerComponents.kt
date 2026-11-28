package com.audioread.app.ui.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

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
    buttonSize: Dp = 54.dp,
    canvasSize: Dp = 40.dp
) {
    val contentColor = MaterialTheme.colorScheme.onSurface
    val containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f)
    Box(
        modifier = modifier
            .size(buttonSize)
            .clip(if (roundedStyle) CircleShape else RoundedCornerShape(14.dp))
            .background(containerColor)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(canvasSize)) {
            val strokePx = 2.6.dp.toPx()
            val inset = strokePx * 1.9f
            val r = (size.minDimension - inset * 2f) / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            val topLeft = Offset(center.x - r, center.y - r)
            val arcSize = Size(r * 2f, r * 2f)

            // Sweep most of the circle cleanly leaving an intentional gap behind the 12-o'clock arrowhead
            if (isForward) {
                drawArc(
                    color = contentColor,
                    startAngle = -52f,
                    sweepAngle = 296f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            } else {
                drawArc(
                    color = contentColor,
                    startAngle = -128f,
                    sweepAngle = -296f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }

            // Filled equilateral arrowhead anchored directly on the arc tip
            val tipAngleDeg = if (isForward) -52.0 else -128.0
            val tipRad = Math.toRadians(tipAngleDeg)
            val tipPoint = Offset(
                x = center.x + (r * cos(tipRad)).toFloat(),
                y = center.y + (r * sin(tipRad)).toFloat()
            )
            // Tangent direction along sweep (clockwise for forward, counter-clockwise for rewind)
            val tangentAngle = tipRad + (if (isForward) PI / 2.0 else -PI / 2.0)
            val arrowLen = 6.2.dp.toPx()
            val backAngle1 = tangentAngle + Math.toRadians(146.0)
            val backAngle2 = tangentAngle - Math.toRadians(146.0)

            val arrowPath = Path().apply {
                moveTo(
                    tipPoint.x + (arrowLen * 0.45f * cos(tangentAngle)).toFloat(),
                    tipPoint.y + (arrowLen * 0.45f * sin(tangentAngle)).toFloat()
                )
                lineTo(
                    tipPoint.x + (arrowLen * cos(backAngle1)).toFloat(),
                    tipPoint.y + (arrowLen * sin(backAngle1)).toFloat()
                )
                lineTo(
                    tipPoint.x + (arrowLen * cos(backAngle2)).toFloat(),
                    tipPoint.y + (arrowLen * sin(backAngle2)).toFloat()
                )
                close()
            }
            drawPath(path = arrowPath, color = contentColor)
        }
        Text(
            text = seconds.toString(),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            color = contentColor,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

@Composable
fun PlayPauseMorphButton(
    isPlaying: Boolean,
    isBuffering: Boolean,
    style: PlayButtonStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sizeDp: Dp = 74.dp
) {
    val cornerRadius by animateDpAsState(
        targetValue = when (style) {
            PlayButtonStyle.CIRCLE -> sizeDp / 2f
            PlayButtonStyle.ROUNDED_SQUARE -> 20.dp
            PlayButtonStyle.MORPHING -> if (isPlaying) 22.dp else sizeDp / 2f
        },
        label = "playCorner"
    )
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(cornerRadius),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        modifier = modifier.size(sizeDp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (isBuffering) {
                CircularProgressIndicator(
                    modifier = Modifier.size(sizeDp * 0.38f),
                    strokeWidth = 3.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    modifier = Modifier.size(sizeDp * 0.52f)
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
    val activeColor = MaterialTheme.colorScheme.primary
    val trackBgColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val pastDotColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
    val futureDotColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)

    var widthPx by remember { mutableFloatStateOf(1f) }
    var isDragging by remember { mutableStateOf(false) }
    val clamped = currentFraction.coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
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
            val trackHeight = 7.dp.toPx()
            val centerY = size.height / 2f
            val hPad = 8.dp.toPx()
            val usableW = (size.width - hPad * 2f).coerceAtLeast(1f)
            val thumbX = hPad + usableW * clamped

            // Inactive background capsule track
            drawRoundRect(
                color = trackBgColor,
                topLeft = Offset(hPad, centerY - trackHeight / 2f),
                size = Size(usableW, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            )

            // Active filled progress track
            val activeW = (thumbX - hPad).coerceAtLeast(0f)
            if (activeW > 0f) {
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(hPad, centerY - trackHeight / 2f),
                    size = Size(activeW, trackHeight),
                    cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                )
            }

            // Chapter boundary start dots along the progress track
            val dotRadius = 2.6.dp.toPx()
            for (dotFrac in chapterDotFractions) {
                val dotX = hPad + usableW * dotFrac.coerceIn(0f, 1f)
                val dotColor = if (dotFrac <= clamped) pastDotColor else futureDotColor
                drawCircle(
                    color = dotColor,
                    radius = dotRadius,
                    center = Offset(dotX, centerY)
                )
            }

            // Tactile vertical thumb indicator
            val thumbW = if (isDragging) 6.dp.toPx() else 4.5.dp.toPx()
            val thumbH = if (isDragging) 28.dp.toPx() else 23.dp.toPx()
            drawRoundRect(
                color = activeColor,
                topLeft = Offset(thumbX - thumbW / 2f, centerY - thumbH / 2f),
                size = Size(thumbW, thumbH),
                cornerRadius = CornerRadius(thumbW / 2f, thumbW / 2f)
            )
        }
    }
}

@Composable
fun LiveAudioWaveformGraph(
    levels: FloatArray,
    isPlaying: Boolean,
    primaryColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxWidth()) {
        val barCount = levels.size.coerceAtLeast(1)
        val totalW = size.width
        val totalH = size.height
        val slotW = totalW / barCount.toFloat()
        val barW = (slotW * 0.56f).coerceIn(2.dp.toPx(), 6.dp.toPx())
        val centerY = totalH / 2f

        val brush = Brush.verticalGradient(
            colors = listOf(
                primaryColor.copy(alpha = if (isPlaying) 0.92f else 0.34f),
                secondaryColor.copy(alpha = if (isPlaying) 0.72f else 0.24f)
            )
        )

        for (i in 0 until barCount) {
            val envFactor = if (isPlaying) {
                levels[i].coerceIn(0.08f, 1f)
            } else {
                // Subtle sculptural idle baseline contour when paused
                val norm = (i.toFloat() / (barCount - 1).coerceAtLeast(1)) * 2f - 1f
                0.14f + 0.10f * (1f - norm * norm)
            }
            val barH = (totalH * envFactor).coerceAtLeast(4.dp.toPx())
            val x = i * slotW + (slotW - barW) / 2f
            val topY = centerY - barH / 2f
            drawRoundRect(
                brush = brush,
                topLeft = Offset(x, topY),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}

@Composable
fun InlineMediaVolumeBar(modifier: Modifier = Modifier) {
    val context = LocalContext.current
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
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.VolumeDown,
            contentDescription = "Decrease volume",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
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
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh
            )
        )
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
            contentDescription = "Increase volume",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    var hoursText by remember { mutableStateOf("0") }
    var minsText by remember { mutableStateOf("45") }

    val activeTitle = when {
        sleepEndOfChapter -> "Sleep · End of Chapter (${formatDurationMs(sleepRemainingMs)})"
        sleepRemainingMs > 0L -> "Sleep · ${formatDurationMs(sleepRemainingMs)} remaining"
        else -> "Sleep Timer"
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = activeTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(10, 15, 30, 45, 60, 90, 120).forEach { mins ->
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
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Bedtime, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("End of current chapter")
            }

            HorizontalDivider()

            Text("Custom Duration (up to 24h)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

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
                    label = { Text("Hours") },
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

            val parsedHours = hoursText.toIntOrNull()?.coerceIn(0, 24) ?: 0
            val parsedMins = minsText.toIntOrNull()?.coerceIn(0, 1440) ?: 0
            val customTotalMins = (parsedHours * 60 + parsedMins).coerceIn(0, 1440)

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
                    if (customTotalMins > 0) {
                        onSetSleepMinutes(customTotalMins)
                        onDismiss()
                    }
                },
                enabled = customTotalMins > 0,
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                val h = customTotalMins / 60
                val m = customTotalMins % 60
                val summary = if (h > 0) "${h}h ${m}m" else "${m}m"
                Text("Start Timer ($summary)")
            }

            if (sleepRemainingMs > 0L || sleepEndOfChapter) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { onExtendSleep(10) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Add +10 min")
                    }
                    OutlinedButton(
                        onClick = {
                            onCancelSleep()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Turn Off", color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Shake during fade-out to add +10 min",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                Switch(
                    checked = shakeToExtendSleep,
                    onCheckedChange = onToggleShakeExtend
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SpeedControlSheet(
    playbackSpeed: Float,
    onDismiss: () -> Unit,
    onSpeedChange: (Float) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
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
                    style = MaterialTheme.typography.titleLarge,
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
                        selected = kotlin.math.abs(playbackSpeed - preset) < 0.03f,
                        onClick = { onSpeedChange(preset) },
                        label = { Text("${preset}x") }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeekHistorySheet(
    entries: List<SeekHistoryEntry>,
    onDismiss: () -> Unit,
    onRestore: (SeekHistoryEntry) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Jump History (Undo Seek)",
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
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        modifier = Modifier.clickable { onRestore(entry) }
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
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

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = "Chapters (${chapters.size})",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
            )
            HorizontalDivider()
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
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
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
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        modifier = Modifier.clickable { onSelectChapter(ch) }
                    )
                    HorizontalDivider()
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
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            val items = buildList {
                if (hasEpub) add(ReadingMode.READ_ONLY to "Read")
                if (hasEpub && hasAudio) add(ReadingMode.READ_AUDIO to "Read+Audio")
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
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (mode == ReadingMode.READ_ONLY) {
                            Icon(
                                Icons.Rounded.AutoStories,
                                contentDescription = null,
                                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(13.dp)
                            )
                        } else if (mode == ReadingMode.AUDIO_ONLY) {
                            Icon(
                                Icons.Rounded.Headphones,
                                contentDescription = null,
                                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(13.dp)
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
