package com.audioread.app.data.repository

import com.audioread.app.data.drive.ScanProgress
import com.audioread.app.data.prefs.LocalLibraryFolder
import com.audioread.app.data.prefs.UserPreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class SyncState(
    val isSyncing: Boolean = false,
    val isBackgroundSyncing: Boolean = false,
    val scanProgress: ScanProgress? = null,
    val errorMessage: String? = null,
    val warnings: List<String> = emptyList(),
    val lastSyncedSignature: String? = null,
    val lastSyncedEpochMs: Long = 0L
)

/**
 * Serializes Drive + Local library scans on an application-scoped coroutine dispatcher
 * so foreground and background sync triggers never interleave or get cancelled mid-commit.
 */
class SyncCoordinator(
    private val appScope: CoroutineScope,
    private val libraryRepository: LibraryRepository,
    private val preferencesRepository: UserPreferencesRepository
) {
    private val syncMutex = Mutex()
    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state.asStateFlow()

    fun maybeAutoSync(
        rootFolderId: String?,
        localFolders: List<LocalLibraryFolder> = emptyList()
    ) {
        val signature = buildSignature(rootFolderId, localFolders)
        if (rootFolderId.isNullOrBlank() && localFolders.isEmpty()) return
        if (_state.value.lastSyncedSignature == signature) return

        appScope.launch {
            val cachedCount = libraryRepository.getCachedBookCount()
            syncInternal(
                rootFolderId = rootFolderId,
                localFolders = localFolders,
                silent = cachedCount > 0,
                skipIfSignatureMatches = true
            )
        }
    }

    fun requestSync(
        rootFolderId: String?,
        localFolders: List<LocalLibraryFolder> = emptyList(),
        silent: Boolean = false,
        force: Boolean = true
    ) {
        if (rootFolderId.isNullOrBlank() && localFolders.isEmpty()) return
        appScope.launch {
            syncInternal(
                rootFolderId = rootFolderId,
                localFolders = localFolders,
                silent = silent,
                skipIfSignatureMatches = !force
            )
        }
    }

    suspend fun syncAndAwait(
        rootFolderId: String?,
        localFolders: List<LocalLibraryFolder> = emptyList(),
        silent: Boolean = false
    ): LibrarySyncSummary {
        return syncInternal(
            rootFolderId = rootFolderId,
            localFolders = localFolders,
            silent = silent,
            skipIfSignatureMatches = false
        )
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null, warnings = emptyList()) }
    }

    private suspend fun syncInternal(
        rootFolderId: String?,
        localFolders: List<LocalLibraryFolder>,
        silent: Boolean,
        skipIfSignatureMatches: Boolean
    ): LibrarySyncSummary = syncMutex.withLock {
        val signature = buildSignature(rootFolderId, localFolders)
        if (skipIfSignatureMatches && _state.value.lastSyncedSignature == signature) {
            return LibrarySyncSummary()
        }
        if (rootFolderId.isNullOrBlank() && localFolders.isEmpty()) {
            libraryRepository.syncLocalLibraries(emptyList())
            _state.update { it.copy(lastSyncedSignature = signature) }
            return LibrarySyncSummary()
        }

        _state.update {
            if (silent) {
                it.copy(isBackgroundSyncing = true)
            } else {
                it.copy(
                    isSyncing = true,
                    errorMessage = null,
                    warnings = emptyList(),
                    scanProgress = ScanProgress(0, 0, "Scanning library folders...")
                )
            }
        }

        return try {
            val defaultSpeed = preferencesRepository.preferences.first().defaultPlaybackSpeed
            val summary = libraryRepository.syncAllSources(
                rootFolderId = rootFolderId,
                localFolders = localFolders,
                defaultPlaybackSpeed = defaultSpeed
            ) { progress ->
                if (!silent) {
                    _state.update { cur -> cur.copy(scanProgress = progress) }
                }
            }
            val warningBanner = if (!silent && summary.warnings.isNotEmpty()) {
                summary.warnings.joinToString(" • ")
            } else {
                null
            }
            _state.update {
                it.copy(
                    lastSyncedSignature = if (summary.warnings.isEmpty()) signature else it.lastSyncedSignature,
                    lastSyncedEpochMs = System.currentTimeMillis(),
                    warnings = summary.warnings,
                    errorMessage = warningBanner ?: it.errorMessage
                )
            }
            summary
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (!silent) {
                _state.update {
                    it.copy(errorMessage = e.localizedMessage ?: "Failed to sync library.")
                }
            }
            LibrarySyncSummary(warnings = listOfNotNull(e.localizedMessage))
        } finally {
            _state.update {
                if (silent) {
                    it.copy(isBackgroundSyncing = false)
                } else {
                    it.copy(isSyncing = false, scanProgress = null)
                }
            }
        }
    }

    private fun buildSignature(
        rootFolderId: String?,
        localFolders: List<LocalLibraryFolder>
    ): String = "${rootFolderId.orEmpty()}|${localFolders.joinToString(",") { it.treeUri }}"
}
