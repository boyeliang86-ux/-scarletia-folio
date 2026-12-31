package com.scarletia.folio.ui.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scarletia.folio.AppContainer
import com.scarletia.folio.data.download.FileMagic
import com.scarletia.folio.domain.model.BookFormat
import com.scarletia.folio.domain.model.WorkType
import com.scarletia.folio.ui.components.BookGridCard
import com.scarletia.folio.ui.components.EmptyState
import com.scarletia.folio.ui.components.FilterChip
import com.scarletia.folio.ui.theme.LocalFolioColors
import com.scarletia.folio.ui.theme.SerifTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun LibraryScreen(container: AppContainer, onOpen: (String) -> Unit, onDiscover: () -> Unit) {
    val c = LocalFolioColors.current
    val works by container.library.favorites().collectAsState(emptyList())
    var filter by remember { mutableStateOf("全部") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        scope.launch {
            withContext(Dispatchers.IO) {
                uris.forEach { uri ->
                    val name = uri.lastPathSegment?.substringAfterLast('/') ?: "import.bin"
                    val type = when {
                        name.endsWith(".cbz", true) || name.endsWith(".zip", true) -> WorkType.MANGA
                        else -> WorkType.LIGHT_NOVEL
                    }
                    val serial = name.contains("话") || name.contains("ch", true)
                    val dir = container.storage.categoryDir(type, serial, name.substringBeforeLast('.'))
                    val file = container.storage.importCopy(uri, dir, name)
                    val format = when {
                        FileMagic.isEpub(file) -> BookFormat.EPUB
                        FileMagic.isCbz(file) -> BookFormat.CBZ
                        file.extension.equals("pdf", true) -> BookFormat.PDF
                        else -> BookFormat.TXT
                    }
                    if (!FileMagic.verify(file, format) && format != BookFormat.TXT) {
                        file.delete()
                        return@forEach
                    }
                    container.library.importLocalWork(name.substringBeforeLast('.'), type, file.absolutePath, format, serial)
                    container.logger.logLocalFileAction("SAF_IMPORT", format.name, file.length(), "OK", null)
                }
            }
        }
    }

    val filtered = works.filter {
        when (filter) {
            "轻小说·单行本" -> it.type == WorkType.LIGHT_NOVEL || it.type == WorkType.NOVEL
            "漫画·单行本" -> it.type == WorkType.MANGA && it.preferredMode.name == "TANKOBON"
            "漫画·连载" -> it.type == WorkType.MANGA && it.preferredMode.name == "SERIALIZED"
            "仅看本地可读" -> it.remoteUrl?.startsWith("/") == true || it.localCoverPath != null
            else -> true
        }
    }

    Column(
        Modifier.fillMaxSize().background(c.background).statusBarsPadding().padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        Row {
            Column(Modifier.weight(1f)) {
                Text("书架", style = SerifTitle, color = c.ink)
                Text("已收藏与本地馆藏", color = c.secondary, fontSize = 13.sp)
            }
            TextButton(onClick = {
                importer.launch(arrayOf("application/epub+zip", "application/pdf", "application/zip", "application/vnd.comicbook+zip", "text/plain", "*/*"))
            }) { Text("导入", color = c.accent) }
        }
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("全部", "轻小说·单行本", "漫画·单行本", "漫画·连载", "仅看本地可读")) {
                FilterChip(it, filter == it) { filter = it }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (filtered.isEmpty()) {
            val (title, sub, action) = when (filter) {
                "轻小说·单行本" -> Triple("暂无轻小说单行本", "收藏或下载 EPUB / PDF 单行本后会显示在这里。", "浏览轻小说")
                "漫画·单行本" -> Triple("暂无漫画单行本", "可从书目页或 OPDS 按卷下载 CBZ / PDF 单行本。", "浏览漫画")
                "漫画·连载" -> Triple("暂无追更中的连载漫画", "在 MangaDex 或自定义书源中添加连载作品即可按话追踪。", "去逛逛")
                else -> Triple("书阁还空着", "去「发现」挑几部轻小说或漫画，或直接导入本地文件。", "前往发现")
            }
            EmptyState(title, sub, action, onDiscover)
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(bottom = 120.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                items(filtered, key = { it.id }) { work ->
                    BookGridCard(
                        title = work.title,
                        subtitle = work.author,
                        coverUrl = work.coverUrl,
                        downloaded = work.remoteUrl?.let { File(it).exists() } == true,
                    ) { onOpen(work.id) }
                }
            }
        }
    }
}
