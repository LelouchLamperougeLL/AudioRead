package com.audioread.app.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.audioread.app.data.db.BookEntity
import com.audioread.app.ui.common.formatDurationMs
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    rootFolderId: String,
    onOpenBook: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onReauthorizeDrive: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val detailBook by viewModel.detailBook.collectAsStateWithLifecycle()
    val detailFiles by viewModel.detailMediaFiles.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    var searchOpen by remember { mutableStateOf(false) }
    val collapsedSeries = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(rootFolderId) {
        viewModel.maybeAutoSync(rootFolderId)
    }

    val openBookSmart: (BookEntity) -> Unit = { book ->
        scope.launch {
            if (viewModel.needsEditionPicker(book.bookId)) {
                viewModel.openBookDetails(book.bookId)
            } else {
                onOpenBook(book.bookId)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("AudioRead", fontWeight = FontWeight.Bold)
                        state.rootFolderName?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = {
                        searchOpen = !searchOpen
                        if (!searchOpen) viewModel.setSearchQuery("")
                    }) {
                        Icon(
                            imageVector = if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = "Search"
                        )
                    }
                    IconButton(
                        onClick = { viewModel.syncLibrary(rootFolderId) },
                        enabled = !state.isSyncing
                    ) {
                        if (state.isSyncing) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Sync Library")
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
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

            AnimatedVisibility(visible = state.isSyncing) {
                val p = state.scanProgress
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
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
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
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

            AnimatedVisibility(visible = searchOpen) {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = viewModel::setSearchQuery,
                    placeholder = { Text("Search title, author, or series...") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(LibraryFilter.entries) { f ->
                    FilterChip(
                        selected = state.filter == f,
                        onClick = { viewModel.setFilter(f) },
                        label = { Text(f.label) }
                    )
                }
            }

            if (state.books.isEmpty() && !state.isSyncing) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = if (state.searchQuery.isNotBlank()) "No matching books" else "No books synced yet",
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (state.searchQuery.isBlank()) {
                            Button(onClick = { viewModel.syncLibrary(rootFolderId) }) {
                                Text("Scan Google Drive Folder")
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val heroBook = state.mostRecentBook
                    if (heroBook != null && state.searchQuery.isBlank() && state.filter == LibraryFilter.ALL) {
                        item(key = "hero_${heroBook.bookId}") {
                            ContinueReadingCard(
                                book = heroBook,
                                onResume = { onOpenBook(heroBook.bookId) },
                                onDetails = { viewModel.openBookDetails(heroBook.bookId) }
                            )
                        }
                    }

                    if (state.searchQuery.isNotBlank() || state.filter == LibraryFilter.IN_PROGRESS) {
                        items(state.books, key = { it.bookId }) { book ->
                            BookRowCard(
                                book = book,
                                showSeriesSubtitle = true,
                                onClick = { openBookSmart(book) },
                                onLongClick = { viewModel.openBookDetails(book.bookId) }
                            )
                        }
                    } else {
                        state.seriesGroups.forEach { group ->
                            val isCollapsed = collapsedSeries[group.seriesName] == true
                            item(key = "series_${group.seriesName}") {
                                SeriesHeaderRow(
                                    seriesName = group.seriesName,
                                    count = group.books.size,
                                    collapsed = isCollapsed,
                                    onToggle = {
                                        collapsedSeries[group.seriesName] = !isCollapsed
                                    }
                                )
                            }
                            if (!isCollapsed) {
                                val subGrouped = group.books.groupBy { book ->
                                    val sub = book.seriesPath.substringAfter(" / ", missingDelimiterValue = "")
                                    sub
                                }
                                subGrouped.forEach { (subSeries, subBooks) ->
                                    if (subSeries.isNotBlank()) {
                                        item(key = "sub_${group.seriesName}_$subSeries") {
                                            Text(
                                                text = subSeries,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.padding(start = 8.dp, top = 4.dp)
                                            )
                                        }
                                    }
                                    items(subBooks, key = { it.bookId }) { book ->
                                        BookRowCard(
                                            book = book,
                                            showSeriesSubtitle = false,
                                            onClick = { openBookSmart(book) },
                                            onLongClick = { viewModel.openBookDetails(book.bookId) }
                                        )
                                    }
                                }
                            }
                        }

                        if (state.standaloneBooks.isNotEmpty() && state.filter != LibraryFilter.SERIES) {
                            if (state.seriesGroups.isNotEmpty()) {
                                item(key = "header_standalone") {
                                    Text(
                                        text = "Standalone Books (${state.standaloneBooks.size})",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                                    )
                                }
                            }
                            items(state.standaloneBooks, key = { it.bookId }) { book ->
                                BookRowCard(
                                    book = book,
                                    showSeriesSubtitle = false,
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

    if (detailBook != null) {
        BookDetailSheet(
            book = detailBook!!,
            mediaFiles = detailFiles,
            onDismiss = { viewModel.closeBookDetails() },
            onSelectAndOpen = { epubId, audioKey ->
                val bId = detailBook!!.bookId
                viewModel.selectEditions(bId, epubId, audioKey)
                viewModel.closeBookDetails()
                onOpenBook(bId)
            }
        )
    }
}

@Composable
private fun ContinueReadingCard(
    book: BookEntity,
    onResume: () -> Unit,
    onDetails: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            CoverThumb(url = book.coverThumbnailLink, title = book.title, widthDp = 64, heightDp = 96)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "CONTINUE READING",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleMedium,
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
                val pct = (book.lastEpubFraction * 100f).roundToInt()
                val audioTime = formatDurationMs(book.lastAudioPositionMs)
                Text(
                    text = "Text $pct% · Audio $audioTime",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    Button(onClick = onResume, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Resume")
                    }
                    OutlinedButton(onClick = onDetails, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                        Text("Editions")
                    }
                }
            }
        }
    }
}

@Composable
private fun SeriesHeaderRow(
    seriesName: String,
    count: Int,
    collapsed: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        onClick = onToggle,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = seriesName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "$count books",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = if (collapsed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                contentDescription = if (collapsed) "Expand" else "Collapse"
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookRowCard(
    book: BookEntity,
    showSeriesSubtitle: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CoverThumb(url = book.coverThumbnailLink, title = book.title, widthDp = 52, heightDp = 78)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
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
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (book.selectedEpubFileId != null) {
                        val epubLabel = if (book.lastEpubFraction > 0f) {
                            "EPUB ${(book.lastEpubFraction * 100f).roundToInt()}%"
                        } else if (book.epubLocalPath != null) {
                            "EPUB Cached"
                        } else {
                            "EPUB"
                        }
                        SmallMediaBadge(icon = Icons.Rounded.AutoStories, text = epubLabel)
                    }
                    if (book.selectedAudioKey != null) {
                        val audioLabel = if (book.lastAudioPositionMs > 0L) {
                            formatDurationMs(book.lastAudioPositionMs)
                        } else {
                            "Audio"
                        }
                        SmallMediaBadge(icon = Icons.Rounded.Headphones, text = audioLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallMediaBadge(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(13.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CoverThumb(
    url: String?,
    title: String,
    widthDp: Int,
    heightDp: Int
) {
    val modifier = Modifier
        .size(width = widthDp.dp, height = heightDp.dp)
        .clip(MaterialTheme.shapes.small)
        .background(MaterialTheme.colorScheme.surfaceVariant)

    if (!url.isNullOrBlank()) {
        AsyncImage(
            model = url,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Rounded.AutoStories,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
