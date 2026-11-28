package com.audioread.app.ui.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.audioread.app.AppContainer
import com.audioread.app.data.db.AudioChapterEntity
import com.audioread.app.data.prefs.PlayButtonStyle
import com.audioread.app.data.prefs.PlayerBackgroundStyle
import com.audioread.app.data.prefs.RewindButtonStyle
import com.audioread.app.data.prefs.UserPreferences
import com.audioread.app.playback.SeekHistoryEntry
import com.audioread.app.ui.common.formatDurationMs
import com.audioread.app.ui.common.formatRemainingHuman
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AudioPlayerScreen(
    bookId: String,
    container: AppContainer,
    onNavigateBack: () -> Unit,
    onOpenSyncedReader: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }

    val playback by container.playbackController.uiState.collectAsStateWithLifecycle()
    val prefs by container.preferencesRepository.preferences.collectAsStateWithLifecycle(
        initialValue = UserPreferences()
    )
    val bookEntity by remember(bookId) {
        container.libraryRepository.observeBook(bookId)
    }.collectAsStateWithLifecycle(initialValue = null)

    LaunchedEffect(bookId) {
        if (playback.activeBookId != bookId) {
            container.playbackController.loadBookById(bookId, autoPlay = false)
        }
    }

    var paletteColors by remember { mutableStateOf<CoverPaletteColors?>(null) }
    val coverUrl = playback.activeCoverUrl ?: bookEntity?.coverThumbnailLink
    LaunchedEffect(coverUrl) {
        paletteColors = CoverPaletteExtractor.extract(context, coverUrl)
    }

    var showMoreMenu by remember { mutableStateOf(false) }
    var showEqSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showChaptersSheet by remember { mutableStateOf(false) }
    var showSeekHistorySheet by remember { mutableStateOf(false) }

    val animatedGlowPrimary by animateColorAsState(
        targetValue = paletteColors?.glowPrimary ?: MaterialTheme.colorScheme.primary,
        label = "glowPrimary"
    )
    val animatedGlowSecondary by animateColorAsState(
        targetValue = paletteColors?.glowSecondary ?: MaterialTheme.colorScheme.secondary,
        label = "glowSecondary"
    )

    val activeTitle = playback.activeTitle.ifBlank { bookEntity?.title ?: "Audiobook" }
    val activeAuthor = playback.activeAuthor ?: bookEntity?.author
    val currentChapter = playback.currentChapter
    val trackDurationMs = playback.durationMs.takeIf { it > 0L } ?: (bookEntity?.audioDurationMs ?: 0L)

    // Chapter-relative timeline calculation
    val chapterStartMs = currentChapter?.startMs ?: 0L
    val chapterEndMs = currentChapter?.endMs?.takeIf { it > chapterStartMs } ?: trackDurationMs.coerceAtLeast(1L)
    val chapterDurationMs = (chapterEndMs - chapterStartMs).coerceAtLeast(1L)
    val rawElapsedInChapter = (playback.currentPositionMs - chapterStartMs).coerceIn(0L, chapterDurationMs)

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubOffsetMs by remember { mutableFloatStateOf(rawElapsedInChapter.toFloat()) }
    val shownChapterElapsedMs = if (isScrubbing) scrubOffsetMs.toLong() else rawElapsedInChapter

    val shownAbsolutePosMs = chapterStartMs + shownChapterElapsedMs
    val rawBookRemainingMs = (trackDurationMs - shownAbsolutePosMs).coerceAtLeast(0L)
    val displayRemainingMs = if (prefs.showSpeedAdjustedTime && trackDurationMs > 0L) {
        (rawBookRemainingMs.toDouble() / playback.playbackSpeed.coerceIn(0.5f, 3.0f).toDouble()).roundToLong()
    } else {
        rawBookRemainingMs
    }

    val audioEffectsActive = prefs.eqEnabled || prefs.voiceLevelerEnabled || prefs.volumeBoostDb > 0.1f

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { scaffoldPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            // Optional player background treatment
            when (prefs.playerBackgroundStyle) {
                PlayerBackgroundStyle.COVER_GLOW -> {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    animatedGlowPrimary.copy(alpha = 0.28f),
                                    animatedGlowSecondary.copy(alpha = 0.10f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.5f, size.height * 0.34f),
                                radius = size.width * 0.95f
                            )
                        )
                    }
                }
                PlayerBackgroundStyle.COVER_BLUR -> {
                    if (!coverUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = coverUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(0.22f)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        MaterialTheme.colorScheme.background.copy(alpha = 0.65f),
                                        MaterialTheme.colorScheme.background.copy(alpha = 0.96f)
                                    )
                                )
                            )
                    )
                }
                PlayerBackgroundStyle.APP_BACKGROUND -> Unit
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 22.dp)
                    .padding(bottom = scaffoldPadding.calculateBottomPadding().coerceAtLeast(0.dp) + 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top Header Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = onNavigateBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Minimize player",
                            modifier = Modifier.size(30.dp)
                        )
                    }

                    Text(
                        text = activeAuthor ?: "",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                    )

                    Box {
                        IconButton(onClick = { showMoreMenu = true }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "Audio options")
                        }
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Skip Silence") },
                                trailingIcon = {
                                    Checkbox(checked = prefs.skipSilenceEnabled, onCheckedChange = null)
                                },
                                onClick = {
                                    scope.launch {
                                        container.preferencesRepository.updateSkipSilenceEnabled(!prefs.skipSilenceEnabled)
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Show chapter numbers") },
                                trailingIcon = {
                                    Checkbox(checked = prefs.showChapterNumbers, onCheckedChange = null)
                                },
                                onClick = {
                                    scope.launch {
                                        container.preferencesRepository.updateShowChapterNumbers(!prefs.showChapterNumbers)
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Mono Mixdown") },
                                trailingIcon = {
                                    Checkbox(checked = prefs.monoMixdownEnabled, onCheckedChange = null)
                                },
                                onClick = {
                                    scope.launch {
                                        container.preferencesRepository.updateMonoMixdownEnabled(!prefs.monoMixdownEnabled)
                                    }
                                }
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Voice Equalizer & Boost") },
                                leadingIcon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
                                onClick = {
                                    showMoreMenu = false
                                    showEqSheet = true
                                }
                            )
                            if (playback.seekHistory.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("Seek History (${playback.seekHistory.size})") },
                                    leadingIcon = { Icon(Icons.Rounded.History, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        showSeekHistorySheet = true
                                    }
                                )
                            }
                            if (playback.activeHasEpub || !bookEntity?.selectedEpubFileId.isNullOrBlank()) {
                                DropdownMenuItem(
                                    text = { Text("Open Synced EPUB") },
                                    leadingIcon = { Icon(Icons.Rounded.AutoStories, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        onOpenSyncedReader(bookId)
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.weight(0.55f))

                // Album Cover Art
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 18.dp,
                    modifier = Modifier
                        .widthIn(max = 310.dp)
                        .fillMaxWidth(0.84f)
                        .aspectRatio(1f)
                ) {
                    if (!coverUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = coverUrl,
                            contentDescription = activeTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Headphones,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(72.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.weight(0.55f))

                // Title, Chapter, and Read Handoff Pill
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = activeTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val chapterDisplay = when {
                            currentChapter == null -> "Audiobook Stream"
                            prefs.showChapterNumbers -> "${currentChapter.chapterIndex + 1}. ${currentChapter.title}"
                            else -> currentChapter.title
                        }
                        Text(
                            text = chapterDisplay,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )

                        if (playback.activeHasEpub || !bookEntity?.selectedEpubFileId.isNullOrBlank()) {
                            FilledTonalButton(
                                onClick = { onOpenSyncedReader(bookId) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                shape = CircleShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoStories,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Read", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Chapter-Relative Seekbar
                Column(modifier = Modifier.fillMaxWidth()) {
                    Slider(
                        value = shownChapterElapsedMs.toFloat().coerceIn(0f, chapterDurationMs.toFloat()),
                        onValueChange = {
                            isScrubbing = true
                            scrubOffsetMs = it
                        },
                        onValueChangeFinished = {
                            isScrubbing = false
                            val targetAbsMs = chapterStartMs + scrubOffsetMs.toLong()
                            container.playbackController.seekTo(
                                trackIndex = playback.currentTrackIndex,
                                positionMs = targetAbsMs,
                                autoPlay = playback.isPlaying,
                                reason = "Scrub"
                            )
                        },
                        valueRange = 0f..chapterDurationMs.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formatDurationMs(shownChapterElapsedMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val remainingLabel = if (trackDurationMs > 0L) {
                            formatRemainingHuman(displayRemainingMs)
                        } else {
                            "${playback.playbackSpeed}x"
                        }
                        Text(
                            text = remainingLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    scope.launch {
                                        container.preferencesRepository.updateShowSpeedAdjustedTime(!prefs.showSpeedAdjustedTime)
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                        Text(
                            text = formatDurationMs(chapterDurationMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Transport Controls Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { container.playbackController.previousChapter() },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous chapter",
                            modifier = Modifier.size(30.dp)
                        )
                    }

                    NumberedSkipButton(
                        isForward = false,
                        seconds = prefs.skipBackSeconds,
                        roundedStyle = prefs.rewindButtonStyle == RewindButtonStyle.ROUNDED,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            container.playbackController.skipBack(prefs.skipBackSeconds)
                        }
                    )

                    val cornerRadius by animateDpAsState(
                        targetValue = when (prefs.playButtonStyle) {
                            PlayButtonStyle.CIRCLE -> 37.dp
                            PlayButtonStyle.ROUNDED_SQUARE -> 20.dp
                            PlayButtonStyle.MORPHING -> if (playback.isPlaying) 22.dp else 37.dp
                        },
                        label = "playCorner"
                    )

                    Surface(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            container.playbackController.togglePlayPause()
                        },
                        shape = RoundedCornerShape(cornerRadius),
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(74.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (playback.isBuffering) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(28.dp),
                                    strokeWidth = 3.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(
                                    imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (playback.isPlaying) "Pause" else "Play",
                                    modifier = Modifier.size(38.dp)
                                )
                            }
                        }
                    }

                    NumberedSkipButton(
                        isForward = true,
                        seconds = prefs.skipForwardSeconds,
                        roundedStyle = prefs.rewindButtonStyle == RewindButtonStyle.ROUNDED,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            container.playbackController.skipForward(prefs.skipForwardSeconds)
                        }
                    )

                    IconButton(
                        onClick = { container.playbackController.nextChapter() },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Next chapter",
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Toggleable Hardware Volume Slider
                if (prefs.showPlayerVolumeControl) {
                    InlineMediaVolumeBar(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                } else {
                    Spacer(Modifier.weight(0.25f))
                }

                // Bottom 5-Action Row
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { showSpeedSheet = true },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text(
                            text = "${playback.playbackSpeed}x",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Box(contentAlignment = Alignment.TopEnd) {
                        IconButton(
                            onClick = { showEqSheet = true },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = "Voice Equalizer",
                                tint = if (audioEffectsActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (audioEffectsActive) {
                            Box(
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                    }

                    Box(contentAlignment = Alignment.TopEnd) {
                        IconButton(
                            onClick = { showSleepDialog = true },
                            modifier = Modifier.size(48.dp)
                        ) {
                            val sleepActive = playback.sleepRemainingMs > 0L || playback.sleepEndOfChapter
                            Icon(
                                imageVector = Icons.Rounded.Bedtime,
                                contentDescription = "Sleep Timer",
                                tint = if (sleepActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (playback.sleepRemainingMs > 0L || playback.sleepEndOfChapter) {
                            Box(
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            if (playback.seekHistory.isEmpty()) {
                                scope.launch { snackbarHostState.showSnackbar("No previous seek positions yet") }
                            } else {
                                showSeekHistorySheet = true
                            }
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = "Undo Seek History",
                            tint = if (playback.seekHistory.isNotEmpty()) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            }
                        )
                    }

                    IconButton(
                        onClick = { showChaptersSheet = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                            contentDescription = "Chapters"
                        )
                    }
                }
            }
        }
    }

    if (showEqSheet) {
        VoiceEqualizerSheet(
            preferences = prefs,
            onDismiss = { showEqSheet = false },
            onToggleEq = { enabled -> scope.launch { container.preferencesRepository.updateEqEnabled(enabled) } },
            onSelectPreset = { preset -> scope.launch { container.preferencesRepository.applyVoiceEqPreset(preset) } },
            onChangeBandGain = { band, gain -> scope.launch { container.preferencesRepository.updateCustomEqBand(band, gain) } },
            onToggleVoiceLeveler = { enabled -> scope.launch { container.preferencesRepository.updateVoiceLevelerEnabled(enabled) } },
            onChangeVolumeBoost = { boost -> scope.launch { container.preferencesRepository.updateVolumeBoostDb(boost) } },
            onToggleSkipSilence = { enabled -> scope.launch { container.preferencesRepository.updateSkipSilenceEnabled(enabled) } },
            onToggleMonoMixdown = { enabled -> scope.launch { container.preferencesRepository.updateMonoMixdownEnabled(enabled) } }
        )
    }

    if (showSpeedSheet) {
        ModalBottomSheet(onDismissRequest = { showSpeedSheet = false }) {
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
                        String.format(Locale.US, "%.2fx", playback.playbackSpeed),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
                Slider(
                    value = playback.playbackSpeed,
                    onValueChange = { raw ->
                        val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.5f, 3.0f)
                        container.playbackController.setSpeed(snapped)
                    },
                    valueRange = 0.5f..3.0f
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(0.8f, 1.0f, 1.15f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f).forEach { preset ->
                        FilterChip(
                            selected = kotlin.math.abs(playback.playbackSpeed - preset) < 0.03f,
                            onClick = { container.playbackController.setSpeed(preset) },
                            label = { Text("${preset}x") }
                        )
                    }
                }
            }
        }
    }

    if (showSleepDialog) {
        AlertDialog(
            onDismissRequest = { showSleepDialog = false },
            title = {
                val activeText = when {
                    playback.sleepEndOfChapter -> "Sleep · End of Chapter (${formatDurationMs(playback.sleepRemainingMs)})"
                    playback.sleepRemainingMs > 0L -> "Sleep · ${formatDurationMs(playback.sleepRemainingMs)}"
                    else -> "Sleep Timer"
                }
                Text(activeText)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(10, 15, 30, 45, 60).forEach { mins ->
                            FilterChip(
                                selected = false,
                                onClick = {
                                    container.playbackController.setSleepTimerMinutes(mins)
                                    showSleepDialog = false
                                },
                                label = { Text("${mins}m") }
                            )
                        }
                    }
                    TextButton(
                        onClick = {
                            container.playbackController.setSleepTimerEndOfChapter()
                            showSleepDialog = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("End of current chapter")
                    }
                    if (playback.sleepRemainingMs > 0L || playback.sleepEndOfChapter) {
                        TextButton(
                            onClick = {
                                container.playbackController.extendSleepTimer(10)
                                showSleepDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Add +10 minutes")
                        }
                        TextButton(
                            onClick = {
                                container.playbackController.cancelSleepTimer()
                                showSleepDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Turn Off Timer", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Shake to add +10 min during fade",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        Switch(
                            checked = prefs.shakeToExtendSleep,
                            onCheckedChange = { enabled ->
                                scope.launch { container.preferencesRepository.updateShakeToExtendSleep(enabled) }
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSleepDialog = false }) { Text("Close") }
            }
        )
    }

    if (showSeekHistorySheet) {
        SeekHistorySheet(
            entries = playback.seekHistory,
            onDismiss = { showSeekHistorySheet = false },
            onRestore = { entry ->
                container.playbackController.restoreSeekEntry(entry)
                showSeekHistorySheet = false
            }
        )
    }

    if (showChaptersSheet) {
        PlayerChaptersSheet(
            chapters = playback.chapters,
            activeChapterIndex = currentChapter?.chapterIndex ?: -1,
            showChapterNumbers = prefs.showChapterNumbers,
            onDismiss = { showChaptersSheet = false },
            onSelectChapter = { ch ->
                container.playbackController.seekToChapter(ch, autoPlay = playback.isPlaying)
                showChaptersSheet = false
            }
        )
    }
}

@Composable
private fun NumberedSkipButton(
    isForward: Boolean,
    seconds: Int,
    roundedStyle: Boolean,
    onClick: () -> Unit
) {
    val contentColor = MaterialTheme.colorScheme.onSurface
    Box(
        modifier = Modifier
            .size(54.dp)
            .clip(if (roundedStyle) CircleShape else RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(34.dp)) {
            val strokePx = 2.4.dp.toPx()
            val arcMargin = strokePx * 1.4f
            val arcSize = Size(size.width - arcMargin * 2f, size.height - arcMargin * 2f)
            val topLeft = Offset(arcMargin, arcMargin)
            if (isForward) {
                drawArc(
                    color = contentColor,
                    startAngle = -55f,
                    sweepAngle = 290f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
                // Arrow head near top right
                val tipX = size.width * 0.68f
                val tipY = size.height * 0.16f
                drawLine(
                    color = contentColor,
                    start = Offset(tipX - 5.dp.toPx(), tipY - 2.dp.toPx()),
                    end = Offset(tipX, tipY + 1.5.dp.toPx()),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = contentColor,
                    start = Offset(tipX, tipY + 1.5.dp.toPx()),
                    end = Offset(tipX - 5.dp.toPx(), tipY + 5.dp.toPx()),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round
                )
            } else {
                drawArc(
                    color = contentColor,
                    startAngle = -125f,
                    sweepAngle = -290f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
                val tipX = size.width * 0.32f
                val tipY = size.height * 0.16f
                drawLine(
                    color = contentColor,
                    start = Offset(tipX + 5.dp.toPx(), tipY - 2.dp.toPx()),
                    end = Offset(tipX, tipY + 1.5.dp.toPx()),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = contentColor,
                    start = Offset(tipX, tipY + 1.5.dp.toPx()),
                    end = Offset(tipX + 5.dp.toPx(), tipY + 5.dp.toPx()),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round
                )
            }
        }
        Text(
            text = seconds.toString(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = contentColor
        )
    }
}

@Composable
private fun InlineMediaVolumeBar(modifier: Modifier = Modifier) {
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeekHistorySheet(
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
private fun PlayerChaptersSheet(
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
