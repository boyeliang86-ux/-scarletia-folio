package com.scarletia.folio.ui.reader

import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scarletia.folio.AppContainer
import com.scarletia.folio.data.ocr.BubbleMapper
import com.scarletia.folio.data.reader.CbzParser
import com.scarletia.folio.data.reader.EpubParser
import com.scarletia.folio.domain.model.OverlayMode
import com.scarletia.folio.domain.model.TranslatedBubble
import com.scarletia.folio.ui.theme.LocalFolioColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

@Composable
fun ReaderScreen(container: AppContainer, path: String, kind: String, onBack: () -> Unit) {
    if (kind == "manga") MangaReader(container, path, onBack) else NovelReader(container, path, onBack)
}

@Composable
private fun NovelReader(container: AppContainer, path: String, onBack: () -> Unit) {
    val c = LocalFolioColors.current
    val settings by container.settings.collectAsState()
    var chapters by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var translated by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var bilingual by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(path) {
        chapters = withContext(Dispatchers.IO) {
            val file = File(path)
            when {
                path.endsWith(".epub", true) -> EpubParser.parse(file).map { it.title to it.text }
                path.endsWith(".txt", true) -> listOf(file.name to file.readText())
                path.endsWith(".pdf", true) -> listOf("PDF" to "请使用系统阅读器打开 PDF，或在本页查看分页渲染。")
                else -> listOf(file.name to file.readText())
            }
        }
    }
    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding().navigationBarsPadding()) {
        Row {
            TextButton(onClick = onBack) { Text("返回", color = c.accent) }
            TextButton(onClick = {
                scope.launch {
                    val map = mutableMapOf<Int, String>()
                    chapters.forEachIndexed { i, ch ->
                        map[i] = withContext(Dispatchers.IO) {
                            runCatching { container.translator.translate(ch.second.take(1500), "ja") }.getOrDefault(ch.second)
                        }
                    }
                    translated = map
                }
            }) { Text("翻译正文", color = c.accent) }
            TextButton(onClick = { bilingual = !bilingual }) { Text(if (bilingual) "仅译文" else "双语对照") }
            TextButton(onClick = { scope.launch { container.prefs.setFont(settings.readerFontSp + 1) } }) { Text("A+") }
            TextButton(onClick = { scope.launch { container.prefs.setFont(settings.readerFontSp - 1) } }) { Text("A-") }
        }
        LazyColumn(Modifier.padding(horizontal = 22.dp)) {
            items(chapters.size) { i ->
                val (title, text) = chapters[i]
                Text(title, color = c.ink, fontSize = 20.sp, modifier = Modifier.padding(vertical = 12.dp))
                val shown = when {
                    translated[i] != null && bilingual -> text + "\n\n" + translated[i]
                    translated[i] != null -> translated[i]!!
                    else -> text
                }
                Text(shown, color = c.ink, fontSize = settings.readerFontSp.sp, lineHeight = (settings.readerFontSp + 8).sp)
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun MangaReader(container: AppContainer, path: String, onBack: () -> Unit) {
    val c = LocalFolioColors.current
    val scope = rememberCoroutineScope()
    var pages by remember { mutableStateOf<List<String>>(emptyList()) }
    var index by remember { mutableIntStateOf(0) }
    var bitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var bubbles by remember { mutableStateOf<List<TranslatedBubble>>(emptyList()) }
    var mode by remember { mutableStateOf(OverlayMode.ORIGINAL) }
    var viewW by remember { mutableFloatStateOf(1f) }
    var viewH by remember { mutableFloatStateOf(1f) }
    var scale by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(path) {
        pages = withContext(Dispatchers.IO) {
            val file = File(path)
            when {
                path.endsWith(".cbz", true) || path.endsWith(".zip", true) -> CbzParser.listImages(file)
                path.endsWith(".pdf", true) -> listOf("pdf")
                else -> emptyList()
            }
        }
    }
    LaunchedEffect(path, index, pages) {
        bitmap = withContext(Dispatchers.IO) {
            val file = File(path)
            when {
                pages.getOrNull(index) == "pdf" -> renderPdf(file, index)
                pages.isNotEmpty() -> {
                    val bytes = CbzParser.readImage(file, pages[index])
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
                else -> BitmapFactory.decodeFile(path)
            }
        }
        bubbles = emptyList()
        mode = OverlayMode.ORIGINAL
    }

    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth()) {
            TextButton(onClick = onBack) { Text("返回", color = c.accent) }
            TextButton(onClick = { if (index > 0) index-- }) { Text("上一页") }
            TextButton(onClick = { if (index < pages.lastIndex) index++ }) { Text("下一页") }
            TextButton(onClick = {
                val bmp = bitmap ?: return@TextButton
                scope.launch {
                    val boxes = withContext(Dispatchers.Default) { container.ocr.recognize(bmp) }
                    val translated = boxes.map { box ->
                        val zh = withContext(Dispatchers.IO) {
                            runCatching { container.translator.translate(box.text, "ja") }.getOrDefault(box.text)
                        }
                        BubbleMapper.mapToView(box, bmp.width.toFloat(), bmp.height.toFloat(), viewW, viewH, zh)
                    }
                    bubbles = translated
                    mode = OverlayMode.TRANSLATED
                }
            }) { Text("翻译本页", color = c.accent) }
        }
        Row {
            TextButton(onClick = { mode = OverlayMode.ORIGINAL }) { Text("原图") }
            TextButton(onClick = { mode = OverlayMode.TRANSLATED }) { Text("译文叠加") }
            TextButton(onClick = { mode = OverlayMode.BILINGUAL }) { Text("原译对照") }
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged {
                    viewW = it.width.toFloat()
                    viewH = it.height.toFloat()
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, _, zoom, _ -> scale = (scale * zoom).coerceIn(1f, 4f) }
                },
        ) {
            bitmap?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale),
                )
                if (mode != OverlayMode.ORIGINAL) {
                    bubbles.forEach { b ->
                        Box(
                            Modifier
                                .offset { IntOffset(b.left.roundToInt(), b.top.roundToInt()) }
                                .width(b.width.dp)
                                .height(b.height.dp)
                                .background(c.overlay)
                                .padding(4.dp),
                        ) {
                            Text(
                                if (mode == OverlayMode.BILINGUAL) b.original + "\n" + b.translated else b.translated,
                                color = c.ink,
                                fontSize = b.fontSp.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun renderPdf(file: File, page: Int): android.graphics.Bitmap? {
    return try {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val idx = page.coerceIn(0, renderer.pageCount - 1)
                renderer.openPage(idx).use { p ->
                    val bmp = android.graphics.Bitmap.createBitmap(p.width, p.height, android.graphics.Bitmap.Config.ARGB_8888)
                    p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }
        }
    } catch (_: Exception) {
        null
    }
}

