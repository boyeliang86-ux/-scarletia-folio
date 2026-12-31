package com.scarletia.folio.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scarletia.folio.AppContainer
import com.scarletia.folio.data.download.label
import com.scarletia.folio.domain.model.BookFormat
import com.scarletia.folio.domain.model.DownloadStatus
import com.scarletia.folio.domain.model.WorkType
import com.scarletia.folio.ui.components.CapsuleButton
import com.scarletia.folio.ui.components.EmptyState
import com.scarletia.folio.ui.theme.LocalFolioColors
import com.scarletia.folio.ui.theme.SerifTitle
import kotlinx.coroutines.launch

@Composable
fun DownloadsScreen(container: AppContainer) {
    val c = LocalFolioColors.current
    val tasks by container.downloads.tasks.collectAsState()
    var showDirect by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(12.dp))
        Row {
            Column(Modifier.weight(1f)) {
                Text("下载", style = SerifTitle, color = c.ink)
                Text("队列、断点续传与直链", color = c.secondary, fontSize = 13.sp)
            }
            TextButton(onClick = { showDirect = !showDirect }) { Text("新建直链", color = c.accent) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { container.downloads.resumeAll() }) { Text("全部开始", color = c.ink) }
            TextButton(onClick = { container.downloads.pauseAll() }) { Text("全部暂停", color = c.ink) }
            TextButton(onClick = { container.downloads.retryFailed() }) { Text("重试失败项", color = c.ink) }
            TextButton(onClick = { container.downloads.clearCompleted() }) { Text("清理已完成", color = c.ink) }
        }
        if (showDirect) {
            BasicTextField(
                value = url,
                onValueChange = { url = it },
                textStyle = TextStyle(color = c.ink, fontSize = 14.sp),
                cursorBrush = SolidColor(c.accent),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.card).padding(12.dp),
                decorationBox = { inner ->
                    if (url.isEmpty()) Text("粘贴 EPUB / CBZ / PDF 直链", color = c.secondary)
                    inner()
                },
            )
            Spacer(Modifier.height(8.dp))
            CapsuleButton("加入队列") {
                val link = url.trim()
                if (link.isNotBlank()) {
                    scope.launch {
                        val format = when {
                            link.contains(".pdf", true) -> BookFormat.PDF
                            link.contains(".cbz", true) || link.contains(".zip", true) -> BookFormat.CBZ
                            link.contains(".txt", true) -> BookFormat.TXT
                            else -> BookFormat.EPUB
                        }
                        container.enqueueFileDownload(
                            workId = "direct",
                            workTitle = "直链下载",
                            workType = if (format == BookFormat.CBZ) WorkType.MANGA else WorkType.LIGHT_NOVEL,
                            serial = false,
                            targetType = "DIRECT",
                            targetId = link,
                            displayName = link.substringAfterLast('/').ifBlank { "download" },
                            url = link,
                            format = format,
                            sourceId = null,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        if (tasks.isEmpty()) {
            EmptyState("当前没有下载任务", "支持从书源选卷下载，或直接粘贴 EPUB / CBZ / PDF 直链。", "新建直链") { showDirect = true }
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(tasks, key = { it.id }) { task ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.card).padding(14.dp)) {
                        Text(task.displayName, color = c.ink, fontSize = 15.sp, maxLines = 1)
                        Text("${task.status.label()} · ${task.format.name}", color = c.secondary, fontSize = 12.sp)
                        val progress = if (task.totalBytes > 0) task.downloadedBytes.toFloat() / task.totalBytes else 0f
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), color = c.accent)
                        if (task.errorMessage != null) Text(task.errorMessage, color = c.accent, fontSize = 12.sp)
                        Row {
                            if (task.status == DownloadStatus.RUNNING) {
                                TextButton(onClick = { container.downloads.pause(task.id) }) { Text("暂停") }
                            } else if (task.status != DownloadStatus.COMPLETED) {
                                TextButton(onClick = { container.downloads.resume(task.id) }) { Text("继续") }
                            }
                            TextButton(onClick = { container.downloads.cancel(task.id) }) { Text("取消") }
                        }
                    }
                }
            }
        }
    }
}
