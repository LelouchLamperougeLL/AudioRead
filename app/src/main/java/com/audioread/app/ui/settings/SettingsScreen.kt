package com.audioread.app.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.audioread.app.AppContainer
import com.audioread.app.BuildConfig
import com.audioread.app.data.prefs.AccentSwatch
import com.audioread.app.data.prefs.AppSkin
import com.audioread.app.data.prefs.AppThemeMode
import com.audioread.app.data.prefs.LibraryGroupBy
import com.audioread.app.data.prefs.LibraryLayoutMode
import com.audioread.app.data.prefs.LibrarySortBy
import com.audioread.app.data.prefs.MiniPlayerStyle
import com.audioread.app.data.prefs.PlayButtonStyle
import com.audioread.app.data.prefs.PlayerBackgroundStyle
import com.audioread.app.data.prefs.ReadingMode
import com.audioread.app.data.prefs.RewindButtonStyle
import com.audioread.app.data.prefs.UserPreferences
import com.audioread.app.data.repository.EpubCacheStats
import com.audioread.app.ui.common.formatBytes
import com.audioread.app.ui.player.VoiceEqualizerSheet
import com.audioread.app.ui.update.AppUpdateCoordinator
import com.audioread.app.ui.update.UpdateUiState
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    updateCoordinator: AppUpdateCoordinator,
    onNavigateBack: () -> Unit,
    onChangeFolder: () -> Unit,
    onSignedOut: () -> Unit
) {
    val prefs by container.preferencesRepository.preferences.collectAsStateWithLifecycle(
        initialValue = UserPreferences()
    )
    val updateState by updateCoordinator.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var cacheStats by remember { mutableStateOf(EpubCacheStats(0, 0L)) }
    var showSignOutConfirm by remember { mutableStateOf(false) }
    var showTokenDialog by remember { mutableStateOf(false) }
    var showEqSheet by remember { mutableStateOf(false) }
    var tokenDraft by remember(prefs.githubUpdateToken) { mutableStateOf(prefs.githubUpdateToken) }

    val localFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val displayName = resolveLocalTreeDisplayName(context, treeUri)
            scope.launch {
                container.preferencesRepository.addLocalLibraryFolder(treeUri.toString(), displayName)
                val updatedList = prefs.localLibraryFolders.filterNot { it.treeUri == treeUri.toString() } +
                    com.audioread.app.data.prefs.LocalLibraryFolder(treeUri.toString(), displayName)
                val summary = container.syncCoordinator.syncAndAwait(
                    rootFolderId = null,
                    localFolders = updatedList,
                    silent = false
                )
                val warnSuffix = if (summary.warnings.isNotEmpty()) " · ${summary.warnings.first()}" else ""
                snackbarHostState.showSnackbar("Added \"$displayName\" (${summary.localBookCount} local books)$warnSuffix")
            }
        }
    }

    LaunchedEffect(Unit) {
        cacheStats = container.libraryRepository.getEpubCacheStats()
    }

    LaunchedEffect(updateState) {
        if (updateState is UpdateUiState.UpToDate) {
            snackbarHostState.showSnackbar("AudioRead v${BuildConfig.VERSION_NAME} is up to date")
            updateCoordinator.dismiss()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 32.dp)
        ) {
            // 1. APPEARANCE
            SettingsSectionTitle("Appearance")
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    AppThemeMode.entries.forEachIndexed { idx, mode ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(idx, AppThemeMode.entries.size),
                            selected = prefs.appThemeMode == mode,
                            onClick = { scope.launch { container.preferencesRepository.updateAppThemeMode(mode) } }
                        ) {
                            Text(mode.label, maxLines = 1)
                        }
                    }
                }

                Text("App Skin", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AppSkin.entries.forEach { skin ->
                        val selected = prefs.appSkin == skin
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(skin.darkPreviewBg),
                            border = BorderStroke(
                                width = if (selected) 2.5.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .width(126.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { scope.launch { container.preferencesRepository.updateAppSkin(skin) } }
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(Color(skin.darkDefaultAccent))
                                    )
                                    Box(
                                        modifier = Modifier
                                            .height(14.dp)
                                            .width(42.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color(skin.darkPreviewCard))
                                    )
                                }
                                Text(
                                    text = skin.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFFF0EDE7),
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Text("Accent Color", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AccentSwatch.entries.forEach { swatch ->
                        val selected = prefs.accentSwatch == swatch
                        val swatchColor = swatch.colorArgb?.let { Color(it) } ?: Color(prefs.appSkin.darkDefaultAccent)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { scope.launch { container.preferencesRepository.updateAccentSwatch(swatch) } }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                                        shape = CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (selected) {
                                    val checkColor = if (swatchColor.luminance() > 0.35f) Color.Black else Color.White
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = swatch.label,
                                        tint = checkColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Text(
                                text = if (swatch == AccentSwatch.SKIN_DEFAULT) "Default" else swatch.label.substringBefore(" "),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(top = 12.dp))

            // 2. LIBRARY UI APPEARANCE
            SettingsSectionTitle("Library UI Appearance")
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Layout Mode", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LibraryLayoutMode.entries.forEach { mode ->
                        FilterChip(
                            selected = prefs.libraryLayoutMode == mode,
                            onClick = { scope.launch { container.preferencesRepository.updateLibraryLayoutMode(mode) } },
                            label = { Text(mode.label) }
                        )
                    }
                }

                Text("Group by", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LibraryGroupBy.entries.forEach { groupBy ->
                        FilterChip(
                            selected = prefs.libraryGroupBy == groupBy,
                            onClick = { scope.launch { container.preferencesRepository.updateLibraryGroupBy(groupBy) } },
                            label = { Text(groupBy.label) }
                        )
                    }
                }

                Text("Sort by", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LibrarySortBy.entries.forEach { sortBy ->
                        FilterChip(
                            selected = prefs.librarySortBy == sortBy,
                            onClick = { scope.launch { container.preferencesRepository.updateLibrarySortBy(sortBy) } },
                            label = { Text(sortBy.label) }
                        )
                    }
                }

                Text("Mini Player Style", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MiniPlayerStyle.entries.forEach { style ->
                        FilterChip(
                            selected = prefs.miniPlayerStyle == style,
                            onClick = { scope.launch { container.preferencesRepository.updateMiniPlayerStyle(style) } },
                            label = { Text(style.label) }
                        )
                    }
                }

                Text("Default Open Mode", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReadingMode.entries.forEach { mode ->
                        FilterChip(
                            selected = prefs.readingMode == mode,
                            onClick = { scope.launch { container.preferencesRepository.updateReadingMode(mode) } },
                            label = { Text(mode.label) }
                        )
                    }
                }
            }
            ListItem(
                headlineContent = { Text("Speed-Adjusted Time Remaining") },
                supportingContent = { Text("Adjusts remaining listening time based on your playback speed") },
                trailingContent = {
                    Switch(
                        checked = prefs.showSpeedAdjustedTime,
                        onCheckedChange = { enabled ->
                            scope.launch { container.preferencesRepository.updateShowSpeedAdjustedTime(enabled) }
                        }
                    )
                }
            )
            HorizontalDivider()

            // 3. PLAYER UI APPEARANCE
            SettingsSectionTitle("Player UI Appearance")
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Player Background", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlayerBackgroundStyle.entries.forEach { bg ->
                        FilterChip(
                            selected = prefs.playerBackgroundStyle == bg,
                            onClick = { scope.launch { container.preferencesRepository.updatePlayerBackgroundStyle(bg) } },
                            label = { Text(bg.label) }
                        )
                    }
                }

                Text("Play Button Style", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlayButtonStyle.entries.forEach { style ->
                        FilterChip(
                            selected = prefs.playButtonStyle == style,
                            onClick = { scope.launch { container.preferencesRepository.updatePlayButtonStyle(style) } },
                            label = { Text(style.label) }
                        )
                    }
                }

                Text("Skip Button Shape", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RewindButtonStyle.entries.forEach { style ->
                        FilterChip(
                            selected = prefs.rewindButtonStyle == style,
                            onClick = { scope.launch { container.preferencesRepository.updateRewindButtonStyle(style) } },
                            label = { Text(style.label) }
                        )
                    }
                }
            }
            ListItem(
                headlineContent = { Text("Volume Control in Player") },
                supportingContent = { Text("Show hardware media volume slider below transport controls") },
                trailingContent = {
                    Switch(
                        checked = prefs.showPlayerVolumeControl,
                        onCheckedChange = { enabled ->
                            scope.launch { container.preferencesRepository.updateShowPlayerVolumeControl(enabled) }
                        }
                    )
                }
            )
            ListItem(
                headlineContent = { Text("Show Chapter Numbers") },
                trailingContent = {
                    Switch(
                        checked = prefs.showChapterNumbers,
                        onCheckedChange = { enabled ->
                            scope.launch { container.preferencesRepository.updateShowChapterNumbers(enabled) }
                        }
                    )
                }
            )
            HorizontalDivider()

            // 4. AUDIO & VOICE PROCESSING
            SettingsSectionTitle("Audio & Voice Processing")
            ListItem(
                headlineContent = { Text("Voice Equalizer & Clarity Boost") },
                supportingContent = {
                    val eqSummary = buildString {
                        append(if (prefs.eqEnabled) prefs.eqPreset.label else "EQ Off")
                        if (prefs.voiceLevelerEnabled) append(" · Leveler")
                        if (prefs.volumeBoostDb > 0f) append(" · +${prefs.volumeBoostDb.roundToInt()}dB")
                    }
                    Text(eqSummary)
                },
                leadingContent = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
                modifier = Modifier.clickable { showEqSheet = true }
            )
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Default Speed", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        String.format(Locale.US, "%.2fx", prefs.defaultPlaybackSpeed),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = prefs.defaultPlaybackSpeed,
                    onValueChange = { raw ->
                        val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.5f, 3.0f)
                        scope.launch { container.preferencesRepository.updateDefaultSpeed(snapped) }
                    },
                    valueRange = 0.5f..3.0f
                )

                Text("Skip Forward", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(10, 15, 30, 45, 60).forEach { sec ->
                        FilterChip(
                            selected = prefs.skipForwardSeconds == sec,
                            onClick = { scope.launch { container.preferencesRepository.updateSkipForwardSeconds(sec) } },
                            label = { Text("${sec}s") }
                        )
                    }
                }

                Text("Skip Rewind", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 10, 15, 20, 30).forEach { sec ->
                        FilterChip(
                            selected = prefs.skipBackSeconds == sec,
                            onClick = { scope.launch { container.preferencesRepository.updateSkipBackSeconds(sec) } },
                            label = { Text("${sec}s") }
                        )
                    }
                }

                Text("Auto-Rewind on Resume", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 2, 5, 10, 15).forEach { sec ->
                        FilterChip(
                            selected = prefs.autoRewindSeconds == sec,
                            onClick = { scope.launch { container.preferencesRepository.updateAutoRewindSeconds(sec) } },
                            label = { Text(if (sec == 0) "Off" else "${sec}s") }
                        )
                    }
                }
            }
            ListItem(
                headlineContent = { Text("Skip Silence") },
                supportingContent = { Text("Shortens silent gaps between spoken sentences") },
                trailingContent = {
                    Switch(
                        checked = prefs.skipSilenceEnabled,
                        onCheckedChange = { enabled ->
                            scope.launch { container.preferencesRepository.updateSkipSilenceEnabled(enabled) }
                        }
                    )
                }
            )
            ListItem(
                headlineContent = { Text("Mono Mixdown") },
                supportingContent = { Text("Mix stereo audio to mono for single-earbud listening") },
                trailingContent = {
                    Switch(
                        checked = prefs.monoMixdownEnabled,
                        onCheckedChange = { enabled ->
                            scope.launch { container.preferencesRepository.updateMonoMixdownEnabled(enabled) }
                        }
                    )
                }
            )
            ListItem(
                headlineContent = { Text("Shake to Extend Sleep Timer") },
                supportingContent = { Text("Shake gently during final 45s fade-out to add +10 min") },
                trailingContent = {
                    Switch(
                        checked = prefs.shakeToExtendSleep,
                        onCheckedChange = { enabled ->
                            scope.launch { container.preferencesRepository.updateShakeToExtendSleep(enabled) }
                        }
                    )
                }
            )
            HorizontalDivider()

            // READ ALOUD (book narration sync + text-to-speech)
            SettingsSectionTitle("Read Aloud")
            ListItem(
                headlineContent = { Text("Follow Text While Reading Aloud") },
                supportingContent = { Text("Turn pages with the highlighted sentence (narration and text-to-speech)") },
                trailingContent = {
                    Switch(
                        checked = prefs.readAloudFollowText,
                        onCheckedChange = { enabled ->
                            scope.launch { container.preferencesRepository.updateReadAloudFollowText(enabled) }
                        }
                    )
                }
            )
            var showOpenAiDialog by remember { mutableStateOf(false) }
            ListItem(
                headlineContent = { Text("OpenAI-compatible Voices") },
                supportingContent = {
                    Text(
                        prefs.openAiTtsBaseUrl.ifBlank {
                            "Not set. Point to any /v1/audio/speech server, e.g. a free self-hosted Kokoro-FastAPI (OpenAI itself is paid)."
                        }
                    )
                },
                modifier = Modifier.clickable { showOpenAiDialog = true }
            )
            if (showOpenAiDialog) {
                OpenAiTtsDialog(
                    initialBaseUrl = prefs.openAiTtsBaseUrl,
                    initialApiKey = prefs.openAiTtsApiKey,
                    initialModel = prefs.openAiTtsModel,
                    initialVoices = prefs.openAiTtsVoices,
                    onDismiss = { showOpenAiDialog = false },
                    onSave = { url, key, model, voices ->
                        showOpenAiDialog = false
                        scope.launch {
                            container.preferencesRepository.updateOpenAiTtsConfig(url, key, model, voices)
                            snackbarHostState.showSnackbar(
                                if (url.isBlank()) "OpenAI-compatible voices turned off" else "Saved OpenAI-compatible TTS server"
                            )
                        }
                    }
                )
            }
            HorizontalDivider()

            // 5. GOOGLE DRIVE LIBRARY
            SettingsSectionTitle("Google Drive Library")
            ListItem(
                headlineContent = { Text("Root Folder") },
                supportingContent = {
                    Text(prefs.rootFolderName ?: "Not connected (tap to select or connect)")
                },
                leadingContent = { Icon(Icons.Rounded.Folder, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onChangeFolder)
            )
            ListItem(
                headlineContent = { Text("Force Full Re-scan") },
                supportingContent = { Text("Re-scans Google Drive folders while keeping reading & audio progress") },
                leadingContent = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                modifier = Modifier.clickable {
                    val rootId = prefs.rootFolderId ?: return@clickable
                    scope.launch {
                        val summary = container.syncCoordinator.syncAndAwait(
                            rootFolderId = rootId,
                            localFolders = prefs.localLibraryFolders,
                            silent = false
                        )
                        if (summary.warnings.isEmpty()) {
                            snackbarHostState.showSnackbar("Synced ${summary.driveBookCount} Drive books")
                        } else {
                            snackbarHostState.showSnackbar(summary.warnings.joinToString(" • "))
                        }
                    }
                }
            )
            HorizontalDivider()

            // 6. LOCAL DEVICE LIBRARY
            SettingsSectionTitle("Local Device Library")
            ListItem(
                headlineContent = { Text("Add Local Book Folder") },
                supportingContent = { Text("Scan device EPUBs & M4B/MP3 audiobooks alongside Drive") },
                leadingContent = { Icon(Icons.Rounded.CreateNewFolder, contentDescription = null) },
                modifier = Modifier.clickable { localFolderLauncher.launch(null) }
            )
            prefs.localLibraryFolders.forEach { folder ->
                ListItem(
                    headlineContent = { Text(folder.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text("Device folder") },
                    leadingContent = { Icon(Icons.Rounded.Folder, contentDescription = null) },
                    trailingContent = {
                        IconButton(onClick = {
                            scope.launch {
                                container.preferencesRepository.removeLocalLibraryFolder(folder.treeUri)
                                val remaining = prefs.localLibraryFolders.filterNot { it.treeUri == folder.treeUri }
                                container.syncCoordinator.syncAndAwait(
                                    rootFolderId = null,
                                    localFolders = remaining,
                                    silent = true
                                )
                                snackbarHostState.showSnackbar("Removed \"${folder.displayName}\"")
                            }
                        }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove local folder")
                        }
                    }
                )
            }
            if (prefs.localLibraryFolders.isNotEmpty()) {
                ListItem(
                    headlineContent = { Text("Scan Local Folders Now") },
                    leadingContent = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                    modifier = Modifier.clickable {
                        scope.launch {
                            val summary = container.syncCoordinator.syncAndAwait(
                                rootFolderId = null,
                                localFolders = prefs.localLibraryFolders,
                                silent = false
                            )
                            if (summary.warnings.isEmpty()) {
                                snackbarHostState.showSnackbar("Scanned ${summary.localBookCount} local books")
                            } else {
                                snackbarHostState.showSnackbar(summary.warnings.joinToString(" • "))
                            }
                        }
                    }
                )
            }
            HorizontalDivider()

            // 6. READER & STORAGE
            SettingsSectionTitle("Reader & Storage")
            ListItem(
                headlineContent = { Text("Keep Screen On While Reading") },
                supportingContent = { Text("Prevents screen timeout while reading along with audio") },
                trailingContent = {
                    Switch(
                        checked = prefs.keepScreenOn,
                        onCheckedChange = { enabled ->
                            scope.launch { container.preferencesRepository.updateKeepScreenOn(enabled) }
                        }
                    )
                }
            )
            ListItem(
                headlineContent = { Text("Clear Cached EPUBs") },
                supportingContent = {
                    Text("${cacheStats.fileCount} cached EPUBs (${formatBytes(cacheStats.totalBytes)})")
                },
                leadingContent = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                modifier = Modifier.clickable {
                    scope.launch {
                        container.libraryRepository.clearEpubCache()
                        cacheStats = container.libraryRepository.getEpubCacheStats()
                        snackbarHostState.showSnackbar("Cleared local EPUB cache")
                    }
                }
            )
            HorizontalDivider()

            // 7. APP UPDATES
            SettingsSectionTitle("App Updates")
            ListItem(
                headlineContent = { Text("Check for Updates") },
                supportingContent = {
                    val status = if (updateState is UpdateUiState.Checking) {
                        "Checking GitHub Releases..."
                    } else {
                        "Current version: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
                    }
                    Text(status)
                },
                leadingContent = { Icon(Icons.Rounded.SystemUpdate, contentDescription = null) },
                modifier = Modifier.clickable(enabled = updateState !is UpdateUiState.Checking) {
                    updateCoordinator.checkForUpdates(
                        manual = true,
                        userToken = prefs.githubUpdateToken,
                        skippedVersion = prefs.skippedUpdateVersion
                    )
                }
            )
            ListItem(
                headlineContent = { Text("GitHub Update Token (Optional)") },
                supportingContent = {
                    val configured = prefs.githubUpdateToken.isNotBlank()
                    Text(
                        if (configured) {
                            "Configured (optional PAT for private repos or higher rate limits)"
                        } else {
                            "Not set (not required for public repositories)"
                        }
                    )
                },
                leadingContent = { Icon(Icons.Rounded.Key, contentDescription = null) },
                modifier = Modifier.clickable {
                    tokenDraft = prefs.githubUpdateToken
                    showTokenDialog = true
                }
            )
            HorizontalDivider()

            // 8. ACCOUNT
            SettingsSectionTitle("Account")
            ListItem(
                headlineContent = { Text("Disconnect Google Drive") },
                supportingContent = { Text("Revokes cached OAuth token for this app") },
                leadingContent = { Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null) },
                modifier = Modifier.clickable { showSignOutConfirm = true }
            )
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

    if (showTokenDialog) {
        var showTokenVisible by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showTokenDialog = false },
            title = { Text("GitHub Update Token") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Optional personal access token for private forks or higher GitHub API rate limits. Public releases work without a token.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = tokenDraft,
                        onValueChange = { tokenDraft = it },
                        label = { Text("GitHub PAT") },
                        singleLine = true,
                        visualTransformation = if (showTokenVisible) {
                            androidx.compose.ui.text.input.VisualTransformation.None
                        } else {
                            androidx.compose.ui.text.input.PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { showTokenVisible = !showTokenVisible }) {
                                Icon(
                                    imageVector = if (showTokenVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showTokenVisible) "Hide token" else "Show token"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showTokenDialog = false
                    scope.launch {
                        container.preferencesRepository.updateGithubToken(tokenDraft)
                        snackbarHostState.showSnackbar(
                            if (tokenDraft.isBlank()) "Cleared GitHub update token" else "Saved GitHub update token"
                        )
                    }
                }) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTokenDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            title = { Text("Disconnect Google Drive?") },
            text = { Text("You can reconnect at any time. Your local progress stays saved on this device.") },
            confirmButton = {
                TextButton(onClick = {
                    showSignOutConfirm = false
                    scope.launch {
                        container.preferencesRepository.updateDriveSignedOut(true)
                        container.authManager.signOut()
                        onSignedOut()
                    }
                }) {
                    Text("Disconnect", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun OpenAiTtsDialog(
    initialBaseUrl: String,
    initialApiKey: String,
    initialModel: String,
    initialVoices: String,
    onDismiss: () -> Unit,
    onSave: (baseUrl: String, apiKey: String, model: String, voices: String) -> Unit
) {
    var baseUrl by remember { mutableStateOf(initialBaseUrl) }
    var apiKey by remember { mutableStateOf(initialApiKey) }
    var model by remember { mutableStateOf(initialModel) }
    var voices by remember { mutableStateOf(initialVoices) }
    var keyVisible by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("OpenAI-compatible TTS") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    "Any server with POST /audio/speech works. Free option: run Kokoro-FastAPI on your PC and use http://<pc-ip>:8880/v1. Leave the URL empty to hide these voices.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("Base URL (…/v1)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API key (optional)") },
                    singleLine = true,
                    visualTransformation = if (keyVisible) {
                        androidx.compose.ui.text.input.VisualTransformation.None
                    } else {
                        androidx.compose.ui.text.input.PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { keyVisible = !keyVisible }) {
                            Icon(
                                imageVector = if (keyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (keyVisible) "Hide key" else "Show key"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("Model (default tts-1; Kokoro: kokoro)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = voices,
                    onValueChange = { voices = it },
                    label = { Text("Voices, comma separated (optional)") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(baseUrl, apiKey, model, voices) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp)
    )
}

private fun resolveLocalTreeDisplayName(context: Context, treeUri: Uri): String {
    val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull().orEmpty()
    if (docId.isNotBlank()) {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        val queried = runCatching {
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
        if (!queried.isNullOrBlank()) return queried
        val tail = docId.substringAfterLast(':').substringAfterLast('/')
        if (tail.isNotBlank()) return tail
    }
    return treeUri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')?.ifBlank { "Local Books" }
        ?: "Local Books"
}
