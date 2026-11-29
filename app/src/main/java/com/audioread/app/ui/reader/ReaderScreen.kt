package com.audioread.app.ui.reader

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.BrightnessLow
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.TextFormat
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.audioread.app.data.parser.CoverArtUtils
import com.audioread.app.data.prefs.ReaderFlowMode
import com.audioread.app.data.prefs.ReaderFontFamily
import com.audioread.app.data.prefs.ReaderTheme
import com.audioread.app.data.prefs.ReadingMode
import com.audioread.app.data.prefs.RewindButtonStyle
import com.audioread.app.data.prefs.UserPreferences
import com.audioread.app.reader.FoliateController
import com.audioread.app.reader.FoliateWebView
import com.audioread.app.reader.FootnotePayload
import com.audioread.app.reader.ReaderWebSettings
import com.audioread.app.ui.common.formatDurationMs
import com.audioread.app.ui.library.BookDetailSheet
import com.audioread.app.ui.player.ClearSkipButton
import com.audioread.app.ui.player.PlayPauseMorphButton
import com.audioread.app.ui.player.ReadingModeSwitcherPill
import com.audioread.app.ui.theme.GlassPanel
import com.audioread.app.ui.theme.GlassTokens
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

private enum class ReaderBottomTab {
    NONE,
    PROGRESS,
    BRIGHTNESS_THEMES,
    TYPOGRAPHY
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    onNavigateBack: () -> Unit,
    onOpenFullPlayer: (() -> Unit)? = null,
    onReauthorizeDrive: (() -> Unit)? = null
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val foliateController = remember { FoliateController() }
    val snackbarHostState = remember { SnackbarHostState() }

    var chromeVisible by remember { mutableStateOf(true) }
    var activeBottomTab by remember { mutableStateOf(ReaderBottomTab.NONE) }
    var showAudioPill by remember { mutableStateOf(true) }
    var showSyncMenu by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    var showExpandedAudio by remember { mutableStateOf(false) }
    var showChaptersSheet by remember { mutableStateOf(false) }
    var chaptersInitialTab by remember { mutableStateOf<Int?>(null) }
    var showMoreTypographySheet by remember { mutableStateOf(false) }
    var showBookInfoSheet by remember { mutableStateOf(false) }
    var showEditionsSheet by remember { mutableStateOf(false) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var webViewOffset by remember { mutableStateOf(IntOffset.Zero) }
    var webViewSize by remember { mutableStateOf(IntSize.Zero) }

    val systemInDark = isSystemInDarkTheme()
    val effectiveTheme = remember(state.preferences, systemInDark) {
        resolveEffectiveReaderTheme(state.preferences, systemInDark)
    }
    val readerBgColor = remember(effectiveTheme.backgroundHex) {
        Color(android.graphics.Color.parseColor(effectiveTheme.backgroundHex))
    }
    val readerFgColor = remember(effectiveTheme.foregroundHex) {
        Color(android.graphics.Color.parseColor(effectiveTheme.foregroundHex))
    }

    // Read aloud: book narration sentence sync + text-to-speech
    val readAloud = viewModel.readAloud
    val readAloudState by readAloud.state.collectAsStateWithLifecycle()
    var showTtsSheet by remember { mutableStateOf(false) }
    var showVoicePicker by remember { mutableStateOf(false) }
    DisposableEffect(foliateController) {
        readAloud.attach(foliateController)
        onDispose { readAloud.detach(foliateController) }
    }
    LaunchedEffect(effectiveTheme.isDark) { readAloud.setDarkTheme(effectiveTheme.isDark) }
    LaunchedEffect(readAloudState.ttsActive) { if (!readAloudState.ttsActive) showTtsSheet = false }
    LaunchedEffect(showVoicePicker) { if (showVoicePicker) readAloud.loadVoices() }
    LaunchedEffect(Unit) {
        readAloud.messages.collect { msg -> snackbarHostState.showSnackbar(msg) }
    }
    val readAloudCover: Any? = remember(state.playbackState.activeMediaCoverPath, state.book?.coverThumbnailLink) {
        state.playbackState.activeMediaCoverPath?.let { File(it) }
            ?: CoverArtUtils.upgradeDriveThumbnailUrl(state.book?.coverThumbnailLink, 400)
    }

    val view = LocalView.current
    DisposableEffect(state.preferences.keepScreenOn) {
        view.keepScreenOn = state.preferences.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val coroutineScope = rememberCoroutineScope()

    val copyQuoteText: (String) -> Unit = { quote ->
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Quote", quote.trim()))
        coroutineScope.launch {
            snackbarHostState.showSnackbar("Copied quote to clipboard")
        }
    }

    val shareQuoteText: (String) -> Unit = { quote ->
        val title = state.bookMetadata?.title?.ifBlank { state.book?.title.orEmpty() }
            ?: state.book?.title.orEmpty()
        val author = state.bookMetadata?.author?.ifBlank { state.book?.author.orEmpty() }
            ?: state.book?.author
        val formatted = formatQuoteForShare(quote = quote, bookTitle = title, author = author)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, formatted)
        }
        val launched = runCatching {
            context.startActivity(Intent.createChooser(sendIntent, "Share quote"))
        }.isSuccess
        if (!launched) {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("No app found to share quote")
            }
        }
    }

    val translateQuoteText: (String) -> Unit = { quote ->
        val trimmed = quote.trim().take(1500)
        val processIntent = Intent(Intent.ACTION_PROCESS_TEXT).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_PROCESS_TEXT, trimmed)
            putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        }
        val processLaunched = runCatching {
            context.startActivity(processIntent)
        }.isSuccess
        if (!processLaunched) {
            val webUri = Uri.parse(
                "https://translate.google.com/?sl=auto&text=${Uri.encode(trimmed)}&op=translate"
            )
            val webLaunched = runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, webUri))
            }.isSuccess
            if (!webLaunched) {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("No translation app or browser found")
                }
            }
        }
    }

    DisposableEffect(activity) {
        val win = activity?.window
        val originalBrightness = win?.attributes?.screenBrightness
            ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        onDispose {
            if (win != null) {
                val lp = win.attributes
                lp.screenBrightness = originalBrightness
                win.attributes = lp
            }
        }
    }
    LaunchedEffect(activity, state.preferences.readerBrightness) {
        val win = activity?.window ?: return@LaunchedEffect
        val lp = win.attributes
        lp.screenBrightness = if (state.preferences.readerBrightness < 0f) {
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        } else {
            state.preferences.readerBrightness.coerceIn(0.02f, 1.0f)
        }
        win.attributes = lp
    }

    DisposableEffect(Unit) {
        onDispose {
            foliateController.stopAutoScroll()
            viewModel.onAutoScrollStopped()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    BackHandler(
        enabled = state.editingHighlight != null ||
            state.creatingNoteForSelection != null ||
            state.activeSelection != null ||
            state.activeFootnote != null ||
            activeBottomTab != ReaderBottomTab.NONE ||
            state.isAutoScrolling
    ) {
        when {
            state.editingHighlight != null || state.creatingNoteForSelection != null ->
                viewModel.dismissHighlightEditor()
            state.activeSelection != null ->
                viewModel.clearSelection(foliateController)
            state.activeFootnote != null -> viewModel.dismissFootnote()
            activeBottomTab != ReaderBottomTab.NONE -> activeBottomTab = ReaderBottomTab.NONE
            state.isAutoScrolling -> viewModel.setAutoScrollEnabled(false, foliateController)
        }
    }

    val webSettings = remember(effectiveTheme, state.preferences) {
        ReaderWebSettings.from(
            theme = effectiveTheme,
            fontSizeSp = state.preferences.fontSizeSp,
            lineHeight = state.preferences.lineHeight,
            fontFamily = state.preferences.fontFamily,
            flowMode = state.preferences.flowMode,
            marginPx = state.preferences.marginPx,
            paragraphSpacingEm = state.preferences.paragraphSpacingEm,
            textAlign = state.preferences.readerTextAlign,
            hyphenation = state.preferences.readerHyphenation,
            pageAnimation = state.preferences.readerPageAnimation
        )
    }

    val annotationsJs = remember(state.highlights) {
        state.highlights.map { it.toAnnotationJs() }
    }

    val hasAudio = state.book?.selectedAudioKey != null
    val readingMode = state.preferences.readingMode
    val audioActiveInMode = hasAudio && readingMode != ReadingMode.READ_ONLY
    val hasPillVisible = audioActiveInMode && showAudioPill && !readAloudState.ttsActive &&
        (chromeVisible || state.playbackState.isPlaying)
    val ttsPillVisible = readAloudState.ttsActive

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        containerColor = readerBgColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(readerBgColor)
                .padding(padding)
                .onSizeChanged { containerSize = it }
        ) {
            val epubUrl = state.epubAssetUrl
            if (epubUrl != null) {
                key(state.webViewInstanceKey) {
                    FoliateWebView(
                        epubUrl = epubUrl,
                        initialCfi = state.initialCfi,
                        settings = webSettings,
                        controller = foliateController,
                        reloadNonce = state.reloadNonce,
                        annotations = annotationsJs,
                        onBookReady = viewModel::onBookReady,
                        onTocLoaded = viewModel::onTocLoaded,
                        onRelocate = viewModel::onRelocate,
                        onCenterTap = {
                            if (state.activeSelection != null) {
                                viewModel.clearSelection(foliateController)
                            } else if (state.activeFootnote != null) {
                                viewModel.dismissFootnote()
                            } else if (chromeVisible) {
                                chromeVisible = false
                                activeBottomTab = ReaderBottomTab.NONE
                            } else {
                                chromeVisible = true
                            }
                        },
                        onError = viewModel::onWebViewError,
                        onLoadError = viewModel::onLoadError,
                        onBookMetadata = viewModel::onBookMetadata,
                        onAutoScrollStopped = viewModel::onAutoScrollStopped,
                        onFootnoteClicked = viewModel::onFootnoteClicked,
                        onTextSelected = viewModel::onTextSelected,
                        onSelectionCleared = viewModel::onSelectionCleared,
                        onAnnotationTapped = viewModel::onAnnotationTapped,
                        onExternalLink = { externalUrl ->
                            val opened = runCatching {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(externalUrl)).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(intent)
                            }.isSuccess
                            if (!opened) {
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar("No app found to open link")
                                }
                            }
                        },
                        onWebViewDetached = viewModel::onWebViewDetached,
                        onRenderProcessCrashed = viewModel::onRenderProcessCrashed,
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(top = 24.dp, bottom = 24.dp)
                            .onGloballyPositioned { coords ->
                                val pos = coords.positionInParent()
                                webViewOffset = IntOffset(pos.x.roundToInt(), pos.y.roundToInt())
                                webViewSize = coords.size
                            }
                    )
                }
            }

            // Subtle Running Chapter Header (top-left) when reading distraction-free
            androidx.compose.animation.AnimatedVisibility(
                visible = state.isBookReady && !chromeVisible && state.errorMessage == null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 4.dp)
            ) {
                Text(
                    text = state.currentEpubChapterLabel.ifBlank { state.book?.title.orEmpty() },
                    fontSize = 12.sp,
                    color = readerFgColor.copy(alpha = 0.56f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Subtle Running Page / Percentage Footer (bottom-right) when chrome is hidden
            androidx.compose.animation.AnimatedVisibility(
                visible = state.isBookReady && !chromeVisible && state.errorMessage == null && !hasPillVisible && !state.isAutoScrolling,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 4.dp)
            ) {
                val pct = (state.currentEpubFraction * 100f).roundToInt().coerceIn(0, 100)
                val footerText = if (state.currentPageTotal > 0) {
                    "${state.currentPageCurrent} / ${state.currentPageTotal} · $pct%"
                } else {
                    "$pct%"
                }
                Text(
                    text = footerText,
                    fontSize = 12.sp,
                    color = readerFgColor.copy(alpha = 0.58f),
                    maxLines = 1
                )
            }

            // Loading / Download Overlay
            if (state.isDownloadingEpub || (epubUrl != null && !state.isBookReady && state.errorMessage == null)) {
                Surface(
                    color = readerBgColor.copy(alpha = 0.94f),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = if (state.isDownloadingEpub) state.downloadLabel else "Opening EPUB...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = readerFgColor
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
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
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

            // Inline Footnote Popover Card (renders over reader without leaving page)
            androidx.compose.animation.AnimatedVisibility(
                visible = state.activeFootnote != null,
                enter = fadeIn() + slideInVertically { it / 3 },
                exit = fadeOut() + slideOutVertically { it / 3 },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp)
                    .padding(bottom = if (chromeVisible) 130.dp else 44.dp)
                    .navigationBarsPadding()
            ) {
                state.activeFootnote?.let { footnote ->
                    FootnotePopoverCard(
                        footnote = footnote,
                        readerBg = readerBgColor,
                        readerFg = readerFgColor,
                        isDarkTheme = effectiveTheme.isDark,
                        onDismiss = viewModel::dismissFootnote,
                        onJumpToNote = {
                            viewModel.dismissFootnote()
                            foliateController.goTo(footnote.href)
                        }
                    )
                }
            }

            // Minimal Auto-Hiding Top Glass Bar
            androidx.compose.animation.AnimatedVisibility(
                visible = chromeVisible,
                enter = fadeIn() + slideInVertically { -it },
                exit = fadeOut() + slideOutVertically { -it },
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Surface(
                    tonalElevation = 0.dp,
                    shadowElevation = 8.dp,
                    color = GlassTokens.sheetFill()
                ) {
                    TopAppBar(
                        modifier = Modifier.statusBarsPadding(),
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent
                        ),
                        navigationIcon = {
                            IconButton(onClick = onNavigateBack) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                            }
                        },
                        title = {
                            Text(
                                text = state.book?.title.orEmpty(),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        actions = {
                            if (audioActiveInMode) {
                                Box {
                                    IconButton(onClick = { showSyncMenu = true }) {
                                        Icon(Icons.Rounded.Sync, contentDescription = "Chapter Sync")
                                    }
                                    DropdownMenu(
                                        expanded = showSyncMenu,
                                        onDismissRequest = { showSyncMenu = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Audio -> Current Text") },
                                            leadingIcon = { Icon(Icons.Rounded.Headphones, contentDescription = null) },
                                            onClick = {
                                                showSyncMenu = false
                                                viewModel.syncAudioToCurrentText()
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Text -> Current Audio") },
                                            leadingIcon = { Icon(Icons.Rounded.AutoStories, contentDescription = null) },
                                            onClick = {
                                                showSyncMenu = false
                                                viewModel.syncTextToCurrentAudio(foliateController)
                                            }
                                        )
                                    }
                                }
                            }
                            Box {
                                IconButton(onClick = { showOverflowMenu = true }) {
                                    Icon(Icons.Rounded.MoreVert, contentDescription = "Reader Menu")
                                }
                                DropdownMenu(
                                    expanded = showOverflowMenu,
                                    onDismissRequest = { showOverflowMenu = false }
                                ) {
                                    val isScrolled = state.preferences.flowMode == ReaderFlowMode.SCROLLED
                                    DropdownMenuItem(
                                        text = { Text("Scrolled Mode") },
                                        trailingIcon = if (isScrolled) {
                                            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                                        } else null,
                                        onClick = {
                                            showOverflowMenu = false
                                            viewModel.updateFlowMode(
                                                if (isScrolled) ReaderFlowMode.PAGINATED else ReaderFlowMode.SCROLLED
                                            )
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (state.isAutoScrolling) "Stop Auto-Scroll" else "Auto-Scroll") },
                                        trailingIcon = if (state.isAutoScrolling) {
                                            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                                        } else null,
                                        onClick = {
                                            showOverflowMenu = false
                                            viewModel.setAutoScrollEnabled(!state.isAutoScrolling, foliateController)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Auto Day/Night") },
                                        leadingIcon = { Icon(Icons.Rounded.DarkMode, contentDescription = null) },
                                        trailingIcon = if (state.preferences.readerAutoDayNight) {
                                            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                                        } else null,
                                        onClick = {
                                            showOverflowMenu = false
                                            viewModel.updateAutoDayNight(!state.preferences.readerAutoDayNight)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Keep Screen On") },
                                        trailingIcon = if (state.preferences.keepScreenOn) {
                                            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                                        } else null,
                                        onClick = {
                                            showOverflowMenu = false
                                            viewModel.updateKeepScreenOn(!state.preferences.keepScreenOn)
                                        }
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = {
                                            val count = state.highlights.size
                                            Text(if (count > 0) "Highlights & Notes ($count)" else "Highlights & Notes")
                                        },
                                        leadingIcon = { Icon(Icons.Rounded.BorderColor, contentDescription = null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            chaptersInitialTab = 1
                                            showChaptersSheet = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Book Info") },
                                        leadingIcon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            showBookInfoSheet = true
                                        }
                                    )
                                    if (state.hasMultipleEditions || state.mediaFiles.isNotEmpty()) {
                                        DropdownMenuItem(
                                            text = { Text("Editions & Files") },
                                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.LibraryBooks, contentDescription = null) },
                                            onClick = {
                                                showOverflowMenu = false
                                                showEditionsSheet = true
                                            }
                                        )
                                    }
                                    if (hasAudio && onOpenFullPlayer != null) {
                                        DropdownMenuItem(
                                            text = { Text("Full Audio Player") },
                                            leadingIcon = { Icon(Icons.Rounded.OpenInFull, contentDescription = null) },
                                            onClick = {
                                                showOverflowMenu = false
                                                viewModel.updateReadingMode(ReadingMode.AUDIO_ONLY)
                                                onOpenFullPlayer()
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    )
                }
            }

            // Bottom-First Readest Chrome Stack
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                // Auto-Scroll Control Pill
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.isAutoScrolling,
                    enter = fadeIn() + slideInVertically { it },
                    exit = fadeOut() + slideOutVertically { it }
                ) {
                    AutoScrollFloatingBar(
                        speedPxPerSec = state.preferences.autoScrollSpeedPxPerSec,
                        onDecreaseSpeed = {
                            viewModel.updateAutoScrollSpeed(
                                state.preferences.autoScrollSpeedPxPerSec - 10,
                                foliateController
                            )
                        },
                        onIncreaseSpeed = {
                            viewModel.updateAutoScrollSpeed(
                                state.preferences.autoScrollSpeedPxPerSec + 10,
                                foliateController
                            )
                        },
                        onStop = { viewModel.setAutoScrollEnabled(false, foliateController) },
                        modifier = Modifier
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .then(if (!chromeVisible && !hasPillVisible) Modifier.navigationBarsPadding() else Modifier)
                    )
                }

                // Read-aloud (text-to-speech) Mini Pill
                androidx.compose.animation.AnimatedVisibility(
                    visible = ttsPillVisible,
                    enter = fadeIn() + slideInVertically { it },
                    exit = fadeOut() + slideOutVertically { it }
                ) {
                    ReadAloudMiniPill(
                        state = readAloudState,
                        bookTitle = state.book?.title.orEmpty(),
                        coverModel = readAloudCover,
                        playButtonStyle = state.preferences.playButtonStyle,
                        onExpand = { showTtsSheet = true },
                        onPrevious = readAloud::ttsPreviousSentence,
                        onTogglePlayPause = readAloud::ttsTogglePlayPause,
                        onNext = readAloud::ttsNextSentence,
                        onClose = readAloud::stopTts,
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .then(if (!chromeVisible) Modifier.navigationBarsPadding() else Modifier)
                    )
                }

                // Floating Audiobook Mini-Player Pill
                androidx.compose.animation.AnimatedVisibility(
                    visible = hasPillVisible,
                    enter = fadeIn() + slideInVertically { it },
                    exit = fadeOut() + slideOutVertically { it }
                ) {
                    FloatingAudioMiniPill(
                        state = state,
                        onExpand = { showExpandedAudio = true },
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onSkipBack = viewModel::skipBack,
                        onSkipForward = viewModel::skipForward,
                        onClosePill = { showAudioPill = false },
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .then(if (!chromeVisible) Modifier.navigationBarsPadding() else Modifier)
                    )
                }

                // Inline Dock Panel above Bottom Bar
                androidx.compose.animation.AnimatedVisibility(
                    visible = chromeVisible && activeBottomTab != ReaderBottomTab.NONE,
                    enter = fadeIn() + slideInVertically { it },
                    exit = fadeOut() + slideOutVertically { it }
                ) {
                    when (activeBottomTab) {
                        ReaderBottomTab.PROGRESS -> BottomProgressDock(
                            state = state,
                            audioActiveInMode = audioActiveInMode,
                            onSelectReadingMode = { mode ->
                                if (mode == ReadingMode.AUDIO_ONLY) {
                                    viewModel.updateReadingMode(ReadingMode.AUDIO_ONLY)
                                    onOpenFullPlayer?.invoke()
                                } else {
                                    viewModel.updateReadingMode(mode)
                                    if (mode == ReadingMode.READ_AUDIO) {
                                        showAudioPill = true
                                    }
                                }
                            },
                            onPrevChapter = { viewModel.goToPreviousChapter(foliateController) },
                            onNextChapter = { viewModel.goToNextChapter(foliateController) },
                            onJumpFraction = { frac -> viewModel.jumpToBookFraction(frac, foliateController) },
                            onOpenToc = {
                                chaptersInitialTab = null
                                showChaptersSheet = true
                            },
                            onSyncAudioToText = viewModel::syncAudioToCurrentText,
                            onSyncTextToAudio = { viewModel.syncTextToCurrentAudio(foliateController) }
                        )
                        ReaderBottomTab.BRIGHTNESS_THEMES -> BottomThemesDock(
                            preferences = state.preferences,
                            effectiveTheme = effectiveTheme,
                            onBrightnessChange = viewModel::updateBrightness,
                            onToggleAutoDayNight = { viewModel.updateAutoDayNight(!state.preferences.readerAutoDayNight) },
                            onSelectTheme = { theme ->
                                viewModel.updateTheme(theme)
                                if (state.preferences.readerAutoDayNight) {
                                    viewModel.updateAutoDayNight(false)
                                }
                            }
                        )
                        ReaderBottomTab.TYPOGRAPHY -> BottomTypographyDock(
                            preferences = state.preferences,
                            onChangeFontSize = viewModel::updateFontSize,
                            onChangeMargin = viewModel::updateMarginPx,
                            onChangeLineHeight = viewModel::updateLineHeight,
                            onSelectFontFamily = viewModel::updateFontFamily,
                            onOpenMoreSettings = { showMoreTypographySheet = true }
                        )
                        ReaderBottomTab.NONE -> Unit
                    }
                }

                // 5-Icon Bottom Action Bar
                androidx.compose.animation.AnimatedVisibility(
                    visible = chromeVisible,
                    enter = fadeIn() + slideInVertically { it },
                    exit = fadeOut() + slideOutVertically { it }
                ) {
                    ReaderBottomActionBar(
                        activeTab = activeBottomTab,
                        hasAudio = hasAudio,
                        isAudioActiveAndShown = audioActiveInMode && showAudioPill,
                        onOpenChapters = {
                            chaptersInitialTab = null
                            showChaptersSheet = true
                        },
                        onToggleTab = { target ->
                            activeBottomTab = if (activeBottomTab == target) ReaderBottomTab.NONE else target
                        },
                        onToggleAudioPill = {
                            if (!hasAudio) {
                                showEditionsSheet = true
                            } else if (readingMode == ReadingMode.READ_ONLY) {
                                viewModel.updateReadingMode(ReadingMode.READ_AUDIO)
                                showAudioPill = true
                            } else {
                                showAudioPill = !showAudioPill
                            }
                        },
                        isReadAloudActive = readAloudState.ttsActive,
                        onReadAloud = {
                            when {
                                readAloudState.ttsActive -> showTtsSheet = true
                                readAloudState.syncStatus == SyncStatus.READY ||
                                    readAloudState.syncStatus == SyncStatus.LOADING -> showVoicePicker = true
                                else -> {
                                    readAloud.startTts()
                                    showTtsSheet = true
                                }
                            }
                        }
                    )
                }
            }

            // Floating 2-Row Liquid Acoustic Glass Text Selection Toolbar
            state.activeSelection?.let { selection ->
                SelectionToolbarOverlay(
                    selection = selection,
                    containerSize = containerSize,
                    anchorOffset = webViewOffset,
                    anchorSize = webViewSize,
                    initialColor = HighlightColor.fromId(state.preferences.lastHighlightColor),
                    initialStyle = HighlightStyle.fromId(state.preferences.lastHighlightStyle),
                    hasAudio = state.book?.selectedAudioKey != null,
                    isDarkTheme = effectiveTheme.isDark,
                    readerBg = readerBgColor,
                    readerFg = readerFgColor,
                    onStyleChanged = viewModel::updateHighlightStylePref,
                    onQuickHighlight = { color, style ->
                        viewModel.quickHighlightSelection(color, style, foliateController)
                    },
                    onAddNote = { color, style ->
                        viewModel.openNoteEditorForSelection(color, style, foliateController)
                    },
                    onCopy = {
                        copyQuoteText(selection.text)
                        viewModel.clearSelection(foliateController)
                    },
                    onJumpAudio = {
                        viewModel.jumpAudioToSelection(foliateController)
                    },
                    onTranslate = {
                        translateQuoteText(selection.text)
                        viewModel.clearSelection(foliateController)
                    },
                    onShare = {
                        shareQuoteText(selection.text)
                        viewModel.clearSelection(foliateController)
                    }
                )
            }
        }
    }

    LaunchedEffect(state.playbackState.errorMessage, showExpandedAudio) {
        val err = state.playbackState.errorMessage
        if (!err.isNullOrBlank() && !showExpandedAudio) {
            snackbarHostState.showSnackbar(err)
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
            onExtendSleep = viewModel::extendSleepTimer,
            onCancelSleep = viewModel::cancelSleepTimer,
            onToggleShakeExtend = viewModel::updateShakeToExtendSleep,
            onRestoreSeekEntry = viewModel::restoreSeekEntry,
            onJumpAudioChapter = viewModel::seekToChapter,
            onToggleEq = viewModel::updateEqEnabled,
            onSelectEqPreset = viewModel::applyVoiceEqPreset,
            onChangeEqBandGain = viewModel::updateCustomEqBand,
            onToggleVoiceLeveler = viewModel::updateVoiceLevelerEnabled,
            onChangeVolumeBoost = viewModel::updateVolumeBoostDb,
            onToggleSkipSilence = viewModel::updateSkipSilenceEnabled,
            onToggleMonoMixdown = viewModel::updateMonoMixdownEnabled,
            onSyncAudioToText = viewModel::syncAudioToCurrentText,
            onSyncTextToAudio = {
                viewModel.syncTextToCurrentAudio(foliateController)
                showExpandedAudio = false
            },
            onOpenFullPlayer = if (onOpenFullPlayer != null) {
                {
                    showExpandedAudio = false
                    viewModel.updateReadingMode(ReadingMode.AUDIO_ONLY)
                    onOpenFullPlayer()
                }
            } else null,
            onRetryAudio = viewModel::retryAudio,
            onDismissAudioError = viewModel::clearAudioError,
            onReauthorizeDrive = onReauthorizeDrive,
            readAloud = readAloudState,
            readAloudFontSp = state.preferences.readAloudFontSp,
            onReadAloudFontSize = viewModel::updateReadAloudFontSp,
            onOpenVoicePicker = { showVoicePicker = true },
            onSyncNarrationToPage = {
                viewModel.syncNarrationToPage()
                showExpandedAudio = false
            },
            onNarrationPrevSentence = { readAloud.narrationStep(-1) },
            onNarrationNextSentence = { readAloud.narrationStep(1) }
        )
    }

    if (showTtsSheet && readAloudState.ttsActive) {
        TtsPlayerSheet(
            state = readAloudState,
            bookTitle = state.book?.title.orEmpty(),
            coverModel = readAloudCover,
            fontSp = state.preferences.readAloudFontSp,
            playButtonStyle = state.preferences.playButtonStyle,
            shakeToExtendSleep = state.preferences.shakeToExtendSleep,
            onDismiss = { showTtsSheet = false },
            onFontSize = viewModel::updateReadAloudFontSp,
            onTogglePlayPause = readAloud::ttsTogglePlayPause,
            onPreviousSentence = readAloud::ttsPreviousSentence,
            onNextSentence = readAloud::ttsNextSentence,
            onPreviousSection = readAloud::ttsPreviousSection,
            onNextSection = readAloud::ttsNextSection,
            onReadFromPage = {
                readAloud.ttsReadFromPage()
                showTtsSheet = false
            },
            onSpeedChange = readAloud::ttsSetSpeed,
            onOpenVoicePicker = { showVoicePicker = true },
            onSetSleepMinutes = readAloud::ttsSetSleepMinutes,
            onSetSleepEndOfChapter = readAloud::ttsSetSleepEndOfChapter,
            onCancelSleep = readAloud::ttsCancelSleep,
            onToggleShakeExtend = viewModel::updateShakeToExtendSleep,
            onStop = {
                readAloud.stopTts()
                showTtsSheet = false
            }
        )
    }

    if (showVoicePicker) {
        VoicePickerSheet(
            state = readAloudState,
            bookLanguage = state.bookMetadata?.language,
            favorites = state.preferences.ttsFavoriteVoices,
            narrationSelected = !readAloudState.ttsActive && readAloudState.narrationReady,
            onDismiss = { showVoicePicker = false },
            onSelectNarration = { option ->
                readAloud.selectNarration(option, viewModel::selectNarrationAudio)
                showVoicePicker = false
                showTtsSheet = false
            },
            onSelectVoice = { voice ->
                readAloud.stopPreview()
                readAloud.selectVoice(voice)
                showVoicePicker = false
                showExpandedAudio = false
                showTtsSheet = true
            },
            onPreview = readAloud::previewVoice,
            onStopPreview = readAloud::stopPreview,
            onToggleFavorite = readAloud::toggleFavorite,
            onRefresh = { readAloud.loadVoices(force = true) }
        )
    }

    if (showChaptersSheet) {
        ChaptersAndPairingSheet(
            state = state,
            initialTabIndex = chaptersInitialTab,
            onDismiss = {
                showChaptersSheet = false
                chaptersInitialTab = null
            },
            onJumpEpubOnly = { item -> foliateController.goTo(item.href) },
            onJumpAudioOnly = { ch -> viewModel.seekToChapter(ch) },
            onJumpBothToLink = { link -> viewModel.jumpBothToLink(link, foliateController) },
            onRelinkChapter = viewModel::relinkChapter,
            onOpenBookInfo = {
                showChaptersSheet = false
                chaptersInitialTab = null
                showBookInfoSheet = true
            },
            onJumpHighlight = { h -> viewModel.jumpToHighlight(h, foliateController) },
            onEditHighlight = { h ->
                showChaptersSheet = false
                chaptersInitialTab = null
                viewModel.openHighlightEditor(h)
            },
            onDeleteHighlight = { h -> viewModel.deleteHighlight(h, foliateController) },
            onExportHighlightsMarkdown = {
                val title = state.bookMetadata?.title?.ifBlank { state.book?.title.orEmpty() }
                    ?: state.book?.title.orEmpty()
                val author = state.bookMetadata?.author?.ifBlank { state.book?.author.orEmpty() }
                    ?: state.book?.author
                val md = formatHighlightsAsMarkdown(
                    bookTitle = title,
                    author = author,
                    highlights = state.highlights
                )
                val exportIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/markdown"
                    putExtra(Intent.EXTRA_SUBJECT, "${title.ifBlank { "Book" }} Highlights.md")
                    putExtra(Intent.EXTRA_TEXT, md)
                }
                val launched = runCatching {
                    context.startActivity(Intent.createChooser(exportIntent, "Export Highlights (.md)"))
                }.isSuccess
                if (!launched) {
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar("No app available to export Markdown")
                    }
                }
            }
        )
    }

    val editingHighlight = state.editingHighlight
    val creatingNote = state.creatingNoteForSelection
    if (editingHighlight != null) {
        HighlightEditorSheet(
            quoteText = editingHighlight.text,
            chapterLabel = editingHighlight.chapterLabel,
            progressFraction = editingHighlight.progressFraction,
            initialNote = editingHighlight.note,
            initialColor = HighlightColor.fromId(editingHighlight.color),
            initialStyle = HighlightStyle.fromId(editingHighlight.style),
            isExisting = true,
            onDismiss = viewModel::dismissHighlightEditor,
            onSave = { color, style, note ->
                viewModel.updateExistingHighlight(
                    highlight = editingHighlight,
                    color = color,
                    style = style,
                    note = note,
                    foliateController = foliateController
                )
            },
            onDelete = {
                viewModel.deleteHighlight(editingHighlight, foliateController)
            },
            onCopyQuote = { copyQuoteText(editingHighlight.text) },
            onShareQuote = { shareQuoteText(editingHighlight.text) }
        )
    } else if (creatingNote != null) {
        HighlightEditorSheet(
            quoteText = creatingNote.text,
            chapterLabel = state.currentEpubChapterLabel.takeIf { it.isNotBlank() },
            progressFraction = state.currentEpubFraction.takeIf { it > 0f },
            initialNote = null,
            initialColor = HighlightColor.fromId(state.preferences.lastHighlightColor),
            initialStyle = HighlightStyle.fromId(state.preferences.lastHighlightStyle),
            isExisting = false,
            onDismiss = viewModel::dismissHighlightEditor,
            onSave = { color, style, note ->
                viewModel.saveNewHighlightWithNote(
                    color = color,
                    style = style,
                    note = note,
                    foliateController = foliateController
                )
            },
            onCopyQuote = { copyQuoteText(creatingNote.text) },
            onShareQuote = { shareQuoteText(creatingNote.text) }
        )
    }

    if (showMoreTypographySheet) {
        MoreTypographySheet(
            preferences = state.preferences,
            onDismiss = { showMoreTypographySheet = false },
            onChangeParagraphSpacing = viewModel::updateParagraphSpacing,
            onSelectTextAlign = viewModel::updateTextAlign,
            onToggleHyphenation = viewModel::updateHyphenation,
            onSelectFlowMode = viewModel::updateFlowMode,
            onSelectPageAnimation = viewModel::updatePageAnimation,
            onToggleKeepScreenOn = viewModel::updateKeepScreenOn,
            onToggleAutoDayNight = viewModel::updateAutoDayNight,
            onSelectDayTheme = viewModel::updateDayTheme,
            onSelectNightTheme = viewModel::updateNightTheme
        )
    }

    if (showBookInfoSheet) {
        BookInfoSheet(
            state = state,
            onDismiss = { showBookInfoSheet = false }
        )
    }

    if (showEditionsSheet && state.book != null) {
        BookDetailSheet(
            book = state.book!!,
            mediaFiles = state.mediaFiles,
            onDismiss = { showEditionsSheet = false },
            onSelectAndOpen = { epubId, audioKey ->
                viewModel.updateReadingMode(ReadingMode.READ_AUDIO)
                viewModel.selectEditions(epubId, audioKey)
                showEditionsSheet = false
            },
            onSelectAndReadOnly = { epubId, audioKey ->
                viewModel.updateReadingMode(ReadingMode.READ_ONLY)
                viewModel.selectEditions(epubId, audioKey)
                showEditionsSheet = false
            },
            onSelectAndListen = if (onOpenFullPlayer != null) {
                { epubId, audioKey ->
                    viewModel.updateReadingMode(ReadingMode.AUDIO_ONLY)
                    viewModel.selectEditions(epubId, audioKey)
                    showEditionsSheet = false
                    onOpenFullPlayer()
                }
            } else null
        )
    }
}

@Composable
private fun FootnotePopoverCard(
    footnote: FootnotePayload,
    readerBg: Color,
    readerFg: Color,
    isDarkTheme: Boolean,
    onDismiss: () -> Unit,
    onJumpToNote: () -> Unit
) {
    val fillOverride = if (isDarkTheme) {
        GlassTokens.sheetFill(isDark = true)
    } else {
        readerBg.copy(alpha = 0.94f)
    }
    val textColor = if (isDarkTheme) MaterialTheme.colorScheme.onSurface else readerFg

    GlassPanel(
        shape = RoundedCornerShape(22.dp),
        accentTint = MaterialTheme.colorScheme.primary,
        fillOverride = fillOverride,
        shadowElevation = 16.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (footnote.label.isNotBlank()) "Footnote ${footnote.label}" else "Footnote",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "Close footnote",
                        tint = textColor.copy(alpha = 0.72f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = footnote.text,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    color = textColor
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onJumpToNote) {
                    Text("Jump to Note")
                }
                TextButton(onClick = onDismiss) {
                    Text("Close")
                }
            }
        }
    }
}

@Composable
private fun ReaderBottomActionBar(
    activeTab: ReaderBottomTab,
    hasAudio: Boolean,
    isAudioActiveAndShown: Boolean,
    onOpenChapters: () -> Unit,
    onToggleTab: (ReaderBottomTab) -> Unit,
    onToggleAudioPill: () -> Unit,
    isReadAloudActive: Boolean = false,
    onReadAloud: () -> Unit = {}
) {
    GlassPanel(
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        fillOverride = GlassTokens.sheetFill(),
        shadowElevation = 12.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onOpenChapters, modifier = Modifier.weight(1f).height(48.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                        contentDescription = "Chapters & Table of Contents",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(
                    onClick = { onToggleTab(ReaderBottomTab.BRIGHTNESS_THEMES) },
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    val active = activeTab == ReaderBottomTab.BRIGHTNESS_THEMES
                    Icon(
                        imageVector = Icons.Rounded.LightMode,
                        contentDescription = "Brightness & Color Themes",
                        tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(
                    onClick = { onToggleTab(ReaderBottomTab.PROGRESS) },
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    val active = activeTab == ReaderBottomTab.PROGRESS
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Chapters & Progress",
                        tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(
                    onClick = { onToggleTab(ReaderBottomTab.TYPOGRAPHY) },
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    val active = activeTab == ReaderBottomTab.TYPOGRAPHY
                    Icon(
                        imageVector = Icons.Rounded.TextFormat,
                        contentDescription = "Typography & Layout",
                        tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(
                    onClick = onReadAloud,
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RecordVoiceOver,
                        contentDescription = "Read aloud",
                        tint = if (isReadAloudActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(
                    onClick = onToggleAudioPill,
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    val active = hasAudio && isAudioActiveAndShown
                    Icon(
                        imageVector = Icons.Rounded.Headphones,
                        contentDescription = if (hasAudio) "Toggle Read+Audio Player" else "Select Audio Edition",
                        tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun BottomProgressDock(
    state: ReaderUiState,
    audioActiveInMode: Boolean,
    onSelectReadingMode: (ReadingMode) -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onJumpFraction: (Float) -> Unit,
    onOpenToc: () -> Unit,
    onSyncAudioToText: () -> Unit,
    onSyncTextToAudio: () -> Unit
) {
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(state.currentEpubFraction.coerceIn(0f, 1f)) }
    val displayFraction = if (isScrubbing) scrubFraction else state.currentEpubFraction.coerceIn(0f, 1f)
    val displayPercent = (displayFraction * 100f).roundToInt().coerceIn(0, 100)
    val hasAudio = state.book?.selectedAudioKey != null

    GlassPanel(
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        fillOverride = GlassTokens.sheetFill(),
        shadowElevation = 14.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (hasAudio) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Mode", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ReadingModeSwitcherPill(
                        currentMode = state.preferences.readingMode,
                        hasEpub = true,
                        hasAudio = true,
                        onSelectMode = onSelectReadingMode
                    )
                }
            }

            // Bottom-reachable Chapter Previous / Title / Next row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalIconButton(
                    onClick = onPrevChapter,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous Chapter")
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpenToc)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = state.currentEpubChapterLabel.ifBlank { state.book?.title ?: "Reading Position" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val metaText = if (state.currentPageTotal > 0) {
                        val estPage = if (isScrubbing) {
                            ((displayFraction * state.currentPageTotal).roundToInt() + 1).coerceIn(1, state.currentPageTotal)
                        } else {
                            state.currentPageCurrent
                        }
                        "Page $estPage / ${state.currentPageTotal} · $displayPercent%"
                    } else {
                        "$displayPercent% read"
                    }
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                FilledTonalIconButton(
                    onClick = onNextChapter,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Next Chapter")
                }
            }

            Slider(
                value = displayFraction,
                onValueChange = { raw ->
                    isScrubbing = true
                    scrubFraction = raw.coerceIn(0f, 1f)
                },
                onValueChangeFinished = {
                    isScrubbing = false
                    onJumpFraction(scrubFraction)
                },
                valueRange = 0f..1f
            )

            if (audioActiveInMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = onSyncTextToAudio,
                        modifier = Modifier.weight(1f).height(42.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Icon(Icons.Rounded.AutoStories, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Text -> Audio", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    FilledTonalButton(
                        onClick = onSyncAudioToText,
                        modifier = Modifier.weight(1f).height(42.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Audio -> Text", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomThemesDock(
    preferences: UserPreferences,
    effectiveTheme: ReaderTheme,
    onBrightnessChange: (Float) -> Unit,
    onToggleAutoDayNight: () -> Unit,
    onSelectTheme: (ReaderTheme) -> Unit
) {
    val isSystemBrightness = preferences.readerBrightness < 0f
    val sliderBrightness = if (isSystemBrightness) 0.55f else preferences.readerBrightness.coerceIn(0.05f, 1.0f)

    GlassPanel(
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        fillOverride = GlassTokens.sheetFill(),
        shadowElevation = 14.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Rounded.BrightnessLow,
                    contentDescription = "Low brightness",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                Slider(
                    value = sliderBrightness,
                    onValueChange = { onBrightnessChange(it.coerceIn(0.05f, 1.0f)) },
                    valueRange = 0.05f..1.0f,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    Icons.Rounded.BrightnessHigh,
                    contentDescription = "High brightness",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                FilterChip(
                    selected = isSystemBrightness,
                    onClick = { onBrightnessChange(if (isSystemBrightness) 0.6f else -1f) },
                    label = { Text("Sys", style = MaterialTheme.typography.labelMedium) }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Color Themes", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                FilterChip(
                    selected = preferences.readerAutoDayNight,
                    onClick = onToggleAutoDayNight,
                    leadingIcon = {
                        Icon(
                            Icons.Rounded.DarkMode,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("Auto Day/Night") }
                )
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(horizontal = 2.dp)
            ) {
                items(ReaderTheme.entries, key = { it.id }) { theme ->
                    val selected = effectiveTheme == theme
                    val bg = remember(theme.backgroundHex) { Color(android.graphics.Color.parseColor(theme.backgroundHex)) }
                    val fg = remember(theme.foregroundHex) { Color(android.graphics.Color.parseColor(theme.foregroundHex)) }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = bg,
                        border = BorderStroke(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .clickable { onSelectTheme(theme) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Aa",
                                fontWeight = FontWeight.Bold,
                                color = fg,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = theme.label,
                                color = fg,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BottomTypographyDock(
    preferences: UserPreferences,
    onChangeFontSize: (Int) -> Unit,
    onChangeMargin: (Int) -> Unit,
    onChangeLineHeight: (Float) -> Unit,
    onSelectFontFamily: (ReaderFontFamily) -> Unit,
    onOpenMoreSettings: () -> Unit
) {
    GlassPanel(
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        fillOverride = GlassTokens.sheetFill(),
        shadowElevation = 14.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = { onChangeFontSize(preferences.fontSizeSp - 1) },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(Icons.Rounded.Remove, contentDescription = "Smaller text")
                }
                Slider(
                    value = preferences.fontSizeSp.toFloat().coerceIn(12f, 32f),
                    onValueChange = { onChangeFontSize(it.roundToInt().coerceIn(12, 32)) },
                    valueRange = 12f..32f,
                    steps = 19,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${preferences.fontSizeSp}px",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
                IconButton(
                    onClick = { onChangeFontSize(preferences.fontSizeSp + 1) },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Larger text")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Margins", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${preferences.marginPx}px", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Slider(
                        value = preferences.marginPx.toFloat().coerceIn(8f, 64f),
                        onValueChange = { onChangeMargin(it.roundToInt().coerceIn(8, 64)) },
                        valueRange = 8f..64f
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Line Height", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(String.format(Locale.US, "%.2f", preferences.lineHeight), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Slider(
                        value = preferences.lineHeight.coerceIn(1.1f, 2.4f),
                        onValueChange = { onChangeLineHeight(((it * 20f).roundToInt() / 20f).coerceIn(1.1f, 2.4f)) },
                        valueRange = 1.1f..2.2f
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    ReaderFontFamily.entries.forEach { family ->
                        FilterChip(
                            selected = preferences.fontFamily == family,
                            onClick = { onSelectFontFamily(family) },
                            label = { Text(family.label, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
                TextButton(onClick = onOpenMoreSettings) {
                    Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("More")
                }
            }
        }
    }
}

@Composable
private fun FloatingAudioMiniPill(
    state: ReaderUiState,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipBack: () -> Unit,
    onSkipForward: () -> Unit,
    onClosePill: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val playback = state.playbackState
    val prefs = state.preferences
    val dur = playback.durationMs.coerceAtLeast(1L)
    val progress = (playback.currentPositionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)

    val coverModel: Any? = remember(
        playback.activeMediaCoverPath,
        playback.activeHighResCoverUrl,
        state.book?.coverThumbnailLink
    ) {
        playback.activeMediaCoverPath?.let { File(it) }
            ?: playback.activeHighResCoverUrl
            ?: CoverArtUtils.upgradeDriveThumbnailUrl(state.book?.coverThumbnailLink, 400)
    }

    GlassPanel(
        shape = RoundedCornerShape(20.dp),
        fillOverride = GlassTokens.sheetFill(),
        shadowElevation = 12.dp,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onExpand)
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (coverModel != null) {
                    AsyncImage(
                        model = coverModel,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.Headphones,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.width(4.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = playback.currentChapter?.title ?: state.book?.title ?: "Audiobook",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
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
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }

                ClearSkipButton(
                    isForward = false,
                    seconds = prefs.skipBackSeconds,
                    roundedStyle = prefs.rewindButtonStyle == RewindButtonStyle.ROUNDED,
                    buttonSize = 40.dp,
                    canvasSize = 30.dp,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSkipBack()
                    }
                )

                PlayPauseMorphButton(
                    isPlaying = playback.isPlaying,
                    isBuffering = playback.isBuffering,
                    style = prefs.playButtonStyle,
                    sizeDp = 42.dp,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onTogglePlayPause()
                    }
                )

                ClearSkipButton(
                    isForward = true,
                    seconds = prefs.skipForwardSeconds,
                    roundedStyle = prefs.rewindButtonStyle == RewindButtonStyle.ROUNDED,
                    buttonSize = 40.dp,
                    canvasSize = 30.dp,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSkipForward()
                    }
                )

                IconButton(onClick = onClosePill, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "Hide player pill",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
            )
        }
    }
}

@Composable
private fun AutoScrollFloatingBar(
    speedPxPerSec: Int,
    onDecreaseSpeed: () -> Unit,
    onIncreaseSpeed: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassPanel(
        shape = CircleShape,
        fillOverride = GlassTokens.sheetFill(),
        shadowElevation = 10.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Auto-Scroll · $speedPxPerSec px/s",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 6.dp)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDecreaseSpeed, modifier = Modifier.size(42.dp)) {
                    Icon(Icons.Rounded.Remove, contentDescription = "Slower auto-scroll")
                }
                IconButton(onClick = onIncreaseSpeed, modifier = Modifier.size(42.dp)) {
                    Icon(Icons.Rounded.Add, contentDescription = "Faster auto-scroll")
                }
                FilledIconButton(onClick = onStop, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Rounded.Stop, contentDescription = "Stop auto-scroll", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
