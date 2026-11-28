package com.audioread.app.ui.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.audioread.app.data.db.BookEntity
import com.audioread.app.data.db.BookMediaFileEntity
import com.audioread.app.data.parser.CoverArtUtils
import com.audioread.app.ui.common.formatBytes
import com.audioread.app.ui.theme.GlassBottomSheet
import com.audioread.app.ui.theme.GlassTokens
import java.io.File

@Composable
fun BookDetailSheet(
    book: BookEntity,
    mediaFiles: List<BookMediaFileEntity>,
    onDismiss: () -> Unit,
    onSelectAndOpen: (epubFileId: String?, audioKey: String?) -> Unit,
    onSelectAndListen: ((epubFileId: String?, audioKey: String?) -> Unit)? = null,
    onSelectAndReadOnly: ((epubFileId: String?, audioKey: String?) -> Unit)? = null
) {
    val epubs = remember(mediaFiles) {
        mediaFiles.filter { it.role == BookMediaFileEntity.ROLE_EPUB }.sortedBy { it.sortOrder }
    }
    val m4bs = remember(mediaFiles) {
        mediaFiles.filter { it.role == BookMediaFileEntity.ROLE_M4B }.sortedBy { it.sortOrder }
    }
    val multiTracks = remember(mediaFiles) {
        mediaFiles.filter { it.role == BookMediaFileEntity.ROLE_AUDIO_TRACK }.sortedBy { it.sortOrder }
    }

    var pickedEpubId by remember(book.bookId, book.selectedEpubFileId) {
        mutableStateOf(book.selectedEpubFileId ?: epubs.firstOrNull()?.fileId)
    }
    var pickedAudioKey by remember(book.bookId, book.selectedAudioKey) {
        mutableStateOf(book.selectedAudioKey ?: m4bs.firstOrNull()?.fileId)
    }

    val isDark = GlassTokens.isDarkSurface()
    val coverModel: Any? = remember(book.coverThumbnailLink) {
        val raw = book.coverThumbnailLink?.trim()?.takeIf { it.isNotEmpty() } ?: return@remember null
        if (raw.startsWith("/")) File(raw) else CoverArtUtils.upgradeDriveThumbnailUrl(raw, 800)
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
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, GlassTokens.specularBorderBrush(isDark)),
                        shadowElevation = 6.dp,
                        modifier = Modifier.size(width = 64.dp, height = 96.dp)
                    ) {
                        AsyncImage(
                            model = coverModel,
                            contentDescription = book.title,
                            contentScale = ContentScale.Crop
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (!book.author.isNullOrBlank()) {
                        Text(
                            text = book.author,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (book.seriesPath.isNotEmpty()) {
                        Text(
                            text = book.seriesPath,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (book.hasMapsSubfolder) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(top = 4.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Map,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = "Includes Maps & Illustrations folder on Drive",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }

            if (epubs.isNotEmpty()) {
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.AutoStories, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("EPUB Edition", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                }
                epubs.forEach { epub ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = pickedEpubId == epub.fileId,
                                onClick = { pickedEpubId = epub.fileId },
                                role = Role.RadioButton
                            )
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = pickedEpubId == epub.fileId,
                            onClick = null
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(epub.editionLabel, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${epub.fileName} · ${formatBytes(epub.sizeBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (m4bs.isNotEmpty()) {
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Audiobook Narrator / Edition", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                }
                m4bs.forEach { m4b ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = pickedAudioKey == m4b.fileId,
                                onClick = { pickedAudioKey = m4b.fileId },
                                role = Role.RadioButton
                            )
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = pickedAudioKey == m4b.fileId,
                            onClick = null
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(m4b.editionLabel, style = MaterialTheme.typography.bodyMedium)
                            val chNote = if (m4b.pairedChapterTxtFileId != null) "Chapters .txt paired" else "MP4 chapters"
                            Text(
                                "${formatBytes(m4b.sizeBytes)} · $chNote",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else if (multiTracks.isNotEmpty()) {
                HorizontalDivider()
                Text(
                    "Multi-file Audiobook (${multiTracks.size} tracks)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(4.dp))
            val hasAudio = pickedAudioKey != null || multiTracks.isNotEmpty()
            val hasEpub = epubs.isNotEmpty()
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (hasEpub && hasAudio) {
                    Button(
                        onClick = { onSelectAndOpen(pickedEpubId, pickedAudioKey) },
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Icon(Icons.Rounded.AutoStories, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Read + Audio")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                (onSelectAndReadOnly ?: onSelectAndOpen)(pickedEpubId, pickedAudioKey)
                            },
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Icon(Icons.Rounded.AutoStories, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Read Only")
                        }
                        if (onSelectAndListen != null) {
                            OutlinedButton(
                                onClick = { onSelectAndListen(pickedEpubId, pickedAudioKey) },
                                modifier = Modifier.weight(1f).height(46.dp)
                            ) {
                                Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Audio Only")
                            }
                        }
                    }
                } else if (hasEpub) {
                    Button(
                        onClick = { (onSelectAndReadOnly ?: onSelectAndOpen)(pickedEpubId, pickedAudioKey) },
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Icon(Icons.Rounded.AutoStories, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open Book (Read Only)")
                    }
                } else if (hasAudio) {
                    Button(
                        onClick = { (onSelectAndListen ?: onSelectAndOpen)(pickedEpubId, pickedAudioKey) },
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open Audiobook (Audio Only)")
                    }
                }
            }
        }
    }
}
