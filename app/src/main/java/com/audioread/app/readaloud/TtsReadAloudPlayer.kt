package com.audioread.app.readaloud

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.audioread.app.tts.TtsEngines
import com.audioread.app.tts.TtsVoice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** One sentence of book text queued for text-to-speech. */
data class TtsSentence(
    val href: String,
    val id: String,
    val text: String,
    val sectionIndex: Int,
)

/** A section's worth of sentences, as delivered by the reader. */
data class TtsSection(
    val sectionIndex: Int,
    val href: String,
    val label: String,
    val sentences: List<TtsSentence>,
    /** Index of the first sentence visible on screen (only meaningful for the on-screen section). */
    val firstVisible: Int,
    /** Next linear section index, or -1 at the end of the book. */
    val nextIndex: Int,
)

/** Supplies sentences (from the reader's WebView) and receives highlight callbacks. */
interface TtsSentenceSource {
    /** [sectionIndex] < 0 means the section currently on screen. */
    suspend fun loadSection(sectionIndex: Int): TtsSection?
    fun onSentenceStarted(sentence: TtsSentence)
}

data class TtsSessionInfo(
    val bookId: String,
    val bookTitle: String,
    val author: String?,
    val coverUri: String?,
)

data class TtsPlayerState(
    val active: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val bookId: String? = null,
    val bookTitle: String = "",
    val coverUri: String? = null,
    val voice: TtsVoice? = null,
    val speed: Float = 1.0f,
    val current: TtsSentence? = null,
    val previousText: String? = null,
    val nextText: String? = null,
    val sectionLabel: String = "",
    val sentenceInSection: Int = 0,
    val sentencesInSection: Int = 0,
    val sleepRemainingMs: Long = 0L,
    val sleepEndOfChapter: Boolean = false,
    val finished: Boolean = false,
    val error: String? = null,
)

/**
 * Text-to-speech read-aloud: synthesizes sentences a few ahead of playback (cached on disk per
 * voice + text) and plays them gaplessly through an ExoPlayer hosted by [ReadAloudService], so
 * reading continues with the screen off and shows media controls.
 *
 * All methods must be called on the main thread.
 */
class TtsReadAloudPlayer(
    private val appContext: Context,
    private val engines: TtsEngines,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val player: ExoPlayer by lazy {
        ExoPlayer.Builder(appContext)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also { it.addListener(listener) }
    }

    private val _state = MutableStateFlow(TtsPlayerState())
    val state: StateFlow<TtsPlayerState> = _state.asStateFlow()

    private var source: TtsSentenceSource? = null
    private var info: TtsSessionInfo? = null
    private var voice: TtsVoice? = null
    private val labels = HashMap<Int, String>()

    private val queue = ArrayList<TtsSentence>()
    private var nextSectionToLoad = -1
    private var loadMoreJob: Job? = null
    private var currentIndex = 0
    private var playlistBase = 0
    private var generation = 0
    private var pumpJob: Job? = null
    /** Loads the section(s) a (re)start reads from; Play waits for it instead of restarting. */
    private var loadJob: Job? = null
    /** The user's intent; kept equal to player.playWhenReady (see the listener). */
    private var wantPlaying = false
    private val progress = MutableStateFlow(0)

    private var sleepJob: Job? = null
    private var sleepEndOfChapter = false

    private val cacheDir: File get() = File(appContext.cacheDir, "tts").apply { mkdirs() }

    // ---------------------------------------------------------------- session control

    fun start(
        session: TtsSessionInfo,
        voice: TtsVoice,
        source: TtsSentenceSource,
        speed: Float,
        autoPlay: Boolean = true,
    ) {
        stopInternal(keepState = false)
        this.info = session
        this.voice = voice
        this.source = source
        wantPlaying = autoPlay
        player.setPlaybackParameters(PlaybackParameters(speed.coerceIn(0.5f, 3.0f)))
        _state.value = TtsPlayerState(
            active = true,
            isBuffering = true,
            bookId = session.bookId,
            bookTitle = session.bookTitle,
            coverUri = session.coverUri,
            voice = voice,
            speed = speed,
        )
        startService()
        pruneCache()
        val gen = ++generation
        loadJob = scope.launch {
            val section = runCatching { source.loadSection(-1) }.getOrNull()
            if (gen != generation) return@launch
            if (section == null || section.sentences.isEmpty()) {
                // Nothing readable on this page (an image or a blank page): try what follows.
                val next = section?.nextIndex ?: -1
                if (next >= 0) jumpToSection(next) else fail("Nothing to read on this page.")
                return@launch
            }
            replaceQueue(section)
            restartAt(section.firstVisible.coerceIn(0, queue.lastIndex))
        }
    }

    /** Re-reads from the top of the page currently on screen (the "→|" button). */
    fun readFromCurrentPage() {
        val src = source ?: return
        val gen = ++generation
        pumpJob?.cancel()
        loadJob?.cancel()
        _state.update { it.copy(isBuffering = true, finished = false, error = null) }
        wantPlaying = true
        player.playWhenReady = true
        loadJob = scope.launch {
            val section = runCatching { src.loadSection(-1) }.getOrNull()
            if (gen != generation) return@launch
            if (section == null || section.sentences.isEmpty()) {
                fail("Nothing to read on this page.")
                return@launch
            }
            replaceQueue(section)
            restartAt(section.firstVisible.coerceIn(0, queue.lastIndex))
        }
    }

    fun stop() {
        stopInternal(keepState = false)
        _state.value = TtsPlayerState()
        appContext.stopService(Intent(appContext, ReadAloudService::class.java))
    }

    /** Called when the reader that feeds sentences goes away. */
    fun detachSource(src: TtsSentenceSource) {
        if (source === src) stop()
    }

    fun play() {
        if (!_state.value.active) return
        wantPlaying = true
        _state.update { it.copy(error = null) }
        if (loadJob?.isActive == true) {
            // A section is still loading; playback starts when it is queued.
            player.playWhenReady = true
            _state.update { it.copy(isBuffering = true) }
            return
        }
        if (queue.isEmpty()) {
            readFromCurrentPage()
            return
        }
        if (_state.value.finished) {
            _state.update { it.copy(finished = false) }
            restartAt(0)
            return
        }
        if (player.mediaItemCount == 0) {
            restartAt(currentIndex)
            return
        }
        if (pumpJob?.isActive != true && playlistBase + player.mediaItemCount <= queue.lastIndex) {
            // A failed synthesis stopped the pump: carry on filling from where it stopped.
            val gen = generation
            pumpJob = scope.launch { pump(gen) }
            if (player.playbackState == Player.STATE_ENDED) _state.update { it.copy(isBuffering = true) }
        }
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
    }

    fun pause() {
        wantPlaying = false
        player.pause()
        _state.update { it.copy(isPlaying = false) }
    }

    fun togglePlayPause() {
        if (wantPlaying) pause() else play()
    }

    fun setSpeed(speed: Float) {
        val s = speed.coerceIn(0.5f, 3.0f)
        player.setPlaybackParameters(PlaybackParameters(s))
        _state.update { it.copy(speed = s) }
    }

    fun setVoice(newVoice: TtsVoice) {
        if (voice?.key == newVoice.key) return
        voice = newVoice
        _state.update { it.copy(voice = newVoice, error = null) }
        // While a section is loading the new voice is simply picked up when it starts.
        if (_state.value.active && queue.isNotEmpty() && loadJob?.isActive != true) restartAt(currentIndex)
    }

    fun nextSentence() = seekToQueueIndex(currentIndex + 1)

    fun previousSentence() = seekToQueueIndex(currentIndex - 1)

    fun nextSection() {
        val cur = queue.getOrNull(currentIndex) ?: return
        val idx = (currentIndex until queue.size).firstOrNull { queue[it].sectionIndex != cur.sectionIndex }
        when {
            idx != null -> seekToQueueIndex(idx)
            nextSectionToLoad >= 0 -> jumpToSection(nextSectionToLoad)
        }
    }

    fun previousSection() {
        val cur = queue.getOrNull(currentIndex) ?: return
        val sectionStart = (0..currentIndex).first { queue[it].sectionIndex == cur.sectionIndex }
        if (currentIndex - sectionStart > 1 || cur.sectionIndex <= 0) {
            seekToQueueIndex(sectionStart)
        } else {
            jumpToSection(cur.sectionIndex - 1)
        }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        sleepJob?.cancel()
        sleepEndOfChapter = false
        if (minutes <= 0) {
            _state.update { it.copy(sleepRemainingMs = 0L, sleepEndOfChapter = false) }
            return
        }
        val endAt = System.currentTimeMillis() + minutes * 60_000L
        sleepJob = scope.launch {
            while (isActive) {
                val remaining = endAt - System.currentTimeMillis()
                if (remaining <= 0L) {
                    pause()
                    _state.update { it.copy(sleepRemainingMs = 0L) }
                    break
                }
                _state.update { it.copy(sleepRemainingMs = remaining, sleepEndOfChapter = false) }
                delay(1_000L)
            }
        }
    }

    fun setSleepTimerEndOfChapter() {
        sleepJob?.cancel()
        sleepEndOfChapter = true
        _state.update { it.copy(sleepEndOfChapter = true, sleepRemainingMs = 0L) }
    }

    fun cancelSleepTimer() = setSleepTimerMinutes(0)

    /** Synthesizes a short sample with [voice] and plays it (voice picker preview). */
    suspend fun synthesizePreview(voice: TtsVoice, text: String): File =
        synthesize(voice, text)

    // ---------------------------------------------------------------- queue / playlist

    private fun replaceQueue(section: TtsSection) {
        queue.clear()
        labels.clear()
        labels[section.sectionIndex] = section.label
        queue.addAll(section.sentences)
        nextSectionToLoad = section.nextIndex
    }

    private fun jumpToSection(sectionIndex: Int) {
        val src = source ?: return
        val gen = ++generation
        pumpJob?.cancel()
        loadJob?.cancel()
        player.stop()
        player.clearMediaItems()
        _state.update { it.copy(isBuffering = true, finished = false) }
        loadJob = scope.launch {
            var index = sectionIndex
            var found: TtsSection? = null
            // Skip sections without text (images, blank pages), up to a sane limit.
            for (attempt in 0 until 12) {
                if (index < 0) break
                val loaded = runCatching { src.loadSection(index) }.getOrNull()
                if (gen != generation) return@launch
                if (loaded != null && loaded.sentences.isNotEmpty()) {
                    found = loaded
                    break
                }
                index = loaded?.nextIndex ?: -1
            }
            if (found == null) {
                finish()
                return@launch
            }
            replaceQueue(found)
            restartAt(0)
        }
    }

    private fun seekToQueueIndex(index: Int) {
        if (queue.isEmpty()) return
        if (index < 0) {
            jumpToSection(((queue.firstOrNull()?.sectionIndex ?: 0) - 1).coerceAtLeast(0))
            return
        }
        if (index >= queue.size) {
            if (nextSectionToLoad >= 0) jumpToSection(nextSectionToLoad)
            return
        }
        val inPlaylist = index - playlistBase
        if (inPlaylist in 0 until player.mediaItemCount) {
            player.seekTo(inPlaylist, 0L)
            if (wantPlaying) player.play()
        } else {
            restartAt(index)
        }
    }

    private fun restartAt(index: Int) {
        val gen = ++generation
        pumpJob?.cancel()
        player.stop()
        player.clearMediaItems()
        // Items start as soon as they are added when the user wants playback; the pump never
        // calls play() itself, so a pause from the notification or headphones sticks.
        player.playWhenReady = wantPlaying
        playlistBase = index
        currentIndex = index
        publishCurrent(index, notifySource = true)
        _state.update { it.copy(isBuffering = true, finished = false, error = null) }
        pumpJob = scope.launch { pump(gen) }
    }

    /** Keeps the playlist a few synthesized sentences ahead of playback. */
    private suspend fun pump(gen: Int) {
        val v = voice ?: return
        var next = playlistBase + player.mediaItemCount
        while (scope.isActive && gen == generation) {
            if (queue.size - next < LOAD_AHEAD_SENTENCES) maybeLoadMore()
            if (next >= queue.size) {
                val loading = loadMoreJob
                if (loading != null && loading.isActive) {
                    loading.join()
                    continue
                }
                if (nextSectionToLoad >= 0 && source != null) {
                    maybeLoadMore()
                    continue
                }
                return // end of book: the player ends after the last item
            }
            if (next - currentIndex > PREFETCH_SENTENCES) {
                progress.first { next - currentIndex <= PREFETCH_SENTENCES || gen != generation }
                continue
            }
            val sentence = queue[next]
            val file = try {
                synthesizeWithRetry(v, sentence.text)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (gen == generation) fail("Could not read aloud with ${v.displayName}: ${e.message ?: "TTS error"}")
                return
            }
            if (gen != generation) return
            val wasEnded = player.playbackState == Player.STATE_ENDED
            player.addMediaItem(mediaItem(next, sentence, file))
            if (player.playbackState == Player.STATE_IDLE) {
                player.prepare()
            } else if (wasEnded) {
                player.seekTo(player.mediaItemCount - 1, 0L)
            }
            next++
        }
    }

    private fun maybeLoadMore() {
        val src = source ?: return
        if (nextSectionToLoad < 0) return
        if (loadMoreJob?.isActive == true) return
        val target = nextSectionToLoad
        val gen = generation
        loadMoreJob = scope.launch {
            var index = target
            var failures = 0
            for (attempt in 0 until 16) {
                if (index < 0) break
                val section = runCatching { src.loadSection(index) }.getOrNull()
                if (gen != generation) return@launch
                if (section == null) {
                    // The reader may be busy or throttled (screen off): retry a few times before
                    // giving up; the queued sentences keep playing meanwhile.
                    failures++
                    if (failures >= 4 || source !== src) {
                        nextSectionToLoad = -1
                        return@launch
                    }
                    delay(3_000L)
                    continue
                }
                labels[section.sectionIndex] = section.label
                if (section.sentences.isNotEmpty()) {
                    queue.addAll(section.sentences)
                    nextSectionToLoad = section.nextIndex
                    return@launch
                }
                index = section.nextIndex
                nextSectionToLoad = index
            }
        }
    }

    private fun mediaItem(queueIndex: Int, sentence: TtsSentence, file: File): MediaItem {
        val session = info
        val label = labels[sentence.sectionIndex].orEmpty()
        return MediaItem.Builder()
            .setMediaId("tts:$queueIndex")
            .setUri(Uri.fromFile(file))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(session?.bookTitle ?: "Read aloud")
                    .setArtist(listOfNotNull(label.ifBlank { null }, voice?.displayName).joinToString(" · "))
                    .setAlbumTitle(session?.bookTitle)
                    .setArtworkUri(session?.coverUri?.let(Uri::parse))
                    .build()
            )
            .build()
    }

    private fun publishCurrent(index: Int, notifySource: Boolean) {
        val sentence = queue.getOrNull(index) ?: return
        val sectionIdx = sentence.sectionIndex
        var first = index
        while (first > 0 && queue[first - 1].sectionIndex == sectionIdx) first--
        var last = index
        while (last < queue.lastIndex && queue[last + 1].sectionIndex == sectionIdx) last++
        _state.update {
            it.copy(
                current = sentence,
                previousText = queue.getOrNull(index - 1)?.text,
                nextText = queue.getOrNull(index + 1)?.text,
                sectionLabel = labels[sectionIdx].orEmpty(),
                sentenceInSection = index - first,
                sentencesInSection = last - first + 1,
            )
        }
        if (notifySource) source?.onSentenceStarted(sentence)
    }

    private fun onPlaylistPosition() {
        if (player.mediaItemCount == 0) return
        val index = playlistBase + player.currentMediaItemIndex
        if (index == currentIndex && _state.value.current == queue.getOrNull(index)) return
        val previous = queue.getOrNull(currentIndex)
        currentIndex = index
        publishCurrent(index, notifySource = true)
        progress.value = progress.value + 1

        val now = queue.getOrNull(index)
        if (sleepEndOfChapter && previous != null && now != null && previous.sectionIndex != now.sectionIndex) {
            sleepEndOfChapter = false
            _state.update { it.copy(sleepEndOfChapter = false) }
            pause()
        }
        // Keep the playlist short: drop items well behind the current one.
        val behind = player.currentMediaItemIndex
        if (behind > 8) {
            player.removeMediaItems(0, behind - 2)
            playlistBase += behind - 2
        }
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            onPlaylistPosition()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying || (wantPlaying && it.isBuffering)) }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // Pauses from the notification, a headset, unplugged headphones or permanent focus
            // loss bypass pause(); keep the intent in sync so nothing restarts audio later.
            wantPlaying = playWhenReady
            _state.update { it.copy(isPlaying = player.isPlaying || (playWhenReady && it.isBuffering)) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_READY -> _state.update { it.copy(isBuffering = false, isPlaying = player.isPlaying) }
                Player.STATE_BUFFERING -> _state.update { it.copy(isBuffering = true) }
                Player.STATE_ENDED -> {
                    val lastQueued = playlistBase + player.mediaItemCount - 1
                    val moreComing = lastQueued < queue.lastIndex || nextSectionToLoad >= 0 || loadMoreJob?.isActive == true
                    if (moreComing && pumpJob?.isActive == true) {
                        _state.update { it.copy(isBuffering = true) }
                    } else if (!moreComing) {
                        finish()
                    }
                }
                Player.STATE_IDLE -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            fail(error.localizedMessage ?: "Playback error")
        }
    }

    private fun finish() {
        wantPlaying = false
        player.pause()
        _state.update { it.copy(isPlaying = false, isBuffering = false, finished = true) }
    }

    private fun fail(message: String) {
        wantPlaying = false
        player.pause()
        _state.update { it.copy(isPlaying = false, isBuffering = false, error = message) }
    }

    private fun stopInternal(keepState: Boolean) {
        generation++
        pumpJob?.cancel()
        loadJob?.cancel()
        loadMoreJob?.cancel()
        sleepJob?.cancel()
        sleepEndOfChapter = false
        wantPlaying = false
        player.pause()
        player.stop()
        player.clearMediaItems()
        queue.clear()
        labels.clear()
        nextSectionToLoad = -1
        currentIndex = 0
        playlistBase = 0
        source = null
        if (!keepState) info = null
    }

    private fun startService() {
        runCatching {
            appContext.startService(Intent(appContext, ReadAloudService::class.java))
        }.onFailure { Log.w(TAG, "Could not start read-aloud service", it) }
    }

    // ---------------------------------------------------------------- synthesis

    private suspend fun synthesizeWithRetry(v: TtsVoice, text: String): File {
        return try {
            synthesize(v, text)
        } catch (ce: CancellationException) {
            throw ce
        } catch (first: Exception) {
            Log.w(TAG, "TTS synthesis failed once, retrying", first)
            delay(600L)
            synthesize(v, text)
        }
    }

    private suspend fun synthesize(v: TtsVoice, text: String): File {
        val engine = engines.forEngine(v.engine)
        val file = File(cacheDir, "${sha1("${v.key}\u0000$text")}.${engine.fileExtension}")
        if (file.isFile && file.length() > 0L) return file
        engine.synthesize(text, v, file)
        if (!file.isFile || file.length() == 0L) throw IllegalStateException("empty audio")
        return file
    }

    private fun pruneCache() {
        scope.launch {
            withContext(Dispatchers.IO) {
                val files = cacheDir.listFiles()?.filter { it.isFile }.orEmpty()
                var total = files.sumOf { it.length() }
                if (total <= CACHE_MAX_BYTES) return@withContext
                for (f in files.sortedBy { it.lastModified() }) {
                    if (total <= CACHE_TRIM_TO_BYTES) break
                    total -= f.length()
                    f.delete()
                }
            }
        }
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val TAG = "TtsReadAloudPlayer"
        private const val PREFETCH_SENTENCES = 4
        private const val LOAD_AHEAD_SENTENCES = 12
        private const val CACHE_MAX_BYTES = 200L * 1024 * 1024
        private const val CACHE_TRIM_TO_BYTES = 120L * 1024 * 1024
    }
}
