package com.audioread.app.ui.reader

import android.media.MediaPlayer
import android.util.Log
import com.audioread.app.AppContainer
import com.audioread.app.data.db.BookEntity
import com.audioread.app.data.db.BookMediaFileEntity
import com.audioread.app.data.sync.NarrationOption
import com.audioread.app.data.sync.NarrationSync
import com.audioread.app.data.sync.TimedSentence
import com.audioread.app.playback.PlaybackController
import com.audioread.app.playback.PlaybackUiState
import com.audioread.app.readaloud.TtsPlayerState
import com.audioread.app.readaloud.TtsSection
import com.audioread.app.readaloud.TtsSentence
import com.audioread.app.readaloud.TtsSentenceSource
import com.audioread.app.readaloud.TtsSessionInfo
import com.audioread.app.reader.FoliateController
import com.audioread.app.reader.ReadAloudSentenceJs
import com.audioread.app.tts.TtsEngineId
import com.audioread.app.tts.TtsVoice
import com.audioread.app.tts.VoiceGender
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SyncStatus { NONE, LOADING, READY, UNAVAILABLE }

data class ReadAloudUiState(
    val syncStatus: SyncStatus = SyncStatus.NONE,
    val syncLabel: String = "",
    val narrator: String? = null,
    val narrationOptions: List<NarrationOption> = emptyList(),
    val narrationPrev: String? = null,
    val narrationCurrent: String? = null,
    val narrationNext: String? = null,
    val tts: TtsPlayerState = TtsPlayerState(),
    val voices: List<TtsVoice> = emptyList(),
    val voicesLoading: Boolean = false,
    val voiceErrors: Map<TtsEngineId, String> = emptyMap(),
    val selectedVoiceKey: String = "",
    val previewingVoiceKey: String? = null,
) {
    val narrationReady: Boolean get() = syncStatus == SyncStatus.READY
    val ttsActive: Boolean get() = tts.active
}

/**
 * The reader's read-aloud brain:
 *  - Book narration: maps the audiobook position to the aligned sentence (the .gnp in Sync/) and
 *    highlights it in the EPUB, turning pages while the reader follows along.
 *  - Text-to-speech: feeds sentences from the reader to [com.audioread.app.readaloud.TtsReadAloudPlayer]
 *    and highlights each one as it is spoken.
 */
class ReaderReadAloud(
    private val bookId: String,
    private val container: AppContainer,
    private val scope: CoroutineScope,
    private val readerState: StateFlow<ReaderUiState>,
) : TtsSentenceSource {

    private val playbackController: PlaybackController get() = container.playbackController
    private val ttsPlayer get() = container.ttsReadAloudPlayer

    private val _state = MutableStateFlow(ReadAloudUiState())
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val state: StateFlow<ReadAloudUiState> = combine(
        _state,
        ttsPlayer.state,
        container.preferencesRepository.preferences.map { it.ttsVoiceKey }.distinctUntilChanged()
    ) { s, tts, voiceKey ->
        s.copy(
            tts = if (tts.bookId == bookId) tts else TtsPlayerState(),
            selectedVoiceKey = voiceKey
        )
    }.stateIn(scope, SharingStarted.Eagerly, ReadAloudUiState())

    private var foliate: FoliateController? = null
    private var sync: NarrationSync? = null
    private var syncJob: Job? = null
    private var textJob: Job? = null
    private var highlightJob: Job? = null
    private var previewJob: Job? = null
    private var lastFragment: String? = null
    private var lastSentence: TimedSentence? = null
    private var wasNarrationPlaying = false
    private var isDarkTheme = false

    /** href -> which list ("N" narration / "T" tts) the WebView currently holds for it. */
    private val sentLists = HashMap<String, String>()
    private val ttsLists = HashMap<String, List<ReadAloudSentenceJs>>()

    private var previewPlayer: MediaPlayer? = null

    init {
        // (Re)load the narration alignment whenever the edition, the audio or the sync files change.
        scope.launch {
            readerState
                .map { st -> st.book?.let { book -> SyncKey(book, st.mediaFiles) } }
                .filterNotNull()
                .distinctUntilChanged()
                .collect { key -> reloadSync(key.book, key.mediaFiles) }
        }
        scope.launch {
            playbackController.uiState.collect { onPlayback(it) }
        }
    }

    private data class SyncKey(val book: BookEntity, val mediaFiles: List<BookMediaFileEntity>) {
        override fun equals(other: Any?): Boolean =
            other is SyncKey &&
                other.book.selectedEpubFileId == book.selectedEpubFileId &&
                other.book.selectedAudioKey == book.selectedAudioKey &&
                other.syncIds == syncIds

        override fun hashCode(): Int =
            listOf(book.selectedEpubFileId, book.selectedAudioKey, syncIds).hashCode()

        val syncIds: List<String> get() = mediaFiles.filter { it.role.startsWith("SYNC_") }.map { it.fileId }
    }

    // ------------------------------------------------------------------ WebView lifecycle

    fun attach(controller: FoliateController) {
        foliate = controller
        sentLists.clear()
        controller.readAloudSetHighlightColor(highlightColor())
    }

    fun detach(controller: FoliateController) {
        if (foliate === controller) foliate = null
        sentLists.clear()
    }

    /** The WebView (re)opened the book: its sentence lists are gone. */
    fun onBookReady() {
        sentLists.clear()
        foliate?.readAloudSetHighlightColor(highlightColor())
        val tts = ttsPlayer.state.value
        if (tts.active && tts.bookId == bookId) {
            tts.current?.let { highlightTts(it, mode = "quiet") }
        } else {
            lastSentence?.let { highlightNarration(it, mode = "quiet") }
        }
    }

    fun setDarkTheme(dark: Boolean) {
        isDarkTheme = dark
        foliate?.readAloudSetHighlightColor(highlightColor())
    }

    private fun highlightColor(): String =
        if (isDarkTheme) "rgba(255, 255, 255, 0.20)" else "rgba(255, 196, 0, 0.32)"

    fun onCleared() {
        ttsPlayer.detachSource(this)
        playbackController.pollIntervalMs = PlaybackController.DEFAULT_POLL_INTERVAL_MS
        stopPreview()
    }

    // ------------------------------------------------------------------ narration sync

    private suspend fun reloadSync(book: BookEntity, mediaFiles: List<BookMediaFileEntity>) {
        syncJob?.cancel()
        val hasSyncFiles = mediaFiles.any { it.role == BookMediaFileEntity.ROLE_SYNC_GNP }
        sync = null
        lastFragment = null
        lastSentence = null
        if (!hasSyncFiles || book.selectedEpubFileId.isNullOrBlank()) {
            playbackController.pollIntervalMs = PlaybackController.DEFAULT_POLL_INTERVAL_MS
            _state.update { it.copy(syncStatus = SyncStatus.NONE, narrator = null, narrationOptions = emptyList(), narrationCurrent = null, narrationPrev = null, narrationNext = null) }
            return
        }
        _state.update { it.copy(syncStatus = SyncStatus.LOADING, syncLabel = "Preparing read-along…") }
        syncJob = scope.launch {
            val options = runCatching { container.syncRepository.narrationOptions(book, mediaFiles) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrDefault(emptyList())
            val loaded = container.syncRepository.loadNarrationSync(book, mediaFiles) { label ->
                _state.update { it.copy(syncLabel = label) }
            }
            sync = loaded
            playbackController.pollIntervalMs = if (loaded != null) 200L else PlaybackController.DEFAULT_POLL_INTERVAL_MS
            _state.update {
                it.copy(
                    syncStatus = if (loaded != null) SyncStatus.READY else SyncStatus.UNAVAILABLE,
                    syncLabel = "",
                    narrator = loaded?.narrator,
                    narrationOptions = options,
                )
            }
            onPlayback(playbackController.uiState.value)
        }
    }

    private fun onPlayback(p: PlaybackUiState) {
        val s = sync ?: return
        if (p.activeBookId != bookId) return
        if (ttsPlayer.state.value.let { it.active && it.bookId == bookId }) return

        val startedPlaying = p.isPlaying && !wasNarrationPlaying
        wasNarrationPlaying = p.isPlaying
        if (startedPlaying) foliate?.readAloudFollowNext()

        // Unaligned stretches (credits, music) keep the last highlight.
        val sentence = s.sentenceAt(p.currentTrackIndex, p.currentPositionMs) ?: return
        if (sentence.fragment == lastFragment && !startedPlaying) return
        lastFragment = sentence.fragment
        lastSentence = sentence
        val follow = readerState.value.preferences.readAloudFollowText
        highlightNarration(sentence, mode = if (follow && p.isPlaying) "follow" else "quiet")
        updateNarrationTexts(s, sentence)
    }

    private fun highlightNarration(sentence: TimedSentence, mode: String) {
        val f = foliate ?: return
        val s = sync ?: return
        // A newer sentence always wins over a chapter list still being read for an older one.
        highlightJob?.cancel()
        if (sentLists[sentence.href] == "N") {
            f.readAloudHighlight(sentence.href, sentence.fragment, mode)
            return
        }
        // First sentence of a chapter: unzip + parse its sentence list off the main thread.
        highlightJob = scope.launch {
            val list = withContext(Dispatchers.IO) { s.sentencesFor(sentence.href) }
                .map { ReadAloudSentenceJs(it.id, it.text) }
            val target = foliate ?: return@launch
            if (sync !== s) return@launch
            target.readAloudSetSentences(sentence.href, list)
            sentLists[sentence.href] = "N"
            target.readAloudHighlight(sentence.href, sentence.fragment, mode)
        }
    }

    private fun updateNarrationTexts(s: NarrationSync, sentence: TimedSentence) {
        textJob?.cancel()
        textJob = scope.launch {
            val texts = withContext(Dispatchers.IO) {
                Triple(
                    s.textOf(s.neighbour(sentence, -1)),
                    s.textOf(sentence),
                    s.textOf(s.neighbour(sentence, 1))
                )
            }
            _state.update { it.copy(narrationPrev = texts.first, narrationCurrent = texts.second, narrationNext = texts.third) }
        }
    }

    /**
     * Moves the narration to the first sentence on the page (or under the selection) and plays.
     * Returns false when the page has no aligned sentence.
     */
    suspend fun syncNarrationToPage(useSelection: Boolean = false, autoPlay: Boolean = true): Boolean {
        val s = sync ?: return false
        val f = foliate ?: return false
        val href = readerState.value.currentSectionHref
        if (href.isBlank()) return false
        if (sentLists[href] != "N") {
            val list = withContext(Dispatchers.IO) { s.sentencesFor(href) }.map { ReadAloudSentenceJs(it.id, it.text) }
            f.readAloudSetSentences(href, list)
            sentLists[href] = "N"
        }
        val located = f.readAloudLocate(href, useSelection) ?: return false
        if (!located.ok || located.id.isBlank()) return false
        val sentence = s.sentenceByFragment(located.id) ?: return false
        lastFragment = null
        foliate?.readAloudFollowNext()
        playbackController.seekTo(
            trackIndex = sentence.trackIndex,
            positionMs = sentence.startMs,
            autoPlay = autoPlay,
            reason = "Read-along"
        )
        return true
    }

    /** Skips the narration to the previous/next aligned sentence. */
    fun narrationStep(offset: Int) {
        val s = sync ?: return
        val current = lastSentence ?: return
        val target = s.neighbour(current, offset) ?: return
        lastFragment = null
        playbackController.seekTo(
            trackIndex = target.trackIndex,
            positionMs = target.startMs,
            autoPlay = playbackController.uiState.value.isPlaying,
            reason = "Sentence",
            recordHistory = false
        )
    }

    // ------------------------------------------------------------------ text-to-speech

    fun startTts(voice: TtsVoice? = null) {
        scope.launch {
            val chosen = voice ?: resolveVoice()
            if (chosen == null) {
                _messages.tryEmit("No text-to-speech voice available. Pick one in the voice list.")
                return@launch
            }
            playbackController.pause()
            val st = readerState.value
            val book = st.book
            val cover = book?.selectedAudioKey?.let { container.libraryRepository.getCachedMediaCoverPath(bookId, it) }
                ?.let { "file://$it" }
            val speed = container.preferencesRepository.preferences.first().ttsSpeed
            ttsPlayer.start(
                session = TtsSessionInfo(
                    bookId = bookId,
                    bookTitle = book?.title ?: st.bookMetadata?.title.orEmpty(),
                    author = book?.author,
                    coverUri = cover
                ),
                voice = chosen,
                source = this@ReaderReadAloud,
                speed = speed
            )
        }
    }

    fun stopTts() {
        ttsPlayer.stop()
        foliate?.readAloudClear()
        sentLists.entries.removeAll { it.value == "T" }
    }

    fun ttsTogglePlayPause() = ttsPlayer.togglePlayPause()
    fun ttsNextSentence() = ttsPlayer.nextSentence()
    fun ttsPreviousSentence() = ttsPlayer.previousSentence()
    fun ttsNextSection() = ttsPlayer.nextSection()
    fun ttsPreviousSection() = ttsPlayer.previousSection()
    fun ttsReadFromPage() {
        foliate?.readAloudFollowNext()
        ttsPlayer.readFromCurrentPage()
    }
    fun ttsSetSleepMinutes(minutes: Int) = ttsPlayer.setSleepTimerMinutes(minutes)
    fun ttsSetSleepEndOfChapter() = ttsPlayer.setSleepTimerEndOfChapter()
    fun ttsCancelSleep() = ttsPlayer.cancelSleepTimer()

    fun ttsSetSpeed(speed: Float) {
        ttsPlayer.setSpeed(speed)
        scope.launch { container.preferencesRepository.updateTtsSpeed(speed) }
    }

    override suspend fun loadSection(sectionIndex: Int): TtsSection? {
        val f = foliate ?: return null
        val language = readerState.value.bookMetadata?.language
            ?.split(',')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        val reply = f.readAloudSegment(sectionIndex, language) ?: return null
        if (!reply.ok) return null
        val href = reply.href
        ttsLists[href] = reply.sentences
        if (reply.sentences.isNotEmpty()) {
            f.readAloudSetSentences(href, reply.sentences)
            sentLists[href] = "T"
        }
        return TtsSection(
            sectionIndex = reply.sectionIndex,
            href = href,
            label = sectionLabel(href),
            sentences = reply.sentences.map { TtsSentence(href, it.id, it.text, reply.sectionIndex) },
            firstVisible = reply.firstVisible,
            nextIndex = reply.nextIndex
        )
    }

    override fun onSentenceStarted(sentence: TtsSentence) {
        val follow = readerState.value.preferences.readAloudFollowText
        highlightTts(sentence, mode = if (follow) "follow" else "quiet")
    }

    private fun highlightTts(sentence: TtsSentence, mode: String) {
        val f = foliate ?: return
        if (sentLists[sentence.href] != "T") {
            val list = ttsLists[sentence.href] ?: return
            f.readAloudSetSentences(sentence.href, list)
            sentLists[sentence.href] = "T"
        }
        f.readAloudHighlight(sentence.href, sentence.id, mode)
    }

    private fun sectionLabel(href: String): String {
        val toc = readerState.value.epubToc
        val exact = toc.firstOrNull { it.href.substringBefore('#') == href }
            ?: toc.firstOrNull { it.href.substringBefore('#').endsWith(href.substringAfterLast('/')) }
        return exact?.label.orEmpty()
    }

    // ------------------------------------------------------------------ voices

    fun loadVoices(force: Boolean = false) {
        if (_state.value.voicesLoading) return
        if (!force && _state.value.voices.isNotEmpty()) return
        _state.update { it.copy(voicesLoading = true) }
        scope.launch {
            val all = ArrayList<TtsVoice>()
            val errors = HashMap<TtsEngineId, String>()
            for (engine in container.ttsEngines.all) {
                try {
                    if (!engine.isAvailable()) continue
                    all += engine.voices(force)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Log.w(TAG, "Voice list failed for ${engine.engine}", e)
                    errors[engine.engine] = e.message ?: "Unavailable"
                }
            }
            _state.update { it.copy(voices = all, voiceErrors = errors, voicesLoading = false) }
        }
    }

    /** Book narration chosen in the voice picker. */
    fun selectNarration(option: NarrationOption, onSelectAudio: (String) -> Unit) {
        val wasTts = ttsPlayer.state.value.let { it.active && it.bookId == bookId }
        if (wasTts) stopTts()
        val book = readerState.value.book
        if (option.audioKey != null && option.audioKey != book?.selectedAudioKey) {
            onSelectAudio(option.audioKey)
            _messages.tryEmit("Switching narration to ${option.narrator}")
            return
        }
        scope.launch {
            if (!syncNarrationToPage(autoPlay = true) && wasTts) playbackController.play()
        }
    }

    /** A TTS voice chosen in the voice picker: remember it and read with it. */
    fun selectVoice(voice: TtsVoice) {
        scope.launch { container.preferencesRepository.updateTtsVoiceKey(voice.key) }
        val tts = ttsPlayer.state.value
        if (tts.active && tts.bookId == bookId) {
            ttsPlayer.setVoice(voice)
            if (!tts.isPlaying) ttsPlayer.play()
        } else {
            startTts(voice)
        }
    }

    fun toggleFavorite(voice: TtsVoice) {
        scope.launch { container.preferencesRepository.toggleTtsFavoriteVoice(voice.key) }
    }

    fun previewVoice(voice: TtsVoice) {
        stopPreview()
        _state.update { it.copy(previewingVoiceKey = voice.key) }
        previewJob = scope.launch {
            try {
                val sample = previewText(voice)
                val file = ttsPlayer.synthesizePreview(voice, sample)
                if (_state.value.previewingVoiceKey != voice.key) return@launch
                val player = MediaPlayer()
                previewPlayer = player
                player.setDataSource(file.absolutePath)
                player.setOnPreparedListener { it.start() }
                player.setOnCompletionListener { stopPreview() }
                player.setOnErrorListener { _, _, _ -> stopPreview(); true }
                player.prepareAsync()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _messages.tryEmit("Preview failed: ${e.message ?: "TTS error"}")
                stopPreview()
            }
        }
    }

    fun stopPreview() {
        previewJob?.cancel()
        previewJob = null
        val player = previewPlayer
        previewPlayer = null
        runCatching { player?.stop() }
        runCatching { player?.release() }
        _state.update { it.copy(previewingVoiceKey = null) }
    }

    private fun previewText(voice: TtsVoice): String {
        val current = ttsPlayer.state.value.current?.text ?: _state.value.narrationCurrent
        if (!current.isNullOrBlank() && current.length in 20..220) return current
        return if (voice.locale.startsWith("en", ignoreCase = true) || voice.locale.isBlank()) {
            "Hello, I'm ${voice.displayName}. I can read this book aloud for you."
        } else {
            voice.displayName
        }
    }

    private suspend fun resolveVoice(): TtsVoice? {
        val key = container.preferencesRepository.preferences.first().ttsVoiceKey
        if (key.isNotBlank()) {
            _state.value.voices.firstOrNull { it.key == key }?.let { return it }
            val engineId = runCatching { TtsEngineId.valueOf(key.substringBefore(':')) }.getOrNull()
            if (engineId != null) {
                val engine = container.ttsEngines.forEngine(engineId)
                runCatching { if (engine.isAvailable()) engine.voices() else emptyList() }
                    .getOrDefault(emptyList())
                    .firstOrNull { it.key == key }
                    ?.let { return it }
            }
        }
        // Default: a natural Edge voice in the book's language, else the device's voices.
        val language = readerState.value.bookMetadata?.language
            ?.split(',')?.firstOrNull()?.trim()?.substringBefore('-')?.lowercase()
            ?.takeIf { it.isNotEmpty() } ?: "en"
        if (language == "en") return DEFAULT_EDGE_VOICE
        for (engine in container.ttsEngines.all) {
            val voices = runCatching { if (engine.isAvailable()) engine.voices() else emptyList() }.getOrDefault(emptyList())
            voices.firstOrNull { it.locale.lowercase().startsWith(language) }?.let { return it }
        }
        return DEFAULT_EDGE_VOICE
    }

    companion object {
        private const val TAG = "ReaderReadAloud"

        val DEFAULT_EDGE_VOICE = TtsVoice(
            engine = TtsEngineId.EDGE,
            id = "en-US-EmmaMultilingualNeural",
            displayName = "Emma",
            locale = "en-US",
            localeLabel = "English (United States)",
            gender = VoiceGender.FEMALE,
            detail = "Multilingual"
        )
    }
}
