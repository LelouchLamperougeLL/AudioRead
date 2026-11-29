package com.audioread.app.ui.reader

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.audioread.app.AppContainer
import com.audioread.app.data.db.AudioChapterEntity
import com.audioread.app.data.db.BookEntity
import com.audioread.app.data.db.BookMediaFileEntity
import com.audioread.app.data.db.ChapterLinkEntity
import com.audioread.app.data.db.HighlightEntity
import com.audioread.app.data.parser.EpubTocItem
import com.audioread.app.data.prefs.ReaderFlowMode
import com.audioread.app.data.prefs.ReaderFontFamily
import com.audioread.app.data.prefs.ReaderPageAnimation
import com.audioread.app.data.prefs.ReaderTextAlign
import com.audioread.app.data.prefs.ReaderTheme
import com.audioread.app.data.prefs.ReadingMode
import com.audioread.app.data.prefs.UserPreferences
import com.audioread.app.playback.PlaybackUiState
import com.audioread.app.playback.SeekHistoryEntry
import com.audioread.app.playback.VoiceEqPreset
import com.audioread.app.reader.EpubBookMetadata
import com.audioread.app.reader.FoliateController
import com.audioread.app.reader.FootnotePayload
import com.audioread.app.reader.RelocatePayload
import com.audioread.app.ui.library.MultiFileAudioSummary
import com.audioread.app.ui.library.MultiFileTrackInfo
import com.audioread.app.ui.library.resolveMultiFileSeekTarget
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ReaderUiState(
    val book: BookEntity? = null,
    val mediaFiles: List<BookMediaFileEntity> = emptyList(),
    val epubAssetUrl: String? = null,
    val initialCfi: String? = null,
    val reloadNonce: Int = 0,
    val webViewInstanceKey: Int = 0,
    val isDownloadingEpub: Boolean = false,
    val downloadProgress: Float = 0f,
    val downloadLabel: String = "",
    val isBookReady: Boolean = false,
    val epubToc: List<EpubTocItem> = emptyList(),
    val audioChapters: List<AudioChapterEntity> = emptyList(),
    val chapterLinks: List<ChapterLinkEntity> = emptyList(),
    val currentEpubHref: String = "",
    val currentSectionHref: String = "",
    val currentEpubChapterLabel: String = "",
    val currentEpubFraction: Float = 0f,
    val currentPageCurrent: Int = 0,
    val currentPageTotal: Int = 0,
    val bookMetadata: EpubBookMetadata? = null,
    val isAutoScrolling: Boolean = false,
    val activeFootnote: FootnotePayload? = null,
    val highlights: List<HighlightEntity> = emptyList(),
    val allBookHighlights: List<HighlightEntity> = emptyList(),
    val activeSelection: ReaderSelection? = null,
    val editingHighlight: HighlightEntity? = null,
    val creatingNoteForSelection: ReaderSelection? = null,
    val playbackState: PlaybackUiState = PlaybackUiState(),
    val preferences: UserPreferences = UserPreferences(),
    val errorMessage: String? = null
) {
    val hasMultipleEditions: Boolean
        get() = mediaFiles.count { it.role == BookMediaFileEntity.ROLE_EPUB } > 1 ||
            mediaFiles.count { it.role == BookMediaFileEntity.ROLE_M4B } > 1
}

class ReaderViewModel(
    private val bookId: String,
    private val container: AppContainer
) : ViewModel() {

    private val _epubAssetUrl = MutableStateFlow<String?>(null)
    private val _initialCfi = MutableStateFlow<String?>(null)
    private val _reloadNonce = MutableStateFlow(0)
    private val _webViewInstanceKey = MutableStateFlow(0)
    private val _isDownloading = MutableStateFlow(false)
    private val _downloadProgress = MutableStateFlow(0f)
    private val _downloadLabel = MutableStateFlow("")
    private val _isBookReady = MutableStateFlow(false)
    private val _epubToc = MutableStateFlow<List<EpubTocItem>>(emptyList())
    private val _currentLocation = MutableStateFlow(RelocatePayload())
    private val _bookMetadata = MutableStateFlow<EpubBookMetadata?>(null)
    private val _isAutoScrolling = MutableStateFlow(false)
    private val _activeFootnote = MutableStateFlow<FootnotePayload?>(null)
    private val _activeSelection = MutableStateFlow<ReaderSelection?>(null)
    private val _editingHighlight = MutableStateFlow<HighlightEntity?>(null)
    private val _creatingNoteForSelection = MutableStateFlow<ReaderSelection?>(null)
    private val _errorMessage = MutableStateFlow<String?>(null)

    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    private var saveProgressJob: Job? = null
    private var preparedEpubId: String? = null
    private var preparedAudioKey: String? = null

    private val bookFlow = container.libraryRepository.observeBook(bookId)
    private val mediaFilesFlow = container.libraryRepository.observeMediaFiles(bookId)
    private val allHighlightsFlow = container.libraryRepository.observeHighlightsForBook(bookId)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val editionHighlightsFlow = bookFlow.flatMapLatest { book ->
        val epubId = book?.selectedEpubFileId
        if (epubId.isNullOrBlank()) {
            container.libraryRepository.observeHighlightsForBook(bookId)
        } else {
            container.libraryRepository.observeHighlightsForEdition(bookId, epubId)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val audioChaptersFlow = bookFlow.flatMapLatest { book ->
        val audioKey = book?.selectedAudioKey
        if (audioKey.isNullOrBlank()) flowOf(emptyList())
        else container.libraryRepository.observeAudioChapters(bookId, audioKey)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val chapterLinksFlow = bookFlow.flatMapLatest { book ->
        val audioKey = book?.selectedAudioKey
        if (audioKey.isNullOrBlank()) flowOf(emptyList())
        else container.libraryRepository.observeChapterLinks(bookId, audioKey)
    }

    val uiState: StateFlow<ReaderUiState> = combine(
        bookFlow,
        mediaFilesFlow,
        _epubAssetUrl,
        _initialCfi,
        _isDownloading,
        _downloadProgress,
        _downloadLabel,
        _isBookReady,
        _epubToc,
        audioChaptersFlow,
        chapterLinksFlow,
        _currentLocation,
        container.playbackController.uiState,
        container.preferencesRepository.preferences,
        _errorMessage,
        _bookMetadata,
        _isAutoScrolling,
        _activeFootnote,
        _reloadNonce,
        _webViewInstanceKey,
        editionHighlightsFlow,
        allHighlightsFlow,
        _activeSelection,
        _editingHighlight,
        _creatingNoteForSelection
    ) { values ->
        val book = values[0] as BookEntity?
        @Suppress("UNCHECKED_CAST")
        val files = values[1] as List<BookMediaFileEntity>
        val assetUrl = values[2] as String?
        val initCfi = values[3] as String?
        val downloading = values[4] as Boolean
        val dlProg = values[5] as Float
        val dlLabel = values[6] as String
        val ready = values[7] as Boolean
        @Suppress("UNCHECKED_CAST")
        val toc = values[8] as List<EpubTocItem>
        @Suppress("UNCHECKED_CAST")
        val chapters = values[9] as List<AudioChapterEntity>
        @Suppress("UNCHECKED_CAST")
        val links = values[10] as List<ChapterLinkEntity>
        val loc = values[11] as RelocatePayload
        val playback = values[12] as PlaybackUiState
        val prefs = values[13] as UserPreferences
        val err = values[14] as String?
        val meta = values[15] as EpubBookMetadata?
        val autoScrolling = values[16] as Boolean
        val footnote = values[17] as FootnotePayload?
        val reloadNonce = values[18] as Int
        val webViewInstanceKey = values[19] as Int
        @Suppress("UNCHECKED_CAST")
        val editionHighlights = values[20] as List<HighlightEntity>
        @Suppress("UNCHECKED_CAST")
        val allBookHighlights = values[21] as List<HighlightEntity>
        val activeSelection = values[22] as ReaderSelection?
        val editingHighlight = values[23] as HighlightEntity?
        val creatingNoteForSelection = values[24] as ReaderSelection?

        ReaderUiState(
            book = book,
            mediaFiles = files,
            epubAssetUrl = assetUrl,
            initialCfi = initCfi,
            reloadNonce = reloadNonce,
            webViewInstanceKey = webViewInstanceKey,
            isDownloadingEpub = downloading,
            downloadProgress = dlProg,
            downloadLabel = dlLabel,
            isBookReady = ready,
            epubToc = toc,
            audioChapters = chapters,
            chapterLinks = links,
            currentEpubHref = loc.tocHref,
            currentSectionHref = loc.sectionHref,
            currentEpubChapterLabel = loc.tocLabel.ifBlank { book?.lastEpubChapterLabel.orEmpty() },
            currentEpubFraction = if (loc.cfi.isNotBlank()) loc.fraction else (book?.lastEpubFraction ?: 0f),
            currentPageCurrent = loc.pageCurrent,
            currentPageTotal = loc.pageTotal,
            bookMetadata = meta,
            isAutoScrolling = autoScrolling,
            activeFootnote = footnote,
            highlights = editionHighlights,
            allBookHighlights = allBookHighlights,
            activeSelection = activeSelection,
            editingHighlight = editingHighlight,
            creatingNoteForSelection = creatingNoteForSelection,
            playbackState = playback,
            preferences = prefs,
            errorMessage = err
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ReaderUiState()
    )

    /** Book narration sentence sync + text-to-speech for this reader. */
    val readAloud = ReaderReadAloud(bookId, container, viewModelScope, uiState)

    init {
        viewModelScope.launch {
            bookFlow.collect { book ->
                if (book != null) {
                    prepareBookResources(book)
                }
            }
        }
    }

    private fun prepareBookResources(book: BookEntity) {
        val epubId = book.selectedEpubFileId
        if (!epubId.isNullOrBlank() && epubId != preparedEpubId) {
            preparedEpubId = epubId
            viewModelScope.launch {
                loadEpub(book, epubId)
            }
        }

        val audioKey = book.selectedAudioKey
        if (!audioKey.isNullOrBlank() && audioKey != preparedAudioKey) {
            preparedAudioKey = audioKey
            viewModelScope.launch {
                prepareAudio(book)
            }
        }
    }

    private suspend fun loadEpub(book: BookEntity, epubId: String) {
        _isBookReady.value = false
        _activeSelection.value = null
        _creatingNoteForSelection.value = null
        _editingHighlight.value = null
        _errorMessage.value = null
        _isDownloading.value = true
        _downloadProgress.value = 0f
        _downloadLabel.value = "Preparing EPUB..."
        try {
            container.libraryRepository.ensureEpubCached(book.bookId, epubId) { read, total ->
                if (total > 0L) {
                    _downloadProgress.value = (read.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    val mbRead = read / (1024f * 1024f)
                    val mbTotal = total / (1024f * 1024f)
                    _downloadLabel.value = "Downloading EPUB (%.1f / %.1f MB)".format(mbRead, mbTotal)
                } else {
                    _downloadLabel.value = "Downloading EPUB..."
                }
            }
            _initialCfi.value = book.lastEpubCfi
            _epubAssetUrl.value = container.libraryRepository.epubAssetRelativeUrl(epubId)
            recomputeLinksIfReady()
        } catch (e: Exception) {
            preparedEpubId = null
            _errorMessage.value = e.localizedMessage ?: "Failed to download EPUB from Google Drive."
        } finally {
            _isDownloading.value = false
        }
    }

    private suspend fun prepareAudio(book: BookEntity) {
        try {
            val files = container.libraryRepository.getMediaFiles(book.bookId)
            val chapters = container.libraryRepository.ensureAudioChaptersLoaded(book)
            container.playbackController.loadBookAudio(book, files, chapters)
            recomputeLinksIfReady()
        } catch (e: Exception) {
            _snackbarMessages.tryEmit("Audio init notice: ${e.localizedMessage ?: "error"}")
        }
    }

    fun retryLoad() {
        val book = uiState.value.book ?: return
        val wasMainFrameError = _errorMessage.value?.startsWith("Reader WebView load error:") == true
        _errorMessage.value = null
        _isBookReady.value = false
        _activeSelection.value = null
        _creatingNoteForSelection.value = null
        _reloadNonce.value += 1
        if (wasMainFrameError) {
            _webViewInstanceKey.value += 1
        }
        preparedAudioKey = null
        if (_epubAssetUrl.value.isNullOrBlank()) {
            preparedEpubId = null
        }
        prepareBookResources(book)
    }

    fun onWebViewDetached() {
        _isBookReady.value = false
        _isAutoScrolling.value = false
        _activeSelection.value = null
    }

    fun onBookReady() {
        _isBookReady.value = true
        readAloud.onBookReady()
    }

    fun onTocLoaded(toc: List<EpubTocItem>) {
        _epubToc.value = toc
        viewModelScope.launch {
            recomputeLinksIfReady()
        }
    }

    private suspend fun recomputeLinksIfReady() {
        val book = uiState.value.book ?: return
        val audioKey = book.selectedAudioKey ?: return
        val toc = _epubToc.value
        if (toc.isEmpty()) return
        container.libraryRepository.computeAndSaveChapterLinks(book.bookId, audioKey, toc)
    }

    fun onRelocate(payload: RelocatePayload) {
        _currentLocation.value = payload
        if (payload.cfi.isNotBlank()) {
            _initialCfi.value = payload.cfi
        } else {
            return
        }
        saveProgressJob?.cancel()
        saveProgressJob = viewModelScope.launch {
            delay(750L)
            container.libraryRepository.updateReadingProgress(
                bookId = bookId,
                cfi = payload.cfi,
                fraction = payload.fraction,
                chapterLabel = payload.tocLabel.takeIf { it.isNotBlank() }
            )
        }
    }

    fun onLoadError(message: String) {
        if (isBenignWebViewError(message)) return
        _isBookReady.value = false
        _errorMessage.value = message
    }

    fun onWebViewError(message: String) {
        if (isBenignWebViewError(message)) return
        if (!_isBookReady.value) {
            _errorMessage.value = message
        } else {
            Log.w("ReaderViewModel", "Non-fatal reader runtime error: $message")
            _snackbarMessages.tryEmit("Reader notice: ${message.take(120)}")
        }
    }

    fun onRenderProcessCrashed() {
        _isBookReady.value = false
        _isAutoScrolling.value = false
        _activeSelection.value = null
        _errorMessage.value = null
        _webViewInstanceKey.value += 1
        _reloadNonce.value += 1
        _snackbarMessages.tryEmit("Reader recovered — restoring your page")
    }

    fun onBookMetadata(metadata: EpubBookMetadata) {
        _bookMetadata.value = metadata
    }

    fun onAutoScrollStopped() {
        _isAutoScrolling.value = false
    }

    fun onFootnoteClicked(footnote: FootnotePayload) {
        _activeFootnote.value = footnote
    }

    fun dismissFootnote() {
        _activeFootnote.value = null
    }

    fun onTextSelected(selection: ReaderSelection) {
        if (selection.cfi.isBlank() || selection.text.isBlank()) {
            _activeSelection.value = null
            return
        }
        _activeFootnote.value = null
        _activeSelection.value = selection
    }

    fun onSelectionCleared() {
        _activeSelection.value = null
    }

    fun clearSelection(foliateController: FoliateController) {
        _activeSelection.value = null
        foliateController.clearSelection(false)
    }

    fun onAnnotationTapped(cfi: String) {
        val state = uiState.value
        val existing = state.highlights.firstOrNull { it.cfi == cfi }
            ?: state.allBookHighlights.firstOrNull { it.cfi == cfi }
            ?: return
        _activeSelection.value = null
        _creatingNoteForSelection.value = null
        _editingHighlight.value = existing
    }

    fun updateHighlightStylePref(style: HighlightStyle) {
        viewModelScope.launch {
            container.preferencesRepository.updateLastHighlightStyle(style.id)
        }
    }

    fun quickHighlightSelection(
        color: HighlightColor,
        style: HighlightStyle,
        foliateController: FoliateController
    ) {
        val sel = _activeSelection.value ?: return
        val state = uiState.value
        val existingNote = state.highlights.firstOrNull { it.cfi == sel.cfi }?.note
            ?: state.allBookHighlights.firstOrNull { it.cfi == sel.cfi }?.note
        _activeSelection.value = null
        foliateController.clearSelection(false)
        foliateController.addHighlight(sel.cfi, style.id, color.id)

        viewModelScope.launch {
            container.preferencesRepository.updateLastHighlightColor(color.id)
            container.preferencesRepository.updateLastHighlightStyle(style.id)
            container.libraryRepository.saveHighlight(
                bookId = bookId,
                epubFileId = state.book?.selectedEpubFileId,
                cfi = sel.cfi,
                text = sel.text,
                note = existingNote,
                style = style.id,
                color = color.id,
                chapterLabel = state.currentEpubChapterLabel.takeIf { it.isNotBlank() },
                progressFraction = state.currentEpubFraction.takeIf { it > 0f }
            )
        }
    }

    fun openNoteEditorForSelection(
        color: HighlightColor,
        style: HighlightStyle,
        foliateController: FoliateController
    ) {
        val sel = _activeSelection.value ?: return
        _activeSelection.value = null
        foliateController.clearSelection(false)
        val existing = uiState.value.highlights.firstOrNull { it.cfi == sel.cfi }
            ?: uiState.value.allBookHighlights.firstOrNull { it.cfi == sel.cfi }
        if (existing != null) {
            _editingHighlight.value = existing
            _creatingNoteForSelection.value = null
        } else {
            viewModelScope.launch {
                container.preferencesRepository.updateLastHighlightColor(color.id)
                container.preferencesRepository.updateLastHighlightStyle(style.id)
            }
            _editingHighlight.value = null
            _creatingNoteForSelection.value = sel
        }
    }

    fun openHighlightEditor(highlight: HighlightEntity) {
        _activeSelection.value = null
        _creatingNoteForSelection.value = null
        _editingHighlight.value = highlight
    }

    fun dismissHighlightEditor() {
        _editingHighlight.value = null
        _creatingNoteForSelection.value = null
    }

    fun saveNewHighlightWithNote(
        color: HighlightColor,
        style: HighlightStyle,
        note: String,
        foliateController: FoliateController
    ) {
        val sel = _creatingNoteForSelection.value ?: return
        val state = uiState.value
        _creatingNoteForSelection.value = null
        foliateController.addHighlight(sel.cfi, style.id, color.id)
        viewModelScope.launch {
            container.preferencesRepository.updateLastHighlightColor(color.id)
            container.preferencesRepository.updateLastHighlightStyle(style.id)
            container.libraryRepository.saveHighlight(
                bookId = bookId,
                epubFileId = state.book?.selectedEpubFileId,
                cfi = sel.cfi,
                text = sel.text,
                note = note,
                style = style.id,
                color = color.id,
                chapterLabel = state.currentEpubChapterLabel.takeIf { it.isNotBlank() },
                progressFraction = state.currentEpubFraction.takeIf { it > 0f }
            )
            _snackbarMessages.tryEmit("Highlight saved")
        }
    }

    fun updateExistingHighlight(
        highlight: HighlightEntity,
        color: HighlightColor,
        style: HighlightStyle,
        note: String,
        foliateController: FoliateController
    ) {
        _editingHighlight.value = null
        foliateController.addHighlight(highlight.cfi, style.id, color.id)
        viewModelScope.launch {
            container.preferencesRepository.updateLastHighlightColor(color.id)
            container.preferencesRepository.updateLastHighlightStyle(style.id)
            container.libraryRepository.updateHighlight(
                highlight.copy(
                    color = color.id,
                    style = style.id,
                    note = note
                )
            )
            _snackbarMessages.tryEmit("Highlight updated")
        }
    }

    fun deleteHighlight(highlight: HighlightEntity, foliateController: FoliateController) {
        if (_editingHighlight.value?.id == highlight.id) {
            _editingHighlight.value = null
        }
        foliateController.removeHighlight(highlight.cfi)
        viewModelScope.launch {
            container.libraryRepository.deleteHighlight(highlight.id)
            _snackbarMessages.tryEmit("Highlight deleted")
        }
    }

    fun jumpAudioToSelection(foliateController: FoliateController) {
        if (readAloud.state.value.narrationReady) {
            viewModelScope.launch {
                val synced = readAloud.syncNarrationToPage(useSelection = true, autoPlay = true)
                clearSelection(foliateController)
                if (synced) {
                    _snackbarMessages.tryEmit("Narrating from the selected sentence")
                } else {
                    jumpAudioToSelectionByChapter()
                }
            }
            return
        }
        clearSelection(foliateController)
        jumpAudioToSelectionByChapter()
    }

    private fun jumpAudioToSelectionByChapter() {
        val state = uiState.value
        val target = interpolateAudioTargetForSelection(
            currentEpubFraction = state.currentEpubFraction,
            toc = state.epubToc,
            currentHref = state.currentEpubHref,
            links = state.chapterLinks,
            audioChapters = state.audioChapters,
            totalAudioDurationMs = state.playbackState.durationMs.takeIf { it > 0L }
                ?: (state.book?.audioDurationMs ?: 0L)
        )
        if (target != null) {
            container.playbackController.seekTo(
                trackIndex = target.first,
                positionMs = target.second,
                autoPlay = true
            )
            _snackbarMessages.tryEmit("Playing audio near selected passage")
        } else {
            _snackbarMessages.tryEmit("No paired audio available for this book")
        }
    }

    fun jumpToHighlight(highlight: HighlightEntity, foliateController: FoliateController) {
        foliateController.goTo(highlight.cfi)
    }

    fun syncAudioToCurrentText() {
        val state = uiState.value
        val links = state.chapterLinks
        if (state.audioChapters.isEmpty()) {
            _snackbarMessages.tryEmit("No audiobook chapters loaded for this book.")
            return
        }

        val currentHref = state.currentEpubHref
        var matchedLink = links.firstOrNull { it.epubChapterHref == currentHref }

        if (matchedLink == null && currentHref.isNotBlank()) {
            val tocIdx = state.epubToc.indexOfFirst { it.href == currentHref }
            if (tocIdx >= 0) {
                val linkByHref = links.associateBy { it.epubChapterHref }
                for (i in tocIdx downTo 0) {
                    val candidate = linkByHref[state.epubToc[i].href]
                    if (candidate != null) {
                        matchedLink = candidate
                        break
                    }
                }
            }
        }

        if (matchedLink != null) {
            container.playbackController.seekTo(
                trackIndex = matchedLink.audioTrackIndex,
                positionMs = matchedLink.audioStartMs,
                autoPlay = state.playbackState.isPlaying
            )
            _snackbarMessages.tryEmit("Audio synced to: ${matchedLink.audioChapterTitle}")
            return
        }

        // Proportional fallback when chapter titles don't match
        val book = state.book
        if (book?.audioType == BookEntity.AUDIO_TYPE_MULTI_FILE && state.currentEpubFraction > 0f) {
            val trackFiles = state.mediaFiles
                .filter { it.role == BookMediaFileEntity.ROLE_AUDIO_TRACK }
                .sortedBy { it.sortOrder }
            if (trackFiles.isNotEmpty()) {
                val trackDurations = state.audioChapters
                    .filter { it.startMs == 0L && it.endMs > 0L }
                    .associate { it.trackIndex to it.endMs }
                val summary = MultiFileAudioSummary(
                    tracks = trackFiles.mapIndexed { idx, file ->
                        val curTrackDur = if (idx == state.playbackState.currentTrackIndex && state.playbackState.durationMs > 0L) {
                            maxOf(trackDurations[idx] ?: 0L, state.playbackState.durationMs)
                        } else {
                            trackDurations[idx] ?: 0L
                        }
                        MultiFileTrackInfo(
                            trackIndex = idx,
                            durationMs = curTrackDur,
                            sizeBytes = file.sizeBytes
                        )
                    }
                )
                val target = resolveMultiFileSeekTarget(state.currentEpubFraction, summary)
                if (target != null) {
                    container.playbackController.seekTo(
                        trackIndex = target.first,
                        positionMs = target.second,
                        autoPlay = state.playbackState.isPlaying
                    )
                    _snackbarMessages.tryEmit("Synced audio by reading percentage")
                    return
                }
            }
        }

        val dur = state.playbackState.durationMs
        if (dur > 0L && state.currentEpubFraction > 0f) {
            val targetMs = (dur * state.currentEpubFraction).toLong().coerceIn(0L, dur)
            container.playbackController.seekTo(0, targetMs, autoPlay = state.playbackState.isPlaying)
            _snackbarMessages.tryEmit("Synced audio by reading percentage")
        } else {
            _snackbarMessages.tryEmit("No matching chapter pair found. Tap Chapters to relink manually.")
        }
    }

    fun syncTextToCurrentAudio(foliateController: FoliateController) {
        val state = uiState.value
        val currentAudio = state.playbackState.currentChapter
        if (currentAudio != null) {
            val links = state.chapterLinks
            val exact = links.firstOrNull { it.audioChapterIndex == currentAudio.chapterIndex }
                ?: links.lastOrNull { it.audioChapterIndex <= currentAudio.chapterIndex }
            if (exact != null) {
                foliateController.goTo(exact.epubChapterHref)
                _snackbarMessages.tryEmit("Text synced to: ${exact.epubChapterTitle}")
                return
            }
        }
        _snackbarMessages.tryEmit("No matching EPUB chapter pair found. Tap Chapters to relink manually.")
    }

    fun jumpBothToLink(link: ChapterLinkEntity, foliateController: FoliateController) {
        foliateController.goTo(link.epubChapterHref)
        container.playbackController.seekTo(
            trackIndex = link.audioTrackIndex,
            positionMs = link.audioStartMs,
            autoPlay = uiState.value.playbackState.isPlaying
        )
    }

    fun relinkChapter(epubItem: EpubTocItem, audioChapter: AudioChapterEntity) {
        val audioKey = uiState.value.book?.selectedAudioKey ?: return
        viewModelScope.launch {
            container.libraryRepository.setManualChapterLink(
                bookId = bookId,
                audioKey = audioKey,
                epubItem = epubItem,
                audioChapter = audioChapter
            )
            _snackbarMessages.tryEmit("Paired \"${epubItem.label}\" -> \"${audioChapter.title}\"")
        }
    }

    fun selectEditions(epubFileId: String?, audioKey: String?) {
        viewModelScope.launch {
            container.libraryRepository.selectBookEditions(bookId, epubFileId, audioKey)
        }
    }

    fun updateTheme(theme: ReaderTheme) {
        viewModelScope.launch { container.preferencesRepository.updateReaderTheme(theme) }
    }

    fun updateAutoDayNight(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.updateReaderAutoDayNight(enabled) }
    }

    fun updateDayTheme(theme: ReaderTheme) {
        viewModelScope.launch { container.preferencesRepository.updateReaderDayTheme(theme) }
    }

    fun updateNightTheme(theme: ReaderTheme) {
        viewModelScope.launch { container.preferencesRepository.updateReaderNightTheme(theme) }
    }

    fun updateBrightness(brightness: Float) {
        viewModelScope.launch { container.preferencesRepository.updateReaderBrightness(brightness) }
    }

    fun updateFontSize(sizeSp: Int) {
        viewModelScope.launch { container.preferencesRepository.updateFontSize(sizeSp) }
    }

    fun updateLineHeight(lineHeight: Float) {
        viewModelScope.launch { container.preferencesRepository.updateLineHeight(lineHeight) }
    }

    fun updateParagraphSpacing(spacingEm: Float) {
        viewModelScope.launch { container.preferencesRepository.updateParagraphSpacing(spacingEm) }
    }

    fun updateMarginPx(marginPx: Int) {
        viewModelScope.launch { container.preferencesRepository.updateMarginPx(marginPx) }
    }

    fun updateFontFamily(family: ReaderFontFamily) {
        viewModelScope.launch { container.preferencesRepository.updateFontFamily(family) }
    }

    fun updateTextAlign(align: ReaderTextAlign) {
        viewModelScope.launch { container.preferencesRepository.updateReaderTextAlign(align) }
    }

    fun updateHyphenation(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.updateReaderHyphenation(enabled) }
    }

    fun updateKeepScreenOn(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.updateKeepScreenOn(enabled) }
    }

    fun updateFlowMode(flow: ReaderFlowMode) {
        if (flow != ReaderFlowMode.SCROLLED) {
            _isAutoScrolling.value = false
        }
        viewModelScope.launch { container.preferencesRepository.updateFlowMode(flow) }
    }

    fun setAutoScrollEnabled(enabled: Boolean, foliateController: FoliateController) {
        if (enabled) {
            viewModelScope.launch {
                val needSwitch = uiState.value.preferences.flowMode != ReaderFlowMode.SCROLLED
                if (needSwitch) {
                    container.preferencesRepository.updateFlowMode(ReaderFlowMode.SCROLLED)
                    delay(140L)
                }
                _isAutoScrolling.value = true
                foliateController.startAutoScroll(uiState.value.preferences.autoScrollSpeedPxPerSec)
            }
        } else {
            _isAutoScrolling.value = false
            foliateController.stopAutoScroll()
        }
    }

    fun updateAutoScrollSpeed(pxPerSec: Int, foliateController: FoliateController) {
        val clamped = pxPerSec.coerceIn(15, 160)
        viewModelScope.launch { container.preferencesRepository.updateAutoScrollSpeed(clamped) }
        if (_isAutoScrolling.value) {
            foliateController.startAutoScroll(clamped)
        }
    }

    fun jumpToBookFraction(fraction: Float, foliateController: FoliateController) {
        foliateController.goToFraction(fraction)
    }

    fun goToPreviousChapter(foliateController: FoliateController) {
        val toc = uiState.value.epubToc
        if (toc.isNotEmpty()) {
            val activeIdx = findActiveTocIndex(
                toc = toc,
                currentHref = uiState.value.currentEpubHref,
                currentFraction = uiState.value.currentEpubFraction
            )
            if (activeIdx > 0) {
                foliateController.goTo(toc[activeIdx - 1].href)
                return
            }
        }
        foliateController.prevSection()
    }

    fun goToNextChapter(foliateController: FoliateController) {
        val toc = uiState.value.epubToc
        if (toc.isNotEmpty()) {
            val activeIdx = findActiveTocIndex(
                toc = toc,
                currentHref = uiState.value.currentEpubHref,
                currentFraction = uiState.value.currentEpubFraction
            )
            if (activeIdx < 0) {
                foliateController.goTo(toc.first().href)
                return
            }
            if (activeIdx < toc.lastIndex) {
                foliateController.goTo(toc[activeIdx + 1].href)
                return
            }
        }
        foliateController.nextSection()
    }

    fun updatePageAnimation(animation: ReaderPageAnimation) {
        viewModelScope.launch { container.preferencesRepository.updateReaderPageAnimation(animation) }
    }

    fun updateReadingMode(mode: ReadingMode) {
        if (mode == ReadingMode.READ_ONLY) {
            container.playbackController.pause()
        }
        viewModelScope.launch { container.preferencesRepository.updateReadingMode(mode) }
    }

    fun updateEqEnabled(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.updateEqEnabled(enabled) }
    }

    fun applyVoiceEqPreset(preset: VoiceEqPreset) {
        viewModelScope.launch { container.preferencesRepository.applyVoiceEqPreset(preset) }
    }

    fun updateCustomEqBand(bandIndex: Int, gainDb: Float) {
        viewModelScope.launch { container.preferencesRepository.updateCustomEqBand(bandIndex, gainDb) }
    }

    fun updateVoiceLevelerEnabled(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.updateVoiceLevelerEnabled(enabled) }
    }

    fun updateVolumeBoostDb(boostDb: Float) {
        viewModelScope.launch { container.preferencesRepository.updateVolumeBoostDb(boostDb) }
    }

    fun updateSkipSilenceEnabled(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.updateSkipSilenceEnabled(enabled) }
    }

    fun updateMonoMixdownEnabled(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.updateMonoMixdownEnabled(enabled) }
    }

    fun updateShakeToExtendSleep(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.updateShakeToExtendSleep(enabled) }
    }

    fun togglePlayPause() = container.playbackController.togglePlayPause()
    fun clearAudioError() = container.playbackController.clearError()
    fun retryAudio() = container.playbackController.retryActiveBook()
    fun skipBack() = container.playbackController.skipBack(uiState.value.preferences.skipBackSeconds)
    fun skipForward() = container.playbackController.skipForward(uiState.value.preferences.skipForwardSeconds)
    fun seekTo(trackIndex: Int, positionMs: Long) =
        container.playbackController.seekTo(trackIndex, positionMs, autoPlay = uiState.value.playbackState.isPlaying)
    fun seekToChapter(chapter: AudioChapterEntity) =
        container.playbackController.seekToChapter(chapter, autoPlay = uiState.value.playbackState.isPlaying)
    fun nextAudioChapter() = container.playbackController.nextChapter()
    fun prevAudioChapter() = container.playbackController.previousChapter()
    fun setSpeed(speed: Float) = container.playbackController.setSpeed(speed)
    fun setSleepTimerMinutes(minutes: Int) = container.playbackController.setSleepTimerMinutes(minutes)
    fun setSleepTimerEndOfChapter() = container.playbackController.setSleepTimerEndOfChapter()
    fun extendSleepTimer(addMinutes: Int = 10) = container.playbackController.extendSleepTimer(addMinutes)
    fun cancelSleepTimer() = container.playbackController.cancelSleepTimer()
    fun restoreSeekEntry(entry: SeekHistoryEntry) = container.playbackController.restoreSeekEntry(entry)

    // ---------------- Read aloud (narration sync + TTS) ----------------

    fun updateReadAloudFontSp(sp: Int) {
        viewModelScope.launch { container.preferencesRepository.updateReadAloudFontSp(sp) }
    }

    fun updateReadAloudFollowText(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.updateReadAloudFollowText(enabled) }
    }

    fun syncNarrationToPage() {
        viewModelScope.launch {
            if (!readAloud.syncNarrationToPage(useSelection = false, autoPlay = true)) {
                _snackbarMessages.tryEmit("No synced sentence on this page")
            }
        }
    }

    fun selectNarrationAudio(audioKey: String) {
        selectEditions(uiState.value.book?.selectedEpubFileId, audioKey)
    }

    override fun onCleared() {
        readAloud.onCleared()
        saveProgressJob?.cancel()
        val loc = _currentLocation.value
        if (loc.cfi.isNotBlank()) {
            container.appScope.launch {
                container.libraryRepository.updateReadingProgress(
                    bookId = bookId,
                    cfi = loc.cfi,
                    fraction = loc.fraction,
                    chapterLabel = loc.tocLabel.takeIf { it.isNotBlank() }
                )
            }
        }
        super.onCleared()
    }

    class Factory(
        private val bookId: String,
        private val container: AppContainer
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ReaderViewModel(bookId, container) as T
        }
    }
}
