package com.scarletia.folio.ui.discover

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scarletia.folio.AppContainer
import com.scarletia.folio.data.remote.source.SourceSearchHit
import com.scarletia.folio.domain.model.CatalogHit
import com.scarletia.folio.domain.model.SourceType
import com.scarletia.folio.domain.model.WorkDetail
import com.scarletia.folio.domain.model.WorkType
import com.scarletia.folio.ui.components.BookGridCard
import com.scarletia.folio.ui.components.EmptyState
import com.scarletia.folio.ui.components.FilterChip
import com.scarletia.folio.ui.theme.LocalFolioColors
import com.scarletia.folio.ui.theme.SerifTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DiscoverScreen(container: AppContainer, onOpen: (String) -> Unit) {
    val c = LocalFolioColors.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var source by remember { mutableStateOf("Bangumi") }
    var kind by remember { mutableStateOf("全部") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var hits by remember { mutableStateOf<List<CatalogHit>>(emptyList()) }

    fun search() {
        if (query.isBlank()) return
        loading = true
        error = null
        scope.launch {
            try {
                val type = when (kind) {
                    "轻小说·单行本" -> WorkType.LIGHT_NOVEL
                    "漫画·单行本", "漫画·连载" -> WorkType.MANGA
                    else -> null
                }
                val result = withContext(Dispatchers.IO) {
                    when (source) {
                        "MangaDex" -> container.mangadex.search(query)
                        "自定义书源" -> {
                            val enabled = container.library.listSources().filter { it.enabled && it.ruleJson != null }
                            enabled.flatMap { src ->
                                val cfg = container.sources.parseConfig(src.ruleJson!!)
                                container.sources.search(cfg, query).map { hit -> hit.toCatalog(src.id) }
                            }
                        }
                        else -> container.bangumi.search(query, type)
                    }
                }
                hits = result.filter {
                    when (kind) {
                        "轻小说·单行本" -> it.workType == WorkType.LIGHT_NOVEL || it.workType == WorkType.NOVEL
                        "漫画·单行本", "漫画·连载" -> it.workType == WorkType.MANGA
                        else -> true
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "书目加载失败"
            } finally {
                loading = false
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(c.background)
            .statusBarsPadding()
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        Text("发现", style = SerifTitle, color = c.ink)
        Text("轻卷长漫，一阁珍藏。", color = c.secondary, fontSize = 13.sp)
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                cursorBrush = SolidColor(c.accent),
                textStyle = TextStyle(color = c.ink, fontSize = 16.sp),
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.card)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                decorationBox = { inner ->
                    if (query.isEmpty()) Text("搜索轻小说或漫画", color = c.secondary)
                    inner()
                },
            )
            Spacer(Modifier.padding(6.dp))
            Text("搜索", color = c.accent, modifier = Modifier.padding(8.dp).then(Modifier), fontSize = 16.sp)
        }
        Spacer(Modifier.height(8.dp))
        androidx.compose.material3.TextButton(onClick = { search() }) { Text("开始检索", color = c.accent) }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("Bangumi", "MangaDex", "自定义书源")) { s ->
                FilterChip(s, source == s) { source = s }
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("全部", "轻小说·单行本", "漫画·单行本", "漫画·连载")) { s ->
                FilterChip(s, kind == s) { kind = s }
            }
        }
        Spacer(Modifier.height(12.dp))
        when {
            loading -> BoxCenter { CircularProgressIndicator(color = c.accent) }
            error != null -> EmptyState("书目加载失败", error ?: "", "重新加载") { search() }
            hits.isEmpty() && query.isNotBlank() -> EmptyState("没找到相关作品", "换个原名、别名，或切换书目来源再试一次。", "切换来源") {
                source = if (source == "Bangumi") "MangaDex" else "Bangumi"
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(bottom = 120.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                items(hits, key = { it.id }) { hit ->
                    BookGridCard(hit.title, hit.author ?: hit.platform, hit.coverUrl) {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                val detail = when (hit.source) {
                                    SourceType.MANGADEX -> container.mangadex.loadDetail(hit.remoteId)
                                    SourceType.CUSTOM_RULE -> WorkDetail(hit)
                                    else -> runCatching { container.bangumi.loadDetail(hit.remoteId) }.getOrElse { WorkDetail(hit) }
                                }
                                container.library.saveCatalog(detail, favorite = false)
                            }
                            onOpen(hit.id)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxCenter(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        content()
    }
}

private fun SourceSearchHit.toCatalog(sourceId: String) = CatalogHit(
    id = "custom:$sourceId:$id",
    source = SourceType.CUSTOM_RULE,
    remoteId = id,
    title = title,
    author = author,
    coverUrl = cover,
    workType = if (kind?.contains("漫") == true) WorkType.MANGA else WorkType.LIGHT_NOVEL,
    detailUrl = detailUrl,
    extra = mapOf("sourceId" to sourceId),
)
