package com.audioread.app.readaloud

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.audioread.app.AudioReadApp
import com.audioread.app.MainActivity

/**
 * Hosts the text-to-speech player in a media session so read-aloud keeps going with the
 * screen off and shows lock-screen / notification controls. The player itself is owned by
 * [TtsReadAloudPlayer] (app singleton); this service only exposes it.
 *
 * The app drives the player directly (no MediaController connects), so the session is added
 * to the service explicitly: that is what makes Media3 post the media notification and move
 * the service to the foreground while it plays.
 */
class ReadAloudService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = (application as AudioReadApp).container.ttsReadAloudPlayer.player
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            1,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val session = MediaSession.Builder(this, player)
            .setId(SESSION_ID)
            .setSessionActivity(sessionActivity)
            .build()
        mediaSession = session
        addSession(session)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            removeSession(this)
            release()
            mediaSession = null
        }
        super.onDestroy()
    }

    companion object {
        const val SESSION_ID = "audioread-read-aloud"
    }
}
