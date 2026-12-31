package com.scarletia.folio.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.scarletia.folio.data.local.entity.BookSourceEntity
import com.scarletia.folio.data.local.entity.DownloadTaskEntity
import com.scarletia.folio.data.local.entity.MangaChapterEntity
import com.scarletia.folio.data.local.entity.ReadingProgressEntity
import com.scarletia.folio.data.local.entity.TranslationCacheEntity
import com.scarletia.folio.data.local.entity.VolumeEntity
import com.scarletia.folio.data.local.entity.WorkEntity
import com.scarletia.folio.domain.model.DownloadStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkDao {
    @Query("SELECT * FROM works WHERE isFavorite = 1 ORDER BY updatedAt DESC")
    fun observeFavorites(): Flow<List<WorkEntity>>

    @Query("SELECT * FROM works WHERE id = :id")
    suspend fun get(id: String): WorkEntity?

    @Query("SELECT * FROM works WHERE id = :id")
    fun observe(id: String): Flow<WorkEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WorkEntity)

    @Query("DELETE FROM works WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface VolumeDao {
    @Query("SELECT * FROM volumes WHERE workId = :workId ORDER BY sortOrder ASC")
    fun observe(workId: String): Flow<List<VolumeEntity>>

    @Query("SELECT * FROM volumes WHERE workId = :workId ORDER BY sortOrder ASC")
    suspend fun list(workId: String): List<VolumeEntity>

    @Query("SELECT * FROM volumes WHERE id = :id")
    suspend fun get(id: String): VolumeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<VolumeEntity>)

    @Update
    suspend fun update(item: VolumeEntity)
}

@Dao
interface MangaChapterDao {
    @Query("SELECT * FROM manga_chapters WHERE workId = :workId ORDER BY sortOrder ASC")
    fun observe(workId: String): Flow<List<MangaChapterEntity>>

    @Query("SELECT * FROM manga_chapters WHERE workId = :workId ORDER BY sortOrder ASC")
    suspend fun list(workId: String): List<MangaChapterEntity>

    @Query("SELECT * FROM manga_chapters WHERE id = :id")
    suspend fun get(id: String): MangaChapterEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MangaChapterEntity>)

    @Update
    suspend fun update(item: MangaChapterEntity)
}

@Dao
interface BookSourceDao {
    @Query("SELECT * FROM book_sources ORDER BY priority DESC, name ASC")
    fun observe(): Flow<List<BookSourceEntity>>

    @Query("SELECT * FROM book_sources")
    suspend fun list(): List<BookSourceEntity>

    @Query("SELECT * FROM book_sources WHERE id = :id")
    suspend fun get(id: String): BookSourceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: BookSourceEntity)

    @Query("DELETE FROM book_sources WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface DownloadTaskDao {
    @Query("SELECT * FROM download_tasks ORDER BY createdAt ASC")
    fun observe(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks")
    suspend fun list(): List<DownloadTaskEntity>

    @Query("SELECT * FROM download_tasks WHERE id = :id")
    suspend fun get(id: String): DownloadTaskEntity?

    @Query("SELECT * FROM download_tasks WHERE taskKey = :taskKey LIMIT 1")
    suspend fun getByKey(taskKey: String): DownloadTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DownloadTaskEntity)

    @Query("DELETE FROM download_tasks WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE download_tasks SET status = :to WHERE status = :from")
    suspend fun resetStatus(from: DownloadStatus, to: DownloadStatus)
}

@Dao
interface TranslationCacheDao {
    @Query("SELECT * FROM translation_cache WHERE `key` = :key")
    suspend fun get(key: String): TranslationCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TranslationCacheEntity)
}

@Dao
interface ReadingProgressDao {
    @Query("SELECT * FROM reading_progress WHERE id = :id")
    suspend fun get(id: String): ReadingProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ReadingProgressEntity)
}
