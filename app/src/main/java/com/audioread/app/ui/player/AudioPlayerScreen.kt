package com.audioread.app.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.audioread.app.AppContainer
import com.audioread.app.data.parser.CoverArtUtils
import com.audioread.app.data.prefs.PlayerBackgroundStyle
import com.audioread.app.data.prefs.ReadingMode
import com.audioread.app.data.prefs.RewindButtonStyle
import com.audioread.app.data.prefs.UserPreferences
import com.audioread.app.playback.AudioWaveformBus
import com.audioread.app.ui.common.formatDurationMs
import com.audioread.app.ui.common.formatRemainingHuman
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class)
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
    val waveformLevels by AudioWaveformBus.levels.collectAsStateWithLifecycle()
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

    // Prioritize embedded media cover -> full-res Drive/local cover -> upgraded thumbnail
    val mediaCoverFileUri = playback.activeMediaCoverPath?.let { "file://$it" }
    val highResUrl = remember(mediaCoverFileUri, playback.activeHighResCoverUrl, bookEntity?.coverThumbnailLink, playback.activeCoverUrl) {
        mediaCoverFileUri
            ?: playback.activeHighResCoverUrl
            ?: CoverArtUtils.upgradeDriveThumbnailUrl(bookEntity?.coverThumbnailLink, 1200)
            ?: CoverArtUtils.upgradeDriveThumbnailUrl(playback.activeCoverUrl, 1200)
    }
    val coverModel: Any? = remember(playback.activeMediaCoverPath, highResUrl) {
        playback.activeMediaCoverPath?.let { File(it) } ?: highResUrl
    }

    var paletteColors by remember { mutableStateOf<CoverPaletteColors?>(null) }
    LaunchedEffect(highResUrl) {
        paletteColors = CoverPaletteExtractor.extract(context, highResUrl)
    }

    var showMoreMenu by remember { mutableStateOf(false) }
    var showEqSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showSleepSheet by remember { mutableStateOf(false) }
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
    val trackDurationMs = (playback.durationMs.takeIf { it > 0L } ?: (bookEntity?.audioDurationMs ?: 0L)).coerceAtLeast(1L)
    val hasEpub = playback.activeHasEpub || !bookEntity?.selectedEpubFileId.isNullOrBlank()

    // Full-track progress timeline so chapter-start dots map accurately across the entire book
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }
    val liveFraction = (playback.currentPositionMs.toFloat() / trackDurationMs.toFloat()).coerceIn(0f, 1f)
    val shownFraction = if (isScrubbing) scrubFraction else liveFraction
    val shownPosMs = (shownFraction * trackDurationMs.toFloat()).roundToLong().coerceIn(0L, trackDurationMs)

    val rawRemainingMs = (trackDurationMs - shownPosMs).coerceAtLeast(0L)
    val displayRemainingMs = if (prefs.showSpeedAdjustedTime && trackDurationMs > 0L) {
        (rawRemainingMs.toDouble() / playback.playbackSpeed.coerceIn(0.5f, 3.0f).toDouble()).roundToLong()
    } else {
        rawRemainingMs
    }

    val chapterDots = remember(playback.chapters, trackDurationMs, playback.currentTrackIndex) {
        computeChapterDotFractions(
            chapters = playback.chapters,
            totalDurationMs = trackDurationMs,
            currentTrackIndex = playback.currentTrackIndex
        )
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
                    if (coverModel != null) {
                        AsyncImage(
                            model = coverModel,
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
                    .padding(bottom = scaffoldPadding.calculateBottomPadding().coerceAtLeast(0.dp) + 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top Header Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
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
                            if (hasEpub) {
                                DropdownMenuItem(
                                    text = { Text("Open Synced EPUB") },
                                    leadingIcon = { Icon(Icons.Rounded.AutoStories, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        scope.launch {
                                            container.preferencesRepository.updateReadingMode(ReadingMode.READ_AUDIO)
                                        }
                                        onOpenSyncedReader(bookId)
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.weight(0.35f))

                // High-Resolution Media Cover Art
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 18.dp,
                    modifier = Modifier
                        .widthIn(max = 296.dp)
                        .fillMaxWidth(0.80f)
                        .aspectRatio(1f)
                ) {
                    if (coverModel != null) {
                        AsyncImage(
                            model = coverModel,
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

                Spacer(Modifier.weight(0.35f))

                // Title, Chapter & 3-Mode Switcher Pill
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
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
                        val previewChapter = if (isScrubbing && playback.chapters.isNotEmpty()) {
                            playback.chapters.lastOrNull {
                                it.trackIndex == playback.currentTrackIndex && it.startMs <= shownPosMs
                            } ?: currentChapter
                        } else {
                            currentChapter
                        }
                        val chapterDisplay = when {
                            previewChapter == null -> "Audiobook Stream"
                            prefs.showChapterNumbers -> "${previewChapter.chapterIndex + 1}. ${previewChapter.title}"
                            else -> previewChapter.title
                        }
                        Text(
                            text = chapterDisplay,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )

                        if (hasEpub) {
                            ReadingModeSwitcherPill(
                                currentMode = ReadingMode.AUDIO_ONLY,
                                hasEpub = true,
                                hasAudio = true,
                                onSelectMode = { mode ->
                                    if (mode == ReadingMode.READ_ONLY || mode == ReadingMode.READ_AUDIO) {
                                        scope.launch {
                                            container.preferencesRepository.updateReadingMode(mode)
                                        }
                                        onOpenSyncedReader(bookId)
                                    }
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Chapter-Dotted Full-Book Seekbar
                Column(modifier = Modifier.fillMaxWidth()) {
                    ChapterDottedSeekBar(
                        currentFraction = shownFraction,
                        chapterDotFractions = chapterDots,
                        onScrubFraction = { frac ->
                            isScrubbing = true
                            scrubFraction = frac
                        },
                        onScrubFinished = { frac ->
                            isScrubbing = false
                            val targetAbsMs = (frac * trackDurationMs.toFloat()).roundToLong().coerceIn(0L, trackDurationMs)
                            container.playbackController.seekTo(
                                trackIndex = playback.currentTrackIndex,
                                positionMs = targetAbsMs,
                                autoPlay = playback.isPlaying,
                                reason = "Scrub"
                            )
                        }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formatDurationMs(shownPosMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val remainingLabel = if (playback.durationMs > 0L || (bookEntity?.audioDurationMs ?: 0L) > 0L) {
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
                            text = formatDurationMs(trackDurationMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Unified Transport Row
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

                    ClearSkipButton(
                        isForward = false,
                        seconds = prefs.skipBackSeconds,
                        roundedStyle = prefs.rewindButtonStyle == RewindButtonStyle.ROUNDED,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            container.playbackController.skipBack(prefs.skipBackSeconds)
                        }
                    )

                    PlayPauseMorphButton(
                        isPlaying = playback.isPlaying,
                        isBuffering = playback.isBuffering,
                        style = prefs.playButtonStyle,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            container.playbackController.togglePlayPause()
                        },
                        sizeDp = 74.dp
                    )

                    ClearSkipButton(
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

                Spacer(Modifier.height(10.dp))

                if (prefs.showPlayerVolumeControl) {
                    InlineMediaVolumeBar(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                }

                // Bottom 5-Action Utility Bar
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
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
                            onClick = { showSleepSheet = true },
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

                // Live Aesthetic Active Sound Graph filling the bottom space cleanly
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 4.dp)
                ) {
                    LiveAudioWaveformGraph(
                        levels = waveformLevels,
                        isPlaying = playback.isPlaying,
                        primaryColor = animatedGlowPrimary,
                        secondaryColor = animatedGlowSecondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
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
        SpeedControlSheet(
            playbackSpeed = playback.playbackSpeed,
            onDismiss = { showSpeedSheet = false },
            onSpeedChange = { container.playbackController.setSpeed(it) }
        )
    }

    if (showSleepSheet) {
        SleepTimerSheet(
            sleepRemainingMs = playback.sleepRemainingMs,
            sleepEndOfChapter = playback.sleepEndOfChapter,
            shakeToExtendSleep = prefs.shakeToExtendSleep,
            onDismiss = { showSleepSheet = false },
            onSetSleepMinutes = { container.playbackController.setSleepTimerMinutes(it) },
            onSetSleepEndOfChapter = { container.playbackController.setSleepTimerEndOfChapter() },
            onExtendSleep = { container.playbackController.extendSleepTimer(it) },
            onCancelSleep = { container.playbackController.cancelSleepTimer() },
            onToggleShakeExtend = { enabled ->
                scope.launch { container.preferencesRepository.updateShakeToExtendSleep(enabled) }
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
