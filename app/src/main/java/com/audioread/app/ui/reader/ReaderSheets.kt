package com.audioread.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.audioread.app.data.db.AudioChapterEntity
import com.audioread.app.data.db.ChapterLinkEntity
import com.audioread.app.data.parser.EpubTocItem
import com.audioread.app.data.prefs.ReaderFlowMode
import com.audioread.app.data.prefs.ReaderFontFamily
import com.audioread.app.data.prefs.ReaderTheme
import com.audioread.app.data.prefs.UserPreferences
import com.audioread.app.ui.common.formatDurationMs
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    onCancelSleep: () -> Unit,
    onSyncAudioToText: () -> Unit,
    onSyncTextToAudio: () -> Unit,
    onOpenFullPlayer: (() -> Unit)? = null
) {
    val playback = state.playbackState
    val currentChapter = playback.currentChapter
    val durationMs = playback.durationMs.coerceAtLeast(1L)

    var showSleepDialog by remember { mutableStateOf(false) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubMs by remember { mutableFloatStateOf(playback.currentPositionMs.toFloat()) }

    val displayPosMs = if (isScrubbing) scrubMs.toLong() else playback.currentPositionMs

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (!state.book?.coverThumbnailLink.isNullOrBlank()) {
                    AsyncImage(
                        model = state.book?.coverThumbnailLink,
                        contentDescription = state.book?.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(width = 56.dp, height = 84.dp)
                            .clip(MaterialTheme.shapes.small)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.book?.title.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = currentChapter?.title ?: "Audiobook Stream",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (playback.sleepRemainingMs > 0L || playback.sleepEndOfChapter) {
                        val label = if (playback.sleepEndOfChapter) {
                            "Sleep: End of chapter (${formatDurationMs(playback.sleepRemainingMs)})"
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
                    IconButton(onClick = onOpenFullPlayer) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInFull,
                            contentDescription = "Open full audiobook player",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Timeline seekbar
            Column {
                Slider(
                    value = displayPosMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                    onValueChange = {
                        isScrubbing = true
                        scrubMs = it
                    },
                    onValueChangeFinished = {
                        isScrubbing = false
                        onSeekToMs(scrubMs.toLong())
                    },
                    valueRange = 0f..durationMs.toFloat()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(formatDurationMs(displayPosMs), style = MaterialTheme.typography.labelSmall)
                    val remaining = (durationMs - displayPosMs).coerceAtLeast(0L)
                    Text("-${formatDurationMs(remaining)}", style = MaterialTheme.typography.labelSmall)
                }
            }

            // Transport controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onPrevChapter) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous chapter", modifier = Modifier.size(30.dp))
                }
                IconButton(onClick = onSkipBack) {
                    Icon(Icons.Rounded.Replay10, contentDescription = "Back 15s", modifier = Modifier.size(30.dp))
                }
                FilledIconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(64.dp)
                ) {
                    if (playback.isBuffering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playback.isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
                IconButton(onClick = onSkipForward) {
                    Icon(Icons.Rounded.Forward30, contentDescription = "Forward 30s", modifier = Modifier.size(30.dp))
                }
                IconButton(onClick = onNextChapter) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next chapter", modifier = Modifier.size(30.dp))
                }
            }

            // Chapter Sync Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onSyncTextToAudio,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Rounded.AutoStories, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Text -> Audio", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onSyncAudioToText,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Audio -> Text", maxLines = 1)
                }
            }

            HorizontalDivider()

            // Speed controls
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Playback Speed", style = MaterialTheme.typography.titleSmall)
                    Text(
                        String.format(Locale.US, "%.2fx", playback.playbackSpeed),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
                Slider(
                    value = playback.playbackSpeed,
                    onValueChange = { raw ->
                        val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.5f, 3.0f)
                        onSpeedChange(snapped)
                    },
                    valueRange = 0.5f..3.0f
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f).forEach { preset ->
                        FilterChip(
                            selected = kotlin.math.abs(playback.playbackSpeed - preset) < 0.03f,
                            onClick = { onSpeedChange(preset) },
                            label = { Text("${preset}x") }
                        )
                    }
                }
            }

            // Sleep Timer trigger
            OutlinedButton(
                onClick = { showSleepDialog = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Bedtime, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                val text = when {
                    playback.sleepEndOfChapter -> "Sleep Timer: End of Chapter (${formatDurationMs(playback.sleepRemainingMs)})"
                    playback.sleepRemainingMs > 0L -> "Sleep Timer: ${formatDurationMs(playback.sleepRemainingMs)}"
                    else -> "Sleep Timer: Off"
                }
                Text(text)
            }
        }
    }

    if (showSleepDialog) {
        AlertDialog(
            onDismissRequest = { showSleepDialog = false },
            title = { Text("Sleep Timer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(15, 30, 45, 60).forEach { mins ->
                        TextButton(
                            onClick = {
                                onSetSleepMinutes(mins)
                                showSleepDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("$mins minutes")
                        }
                    }
                    TextButton(
                        onClick = {
                            onSetSleepEndOfChapter()
                            showSleepDialog = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("End of current chapter")
                    }
                    if (playback.sleepRemainingMs > 0L || playback.sleepEndOfChapter) {
                        TextButton(
                            onClick = {
                                onCancelSleep()
                                showSleepDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Turn Off Timer", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSleepDialog = false }) { Text("Close") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChaptersAndPairingSheet(
    state: ReaderUiState,
    onDismiss: () -> Unit,
    onJumpEpubOnly: (EpubTocItem) -> Unit,
    onJumpAudioOnly: (AudioChapterEntity) -> Unit,
    onJumpBothToLink: (ChapterLinkEntity) -> Unit,
    onRelinkChapter: (EpubTocItem, AudioChapterEntity) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(if (state.chapterLinks.isNotEmpty()) 0 else 1) }
    var relinkingEpub by remember { mutableStateOf<EpubTocItem?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.82f)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Paired (${state.chapterLinks.size})") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("EPUB TOC (${state.epubToc.size})") }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Audio (${state.audioChapters.size})") }
                )
            }

            when (selectedTab) {
                0 -> {
                    if (state.chapterLinks.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "No auto-paired chapters yet. Pick an EPUB chapter in the TOC tab and tap the link icon to pair manually.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxWidth()) {
                            items(state.chapterLinks, key = { "${it.epubChapterHref}_${it.audioChapterIndex}" }) { link ->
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
                                HorizontalDivider()
                            }
                        }
                    }
                }
                1 -> {
                    val linksByHref = remember(state.chapterLinks) {
                        state.chapterLinks.associateBy { it.epubChapterHref }
                    }
                    LazyColumn(modifier = Modifier.fillMaxWidth()) {
                        items(state.epubToc, key = { "${it.href}_${it.label}" }) { item ->
                            val isActive = state.currentEpubHref == item.href
                            val linked = linksByHref[item.href]
                            ListItem(
                                colors = ListItemDefaults.colors(
                                    containerColor = if (isActive) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                                    } else {
                                        Color.Transparent
                                    }
                                ),
                                headlineContent = {
                                    Text(
                                        text = item.label,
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
                                    if (state.audioChapters.isNotEmpty()) {
                                        IconButton(onClick = { relinkingEpub = item }) {
                                            Icon(Icons.Rounded.Link, contentDescription = "Pair with audio chapter")
                                        }
                                    }
                                },
                                modifier = Modifier.clickable {
                                    onJumpEpubOnly(item)
                                    onDismiss()
                                }
                            )
                            HorizontalDivider()
                        }
                    }
                }
                2 -> {
                    LazyColumn(modifier = Modifier.fillMaxWidth()) {
                        items(state.audioChapters, key = { "${it.chapterIndex}_${it.startMs}" }) { ch ->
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
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                modifier = Modifier.clickable {
                                    onJumpAudioOnly(ch)
                                    onDismiss()
                                }
                            )
                            HorizontalDivider()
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
                    items(state.audioChapters, key = { "${it.chapterIndex}_${it.title}" }) { audioCh ->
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AppearanceSheet(
    preferences: UserPreferences,
    onDismiss: () -> Unit,
    onSelectTheme: (ReaderTheme) -> Unit,
    onChangeFontSize: (Int) -> Unit,
    onChangeLineHeight: (Float) -> Unit,
    onSelectFontFamily: (ReaderFontFamily) -> Unit,
    onSelectFlowMode: (ReaderFlowMode) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Reader Appearance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

            // Themes
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ReaderTheme.entries.forEach { theme ->
                    val selected = preferences.readerTheme == theme
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clickable { onSelectTheme(theme) }
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color(android.graphics.Color.parseColor(theme.backgroundHex)))
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    shape = CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "Aa",
                                color = Color(android.graphics.Color.parseColor(theme.foregroundHex)),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(theme.label, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            // Font size
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Font Size", style = MaterialTheme.typography.bodyLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(onClick = { onChangeFontSize(preferences.fontSizeSp - 1) }) {
                        Icon(Icons.Rounded.Remove, contentDescription = "Decrease font size")
                    }
                    Text("${preferences.fontSizeSp}px", fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = { onChangeFontSize(preferences.fontSizeSp + 1) }) {
                        Icon(Icons.Rounded.Add, contentDescription = "Increase font size")
                    }
                }
            }

            // Line height
            Column {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Line Spacing", style = MaterialTheme.typography.bodyLarge)
                    Text(String.format(Locale.US, "%.2f", preferences.lineHeight), fontWeight = FontWeight.SemiBold)
                }
                Slider(
                    value = preferences.lineHeight,
                    onValueChange = { onChangeLineHeight(((it * 20f).roundToInt() / 20f)) },
                    valueRange = 1.2f..2.2f
                )
            }

            // Font family
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Typeface", style = MaterialTheme.typography.bodyLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReaderFontFamily.entries.forEach { family ->
                        FilterChip(
                            selected = preferences.fontFamily == family,
                            onClick = { onSelectFontFamily(family) },
                            label = { Text(family.label) }
                        )
                    }
                }
            }

            // Flow mode
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Reading Mode", style = MaterialTheme.typography.bodyLarge)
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
        }
    }
}
