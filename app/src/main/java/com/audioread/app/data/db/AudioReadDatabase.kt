package com.audioread.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        BookEntity::class,
        BookMediaFileEntity::class,
        AudioChapterEntity::class,
        ChapterLinkEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class AudioReadDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun bookMediaFileDao(): BookMediaFileDao
    abstract fun audioChapterDao(): AudioChapterDao
    abstract fun chapterLinkDao(): ChapterLinkDao

    companion object {
        @Volatile
        private var instance: AudioReadDatabase? = null

        fun getInstance(context: Context): AudioReadDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AudioReadDatabase::class.java,
                    "audioread.db"
                ).build().also { instance = it }
            }
        }
    }
}
