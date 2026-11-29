package com.audioread.app.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.audioread.app.data.db.AudioChapterEntity
import com.audioread.app.data.db.BookEntity
import com.audioread.app.data.db.BookMediaFileEntity
import com.audioread.app.data.repository.LibraryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class PlaybackUiState(
    val activeBookId: String? = null,
    val activeAudioKey: String? = null,
    val activeTitle: String = "",
    val activeAuthor: String? = null,
    val activeCoverUrl: String? = null,
    val activeMediaCoverPath: String? = null,
    val activeHighResCoverUrl: String? = null,
    val activeHasEpub: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val currentTrackIndex: Int = 0,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val chapters: List<AudioChapterEntity> = emptyList(),
    val currentChapter: AudioChapterEntity? = null,
    val sleepRemainingMs: Long = 0L,
    val sleepEndOfChapter: Boolean = false,
    val seekHistory: List<SeekHistoryEntry> = emptyList(),
    val errorMessage: String? = null
)

class PlaybackController(
    private val appContext: Context,
    private val libraryRepository: LibraryRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val connectMutex = Mutex()

    private var controller: MediaController? = null
    private var pollJob: Job? = null
    private val seekHistoryTracker = SeekHistoryTracker()

    private val _uiState = MutableStateFlow(PlaybackUiState())
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    suspend fun ensureConnected(): MediaController = connectMutex.withLock {
        controller?.let { return@withLock it }
        val token = SessionToken(appContext, ComponentName(appContext, AudiobookPlaybackService::class.java))
        val future = MediaController.Builder(appContext, token)
            .setListener(object : MediaController.Listener {
                override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
                    val sleepRem = extras.getLong(
                        PlaybackCustomCommands.EXTRA_SLEEP_REMAINING_MS,
                        _uiState.value.sleepRemainingMs
                    )
                    val sleepEoc = extras.getBoolean(
                        PlaybackCustomCommands.EXTRA_SLEEP_END_OF_CHAPTER,
                        _uiState.value.sleepEndOfChapter
                    )
                    val coverPath = extras.getString(PlaybackCustomCommands.EXTRA_MEDIA_COVER_PATH)
                    _uiState.update { cur ->
                        cur.copy(
                            sleepRemainingMs = sleepRem,
                            sleepEndOfChapter = sleepEoc,
                            activeMediaCoverPath = coverPath ?: cur.activeMediaCoverPath
                        )
                    }
                }
            })
            .buildAsync()
        val connected = suspendCancellableCoroutine<MediaController> { cont ->
            future.addListener(
                {
                    try {
                        cont.resume(future.get())
                    } catch (e: Exception) {
                        cont.resumeWithException(e)
                    }
                },
                ContextCompat.getMainExecutor(appContext)
            )
            cont.invokeOnCancellation { future.cancel(true) }
        }
        attachListener(connected)
        controller = connected
        connected
    }

    private fun attachListener(mc: MediaController) {
        mc.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                refreshStateFromPlayer(mc)
                if (isPlaying) startPolling(mc) else stopPolling()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                refreshStateFromPlayer(mc)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                refreshStateFromPlayer(mc)
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                refreshStateFromPlayer(mc)
            }

            override fun onPlayerError(error: PlaybackException) {
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        errorMessage = error.localizedMessage ?: "Audio streaming error"
                    )
                }
            }
        })
        refreshStateFromPlayer(mc)
        if (mc.isPlaying) startPolling(mc)
    }

    suspend fun loadBookById(bookId: String, autoPlay: Boolean = false) {
        try {
            val book = libraryRepository.getBook(bookId) ?: run {
                _uiState.update { it.copy(errorMessage = "Audiobook not found in library.") }
                return
            }
            val files = libraryRepository.getMediaFiles(book.bookId)
            val chapters = libraryRepository.ensureAudioChaptersLoaded(book)
            loadBookAudio(book, files, chapters)
            if (autoPlay && _uiState.value.errorMessage == null) {
                play()
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    errorMessage = e.localizedMessage ?: "Failed to load audiobook."
                )
            }
        }
    }

    suspend fun loadBookAudio(
        book: BookEntity,
        mediaFiles: List<BookMediaFileEntity>,
        chapters: List<AudioChapterEntity>,
        forceReload: Boolean = false
    ) {
        val audioKey = book.selectedAudioKey ?: run {
            _uiState.update { it.copy(errorMessage = "No audio edition selected for this book.") }
            return
        }
        val streamPairs = libraryRepository.audioMediaStreamUrls(book, mediaFiles)
        if (streamPairs.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "No playable audio files found for this book.") }
            return
        }

        val current = _uiState.value
        val sameBookAndAudio = current.activeBookId == book.bookId && current.activeAudioKey == audioKey
        val alreadyLoaded = !forceReload && sameBookAndAudio && controller?.mediaItemCount == streamPairs.size

        if (!sameBookAndAudio) {
            seekHistoryTracker.clear()
        }

        val highResCoverUrl = libraryRepository.resolveHighResBookCoverUrl(book)
        val cachedMediaCover = libraryRepository.getCachedMediaCoverPath(book.bookId, audioKey)

        _uiState.update {
            it.copy(
                activeBookId = book.bookId,
                activeAudioKey = audioKey,
                activeTitle = book.title,
                activeAuthor = book.author,
                activeCoverUrl = highResCoverUrl ?: book.coverThumbnailLink,
                activeMediaCoverPath = cachedMediaCover,
                activeHighResCoverUrl = highResCoverUrl,
                activeHasEpub = !book.selectedEpubFileId.isNullOrBlank(),
                chapters = chapters,
                playbackSpeed = book.playbackSpeed,
                seekHistory = seekHistoryTracker.entries(),
                errorMessage = null
            )
        }

        if (cachedMediaCover == null) {
            scope.launch(Dispatchers.IO) {
                val extracted = libraryRepository.extractAndCacheMediaCover(book, mediaFiles)
                if (!extracted.isNullOrBlank()) {
                    _uiState.update { cur ->
                        if (cur.activeBookId == book.bookId && cur.activeAudioKey == audioKey) {
                            cur.copy(activeMediaCoverPath = extracted)
                        } else {
                            cur
                        }
                    }
                }
            }
        }

        val mc = ensureConnected()
        mc.sendCustomCommand(
            PlaybackCustomCommands.CMD_LOAD_BOOK_CONTEXT,
            Bundle().apply {
                putString(PlaybackCustomCommands.EXTRA_BOOK_ID, book.bookId)
                putString(PlaybackCustomCommands.EXTRA_AUDIO_KEY, audioKey)
            }
        )

        if (alreadyLoaded) {
            refreshStateFromPlayer(mc)
            return
        }

        val coverUri = (cachedMediaCover?.let { "file://$it" } ?: highResCoverUrl ?: book.coverThumbnailLink)?.let {
            Uri.parse(it)
        }
        val mediaItems = streamPairs.mapIndexed { idx, (url, itemTitle) ->
            MediaItem.Builder()
                .setMediaId("${book.bookId}:$audioKey:$idx")
                .setUri(url)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(itemTitle)
                        .setAlbumTitle(book.title)
                        .setArtist(book.author)
                        .setArtworkUri(coverUri)
                        .build()
                )
                .build()
        }

        val startTrack = book.lastAudioTrackIndex.coerceIn(0, (mediaItems.size - 1).coerceAtLeast(0))
        val startPos = book.lastAudioPositionMs.coerceAtLeast(0L)

        mc.setMediaItems(mediaItems, startTrack, startPos)
        mc.setPlaybackParameters(PlaybackParameters(book.playbackSpeed.coerceIn(0.5f, 3.0f)))
        mc.prepare()
        refreshStateFromPlayer(mc)
    }

    fun togglePlayPause() {
        scope.launch {
            val mc = runCatching { ensureConnected() }.getOrNull() ?: return@launch
            if (mc.isPlaying) mc.pause() else mc.play()
        }
    }

    fun play() {
        scope.launch {
            val mc = runCatching { ensureConnected() }.getOrNull() ?: return@launch
            mc.play()
        }
    }

    fun pause() {
        scope.launch {
            val mc = runCatching { ensureConnected() }.getOrNull() ?: return@launch
            mc.pause()
        }
    }

    fun seekTo(
        trackIndex: Int,
        positionMs: Long,
        autoPlay: Boolean = false,
        reason: String = "Seek",
        recordHistory: Boolean = true
    ) {
        scope.launch {
            val mc = runCatching { ensureConnected() }.getOrNull() ?: return@launch
            val safeTrack = trackIndex.coerceIn(0, (mc.mediaItemCount - 1).coerceAtLeast(0))
            val safeTarget = positionMs.coerceAtLeast(0L)
            if (recordHistory) {
                val fromTrack = mc.currentMediaItemIndex.coerceAtLeast(0)
                val fromPos = mc.currentPosition.coerceAtLeast(0L)
                val chapterTitle = findChapterAt(_uiState.value.chapters, fromTrack, fromPos)?.title
                seekHistoryTracker.recordBeforeJump(
                    fromTrackIndex = fromTrack,
                    fromPositionMs = fromPos,
                    chapterTitle = chapterTitle,
                    toTrackIndex = safeTrack,
                    toPositionMs = safeTarget,
                    reason = reason
                )
            }
            mc.seekTo(safeTrack, safeTarget)
            if (autoPlay && !mc.isPlaying) {
                mc.play()
            }
            refreshStateFromPlayer(mc)
        }
    }

    fun seekToChapter(chapter: AudioChapterEntity, autoPlay: Boolean = true) {
        seekTo(
            trackIndex = chapter.trackIndex,
            positionMs = chapter.startMs,
            autoPlay = autoPlay,
            reason = "Chapter jump"
        )
    }

    fun nextChapter() {
        val state = _uiState.value
        val curIdx = state.currentChapter?.chapterIndex ?: -1
        val next = state.chapters.firstOrNull { it.chapterIndex > curIdx } ?: return
        seekTo(
            trackIndex = next.trackIndex,
            positionMs = next.startMs,
            autoPlay = state.isPlaying,
            reason = "Next chapter"
        )
    }

    fun previousChapter() {
        val state = _uiState.value
        val cur = state.currentChapter
        if (cur != null && state.currentPositionMs - cur.startMs > 5_000L) {
            seekTo(
                trackIndex = cur.trackIndex,
                positionMs = cur.startMs,
                autoPlay = state.isPlaying,
                reason = "Restart chapter"
            )
            return
        }
        val prev = state.chapters.lastOrNull { it.chapterIndex < (cur?.chapterIndex ?: Int.MAX_VALUE) }
        if (prev != null) {
            seekTo(
                trackIndex = prev.trackIndex,
                positionMs = prev.startMs,
                autoPlay = state.isPlaying,
                reason = "Previous chapter"
            )
        } else if (cur != null) {
            seekTo(
                trackIndex = cur.trackIndex,
                positionMs = cur.startMs,
                autoPlay = state.isPlaying,
                reason = "Restart chapter"
            )
        }
    }

    fun skipBack(seconds: Int = 20) {
        scope.launch {
            val mc = runCatching { ensureConnected() }.getOrNull() ?: return@launch
            val fromTrack = mc.currentMediaItemIndex.coerceAtLeast(0)
            val fromPos = mc.currentPosition.coerceAtLeast(0L)
            val target = (fromPos - seconds * 1000L).coerceAtLeast(0L)
            val chapterTitle = findChapterAt(_uiState.value.chapters, fromTrack, fromPos)?.title
            seekHistoryTracker.recordBeforeJump(
                fromTrackIndex = fromTrack,
                fromPositionMs = fromPos,
                chapterTitle = chapterTitle,
                toTrackIndex = fromTrack,
                toPositionMs = target,
                reason = "Skip back ${seconds}s"
            )
            mc.seekTo(target)
            refreshStateFromPlayer(mc)
        }
    }

    fun skipForward(seconds: Int = 30) {
        scope.launch {
            val mc = runCatching { ensureConnected() }.getOrNull() ?: return@launch
            val fromTrack = mc.currentMediaItemIndex.coerceAtLeast(0)
            val fromPos = mc.currentPosition.coerceAtLeast(0L)
            val dur = mc.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: Long.MAX_VALUE
            val target = (fromPos + seconds * 1000L).coerceAtMost(dur)
            val chapterTitle = findChapterAt(_uiState.value.chapters, fromTrack, fromPos)?.title
            seekHistoryTracker.recordBeforeJump(
                fromTrackIndex = fromTrack,
                fromPositionMs = fromPos,
                chapterTitle = chapterTitle,
                toTrackIndex = fromTrack,
                toPositionMs = target,
                reason = "Skip forward ${seconds}s"
            )
            mc.seekTo(target)
            refreshStateFromPlayer(mc)
        }
    }

    fun undoLastSeek(): SeekHistoryEntry? {
        val entry = seekHistoryTracker.popLatest() ?: return null
        seekTo(
            trackIndex = entry.trackIndex,
            positionMs = entry.positionMs,
            autoPlay = _uiState.value.isPlaying,
            recordHistory = false
        )
        return entry
    }

    fun restoreSeekEntry(entry: SeekHistoryEntry) {
        seekHistoryTracker.takeEntry(entry.id)
        seekTo(
            trackIndex = entry.trackIndex,
            positionMs = entry.positionMs,
            autoPlay = _uiState.value.isPlaying,
            recordHistory = false
        )
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 3.0f)
        scope.launch {
            val mc = runCatching { ensureConnected() }.getOrNull()
            mc?.setPlaybackParameters(PlaybackParameters(clamped))
            val bookId = _uiState.value.activeBookId
            if (bookId != null) {
                libraryRepository.updatePlaybackSpeed(bookId, clamped)
            }
            _uiState.update { it.copy(playbackSpeed = clamped) }
        }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        val safeMinutes = minutes.coerceIn(1, 1440)
        scope.launch {
            val mc = runCatching { ensureConnected() }.getOrNull() ?: return@launch
            mc.sendCustomCommand(
                PlaybackCustomCommands.CMD_SET_SLEEP_TIMER,
                Bundle().apply { putInt(PlaybackCustomCommands.EXTRA_MINUTES, safeMinutes) }
            )
            _uiState.update {
                it.copy(
                    sleepRemainingMs = safeMinutes.toLong() * 60_000L,
                    sleepEndOfChapter = false
                )
            }
        }
    }

    fun setSleepTimerEndOfChapter() {
        scope.launch {
            val mc = runCatching { ensureConnected() }.getOrNull() ?: return@launch
            mc.sendCustomCommand(PlaybackCustomCommands.CMD_SET_SLEEP_END_OF_CHAPTER, Bundle.EMPTY)
            _uiState.update { it.copy(sleepEndOfChapter = true) }
        }
    }

    fun extendSleepTimer(addMinutes: Int = 10) {
        scope.launch {
            val mc = runCatching { ensureConnected() }.getOrNull() ?: return@launch
            mc.sendCustomCommand(
                PlaybackCustomCommands.CMD_EXTEND_SLEEP_TIMER,
                Bundle().apply { putInt(PlaybackCustomCommands.EXTRA_MINUTES, addMinutes) }
            )
        }
    }

    fun cancelSleepTimer() {
        scope.launch {
            val mc = runCatching { ensureConnected() }.getOrNull() ?: return@launch
            mc.sendCustomCommand(PlaybackCustomCommands.CMD_CANCEL_SLEEP_TIMER, Bundle.EMPTY)
            _uiState.update { it.copy(sleepRemainingMs = 0L, sleepEndOfChapter = false) }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun retryActiveBook() {
        val bookId = _uiState.value.activeBookId ?: return
        clearError()
        scope.launch {
            val book = libraryRepository.getBook(bookId) ?: return@launch
            val files = libraryRepository.getMediaFiles(book.bookId)
            val chapters = libraryRepository.ensureAudioChaptersLoaded(book)
            loadBookAudio(book, files, chapters, forceReload = true)
            if (_uiState.value.errorMessage == null) {
                play()
            }
        }
    }

    /** Position poll interval while playing; the reader lowers it for sentence-level sync. */
    @Volatile
    var pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS
        set(value) {
            field = value.coerceIn(100L, DEFAULT_POLL_INTERVAL_MS)
        }

    private fun startPolling(mc: MediaController) {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (isActive && mc.isPlaying) {
                refreshStateFromPlayer(mc)
                delay(pollIntervalMs)
            }
        }
    }

    private fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    private fun refreshStateFromPlayer(mc: MediaController) {
        val trackIdx = mc.currentMediaItemIndex.coerceAtLeast(0)
        val posMs = mc.currentPosition.coerceAtLeast(0L)
        val durMs = mc.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L
        val extras = mc.sessionExtras
        val sleepRem = extras.getLong(PlaybackCustomCommands.EXTRA_SLEEP_REMAINING_MS, _uiState.value.sleepRemainingMs)
        val sleepEoc = extras.getBoolean(PlaybackCustomCommands.EXTRA_SLEEP_END_OF_CHAPTER, _uiState.value.sleepEndOfChapter)
        val mediaCoverPath = extras.getString(PlaybackCustomCommands.EXTRA_MEDIA_COVER_PATH)
        val historySnapshot = seekHistoryTracker.entries()

        _uiState.update { state ->
            val currentCh = findChapterAt(state.chapters, trackIdx, posMs)
            state.copy(
                isPlaying = mc.isPlaying,
                isBuffering = mc.playbackState == Player.STATE_BUFFERING,
                currentTrackIndex = trackIdx,
                currentPositionMs = posMs,
                durationMs = durMs,
                playbackSpeed = mc.playbackParameters.speed,
                activeMediaCoverPath = mediaCoverPath ?: state.activeMediaCoverPath,
                currentChapter = currentCh,
                sleepRemainingMs = sleepRem,
                sleepEndOfChapter = sleepEoc,
                seekHistory = historySnapshot
            )
        }
    }

    private fun findChapterAt(
        chapters: List<AudioChapterEntity>,
        trackIndex: Int,
        positionMs: Long
    ): AudioChapterEntity? {
        if (chapters.isEmpty()) return null
        val trackMatches = chapters.filter { it.trackIndex == trackIndex }
        if (trackMatches.isEmpty()) return null
        return trackMatches.lastOrNull { it.startMs <= positionMs } ?: trackMatches.first()
    }

    companion object {
        const val DEFAULT_POLL_INTERVAL_MS = 500L
    }
}
