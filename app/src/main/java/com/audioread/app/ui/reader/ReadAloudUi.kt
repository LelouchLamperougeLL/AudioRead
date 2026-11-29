package com.audioread.app.ui.reader

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardTab
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowLeft
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowRight
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.audioread.app.data.prefs.PlayButtonStyle
import com.audioread.app.data.sync.NarrationOption
import com.audioread.app.tts.TtsEngineId
import com.audioread.app.tts.TtsVoice
import com.audioread.app.tts.VoiceGender
import com.audioread.app.ui.player.PlayPauseMorphButton
import com.audioread.app.ui.player.SleepTimerSheet
import com.audioread.app.ui.player.SpeedControlSheet
import com.audioread.app.ui.theme.GlassBottomSheet
import com.audioread.app.ui.theme.GlassPanel
import com.audioread.app.ui.theme.GlassTokens
import java.util.Locale

// ---------------------------------------------------------------------------- sentence panel

/** Previous / current / next sentence, like a lyrics view, for narration and TTS. */
@Composable
fun ReadAloudSentencePanel(
    previous: String?,
    current: String?,
    next: String?,
    fontSp: Int,
    modifier: Modifier = Modifier,
    placeholder: String = "Waiting for the first sentence…",
) {
    val dim = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = previous.orEmpty(),
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = (fontSp - 3).coerceAtLeast(11).sp),
            color = dim,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
            modifier = Modifier.fillMaxWidth()
        ) {
            AnimatedContent(
                targetState = current,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "readAloudSentence"
            ) { text ->
                Text(
                    text = text ?: placeholder,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = fontSp.sp,
                        lineHeight = (fontSp * 1.35f).sp
                    ),
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    color = if (text == null) dim else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                )
            }
        }
        Text(
            text = next.orEmpty(),
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = (fontSp - 3).coerceAtLeast(11).sp),
            color = dim,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun ReadAloudFontButtons(fontSp: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onChange(fontSp - 2) }, enabled = fontSp > 12) {
            Text("A−", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        TextButton(onClick = { onChange(fontSp + 2) }, enabled = fontSp < 32) {
            Text("A+", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ---------------------------------------------------------------------------- TTS mini pill

@Composable
fun ReadAloudMiniPill(
    state: ReadAloudUiState,
    bookTitle: String,
    coverModel: Any?,
    playButtonStyle: PlayButtonStyle,
    onExpand: () -> Unit,
    onPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val tts = state.tts
    val progress = if (tts.sentencesInSection > 0) {
        ((tts.sentenceInSection + 1).toFloat() / tts.sentencesInSection.toFloat()).coerceIn(0f, 1f)
    } else 0f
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
                CoverThumb(coverModel, 38)
                Spacer(Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = bookTitle.ifBlank { "Read aloud" },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = listOfNotNull(
                        tts.sectionLabel.ifBlank { null },
                        tts.voice?.displayName
                    ).joinToString(" · ").ifBlank { "Text to speech" }
                    Text(
                        text = tts.error ?: subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (tts.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onPrevious() }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous sentence", modifier = Modifier.size(28.dp))
                }
                PlayPauseMorphButton(
                    isPlaying = tts.isPlaying,
                    isBuffering = tts.isBuffering && tts.isPlaying,
                    style = playButtonStyle,
                    sizeDp = 42.dp,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onTogglePlayPause()
                    }
                )
                IconButton(onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onNext() }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Next sentence", modifier = Modifier.size(28.dp))
                }
                IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "Stop read aloud",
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
private fun CoverThumb(coverModel: Any?, sizeDp: Int) {
    if (coverModel != null) {
        AsyncImage(
            model = coverModel,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape(8.dp))
        )
    } else {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(sizeDp.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Rounded.RecordVoiceOver,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size((sizeDp / 2).dp)
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------- TTS player sheet

@Composable
fun TtsPlayerSheet(
    state: ReadAloudUiState,
    bookTitle: String,
    coverModel: Any?,
    fontSp: Int,
    playButtonStyle: PlayButtonStyle,
    shakeToExtendSleep: Boolean,
    onDismiss: () -> Unit,
    onFontSize: (Int) -> Unit,
    onTogglePlayPause: () -> Unit,
    onPreviousSentence: () -> Unit,
    onNextSentence: () -> Unit,
    onPreviousSection: () -> Unit,
    onNextSection: () -> Unit,
    onReadFromPage: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onOpenVoicePicker: () -> Unit,
    onSetSleepMinutes: (Int) -> Unit,
    onSetSleepEndOfChapter: () -> Unit,
    onCancelSleep: () -> Unit,
    onToggleShakeExtend: (Boolean) -> Unit,
    onStop: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val tts = state.tts
    var showSpeed by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    val sleepActive = tts.sleepRemainingMs > 0L || tts.sleepEndOfChapter

    GlassBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CoverThumb(coverModel, 52)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = bookTitle.ifBlank { "Read aloud" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = tts.sectionLabel.ifBlank { "Text to speech" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                ReadAloudFontButtons(fontSp, onFontSize)
            }

            tts.error?.let { err ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            ReadAloudSentencePanel(
                previous = tts.previousText,
                current = tts.current?.text,
                next = tts.nextText,
                fontSp = fontSp,
                placeholder = if (tts.isBuffering) "Preparing voice…" else "Press play to read aloud"
            )

            Column {
                val progress = if (tts.sentencesInSection > 0) {
                    ((tts.sentenceInSection + 1).toFloat() / tts.sentencesInSection.toFloat()).coerceIn(0f, 1f)
                } else 0f
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                )
                if (tts.sentencesInSection > 0) {
                    Text(
                        text = "Sentence ${tts.sentenceInSection + 1} of ${tts.sentencesInSection}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onReadFromPage, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardTab, contentDescription = "Read from this page")
                }
                IconButton(onClick = onPreviousSection, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.KeyboardDoubleArrowLeft, contentDescription = "Previous chapter", modifier = Modifier.size(28.dp))
                }
                IconButton(onClick = onPreviousSentence, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous sentence", modifier = Modifier.size(32.dp))
                }
                PlayPauseMorphButton(
                    isPlaying = tts.isPlaying,
                    isBuffering = tts.isBuffering && tts.isPlaying,
                    style = playButtonStyle,
                    sizeDp = 64.dp,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onTogglePlayPause()
                    }
                )
                IconButton(onClick = onNextSentence, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Next sentence", modifier = Modifier.size(32.dp))
                }
                IconButton(onClick = onNextSection, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.KeyboardDoubleArrowRight, contentDescription = "Next chapter", modifier = Modifier.size(28.dp))
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                ReadAloudTile(
                    top = { Text(String.format(Locale.US, "%.1f×", tts.speed), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) },
                    label = "Speed",
                    onClick = { showSpeed = true },
                    modifier = Modifier.weight(1f)
                )
                ReadAloudTile(
                    top = { Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null) },
                    label = tts.voice?.displayName ?: "Voice",
                    onClick = onOpenVoicePicker,
                    modifier = Modifier.weight(1f)
                )
                ReadAloudTile(
                    top = {
                        Icon(
                            Icons.Rounded.Bedtime,
                            contentDescription = null,
                            tint = if (sleepActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    label = when {
                        tts.sleepEndOfChapter -> "End of chapter"
                        tts.sleepRemainingMs > 0L -> "${(tts.sleepRemainingMs / 60_000L) + 1} min"
                        else -> "Sleep Timer"
                    },
                    onClick = { showSleep = true },
                    modifier = Modifier.weight(1f)
                )
            }

            TextButton(onClick = onStop, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Stop reading aloud")
            }
        }
    }

    if (showSpeed) {
        SpeedControlSheet(
            playbackSpeed = tts.speed,
            onDismiss = { showSpeed = false },
            onSpeedChange = onSpeedChange
        )
    }
    if (showSleep) {
        SleepTimerSheet(
            sleepRemainingMs = tts.sleepRemainingMs,
            sleepEndOfChapter = tts.sleepEndOfChapter,
            shakeToExtendSleep = shakeToExtendSleep,
            onDismiss = { showSleep = false },
            onSetSleepMinutes = onSetSleepMinutes,
            onSetSleepEndOfChapter = onSetSleepEndOfChapter,
            onExtendSleep = { add ->
                val remainingMin = (tts.sleepRemainingMs / 60_000L).toInt()
                onSetSleepMinutes(remainingMin + add)
            },
            onCancelSleep = onCancelSleep,
            onToggleShakeExtend = onToggleShakeExtend
        )
    }
}

@Composable
fun ReadAloudTile(
    top: @Composable () -> Unit,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.height(72.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 8.dp)
        ) {
            top()
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// ---------------------------------------------------------------------------- voice picker

private enum class EngineFilter(val label: String) {
    ALL("All"), NARRATION("Book narration"), EDGE("Edge TTS"), ANDROID("Device voices"), OPENAI("OpenAI-compatible")
}

private enum class GenderFilter(val label: String) { ALL("All"), FEMALE("Female"), MALE("Male") }

@Composable
fun VoicePickerSheet(
    state: ReadAloudUiState,
    bookLanguage: String?,
    favorites: Set<String>,
    narrationSelected: Boolean,
    onDismiss: () -> Unit,
    onSelectNarration: (NarrationOption) -> Unit,
    onSelectVoice: (TtsVoice) -> Unit,
    onPreview: (TtsVoice) -> Unit,
    onStopPreview: () -> Unit,
    onToggleFavorite: (TtsVoice) -> Unit,
    onRefresh: () -> Unit,
) {
    var engineFilter by rememberSaveable { mutableStateOf(EngineFilter.ALL) }
    var genderFilter by rememberSaveable { mutableStateOf(GenderFilter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    val bookLang = remember(bookLanguage) {
        bookLanguage?.split(',')?.firstOrNull()?.trim()?.substringBefore('-')?.lowercase()?.takeIf { it.length in 2..3 }
    }
    var onlyBookLanguage by rememberSaveable { mutableStateOf(bookLang != null) }
    var engineMenuOpen by remember { mutableStateOf(false) }
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.62f).dp

    val activeVoiceKey = state.tts.voice?.key?.takeIf { state.ttsActive } ?: state.selectedVoiceKey.takeIf { !narrationSelected }

    val filtered = remember(state.voices, engineFilter, genderFilter, query, onlyBookLanguage, bookLang) {
        state.voices.filter { v ->
            val engineOk = when (engineFilter) {
                EngineFilter.ALL -> true
                EngineFilter.NARRATION -> false
                EngineFilter.EDGE -> v.engine == TtsEngineId.EDGE
                EngineFilter.ANDROID -> v.engine == TtsEngineId.ANDROID
                EngineFilter.OPENAI -> v.engine == TtsEngineId.OPENAI
            }
            val genderOk = when (genderFilter) {
                GenderFilter.ALL -> true
                GenderFilter.FEMALE -> v.gender == VoiceGender.FEMALE
                GenderFilter.MALE -> v.gender == VoiceGender.MALE
            }
            val langOk = !onlyBookLanguage || bookLang == null || v.locale.isBlank() ||
                v.locale.lowercase().startsWith(bookLang) || v.detail?.contains("Multilingual", ignoreCase = true) == true
            val q = query.trim()
            val queryOk = q.isEmpty() || v.displayName.contains(q, true) || v.localeLabel.contains(q, true) ||
                v.locale.contains(q, true) || v.id.contains(q, true)
            engineOk && genderOk && langOk && queryOk
        }
    }

    GlassBottomSheet(onDismissRequest = { onStopPreview(); onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(Modifier.fillMaxWidth()) {
                Text(
                    "Select Voice",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Center)
                )
                IconButton(onClick = onRefresh, modifier = Modifier.align(Alignment.CenterEnd)) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Reload voices")
                }
            }

            Box {
                Surface(
                    onClick = { engineMenuOpen = true },
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Voice Engine", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Text(engineFilter.label, style = MaterialTheme.typography.titleMedium)
                        Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                    }
                }
                DropdownMenu(expanded = engineMenuOpen, onDismissRequest = { engineMenuOpen = false }) {
                    EngineFilter.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.label) },
                            onClick = {
                                engineFilter = option
                                engineMenuOpen = false
                            },
                            trailingIcon = if (option == engineFilter) {
                                { Icon(Icons.Rounded.Check, contentDescription = null) }
                            } else null
                        )
                    }
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                placeholder = { Text("Filter voices") },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                GenderFilter.entries.forEach { g ->
                    FilterChip(
                        selected = genderFilter == g,
                        onClick = { genderFilter = g },
                        label = { Text(g.label) }
                    )
                }
                if (bookLang != null) {
                    Spacer(Modifier.weight(1f))
                    FilterChip(
                        selected = onlyBookLanguage,
                        onClick = { onlyBookLanguage = !onlyBookLanguage },
                        label = { Text(if (onlyBookLanguage) "Book language" else "All languages") }
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight),
                contentPadding = PaddingValues(bottom = 8.dp)
            ) {
                val showNarration = engineFilter == EngineFilter.ALL || engineFilter == EngineFilter.NARRATION
                if (showNarration) {
                    item(key = "hdr-narration") { SectionHeader("Narration") }
                    if (state.narrationOptions.isEmpty()) {
                        item(key = "narration-none") {
                            val text = when (state.syncStatus) {
                                SyncStatus.LOADING -> state.syncLabel.ifBlank { "Preparing read-along…" }
                                SyncStatus.UNAVAILABLE -> "This edition's sync file could not be loaded."
                                else -> "No synced audiobook for this edition. Add one with align-library.mjs (Sync folder)."
                            }
                            InfoRow(text)
                        }
                    } else {
                        items(state.narrationOptions, key = { "narr-${it.audioKey ?: it.narrator}" }) { option ->
                            VoiceRow(
                                title = "Book narration",
                                chip = null,
                                subtitle = option.narrator,
                                selected = narrationSelected && option.isSelected,
                                isFavorite = null,
                                previewing = false,
                                onPreview = null,
                                onToggleFavorite = null,
                                onClick = { onSelectNarration(option) }
                            )
                        }
                    }
                }

                if (engineFilter != EngineFilter.NARRATION) {
                    val favs = filtered.filter { it.key in favorites }
                    if (favs.isNotEmpty()) {
                        item(key = "hdr-fav") { SectionHeader("Favorites") }
                        items(favs, key = { "fav-${it.key}" }) { voice ->
                            TtsVoiceRow(voice, activeVoiceKey, favorites, state.previewingVoiceKey, onSelectVoice, onPreview, onStopPreview, onToggleFavorite)
                        }
                    }
                    if (state.voicesLoading && state.voices.isEmpty()) {
                        item(key = "loading") {
                            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp))
                            }
                        }
                    }
                    for (engine in TtsEngineId.entries) {
                        val wanted = when (engineFilter) {
                            EngineFilter.ALL -> true
                            EngineFilter.EDGE -> engine == TtsEngineId.EDGE
                            EngineFilter.ANDROID -> engine == TtsEngineId.ANDROID
                            EngineFilter.OPENAI -> engine == TtsEngineId.OPENAI
                            EngineFilter.NARRATION -> false
                        }
                        if (!wanted) continue
                        val voices = filtered.filter { it.engine == engine }
                        val error = state.voiceErrors[engine]
                        val hint = when {
                            error != null -> "${engine.label} unavailable: $error"
                            voices.isEmpty() && engine == TtsEngineId.OPENAI && !state.voicesLoading ->
                                "Add a free OpenAI-compatible server (e.g. Kokoro-FastAPI) in Settings → Read aloud."
                            voices.isEmpty() && !state.voicesLoading && state.voices.any { it.engine == engine } ->
                                "No ${engine.label} voices match the filters."
                            voices.isEmpty() && !state.voicesLoading && engine == TtsEngineId.ANDROID ->
                                "No device voices installed. Install Google Speech Services from the Play Store."
                            else -> null
                        }
                        if (voices.isEmpty() && hint == null) continue
                        item(key = "hdr-${engine.name}") { SectionHeader(engine.label) }
                        if (hint != null) item(key = "hint-${engine.name}") { InfoRow(hint) }
                        items(voices, key = { "${engine.name}-${it.key}" }) { voice ->
                            TtsVoiceRow(voice, activeVoiceKey, favorites, state.previewingVoiceKey, onSelectVoice, onPreview, onStopPreview, onToggleFavorite)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TtsVoiceRow(
    voice: TtsVoice,
    activeVoiceKey: String?,
    favorites: Set<String>,
    previewingKey: String?,
    onSelect: (TtsVoice) -> Unit,
    onPreview: (TtsVoice) -> Unit,
    onStopPreview: () -> Unit,
    onToggleFavorite: (TtsVoice) -> Unit,
) {
    VoiceRow(
        title = voice.displayName,
        chip = when (voice.gender) {
            VoiceGender.FEMALE -> "Female"
            VoiceGender.MALE -> "Male"
            VoiceGender.UNKNOWN -> null
        },
        subtitle = listOfNotNull(voice.localeLabel.ifBlank { null }, voice.detail).joinToString(" · "),
        selected = voice.key == activeVoiceKey,
        isFavorite = voice.key in favorites,
        previewing = previewingKey == voice.key,
        onPreview = { if (previewingKey == voice.key) onStopPreview() else onPreview(voice) },
        onToggleFavorite = { onToggleFavorite(voice) },
        onClick = { onSelect(voice) }
    )
}

@Composable
private fun VoiceRow(
    title: String,
    chip: String?,
    subtitle: String,
    selected: Boolean,
    isFavorite: Boolean?,
    previewing: Boolean,
    onPreview: (() -> Unit)?,
    onToggleFavorite: (() -> Unit)?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else Color.Transparent)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onPreview != null) {
            Surface(
                onClick = onPreview,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (previewing) {
                        Icon(Icons.Rounded.Stop, contentDescription = "Stop preview")
                    } else {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Preview voice")
                    }
                }
            }
        } else {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(42.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Headphones, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (chip != null) {
                    Spacer(Modifier.width(8.dp))
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                        Text(
                            chip,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (selected) {
            Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
        }
        if (isFavorite != null && onToggleFavorite != null) {
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (isFavorite) "Remove from favorites" else "Add to favorites",
                    tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Column {
        Spacer(Modifier.height(6.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    }
}

@Composable
private fun InfoRow(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp)
    )
}

// ---------------------------------------------------------------------------- narration add-on

/** Read-along block for the audiobook sheet: synced sentences + voice switcher. */
@Composable
fun NarrationReadAlongSection(
    state: ReadAloudUiState,
    fontSp: Int,
    onFontSize: (Int) -> Unit,
    onOpenVoicePicker: () -> Unit,
    onSyncToPage: () -> Unit,
    onPreviousSentence: () -> Unit,
    onNextSentence: () -> Unit,
) {
    val synced = state.syncStatus == SyncStatus.READY || state.syncStatus == SyncStatus.LOADING
    if (!synced) {
        // No sentence sync for this edition: only offer the text-to-speech voices.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Read aloud with a text-to-speech voice",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Surface(
                onClick = onOpenVoicePicker,
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Voices", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Read-along" + (state.narrator?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            ReadAloudFontButtons(fontSp, onFontSize)
        }
        when (state.syncStatus) {
            SyncStatus.READY -> ReadAloudSentencePanel(
                previous = state.narrationPrev,
                current = state.narrationCurrent,
                next = state.narrationNext,
                fontSp = fontSp,
                placeholder = "Play to follow the text sentence by sentence"
            )
            SyncStatus.LOADING -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(state.syncLabel.ifBlank { "Preparing read-along…" }, style = MaterialTheme.typography.bodySmall)
            }
            else -> Unit
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state.syncStatus == SyncStatus.READY) {
                IconButton(onClick = onSyncToPage) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardTab, contentDescription = "Narrate from this page")
                }
                IconButton(onClick = onPreviousSentence) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous sentence")
                }
                IconButton(onClick = onNextSentence) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Next sentence")
                }
            }
            Spacer(Modifier.weight(1f))
            Surface(
                onClick = onOpenVoicePicker,
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Book narration", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
