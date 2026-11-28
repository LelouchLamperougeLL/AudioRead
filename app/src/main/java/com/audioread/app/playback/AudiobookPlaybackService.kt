package com.audioread.app.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.audioread.app.AudioReadApp
import com.audioread.app.MainActivity
import com.audioread.app.data.db.AudioChapterEntity
import com.audioread.app.data.parser.CoverArtUtils
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AudiobookPlaybackService : MediaSessionService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var player: ExoPlayer? = null
    private var mediaSession: MediaSession? = null

    private val monoProcessor = MonoDownmixAudioProcessor()
    private val waveformProcessor = AudioWaveformProcessor()
    private val voiceEffectsEngine = VoiceAudioEffectsEngine()
    private var shakeDetector: ShakeSleepDetector? = null

    private var activeBookId: String? = null
    private var activeAudioKey: String? = null
    private var activeChapters: List<AudioChapterEntity> = emptyList()
    private var activeMediaCoverPath: String? = null

    private var progressJob: Job? = null
    private var prefsJob: Job? = null
    private var sleepJob: Job? = null
    private var sleepRemainingMs: Long = 0L
    private var sleepEndOfChapter: Boolean = false

    private var autoRewindSeconds: Int = 2
    private var customSeekBackMs: Long = 20_000L
    private var customSeekForwardMs: Long = 30_000L
    private var shakeToExtendSleep: Boolean = true
    private var lastPauseElapsedMs: Long = 0L
    private var suppressAutoRewindOnce: Boolean = false

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val container = (application as AudioReadApp).container

        shakeDetector = ShakeSleepDetector(this) {
            if (sleepRemainingMs > 0L || sleepEndOfChapter) {
                extendSleepTimer(10)
            }
        }

        val okHttpFactory = OkHttpDataSource.Factory(container.authOkHttpClient)
        val dataSourceFactory = DefaultDataSource.Factory(this, okHttpFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(monoProcessor, waveformProcessor))
                    .build()
            }
        }

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 30_000,
                /* maxBufferMs = */ 120_000,
                /* bufferForPlaybackMs = */ 1_500,
                /* bufferForPlaybackAfterRebufferMs = */ 4_000
            )
            .build()

        val exoPlayer = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(customSeekBackMs)
            .setSeekForwardIncrementMs(customSeekForwardMs)
            .build()

        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    startProgressPersistence()
                } else {
                    AudioWaveformBus.resetToIdle()
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (playWhenReady) {
                    maybeApplyAutoRewindOnResume(exoPlayer)
                } else {
                    lastPauseElapsedMs = SystemClock.elapsedRealtime()
                    persistProgressNow()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && exoPlayer.mediaItemCount > 1 && exoPlayer.duration > 0L) {
                    persistProgressNow()
                }
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                voiceEffectsEngine.attachToSession(audioSessionId)
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                val artBytes = mediaMetadata.artworkData ?: return
                val bId = activeBookId ?: return
                val aKey = activeAudioKey ?: return
                if (!CoverArtUtils.looksLikeValidImage(artBytes)) return
                serviceScope.launch {
                    val saved = container.libraryRepository.saveEmbeddedMediaCover(bId, aKey, artBytes)
                    if (!saved.isNullOrBlank() && activeBookId == bId && activeAudioKey == aKey) {
                        activeMediaCoverPath = saved
                        broadcastSleepExtras()
                    }
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                persistProgressNow()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    persistProgressNow()
                }
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                persistProgressNow()
            }

            override fun onPlayerError(error: PlaybackException) {
                persistProgressNow()
            }
        })

        player = exoPlayer
        if (exoPlayer.audioSessionId > 0) {
            voiceEffectsEngine.attachToSession(exoPlayer.audioSessionId)
        }

        observePreferences(container)

        val sessionPlayer = object : ForwardingPlayer(exoPlayer) {
            override fun getSeekBackIncrement(): Long = customSeekBackMs
            override fun getSeekForwardIncrement(): Long = customSeekForwardMs

            override fun getAvailableCommands(): Player.Commands {
                val base = super.getAvailableCommands()
                return if (activeChapters.isNotEmpty()) {
                    base.buildUpon()
                        .addAll(
                            Player.COMMAND_SEEK_TO_PREVIOUS,
                            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                            Player.COMMAND_SEEK_TO_NEXT,
                            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
                        )
                        .build()
                } else {
                    base
                }
            }

            override fun isCommandAvailable(command: Int): Boolean {
                if (activeChapters.isNotEmpty() && (
                        command == Player.COMMAND_SEEK_TO_PREVIOUS ||
                            command == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM ||
                            command == Player.COMMAND_SEEK_TO_NEXT ||
                            command == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
                        )
                ) {
                    return true
                }
                return super.isCommandAvailable(command)
            }

            override fun seekBack() {
                val target = (wrappedPlayer.currentPosition - customSeekBackMs).coerceAtLeast(0L)
                wrappedPlayer.seekTo(target)
            }

            override fun seekForward() {
                val dur = wrappedPlayer.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: Long.MAX_VALUE
                val target = (wrappedPlayer.currentPosition + customSeekForwardMs).coerceAtMost(dur)
                wrappedPlayer.seekTo(target)
            }

            override fun seekToPrevious() = navigateChapter(isNext = false) { super.seekToPrevious() }
            override fun seekToPreviousMediaItem() = navigateChapter(isNext = false) { super.seekToPreviousMediaItem() }
            override fun seekToNext() = navigateChapter(isNext = true) { super.seekToNext() }
            override fun seekToNextMediaItem() = navigateChapter(isNext = true) { super.seekToNextMediaItem() }

            private inline fun navigateChapter(isNext: Boolean, fallback: () -> Unit) {
                val chapters = activeChapters
                if (chapters.isEmpty()) {
                    fallback()
                    return
                }
                val target = resolveChapterNavigationTarget(
                    chapters = chapters,
                    currentTrackIndex = wrappedPlayer.currentMediaItemIndex.coerceAtLeast(0),
                    currentPositionMs = wrappedPlayer.currentPosition.coerceAtLeast(0L),
                    isNext = isNext
                ) ?: return
                wrappedPlayer.seekTo(target.first, target.second)
            }
        }

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, sessionPlayer)
            .setSessionActivity(sessionActivity)
            .setCallback(SessionCallback())
            .build()
    }

    @OptIn(UnstableApi::class)
    private fun observePreferences(container: com.audioread.app.AppContainer) {
        prefsJob?.cancel()
        prefsJob = serviceScope.launch {
            container.preferencesRepository.preferences.collect { prefs ->
                autoRewindSeconds = prefs.autoRewindSeconds
                customSeekBackMs = prefs.skipBackSeconds * 1000L
                customSeekForwardMs = prefs.skipForwardSeconds * 1000L
                shakeToExtendSleep = prefs.shakeToExtendSleep
                monoProcessor.enabled = prefs.monoMixdownEnabled
                player?.skipSilenceEnabled = prefs.skipSilenceEnabled
                voiceEffectsEngine.applyConfig(prefs.toVoiceAudioConfig())
                updateShakeDetectorState()
            }
        }
    }

    private fun maybeApplyAutoRewindOnResume(exoPlayer: ExoPlayer) {
        if (suppressAutoRewindOnce) {
            suppressAutoRewindOnce = false
            lastPauseElapsedMs = 0L
            return
        }
        val pausedAt = lastPauseElapsedMs
        lastPauseElapsedMs = 0L
        if (pausedAt <= 0L || autoRewindSeconds <= 0) return

        val elapsedSincePause = SystemClock.elapsedRealtime() - pausedAt
        if (elapsedSincePause < 2_000L) return

        val rewindMs = autoRewindSeconds * 1000L
        val currentPos = exoPlayer.currentPosition
        val currentChapter = findChapterAt(exoPlayer.currentMediaItemIndex, currentPos)
        val floorMs = currentChapter?.startMs?.takeIf { it <= currentPos } ?: 0L
        val target = (currentPos - rewindMs).coerceAtLeast(floorMs)
        if (target < currentPos) {
            exoPlayer.seekTo(target)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onDestroy() {
        persistProgressNow()
        progressJob?.cancel()
        prefsJob?.cancel()
        sleepJob?.cancel()
        shakeDetector?.release()
        shakeDetector = null
        AudioWaveformBus.resetToIdle()
        voiceEffectsEngine.release()
        mediaSession?.release()
        mediaSession = null
        player?.release()
        player = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startProgressPersistence() {
        if (progressJob?.isActive == true) return
        progressJob = serviceScope.launch {
            while (isActive) {
                val p = player
                if (p != null && p.isPlaying) {
                    persistProgressNow()
                }
                delay(10_000L)
            }
        }
    }

    private fun persistProgressNow() {
        val bookId = activeBookId ?: return
        val audioKey = activeAudioKey
        val p = player ?: return
        val trackIndex = p.currentMediaItemIndex.coerceAtLeast(0)
        val posMs = p.currentPosition.coerceAtLeast(0L)
        val durMs = p.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L
        val speed = p.playbackParameters.speed
        val isMultiTrack = p.mediaItemCount > 1

        val container = (application as AudioReadApp).container
        container.appScope.launch {
            container.libraryRepository.updateAudioProgress(
                bookId = bookId,
                trackIndex = trackIndex,
                positionMs = posMs,
                durationMs = durMs,
                speed = speed
            )
            if (isMultiTrack && !audioKey.isNullOrBlank() && durMs > 0L) {
                container.libraryRepository.updateMultiFileTrackDuration(
                    bookId = bookId,
                    audioKey = audioKey,
                    trackIndex = trackIndex,
                    durationMs = durMs
                )
            }
        }
    }

    private fun startCountdownSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            player?.volume = 1.0f
            clearSleepState()
            return
        }
        player?.volume = 1.0f
        sleepEndOfChapter = false
        sleepRemainingMs = minutes.toLong() * 60_000L
        broadcastSleepExtras()
        updateShakeDetectorState()

        sleepJob = serviceScope.launch {
            while (isActive && sleepRemainingMs > 0L) {
                val stepMs = if (sleepRemainingMs <= 5_500L) 250L else 1_000L
                if (sleepRemainingMs <= 5_000L) {
                    val p = player
                    if (p != null && p.isPlaying) {
                        val fraction = (sleepRemainingMs.toFloat() / 5_000f).coerceIn(0.05f, 1f)
                        p.volume = fraction
                    }
                }
                delay(stepMs)
                sleepRemainingMs = (sleepRemainingMs - stepMs).coerceAtLeast(0L)
                broadcastSleepExtras()
                updateShakeDetectorState()
            }
            triggerSleepPause()
        }
    }

    private fun startEndOfChapterSleepTimer() {
        sleepJob?.cancel()
        val p = player ?: return
        p.volume = 1.0f
        val startTrack = p.currentMediaItemIndex.coerceAtLeast(0)
        val startPos = p.currentPosition.coerceAtLeast(0L)
        val startChapterIndex = findChapterAt(startTrack, startPos)?.chapterIndex

        sleepEndOfChapter = true
        val initialRawRem = computeCurrentChapterRemainingMs(
            chapters = activeChapters,
            currentTrackIndex = startTrack,
            currentPositionMs = startPos,
            currentTrackDurationMs = p.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L
        )
        val initialSpeed = p.playbackParameters.speed.coerceIn(0.5f, 3.0f)
        sleepRemainingMs = if (initialRawRem > 0L) {
            (initialRawRem.toDouble() / initialSpeed.toDouble()).toLong()
        } else {
            0L
        }
        broadcastSleepExtras()
        updateShakeDetectorState()

        sleepJob = serviceScope.launch {
            while (isActive) {
                val curPlayer = player ?: break
                val track = curPlayer.currentMediaItemIndex.coerceAtLeast(0)
                val pos = curPlayer.currentPosition.coerceAtLeast(0L)
                val curChapterIdx = findChapterAt(track, pos)?.chapterIndex

                val changedChapter = track != startTrack ||
                    (startChapterIndex != null && curChapterIdx != null && curChapterIdx != startChapterIndex)
                if (changedChapter) {
                    triggerSleepPause()
                    break
                }

                val rawRem = computeCurrentChapterRemainingMs(
                    chapters = activeChapters,
                    currentTrackIndex = track,
                    currentPositionMs = pos,
                    currentTrackDurationMs = curPlayer.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L
                )
                val speed = curPlayer.playbackParameters.speed.coerceIn(0.5f, 3.0f)
                val wallRem = if (rawRem > 0L) (rawRem.toDouble() / speed.toDouble()).toLong() else 0L

                if (rawRem > 0L) {
                    sleepRemainingMs = wallRem
                    broadcastSleepExtras()
                    updateShakeDetectorState()

                    if (wallRem <= 5_000L && curPlayer.isPlaying) {
                        curPlayer.volume = (wallRem.toFloat() / 5_000f).coerceIn(0.05f, 1f)
                    } else if (curPlayer.volume < 0.99f) {
                        curPlayer.volume = 1.0f
                    }
                    if (wallRem <= 350L && curPlayer.isPlaying) {
                        triggerSleepPause()
                        break
                    }
                }
                delay(if (wallRem in 1L..5_500L) 250L else 500L)
            }
        }
    }

    private fun extendSleepTimer(addMinutes: Int) {
        val currentMins = if (sleepEndOfChapter) 0 else ((sleepRemainingMs + 59_999L) / 60_000L).toInt()
        val nextMins = (currentMins + addMinutes).coerceAtLeast(addMinutes)
        startCountdownSleepTimer(nextMins)
    }

    private fun triggerSleepPause() {
        val p = player
        if (p != null) {
            if (p.isPlaying) {
                suppressAutoRewindOnce = true
                p.pause()
                val rewindTo = (p.currentPosition - 5_000L).coerceAtLeast(0L)
                p.seekTo(rewindTo)
            }
            p.volume = 1.0f
        }
        clearSleepState()
        persistProgressNow()
    }

    private fun cancelSleepTimer() {
        sleepJob?.cancel()
        player?.volume = 1.0f
        clearSleepState()
    }

    private fun clearSleepState() {
        sleepRemainingMs = 0L
        sleepEndOfChapter = false
        broadcastSleepExtras()
        updateShakeDetectorState()
    }

    private fun updateShakeDetectorState() {
        val shouldMonitor = shakeToExtendSleep && (sleepRemainingMs in 1L..45_000L)
        shakeDetector?.setMonitoring(shouldMonitor)
    }

    private fun broadcastSleepExtras() {
        val bundle = Bundle().apply {
            putLong(PlaybackCustomCommands.EXTRA_SLEEP_REMAINING_MS, sleepRemainingMs)
            putBoolean(PlaybackCustomCommands.EXTRA_SLEEP_END_OF_CHAPTER, sleepEndOfChapter)
            activeMediaCoverPath?.let { putString(PlaybackCustomCommands.EXTRA_MEDIA_COVER_PATH, it) }
        }
        mediaSession?.setSessionExtras(bundle)
    }

    private fun findChapterAt(trackIndex: Int, positionMs: Long): AudioChapterEntity? {
        if (activeChapters.isEmpty()) return null
        val trackChapters = activeChapters.filter { it.trackIndex == trackIndex }
        if (trackChapters.isEmpty()) return null
        return trackChapters.lastOrNull { it.startMs <= positionMs } ?: trackChapters.first()
    }

    private inner class SessionCallback : MediaSession.Callback {

        @OptIn(UnstableApi::class)
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val baseCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                .buildUpon()
                .add(PlaybackCustomCommands.CMD_SET_SLEEP_TIMER)
                .add(PlaybackCustomCommands.CMD_SET_SLEEP_END_OF_CHAPTER)
                .add(PlaybackCustomCommands.CMD_EXTEND_SLEEP_TIMER)
                .add(PlaybackCustomCommands.CMD_CANCEL_SLEEP_TIMER)
                .add(PlaybackCustomCommands.CMD_LOAD_BOOK_CONTEXT)
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(baseCommands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                PlaybackCustomCommands.ACTION_LOAD_BOOK_CONTEXT -> {
                    val bookId = args.getString(PlaybackCustomCommands.EXTRA_BOOK_ID)
                    val audioKey = args.getString(PlaybackCustomCommands.EXTRA_AUDIO_KEY)
                    if (!activeBookId.isNullOrBlank() && activeBookId != bookId) {
                        persistProgressNow()
                    }
                    activeBookId = bookId
                    activeAudioKey = audioKey
                    activeMediaCoverPath = if (!bookId.isNullOrBlank() && !audioKey.isNullOrBlank()) {
                        (application as AudioReadApp).container.libraryRepository.getCachedMediaCoverPath(bookId, audioKey)
                    } else null
                    broadcastSleepExtras()
                    if (!bookId.isNullOrBlank() && !audioKey.isNullOrBlank()) {
                        val container = (application as AudioReadApp).container
                        serviceScope.launch(Dispatchers.IO) {
                            activeChapters = container.database.audioChapterDao()
                                .getChapters(bookId, audioKey)
                        }
                    } else {
                        activeChapters = emptyList()
                    }
                }
                PlaybackCustomCommands.ACTION_SET_SLEEP_TIMER -> {
                    val minutes = args.getInt(PlaybackCustomCommands.EXTRA_MINUTES, 0)
                    startCountdownSleepTimer(minutes)
                }
                PlaybackCustomCommands.ACTION_SET_SLEEP_END_OF_CHAPTER -> {
                    startEndOfChapterSleepTimer()
                }
                PlaybackCustomCommands.ACTION_EXTEND_SLEEP_TIMER -> {
                    val addMins = args.getInt(PlaybackCustomCommands.EXTRA_MINUTES, 10)
                    extendSleepTimer(addMins)
                }
                PlaybackCustomCommands.ACTION_CANCEL_SLEEP_TIMER -> {
                    cancelSleepTimer()
                }
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }
}
