package com.audioread.app.ui.update

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.audioread.app.BuildConfig
import com.audioread.app.data.prefs.UserPreferencesRepository
import com.audioread.app.ui.common.formatBytes
import com.audioread.app.update.AppUpdateManager
import com.audioread.app.update.AvailableUpdate
import com.audioread.app.update.InstallIntentResult
import com.audioread.app.update.UpdateCheckResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class Available(val update: AvailableUpdate) : UpdateUiState
    data class Downloading(
        val update: AvailableUpdate,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateUiState
    data class ReadyToInstall(val update: AvailableUpdate, val apkFile: File) : UpdateUiState
    data class AwaitingInstallPermission(val update: AvailableUpdate, val apkFile: File) : UpdateUiState
    data class UpToDate(val versionName: String) : UpdateUiState
    data object PrivateRepoHint : UpdateUiState
    data class Error(val update: AvailableUpdate?, val message: String) : UpdateUiState
}

@Stable
class AppUpdateCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val updateManager: AppUpdateManager,
    private val prefsRepo: UserPreferencesRepository,
    private val permissionLauncher: ActivityResultLauncher<Intent>
) {
    private val _uiState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()

    private var downloadJob: Job? = null
    private var lastProgressEmitMs = 0L

    fun checkForUpdates(
        manual: Boolean,
        userToken: String,
        skippedVersion: String
    ) {
        if (_uiState.value is UpdateUiState.Checking || _uiState.value is UpdateUiState.Downloading) {
            return
        }
        scope.launch {
            if (manual) {
                _uiState.value = UpdateUiState.Checking
            }
            val token = updateManager.effectiveToken(userToken)
            when (val result = updateManager.checkForUpdate(token = token)) {
                is UpdateCheckResult.UpdateAvailable -> {
                    if (!manual && result.update.versionName == skippedVersion) {
                        _uiState.value = UpdateUiState.Idle
                    } else {
                        _uiState.value = UpdateUiState.Available(result.update)
                    }
                }
                is UpdateCheckResult.UpToDate -> {
                    _uiState.value = if (manual) {
                        UpdateUiState.UpToDate(result.currentVersion)
                    } else {
                        UpdateUiState.Idle
                    }
                }
                UpdateCheckResult.PrivateRepoAuthNeeded -> {
                    _uiState.value = if (manual) {
                        UpdateUiState.PrivateRepoHint
                    } else {
                        UpdateUiState.Idle
                    }
                }
                is UpdateCheckResult.Error -> {
                    _uiState.value = if (manual) {
                        UpdateUiState.Error(null, result.message)
                    } else {
                        UpdateUiState.Idle
                    }
                }
            }
        }
    }

    fun startDownload(update: AvailableUpdate, userToken: String) {
        downloadJob?.cancel()
        downloadJob = scope.launch {
            _uiState.value = UpdateUiState.Downloading(update, 0L, update.apkSizeBytes)
            lastProgressEmitMs = 0L
            try {
                val token = updateManager.effectiveToken(userToken)
                val apkFile = updateManager.downloadApk(update, token) { read, total ->
                    val now = System.currentTimeMillis()
                    if (now - lastProgressEmitMs >= 100L || (total > 0L && read >= total)) {
                        lastProgressEmitMs = now
                        _uiState.value = UpdateUiState.Downloading(update, read, total)
                    }
                }
                triggerInstall(update, apkFile, launchPermissionPrompt = true)
            } catch (e: Exception) {
                _uiState.value = UpdateUiState.Error(
                    update = update,
                    message = e.localizedMessage ?: "Failed to download update APK."
                )
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _uiState.value = UpdateUiState.Idle
    }

    fun triggerInstall(
        update: AvailableUpdate,
        apkFile: File,
        launchPermissionPrompt: Boolean = true
    ) {
        when (val res = updateManager.createInstallIntent(context, apkFile)) {
            is InstallIntentResult.ReadyToInstall -> {
                _uiState.value = UpdateUiState.ReadyToInstall(update, apkFile)
                context.startActivity(res.intent)
            }
            is InstallIntentResult.NeedsUnknownSourcesPermission -> {
                _uiState.value = UpdateUiState.AwaitingInstallPermission(update, apkFile)
                if (launchPermissionPrompt) {
                    permissionLauncher.launch(res.settingsIntent)
                }
            }
        }
    }

    fun onPermissionSettingsReturned() {
        val current = _uiState.value
        if (current is UpdateUiState.AwaitingInstallPermission) {
            when (val res = updateManager.createInstallIntent(context, current.apkFile)) {
                is InstallIntentResult.ReadyToInstall -> {
                    _uiState.value = UpdateUiState.ReadyToInstall(current.update, current.apkFile)
                    context.startActivity(res.intent)
                }
                is InstallIntentResult.NeedsUnknownSourcesPermission -> Unit
            }
        }
    }

    fun skipVersion(versionName: String) {
        scope.launch {
            prefsRepo.setSkippedUpdateVersion(versionName)
            _uiState.value = UpdateUiState.Idle
        }
    }

    fun dismiss() {
        _uiState.value = UpdateUiState.Idle
    }
}

@Composable
fun rememberAppUpdateCoordinator(
    updateManager: AppUpdateManager,
    prefsRepo: UserPreferencesRepository
): AppUpdateCoordinator {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var coordinatorRef: AppUpdateCoordinator? = null
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        coordinatorRef?.onPermissionSettingsReturned()
    }

    return remember(context, updateManager, prefsRepo, permissionLauncher) {
        AppUpdateCoordinator(
            context = context,
            scope = scope,
            updateManager = updateManager,
            prefsRepo = prefsRepo,
            permissionLauncher = permissionLauncher
        )
    }.also { coordinatorRef = it }
}

@Composable
fun AppUpdateDialogHost(
    coordinator: AppUpdateCoordinator,
    userToken: String
) {
    val state by coordinator.uiState.collectAsStateWithLifecycle()

    when (val s = state) {
        UpdateUiState.Idle,
        UpdateUiState.Checking,
        is UpdateUiState.UpToDate -> Unit

        is UpdateUiState.Available -> {
            AlertDialog(
                onDismissRequest = { coordinator.dismiss() },
                title = { Text("Update Available") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "AudioRead v${s.update.versionName} (current: v${BuildConfig.VERSION_NAME})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (s.update.apkSizeBytes > 0L) {
                            Text(
                                text = "Download size: ${formatBytes(s.update.apkSizeBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (s.update.releaseNotes.isNotBlank()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 180.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                Text(
                                    text = s.update.releaseNotes,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { coordinator.startDownload(s.update, userToken) }) {
                        Text("Update Now")
                    }
                },
                dismissButton = {
                    Column {
                        TextButton(onClick = { coordinator.dismiss() }) {
                            Text("Later")
                        }
                        TextButton(onClick = { coordinator.skipVersion(s.update.versionName) }) {
                            Text("Skip v${s.update.versionName}")
                        }
                    }
                }
            )
        }

        is UpdateUiState.Downloading -> {
            val total = s.totalBytes.coerceAtLeast(1L)
            val progress = (s.downloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            AlertDialog(
                onDismissRequest = {},
                title = { Text("Downloading Update v${s.update.versionName}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (s.totalBytes > 0L) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "${formatBytes(s.downloadedBytes)} / ${formatBytes(s.totalBytes)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = "Downloaded ${formatBytes(s.downloadedBytes)}...",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { coordinator.cancelDownload() }) {
                        Text("Cancel")
                    }
                }
            )
        }

        is UpdateUiState.ReadyToInstall -> {
            AlertDialog(
                onDismissRequest = { coordinator.dismiss() },
                title = { Text("Ready to Install v${s.update.versionName}") },
                text = {
                    Text("Tap Install APK if the Android package installer did not open automatically.")
                },
                confirmButton = {
                    Button(onClick = { coordinator.triggerInstall(s.update, s.apkFile) }) {
                        Text("Install APK")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { coordinator.dismiss() }) {
                        Text("Close")
                    }
                }
            )
        }

        is UpdateUiState.AwaitingInstallPermission -> {
            AlertDialog(
                onDismissRequest = { coordinator.dismiss() },
                title = { Text("Permission Needed") },
                text = {
                    Text(
                        "Enable \"Allow from this source\" for AudioRead in Android Settings so it can install downloaded updates."
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        coordinator.triggerInstall(s.update, s.apkFile, launchPermissionPrompt = true)
                    }) {
                        Text("Open Settings")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { coordinator.dismiss() }) {
                        Text("Cancel")
                    }
                }
            )
        }

        UpdateUiState.PrivateRepoHint -> {
            AlertDialog(
                onDismissRequest = { coordinator.dismiss() },
                title = { Text("Cannot Access GitHub Releases") },
                text = {
                    Text(
                        "No public release was found for ${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}. " +
                            "If your repository is private, add a read-only GitHub token in Settings -> App Updates " +
                            "(or set UPDATE_TOKEN in GitHub Actions secrets)."
                    )
                },
                confirmButton = {
                    TextButton(onClick = { coordinator.dismiss() }) {
                        Text("OK")
                    }
                }
            )
        }

        is UpdateUiState.Error -> {
            AlertDialog(
                onDismissRequest = { coordinator.dismiss() },
                title = { Text("Update Failed") },
                text = {
                    Column {
                        Text(s.message, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(4.dp))
                    }
                },
                confirmButton = {
                    if (s.update != null) {
                        Button(onClick = { coordinator.startDownload(s.update, userToken) }) {
                            Text("Retry")
                        }
                    } else {
                        TextButton(onClick = { coordinator.dismiss() }) {
                            Text("OK")
                        }
                    }
                },
                dismissButton = if (s.update != null) {
                    {
                        OutlinedButton(onClick = { coordinator.dismiss() }) {
                            Text("Close")
                        }
                    }
                } else null
            )
        }
    }
}
