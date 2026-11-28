package com.audioread.app.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.audioread.app.AppContainer
import com.audioread.app.data.db.BookEntity
import com.audioread.app.data.db.BookMediaFileEntity
import com.audioread.app.data.drive.ScanProgress
import com.audioread.app.data.local.LocalMediaIds
import com.audioread.app.data.prefs.LibraryGroupBy
import com.audioread.app.data.prefs.LibraryLayoutMode
import com.audioread.app.data.prefs.LibrarySortBy
import com.audioread.app.data.prefs.LocalLibraryFolder
import com.audioread.app.data.prefs.MiniPlayerStyle
import com.audioread.app.data.prefs.ReadingMode
import com.audioread.app.data.prefs.UserPreferences
import com.audioread.app.data.repository.SyncState
import com.audioread.app.playback.PlaybackUiState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LibrarySourceFilter(val label: String) {
    ALL("All"),
    DRIVE("Drive"),
    LOCAL("Local")
}

data class LibraryUiState(
    val rootFolderName: String? = null,
    val totalBookCount: Int = 0,
    val books: List<BookEntity> = emptyList(),
    val currentBooks: List<BookEntity> = emptyList(),
    val fallbackAudioBook: BookEntity? = null,
    val sections: List<LibrarySection> = emptyList(),
    val searchQuery: String = "",
    val sourceFilter: LibrarySourceFilter = LibrarySourceFilter.ALL,
    val hasDriveBooks: Boolean = false,
    val hasLocalBooks: Boolean = false,
    val isSyncing: Boolean = false,
    val isBackgroundSyncing: Boolean = false,
    val scanProgress: ScanProgress? = null,
    val syncError: String? = null,
    val authRequired: Boolean = false,
    val preferences: UserPreferences = UserPreferences(),
    val playbackState: PlaybackUiState = PlaybackUiState(),
    val multiFileSummaries: Map<String, MultiFileAudioSummary> = emptyMap()
)

class LibraryViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    private val _sourceFilter = MutableStateFlow(LibrarySourceFilter.ALL)
    private val _selectedDetailBookId = MutableStateFlow<String?>(null)

    val uiState: StateFlow<LibraryUiState> = combine(
        container.preferencesRepository.preferences,
        container.libraryRepository.observeAllBooks(),
        container.playbackController.uiState,
        _searchQuery,
        container.syncCoordinator.state,
        container.authManager.authRequiredEvent,
        _sourceFilter,
        container.libraryRepository.observeMultiFileSummaries()
    ) { values ->
        val prefs = values[0] as UserPreferences
        @Suppress("UNCHECKED_CAST")
        val allBooks = values[1] as List<BookEntity>
        val playback = values[2] as PlaybackUiState
        val query = values[3] as String
        val syncState = values[4] as SyncState
        val authReq = values[5] as Boolean
        val sourceFilter = values[6] as LibrarySourceFilter
        @Suppress("UNCHECKED_CAST")
        val multiFileSummaries = values[7] as Map<String, MultiFileAudioSummary>

        val hasDriveBooks = allBooks.any { !LocalMediaIds.isLocalId(it.bookId) }
        val hasLocalBooks = allBooks.any { LocalMediaIds.isLocalId(it.bookId) }

        val sourceFiltered = when (sourceFilter) {
            LibrarySourceFilter.ALL -> allBooks
            LibrarySourceFilter.DRIVE -> allBooks.filter { !LocalMediaIds.isLocalId(it.bookId) }
            LibrarySourceFilter.LOCAL -> allBooks.filter { LocalMediaIds.isLocalId(it.bookId) }
        }

        val trimmedQuery = query.trim().lowercase()
        val queried = if (trimmedQuery.isEmpty()) {
            sourceFiltered
        } else {
            sourceFiltered.filter {
                it.title.lowercase().contains(trimmedQuery) ||
                    (it.author?.lowercase()?.contains(trimmedQuery) == true) ||
                    it.seriesPath.lowercase().contains(trimmedQuery)
            }
        }

        val currentBooks = if (trimmedQuery.isEmpty()) {
            sourceFiltered
                .filter {
                    it.lastOpenedEpochMs > 0L ||
                        computeBookProgressFraction(it, multiFileSummaries[it.bookId]) > 0f
                }
                .sortedByDescending { it.lastOpenedEpochMs }
                .take(8)
        } else {
            emptyList()
        }

        val fallbackAudioBook = allBooks
            .filter { !it.selectedAudioKey.isNullOrBlank() && (it.lastOpenedEpochMs > 0L || it.lastAudioPositionMs > 0L) }
            .maxByOrNull { it.lastOpenedEpochMs }

        val sections = buildLibrarySections(
            books = queried,
            groupBy = prefs.libraryGroupBy,
            sortBy = prefs.librarySortBy,
            thenBy = prefs.libraryThenSortBy,
            multiFileSummaries = multiFileSummaries
        )

        LibraryUiState(
            rootFolderName = prefs.rootFolderName,
            totalBookCount = allBooks.size,
            books = queried,
            currentBooks = currentBooks,
            fallbackAudioBook = fallbackAudioBook,
            sections = sections,
            searchQuery = query,
            sourceFilter = sourceFilter,
            hasDriveBooks = hasDriveBooks,
            hasLocalBooks = hasLocalBooks,
            isSyncing = syncState.isSyncing,
            isBackgroundSyncing = syncState.isBackgroundSyncing,
            scanProgress = syncState.scanProgress,
            syncError = syncState.errorMessage,
            authRequired = authReq,
            preferences = prefs,
            playbackState = playback,
            multiFileSummaries = multiFileSummaries
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = LibraryUiState()
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    val detailBook: StateFlow<BookEntity?> = _selectedDetailBookId.flatMapLatest { id ->
        if (id == null) flowOf(null) else container.libraryRepository.observeBook(id)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val detailMediaFiles: StateFlow<List<BookMediaFileEntity>> = _selectedDetailBookId.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else container.libraryRepository.observeMediaFiles(id)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    fun maybeAutoSync(rootFolderId: String?, localFolders: List<LocalLibraryFolder> = emptyList()) {
        container.syncCoordinator.maybeAutoSync(rootFolderId, localFolders)
    }

    fun syncLibrary(
        rootFolderId: String?,
        localFolders: List<LocalLibraryFolder> = emptyList(),
        silent: Boolean = false
    ) {
        container.syncCoordinator.requestSync(
            rootFolderId = rootFolderId,
            localFolders = localFolders,
            silent = silent,
            force = true
        )
    }

    fun setSourceFilter(filter: LibrarySourceFilter) {
        _sourceFilter.value = filter
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun clearSyncError() {
        container.syncCoordinator.clearError()
    }

    fun openBookDetails(bookId: String) {
        _selectedDetailBookId.value = bookId
    }

    fun closeBookDetails() {
        _selectedDetailBookId.value = null
    }

    suspend fun needsEditionPicker(bookId: String): Boolean {
        val files = container.libraryRepository.getMediaFiles(bookId)
        val epubCount = files.count { it.role == BookMediaFileEntity.ROLE_EPUB }
        val m4bCount = files.count { it.role == BookMediaFileEntity.ROLE_M4B }
        return epubCount > 1 || m4bCount > 1
    }

    fun selectEditions(bookId: String, epubFileId: String?, audioKey: String?) {
        viewModelScope.launch {
            container.libraryRepository.selectBookEditions(bookId, epubFileId, audioKey)
        }
    }

    fun updateLayoutMode(mode: LibraryLayoutMode) {
        viewModelScope.launch { container.preferencesRepository.updateLibraryLayoutMode(mode) }
    }

    fun updateGridColumns(columns: Int) {
        viewModelScope.launch { container.preferencesRepository.updateLibraryGridColumns(columns) }
    }

    fun updateGroupBy(groupBy: LibraryGroupBy) {
        viewModelScope.launch { container.preferencesRepository.updateLibraryGroupBy(groupBy) }
    }

    fun updateSortBy(sortBy: LibrarySortBy) {
        viewModelScope.launch { container.preferencesRepository.updateLibrarySortBy(sortBy) }
    }

    fun updateThenSortBy(sortBy: LibrarySortBy) {
        viewModelScope.launch { container.preferencesRepository.updateLibraryThenSortBy(sortBy) }
    }

    fun updateMiniPlayerStyle(style: MiniPlayerStyle) {
        viewModelScope.launch { container.preferencesRepository.updateMiniPlayerStyle(style) }
    }

    fun updateReadingMode(mode: ReadingMode) {
        viewModelScope.launch { container.preferencesRepository.updateReadingMode(mode) }
    }

    fun toggleMiniPlayerPlayPause(targetBookId: String) {
        val activeId = uiState.value.playbackState.activeBookId
        if (activeId == targetBookId) {
            container.playbackController.togglePlayPause()
        } else {
            viewModelScope.launch {
                container.playbackController.loadBookById(targetBookId, autoPlay = true)
            }
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LibraryViewModel(container) as T
        }
    }
}
