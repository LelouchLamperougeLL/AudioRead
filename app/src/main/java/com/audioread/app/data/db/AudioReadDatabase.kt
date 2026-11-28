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
        ChapterLinkEntity::class,
        HighlightEntity::class,
        BookmarkEntity::class,
        VocabularyEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class AudioReadDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun bookMediaFileDao(): BookMediaFileDao
    abstract fun audioChapterDao(): AudioChapterDao
    abstract fun chapterLinkDao(): ChapterLinkDao
    abstract fun highlightDao(): HighlightDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun vocabularyDao(): VocabularyDao

    companion object {
        @Volatile
        private var instance: AudioReadDatabase? = null

        fun getInstance(context: Context): AudioReadDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AudioReadDatabase::class.java,
                    "audioread.db"
                ).addMigrations(*ALL_MIGRATIONS)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
