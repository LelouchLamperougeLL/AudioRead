package com.audioread.app.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.TextFormat
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.audioread.app.reader.FoliateController
import com.audioread.app.reader.FoliateWebView
import com.audioread.app.reader.ReaderWebSettings
import com.audioread.app.ui.common.formatDurationMs
import com.audioread.app.ui.library.BookDetailSheet
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    onNavigateBack: () -> Unit,
    onOpenFullPlayer: (() -> Unit)? = null
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val foliateController = remember { FoliateController() }
    val snackbarHostState = remember { SnackbarHostState() }

    var chromeVisible by remember { mutableStateOf(true) }
    var showSyncMenu by remember { mutableStateOf(false) }
    var showExpandedAudio by remember { mutableStateOf(false) }
    var showChaptersSheet by remember { mutableStateOf(false) }
    var showAppearanceSheet by remember { mutableStateOf(false) }
    var showEditionsSheet by remember { mutableStateOf(false) }

    val view = LocalView.current
    DisposableEffect(state.preferences.keepScreenOn) {
        view.keepScreenOn = state.preferences.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val webSettings = remember(state.preferences) {
        ReaderWebSettings.from(
            theme = state.preferences.readerTheme,
            fontSizeSp = state.preferences.fontSizeSp,
            lineHeight = state.preferences.lineHeight,
            fontFamily = state.preferences.fontFamily,
            flowMode = state.preferences.flowMode,
            marginPx = state.preferences.marginPx
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val epubUrl = state.epubAssetUrl
                if (epubUrl != null) {
                    FoliateWebView(
                        epubUrl = epubUrl,
                        initialCfi = state.initialCfi,
                        settings = webSettings,
                        controller = foliateController,
                        onBookReady = viewModel::onBookReady,
                        onTocLoaded = viewModel::onTocLoaded,
                        onRelocate = viewModel::onRelocate,
                        onCenterTap = { chromeVisible = !chromeVisible },
                        onError = viewModel::onWebViewError,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Loading / Download Overlay
                if (state.isDownloadingEpub || (epubUrl != null && !state.isBookReady && state.errorMessage == null)) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(32.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = if (state.isDownloadingEpub) state.downloadLabel else "Opening EPUB...",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            if (state.isDownloadingEpub && state.downloadProgress > 0f) {
                                Spacer(Modifier.height(10.dp))
                                LinearProgressIndicator(
                                    progress = { state.downloadProgress },
                                    modifier = Modifier.fillMaxWidth(0.7f)
                                )
                            }
                        }
                    }
                }

                // Error overlay
                if (!state.errorMessage.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(32.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = state.errorMessage!!,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(16.dp))
                            Button(onClick = viewModel::retryLoad) {
                                Text("Retry")
                            }
                        }
                    }
                }

                // Auto-hiding Top Bar overlay
                androidx.compose.animation.AnimatedVisibility(
                    visible = chromeVisible,
                    enter = fadeIn() + slideInVertically { -it },
                    exit = fadeOut() + slideOutVertically { -it },
                    modifier = Modifier.align(Alignment.TopCenter)
                ) {
                    Surface(
                        tonalElevation = 4.dp,
                        shadowElevation = 4.dp,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                    ) {
                        TopAppBar(
                            modifier = Modifier.statusBarsPadding(),
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                            ),
                            title = {
                                Column {
                                    Text(
                                        text = state.book?.title.orEmpty(),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val sub = buildString {
                                        if (state.currentEpubChapterLabel.isNotBlank()) {
                                            append(state.currentEpubChapterLabel)
                                            append(" · ")
                                        }
                                        append("${(state.currentEpubFraction * 100f).roundToInt()}%")
                                    }
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            navigationIcon = {
                                IconButton(onClick = onNavigateBack) {
                                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                                }
                            },
                            actions = {
                                if (state.book?.selectedAudioKey != null) {
                                    Box {
                                        IconButton(onClick = { showSyncMenu = true }) {
                                            Icon(Icons.Rounded.Sync, contentDescription = "Chapter Sync")
                                        }
                                        DropdownMenu(
                                            expanded = showSyncMenu,
                                            onDismissRequest = { showSyncMenu = false }
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text("Sync Audio -> Current Text") },
                                                leadingIcon = { Icon(Icons.Rounded.Headphones, contentDescription = null) },
                                                onClick = {
                                                    showSyncMenu = false
                                                    viewModel.syncAudioToCurrentText()
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Sync Text -> Current Audio") },
                                                leadingIcon = { Icon(Icons.Rounded.AutoStories, contentDescription = null) },
                                                onClick = {
                                                    showSyncMenu = false
                                                    viewModel.syncTextToCurrentAudio(foliateController)
                                                }
                                            )
                                        }
                                    }
                                }
                                IconButton(onClick = { showChaptersSheet = true }) {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.FormatListBulleted,
                                        contentDescription = "Chapters & Pairing"
                                    )
                                }
                                IconButton(onClick = { showAppearanceSheet = true }) {
                                    Icon(Icons.Rounded.TextFormat, contentDescription = "Appearance")
                                }
                                if (state.hasMultipleEditions) {
                                    IconButton(onClick = { showEditionsSheet = true }) {
                                        Icon(Icons.Rounded.LibraryBooks, contentDescription = "Editions")
                                    }
                                }
                            }
                        )
                    }
                }
            }

            // Docked Audiobook Mini-Player Bar
            val hasAudio = state.book?.selectedAudioKey != null
            val showAudioBar = hasAudio && (chromeVisible || state.playbackState.isPlaying)
            AnimatedVisibility(
                visible = showAudioBar,
                enter = slideInVertically { it },
                exit = slideOutVertically { it }
            ) {
                DockedAudioMiniBar(
                    state = state,
                    onExpand = { showExpandedAudio = true },
                    onTogglePlayPause = viewModel::togglePlayPause,
                    onSkipBack = viewModel::skipBack,
                    onSkipForward = viewModel::skipForward
                )
            }
        }
    }

    if (showExpandedAudio) {
        ExpandedAudioPlayerSheet(
            state = state,
            onDismiss = { showExpandedAudio = false },
            onTogglePlayPause = viewModel::togglePlayPause,
            onSkipBack = viewModel::skipBack,
            onSkipForward = viewModel::skipForward,
            onPrevChapter = viewModel::prevAudioChapter,
            onNextChapter = viewModel::nextAudioChapter,
            onSeekToMs = { ms ->
                viewModel.seekTo(state.playbackState.currentTrackIndex, ms)
            },
            onSpeedChange = viewModel::setSpeed,
            onSetSleepMinutes = viewModel::setSleepTimerMinutes,
            onSetSleepEndOfChapter = viewModel::setSleepTimerEndOfChapter,
            onCancelSleep = viewModel::cancelSleepTimer,
            onSyncAudioToText = viewModel::syncAudioToCurrentText,
            onSyncTextToAudio = {
                viewModel.syncTextToCurrentAudio(foliateController)
                showExpandedAudio = false
            },
            onOpenFullPlayer = if (onOpenFullPlayer != null) {
                {
                    showExpandedAudio = false
                    onOpenFullPlayer()
                }
            } else null
        )
    }

    if (showChaptersSheet) {
        ChaptersAndPairingSheet(
            state = state,
            onDismiss = { showChaptersSheet = false },
            onJumpEpubOnly = { item -> foliateController.goTo(item.href) },
            onJumpAudioOnly = { ch -> viewModel.seekToChapter(ch) },
            onJumpBothToLink = { link -> viewModel.jumpBothToLink(link, foliateController) },
            onRelinkChapter = viewModel::relinkChapter
        )
    }

    if (showAppearanceSheet) {
        AppearanceSheet(
            preferences = state.preferences,
            onDismiss = { showAppearanceSheet = false },
            onSelectTheme = viewModel::updateTheme,
            onChangeFontSize = viewModel::updateFontSize,
            onChangeLineHeight = viewModel::updateLineHeight,
            onSelectFontFamily = viewModel::updateFontFamily,
            onSelectFlowMode = viewModel::updateFlowMode
        )
    }

    if (showEditionsSheet && state.book != null) {
        BookDetailSheet(
            book = state.book!!,
            mediaFiles = state.mediaFiles,
            onDismiss = { showEditionsSheet = false },
            onSelectAndOpen = { epubId, audioKey ->
                viewModel.selectEditions(epubId, audioKey)
                showEditionsSheet = false
            }
        )
    }
}

@Composable
private fun DockedAudioMiniBar(
    state: ReaderUiState,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipBack: () -> Unit,
    onSkipForward: () -> Unit
) {
    val playback = state.playbackState
    val dur = playback.durationMs.coerceAtLeast(1L)
    val progress = (playback.currentPositionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)

    Surface(
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onExpand)
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(2.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = "Expand player",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = playback.currentChapter?.title ?: state.book?.title ?: "Audiobook",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val timeText = buildString {
                        append(formatDurationMs(playback.currentPositionMs))
                        if (playback.durationMs > 0L) {
                            append(" / ")
                            append(formatDurationMs(playback.durationMs))
                        }
                        append(" · ")
                        append("${playback.playbackSpeed}x")
                    }
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }

                IconButton(onClick = onSkipBack) {
                    Icon(Icons.Rounded.Replay10, contentDescription = "Back 15s")
                }
                FilledIconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(40.dp)
                ) {
                    if (playback.isBuffering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playback.isPlaying) "Pause" else "Play"
                        )
                    }
                }
                IconButton(onClick = onSkipForward) {
                    Icon(Icons.Rounded.Forward30, contentDescription = "Forward 30s")
                }
            }
        }
    }
}
