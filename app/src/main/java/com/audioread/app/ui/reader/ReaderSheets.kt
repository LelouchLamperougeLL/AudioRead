package com.audioread.app.ui.reader

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.text.HtmlCompat
import coil.compose.AsyncImage
import com.audioread.app.data.db.AudioChapterEntity
import com.audioread.app.data.db.ChapterLinkEntity
import com.audioread.app.data.db.HighlightEntity
import com.audioread.app.data.parser.CoverArtUtils
import com.audioread.app.data.parser.EpubTocItem
import com.audioread.app.data.prefs.ReaderFlowMode
import com.audioread.app.data.prefs.ReaderPageAnimation
import com.audioread.app.data.prefs.ReaderTextAlign
import com.audioread.app.data.prefs.ReaderTheme
import com.audioread.app.data.prefs.RewindButtonStyle
import com.audioread.app.data.prefs.UserPreferences
import com.audioread.app.playback.SeekHistoryEntry
import com.audioread.app.playback.VoiceEqPreset
import com.audioread.app.ui.common.formatDurationMs
import com.audioread.app.ui.common.formatRemainingHuman
import com.audioread.app.ui.player.ChapterDottedSeekBar
import com.audioread.app.ui.player.ClearSkipButton
import com.audioread.app.ui.player.CoverPaletteColors
import com.audioread.app.ui.player.CoverPaletteExtractor
import com.audioread.app.ui.player.InlineMediaVolumeBar
import com.audioread.app.ui.player.PlayPauseMorphButton
import com.audioread.app.ui.player.PlaybackErrorBanner
import com.audioread.app.ui.player.PlayerChaptersSheet
import com.audioread.app.ui.player.SeekHistorySheet
import com.audioread.app.ui.player.SleepTimerSheet
import com.audioread.app.ui.player.SpeedControlSheet
import com.audioread.app.ui.player.VoiceEqualizerSheet
import com.audioread.app.ui.player.computeChapterDotFractions
import com.audioread.app.ui.theme.GlassBottomSheet
import com.audioread.app.ui.theme.GlassIconButton
import com.audioread.app.ui.theme.GlassPanel
import com.audioread.app.ui.theme.GlassPill
import com.audioread.app.ui.theme.GlassSectionButton
import com.audioread.app.ui.theme.GlassTokens
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@Composable
fun ExpandedAudioPlayerSheet(
    state: ReaderUiState,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipBack: () -> Unit,
    onSkipForward: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onSeekToMs: (Long) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onSetSleepMinutes: (Int) -> Unit,
    onSetSleepEndOfChapter: () -> Unit,
    onExtendSleep: (Int) -> Unit,
    onCancelSleep: () -> Unit,
    onToggleShakeExtend: (Boolean) -> Unit,
    onRestoreSeekEntry: (SeekHistoryEntry) -> Unit,
    onJumpAudioChapter: (AudioChapterEntity) -> Unit,
    onToggleEq: (Boolean) -> Unit,
    onSelectEqPreset: (VoiceEqPreset) -> Unit,
    onChangeEqBandGain: (Int, Float) -> Unit,
    onToggleVoiceLeveler: (Boolean) -> Unit,
    onChangeVolumeBoost: (Float) -> Unit,
    onToggleSkipSilence: (Boolean) -> Unit,
    onToggleMonoMixdown: (Boolean) -> Unit,
    onSyncAudioToText: () -> Unit,
    onSyncTextToAudio: () -> Unit,
    onOpenFullPlayer: (() -> Unit)? = null,
    onRetryAudio: (() -> Unit)? = null,
    onDismissAudioError: (() -> Unit)? = null,
    onReauthorizeDrive: (() -> Unit)? = null,
    readAloud: ReadAloudUiState? = null,
    readAloudFontSp: Int = 18,
    onReadAloudFontSize: (Int) -> Unit = {},
    onOpenVoicePicker: () -> Unit = {},
    onSyncNarrationToPage: () -> Unit = {},
    onNarrationPrevSentence: () -> Unit = {},
    onNarrationNextSentence: () -> Unit = {}
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val playback = state.playbackState
    val prefs = state.preferences
    val currentChapter = playback.currentChapter
    val trackDurationMs = (playback.durationMs.takeIf { it > 0L } ?: (state.book?.audioDurationMs ?: 0L)).coerceAtLeast(1L)

    var showEqSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showSleepSheet by remember { mutableStateOf(false) }
    var showSeekHistorySheet by remember { mutableStateOf(false) }
    var showAudioChaptersSheet by remember { mutableStateOf(false) }

    val mediaCoverFileUri = playback.activeMediaCoverPath?.let { "file://$it" }
    val highResUrl = remember(mediaCoverFileUri, playback.activeHighResCoverUrl, state.book?.coverThumbnailLink, playback.activeCoverUrl) {
        mediaCoverFileUri
            ?: playback.activeHighResCoverUrl
            ?: CoverArtUtils.upgradeDriveThumbnailUrl(state.book?.coverThumbnailLink, 1000)
            ?: CoverArtUtils.upgradeDriveThumbnailUrl(playback.activeCoverUrl, 1000)
    }
    val coverModel: Any? = remember(playback.activeMediaCoverPath, highResUrl) {
        playback.activeMediaCoverPath?.let { File(it) } ?: highResUrl
    }

    var paletteColors by remember { mutableStateOf<CoverPaletteColors?>(null) }
    LaunchedEffect(highResUrl) {
        paletteColors = CoverPaletteExtractor.extract(context, highResUrl)
    }

    val glowPrimary by animateColorAsState(
        targetValue = paletteColors?.glowPrimary ?: MaterialTheme.colorScheme.primary,
        label = "sheetGlowPrimary"
    )
    val glowSecondary by animateColorAsState(
        targetValue = paletteColors?.glowSecondary ?: MaterialTheme.colorScheme.secondary,
        label = "sheetGlowSecondary"
    )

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

    GlassBottomSheet(
        onDismissRequest = onDismiss,
        accentGlow = glowPrimary,
        secondaryGlow = glowSecondary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header: Embedded Media Cover + Book/Chapter + Expand Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, GlassTokens.specularBorderBrush(isDark)),
                    shadowElevation = 8.dp,
                    modifier = Modifier.size(56.dp)
                ) {
                    if (coverModel != null) {
                        AsyncImage(
                            model = coverModel,
                            contentDescription = state.book?.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.Headphones,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = state.book?.title.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val previewChapter = if (isScrubbing && playback.chapters.isNotEmpty()) {
                        playback.chapters.lastOrNull {
                            it.trackIndex == playback.currentTrackIndex && it.startMs <= shownPosMs
                        } ?: currentChapter
                    } else {
                        currentChapter
                    }
                    Text(
                        text = previewChapter?.title ?: "Audiobook Stream",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (sleepActive) {
                        val label = if (playback.sleepEndOfChapter) {
                            "Sleep · End of chapter (${formatDurationMs(playback.sleepRemainingMs)})"
                        } else {
                            "Sleep in ${formatDurationMs(playback.sleepRemainingMs)}"
                        }
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }

                if (onOpenFullPlayer != null) {
                    GlassIconButton(onClick = onOpenFullPlayer, size = 42.dp) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInFull,
                            contentDescription = "Open full audiobook player",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (readAloud != null) {
                NarrationReadAlongSection(
                    state = readAloud,
                    fontSp = readAloudFontSp,
                    onFontSize = onReadAloudFontSize,
                    onOpenVoicePicker = onOpenVoicePicker,
                    onSyncToPage = onSyncNarrationToPage,
                    onPreviousSentence = onNarrationPrevSentence,
                    onNextSentence = onNarrationNextSentence
                )
            }

            val audioError = playback.errorMessage
            if (!audioError.isNullOrBlank()) {
                PlaybackErrorBanner(
                    message = audioError,
                    onRetry = { onRetryAudio?.invoke() },
                    onDismiss = { onDismissAudioError?.invoke() },
                    onReconnectDrive = onReauthorizeDrive
                )
            }

            // Dotted Chapter-Start Seekbar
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
                        val targetMs = (frac * trackDurationMs.toFloat()).roundToLong().coerceIn(0L, trackDurationMs)
                        onSeekToMs(targetMs)
                    }
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatDurationMs(shownPosMs),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (playback.durationMs > 0L || (state.book?.audioDurationMs ?: 0L) > 0L) {
                        Text(
                            text = formatRemainingHuman(displayRemainingMs),
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = formatDurationMs(trackDurationMs),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Shared Transport Row (no waveform in popup player)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onPrevChapter, modifier = Modifier.size(46.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous chapter", modifier = Modifier.size(28.dp))
                }
                ClearSkipButton(
                    isForward = false,
                    seconds = prefs.skipBackSeconds,
                    roundedStyle = prefs.rewindButtonStyle == RewindButtonStyle.ROUNDED,
                    buttonSize = 50.dp,
                    canvasSize = 36.dp,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSkipBack()
                    }
                )
                PlayPauseMorphButton(
                    isPlaying = playback.isPlaying,
                    isBuffering = playback.isBuffering,
                    style = prefs.playButtonStyle,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onTogglePlayPause()
                    },
                    sizeDp = 64.dp
                )
                ClearSkipButton(
                    isForward = true,
                    seconds = prefs.skipForwardSeconds,
                    roundedStyle = prefs.rewindButtonStyle == RewindButtonStyle.ROUNDED,
                    buttonSize = 50.dp,
                    canvasSize = 36.dp,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSkipForward()
                    }
                )
                IconButton(onClick = onNextChapter, modifier = Modifier.size(46.dp)) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next chapter", modifier = Modifier.size(28.dp))
                }
            }

            if (prefs.showPlayerVolumeControl) {
                InlineMediaVolumeBar(modifier = Modifier.fillMaxWidth())
            }

            // Frosted 5-Action Utility Dock (identical to AudioPlayerScreen)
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
                        IconButton(onClick = { showEqSheet = true }, modifier = Modifier.size(44.dp)) {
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
                        IconButton(onClick = { showSleepSheet = true }, modifier = Modifier.size(44.dp)) {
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
                        onClick = { showSeekHistorySheet = true },
                        enabled = playback.seekHistory.isNotEmpty(),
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
                        onClick = { showAudioChaptersSheet = true },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                            contentDescription = "Audio Chapters"
                        )
                    }
                }
            }

            // Cohesive Text <-> Audio Chapter Sync Pill Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onSyncTextToAudio,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).height(46.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Icon(Icons.Rounded.AutoStories, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Text -> Audio", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = onSyncAudioToText,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).height(46.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Audio -> Text", maxLines = 1)
                }
            }
        }
    }

    if (showEqSheet) {
        VoiceEqualizerSheet(
            preferences = prefs,
            onDismiss = { showEqSheet = false },
            onToggleEq = onToggleEq,
            onSelectPreset = onSelectEqPreset,
            onChangeBandGain = onChangeEqBandGain,
            onToggleVoiceLeveler = onToggleVoiceLeveler,
            onChangeVolumeBoost = onChangeVolumeBoost,
            onToggleSkipSilence = onToggleSkipSilence,
            onToggleMonoMixdown = onToggleMonoMixdown
        )
    }

    if (showSpeedSheet) {
        SpeedControlSheet(
            playbackSpeed = playback.playbackSpeed,
            onDismiss = { showSpeedSheet = false },
            onSpeedChange = onSpeedChange
        )
    }

    if (showSleepSheet) {
        SleepTimerSheet(
            sleepRemainingMs = playback.sleepRemainingMs,
            sleepEndOfChapter = playback.sleepEndOfChapter,
            shakeToExtendSleep = prefs.shakeToExtendSleep,
            onDismiss = { showSleepSheet = false },
            onSetSleepMinutes = onSetSleepMinutes,
            onSetSleepEndOfChapter = onSetSleepEndOfChapter,
            onExtendSleep = onExtendSleep,
            onCancelSleep = onCancelSleep,
            onToggleShakeExtend = onToggleShakeExtend
        )
    }

    if (showSeekHistorySheet) {
        SeekHistorySheet(
            entries = playback.seekHistory,
            onDismiss = { showSeekHistorySheet = false },
            onRestore = { entry ->
                onRestoreSeekEntry(entry)
                showSeekHistorySheet = false
            }
        )
    }

    if (showAudioChaptersSheet) {
        PlayerChaptersSheet(
            chapters = playback.chapters,
            activeChapterIndex = currentChapter?.chapterIndex ?: -1,
            showChapterNumbers = prefs.showChapterNumbers,
            onDismiss = { showAudioChaptersSheet = false },
            onSelectChapter = { ch ->
                onJumpAudioChapter(ch)
                showAudioChaptersSheet = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChaptersAndPairingSheet(
    state: ReaderUiState,
    initialTabIndex: Int? = null,
    onDismiss: () -> Unit,
    onJumpEpubOnly: (EpubTocItem) -> Unit,
    onJumpAudioOnly: (AudioChapterEntity) -> Unit,
    onJumpBothToLink: (ChapterLinkEntity) -> Unit,
    onRelinkChapter: (EpubTocItem, AudioChapterEntity) -> Unit,
    onOpenBookInfo: () -> Unit,
    onJumpHighlight: (HighlightEntity) -> Unit = {},
    onEditHighlight: (HighlightEntity) -> Unit = {},
    onDeleteHighlight: (HighlightEntity) -> Unit = {},
    onExportHighlightsMarkdown: () -> Unit = {}
) {
    val defaultTab = initialTabIndex ?: when {
        state.epubToc.isNotEmpty() -> 0
        state.chapterLinks.isNotEmpty() -> 2
        else -> 3
    }
    var selectedTab by remember(initialTabIndex) { mutableIntStateOf(defaultTab) }
    var relinkingEpub by remember { mutableStateOf<EpubTocItem?>(null) }
    var highlightColorFilter by remember { mutableStateOf<HighlightColor?>(null) }
    var notesOnlyFilter by remember { mutableStateOf(false) }

    GlassBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val thumbUrl = CoverArtUtils.upgradeDriveThumbnailUrl(state.book?.coverThumbnailLink, 400)
                if (!thumbUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = thumbUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(width = 40.dp, height = 58.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.size(width = 40.dp, height = 58.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null, modifier = Modifier.size(20.dp))
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.bookMetadata?.title?.ifBlank { state.book?.title.orEmpty() }
                            ?: state.book?.title.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val author = state.bookMetadata?.author?.ifBlank { state.book?.author.orEmpty() }
                        ?: state.book?.author.orEmpty()
                    if (author.isNotBlank()) {
                        Text(
                            text = author,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(onClick = onOpenBookInfo, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.Info, contentDescription = "Book info")
                }
            }

            PrimaryScrollableTabRow(
                selectedTabIndex = selectedTab,
                edgePadding = 12.dp,
                containerColor = Color.Transparent
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Contents (${state.epubToc.size})") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Highlights (${state.highlights.size})") }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Paired (${state.chapterLinks.size})") }
                )
                Tab(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    text = { Text("Audio (${state.audioChapters.size})") }
                )
            }

            when (selectedTab) {
                0 -> {
                    val linksByHref = remember(state.chapterLinks) {
                        state.chapterLinks.associateBy { it.epubChapterHref }
                    }
                    val activeIdx = remember(state.epubToc, state.currentEpubHref, state.currentEpubFraction) {
                        findActiveTocIndex(
                            toc = state.epubToc,
                            currentHref = state.currentEpubHref,
                            currentFraction = state.currentEpubFraction
                        )
                    }
                    val tocListState = rememberLazyListState()
                    LaunchedEffect(selectedTab, activeIdx) {
                        if (selectedTab == 0 && activeIdx > 2) {
                            tocListState.scrollToItem((activeIdx - 2).coerceAtLeast(0))
                        }
                    }

                    val pct = (state.currentEpubFraction * 100f).roundToInt().coerceIn(0, 100)
                    val posSummary = buildString {
                        append("Current position")
                        if (state.currentPageTotal > 0) {
                            append(" · Page ${state.currentPageCurrent} / ${state.currentPageTotal}")
                        }
                        append(" ($pct%)")
                    }

                    LazyColumn(state = tocListState, modifier = Modifier.fillMaxWidth()) {
                        itemsIndexed(
                            state.epubToc,
                            key = { idx, it -> "${idx}_${it.href}_${it.label}" }
                        ) { idx, item ->
                            val isActive = idx == activeIdx
                            val linked = linksByHref[item.href]
                            val estPage = estimateTocPageNumber(item.sectionFraction, state.currentPageTotal)
                            val badgeText = when {
                                estPage > 0 -> "$estPage"
                                item.sectionFraction >= 0f -> "${(item.sectionFraction * 100f).roundToInt()}%"
                                else -> ""
                            }

                            ListItem(
                                colors = ListItemDefaults.colors(
                                    containerColor = if (isActive) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                                    } else {
                                        Color.Transparent
                                    }
                                ),
                                headlineContent = {
                                    Text(
                                        text = item.label,
                                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                        modifier = Modifier.padding(start = (item.depth * 14).dp),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                supportingContent = if (linked != null) {
                                    {
                                        Text(
                                            "Audio: ${linked.audioChapterTitle} (${formatDurationMs(linked.audioStartMs)})",
                                            modifier = Modifier.padding(start = (item.depth * 14).dp),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                } else null,
                                trailingContent = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (badgeText.isNotEmpty()) {
                                            Text(
                                                text = badgeText,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (state.audioChapters.isNotEmpty()) {
                                            IconButton(onClick = { relinkingEpub = item }) {
                                                Icon(Icons.Rounded.Link, contentDescription = "Pair with audio chapter")
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.clickable {
                                    onJumpEpubOnly(item)
                                    onDismiss()
                                }
                            )

                            if (isActive) {
                                ListItem(
                                    colors = ListItemDefaults.colors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)
                                    ),
                                    leadingContent = {
                                        Icon(
                                            Icons.Rounded.MyLocation,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    headlineContent = {
                                        Text(
                                            text = posSummary,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Medium
                                        )
                                    },
                                    modifier = Modifier.clickable { onDismiss() }
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        }
                    }
                }
                1 -> {
                    val filteredHighlights = remember(
                        state.highlights,
                        highlightColorFilter,
                        notesOnlyFilter
                    ) {
                        state.highlights.filter { h ->
                            val matchesColor = highlightColorFilter == null ||
                                HighlightColor.fromId(h.color) == highlightColorFilter
                            val matchesNotes = !notesOnlyFilter || !h.note.isNullOrBlank()
                            matchesColor && matchesNotes
                        }
                    }

                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = highlightColorFilter == null && !notesOnlyFilter,
                                    onClick = {
                                        highlightColorFilter = null
                                        notesOnlyFilter = false
                                    },
                                    label = { Text("All (${state.highlights.size})") }
                                )
                                FilterChip(
                                    selected = notesOnlyFilter,
                                    onClick = { notesOnlyFilter = !notesOnlyFilter },
                                    leadingIcon = {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.StickyNote2,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = {
                                        Text("Notes (${state.highlights.count { !it.note.isNullOrBlank() }})")
                                    }
                                )
                                HighlightColor.entries.forEach { color ->
                                    val selected = highlightColorFilter == color
                                    val count = state.highlights.count { HighlightColor.fromId(it.color) == color }
                                    if (count > 0 || selected) {
                                        FilterChip(
                                            selected = selected,
                                            onClick = {
                                                highlightColorFilter = if (selected) null else color
                                            },
                                            leadingIcon = {
                                                Box(
                                                    modifier = Modifier
                                                        .size(12.dp)
                                                        .clip(CircleShape)
                                                        .background(Color(color.argb))
                                                )
                                            },
                                            label = { Text("$count") }
                                        )
                                    }
                                }
                            }

                            if (state.highlights.isNotEmpty()) {
                                TextButton(onClick = onExportHighlightsMarkdown) {
                                    Icon(
                                        Icons.Rounded.Share,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("Export .md")
                                }
                            }
                        }

                        if (state.allBookHighlights.size > state.highlights.size) {
                            Text(
                                text = "Showing ${state.highlights.size} highlights for this edition (${state.allBookHighlights.size} across all editions)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                            )
                        }

                        if (filteredHighlights.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(28.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (state.highlights.isEmpty()) {
                                        "No highlights yet. Long-press any passage while reading to highlight, add notes, or jump to audio."
                                    } else {
                                        "No highlights match your active filter."
                                    },
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(
                                    items = filteredHighlights,
                                    key = { it.id }
                                ) { h ->
                                    val hColor = HighlightColor.fromId(h.color)
                                    val hStyle = HighlightStyle.fromId(h.style)
                                    val swatch = Color(hColor.argb)
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f),
                                        border = BorderStroke(1.dp, swatch.copy(alpha = 0.42f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .clickable {
                                                onJumpHighlight(h)
                                                onDismiss()
                                            }
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Row(
                                                    modifier = Modifier.weight(1f),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(10.dp)
                                                            .clip(CircleShape)
                                                            .background(swatch)
                                                    )
                                                    val locText = buildList {
                                                        h.chapterLabel?.takeIf { it.isNotBlank() }?.let { add(it) }
                                                        h.progressFraction?.takeIf { it > 0f }?.let {
                                                            add("${(it * 100f).roundToInt().coerceIn(0, 100)}%")
                                                        }
                                                        add(hStyle.shortLabel)
                                                    }.joinToString(" · ")
                                                    Text(
                                                        text = locText.ifBlank { hColor.label },
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Row {
                                                    IconButton(
                                                        onClick = { onEditHighlight(h) },
                                                        modifier = Modifier.size(34.dp)
                                                    ) {
                                                        Icon(
                                                            Icons.Rounded.Edit,
                                                            contentDescription = "Edit highlight",
                                                            modifier = Modifier.size(17.dp)
                                                        )
                                                    }
                                                    IconButton(
                                                        onClick = { onDeleteHighlight(h) },
                                                        modifier = Modifier.size(34.dp)
                                                    ) {
                                                        Icon(
                                                            Icons.Rounded.DeleteOutline,
                                                            contentDescription = "Delete highlight",
                                                            tint = MaterialTheme.colorScheme.error,
                                                            modifier = Modifier.size(17.dp)
                                                        )
                                                    }
                                                }
                                            }

                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .width(4.dp)
                                                        .height(42.dp)
                                                        .clip(CircleShape)
                                                        .background(swatch)
                                                )
                                                Text(
                                                    text = h.text.trim(),
                                                    style = MaterialTheme.typography.bodyMedium.copy(
                                                        textDecoration = if (hStyle != HighlightStyle.SOLID) {
                                                            TextDecoration.Underline
                                                        } else {
                                                            TextDecoration.None
                                                        }
                                                    ),
                                                    maxLines = 4,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }

                                            h.note?.trim()?.takeIf { it.isNotEmpty() }?.let { note ->
                                                Surface(
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f),
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Text(
                                                        text = note,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontStyle = FontStyle.Italic,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 4,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                2 -> {
                    if (state.chapterLinks.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "No auto-paired chapters yet. Open Contents and tap the link icon next to any chapter to pair manually.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxWidth()) {
                            itemsIndexed(
                                state.chapterLinks,
                                key = { idx, it -> "${idx}_${it.epubChapterHref}_${it.audioChapterIndex}" }
                            ) { _, link ->
                                val isActive = state.currentEpubHref == link.epubChapterHref ||
                                    state.playbackState.currentChapter?.chapterIndex == link.audioChapterIndex
                                ListItem(
                                    colors = ListItemDefaults.colors(
                                        containerColor = if (isActive) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                                        } else {
                                            Color.Transparent
                                        }
                                    ),
                                    headlineContent = {
                                        Text(link.epubChapterTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    },
                                    supportingContent = {
                                        Text(
                                            "${link.audioChapterTitle} · ${formatDurationMs(link.audioStartMs)}" +
                                                if (link.isManualOverride) " (Manual)" else "",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    trailingContent = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(onClick = {
                                                val epubItem = state.epubToc.firstOrNull { it.href == link.epubChapterHref }
                                                if (epubItem != null) relinkingEpub = epubItem
                                            }) {
                                                Icon(Icons.Rounded.Link, contentDescription = "Relink")
                                            }
                                            IconButton(onClick = {
                                                onJumpBothToLink(link)
                                                onDismiss()
                                            }) {
                                                Icon(Icons.Rounded.Sync, contentDescription = "Jump both")
                                            }
                                        }
                                    },
                                    modifier = Modifier.clickable {
                                        onJumpBothToLink(link)
                                        onDismiss()
                                    }
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            }
                        }
                    }
                }
                3 -> {
                    LazyColumn(modifier = Modifier.fillMaxWidth()) {
                        itemsIndexed(
                            state.audioChapters,
                            key = { idx, it -> "${idx}_${it.chapterIndex}_${it.startMs}" }
                        ) { _, ch ->
                            val isActive = state.playbackState.currentChapter?.chapterIndex == ch.chapterIndex
                            ListItem(
                                colors = ListItemDefaults.colors(
                                    containerColor = if (isActive) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                                    } else {
                                        Color.Transparent
                                    }
                                ),
                                headlineContent = {
                                    Text(ch.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                                trailingContent = {
                                    Text(
                                        text = if (ch.startMs > 0L || state.audioChapters.size > 1) {
                                            formatDurationMs(ch.startMs)
                                        } else {
                                            "Track ${ch.trackIndex + 1}"
                                        },
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                                    )
                                },
                                modifier = Modifier.clickable {
                                    onJumpAudioOnly(ch)
                                    onDismiss()
                                }
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        }
                    }
                }
            }
        }
    }

    if (relinkingEpub != null) {
        val targetEpub = relinkingEpub!!
        AlertDialog(
            onDismissRequest = { relinkingEpub = null },
            title = { Text("Pair \"${targetEpub.label}\"") },
            text = {
                LazyColumn(modifier = Modifier.height(320.dp)) {
                    itemsIndexed(
                        state.audioChapters,
                        key = { idx, it -> "${idx}_${it.chapterIndex}_${it.title}" }
                    ) { _, audioCh ->
                        ListItem(
                            headlineContent = { Text(audioCh.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            trailingContent = { Text(formatDurationMs(audioCh.startMs)) },
                            modifier = Modifier.clickable {
                                onRelinkChapter(targetEpub, audioCh)
                                relinkingEpub = null
                            }
                        )
                        HorizontalDivider()
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { relinkingEpub = null }) { Text("Cancel") }
            }
        )
    }
}

/**
 * Compact primary Reader Settings sheet with progressive disclosure into [DayNightThemesSubSheet].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoreTypographySheet(
    preferences: UserPreferences,
    onDismiss: () -> Unit,
    onChangeParagraphSpacing: (Float) -> Unit,
    onSelectTextAlign: (ReaderTextAlign) -> Unit,
    onToggleHyphenation: (Boolean) -> Unit,
    onSelectFlowMode: (ReaderFlowMode) -> Unit,
    onSelectPageAnimation: (ReaderPageAnimation) -> Unit,
    onToggleKeepScreenOn: (Boolean) -> Unit,
    onToggleAutoDayNight: (Boolean) -> Unit,
    onSelectDayTheme: (ReaderTheme) -> Unit,
    onSelectNightTheme: (ReaderTheme) -> Unit
) {
    var showDayNightSubSheet by remember { mutableStateOf(false) }

    GlassBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "More Reader Settings",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(onClick = onDismiss) {
                    Text("Done")
                }
            }

            Column {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Paragraph Spacing", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        String.format(Locale.US, "%.2f em", preferences.paragraphSpacingEm),
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Slider(
                    value = preferences.paragraphSpacingEm.coerceIn(0f, 1.8f),
                    onValueChange = { onChangeParagraphSpacing(((it * 20f).roundToInt() / 20f).coerceIn(0f, 1.8f)) },
                    valueRange = 0f..1.8f
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Text Alignment", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReaderTextAlign.entries.forEach { align ->
                        FilterChip(
                            selected = preferences.readerTextAlign == align,
                            onClick = { onSelectTextAlign(align) },
                            label = { Text(align.label) }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Page Turn Animation", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReaderPageAnimation.entries.forEach { anim ->
                        FilterChip(
                            selected = preferences.readerPageAnimation == anim,
                            onClick = { onSelectPageAnimation(anim) },
                            label = { Text(anim.label) }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Reading Flow", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReaderFlowMode.entries.forEach { mode ->
                        FilterChip(
                            selected = preferences.flowMode == mode,
                            onClick = { onSelectFlowMode(mode) },
                            label = { Text(mode.label) }
                        )
                    }
                }
            }

            // Side-by-side compact pills for Hyphenation & Keep Screen On
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilterChip(
                    selected = preferences.readerHyphenation,
                    onClick = { onToggleHyphenation(!preferences.readerHyphenation) },
                    label = { Text("Hyphenation") },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = preferences.keepScreenOn,
                    onClick = { onToggleKeepScreenOn(!preferences.keepScreenOn) },
                    label = { Text("Keep Screen On") },
                    modifier = Modifier.weight(1f)
                )
            }

            GlassSectionButton(
                icon = Icons.Rounded.DarkMode,
                title = "Day & Night Theme Pair",
                subtitle = "${preferences.readerDayTheme.label} / ${preferences.readerNightTheme.label}",
                badgeText = if (preferences.readerAutoDayNight) "Auto" else "Manual",
                badgeActive = preferences.readerAutoDayNight,
                onClick = { showDayNightSubSheet = true }
            )
        }
    }

    if (showDayNightSubSheet) {
        DayNightThemesSubSheet(
            preferences = preferences,
            onBack = { showDayNightSubSheet = false },
            onToggleAutoDayNight = onToggleAutoDayNight,
            onSelectDayTheme = onSelectDayTheme,
            onSelectNightTheme = onSelectNightTheme
        )
    }
}

@Composable
private fun DayNightThemesSubSheet(
    preferences: UserPreferences,
    onBack: () -> Unit,
    onToggleAutoDayNight: (Boolean) -> Unit,
    onSelectDayTheme: (ReaderTheme) -> Unit,
    onSelectNightTheme: (ReaderTheme) -> Unit
) {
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
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Text(
                        text = "Day & Night Themes",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                TextButton(onClick = onBack) {
                    Text("Done")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Auto Day/Night Themes", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    Text(
                        "Follow Android system dark mode",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = preferences.readerAutoDayNight,
                    onCheckedChange = onToggleAutoDayNight
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Daytime Theme", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ReaderTheme.lightThemes(), key = { it.id }) { theme ->
                        ThemeMiniChip(
                            theme = theme,
                            selected = preferences.readerDayTheme == theme,
                            onClick = { onSelectDayTheme(theme) }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Nighttime Theme", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ReaderTheme.darkThemes(), key = { it.id }) { theme ->
                        ThemeMiniChip(
                            theme = theme,
                            selected = preferences.readerNightTheme == theme,
                            onClick = { onSelectNightTheme(theme) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeMiniChip(
    theme: ReaderTheme,
    selected: Boolean,
    onClick: () -> Unit
) {
    val bg = remember(theme.backgroundHex) { Color(android.graphics.Color.parseColor(theme.backgroundHex)) }
    val fg = remember(theme.foregroundHex) { Color(android.graphics.Color.parseColor(theme.foregroundHex)) }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg,
        border = BorderStroke(
            width = if (selected) 2.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .height(42.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = theme.label,
                color = fg,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        }
    }
}

@Composable
fun BookInfoSheet(
    state: ReaderUiState,
    onDismiss: () -> Unit
) {
    val meta = state.bookMetadata
    val book = state.book
    val title = meta?.title?.ifBlank { book?.title.orEmpty() } ?: book?.title.orEmpty()
    val author = meta?.author?.ifBlank { book?.author.orEmpty() } ?: book?.author.orEmpty()
    val cleanDesc = remember(meta?.description) {
        val raw = meta?.description.orEmpty()
        if (raw.isBlank()) "" else HtmlCompat.fromHtml(raw, HtmlCompat.FROM_HTML_MODE_COMPACT).toString().trim()
    }
    val rawCover = state.playbackState.activeMediaCoverPath ?: book?.coverThumbnailLink
    val coverModel: Any? = remember(rawCover) {
        if (rawCover.isNullOrBlank()) null
        else if (rawCover.startsWith("/")) File(rawCover)
        else CoverArtUtils.upgradeDriveThumbnailUrl(rawCover, 800)
    }

    GlassBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (coverModel != null) {
                    AsyncImage(
                        model = coverModel,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(width = 64.dp, height = 94.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = title.ifBlank { "Untitled Book" },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (author.isNotBlank()) {
                        Text(
                            text = author,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (!meta?.publisher.isNullOrBlank()) {
                        Text(
                            text = meta!!.publisher,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            val pct = (state.currentEpubFraction * 100f).roundToInt().coerceIn(0, 100)
            GlassPanel(
                shape = RoundedCornerShape(18.dp),
                shadowElevation = 0.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val progressText = if (state.currentPageTotal > 0) {
                        "Page ${state.currentPageCurrent} of ${state.currentPageTotal} ($pct%)"
                    } else {
                        "$pct% completed"
                    }
                    InfoRow("Reading Progress", progressText)
                    InfoRow("TOC Chapters", "${state.epubToc.size}")
                    if (!meta?.language.isNullOrBlank()) {
                        InfoRow("Language", meta!!.language.uppercase(Locale.US))
                    }
                    if (!meta?.published.isNullOrBlank()) {
                        InfoRow("Published", meta!!.published)
                    }
                    if (state.audioChapters.isNotEmpty()) {
                        InfoRow("Audiobook Chapters", "${state.audioChapters.size} (${formatDurationMs(state.playbackState.durationMs)})")
                    }
                }
            }

            if (cleanDesc.isNotBlank()) {
                Text(
                    text = "About This Book",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = cleanDesc,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold
        )
    }
}
