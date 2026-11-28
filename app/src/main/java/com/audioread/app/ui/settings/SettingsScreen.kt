package com.audioread.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.audioread.app.AppContainer
import com.audioread.app.BuildConfig
import com.audioread.app.data.repository.EpubCacheStats
import com.audioread.app.ui.common.formatBytes
import com.audioread.app.ui.update.AppUpdateCoordinator
import com.audioread.app.ui.update.UpdateUiState
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    updateCoordinator: AppUpdateCoordinator,
    onNavigateBack: () -> Unit,
    onChangeFolder: () -> Unit,
    onSignedOut: () -> Unit
) {
    val prefs by container.preferencesRepository.preferences.collectAsStateWithLifecycle(
        initialValue = com.audioread.app.data.prefs.UserPreferences()
    )
    val updateState by updateCoordinator.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var cacheStats by remember { mutableStateOf(EpubCacheStats(0, 0L)) }
    var showSignOutConfirm by remember { mutableStateOf(false) }
    var showTokenDialog by remember { mutableStateOf(false) }
    var tokenDraft by remember(prefs.githubUpdateToken) { mutableStateOf(prefs.githubUpdateToken) }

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
        ) {
            Text(
                text = "Google Drive Library",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            ListItem(
                headlineContent = { Text("Root Folder") },
                supportingContent = {
                    Text(prefs.rootFolderName ?: "Not selected")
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
                        runCatching {
                            val count = container.libraryRepository.syncLibrary(rootId)
                            snackbarHostState.showSnackbar("Synced $count books")
                        }.onFailure { e ->
                            snackbarHostState.showSnackbar(e.localizedMessage ?: "Sync failed")
                        }
                    }
                }
            )
            HorizontalDivider()

            Text(
                text = "Reader & Storage",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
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

            Text(
                text = "Playback Defaults",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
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
            }
            HorizontalDivider()

            Text(
                text = "App Updates",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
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
                    val configured = prefs.githubUpdateToken.isNotBlank() || BuildConfig.GITHUB_UPDATE_TOKEN.isNotBlank()
                    Text(
                        if (configured) {
                            "Configured (needed for private repositories)"
                        } else {
                            "Not set (required only if repository is private)"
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

            Text(
                text = "Account",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            ListItem(
                headlineContent = { Text("Disconnect Google Drive") },
                supportingContent = { Text("Revokes cached OAuth token for this app") },
                leadingContent = { Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null) },
                modifier = Modifier.clickable { showSignOutConfirm = true }
            )
        }
    }

    if (showTokenDialog) {
        AlertDialog(
            onDismissRequest = { showTokenDialog = false },
            title = { Text("GitHub Update Token") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Only required if your GitHub repo is private. Create a read-only fine-grained PAT with Contents: Read access for ${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = tokenDraft,
                        onValueChange = { tokenDraft = it },
                        label = { Text("GitHub PAT") },
                        singleLine = true,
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
