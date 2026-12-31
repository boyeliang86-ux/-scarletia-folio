package com.scarletia.folio.ui.sources

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scarletia.folio.AppContainer
import com.scarletia.folio.data.local.entity.BookSourceEntity
import com.scarletia.folio.data.remote.opds.OpdsFeed
import com.scarletia.folio.domain.model.BookFormat
import com.scarletia.folio.domain.model.SourceType
import com.scarletia.folio.domain.model.WorkType
import com.scarletia.folio.ui.components.CapsuleButton
import com.scarletia.folio.ui.components.EmptyState
import com.scarletia.folio.ui.theme.LocalFolioColors
import com.scarletia.folio.ui.theme.SerifTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SourcesScreen(container: AppContainer, onSettings: () -> Unit, onOpds: (String) -> Unit) {
    val c = LocalFolioColors.current
    val sources by container.library.sources().collectAsState(emptyList())
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var jsonText by remember { mutableStateOf("") }
    var opdsUrl by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText().orEmpty()
            }
            jsonText = text
        }
    }

    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(12.dp))
        Row {
            Column(Modifier.weight(1f)) {
                Text("书源", style = SerifTitle, color = c.ink)
                Text("自定义书源、OPDS 与设置", color = c.secondary, fontSize = 13.sp)
            }
            TextButton(onClick = onSettings) { Text("设置", color = c.accent) }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text("导入自定义书源 JSON", color = c.ink, fontSize = 16.sp)
                Spacer(Modifier.height(8.dp))
                BasicTextField(
                    value = jsonText,
                    onValueChange = { jsonText = it },
                    textStyle = TextStyle(color = c.ink, fontSize = 13.sp),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(12.dp)).background(c.card).padding(12.dp),
                )
                Row {
                    TextButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        jsonText = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                    }) { Text("粘贴 JSON") }
                    TextButton(onClick = { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) { Text("导入文件") }
                    TextButton(onClick = {
                        jsonText = context.assets.open("custom_source_template.json").bufferedReader().readText()
                    }) { Text("示例模板") }
                    TextButton(onClick = {
                        jsonText = context.assets.open("custom_source_blank.json").bufferedReader().readText()
                    }) { Text("空白模板") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CapsuleButton("保存书源") {
                        scope.launch {
                            try {
                                val cfg = withContext(Dispatchers.IO) { container.sources.parseConfig(jsonText) }
                                container.library.upsertSource(
                                    BookSourceEntity(
                                        id = cfg.id,
                                        name = cfg.name,
                                        sourceType = if (cfg.parser == "opds") SourceType.OPDS_V1 else SourceType.CUSTOM_RULE,
                                        baseUrl = cfg.baseUrl,
                                        authHeaderJson = null,
                                        ruleJson = jsonText,
                                        supportsLightNovel = cfg.kind != "manga",
                                        supportsManga = cfg.kind != "novel",
                                        enabled = true,
                                        priority = 0,
                                        lastSyncAt = null,
                                        allowLan = false,
                                    ),
                                )
                                message = "已保存 ${cfg.name}"
                            } catch (e: Exception) {
                                message = e.message
                            }
                        }
                    }
                    CapsuleButton("测试连通性", filled = false) {
                        scope.launch {
                            try {
                                val report = withContext(Dispatchers.IO) {
                                    val cfg = container.sources.parseConfig(jsonText)
                                    container.sources.test(cfg)
                                }
                                message = if (report.ok) "测试通过" else "测试未完全通过：${report.stages.joinToString { it.stage + ":" + it.status }}"
                            } catch (e: Exception) {
                                message = e.message
                            }
                        }
                    }
                }
                if (message != null) Text(message!!, color = c.secondary, fontSize = 13.sp)
            }
            item {
                Spacer(Modifier.height(8.dp))
                Text("连接 OPDS 目录", color = c.ink, fontSize = 16.sp)
                Spacer(Modifier.height(8.dp))
                BasicTextField(
                    value = opdsUrl,
                    onValueChange = { opdsUrl = it },
                    singleLine = true,
                    textStyle = TextStyle(color = c.ink, fontSize = 14.sp),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.card).padding(12.dp),
                    decorationBox = { inner ->
                        if (opdsUrl.isEmpty()) Text("https:// 开头的 OPDS 地址", color = c.secondary)
                        inner()
                    },
                )
                Spacer(Modifier.height(8.dp))
                CapsuleButton("打开目录") { if (opdsUrl.isNotBlank()) onOpds(opdsUrl.trim()) }
            }
            if (sources.isEmpty()) {
                item { EmptyState("尚未添加任何书源", "接入自定义书源或 OPDS 后即可直接拉取并下载资源。", "添加书源") {} }
            } else {
                items(sources, key = { it.id }) { src ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.card).padding(14.dp)) {
                        Text(src.name, color = c.ink, fontSize = 16.sp)
                        Text("${src.sourceType} · ${src.baseUrl}", color = c.secondary, fontSize = 12.sp, maxLines = 1)
                        Row {
                            if (src.sourceType == SourceType.OPDS_V1) {
                                TextButton(onClick = { onOpds(src.baseUrl) }) { Text("浏览") }
                            }
                            TextButton(onClick = { scope.launch { container.library.deleteSource(src.id) } }) { Text("删除") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun OpdsBrowserScreen(container: AppContainer, url: String, onBack: () -> Unit) {
    val c = LocalFolioColors.current
    val scope = rememberCoroutineScope()
    var feed by remember { mutableStateOf<OpdsFeed?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var current by remember { mutableStateOf(url) }
    androidx.compose.runtime.LaunchedEffect(current) {
        try {
            feed = withContext(Dispatchers.IO) { container.opds.browse(current) }
            error = null
        } catch (e: Exception) {
            error = e.message
        }
    }
    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding().padding(20.dp)) {
        TextButton(onClick = onBack) { Text("返回", color = c.accent) }
        Text(feed?.title ?: "OPDS", style = SerifTitle, color = c.ink)
        if (error != null) Text(error!!, color = c.accent)
        LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
            items(feed?.entries.orEmpty()) { entry ->
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 10.dp).clickable {
                        when {
                            entry.navigationHref != null -> current = entry.navigationHref
                            entry.acquisitions.isNotEmpty() -> {
                                val acq = entry.acquisitions.first { !it.unsupported && !it.sample }
                                scope.launch {
                                    container.enqueueFileDownload(
                                        workId = "opds:${entry.id}",
                                        workTitle = entry.title,
                                        workType = if (acq.format == BookFormat.CBZ) WorkType.MANGA else WorkType.LIGHT_NOVEL,
                                        serial = false,
                                        targetType = "DIRECT",
                                        targetId = acq.href,
                                        displayName = entry.title,
                                        url = acq.href,
                                        format = acq.format,
                                        sourceId = "opds",
                                    )
                                }
                            }
                        }
                    },
                ) {
                    Text(entry.title, color = c.ink, fontSize = 16.sp)
                    Text(entry.authors.joinToString(), color = c.secondary, fontSize = 12.sp)
                    if (entry.acquisitions.isNotEmpty()) {
                        Text(entry.acquisitions.joinToString { it.format.name }, color = c.accent, fontSize = 12.sp)
                    }
                }
            }
            if (feed?.next != null) {
                item { TextButton(onClick = { current = feed!!.next!! }) { Text("下一页") } }
            }
        }
    }
}
