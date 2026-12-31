package com.scarletia.folio.ui.detail

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scarletia.folio.AppContainer
import com.scarletia.folio.domain.model.BookFormat
import com.scarletia.folio.domain.model.MangaEditionMode
import com.scarletia.folio.domain.model.WorkType
import com.scarletia.folio.ui.components.BookCover
import com.scarletia.folio.ui.components.CapsuleButton
import com.scarletia.folio.ui.components.Hairline
import com.scarletia.folio.ui.components.SegmentedTwo
import com.scarletia.folio.ui.theme.LocalFolioColors
import com.scarletia.folio.ui.theme.SerifBook
import com.scarletia.folio.ui.theme.SerifTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun WorkDetailScreen(
    container: AppContainer,
    workId: String,
    onBack: () -> Unit,
    onRead: (String, String) -> Unit,
) {
    val c = LocalFolioColors.current
    val work by container.library.observeWork(workId).collectAsState(null)
    val volumes by container.library.observeVolumes(workId).collectAsState(emptyList())
    val chapters by container.library.observeChapters(workId).collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var translated by remember { mutableStateOf<String?>(null) }
    var bilingual by remember { mutableStateOf(false) }
    val manga = work?.type == WorkType.MANGA
    val serial = work?.preferredMode == MangaEditionMode.SERIALIZED
    val localPath = volumes.firstOrNull { !it.localFilePath.isNullOrBlank() }?.localFilePath
        ?: chapters.firstOrNull { !it.localFilePath.isNullOrBlank() }?.localFilePath

    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding()) {
        TextButton(onClick = onBack, modifier = Modifier.padding(horizontal = 8.dp)) { Text("返回", color = c.accent) }
        LazyColumn(contentPadding = PaddingValues(bottom = 40.dp, start = 20.dp, end = 20.dp)) {
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    BookCover(work?.coverUrl, Modifier.width(180.dp))
                    Spacer(Modifier.height(16.dp))
                    Text(work?.title ?: "加载中", style = SerifTitle, color = c.ink)
                    Text(
                        listOfNotNull(work?.author, work?.publisher, work?.volumeCount?.takeIf { it > 0 }?.let { "$it 卷" }).joinToString(" · "),
                        color = c.secondary,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CapsuleButton(if (localPath != null) "继续阅读" else "下载单行本") {
                            if (localPath != null) {
                                val kind = if (localPath.endsWith(".cbz") || localPath.endsWith(".zip")) "manga" else "novel"
                                onRead(localPath, kind)
                            } else {
                                val vol = volumes.firstOrNull()
                                if (vol != null && vol.downloadUrl.startsWith("http")) {
                                    scope.launch {
                                        container.enqueueFileDownload(
                                            workId, work?.title ?: "", work?.type ?: WorkType.LIGHT_NOVEL, false,
                                            "VOLUME", vol.id, vol.title, vol.downloadUrl, if (vol.format == BookFormat.UNKNOWN) BookFormat.EPUB else vol.format, vol.sourceId,
                                        )
                                    }
                                } else if (work?.sourceId == "mangadex") {
                                    val current = work
                                    val ch = chapters.firstOrNull { it.externalUrl.isNullOrBlank() && !it.unavailable }
                                    if (ch != null && current != null) {
                                        scope.launch(Dispatchers.IO) {
                                            container.downloadMangaDexChapter(workId, current.title, ch.id, ch.downloadUrl, ch.title, serial = false)
                                        }
                                    }
                                }
                            }
                        }
                        CapsuleButton(if (work?.isFavorite == true) "已在书架" else "收入书架", filled = false) {
                            scope.launch { container.library.setFavorite(workId, work?.isFavorite != true) }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = {
                        scope.launch {
                            val src = work?.summary.orEmpty()
                            translated = withContext(Dispatchers.IO) {
                                runCatching { container.translator.translate(src, "ja", "zh") }.getOrElse { src }
                            }
                        }
                    }) { Text("翻译简介", color = c.accent) }
                    TextButton(onClick = { bilingual = !bilingual }) { Text(if (bilingual) "仅译文" else "双语对照", color = c.secondary) }
                    val summary = when {
                        translated != null && bilingual -> work?.summary.orEmpty() + "\n\n" + translated
                        translated != null -> translated
                        else -> work?.summary
                    }
                    Text(summary.orEmpty(), color = c.ink, fontSize = 15.sp, lineHeight = 22.sp)
                    if (manga) {
                        Spacer(Modifier.height(16.dp))
                        SegmentedTwo("单行本", "连载版", !serial, onLeft = {
                            scope.launch { container.library.setPreferredMode(workId, MangaEditionMode.TANKOBON) }
                        }, onRight = {
                            scope.launch { container.library.setPreferredMode(workId, MangaEditionMode.SERIALIZED) }
                        })
                    }
                    Spacer(Modifier.height(16.dp))
                    Hairline()
                }
            }
            if (!manga || !serial) {
                items(volumes, key = { it.id }) { vol ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(vol.title, style = SerifBook.copy(fontSize = 16.sp), color = c.ink)
                            Text(listOfNotNull(vol.format.takeIf { it != BookFormat.UNKNOWN }?.name, vol.localFilePath?.let { "本地已存" }).joinToString(" · "), color = c.secondary, fontSize = 12.sp)
                        }
                        if (!vol.localFilePath.isNullOrBlank() && File(vol.localFilePath).exists()) {
                            TextButton(onClick = { onRead(vol.localFilePath!!, if (vol.format == BookFormat.CBZ) "manga" else "novel") }) { Text("阅读") }
                        } else {
                            TextButton(onClick = {
                                scope.launch {
                                    val current = work
                                    if (current?.sourceId == "mangadex") {
                                        withContext(Dispatchers.IO) {
                                            vol.downloadUrl.split(",").filter { it.isNotBlank() }.forEach { chId ->
                                                container.downloadMangaDexChapter(workId, current.title, vol.id, chId, vol.title, serial = false)
                                            }
                                        }
                                    } else if (vol.downloadUrl.startsWith("http")) {
                                        container.enqueueFileDownload(workId, work?.title ?: "", work?.type ?: WorkType.LIGHT_NOVEL, false, "VOLUME", vol.id, vol.title, vol.downloadUrl, if (vol.format == BookFormat.UNKNOWN) BookFormat.EPUB else vol.format, vol.sourceId)
                                    }
                                }
                            }) { Text("下载本卷") }
                        }
                    }
                    Hairline()
                }
            } else {
                items(chapters, key = { it.id }) { ch ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(ch.title, style = SerifBook.copy(fontSize = 16.sp), color = c.ink)
                            Text(listOfNotNull(ch.scanGroup, ch.language, if (ch.unavailable) "不可用" else null).joinToString(" · "), color = c.secondary, fontSize = 12.sp)
                        }
                        when {
                            !ch.externalUrl.isNullOrBlank() -> TextButton(onClick = {
                                val uri = Uri.parse(ch.externalUrl)
                                if (uri.scheme == "https") {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                                }
                            }) { Text("外部打开") }
                            !ch.localFilePath.isNullOrBlank() -> TextButton(onClick = { onRead(ch.localFilePath!!, "manga") }) { Text("阅读") }
                            ch.unavailable -> Text("不可读", color = c.secondary, fontSize = 12.sp)
                            else -> TextButton(onClick = {
                                scope.launch(Dispatchers.IO) {
                                    container.downloadMangaDexChapter(workId, work?.title ?: "", ch.id, ch.downloadUrl, ch.title, serial = true)
                                }
                            }) { Text("下载本话") }
                        }
                    }
                    Hairline()
                }
            }
        }
    }
}
