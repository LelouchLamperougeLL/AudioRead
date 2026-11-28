package com.audioread.app.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.audioread.app.AppContainer
import com.audioread.app.data.db.BookEntity
import com.audioread.app.data.db.BookMediaFileEntity
import com.audioread.app.data.drive.ScanProgress
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LibraryFilter(val label: String) {
    ALL("All"),
    IN_PROGRESS("In Progress"),
    SERIES("Series"),
    STANDALONE("Standalone")
}

data class SeriesGroup(
    val seriesName: String,
    val books: List<BookEntity>
)

data class LibraryUiState(
    val rootFolderName: String? = null,
    val books: List<BookEntity> = emptyList(),
    val mostRecentBook: BookEntity? = null,
    val seriesGroups: List<SeriesGroup> = emptyList(),
    val standaloneBooks: List<BookEntity> = emptyList(),
    val filter: LibraryFilter = LibraryFilter.ALL,
    val searchQuery: String = "",
    val isSyncing: Boolean = false,
    val scanProgress: ScanProgress? = null,
    val syncError: String? = null,
    val authRequired: Boolean = false
)

class LibraryViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val _filter = MutableStateFlow(LibraryFilter.ALL)
    private val _searchQuery = MutableStateFlow("")
    private val _isSyncing = MutableStateFlow(false)
    private val _scanProgress = MutableStateFlow<ScanProgress?>(null)
    private val _syncError = MutableStateFlow<String?>(null)
    private val _selectedDetailBookId = MutableStateFlow<String?>(null)

    private var hasAutoSynced = false

    val uiState: StateFlow<LibraryUiState> = combine(
        container.preferencesRepository.preferences,
        container.libraryRepository.observeAllBooks(),
        container.libraryRepository.observeMostRecentBook(),
        _filter,
        _searchQuery,
        _isSyncing,
        _scanProgress,
        _syncError,
        container.authManager.authRequiredEvent
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val prefs = values[0] as com.audioread.app.data.prefs.UserPreferences
        @Suppress("UNCHECKED_CAST")
        val allBooks = values[1] as List<BookEntity>
        val recent = values[2] as BookEntity?
        val filter = values[3] as LibraryFilter
        val query = values[4] as String
        val syncing = values[5] as Boolean
        val progress = values[6] as ScanProgress?
        val error = values[7] as String?
        val authReq = values[8] as Boolean

        val trimmedQuery = query.trim().lowercase()
        val queried = if (trimmedQuery.isEmpty()) {
            allBooks
        } else {
            allBooks.filter {
                it.title.lowercase().contains(trimmedQuery) ||
                    (it.author?.lowercase()?.contains(trimmedQuery) == true) ||
                    it.seriesPath.lowercase().contains(trimmedQuery)
            }
        }

        val filtered = when (filter) {
            LibraryFilter.ALL -> queried
            LibraryFilter.IN_PROGRESS -> queried.filter { it.lastOpenedEpochMs > 0L }
                .sortedByDescending { it.lastOpenedEpochMs }
            LibraryFilter.SERIES -> queried.filter { it.seriesPath.isNotEmpty() }
            LibraryFilter.STANDALONE -> queried.filter { it.seriesPath.isEmpty() }
        }

        val seriesBooks = filtered.filter { it.seriesPath.isNotEmpty() }
            .sortedWith(compareBy<BookEntity>({ it.seriesSortKey }, { it.bookSortKey }, { it.title }))
        val grouped = seriesBooks
            .groupBy { it.seriesPath.substringBefore(" / ") }
            .map { (name, list) -> SeriesGroup(name, list) }

        val standalone = filtered.filter { it.seriesPath.isEmpty() }
            .sortedWith(compareBy<BookEntity>({ it.bookSortKey }, { it.title }))

        LibraryUiState(
            rootFolderName = prefs.rootFolderName,
            books = filtered,
            mostRecentBook = recent,
            seriesGroups = grouped,
            standaloneBooks = standalone,
            filter = filter,
            searchQuery = query,
            isSyncing = syncing,
            scanProgress = progress,
            syncError = error,
            authRequired = authReq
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

    fun maybeAutoSync(rootFolderId: String?) {
        if (hasAutoSynced || rootFolderId.isNullOrBlank()) return
        hasAutoSynced = true
        viewModelScope.launch {
            if (uiState.value.books.isEmpty()) {
                syncLibrary(rootFolderId)
            }
        }
    }

    fun syncLibrary(rootFolderId: String) {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            _syncError.value = null
            _scanProgress.value = ScanProgress(0, 0, "Connecting to Google Drive...")
            try {
                container.libraryRepository.syncLibrary(rootFolderId) { progress ->
                    _scanProgress.value = progress
                }
            } catch (e: Exception) {
                _syncError.value = e.localizedMessage ?: "Failed to sync Google Drive library."
            } finally {
                _isSyncing.value = false
                _scanProgress.value = null
            }
        }
    }

    fun setFilter(filter: LibraryFilter) {
        _filter.value = filter
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun clearSyncError() {
        _syncError.value = null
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

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LibraryViewModel(container) as T
        }
    }
}
