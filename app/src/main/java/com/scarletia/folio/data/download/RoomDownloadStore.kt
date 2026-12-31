package com.scarletia.folio.data.download

import com.scarletia.folio.data.local.dao.DownloadTaskDao
import com.scarletia.folio.data.local.entity.DownloadTaskEntity
import com.scarletia.folio.domain.model.DownloadStatus
import kotlinx.coroutines.runBlocking

class RoomDownloadStore(private val dao: DownloadTaskDao) : DownloadTaskStore {
    override fun upsert(task: DownloadTaskRecord) {
        runBlocking { dao.upsert(task.toEntity()) }
    }

    override fun get(id: String): DownloadTaskRecord? = runBlocking { dao.get(id)?.toRecord() }

    override fun getByKey(taskKey: String): DownloadTaskRecord? = runBlocking { dao.getByKey(taskKey)?.toRecord() }

    override fun all(): List<DownloadTaskRecord> = runBlocking { dao.list().map { it.toRecord() } }

    override fun delete(id: String) {
        runBlocking { dao.delete(id) }
    }
}

fun DownloadTaskRecord.toEntity() = DownloadTaskEntity(
    id, taskKey, workId, targetType, targetId, displayName, url, sourceId, format, category, status,
    downloadedBytes, totalBytes, tempPath, finalPath, etag, lastModified, expectedSha256, retryCount,
    errorCode, errorMessage, createdAt, updatedAt,
)

fun DownloadTaskEntity.toRecord() = DownloadTaskRecord(
    id, taskKey, workId, targetType, targetId, displayName, url, sourceId, format, category, status,
    downloadedBytes, totalBytes, tempPath, finalPath, etag, lastModified, expectedSha256, retryCount,
    errorCode, errorMessage, createdAt, updatedAt,
)

fun DownloadStatus.label(): String = when (this) {
    DownloadStatus.QUEUED -> "排队中"
    DownloadStatus.RUNNING -> "下载中"
    DownloadStatus.PAUSED -> "已暂停"
    DownloadStatus.COMPLETED -> "已完成"
    DownloadStatus.FAILED -> "失败"
    DownloadStatus.CANCELED -> "已取消"
}
