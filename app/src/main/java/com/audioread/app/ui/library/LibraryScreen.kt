package com.audioread.app.ui.library

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.audioread.app.data.db.BookEntity
import com.audioread.app.data.local.LocalMediaIds
import com.audioread.app.data.parser.CoverArtUtils
import com.audioread.app.data.prefs.LibraryGroupBy
import com.audioread.app.data.prefs.LibraryLayoutMode
import com.audioread.app.data.prefs.LibrarySortBy
import com.audioread.app.data.prefs.MiniPlayerStyle
import com.audioread.app.data.prefs.ReadingMode
import com.audioread.app.data.prefs.UserPreferences
import com.audioread.app.ui.common.formatDurationMs
import com.audioread.app.ui.common.formatRemainingCompact
import com.audioread.app.ui.theme.GlassBottomSheet
import com.audioread.app.ui.theme.GlassIconButton
import com.audioread.app.ui.theme.GlassPanel
import com.audioread.app.ui.theme.GlassPill
import com.audioread.app.ui.theme.GlassTokens
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    rootFolderId: String,
    onOpenBook: (String) -> Unit,
    onOpenPlayer: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onReauthorizeDrive: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val detailBook by viewModel.detailBook.collectAsStateWithLifecycle()
    val detailFiles by viewModel.detailMediaFiles.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    val collapsedSections = remember { mutableStateMapOf<String, Boolean>() }
    var showOrganizeSheet by remember { mutableStateOf(false) }

    LaunchedEffect(rootFolderId, state.preferences.localLibraryFolders) {
        viewModel.maybeAutoSync(rootFolderId, state.preferences.localLibraryFolders)
    }

    val openBookSmart: (BookEntity) -> Unit = { book ->
        scope.launch {
            if (viewModel.needsEditionPicker(book.bookId)) {
                viewModel.openBookDetails(book.bookId)
            } else {
                when (state.preferences.readingMode) {
                    ReadingMode.AUDIO_ONLY -> {
                        if (!book.selectedAudioKey.isNullOrBlank()) {
                            onOpenPlayer(book.bookId)
                        } else {
                            onOpenBook(book.bookId)
                        }
                    }
                    ReadingMode.READ_ONLY, ReadingMode.READ_AUDIO -> {
                        if (!book.selectedEpubFileId.isNullOrBlank()) {
                            onOpenBook(book.bookId)
                        } else if (!book.selectedAudioKey.isNullOrBlank()) {
                            onOpenPlayer(book.bookId)
                        } else {
                            viewModel.openBookDetails(book.bookId)
                        }
                    }
                }
            }
        }
    }

    val cfg = LocalConfiguration.current
    val useGrid = when (state.preferences.libraryLayoutMode) {
        LibraryLayoutMode.GRID -> true
        LibraryLayoutMode.LIST -> false
        LibraryLayoutMode.FOLLOW_SYSTEM -> {
            cfg.orientation == Configuration.ORIENTATION_LANDSCAPE || cfg.screenWidthDp >= 560
        }
    }
    val gridColumns = if (useGrid) {
        resolveGridColumnCount(state.preferences.libraryGridColumns, cfg.screenWidthDp)
    } else {
        1
    }

    val activeBookId = state.playbackState.activeBookId ?: state.fallbackAudioBook?.bookId
    val hasMiniPlayer = activeBookId != null

    val subtitleText = remember(state.rootFolderName, state.preferences.localLibraryFolders) {
        val localCount = state.preferences.localLibraryFolders.size
        when {
            !state.rootFolderName.isNullOrBlank() && localCount > 0 -> "${state.rootFolderName} + $localCount local"
            !state.rootFolderName.isNullOrBlank() -> state.rootFolderName
            localCount == 1 -> state.preferences.localLibraryFolders.first().displayName
            localCount > 1 -> "$localCount local folders"
            else -> null
        }
    }

    Scaffold(
        topBar = {
            LibrarySearchTopBar(
                totalBooks = state.totalBookCount,
                folderName = subtitleText,
                searchQuery = state.searchQuery,
                isSyncing = state.isSyncing,
                isBackgroundSyncing = state.isBackgroundSyncing,
                onSearchChange = viewModel::setSearchQuery,
                onOpenOrganize = { showOrganizeSheet = true },
                onSync = { viewModel.syncLibrary(rootFolderId, state.preferences.localLibraryFolders, silent = false) },
                onOpenSettings = onOpenSettings
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                AnimatedVisibility(visible = state.authRequired) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = "Drive token expired. Re-authorize to continue streaming.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onReauthorizeDrive) {
                                Text("Re-authorize")
                            }
                        }
                    }
                }

                AnimatedVisibility(visible = state.isBackgroundSyncing && !state.isSyncing) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.5.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                        trackColor = Color.Transparent
                    )
                }

                AnimatedVisibility(visible = state.isSyncing) {
                    val p = state.scanProgress
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (p != null) {
                                "Scanning Drive: ${p.booksFound} books (${p.foldersVisited} folders) · ${p.currentFolderName}"
                            } else {
                                "Scanning Google Drive..."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!state.syncError.isNullOrBlank()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = state.syncError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { viewModel.clearSyncError() }) {
                                Text("Dismiss")
                            }
                        }
                    }
                }

                if (state.hasDriveBooks && state.hasLocalBooks) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LibrarySourceFilter.entries.forEach { filter ->
                            FilterChip(
                                selected = state.sourceFilter == filter,
                                onClick = { viewModel.setSourceFilter(filter) },
                                label = { Text(filter.label) }
                            )
                        }
                    }
                }

                if (state.books.isEmpty() && !state.isSyncing) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = when {
                                    state.searchQuery.isNotBlank() -> "No matching books"
                                    state.sourceFilter != LibrarySourceFilter.ALL -> "No ${state.sourceFilter.label.lowercase()} books found"
                                    else -> "No books synced yet"
                                },
                                style = MaterialTheme.typography.titleMedium
                            )
                            if (state.searchQuery.isBlank() && state.sourceFilter == LibrarySourceFilter.ALL) {
                                Button(
                                    onClick = {
                                        viewModel.syncLibrary(
                                            rootFolderId,
                                            state.preferences.localLibraryFolders,
                                            silent = false
                                        )
                                    }
                                ) {
                                    Text("Scan Library Folders")
                                }
                            }
                        }
                    }
                } else {
                    val bottomInset = if (hasMiniPlayer) 98.dp else 16.dp
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(gridColumns),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 8.dp,
                            bottom = bottomInset
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (state.currentBooks.isNotEmpty() && state.searchQuery.isBlank()) {
                            item(
                                key = "header_current",
                                span = { GridItemSpan(gridColumns) }
                            ) {
                                Text(
                                    text = "Current",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                                )
                            }
                            item(
                                key = "row_current",
                                span = { GridItemSpan(gridColumns) }
                            ) {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(state.currentBooks, key = { "cur_${it.bookId}" }) { book ->
                                        BookGridCard(
                                            book = book,
                                            speedAdjustedTime = state.preferences.showSpeedAdjustedTime,
                                            multiFileSummary = state.multiFileSummaries[book.bookId],
                                            showLocalBadge = state.hasDriveBooks && state.hasLocalBooks && LocalMediaIds.isLocalId(book.bookId),
                                            onClick = { openBookSmart(book) },
                                            onLongClick = { viewModel.openBookDetails(book.bookId) },
                                            modifier = Modifier.width(142.dp)
                                        )
                                    }
                                }
                            }
                        }

                        state.sections.forEach { section ->
                            val showHeader = state.preferences.libraryGroupBy != LibraryGroupBy.NONE ||
                                state.sections.size > 1
                            val isCollapsed = showHeader && collapsedSections[section.key] == true

                            if (showHeader) {
                                item(
                                    key = "sec_${section.key}",
                                    span = { GridItemSpan(gridColumns) }
                                ) {
                                    SectionHeaderRow(
                                        title = section.title,
                                        count = section.books.size,
                                        collapsed = isCollapsed,
                                        onToggle = {
                                            collapsedSections[section.key] = !isCollapsed
                                        }
                                    )
                                }
                            }

                            if (!isCollapsed) {
                                items(
                                    items = section.books,
                                    key = { "${section.key}_${it.bookId}" }
                                ) { book ->
                                    val showLocal = state.hasDriveBooks && state.hasLocalBooks && LocalMediaIds.isLocalId(book.bookId)
                                    val mfSummary = state.multiFileSummaries[book.bookId]
                                    if (useGrid) {
                                        BookGridCard(
                                            book = book,
                                            speedAdjustedTime = state.preferences.showSpeedAdjustedTime,
                                            multiFileSummary = mfSummary,
                                            showLocalBadge = showLocal,
                                            onClick = { openBookSmart(book) },
                                            onLongClick = { viewModel.openBookDetails(book.bookId) }
                                        )
                                    } else {
                                        BookListRow(
                                            book = book,
                                            speedAdjustedTime = state.preferences.showSpeedAdjustedTime,
                                            showSeriesSubtitle = state.preferences.libraryGroupBy != LibraryGroupBy.SERIES,
                                            multiFileSummary = mfSummary,
                                            showLocalBadge = showLocal,
                                            onClick = { openBookSmart(book) },
                                            onLongClick = { viewModel.openBookDetails(book.bookId) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (activeBookId != null) {
                LibraryMiniPlayer(
                    state = state,
                    targetBookId = activeBookId,
                    floating = state.preferences.miniPlayerStyle == MiniPlayerStyle.FLOATING,
                    onOpenPlayer = { onOpenPlayer(activeBookId) },
                    onTogglePlayPause = { viewModel.toggleMiniPlayerPlayPause(activeBookId) },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }

    if (showOrganizeSheet) {
        LibraryOrganizeSheet(
            preferences = state.preferences,
            onDismiss = { showOrganizeSheet = false },
            onSelectLayout = viewModel::updateLayoutMode,
            onChangeColumns = viewModel::updateGridColumns,
            onSelectGroupBy = viewModel::updateGroupBy,
            onSelectSortBy = viewModel::updateSortBy,
            onSelectThenBy = viewModel::updateThenSortBy,
            onSelectMiniStyle = viewModel::updateMiniPlayerStyle
        )
    }

    if (detailBook != null) {
        BookDetailSheet(
            book = detailBook!!,
            mediaFiles = detailFiles,
            onDismiss = { viewModel.closeBookDetails() },
            onSelectAndOpen = { epubId, audioKey ->
                val bId = detailBook!!.bookId
                viewModel.updateReadingMode(ReadingMode.READ_AUDIO)
                viewModel.selectEditions(bId, epubId, audioKey)
                viewModel.closeBookDetails()
                onOpenBook(bId)
            },
            onSelectAndReadOnly = { epubId, audioKey ->
                val bId = detailBook!!.bookId
                viewModel.updateReadingMode(ReadingMode.READ_ONLY)
                viewModel.selectEditions(bId, epubId, audioKey)
                viewModel.closeBookDetails()
                onOpenBook(bId)
            },
            onSelectAndListen = { epubId, audioKey ->
                val bId = detailBook!!.bookId
                viewModel.updateReadingMode(ReadingMode.AUDIO_ONLY)
                viewModel.selectEditions(bId, epubId, audioKey)
                viewModel.closeBookDetails()
                onOpenPlayer(bId)
            }
        )
    }
}

@Composable
private fun LibrarySearchTopBar(
    totalBooks: Int,
    folderName: String?,
    searchQuery: String,
    isSyncing: Boolean,
    isBackgroundSyncing: Boolean,
    onSearchChange: (String) -> Unit,
    onOpenOrganize: () -> Unit,
    onSync: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GlassPill(
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Search in $totalBooks books...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchChange("") },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            GlassIconButton(
                onClick = onOpenOrganize,
                size = 46.dp
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "View & Sort",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp)
                )
            }

            val syncActive = isSyncing || isBackgroundSyncing
            GlassIconButton(
                onClick = onSync,
                enabled = !syncActive,
                size = 46.dp
            ) {
                if (syncActive) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Sync Library",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            GlassIconButton(
                onClick = onOpenSettings,
                size = 46.dp
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = "Settings",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (!folderName.isNullOrBlank()) {
            Text(
                text = folderName,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

@Composable
private fun SectionHeaderRow(
    title: String,
    count: Int,
    collapsed: Boolean,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onToggle)
            .padding(top = 12.dp, bottom = 4.dp, start = 2.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
        Icon(
            imageVector = if (collapsed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
            contentDescription = if (collapsed) "Expand" else "Collapse",
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookGridCard(
    book: BookEntity,
    speedAdjustedTime: Boolean,
    multiFileSummary: MultiFileAudioSummary? = null,
    showLocalBadge: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val progress = remember(book.lastAudioPositionMs, book.audioDurationMs, book.lastEpubFraction, multiFileSummary) {
        computeBookProgressFraction(book, multiFileSummary)
    }
    val remainingMs = remember(book.lastAudioPositionMs, book.audioDurationMs, book.playbackSpeed, speedAdjustedTime, multiFileSummary) {
        computeRemainingAudioMs(book, speedAdjustedTime, multiFileSummary)
    }
    val coverModel = remember(book.coverThumbnailLink) {
        resolveLibraryCoverModel(mediaCoverPath = null, coverUrl = book.coverThumbnailLink, sizePx = 600)
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .border(1.dp, GlassTokens.specularBorderBrush(), RoundedCornerShape(16.dp))
        ) {
            if (coverModel != null) {
                AsyncImage(
                    model = coverModel,
                    contentDescription = book.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (book.selectedAudioKey != null) Icons.Rounded.Headphones else Icons.Rounded.AutoStories,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }

            if (showLocalBadge) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                ) {
                    Text(
                        text = "LOCAL",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            if (progress > 0f) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xCC0B0C10),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        PieProgressRing(
                            progress = progress,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "${(progress * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    }
                }
            }
        }

        Text(
            text = book.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )

        Row(
            modifier = Modifier.padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            when {
                remainingMs != null -> {
                    Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = formatRemainingCompact(remainingMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                !book.author.isNullOrBlank() -> {
                    Text(
                        text = book.author,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                book.selectedEpubFileId != null -> {
                    Text(
                        text = if (book.epubLocalPath != null) "EPUB Cached" else "EPUB",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun PieProgressRing(
    progress: Float,
    color: Color,
    modifier: Modifier = Modifier
) {
    val clamped = progress.coerceIn(0f, 1f)
    Canvas(modifier = modifier) {
        val strokeWidth = size.minDimension * 0.14f
        drawCircle(
            color = Color.White.copy(alpha = 0.55f),
            style = Stroke(width = strokeWidth)
        )
        val inset = strokeWidth * 1.4f
        drawArc(
            color = color,
            startAngle = -90f,
            sweepAngle = 360f * clamped,
            useCenter = true,
            topLeft = Offset(inset, inset),
            size = Size(size.width - inset * 2f, size.height - inset * 2f)
        )
    }
}

private fun resolveLibraryCoverModel(
    mediaCoverPath: String?,
    coverUrl: String?,
    sizePx: Int = 600
): Any? {
    val localCover = mediaCoverPath
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { java.io.File(it) }
        ?.takeIf { it.exists() && it.length() > 0L }
    if (localCover != null) return localCover

    val rawUrl = coverUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (rawUrl.startsWith("/")) {
        val file = java.io.File(rawUrl)
        if (file.exists() && file.length() > 0L) return file
    }
    return CoverArtUtils.upgradeDriveThumbnailUrl(rawUrl, sizePx)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookListRow(
    book: BookEntity,
    speedAdjustedTime: Boolean,
    showSeriesSubtitle: Boolean,
    multiFileSummary: MultiFileAudioSummary? = null,
    showLocalBadge: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val progress = remember(book.lastAudioPositionMs, book.audioDurationMs, book.lastEpubFraction, multiFileSummary) {
        computeBookProgressFraction(book, multiFileSummary)
    }
    val remainingMs = remember(book.lastAudioPositionMs, book.audioDurationMs, book.playbackSpeed, speedAdjustedTime, multiFileSummary) {
        computeRemainingAudioMs(book, speedAdjustedTime, multiFileSummary)
    }
    val coverModel = remember(book.coverThumbnailLink) {
        resolveLibraryCoverModel(mediaCoverPath = null, coverUrl = book.coverThumbnailLink, sizePx = 300)
    }

    GlassPanel(
        shape = RoundedCornerShape(16.dp),
        fillOverride = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f),
        shadowElevation = 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                if (coverModel != null) {
                    AsyncImage(
                        model = coverModel,
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.AutoStories,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!book.author.isNullOrBlank()) {
                    Text(
                        text = book.author,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (showSeriesSubtitle && book.seriesPath.isNotEmpty()) {
                    Text(
                        text = book.seriesPath,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (showLocalBadge) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "LOCAL",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                    if (progress > 0f) {
                        Text(
                            text = "${(progress * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (remainingMs != null) {
                        Text(
                            text = "${formatRemainingCompact(remainingMs)} left",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (book.selectedEpubFileId != null) {
                        Text(
                            text = if (book.epubLocalPath != null) "EPUB Cached" else "EPUB",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (progress > 0f) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp)
                            .height(3.dp)
                            .clip(CircleShape)
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryMiniPlayer(
    state: LibraryUiState,
    targetBookId: String,
    floating: Boolean,
    onOpenPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activePlayback = state.playbackState
    val isLive = activePlayback.activeBookId == targetBookId
    val fallback = state.fallbackAudioBook

    val title = if (isLive) activePlayback.activeTitle else (fallback?.title ?: "Audiobook")
    val subtitle = if (isLive) {
        activePlayback.currentChapter?.title ?: formatDurationMs(activePlayback.currentPositionMs)
    } else {
        val ch = fallback?.lastEpubChapterLabel
        if (!ch.isNullOrBlank()) ch else "Resume · ${formatDurationMs(fallback?.lastAudioPositionMs ?: 0L)}"
    }
    val coverModel = remember(
        isLive,
        activePlayback.activeMediaCoverPath,
        activePlayback.activeHighResCoverUrl,
        activePlayback.activeCoverUrl,
        fallback?.coverThumbnailLink
    ) {
        resolveLibraryCoverModel(
            mediaCoverPath = if (isLive) activePlayback.activeMediaCoverPath else null,
            coverUrl = if (isLive) (activePlayback.activeHighResCoverUrl ?: activePlayback.activeCoverUrl) else fallback?.coverThumbnailLink,
            sizePx = 400
        )
    }
    val isPlaying = isLive && activePlayback.isPlaying
    val isBuffering = isLive && activePlayback.isBuffering

    val outerModifier = if (floating) {
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp)
    } else {
        modifier.fillMaxWidth()
    }

    val containerShape = if (floating) RoundedCornerShape(18.dp) else RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)

    GlassPanel(
        shape = containerShape,
        shadowElevation = if (floating) 14.dp else 10.dp,
        modifier = outerModifier
            .clip(containerShape)
            .clickable(onClick = onOpenPlayer)
    ) {
        Column(modifier = if (!floating) Modifier.navigationBarsPadding() else Modifier) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer),
                    contentAlignment = Alignment.Center
                ) {
                    if (coverModel != null) {
                        AsyncImage(
                            model = coverModel,
                            contentDescription = title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Headphones,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                FilledIconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(44.dp)
                ) {
                    if (isBuffering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play"
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryOrganizeSheet(
    preferences: UserPreferences,
    onDismiss: () -> Unit,
    onSelectLayout: (LibraryLayoutMode) -> Unit,
    onChangeColumns: (Int) -> Unit,
    onSelectGroupBy: (LibraryGroupBy) -> Unit,
    onSelectSortBy: (LibrarySortBy) -> Unit,
    onSelectThenBy: (LibrarySortBy) -> Unit,
    onSelectMiniStyle: (MiniPlayerStyle) -> Unit
) {
    GlassBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Library Layout & Sorting",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("View Mode", style = MaterialTheme.typography.titleSmall)
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    LibraryLayoutMode.entries.forEachIndexed { idx, mode ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(
                                index = idx,
                                count = LibraryLayoutMode.entries.size
                            ),
                            selected = preferences.libraryLayoutMode == mode,
                            onClick = { onSelectLayout(mode) },
                            icon = {
                                val ic = when (mode) {
                                    LibraryLayoutMode.GRID -> Icons.Rounded.GridView
                                    LibraryLayoutMode.LIST -> Icons.AutoMirrored.Rounded.FormatListBulleted
                                    LibraryLayoutMode.FOLLOW_SYSTEM -> null
                                }
                                if (ic != null) Icon(ic, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        ) {
                            val short = when (mode) {
                                LibraryLayoutMode.GRID -> "Grid"
                                LibraryLayoutMode.LIST -> "List"
                                LibraryLayoutMode.FOLLOW_SYSTEM -> "Auto"
                            }
                            Text(short, maxLines = 1)
                        }
                    }
                }
            }

            if (preferences.libraryLayoutMode != LibraryLayoutMode.LIST) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Grid Columns", style = MaterialTheme.typography.titleSmall)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = preferences.libraryGridColumns == 0,
                            onClick = { onChangeColumns(0) },
                            label = { Text("Auto") }
                        )
                        IconButton(
                            onClick = {
                                val next = if (preferences.libraryGridColumns == 0) 2 else (preferences.libraryGridColumns - 1).coerceAtLeast(2)
                                onChangeColumns(next)
                            },
                            enabled = preferences.libraryGridColumns != 2
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = "Fewer columns")
                        }
                        Text(
                            text = if (preferences.libraryGridColumns == 0) "Auto" else "${preferences.libraryGridColumns}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        IconButton(
                            onClick = {
                                val next = if (preferences.libraryGridColumns == 0) 3 else (preferences.libraryGridColumns + 1).coerceAtMost(5)
                                onChangeColumns(next)
                            },
                            enabled = preferences.libraryGridColumns < 5
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "More columns")
                        }
                    }
                }
            }

            HorizontalDivider()

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Group by", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LibraryGroupBy.entries.forEach { g ->
                        FilterChip(
                            selected = preferences.libraryGroupBy == g,
                            onClick = { onSelectGroupBy(g) },
                            label = { Text(g.label) }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Sort by", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LibrarySortBy.entries.forEach { s ->
                        FilterChip(
                            selected = preferences.librarySortBy == s,
                            onClick = { onSelectSortBy(s) },
                            label = { Text(s.label) }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Then by", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LibrarySortBy.entries.forEach { s ->
                        FilterChip(
                            selected = preferences.libraryThenSortBy == s,
                            onClick = { onSelectThenBy(s) },
                            label = { Text(s.label) }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Mini Player Style", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MiniPlayerStyle.entries.forEach { style ->
                        FilterChip(
                            selected = preferences.miniPlayerStyle == style,
                            onClick = { onSelectMiniStyle(style) },
                            label = { Text(style.label) }
                        )
                    }
                }
            }
        }
    }
}
