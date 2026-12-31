package com.scarletia.folio.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.scarletia.folio.data.local.dao.BookSourceDao
import com.scarletia.folio.data.local.dao.DownloadTaskDao
import com.scarletia.folio.data.local.dao.MangaChapterDao
import com.scarletia.folio.data.local.dao.ReadingProgressDao
import com.scarletia.folio.data.local.dao.TranslationCacheDao
import com.scarletia.folio.data.local.dao.VolumeDao
import com.scarletia.folio.data.local.dao.WorkDao
import com.scarletia.folio.data.local.entity.BookSourceEntity
import com.scarletia.folio.data.local.entity.DownloadTaskEntity
import com.scarletia.folio.data.local.entity.MangaChapterEntity
import com.scarletia.folio.data.local.entity.ReadingProgressEntity
import com.scarletia.folio.data.local.entity.TranslationCacheEntity
import com.scarletia.folio.data.local.entity.VolumeEntity
import com.scarletia.folio.data.local.entity.WorkEntity

@Database(
    entities = [
        WorkEntity::class,
        VolumeEntity::class,
        MangaChapterEntity::class,
        BookSourceEntity::class,
        DownloadTaskEntity::class,
        TranslationCacheEntity::class,
        ReadingProgressEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun workDao(): WorkDao
    abstract fun volumeDao(): VolumeDao
    abstract fun chapterDao(): MangaChapterDao
    abstract fun sourceDao(): BookSourceDao
    abstract fun downloadDao(): DownloadTaskDao
    abstract fun translationDao(): TranslationCacheDao
    abstract fun progressDao(): ReadingProgressDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "scarletia-folio.db")
                .fallbackToDestructiveMigration()
                .build()

        fun inMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }
}
