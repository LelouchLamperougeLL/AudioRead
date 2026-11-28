package com.audioread.app.playback

import android.os.Bundle
import androidx.media3.session.SessionCommand

object PlaybackCustomCommands {
    const val ACTION_SET_SLEEP_TIMER = "com.audioread.app.action.SET_SLEEP_TIMER"
    const val ACTION_SET_SLEEP_END_OF_CHAPTER = "com.audioread.app.action.SET_SLEEP_END_OF_CHAPTER"
    const val ACTION_EXTEND_SLEEP_TIMER = "com.audioread.app.action.EXTEND_SLEEP_TIMER"
    const val ACTION_CANCEL_SLEEP_TIMER = "com.audioread.app.action.CANCEL_SLEEP_TIMER"
    const val ACTION_LOAD_BOOK_CONTEXT = "com.audioread.app.action.LOAD_BOOK_CONTEXT"

    const val EXTRA_BOOK_ID = "extra_book_id"
    const val EXTRA_AUDIO_KEY = "extra_audio_key"
    const val EXTRA_MINUTES = "extra_minutes"
    const val EXTRA_SLEEP_REMAINING_MS = "extra_sleep_remaining_ms"
    const val EXTRA_SLEEP_END_OF_CHAPTER = "extra_sleep_end_of_chapter"
    const val EXTRA_MEDIA_COVER_PATH = "extra_media_cover_path"

    val CMD_SET_SLEEP_TIMER = SessionCommand(ACTION_SET_SLEEP_TIMER, Bundle.EMPTY)
    val CMD_SET_SLEEP_END_OF_CHAPTER = SessionCommand(ACTION_SET_SLEEP_END_OF_CHAPTER, Bundle.EMPTY)
    val CMD_EXTEND_SLEEP_TIMER = SessionCommand(ACTION_EXTEND_SLEEP_TIMER, Bundle.EMPTY)
    val CMD_CANCEL_SLEEP_TIMER = SessionCommand(ACTION_CANCEL_SLEEP_TIMER, Bundle.EMPTY)
    val CMD_LOAD_BOOK_CONTEXT = SessionCommand(ACTION_LOAD_BOOK_CONTEXT, Bundle.EMPTY)
}
