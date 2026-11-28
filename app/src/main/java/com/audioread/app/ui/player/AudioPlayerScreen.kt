package com.audioread.app.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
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
import com.audioread.app.ui.theme.AtmosphericCoverBackdrop
import com.audioread.app.ui.theme.GlassIconButton
import com.audioread.app.ui.theme.GlassPanel
import com.audioread.app.ui.theme.GlassPill
import com.audioread.app.ui.theme.GlassTokens
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToLong

@Composable
fun AudioPlayerScreen(
    bookId: String,
    container: AppContainer,
    onNavigateBack: () -> Unit,
    onOpenSyncedReader: (String) -> Unit,
    onReauthorizeDrive: (() -> Unit)? = null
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
    val highResUrl = remember(
        mediaCoverFileUri,
        playback.activeHighResCoverUrl,
        bookEntity?.coverThumbnailLink,
        playback.activeCoverUrl
    ) {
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
    val targetWave = paletteColors?.waveAccent ?: MaterialTheme.colorScheme.primary
    val animatedWaveAccent by animateColorAsState(
        targetValue = lerp(targetWave, MaterialTheme.colorScheme.primary, 0.24f),
        label = "waveAccent"
    )

    val activeTitle = playback.activeTitle.ifBlank { bookEntity?.title ?: "Audiobook" }
    val activeAuthor = playback.activeAuthor ?: bookEntity?.author
    val currentChapter = playback.currentChapter
    val trackDurationMs = (playback.durationMs.takeIf { it > 0L } ?: (bookEntity?.audioDurationMs ?: 0L)).coerceAtLeast(1L)
    val hasEpub = playback.activeHasEpub || !bookEntity?.selectedEpubFileId.isNullOrBlank()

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
    val sleepActive = playback.sleepRemainingMs > 0L || playback.sleepEndOfChapter
    val isDark = GlassTokens.isDarkSurface()

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize()) {
            AtmosphericCoverBackdrop(
                coverModel = coverModel,
                glowPrimary = animatedGlowPrimary,
                glowSecondary = animatedGlowSecondary,
                waveAccent = animatedWaveAccent,
                isPlaying = playback.isPlaying,
                enabled = prefs.playerBackgroundStyle != PlayerBackgroundStyle.APP_BACKGROUND
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top Floating Glass Chrome
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .height(48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    GlassIconButton(
                        onClick = onNavigateBack,
                        size = 44.dp
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Minimize player",
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    Text(
                        text = activeAuthor ?: "",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.80f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
                    )

                    Box {
                        GlassIconButton(
                            onClick = { showMoreMenu = true },
                            size = 44.dp
                        ) {
                            Icon(
                                Icons.Rounded.MoreVert,
                                contentDescription = "Audio options",
                                modifier = Modifier.size(20.dp)
                            )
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
                                text = { Text("Voice & Clarity") },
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

                // Centered Sculpted Artwork Hero
                val coverScale by animateFloatAsState(
                    targetValue = if (playback.isPlaying) 1.0f else 0.945f,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "coverScale"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val coverShape = RoundedCornerShape(28.dp)
                    Surface(
                        shape = coverShape,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(
                            width = 1.dp,
                            brush = GlassTokens.specularBorderBrush(isDark, accent = animatedWaveAccent)
                        ),
                        modifier = Modifier
                            .widthIn(max = 312.dp)
                            .fillMaxWidth(0.84f)
                            .aspectRatio(1f)
                            .scale(coverScale)
                            .shadow(
                                elevation = if (playback.isPlaying) 28.dp else 14.dp,
                                shape = coverShape,
                                ambientColor = animatedGlowPrimary,
                                spotColor = animatedGlowSecondary
                            )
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
                }

                // Borderless Liquid Silk Harmonic Wave gliding between cover art and glass control deck
                LiquidSilkWaveform(
                    levels = waveformLevels,
                    isPlaying = playback.isPlaying,
                    primaryColor = animatedGlowPrimary,
                    secondaryColor = animatedGlowSecondary,
                    accentColor = animatedWaveAccent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .padding(vertical = 2.dp)
                )

                Spacer(Modifier.height(6.dp))

                val playbackError = playback.errorMessage
                if (!playbackError.isNullOrBlank()) {
                    PlaybackErrorBanner(
                        message = playbackError,
                        onRetry = { container.playbackController.retryActiveBook() },
                        onDismiss = { container.playbackController.clearError() },
                        onReconnectDrive = onReauthorizeDrive,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                    )
                }

                // Bottom-Anchored Frosted Glass Control Deck (ergonomic one-thumb zone, zero dead bottom void)
                GlassPanel(
                    shape = RoundedCornerShape(28.dp),
                    accentTint = animatedWaveAccent,
                    shadowElevation = 18.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .padding(bottom = 10.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Title, Chapter & 3-Mode Switcher
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                text = activeTitle,
                                style = MaterialTheme.typography.titleLarge,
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
                                    style = MaterialTheme.typography.bodyMedium,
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

                        // Chapter-Dotted Full-Book Seekbar + Tabular Time Labels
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
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = formatDurationMs(shownPosMs),
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val remainingLabel = if (playback.durationMs > 0L || (bookEntity?.audioDurationMs ?: 0L) > 0L) {
                                    formatRemainingHuman(displayRemainingMs)
                                } else {
                                    "${playback.playbackSpeed}x"
                                }
                                Text(
                                    text = remainingLabel,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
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
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Unified Transport Row with Corrected Canonical Skip Icons
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { container.playbackController.previousChapter() },
                                modifier = Modifier.size(46.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipPrevious,
                                    contentDescription = "Previous chapter",
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            ClearSkipButton(
                                isForward = false,
                                seconds = prefs.skipBackSeconds,
                                roundedStyle = prefs.rewindButtonStyle == RewindButtonStyle.ROUNDED,
                                buttonSize = 52.dp,
                                canvasSize = 38.dp,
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
                                sizeDp = 68.dp
                            )

                            ClearSkipButton(
                                isForward = true,
                                seconds = prefs.skipForwardSeconds,
                                roundedStyle = prefs.rewindButtonStyle == RewindButtonStyle.ROUNDED,
                                buttonSize = 52.dp,
                                canvasSize = 38.dp,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    container.playbackController.skipForward(prefs.skipForwardSeconds)
                                }
                            )

                            IconButton(
                                onClick = { container.playbackController.nextChapter() },
                                modifier = Modifier.size(46.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = "Next chapter",
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }

                        if (prefs.showPlayerVolumeControl) {
                            InlineMediaVolumeBar(modifier = Modifier.fillMaxWidth())
                        }

                        // Inner Frosted Glass 5-Action Utility Dock
                        GlassPill(
                            shape = CircleShape,
                            accentTint = if (audioEffectsActive || sleepActive) MaterialTheme.colorScheme.primary else Color.Transparent,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = { showSpeedSheet = true },
                                    modifier = Modifier.height(44.dp)
                                ) {
                                    Text(
                                        text = "${playback.playbackSpeed}x",
                                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }

                                Box(contentAlignment = Alignment.TopEnd) {
                                    IconButton(
                                        onClick = { showEqSheet = true },
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.GraphicEq,
                                            contentDescription = "Voice & Clarity",
                                            tint = if (audioEffectsActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    if (audioEffectsActive) {
                                        Box(
                                            modifier = Modifier
                                                .padding(9.dp)
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary)
                                        )
                                    }
                                }

                                Box(contentAlignment = Alignment.TopEnd) {
                                    IconButton(
                                        onClick = { showSleepSheet = true },
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Bedtime,
                                            contentDescription = "Sleep Timer",
                                            tint = if (sleepActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    if (sleepActive) {
                                        Box(
                                            modifier = Modifier
                                                .padding(9.dp)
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
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.History,
                                        contentDescription = "Jump History",
                                        tint = if (playback.seekHistory.isNotEmpty()) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                        }
                                    )
                                }

                                IconButton(
                                    onClick = { showChaptersSheet = true },
                                    modifier = Modifier.size(44.dp)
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
